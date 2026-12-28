package com.devicebase.presentation

import com.devicebase.ui.isWatch
import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.devicebase.data.local.AppDatabase
import com.devicebase.data.remote.AppJson
import com.devicebase.data.remote.HttpCatalogSource
import com.devicebase.data.remote.NanoReviewDeviceSource
import com.devicebase.data.remote.GsmArenaDeviceSource
import com.devicebase.data.remote.KimovilDeviceSource
import com.devicebase.data.remote.PhoneArenaCameraSource
import com.devicebase.data.remote.DxOMarkCameraSource
import com.devicebase.data.remote.SeedLoader
import com.devicebase.data.remote.StreamCatalogMeta
import com.devicebase.data.remote.StreamingCatalogReader
import com.devicebase.data.source.CatalogIngestor
import com.devicebase.data.sync.SyncWorker
import com.devicebase.data.source.Normalizer
import com.devicebase.data.source.RateLimiter
import com.devicebase.data.source.SourceInfo
import com.devicebase.data.source.SourceKind
import com.devicebase.data.source.SourceResult
import com.devicebase.data.source.Validator
import com.devicebase.data.source.withRetry
import com.devicebase.data.repository.DeviceRepository
import com.devicebase.data.repository.DeviceRepository.RatedDevice
import com.devicebase.data.settings.AppSettings
import com.devicebase.data.settings.SettingsRepository
import com.devicebase.data.settings.ThemeMode
import com.devicebase.domain.model.CatalogFilter
import com.devicebase.domain.model.CatalogPayload
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.SavedComparison
import com.devicebase.domain.model.SortOption
import com.devicebase.domain.model.Soc
import com.devicebase.domain.model.UserData
import com.devicebase.domain.usecase.CatalogLogic
import com.devicebase.domain.usecase.RatingKind
import com.devicebase.domain.usecase.FinderCriteria
import com.devicebase.domain.usecase.FinderResult
import com.devicebase.domain.usecase.SmartphoneFinder
import com.devicebase.domain.usecase.Scoring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import androidx.paging.PagingData
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

sealed interface LoadStatus {
    data object Loading : LoadStatus
    data object Ready : LoadStatus
    data class Error(val message: String) : LoadStatus
}

@Serializable
data class UserBackup(
    val user: List<UserData> = emptyList(),
    val comparisons: List<SavedComparison> = emptyList()
)

const val MAX_COMPARE = 5
private const val TAG = "CezarDevices"
private const val SOC_CACHE = "socs_remote.json"

/** Самый старый год моделей в базе на часах. */
private const val WATCH_MIN_YEAR = 2021

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val json = AppJson.instance
    private val db = AppDatabase.get(app)
    val repo = DeviceRepository(db.deviceDao(), db.userDao(), db.comparisonDao(), json)
    private val settingsRepo = SettingsRepository(app)
    private val remote = HttpCatalogSource(json)
    private val nanoReviewDetails = NanoReviewDeviceSource()
    private val gsmArenaDetails = GsmArenaDeviceSource()
    private val kimovilDetails = KimovilDeviceSource()
    private val phoneArenaCameraDetails = PhoneArenaCameraSource()
    private val dxomarkCameraDetails = DxOMarkCameraSource()
    private val enrichmentAttempts = ConcurrentHashMap<String, Long>()
    private val enrichmentInFlight = ConcurrentHashMap.newKeySet<String>()
    private val _enrichingDeviceIds = MutableStateFlow<Set<String>>(emptySet())
    val enrichingDeviceIds: StateFlow<Set<String>> = _enrichingDeviceIds
    private val rateLimiter = RateLimiter(2_000)

    val settings: StateFlow<AppSettings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _socs = MutableStateFlow<List<Soc>>(emptyList())
    val socs: StateFlow<List<Soc>> = _socs

    val scoring: StateFlow<Scoring> = _socs
        .map { list -> Scoring(list.associateBy { it.name }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Scoring(emptyMap()))

    // Full snapshots are only collected by screens that truly need cross-device calculations.
    // Once a destination stops collecting, replay is cleared so a 100k-device snapshot is releasable.
    val devices: StateFlow<List<Device>> =
        repo.devices.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
            emptyList()
        )

    private val _catalogBrands = MutableStateFlow<List<String>>(emptyList())
    val catalogBrands: StateFlow<List<String>> = _catalogBrands
    private val _catalogMaxYear = MutableStateFlow(java.time.LocalDate.now().year)
    val catalogMaxYear: StateFlow<Int> = _catalogMaxYear

    val userData: StateFlow<Map<String, UserData>> =
        repo.userData.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val savedComparisons: StateFlow<List<SavedComparison>> =
        repo.savedComparisons.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _status = MutableStateFlow<LoadStatus>(LoadStatus.Loading)
    val status: StateFlow<LoadStatus> = _status

    private val homeCuratedIds = listOf(
        "apple-iphone-16-pro", "samsung-galaxy-s25-ultra", "google-pixel-9-pro",
        "samsung-galaxy-s25", "apple-iphone-16", "google-pixel-9",
        "samsung-galaxy-a55-5g", "google-pixel-8a", "nothing-phone-2a",
        "xiaomi-14-ultra", "oneplus-13", "poco-f6-pro"
    )

    val homeBest: StateFlow<List<Device>> = status.flatMapLatest { state ->
        if (state is LoadStatus.Ready) scoring.flatMapLatest { score ->
            flow { emit(repo.topRated(RatingKind.OVERALL, score, 10)) }.flowOn(Dispatchers.IO)
        } else flowOf(emptyList())
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
        emptyList()
    )

    val homeNewest: StateFlow<List<Device>> = status.flatMapLatest { state ->
        if (state is LoadStatus.Ready) flow { emit(repo.topNewest(10)) }.flowOn(Dispatchers.IO)
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyList())

    val catalogDeviceCount: StateFlow<Int> = status.flatMapLatest { state ->
        if (state is LoadStatus.Ready) flow { emit(repo.deviceCount()) }.flowOn(Dispatchers.IO)
        else flowOf(0)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), 0)

    val homeBrands = status.flatMapLatest { state ->
        if (state is LoadStatus.Ready) flow { emit(repo.brandCounts()) }.flowOn(Dispatchers.IO)
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyList())

    val socDeviceCounts = status.flatMapLatest { state ->
        if (state is LoadStatus.Ready) flow { emit(repo.socDeviceCounts().associate { it.soc to it.count }) }.flowOn(Dispatchers.IO)
        else flowOf(emptyMap())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyMap())

    val homeCurated: StateFlow<List<Device>> = status.flatMapLatest { state ->
        if (state is LoadStatus.Ready) flow { emit(repo.findDevices(homeCuratedIds)) }.flowOn(Dispatchers.IO)
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyList())

    val homeRecent: StateFlow<List<Device>> = combine(status, userData) { state, data ->
        if (state is LoadStatus.Ready) data.values
            .filter { it.lastViewed != null }
            .sortedByDescending { it.lastViewed }
            .take(10)
            .map { it.deviceId }
        else emptyList()
    }.flatMapLatest { ids -> flow { emit(repo.findDevices(ids)) }.flowOn(Dispatchers.IO) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyList())

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val refreshing = MutableStateFlow(false)

    val filter = MutableStateFlow(CatalogFilter())
    val ratingKind = MutableStateFlow(RatingKind.OVERALL)
    /** 0 — любая цена, 1 — до 500 \$, 2 — 500–900 \$, 3 — от 900 \$ */
    val ratingBand = MutableStateFlow(0)
    val sort = MutableStateFlow(SortOption.NEWEST)

    @OptIn(kotlinx.coroutines.FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val pagedCatalog: Flow<PagingData<Device>> =
        combine(filter.debounce(200), sort) { f, s -> f to s }
            .flatMapLatest { (f, s) -> repo.pagedDevices(f, s) }


    private val watch = getApplication<Application>().isWatch()
    private val indexVersion get() = if (watch) 3 else 2

    init {
        loadInitial()
    }

    fun loadInitial() {
        viewModelScope.launch {
            _status.value = LoadStatus.Loading
            try {
                var shouldSeed = false
                var seedVersion = 1
                val seededDeviceIds = HashSet<String>()
                val cached = withContext(Dispatchers.IO) { loadCachedSocs() }
                withContext(Dispatchers.IO) {
                    getApplication<Application>().assets.open("catalog.json").use { input ->
                        StreamingCatalogReader.read(
                            input = input,
                            json = json,
                            onMeta = { meta ->
                                seedVersion = meta.version
                                shouldSeed = repo.deviceCount() == 0 || settingsRepo.seedVersion() < meta.version || settingsRepo.catalogIndexVersion() < indexVersion
                            },
                            shouldReadDevices = { shouldSeed },
                            onDevices = { batch ->
                                if (shouldSeed) {
                                    // На часах — только свежие модели: база в 2,5 раза меньше, первый запуск и поиск быстрее.
                                    val wanted = if (watch) batch.filter { it.year >= WATCH_MIN_YEAR } else batch
                                    seededDeviceIds.addAll(wanted.map { it.id })
                                    if (wanted.isNotEmpty()) repo.upsertDevices(wanted)
                                }
                            },
                            onSocs = { batch -> _socs.value = mergeSocs(_socs.value, batch) }
                        )
                    }
                }
                _socs.value = withContext(Dispatchers.Default) { mergeSocs(_socs.value, cached) }
                if (shouldSeed) {
                    repo.pruneStaleCatalogDevices(seededDeviceIds)
                    settingsRepo.setSeedVersion(seedVersion)
                    settingsRepo.setCatalogIndexVersion(indexVersion)
                }
                withContext(Dispatchers.IO) { repo.pruneUnsupportedDevices() }
                refreshCatalogMetadata()
                _status.value = LoadStatus.Ready
                val auto = settingsRepo.settings.first().autoSync
                // Часы не качают каталог сами: это 12 МБ трафика и заряд. Обновление — кнопкой в настройках.
                SyncWorker.schedule(getApplication(), auto && !watch)
                if (auto && !watch) sync(silent = true)
            } catch (e: Exception) {
                _status.value = LoadStatus.Error(e.message ?: "Не удалось загрузить каталог")
            }
        }
    }

    fun devicesByIds(ids: List<String>): Flow<List<Device>> =
        flow { emit(repo.findDevices(ids)) }.flowOn(Dispatchers.IO)

    fun pagedSearch(query: String): Flow<PagingData<Device>> =
        repo.pagedDevices(CatalogFilter(query = query), SortOption.NEWEST)

    fun pagedBrand(brand: String, series: String?, year: Int?): Flow<PagingData<Device>> =
        repo.pagedBrand(brand, series, year)

    fun pagedSocDevices(soc: String): Flow<PagingData<Device>> = repo.pagedSocDevices(soc)

    fun brandSeries(brand: String): Flow<List<String>> =
        flow { emit(repo.brandSeries(brand)) }.flowOn(Dispatchers.IO)

    fun brandYears(brand: String): Flow<List<Int>> =
        flow { emit(repo.brandYears(brand)) }.flowOn(Dispatchers.IO)

    fun brandDeviceCount(brand: String): Flow<Int> =
        flow { emit(repo.brandDeviceCount(brand)) }.flowOn(Dispatchers.IO)

    fun observeDevice(id: String): Flow<Device?> = repo.observeDevice(id)

    /**
     * Load missing specifications when a detail page or comparison is opened.
     * The result is merged into Room, so every screen observes the same updated
     * device and subsequent visits work offline. A per-device cooldown prevents
     * repeated requests and protects NanoReview from request bursts.
     */
    fun enrichDevice(id: String) {
        val now = System.currentTimeMillis()
        val previous = enrichmentAttempts[id] ?: 0L
        // Failed/partial source lookups are retried on a later visit; only suppress
        // duplicate taps briefly, rather than locking a missing model for six hours.
        if (now - previous < 60 * 1000L) return
        if (!enrichmentInFlight.add(id)) return
        _enrichingDeviceIds.value = _enrichingDeviceIds.value + id
        viewModelScope.launch {
            try {
                val current = withContext(Dispatchers.IO) { repo.findDevices(listOf(id)).firstOrNull() }
                    ?: return@launch
                val normalized = Normalizer.normalize(current)
                if (normalized != current) withContext(Dispatchers.IO) { repo.upsertDevices(listOf(normalized)) }
                // Query every source independently: later sources fill only fields
                // still missing in Room and never erase values already obtained.
                val nano = runCatching {
                    rateLimiter.acquire()
                    nanoReviewDetails.fetch(normalized)
                }.onFailure { Log.w(TAG, "NanoReview недоступен для $id", it) }.getOrNull()
                if (nano != null) {
                    val meta = StreamCatalogMeta(
                        source = "NanoReview",
                        sourceId = "nanoreview-online",
                        sourceName = "NanoReview (онлайн)",
                        sourceKind = SourceKind.PREFERRED_AGGREGATOR.name,
                        updatedAt = LocalDate.now().toString()
                    )
                    CatalogIngestor.ingestBatch(
                        listOf(nano), meta, SourceKind.AGGREGATOR,
                        "NanoReview (онлайн)", repo
                    )
                }

                // Reload the merged record so GSMArena only has to fill remaining gaps.
                val afterNano = withContext(Dispatchers.IO) {
                    repo.findDevices(listOf(id)).firstOrNull()
                } ?: normalized
                val gsmData = runCatching {
                    rateLimiter.acquire()
                    gsmArenaDetails.fetch(afterNano)
                }.onFailure { Log.w(TAG, "GSMArena недоступен для $id", it) }.getOrNull()
                if (gsmData != null) {
                    val meta = StreamCatalogMeta(
                        source = "GSMArena",
                        sourceId = "gsmarena-online",
                        sourceName = "GSMArena (онлайн)",
                        sourceKind = SourceKind.AGGREGATOR.name,
                        updatedAt = LocalDate.now().toString()
                    )
                    val counts = CatalogIngestor.ingestBatch(
                        listOf(gsmData.device), meta, SourceKind.MEASURED,
                        "GSMArena (онлайн)", repo
                    )
                    Log.i(TAG, "GSMArena $id: обновлено записей=${counts.first}, отклонено=${counts.second}")
                    // SoC metadata is a separate catalogue used by the detail page and ratings.
                    // Updating Device.soc alone does not populate CPU cores, process, CPU layout or GPU.
                    gsmData.soc?.let { onlineSoc ->
                        val mergedSocs = withContext(Dispatchers.Default) {
                            mergeSocs(_socs.value, listOf(onlineSoc))
                        }
                        _socs.value = mergedSocs
                        withContext(Dispatchers.IO) {
                            java.io.File(getApplication<Application>().filesDir, SOC_CACHE).writeText(
                                json.encodeToString(
                                    kotlinx.serialization.builtins.ListSerializer(Soc.serializer()),
                                    mergedSocs
                                )
                            )
                        }
                        Log.i(TAG, "GSMArena SoC ${onlineSoc.name}: обновлён справочник процессоров")
                    }
                } else {
                    Log.w(TAG, "GSMArena не вернул спецификации для $id (${afterNano.fullName})")
                }

                // Third independent source. It is always queried, even if NanoReview returned
                // some data; the merger fills gaps while protecting NanoReview-owned fields.
                val afterGsm = withContext(Dispatchers.IO) {
                    repo.findDevices(listOf(id)).firstOrNull()
                } ?: afterNano
                val kimovil = runCatching {
                    rateLimiter.acquire()
                    kimovilDetails.fetch(afterGsm)
                }.onFailure { Log.w(TAG, "Kimovil недоступен для $id", it) }.getOrNull()
                if (kimovil != null) {
                    val meta = StreamCatalogMeta(
                        source = "Kimovil",
                        sourceId = "kimovil-online",
                        sourceName = "Kimovil (онлайн)",
                        sourceKind = SourceKind.AGGREGATOR.name,
                        updatedAt = LocalDate.now().toString()
                    )
                    val counts = CatalogIngestor.ingestBatch(
                        listOf(kimovil.device), meta, SourceKind.AGGREGATOR,
                        "Kimovil (онлайн)", repo
                    )
                    Log.i(TAG, "Kimovil $id: обновлено записей=${counts.first}, отклонено=${counts.second}")
                    kimovil.soc?.let { onlineSoc ->
                        val mergedSocs = withContext(Dispatchers.Default) {
                            mergeSocs(_socs.value, listOf(onlineSoc))
                        }
                        _socs.value = mergedSocs
                        withContext(Dispatchers.IO) {
                            java.io.File(getApplication<Application>().filesDir, SOC_CACHE).writeText(
                                json.encodeToString(
                                    kotlinx.serialization.builtins.ListSerializer(Soc.serializer()),
                                    mergedSocs
                                )
                            )
                        }
                    }
                } else {
                    Log.w(TAG, "Kimovil не вернул спецификации для $id (${afterGsm.fullName})")
                }

                // Independent camera test source. A missing row is not a zero score:
                // the source simply remains unavailable for this model.
                val afterKimovil = withContext(Dispatchers.IO) {
                    repo.findDevices(listOf(id)).firstOrNull()
                } ?: afterGsm
                val phoneArena = runCatching {
                    rateLimiter.acquire()
                    phoneArenaCameraDetails.fetch(afterKimovil)
                }.onFailure { Log.w(TAG, "PhoneArena camera tests недоступны для $id", it) }.getOrNull()
                if (phoneArena != null) {
                    val meta = StreamCatalogMeta(
                        source = "PhoneArena",
                        sourceId = "phonearena-measured",
                        sourceName = "PhoneArena (независимые тесты камеры)",
                        sourceKind = SourceKind.MEASURED.name,
                        updatedAt = LocalDate.now().toString()
                    )
                    CatalogIngestor.ingestBatch(
                        listOf(phoneArena), meta, SourceKind.MEASURED,
                        "PhoneArena (независимые тесты камеры)", repo
                    )
                    Log.i(TAG, "PhoneArena camera $id: получены независимые результаты")
                }
                // DXOMARK uses a proprietary lab protocol: retain its native score scale.
                val afterPhoneArena = withContext(Dispatchers.IO) {
                    repo.findDevices(listOf(id)).firstOrNull()
                } ?: afterKimovil
                val dxomark = runCatching {
                    rateLimiter.acquire()
                    dxomarkCameraDetails.fetch(afterPhoneArena)
                }.onFailure { Log.w(TAG, "DXOMARK camera tests недоступны для $id", it) }.getOrNull()
                if (dxomark != null) {
                    val meta = StreamCatalogMeta(
                        source = "DXOMARK",
                        sourceId = "dxomark-measured",
                        sourceName = "DXOMARK (лабораторные тесты камеры)",
                        sourceKind = SourceKind.MEASURED.name,
                        updatedAt = LocalDate.now().toString()
                    )
                    CatalogIngestor.ingestBatch(
                        listOf(dxomark), meta, SourceKind.MEASURED,
                        "DXOMARK (лабораторные тесты камеры)", repo
                    )
                    Log.i(TAG, "DXOMARK camera $id: получены лабораторные результаты")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Не удалось загрузить характеристики для $id", e)
            } finally {
                enrichmentAttempts[id] = System.currentTimeMillis()
                enrichmentInFlight.remove(id)
                _enrichingDeviceIds.value = _enrichingDeviceIds.value - id
            }
        }
    }

    fun enrichDevices(ids: List<String>) {
        ids.distinct().forEach(::enrichDevice)
    }

    fun devicesBySeries(brand: String, series: String): Flow<List<Device>> =
        flow { emit(repo.devicesBySeries(brand, series, 20)) }.flowOn(Dispatchers.IO)

    fun findRecommendations(criteria: FinderCriteria): Flow<List<FinderResult>> = flow {
        val currentScoring = scoring.value
        val total = repo.deviceCount()
        emit(
            SmartphoneFinder.findTopStreaming(
                totalRows = total,
                loadBatch = { offset, limit -> repo.loadDeviceBatch(offset, limit) },
                criteria = criteria,
                scoring = currentScoring,
                limit = 10
            )
        )
    }.flowOn(Dispatchers.Default)

    fun pagedRatings(
        kind: RatingKind, ascending: Boolean, brands: Set<String>,
        yearFrom: Int?, minPrice: Int?, maxPrice: Int?
    ): Flow<PagingData<RatedDevice>> = flow {
        repo.ensureRatingIndex(kind, scoring.value)
        emitAll(repo.pagedRatings(kind, ascending, brands, yearFrom, minPrice, maxPrice))
    }.flowOn(Dispatchers.IO)

    private suspend fun refreshCatalogMetadata() = withContext(Dispatchers.IO) {
        _catalogBrands.value = repo.brands()
        _catalogMaxYear.value = maxOf(repo.maxYear(), java.time.LocalDate.now().year)
    }

    fun say(text: String) {
        messages.tryEmit(text)
    }

    // ---------- Синхронизация ----------

    fun sync(silent: Boolean = false) {
        viewModelScope.launch {
            val url = settingsRepo.settings.first().remoteUrl
            if (url.isBlank()) {
                if (!silent) say("Удалённый источник не настроен — используется встроенная база. Адрес можно указать в настройках.")
                return@launch
            }
            refreshing.value = true
            try {
                var meta = StreamCatalogMeta()
                var changed = 0
                var rejected = 0
                withRetry {
                    rateLimiter.acquire()
                    remote.fetchStream(
                        url = url,
                        onMeta = { meta = it },
                        onBatch = { batch ->
                            val counts = CatalogIngestor.ingestBatch(batch, meta, SourceKind.AGGREGATOR, "Удалённый каталог", repo)
                            changed += counts.first
                            rejected += counts.second
                        },
                        onSocs = { batch ->
                            val merged = mergeSocs(_socs.value, batch)
                            _socs.value = merged
                            withContext(Dispatchers.IO) {
                                java.io.File(getApplication<Application>().filesDir, SOC_CACHE).writeText(
                                    json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Soc.serializer()), merged)
                                )
                            }
                        }
                    )
                }
                say(if (changed + rejected == 0) "Каталог уже актуален или не содержит новых записей" else "Обновлено: $changed, отклонено: $rejected")
                settingsRepo.setLastSync(System.currentTimeMillis())
                refreshCatalogMetadata()
            } catch (e: Exception) {
                Log.w(TAG, "Синхронизация не удалась", e)
                say("Не удалось обновить: ${e.message ?: "нет соединения"}. Показаны сохранённые данные.")
            } finally {
                refreshing.value = false
            }
        }
    }

    fun importCatalog(uri: Uri) {
        viewModelScope.launch {
            try {
                var meta = StreamCatalogMeta()
                var changed = 0
                var rejected = 0
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        StreamingCatalogReader.read(
                            input = input,
                            json = json,
                            onMeta = { meta = it },
                            onDevices = { batch ->
                                val counts = CatalogIngestor.ingestBatch(batch, meta, SourceKind.MANUAL, "Импорт из файла", repo)
                                changed += counts.first
                                rejected += counts.second
                            },
                            onSocs = { batch -> _socs.value = mergeSocs(_socs.value, batch) }
                        )
                    } ?: error("Не удалось открыть файл")
                }
                refreshCatalogMetadata()
                say("Импорт завершён: обновлено $changed, отклонено $rejected")
            } catch (e: Exception) {
                Log.w(TAG, "Импорт не удался", e)
                say("Ошибка импорта: ${e.message ?: "неверный формат файла"}")
            }
        }
    }

    private suspend fun ingest(payload: CatalogPayload, defaultKind: SourceKind, defaultName: String): String {
        if (payload.socs.isNotEmpty()) {
            val merged = withContext(Dispatchers.IO) {
                val all = mergeSocs(_socs.value, payload.socs)
                runCatching {
                    java.io.File(getApplication<Application>().filesDir, SOC_CACHE)
                        .writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Soc.serializer()), all))
                }
                all
            }
            _socs.value = merged
        }
        return CatalogIngestor.ingest(payload, defaultKind, defaultName, devices.value, repo)
    }

    private fun loadCachedSocs(): List<Soc> = runCatching {
        val f = java.io.File(getApplication<Application>().filesDir, SOC_CACHE)
        if (f.exists()) json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Soc.serializer()), f.readText())
        else emptyList()
    }.getOrDefault(emptyList())

    private fun socKey(n: String) = n.lowercase().filter { it.isLetterOrDigit() }

    /** Reject parser artefacts such as table headings ("Beta") before they can influence rankings. */
    private fun plausibleSocName(name: String): Boolean {
        val n = name.trim()
        if (n.length !in 5..100) return false
        return Regex("(?i)(Snapdragon|Dimensity|Helio|Exynos|Tensor|Kirin|Unisoc|Apple\\s+A\\d|Bionic|A\\d{2}\\s+Bionic|Spreadtrum|T[0-9]{3,4}|SC[0-9]{5})")
            .containsMatchIn(n)
    }

    /** Чипы из обновления дополняют встроенные: у совпавших обновляется индекс класса, остальные добавляются. */
    private fun mergeSocs(base: List<Soc>, extra: List<Soc>): List<Soc> {
        val byKey = LinkedHashMap<String, Soc>()
        base.filter { plausibleSocName(it.name) }.forEach { byKey[socKey(it.name)] = it }
        for (e in extra) {
            if (!plausibleSocName(e.name)) continue
            val k = socKey(e.name)
            val old = byKey[k]
            byKey[k] = if (old == null) e else old.copy(
                vendor = e.vendor.takeIf { it != "Другой" } ?: old.vendor,
                nm = e.nm.takeIf { it > 0 } ?: old.nm,
                cores = e.cores.takeIf { it > 0 } ?: old.cores,
                cpu = e.cpu.takeIf { it != "Нет данных" && it.isNotBlank() } ?: old.cpu,
                gpu = e.gpu.takeIf { it != "Нет данных" && it.isNotBlank() } ?: old.gpu,
                year = e.year.takeIf { it > 0 } ?: old.year,
                classIndex = e.classIndex.takeIf { it > 0 } ?: old.classIndex,
                note = e.note?.takeIf { it.isNotBlank() } ?: old.note
            )
        }
        return byKey.values.toList()
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val backup = UserBackup(userData.value.values.toList(), savedComparisons.value)
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                        it.write(json.encodeToString(UserBackup.serializer(), backup))
                    } ?: error("Не удалось создать файл")
                }
                say("Резервная копия сохранена")
            } catch (e: Exception) {
                say("Ошибка экспорта: ${e.message}")
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: error("Не удалось открыть файл")
                }
                val backup = json.decodeFromString(UserBackup.serializer(), text)
                repo.restoreBackup(backup.user, backup.comparisons)
                say("Данные восстановлены")
            } catch (e: Exception) {
                say("Ошибка восстановления: ${e.message ?: "неверный формат файла"}")
            }
        }
    }

    // ---------- Пользовательские данные ----------

    fun toggleFavorite(id: String) = viewModelScope.launch {
        repo.setFavorite(id, userData.value[id]?.favorite != true)
    }

    fun toggleOwned(id: String) = viewModelScope.launch {
        repo.setOwned(id, userData.value[id]?.owned != true)
    }

    fun toggleWishlist(id: String) = viewModelScope.launch {
        repo.setWishlist(id, userData.value[id]?.wishlist != true)
    }

    fun saveNote(id: String, note: String) = viewModelScope.launch {
        repo.setNote(id, note)
        say("Заметка сохранена")
    }

    fun markViewed(id: String) = viewModelScope.launch {
        repo.markViewed(id, System.currentTimeMillis())
    }

    fun clearHistory() = viewModelScope.launch {
        repo.clearHistory()
        settingsRepo.setHistory(emptyList())
        say("История очищена")
    }

    // ---------- Сравнение ----------

    fun toggleCompare(id: String) {
        val current = settings.value.compareIds
        when {
            id in current -> setCompare(current - id)
            current.size >= MAX_COMPARE -> say("В сравнении может быть не больше $MAX_COMPARE устройств")
            else -> setCompare(current + id)
        }
    }

    fun addToCompare(ids: List<String>) {
        val merged = (settings.value.compareIds + ids).distinct().take(MAX_COMPARE)
        setCompare(merged)
    }

    fun setCompare(ids: List<String>) {
        viewModelScope.launch { settingsRepo.setCompare(ids) }
    }

    fun saveComparison(name: String) {
        val ids = settings.value.compareIds
        if (ids.size < 2) {
            say("Добавьте минимум два устройства")
            return
        }
        viewModelScope.launch {
            repo.saveComparison(name.ifBlank { "Сравнение" }, ids, System.currentTimeMillis())
            say("Сравнение сохранено")
        }
    }

    fun deleteComparison(id: Long) {
        viewModelScope.launch { repo.deleteComparison(id) }
    }

    // ---------- Поиск ----------

    fun recordSearch(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        viewModelScope.launch {
            val updated = (listOf(q) + settings.value.searchHistory.filter { !it.equals(q, ignoreCase = true) }).take(12)
            settingsRepo.setHistory(updated)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { settingsRepo.setHistory(emptyList()) }
    }

    // ---------- Настройки ----------

    fun setUiStyle(v: com.devicebase.data.settings.UiStyle) = viewModelScope.launch { settingsRepo.setUiStyle(v) }
    fun setInkColorful(v: Boolean) = viewModelScope.launch { settingsRepo.setInkColorful(v) }
    fun setTheme(v: ThemeMode) = viewModelScope.launch { settingsRepo.setTheme(v) }
    fun setDynamicColor(v: Boolean) = viewModelScope.launch { settingsRepo.setDynamicColor(v) }
    fun setAccent(v: Int) = viewModelScope.launch { settingsRepo.setAccent(v) }
    fun setCompact(v: Boolean) = viewModelScope.launch { settingsRepo.setCompact(v) }
    fun setAnimations(v: Boolean) = viewModelScope.launch { settingsRepo.setAnimations(v) }
    fun setLightMode(v: Boolean) = viewModelScope.launch { settingsRepo.setLightMode(v) }
    fun setImperial(v: Boolean) = viewModelScope.launch { settingsRepo.setImperial(v) }
    fun setAutoSync(v: Boolean) = viewModelScope.launch {
        settingsRepo.setAutoSync(v)
        SyncWorker.schedule(getApplication(), v && !watch)
    }
    fun setRemoteUrl(v: String) = viewModelScope.launch { settingsRepo.setRemoteUrl(v) }
}

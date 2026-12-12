package com.devicebase.presentation

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.devicebase.data.local.AppDatabase
import com.devicebase.data.remote.AppJson
import com.devicebase.data.remote.HttpCatalogSource
import com.devicebase.data.remote.SeedLoader
import com.devicebase.data.source.CatalogMerger
import com.devicebase.data.source.Normalizer
import com.devicebase.data.source.RateLimiter
import com.devicebase.data.source.SourceInfo
import com.devicebase.data.source.SourceKind
import com.devicebase.data.source.SourceResult
import com.devicebase.data.source.Validator
import com.devicebase.data.source.withRetry
import com.devicebase.data.repository.DeviceRepository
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
import com.devicebase.domain.usecase.Scoring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.LocalDate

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

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val json = AppJson.instance
    private val db = AppDatabase.get(app)
    val repo = DeviceRepository(db.deviceDao(), db.userDao(), db.comparisonDao(), json)
    private val settingsRepo = SettingsRepository(app)
    private val remote = HttpCatalogSource(json)
    private val rateLimiter = RateLimiter(2_000)

    val settings: StateFlow<AppSettings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _socs = MutableStateFlow<List<Soc>>(emptyList())
    val socs: StateFlow<List<Soc>> = _socs

    val scoring: StateFlow<Scoring> = _socs
        .map { list -> Scoring(list.associateBy { it.name }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Scoring(emptyMap()))

    val devices: StateFlow<List<Device>> =
        repo.devices.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val userData: StateFlow<Map<String, UserData>> =
        repo.userData.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val savedComparisons: StateFlow<List<SavedComparison>> =
        repo.savedComparisons.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _status = MutableStateFlow<LoadStatus>(LoadStatus.Loading)
    val status: StateFlow<LoadStatus> = _status

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val refreshing = MutableStateFlow(false)

    val filter = MutableStateFlow(CatalogFilter())
    val ratingKind = MutableStateFlow(RatingKind.OVERALL)
    /** 0 — любая цена, 1 — до 500 \$, 2 — 500–900 \$, 3 — от 900 \$ */
    val ratingBand = MutableStateFlow(0)
    val sort = MutableStateFlow(SortOption.NEWEST)

    val catalog: StateFlow<List<Device>> = combine(devices, filter, sort, scoring, socs) { devs, f, s, sc, socList ->
        CatalogLogic.apply(devs, f, s, sc, socList.associateBy { it.name })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        loadInitial()
    }

    fun loadInitial() {
        viewModelScope.launch {
            _status.value = LoadStatus.Loading
            try {
                val seed = withContext(Dispatchers.IO) { SeedLoader.load(getApplication(), json) }
                _socs.value = seed.socs
                if (repo.deviceCount() == 0 || settingsRepo.seedVersion() < seed.version) {
                    repo.upsertDevices(seed.devices)
                    settingsRepo.setSeedVersion(seed.version)
                }
                _status.value = LoadStatus.Ready
                if (settingsRepo.settings.first().autoSync) sync(silent = true)
            } catch (e: Exception) {
                _status.value = LoadStatus.Error(e.message ?: "Не удалось загрузить каталог")
            }
        }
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
                val payload = withRetry { rateLimiter.acquire(); remote.fetch(url) }
                if (payload.devices.isEmpty()) {
                    say("Источник ответил, но не прислал устройств")
                } else {
                    say(ingest(payload, SourceKind.AGGREGATOR, "Удалённый каталог"))
                    settingsRepo.setLastSync(System.currentTimeMillis())
                }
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
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: error("Не удалось открыть файл")
                }
                val payload = json.decodeFromString(CatalogPayload.serializer(), text)
                say(ingest(payload, SourceKind.MANUAL, "Импорт из файла"))
            } catch (e: Exception) {
                Log.w(TAG, "Импорт не удался", e)
                say("Ошибка импорта: ${e.message ?: "неверный формат файла"}")
            }
        }
    }

    /**
     * Общий путь для любых внешних данных: нормализация → проверка → слияние с локальной базой по приоритету источников.
     * Возвращает сообщение для пользователя.
     */
    private suspend fun ingest(payload: CatalogPayload, defaultKind: SourceKind, defaultName: String): String {
        val kind = SourceKind.parse(payload.sourceKind, defaultKind)
        val name = payload.sourceName.ifBlank { defaultName }
        val id = payload.sourceId.ifBlank { name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }.ifBlank { "source" }
        val date = payload.updatedAt.ifBlank { LocalDate.now().toString() }

        val normalized = payload.devices.map { raw ->
            val d = Normalizer.normalize(raw)
            d.copy(sources = (d.sources + name).distinct(), updatedAt = d.updatedAt ?: date)
        }
        val (valid, rejected) = normalized.partition { d ->
            val problems = Validator.validate(d)
            if (problems.isNotEmpty()) Log.w(TAG, "Отклонено ${d.id}: ${problems.joinToString()}")
            problems.isEmpty()
        }

        val current = devices.value
        val currentById = current.associateBy { it.id }
        val merged = withContext(Dispatchers.Default) {
            CatalogMerger.merge(
                listOf(
                    SourceResult(SourceInfo("local", "Локальная база", SourceKind.LOCAL), current),
                    SourceResult(SourceInfo(id, name, kind), valid)
                )
            )
        }
        merged.conflicts.forEach {
            Log.i(TAG, "Расхождение ${it.deviceId}.${it.field}: оставлено ${it.keptValue} (${it.keptSource}), отброшено ${it.droppedValue} (${it.droppedSource})")
        }
        val changed = merged.devices.filter { it != currentById[it.id] }
        if (changed.isNotEmpty()) repo.upsertDevices(changed)

        return buildString {
            append("Обновлено устройств: ${changed.size}")
            if (rejected.isNotEmpty()) append(", отклонено при проверке: ${rejected.size}")
            if (merged.conflicts.isNotEmpty()) append(", расхождений между источниками: ${merged.conflicts.size}")
            if (changed.isEmpty() && rejected.isEmpty()) append(" — данные уже актуальны")
        }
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

    fun setTheme(v: ThemeMode) = viewModelScope.launch { settingsRepo.setTheme(v) }
    fun setDynamicColor(v: Boolean) = viewModelScope.launch { settingsRepo.setDynamicColor(v) }
    fun setAccent(v: Int) = viewModelScope.launch { settingsRepo.setAccent(v) }
    fun setCompact(v: Boolean) = viewModelScope.launch { settingsRepo.setCompact(v) }
    fun setAnimations(v: Boolean) = viewModelScope.launch { settingsRepo.setAnimations(v) }
    fun setImperial(v: Boolean) = viewModelScope.launch { settingsRepo.setImperial(v) }
    fun setAutoSync(v: Boolean) = viewModelScope.launch { settingsRepo.setAutoSync(v) }
    fun setRemoteUrl(v: String) = viewModelScope.launch { settingsRepo.setRemoteUrl(v) }
}

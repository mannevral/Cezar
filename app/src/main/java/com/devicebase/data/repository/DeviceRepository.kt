package com.devicebase.data.repository

import com.devicebase.data.local.ComparisonDao
import com.devicebase.data.local.DeviceDao
import com.devicebase.data.local.DeviceEntity
import com.devicebase.data.local.BrandCountRow
import com.devicebase.data.local.SocDeviceCountRow
import com.devicebase.data.local.DeviceRatingEntity
import com.devicebase.data.local.RatingCacheStateEntity
import com.devicebase.data.local.SavedComparisonEntity
import com.devicebase.data.local.UserDao
import com.devicebase.data.local.UserDataEntity
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.CatalogFilter
import com.devicebase.domain.model.SortOption
import com.devicebase.domain.usecase.RatingKind
import com.devicebase.domain.usecase.Scoring
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.devicebase.domain.model.SavedComparison
import com.devicebase.domain.model.UserData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class DeviceRepository(
    private val deviceDao: DeviceDao,
    private val userDao: UserDao,
    private val comparisonDao: ComparisonDao,
    private val json: Json
) {
    private val ratingBuildMutex = Mutex()
    private val latestRatingScoringKeys = ConcurrentHashMap<String, Int>()
    private val ratingAlgorithmVersion = 7
    // Do not retain a second 100k-entry cache of both JSON strings and decoded objects.
    // The StateFlow already owns the active domain snapshot; a duplicate cache only increases heap use.
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val devices: Flow<List<Device>> = deviceDao.observeAll().debounce(400).map { list ->
        list.mapNotNull { e ->
            runCatching { json.decodeFromString(Device.serializer(), e.json) }.getOrNull()
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    val userData: Flow<Map<String, UserData>> = userDao.observeAll().map { list ->
        list.associate { it.deviceId to it.toDomain() }
    }

    val savedComparisons: Flow<List<SavedComparison>> = comparisonDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    /** Добавляет/обновляет устройства каталога. Данные пользователя при этом не затрагиваются. */
    suspend fun upsertDevices(devices: List<Device>) {
        if (devices.isEmpty()) return
        ratingBuildMutex.withLock {
            // Any catalog mutation invalidates materialized ranking indexes, but only
            // pay the DELETE cost once if an index actually exists.
            if (deviceDao.hasRatingCache()) {
                deviceDao.clearRatings()
                deviceDao.clearRatingStates()
            }
            devices.chunked(200).forEach { batch ->
                deviceDao.upsertAll(batch.map { it.toEntity() })
            }
        }
    }

    fun pagedDevices(filter: CatalogFilter, sort: SortOption): kotlinx.coroutines.flow.Flow<PagingData<Device>> {
        val os = when (filter.os) { "Android" -> "Android"; "iOS" -> "iOS"; else -> "" }
        return Pager(
            config = PagingConfig(pageSize = 50, prefetchDistance = 15, initialLoadSize = 60, maxSize = 250, enablePlaceholders = false)
        ) {
            deviceDao.paging(
                query = filter.query.trim().lowercase(),
                brandsCsv = filter.brands.joinToString(","),
                yearFrom = filter.yearFrom,
                maxPrice = filter.maxPriceUsd,
                minInches = filter.minInches,
                maxInches = filter.maxInches,
                minRefresh = filter.minRefreshHz,
                minRam = filter.minRamGb,
                minStorage = filter.minStorageGb,
                minBattery = filter.minBatteryMah,
                minWired = filter.minWiredW?.toDouble(),
                onlyIp = filter.onlyIp,
                only5g = filter.only5g,
                onlyWireless = filter.onlyWireless,
                osFilter = os,
                framesCsv = filter.frames.joinToString(","),
                socVendorsCsv = filter.socVendors.joinToString(","),
                resolutionMin = filter.resolutionMinHeight,
                sort = sort.name
            )
        }.flow.map { page ->
            page.map { row ->
                runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrElse {
                    Device(id = row.id, brand = row.brand, name = row.name, year = row.year)
                }
            }
        }
    }

    fun pagedBrand(brand: String, series: String?, year: Int?): Flow<PagingData<Device>> =
        Pager(
            config = PagingConfig(pageSize = 50, prefetchDistance = 15, initialLoadSize = 60, maxSize = 250, enablePlaceholders = false)
        ) { deviceDao.brandPaging(brand, series, year) }.flow.map { page ->
            page.map { row ->
                runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrElse {
                    Device(id = row.id, brand = row.brand, name = row.name, year = row.year)
                }
            }
        }

    suspend fun brandSeries(brand: String): List<String> = deviceDao.brandSeries(brand)
    suspend fun brandYears(brand: String): List<Int> = deviceDao.brandYears(brand)
    suspend fun brandDeviceCount(brand: String): Int = deviceDao.brandDeviceCount(brand)

    suspend fun socDeviceCounts(): List<SocDeviceCountRow> = deviceDao.socDeviceCounts()

    fun pagedSocDevices(soc: String): Flow<PagingData<Device>> = Pager(
        config = PagingConfig(pageSize = 50, prefetchDistance = 15, initialLoadSize = 60, maxSize = 250, enablePlaceholders = false)
    ) { deviceDao.socPaging(soc) }.flow.map { page ->
        page.map { row ->
            runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrElse {
                Device(id = row.id, brand = row.brand, name = row.name, year = row.year)
            }
        }
    }

    suspend fun loadDeviceBatch(offset: Int, limit: Int): List<Device> =
        deviceDao.pageAll(offset, limit).map { row ->
            runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrElse {
                Device(id = row.id, brand = row.brand, name = row.name, year = row.year)
            }
        }

    /** Removes obsolete rows from the previous full catalog after a complete seed import. */
    suspend fun pruneStaleCatalogDevices(retainedIds: Set<String>): Int {
        val staleIds = deviceDao.catalogDeviceIds().filterNot { it in retainedIds }
        var removed = 0
        staleIds.chunked(500).forEach { batch -> removed += deviceDao.deleteDevices(batch) }
        if (removed > 0) {
            deviceDao.clearRatings()
            deviceDao.clearRatingStates()
        }
        return removed
    }

    suspend fun pruneUnsupportedDevices(): Int {
        val removed = deviceDao.deleteUnsupportedDevices()
        if (removed > 0) {
            deviceDao.clearRatings()
            deviceDao.clearRatingStates()
        }
        return removed
    }

    suspend fun brands(): List<String> = deviceDao.brands()
    suspend fun maxYear(): Int = deviceDao.maxYear()
    suspend fun brandCounts(): List<BrandCountRow> = deviceDao.brandCounts()

    suspend fun topNewest(limit: Int): List<Device> = deviceDao.topNewest(limit).mapNotNull { row ->
        runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrNull()
    }

    suspend fun topRated(kind: RatingKind, scoring: Scoring, limit: Int): List<Device> {
        ensureRatingIndex(kind, scoring)
        return deviceDao.topRatingRows(kind.name, limit).mapNotNull { row ->
            runCatching { json.decodeFromString(Device.serializer(), row.device.json) }.getOrNull()
        }
    }

    data class RatedDevice(val device: Device, val value: Double)

    /** Build the selected rating index incrementally; only one small decoded batch exists at a time. */
    suspend fun ensureRatingIndex(kind: RatingKind, scoring: Scoring) {
        val scoringKey = 31 * scoring.cacheKey() + ratingAlgorithmVersion
        // A slider can produce several scoring snapshots in quick succession. Mark the
        // newest request before waiting for the mutex so an older queued build cannot
        // finish last and leave a stale ranking behind.
        latestRatingScoringKeys[kind.name] = scoringKey
        ratingBuildMutex.withLock {
            if (latestRatingScoringKeys[kind.name] != scoringKey) return@withLock
            val total = deviceDao.count()
            val cached = deviceDao.ratingCacheState(kind.name)
            if (cached?.deviceCount == total && cached.scoringKey == scoringKey) return@withLock
            deviceDao.clearRatingsForKind(kind.name)
            deviceDao.clearRatingStateForKind(kind.name)
            var offset = 0
            while (offset < total) {
                if (latestRatingScoringKeys[kind.name] != scoringKey) {
                    deviceDao.clearRatingsForKind(kind.name)
                    deviceDao.clearRatingStateForKind(kind.name)
                    return@withLock
                }
                val rows = deviceDao.pageAll(offset, 200)
                if (rows.isEmpty()) break
                val ratings = rows.mapNotNull { row ->
                    runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrNull()
                        ?.let { device -> scoring.rating(device, kind)?.let { DeviceRatingEntity(kind.name, device.id, it) } }
                }
                if (ratings.isNotEmpty()) deviceDao.upsertRatings(ratings)
                offset += rows.size
            }
            if (latestRatingScoringKeys[kind.name] != scoringKey) {
                deviceDao.clearRatingsForKind(kind.name)
                deviceDao.clearRatingStateForKind(kind.name)
                return@withLock
            }
            deviceDao.setRatingCacheState(RatingCacheStateEntity(kind.name, total, scoringKey))
        }
    }

    fun pagedRatings(
        kind: RatingKind, ascending: Boolean, brands: Set<String>,
        yearFrom: Int?, minPrice: Int?, maxPrice: Int?
    ): Flow<PagingData<RatedDevice>> = Pager(
        config = PagingConfig(pageSize = 50, prefetchDistance = 15, initialLoadSize = 60, maxSize = 250, enablePlaceholders = false)
    ) {
        deviceDao.ratingPaging(kind.name, ascending, brands.joinToString(","), yearFrom, minPrice, maxPrice)
    }.flow.map { page ->
        page.map { row ->
            RatedDevice(
                device = runCatching { json.decodeFromString(Device.serializer(), row.device.json) }.getOrNull()
                    ?: Device(id = row.device.id, brand = row.device.brand, name = row.device.name, year = row.device.year),
                value = row.ratingValue
            )
        }
    }

    fun observeDevice(id: String): Flow<Device?> = deviceDao.observeById(id).map { row ->
        row?.let { runCatching { json.decodeFromString(Device.serializer(), it.json) }.getOrNull() }
    }

    suspend fun devicesBySeries(brand: String, series: String, limit: Int = 20): List<Device> =
        deviceDao.devicesBySeries(brand, series, limit).mapNotNull { row ->
            runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrNull()
        }

    suspend fun findDevices(ids: List<String>): List<Device> {
        val orderedIds = ids.distinct()
        if (orderedIds.isEmpty()) return emptyList()
        val byId = deviceDao.findByIds(orderedIds).mapNotNull { row ->
            runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrNull()
        }.associateBy { it.id }
        return orderedIds.mapNotNull { byId[it] }
    }

    suspend fun deviceCount(): Int = deviceDao.count()

    private suspend fun update(id: String, block: (UserData) -> UserData) {
        val current = userDao.get(id)?.toDomain() ?: UserData(deviceId = id)
        userDao.upsert(block(current).toEntity())
    }

    suspend fun setFavorite(id: String, value: Boolean) = update(id) { it.copy(favorite = value) }
    suspend fun setOwned(id: String, value: Boolean) = update(id) { it.copy(owned = value) }
    suspend fun setWishlist(id: String, value: Boolean) = update(id) { it.copy(wishlist = value) }
    suspend fun setNote(id: String, note: String) = update(id) { it.copy(note = note) }
    suspend fun markViewed(id: String, now: Long) = update(id) { it.copy(lastViewed = now) }
    suspend fun clearHistory() = userDao.clearHistory()

    suspend fun saveComparison(name: String, ids: List<String>, now: Long): Long =
        comparisonDao.insert(SavedComparisonEntity(name = name, deviceIds = ids.joinToString(","), createdAt = now))

    suspend fun deleteComparison(id: Long) = comparisonDao.delete(id)

    suspend fun restoreBackup(user: List<UserData>, comparisons: List<SavedComparison>) {
        userDao.upsertAll(user.map { it.toEntity() })
        comparisonDao.insertAll(comparisons.map {
            SavedComparisonEntity(name = it.name, deviceIds = it.deviceIds.joinToString(","), createdAt = it.createdAt)
        })
    }

    private fun Device.toEntity() =
        DeviceEntity(
            id = id, brand = brand, name = name, year = year,
            json = json.encodeToString(Device.serializer(), this),
            launchPriceUsd = launchPriceUsd, displayInches = displayInches, refreshHz = refreshHz,
            maxRam = maxRam, maxStorage = maxStorage, batteryMah = batteryMah,
            wiredW = wiredW, wirelessW = wirelessW, ip = ip, has5g = has5g,
            os = os, frame = frame, resolution = resolution, antutu = antutu,
            nrScore = nrScore, nrPerformance = nrPerformance, nrCamera = nrCamera,
            mainCameraMp = mainCameraMp, soc = soc,
            searchText = buildString {
                append(brand).append(' ').append(name).append(' ').append(series).append(' ')
                append(soc).append(' ').append(os).append(' ').append(panel).append(' ').append(resolution).append(' ')
                append(year).append(' ').append(refreshHz ?: "").append("hz ").append(batteryMah).append("mah ")
                append(displayInches).append("inch ").append(weightG).append("g ")
                append(ramGb.joinToString(" ")).append(' ').append(storageGb.joinToString(" ")).append(' ')
                append(cameras.joinToString(" ")).append(' ').append(ip ?: "").append(' ').append(usb ?: "").append(' ')
                append(frame ?: "").append(' ').append(id.replace('-', ' '))
            }.lowercase(),
            series = series
        )
}

fun UserDataEntity.toDomain() = UserData(deviceId, favorite, owned, wishlist, note, lastViewed)

fun UserData.toEntity() = UserDataEntity(deviceId, favorite, owned, wishlist, note, lastViewed)

fun SavedComparisonEntity.toDomain() = SavedComparison(
    id = id,
    name = name,
    deviceIds = deviceIds.split(",").filter { it.isNotBlank() },
    createdAt = createdAt
)

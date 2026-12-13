package com.devicebase.data.repository

import com.devicebase.data.local.ComparisonDao
import com.devicebase.data.local.DeviceDao
import com.devicebase.data.local.DeviceEntity
import com.devicebase.data.local.SavedComparisonEntity
import com.devicebase.data.local.UserDao
import com.devicebase.data.local.UserDataEntity
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.CatalogFilter
import com.devicebase.domain.model.SortOption
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.paging.filter
import kotlinx.coroutines.flow.map
import com.devicebase.domain.model.SavedComparison
import com.devicebase.domain.model.UserData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

class DeviceRepository(
    private val deviceDao: DeviceDao,
    private val userDao: UserDao,
    private val comparisonDao: ComparisonDao,
    private val json: Json
) {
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
        // Keep SQLite bind/transaction sizes bounded for imports containing tens of thousands of rows.
        devices.chunked(200).forEach { batch ->
            deviceDao.upsertAll(batch.map { it.toEntity() })
        }
    }

    fun pagedDevices(filter: CatalogFilter, sort: SortOption): kotlinx.coroutines.flow.Flow<PagingData<Device>> {
        val os = when (filter.os) { "Android" -> "Android"; "iOS" -> "iOS"; else -> "" }
        return Pager(
            config = PagingConfig(pageSize = 50, prefetchDistance = 15, initialLoadSize = 60, enablePlaceholders = false)
        ) {
            deviceDao.paging(
                query = filter.query.trim(),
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
                resolutionMin = filter.resolutionMinHeight,
                sort = sort.name
            )
        }.flow.map { page ->
            page.map { row ->
                runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrNull()
            }.filter { it != null }.map { it!! }
        }
    }

    suspend fun brands(): List<String> = deviceDao.brands()
    suspend fun maxYear(): Int = deviceDao.maxYear()

    suspend fun findDevices(ids: List<String>): List<Device> {
        if (ids.isEmpty()) return emptyList()
        return deviceDao.findByIds(ids.distinct()).mapNotNull { row ->
            runCatching { json.decodeFromString(Device.serializer(), row.json) }.getOrNull()
        }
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
            mainCameraMp = mainCameraMp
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

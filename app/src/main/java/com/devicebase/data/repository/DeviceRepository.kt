package com.devicebase.data.repository

import com.devicebase.data.local.ComparisonDao
import com.devicebase.data.local.DeviceDao
import com.devicebase.data.local.DeviceEntity
import com.devicebase.data.local.SavedComparisonEntity
import com.devicebase.data.local.UserDao
import com.devicebase.data.local.UserDataEntity
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.SavedComparison
import com.devicebase.domain.model.UserData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

class DeviceRepository(
    private val deviceDao: DeviceDao,
    private val userDao: UserDao,
    private val comparisonDao: ComparisonDao,
    private val json: Json
) {
    // Разобранные устройства запоминаются: при каждом обновлении таблицы заново разбираются только изменившиеся строки.
    private val decoded = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Device>>()

    val devices: Flow<List<Device>> = deviceDao.observeAll().map { list ->
        val activeIds = list.mapTo(HashSet(list.size)) { it.id }
        decoded.keys.retainAll(activeIds)
        list.mapNotNull { e ->
            val hit = decoded[e.id]
            if (hit != null && hit.first == e.json) {
                hit.second
            } else {
                runCatching { json.decodeFromString(Device.serializer(), e.json) }.getOrNull()
                    ?.also { decoded[e.id] = e.json to it }
            }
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
        DeviceEntity(id = id, brand = brand, name = name, year = year, json = json.encodeToString(Device.serializer(), this))
}

fun UserDataEntity.toDomain() = UserData(deviceId, favorite, owned, wishlist, note, lastViewed)

fun UserData.toEntity() = UserDataEntity(deviceId, favorite, owned, wishlist, note, lastViewed)

fun SavedComparisonEntity.toDomain() = SavedComparison(
    id = id,
    name = name,
    deviceIds = deviceIds.split(",").filter { it.isNotBlank() },
    createdAt = createdAt
)

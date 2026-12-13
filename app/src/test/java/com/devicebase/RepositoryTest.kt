package com.devicebase

import com.devicebase.data.local.ComparisonDao
import com.devicebase.data.local.DeviceDao
import com.devicebase.data.local.DeviceEntity
import com.devicebase.data.local.SavedComparisonEntity
import com.devicebase.data.local.UserDao
import com.devicebase.data.local.UserDataEntity
import com.devicebase.data.repository.DeviceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeDeviceDao : DeviceDao {
    val state = MutableStateFlow<List<DeviceEntity>>(emptyList())
    override fun observeAll(): Flow<List<DeviceEntity>> = state
    override suspend fun count(): Int = state.value.size
    override suspend fun findByIds(ids: List<String>): List<DeviceEntity> = state.value.filter { it.id in ids }
    override suspend fun upsertAll(items: List<DeviceEntity>) {
        val map = state.value.associateBy { it.id }.toMutableMap()
        items.forEach { map[it.id] = it }
        state.value = map.values.toList()
    }
}

private class FakeUserDao : UserDao {
    val state = MutableStateFlow<List<UserDataEntity>>(emptyList())
    override fun observeAll(): Flow<List<UserDataEntity>> = state
    override suspend fun get(id: String): UserDataEntity? = state.value.firstOrNull { it.deviceId == id }
    override suspend fun upsert(entity: UserDataEntity) {
        state.value = state.value.filter { it.deviceId != entity.deviceId } + entity
    }
    override suspend fun upsertAll(entities: List<UserDataEntity>) {
        entities.forEach { upsert(it) }
    }
    override suspend fun clearHistory() {
        state.value = state.value.map { it.copy(lastViewed = null) }
    }
}

private class FakeComparisonDao : ComparisonDao {
    val state = MutableStateFlow<List<SavedComparisonEntity>>(emptyList())
    private var nextId = 1L
    override fun observeAll(): Flow<List<SavedComparisonEntity>> = state
    override suspend fun insert(entity: SavedComparisonEntity): Long {
        val id = nextId++
        state.value = state.value + entity.copy(id = id)
        return id
    }
    override suspend fun insertAll(entities: List<SavedComparisonEntity>) {
        entities.forEach { insert(it) }
    }
    override suspend fun delete(id: Long) {
        state.value = state.value.filter { it.id != id }
    }
}

class RepositoryTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun repo() = DeviceRepository(FakeDeviceDao(), FakeUserDao(), FakeComparisonDao(), json)

    @Test
    fun devicesRoundTripThroughStorage() = runBlocking {
        val r = repo()
        val original = testDevice("a", brand = "Alpha", name = "One")
        r.upsertDevices(listOf(original))
        val loaded = r.devices.first()
        assertEquals(1, loaded.size)
        assertEquals(original, loaded.first())
        assertEquals(1, r.deviceCount())
    }

    @Test
    fun updatingCatalogReplacesDeviceButKeepsUserData() = runBlocking {
        val r = repo()
        r.upsertDevices(listOf(testDevice("a", battery = 4000)))
        r.setFavorite("a", true)
        r.setNote("a", "купить в январе")
        r.upsertDevices(listOf(testDevice("a", battery = 4500)))
        assertEquals(4500, r.devices.first().single().batteryMah)
        val user = r.userData.first().getValue("a")
        assertTrue(user.favorite)
        assertEquals("купить в январе", user.note)
    }

    @Test
    fun userFlagsAreIndependent() = runBlocking {
        val r = repo()
        r.setFavorite("a", true)
        r.setOwned("a", true)
        r.setWishlist("a", false)
        val u = r.userData.first().getValue("a")
        assertTrue(u.favorite)
        assertTrue(u.owned)
        assertFalse(u.wishlist)
        r.setFavorite("a", false)
        assertFalse(r.userData.first().getValue("a").favorite)
    }

    @Test
    fun viewedHistoryCanBeCleared() = runBlocking {
        val r = repo()
        r.markViewed("a", 123L)
        assertEquals(123L, r.userData.first().getValue("a").lastViewed)
        r.clearHistory()
        assertNull(r.userData.first().getValue("a").lastViewed)
    }

    @Test
    fun savedComparisonsCanBeCreatedAndDeleted() = runBlocking {
        val r = repo()
        val id = r.saveComparison("Флагманы", listOf("a", "b", "c"), 1000L)
        val saved = r.savedComparisons.first()
        assertEquals(1, saved.size)
        assertEquals(listOf("a", "b", "c"), saved.first().deviceIds)
        assertEquals("Флагманы", saved.first().name)
        r.deleteComparison(id)
        assertTrue(r.savedComparisons.first().isEmpty())
    }

    @Test
    fun backupRestoreRecreatesUserData() = runBlocking {
        val source = repo()
        source.setFavorite("a", true)
        source.saveComparison("Тест", listOf("a", "b"), 5L)
        val user = source.userData.first().values.toList()
        val comps = source.savedComparisons.first()

        val target = repo()
        target.restoreBackup(user, comps)
        assertNotNull(target.userData.first()["a"])
        assertTrue(target.userData.first().getValue("a").favorite)
        assertEquals(1, target.savedComparisons.first().size)
    }

    @Test
    fun brokenJsonRowsAreSkippedInsteadOfCrashing() = runBlocking {
        val deviceDao = FakeDeviceDao()
        deviceDao.upsertAll(listOf(DeviceEntity("bad", "X", "Y", 2020, "{not json")))
        val r = DeviceRepository(deviceDao, FakeUserDao(), FakeComparisonDao(), json)
        r.upsertDevices(listOf(testDevice("ok")))
        assertEquals(listOf("ok"), r.devices.first().map { it.id })
    }
}

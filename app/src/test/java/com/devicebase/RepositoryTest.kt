package com.devicebase

import com.devicebase.data.local.ComparisonDao
import com.devicebase.data.local.DeviceDao
import com.devicebase.data.local.DeviceEntity
import com.devicebase.data.local.BrandCountRow
import com.devicebase.data.local.SocDeviceCountRow
import com.devicebase.data.local.DeviceRatingEntity
import com.devicebase.data.local.DeviceRatingRow
import com.devicebase.data.local.RatingCacheStateEntity
import androidx.paging.PagingSource
import com.devicebase.data.local.SavedComparisonEntity
import com.devicebase.data.local.UserDao
import com.devicebase.data.local.UserDataEntity
import com.devicebase.data.repository.DeviceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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
    override suspend fun catalogDeviceIds(): List<String> = state.value.filter { it.json.contains("TechAPI") || it.json.contains("NanoReview") }.map { it.id }
    override suspend fun deleteDevices(ids: List<String>): Int {
        val before = state.value.size
        state.value = state.value.filterNot { it.id in ids }
        return before - state.value.size
    }
    override suspend fun deleteUnsupportedDevices(): Int {
        val allowed = setOf("Apple", "Samsung", "Google", "OnePlus", "Xiaomi", "Redmi", "POCO", "Nothing", "OPPO", "Vivo", "Realme", "iQOO", "Motorola", "Sony", "ASUS", "Huawei", "Honor", "ZTE", "Nubia", "Tecno", "Infinix", "Meizu", "Fairphone", "Sharp", "TCL", "Lenovo")
        val before = state.value.size
        state.value = state.value.filter { row -> allowed.any { it.equals(row.brand, ignoreCase = true) } }
        return before - state.value.size
    }
    override suspend fun findByIds(ids: List<String>): List<DeviceEntity> = state.value.filter { it.id in ids }
    override fun observeById(id: String): Flow<DeviceEntity?> = state.map { rows -> rows.firstOrNull { it.id == id } }
    override suspend fun devicesBySeries(brand: String, series: String, limit: Int): List<DeviceEntity> =
        state.value.filter { it.brand == brand && it.series == series }.sortedByDescending { it.year }.take(limit)
    override suspend fun socDeviceCounts(): List<SocDeviceCountRow> =
        state.value.groupingBy { it.soc }.eachCount().map { SocDeviceCountRow(it.key, it.value) }
    override fun socPaging(soc: String): PagingSource<Int, DeviceEntity> = error("not used in repository unit tests")
    override fun brandPaging(brand: String, series: String?, year: Int?): PagingSource<Int, DeviceEntity> = error("not used in repository unit tests")
    override suspend fun brandSeries(brand: String): List<String> = state.value.filter { it.brand == brand }.map { it.series }.distinct()
    override suspend fun brandYears(brand: String): List<Int> = state.value.filter { it.brand == brand }.map { it.year }.distinct().sortedDescending()
    override suspend fun brandDeviceCount(brand: String): Int = state.value.count { it.brand == brand }
    override suspend fun topNewest(limit: Int): List<DeviceEntity> = state.value.sortedByDescending { it.year }.take(limit)
    override suspend fun brandCounts(): List<BrandCountRow> =
        state.value.groupingBy { it.brand }.eachCount().map { BrandCountRow(it.key, it.value) }
    override suspend fun topRatingRows(kind: String, limit: Int): List<DeviceRatingRow> = emptyList()
    override fun paging(query: String, brandsCsv: String, yearFrom: Int?, maxPrice: Int?, minInches: Double?, maxInches: Double?, minRefresh: Int?, minRam: Int?, minStorage: Int?, minBattery: Int?, minWired: Double?, onlyIp: Boolean, only5g: Boolean, onlyWireless: Boolean, osFilter: String, framesCsv: String, socVendorsCsv: String, resolutionMin: Int?, sort: String): PagingSource<Int, DeviceEntity> = error("not used in repository unit tests")
    override suspend fun brands(): List<String> = state.value.map { it.brand }.distinct()
    override suspend fun maxYear(): Int = state.value.maxOfOrNull { it.year } ?: 0
    override suspend fun pageAll(offset: Int, limit: Int): List<DeviceEntity> = state.value.sortedBy { it.id }.drop(offset).take(limit)
    override suspend fun ratingCacheState(kind: String): RatingCacheStateEntity? = null
    override suspend fun hasRatingCache(): Boolean = false
    override suspend fun clearRatings() {}
    override suspend fun clearRatingStates() {}
    override suspend fun clearRatingsForKind(kind: String) {}
    override suspend fun clearRatingStateForKind(kind: String) {}
    override suspend fun upsertRatings(items: List<DeviceRatingEntity>) {}
    override suspend fun setRatingCacheState(state: RatingCacheStateEntity) {}
    override fun ratingPaging(kind: String, ascending: Boolean, brandsCsv: String, yearFrom: Int?, minPrice: Int?, maxPrice: Int?): PagingSource<Int, DeviceRatingRow> = error("not used in repository unit tests")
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
    fun staleCatalogVariantsAreRemovedButOtherSourcesRemain() = runBlocking {
        val r = repo()
        r.upsertDevices(listOf(
            testDevice("samsung-s25-128", brand = "Samsung", name = "Galaxy S25").copy(sources = listOf("TechAPI")),
            testDevice("samsung-s25-256", brand = "Samsung", name = "Galaxy S25").copy(sources = listOf("NanoReview")),
            testDevice("pixel-online", brand = "Google", name = "Pixel online").copy(sources = listOf("GSMArena"))
        ))
        val removed = r.pruneStaleCatalogDevices(setOf("samsung-s25-256"))
        assertEquals(1, removed)
        assertEquals(setOf("samsung-s25-256", "pixel-online"), r.devices.first().map { it.id }.toSet())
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

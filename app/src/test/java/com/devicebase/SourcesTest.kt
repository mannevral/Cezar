package com.devicebase

import com.devicebase.data.source.CatalogMerger
import com.devicebase.data.source.Normalizer
import com.devicebase.data.source.RateLimiter
import com.devicebase.data.source.SourceInfo
import com.devicebase.data.source.SourceKind
import com.devicebase.data.source.SourceResult
import com.devicebase.data.source.Validator
import com.devicebase.data.source.withRetry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NormalizerTest {

    @Test
    fun resolutionIsBroughtToOneFormat() {
        assertEquals("2400x1080", Normalizer.resolution("1080 x 2400"))
        assertEquals("2400x1080", Normalizer.resolution("1080×2400 pixels"))
        assertEquals("2796x1290", Normalizer.resolution("2796x1290"))
        assertNull(Normalizer.resolution("неизвестно"))
    }

    @Test
    fun numbersAreParsedFromTextWithUnits() {
        assertEquals(5000, Normalizer.batteryMah("5 000 mAh"))
        assertEquals(4610, Normalizer.batteryMah("4610мАч"))
        assertEquals(6.7, Normalizer.inches("6,7″")!!, 0.0001)
        assertEquals(120.0, Normalizer.watts("120W")!!, 0.0001)
        assertNull(Normalizer.batteryMah("нет"))
    }

    @Test
    fun brandAliasesAreUnified() {
        assertEquals("OnePlus", Normalizer.brand("one plus"))
        assertEquals("POCO", Normalizer.brand("Poco"))
        assertEquals("Samsung", Normalizer.brand("Samsung Electronics"))
        assertEquals("Неизвестный", Normalizer.brand("Неизвестный"))
    }

    @Test
    fun normalizeKeepsOtherFields() {
        val d = testDevice("x", brand = "one plus", name = "  13   Pro ").copy(resolution = "1440 x 3168")
        val n = Normalizer.normalize(d)
        assertEquals("OnePlus", n.brand)
        assertEquals("13 Pro", n.name)
        assertEquals("3168x1440", n.resolution)
        assertEquals(d.batteryMah, n.batteryMah)
    }
}

class ValidatorTest {
    @Test
    fun normalDeviceIsValid() {
        assertTrue(Validator.validate(testDevice("ok"), currentYear = 2026).isEmpty())
    }

    @Test
    fun absurdValuesAreRejected() {
        val bad = testDevice("bad", battery = 90000, refresh = 5, weight = 5, year = 1990)
        val problems = Validator.validate(bad, currentYear = 2026)
        assertTrue(problems.size >= 4)
    }

    @Test
    fun missingIndividualSpecificationsDoNotRejectARealPhone() {
        val sparse = testDevice("sparse").copy(
            year = 0, displayInches = 0.0, resolution = "Нет данных",
            batteryMah = 0, weightG = 0, has5g = null
        )
        assertTrue(Validator.validate(sparse, currentYear = 2026).isEmpty())
    }

    @Test
    fun unrecognisedResolutionIsRejected() {
        val bad = testDevice("r").copy(resolution = "Full HD")
        assertTrue(Validator.validate(bad, currentYear = 2026).any { it.contains("разрешение") })
    }
}

class MergerTest {
    private val official = SourceInfo("maker", "Сайт производителя", SourceKind.OFFICIAL)
    private val local = SourceInfo("local", "Локальная база", SourceKind.LOCAL)
    private val aggregator = SourceInfo("agg", "Агрегатор", SourceKind.AGGREGATOR)

    @Test
    fun higherPrioritySourceWinsAndConflictIsRecorded() {
        val fromLocal = testDevice("a", battery = 4000)
        val fromOfficial = testDevice("a", battery = 4500)
        // порядок в списке не важен — решает приоритет
        val result = CatalogMerger.merge(listOf(SourceResult(local, listOf(fromLocal)), SourceResult(official, listOf(fromOfficial))))
        val merged = result.devices.single()
        assertEquals(4500, merged.batteryMah)
        val c = result.conflicts.single { it.field == "batteryMah" }
        assertEquals("4500", c.keptValue)
        assertEquals("maker", c.keptSource)
        assertEquals("4000", c.droppedValue)
        assertEquals("local", c.droppedSource)
        assertEquals("maker", merged.fieldSources["batteryMah"])
    }

    @Test
    fun missingValuesAreFilledFromLowerPrioritySource() {
        val sparse = testDevice("a", price = null, wired = null)
        val full = testDevice("a", price = 700, wired = 67.0)
        val result = CatalogMerger.merge(listOf(SourceResult(official, listOf(sparse)), SourceResult(aggregator, listOf(full))))
        val merged = result.devices.single()
        assertEquals(700, merged.launchPriceUsd)
        assertEquals(67.0, merged.wiredW!!, 0.0)
        assertEquals("agg", merged.fieldSources["launchPriceUsd"])
        assertEquals("maker", merged.fieldSources["batteryMah"])
        assertTrue(result.conflicts.isEmpty())
    }

    @Test
    fun phoneArenaRefreshReplacesItsOwnKeysAndLocalSnapshotCannotRestoreStaleRows() {
        val localDevice = testDevice("honor-90").copy(
            brand = "HONOR",
            name = "90",
            benchmarks = mapOf(
                "phonearena.photoScore" to "159",
                "phonearena.videoScore" to "158",
                "phonearena.model" to "HONOR 90",
                "dxomark.photoScore" to "100"
            ),
            fieldSources = mapOf(
                "phonearena.photoScore" to "phonearena-measured",
                "phonearena.videoScore" to "phonearena-measured",
                "phonearena.model" to "phonearena-measured",
                "dxomark.photoScore" to "dxomark-measured"
            ),
            sources = listOf("PhoneArena camera tests", "DXOMARK camera tests")
        )
        val refreshed = localDevice.copy(
            benchmarks = mapOf(
                "phonearena.photoScore" to "91",
                "phonearena.model" to localDevice.fullName
            ),
            fieldSources = mapOf(
                "phonearena.photoScore" to "phonearena-measured",
                "phonearena.model" to "phonearena-measured"
            ),
            sources = listOf("PhoneArena camera tests")
        )
        val measured = SourceInfo("phonearena-measured", "PhoneArena camera tests", SourceKind.MEASURED)

        val merged = CatalogMerger.merge(
            listOf(SourceResult(local, listOf(localDevice)), SourceResult(measured, listOf(refreshed)))
        ).devices.single()

        assertEquals("91", merged.benchmarks["phonearena.photoScore"])
        assertNull(merged.benchmarks["phonearena.videoScore"])
        assertEquals("100", merged.benchmarks["dxomark.photoScore"])
        assertEquals("phonearena-measured", merged.fieldSources["phonearena.photoScore"])
        assertEquals("dxomark-measured", merged.fieldSources["dxomark.photoScore"])
    }

    @Test
    fun devicesFromDifferentSourcesAreAllKept() {
        val result = CatalogMerger.merge(
            listOf(SourceResult(local, listOf(testDevice("a"))), SourceResult(aggregator, listOf(testDevice("b"))))
        )
        assertEquals(setOf("a", "b"), result.devices.map { it.id }.toSet())
    }

    @Test
    fun equalValuesProduceNoConflict() {
        val result = CatalogMerger.merge(
            listOf(SourceResult(local, listOf(testDevice("a"))), SourceResult(aggregator, listOf(testDevice("a"))))
        )
        assertTrue(result.conflicts.isEmpty())
    }

    @Test
    fun sourcesListsAreCombined() {
        val a = testDevice("a").copy(sources = listOf("Сайт А"), updatedAt = "2026-01-01")
        val b = testDevice("a").copy(sources = listOf("Сайт Б"), updatedAt = "2026-06-01")
        val merged = CatalogMerger.merge(listOf(SourceResult(official, listOf(a)), SourceResult(aggregator, listOf(b)))).devices.single()
        assertTrue(merged.sources.containsAll(listOf("Сайт А", "Сайт Б")))
        assertEquals("2026-06-01", merged.updatedAt)
    }
}

class RetryTest {
    @Test
    fun retriesUntilSuccess() = runBlocking {
        var calls = 0
        val result = withRetry(attempts = 3, baseDelayMs = 1) {
            calls++
            if (calls < 3) error("сбой") else "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, calls)
    }

    @Test
    fun givesUpAfterAllAttempts() = runBlocking {
        var calls = 0
        try {
            withRetry(attempts = 2, baseDelayMs = 1) {
                calls++
                error("сбой $calls")
            }
            fail("ожидалось исключение")
        } catch (e: IllegalStateException) {
            assertEquals("сбой 2", e.message)
        }
        assertEquals(2, calls)
    }

    @Test
    fun rateLimiterSpacesRequests() = runBlocking {
        var now = 1_000L
        val limiter = RateLimiter(50) { now }
        limiter.acquire()
        val start = System.nanoTime()
        now += 100 // с момента прошлого запроса уже прошло больше интервала — ждать не нужно
        limiter.acquire()
        assertTrue((System.nanoTime() - start) / 1_000_000 < 40)
    }
}

class ScoreExplanationTest {
    @Test
    fun contributionsSumToOverallScore() {
        val d = testDevice("e")
        val parts = testScoring.explain(d)
        val sum = parts.sumOf { it.contribution ?: 0.0 }
        assertEquals(testScoring.overall(d), sum, 1e-9)
    }

    @Test
    fun categoriesWithoutDataAreExcludedNotZeroed() {
        val d = testDevice("e", wired = null, updateYears = null)
        val parts = testScoring.explain(d)
        assertNull(parts.first { it.category.name == "CHARGING" }.contribution)
        assertNull(parts.first { it.category.name == "SOFTWARE" }.contribution)
        assertEquals(testScoring.overall(d), parts.sumOf { it.contribution ?: 0.0 }, 1e-9)
    }

    @Test
    fun everyCategoryHasMethodology() {
        assertTrue(testScoring.explain(testDevice("e")).all { it.method.isNotBlank() })
    }
}

package com.devicebase

import com.devicebase.domain.usecase.Category
import com.devicebase.domain.usecase.FactCheckEngine
import com.devicebase.domain.usecase.FactCheckLevel
import com.devicebase.domain.usecase.ComparisonEngine
import com.devicebase.domain.usecase.Focus
import com.devicebase.domain.usecase.FinderCriteria
import com.devicebase.domain.usecase.RatingKind
import com.devicebase.domain.usecase.SmartphoneFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoringTest {

    @Test
    fun batteryScoreScalesWithCapacity() {
        val small = testScoring.score(testDevice("s", battery = 3000), Category.BATTERY)!!
        val big = testScoring.score(testDevice("b", battery = 6000), Category.BATTERY)!!
        assertEquals(50.0, small, 0.01)
        assertEquals(100.0, big, 0.01)
    }

    @Test
    fun chargingIsNullWhenWiredPowerUnknown() {
        assertNull(testScoring.score(testDevice("x", wired = null), Category.CHARGING))
        assertNotNull(testScoring.score(testDevice("y", wired = 30.0), Category.CHARGING))
    }

    @Test
    fun performanceUsesSocClassAndRam() {
        val fast = testScoring.score(testDevice("f", soc = "FastChip", ram = listOf(16)), Category.PERFORMANCE)!!
        val slow = testScoring.score(testDevice("s", soc = "SlowChip", ram = listOf(4)), Category.PERFORMANCE)!!
        assertTrue(fast > slow)
        assertEquals(95 * 0.85 + 15, fast, 0.01)
    }

    @Test
    fun ratingsAreDeterministicAndBounded() {
        val d = testDevice("d")
        for (kind in RatingKind.values()) {
            val v1 = testScoring.rating(d, kind)
            val v2 = testScoring.rating(d, kind)
            assertEquals(v1, v2)
            if (v1 != null && kind != RatingKind.VALUE) assertTrue(v1 in 0.0..100.0)
        }
    }

    @Test
    fun valueRatingNeedsPrice() {
        assertNull(testScoring.value(testDevice("n", price = null)))
        val cheap = testScoring.value(testDevice("c", price = 300))!!
        val dear = testScoring.value(testDevice("e", price = 900))!!
        assertTrue(cheap > dear)
    }

    @Test
    fun compactnessFavoursSmallLightPhones() {
        val compact = testScoring.compactness(testDevice("c", inches = 5.8, weight = 150))
        val big = testScoring.compactness(testDevice("b", inches = 6.9, weight = 230))
        assertTrue(compact > big)
    }

    @Test
    fun ipRankParsing() {
        assertEquals(68.0, testScoring.ipRank("IP68/IP69")!!, 0.0)
        assertEquals(0.0, testScoring.ipRank("Нет")!!, 0.0)
        assertNull(testScoring.ipRank(null))
    }
}

class SparseDeviceScoringTest {
    @Test
    fun unknownSpecificationsDoNotCreateFakeScores() {
        val sparse = testDevice("sparse").copy(
            year = 0, soc = "Нет данных", displayInches = 0.0, resolution = "Нет данных",
            refreshHz = null, panel = "Нет данных", peakNits = null,
            ramGb = emptyList(), storageGb = emptyList(), batteryMah = 0,
            wiredW = null, wirelessW = null, cameras = emptyList(), mainCameraMp = null,
            weightG = 0, thicknessMm = null, ip = null, has5g = null, usb = null
        )
        assertNull(testScoring.score(sparse, Category.DISPLAY))
        assertNull(testScoring.score(sparse, Category.PERFORMANCE))
        assertNull(testScoring.score(sparse, Category.BATTERY))
        assertNull(testScoring.score(sparse, Category.CHARGING))
        assertNull(testScoring.score(sparse, Category.MEMORY))
        assertNull(testScoring.score(sparse, Category.CONNECTIVITY))
        assertNull(testScoring.score(sparse, Category.BODY))
        assertNull(testScoring.rating(sparse, RatingKind.OVERALL))
    }

    @Test
    fun onePerfectCategoryDoesNotQualifyForOverallRanking() {
        val batteryOnly = testDevice("battery-only").copy(
            year = 0, soc = "Нет данных", displayInches = 0.0, resolution = "Нет данных",
            refreshHz = null, panel = "Нет данных", peakNits = null,
            ramGb = emptyList(), storageGb = emptyList(), batteryMah = 6000,
            wiredW = null, wirelessW = null, cameras = emptyList(), mainCameraMp = null,
            weightG = 0, thicknessMm = null, ip = null, has5g = null, usb = null,
            updateYears = null
        )
        assertEquals(100.0, testScoring.score(batteryOnly, Category.BATTERY)!!, 0.01)
        assertFalse(testScoring.hasOverallCoverage(batteryOnly))
        assertNull(testScoring.rating(batteryOnly, RatingKind.OVERALL))
    }
}

class ComparisonTest {

    private val light = testDevice("d1", weight = 170, thickness = 7.5, battery = 4000, wired = 30.0, price = 600)
    private val heavy = testDevice("d2", weight = 220, thickness = 9.0, battery = 5500, wired = 100.0, price = 800)

    private fun row(label: String) =
        ComparisonEngine.compare(listOf(light, heavy), testScoring).rows.first { it.spec.label == label }

    @Test
    fun lowerIsBetterForWeightThicknessAndPrice() {
        assertEquals(setOf(0), row("Вес").best)
        assertEquals(setOf(0), row("Толщина").best)
        assertEquals(setOf(0), row("Цена при выпуске").best)
    }

    @Test
    fun higherIsBetterForBatteryAndCharging() {
        assertEquals(setOf(1), row("Ёмкость аккумулятора").best)
        assertEquals(setOf(1), row("Проводная зарядка").best)
    }

    @Test
    fun nonComparableRowsHaveNoHighlight() {
        assertTrue(row("Год выпуска").best.isEmpty())
        assertTrue(row("Диагональ").best.isEmpty())
    }

    @Test
    fun equalRowsAreMarked() {
        assertTrue(row("Частота обновления").allEqual)
        assertFalse(row("Вес").allEqual)
    }

    @Test
    fun categoryWinnersAreCalculatedPerCategory() {
        val result = ComparisonEngine.compare(listOf(light, heavy), testScoring)
        assertEquals(setOf(1), result.winners.getValue(Category.BATTERY))
        assertEquals(setOf(1), result.winners.getValue(Category.CHARGING))
        assertEquals(setOf(0), result.winners.getValue(Category.BODY))
        assertEquals(result.wins.sum(), result.winners.values.sumOf { it.size })
    }

    @Test
    fun strengthsWeaknessesAndScenarios() {
        val result = ComparisonEngine.compare(listOf(light, heavy), testScoring)
        assertTrue("Автономность" in result.strengths[1])
        assertTrue("Корпус" in result.weaknesses[1])
        assertTrue(result.scenarios.any { it.contains("автономность") && it.contains("Test d2") })
        assertNotNull(result.overallWinner)
    }

    @Test
    fun identicalDevicesProduceTie() {
        val a = testDevice("a")
        val b = testDevice("b")
        val result = ComparisonEngine.compare(listOf(a, b), testScoring)
        assertTrue(result.winners.values.all { it.isEmpty() })
        assertTrue(result.scenarios.isEmpty() || result.scenarios.none { it.contains("автономность") })
    }
}

class FinderTest {

    private val enduring = testDevice("x", soc = "SlowChip", battery = 6000, price = 400)
    private val fast = testDevice("y", soc = "FastChip", battery = 2500, price = 1000, ram = listOf(16))

    private fun weights(vararg pairs: Pair<Focus, Float>): Map<Focus, Float> =
        Focus.values().associateWith { 0f } + pairs.toMap()

    @Test
    fun weightsChangeTheOrder() {
        val byBattery = SmartphoneFinder.find(
            listOf(enduring, fast), FinderCriteria(weights = weights(Focus.BATTERY to 1f)), testScoring
        )
        assertEquals("x", byBattery.first().device.id)
        val byPerformance = SmartphoneFinder.find(
            listOf(enduring, fast), FinderCriteria(weights = weights(Focus.PERFORMANCE to 1f)), testScoring
        )
        assertEquals("y", byPerformance.first().device.id)
    }

    @Test
    fun budgetExcludesMoreExpensiveDevices() {
        val result = SmartphoneFinder.find(
            listOf(enduring, fast), FinderCriteria(budgetUsd = 500), testScoring
        )
        assertEquals(listOf("x"), result.map { it.device.id })
    }

    @Test
    fun brandAndMemoryAreHardRequirements() {
        val other = testDevice("z", brand = "Other", ram = listOf(16))
        val result = SmartphoneFinder.find(
            listOf(enduring, fast, other), FinderCriteria(brands = setOf("Other"), minRamGb = 12), testScoring
        )
        assertEquals(listOf("z"), result.map { it.device.id })
    }

    @Test
    fun resultsExplainWhatIsMetAndMissed() {
        val result = SmartphoneFinder.find(
            listOf(enduring, fast), FinderCriteria(weights = weights(Focus.BATTERY to 1f)), testScoring
        )
        val good = result.first { it.device.id == "x" }
        val bad = result.first { it.device.id == "y" }
        assertTrue(good.met.any { it.startsWith("Автономность") })
        assertTrue(bad.unmet.any { it.startsWith("Автономность") })
        assertTrue(good.summary.isNotBlank())
    }

    @Test
    fun sizePreferenceAddsPenaltyAndNote() {
        val result = SmartphoneFinder.find(
            listOf(enduring), FinderCriteria(minInches = 5.0, maxInches = 6.0), testScoring
        )
        assertTrue(result.single().unmet.any { it.contains("Диагональ") })
    }
}

class FactCheckEngineTest {
    @Test
    fun cameraScorePrioritizesMeasuredPhotoVideoZoomAndVersatility() {
        val device = testDevice("camera-test").copy(
            nrCamera = 99,
            cameras = listOf("Основная 50 МП", "Ультраширокая 12 МП", "Перископ 5x"),
            benchmarks = mapOf(
                "dxomark.photoScore" to "160",
                "dxomark.videoScore" to "140",
                "dxomark.zoomScore" to "150",
                "phonearena.photoScore" to "128",
                "phonearena.videoScore" to "120",
                "phonearena.zoom" to "128",
                "phonearena.model" to "Test camera-test"
            )
        )
        val breakdown = testScoring.cameraBreakdown(device)
        assertEquals(80.0, breakdown.photo!!, 0.01)
        assertEquals(72.5, breakdown.video!!, 0.01)
        assertEquals(77.5, breakdown.zoom!!, 0.01)
        assertEquals(100.0, breakdown.versatility!!, 0.01)
        assertNull(breakdown.night)
        assertTrue(breakdown.total!! < 99.0)
        assertTrue(breakdown.evidence.contains("ночной тест не найден"))
    }

    @Test
    fun aggregateCameraScoresAreNotMistakenForIndependentCriteria() {
        val device = testDevice("camera-fallback").copy(
            nrCamera = 98,
            benchmarks = mapOf("phonearena.cameraScore" to "160")
        )
        // Aggregate provider scores do not reveal separate photo/video/zoom/night results.
        // With only an ultrawide camera in the fixture, hardware versatility is 60,
        // and the hardware-only safeguard limits the category score to 55% of that.
        assertEquals(33.0, testScoring.score(device, Category.CAMERA)!!, 0.01)
    }

    @Test
    fun hardwareOnlyCameraScoreIsCappedAndIgnoresMegapixelInflation() {
        val simple = testDevice("simple").copy(
            nrCamera = null, cameras = listOf("Основная 200 МП"), mainCameraMp = 200
        )
        val versatile = testDevice("versatile").copy(
            nrCamera = null,
            cameras = listOf("Основная 50 МП", "Ультраширокая 12 МП", "Перископ 5x"),
            mainCameraMp = 50
        )
        assertEquals(22.0, testScoring.score(simple, Category.CAMERA)!!, 0.01)
        assertEquals(55.0, testScoring.score(versatile, Category.CAMERA)!!, 0.01)
    }

    @Test
    fun cameraScoreWithoutIndependentLabEvidenceIsFlaggedButNotRewritten() {
        val device = testDevice("apple").copy(
            brand = "Apple",
            nrCamera = 98,
            sources = listOf("NanoReview (онлайн)"),
            fieldSources = mapOf("nrCamera" to "nanoreview-online")
        )
        val report = FactCheckEngine.analyze(device)
        assertEquals(FactCheckLevel.LOW, report.cameraEvidenceLevel)
        assertTrue(report.cameraNote.contains("не найден"))
        assertEquals(98, device.nrCamera)
    }

    @Test
    fun brandNameDoesNotChangeFactCheckConfidence() {
        val sources = listOf("NanoReview (онлайн)", "GSMArena (онлайн)", "Kimovil (онлайн)")
        val apple = testDevice("a").copy(brand = "Apple", sources = sources, fieldSources = mapOf("soc" to "nanoreview-online"))
        val android = testDevice("b").copy(brand = "Xiaomi", sources = sources, fieldSources = mapOf("soc" to "nanoreview-online"))
        assertEquals(FactCheckEngine.analyze(apple).fieldCoverage, FactCheckEngine.analyze(android).fieldCoverage)
    }

    @Test
    fun conflictingSourcesLowerConfidence() {
        val base = testDevice("base").copy(
            sources = listOf("NanoReview (онлайн)", "GSMArena (онлайн)"),
            fieldSources = mapOf("soc" to "nanoreview-online"),
            verification = null
        )
        val conflict = base.copy(verification = "conflict", verifyNote = "Различаются значения.")
        assertEquals(FactCheckLevel.LOW, FactCheckEngine.analyze(conflict).level)
        assertTrue(FactCheckEngine.analyze(conflict).findings.any { it.contains("Различаются значения") })
    }
}

package com.devicebase

import com.devicebase.domain.usecase.Category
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

class DomainScoringTest {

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
    fun performanceRequiresMeasuredBenchmarksInsteadOfSocClassOrRam() {
        assertNull(testScoring.score(testDevice("unknown", soc = "FastChip", ram = listOf(16)), Category.PERFORMANCE))
        val measured = testDevice("measured").copy(antutu = 1_500_000, geekbenchSingle = 1_750, geekbenchMulti = 6_000)
        assertEquals(50.0, testScoring.score(measured, Category.PERFORMANCE)!!, 0.01)
    }

    @Test
    fun cameraRatingDoesNotInferQualityFromMegapixelsOrLensCount() {
        assertNull(testScoring.score(testDevice("camera"), Category.CAMERA))
        val reviewed = testDevice("reviewed").copy(benchmarks = mapOf("cameraScore" to "87"))
        assertEquals(87.0, testScoring.score(reviewed, Category.CAMERA)!!, 0.01)
    }

    @Test
    fun cameraScoringDoesNotDependOnBrand() {
        val sameEvidence = listOf("Apple", "Samsung", "vivo", "Xiaomi").mapIndexed { index, brand ->
            testDevice("brand-$index", brand = brand).copy(benchmarks = mapOf("cameraScore" to "88"))
        }
        assertTrue(sameEvidence.map { testScoring.score(it, Category.CAMERA) }.distinct().size == 1)
    }

    @Test
    fun approximateCameraScoresAreNotRankingEvidence() {
        val approximate = testDevice("approximate").copy(
            benchmarks = mapOf("cameraScore" to "99", "cameraScoreApproximate" to "true")
        )
        val confirmed = testDevice("confirmed").copy(benchmarks = mapOf("cameraScore" to "86"))
        assertNull(testScoring.score(approximate, Category.CAMERA))
        assertEquals(86.0, testScoring.score(confirmed, Category.CAMERA)!!, 0.01)
    }

    @Test
    fun incompleteSpecificationsDoNotBecomeZeroScores() {
        val incomplete = testDevice("partial").copy(displayInches = 0.0, batteryMah = 0, weightG = 0, resolution = "Нет данных", refreshHz = null, peakNits = null, panel = "Нет данных")
        assertNull(testScoring.score(incomplete, Category.BATTERY))
        assertNull(testScoring.score(incomplete, Category.DISPLAY))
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
        val compact = testScoring.compactness(testDevice("c", inches = 5.8, weight = 150))!!
        val big = testScoring.compactness(testDevice("b", inches = 6.9, weight = 230))!!
        assertTrue(compact > big)
    }

    @Test
    fun ipRankParsing() {
        assertEquals(68.0, testScoring.ipRank("IP68/IP69")!!, 0.0)
        assertEquals(0.0, testScoring.ipRank("Нет")!!, 0.0)
        assertNull(testScoring.ipRank(null))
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
        val measuredEnduring = enduring.copy(benchmarks = mapOf("nanoReviewPerformance" to "30"))
        val measuredFast = fast.copy(benchmarks = mapOf("nanoReviewPerformance" to "90"))
        val byPerformance = SmartphoneFinder.find(
            listOf(measuredEnduring, measuredFast), FinderCriteria(weights = weights(Focus.PERFORMANCE to 1f)), testScoring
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
    fun finderKeepsPhonesWithUnknownMemoryButMarksItUnverified() {
        val unknownMemory = testDevice("unknown-memory").copy(ramGb = emptyList(), storageGb = emptyList())
        val result = SmartphoneFinder.find(
            listOf(unknownMemory),
            FinderCriteria(minRamGb = 8, minStorageGb = 256, weights = weights(Focus.BATTERY to 1f)),
            testScoring
        )
        assertEquals(1, result.size)
        assertTrue(result.single().unmet.any { it.contains("память неизвестна") })
        assertTrue(result.single().unmet.any { it.contains("накопителя неизвестен") })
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

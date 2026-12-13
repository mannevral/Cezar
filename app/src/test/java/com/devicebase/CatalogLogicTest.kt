package com.devicebase

import com.devicebase.domain.model.CatalogFilter
import com.devicebase.domain.model.SortOption
import com.devicebase.domain.usecase.CatalogLogic
import com.devicebase.domain.usecase.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogLogicTest {

    private val devices = listOf(
        testDevice("a", brand = "Alpha", year = 2022, price = 300, ram = listOf(6), battery = 4000, os = "Android 13"),
        testDevice("b", brand = "Beta", year = 2024, price = 900, ram = listOf(12), battery = 5500, soc = "FastChip", os = "iOS 17"),
        testDevice("c", brand = "Alpha", year = 2024, price = 500, ram = listOf(8), battery = 5000, soc = "SlowChip", has5g = false),
        testDevice("d", brand = "Gamma", year = 2023, price = null, ram = listOf(8), battery = 6000, ip = null)
    )

    private fun ids(f: CatalogFilter, s: SortOption = SortOption.NAME) =
        CatalogLogic.apply(devices, f, s, testScoring, testSocs).map { it.id }

    @Test
    fun filtersWorkTogether() {
        val f = CatalogFilter(brands = setOf("Alpha"), yearFrom = 2023, only5g = false)
        assertEquals(listOf("c"), ids(f))
        val g = f.copy(only5g = true)
        assertTrue(ids(g).isEmpty())
    }

    @Test
    fun priceFilterExcludesUnknownPrices() {
        assertEquals(listOf("a", "c"), ids(CatalogFilter(maxPriceUsd = 600)))
    }

    @Test
    fun osAndRamAndBatteryFilters() {
        assertEquals(listOf("b"), ids(CatalogFilter(os = "iOS")))
        assertEquals(listOf("a", "c", "d"), ids(CatalogFilter(os = "Android")))
        assertEquals(listOf("b"), ids(CatalogFilter(minRamGb = 12)))
        assertEquals(listOf("b", "d"), ids(CatalogFilter(minBatteryMah = 5500)))
    }

    @Test
    fun ipFilterRequiresKnownProtection() {
        assertEquals(listOf("a", "c", "b"), ids(CatalogFilter(onlyIp = true)))
    }

    @Test
    fun socVendorFilter() {
        assertEquals(listOf("b"), ids(CatalogFilter(socVendors = setOf("Apple"))))
    }

    @Test
    fun activeCountIgnoresQuery() {
        assertEquals(0, CatalogFilter(query = "x").activeCount())
        assertEquals(2, CatalogFilter(only5g = true, minRamGb = 8).activeCount())
    }

    @Test
    fun sortByPriceKeepsUnknownLast() {
        assertEquals(listOf("a", "c", "b", "d"), ids(CatalogFilter(), SortOption.PRICE_ASC))
        assertEquals(listOf("b", "c", "a", "d"), ids(CatalogFilter(), SortOption.PRICE_DESC))
    }

    @Test
    fun sortByBatteryAndYear() {
        assertEquals(listOf("d", "b", "c", "a"), ids(CatalogFilter(), SortOption.BATTERY))
        assertEquals(listOf("c", "b", "d", "a"), ids(CatalogFilter(), SortOption.NEWEST))
    }

    @Test
    fun sortByPerformanceUsesPublishedDeviceScoresAndKeepsUnknownLast() {
        val measured = devices.map { d ->
            when (d.id) {
                "b" -> d.copy(benchmarks = mapOf("nanoReviewPerformance" to "90"))
                "a" -> d.copy(benchmarks = mapOf("nanoReviewPerformance" to "30"))
                else -> d
            }
        }
        assertEquals(
            listOf("b", "a", "c", "d"),
            CatalogLogic.apply(measured, CatalogFilter(), SortOption.PERFORMANCE, testScoring, testSocs).map { it.id }
        )
    }

    @Test
    fun searchFindsByNamePartAndTypo() {
        val phones = listOf(
            testDevice("p1", brand = "Samsung", name = "Galaxy S24 Ultra"),
            testDevice("p2", brand = "Google", name = "Pixel 9")
        )
        assertTrue(SearchEngine.score(phones[0], "galaxy s24") > 0)
        assertTrue(SearchEngine.score(phones[0], "samsnug") > 0)
        assertEquals(0, SearchEngine.score(phones[1], "galaxy"))
        assertTrue(SearchEngine.score(phones[1], "120hz") > 0)
    }

    @Test
    fun textQueryAppliesTogetherWithFilters() {
        val f = CatalogFilter(query = "alpha", minRamGb = 8)
        assertEquals(listOf("c"), ids(f))
    }
}

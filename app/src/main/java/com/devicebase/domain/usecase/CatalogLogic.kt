package com.devicebase.domain.usecase

import com.devicebase.domain.model.CatalogFilter
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.SortOption
import com.devicebase.domain.model.Soc
import com.devicebase.domain.util.editDistance

object SearchEngine {
    private val splitter = Regex("[^\\p{L}\\p{N}+]+")
    fun normalize(s: String): String = s.lowercase().replace(splitter, " ").trim()

    private class Hay(val device: Device, val text: String, val words: Set<String>)
    private val hayCache = java.util.concurrent.ConcurrentHashMap<String, Hay>()

    private fun hay(d: Device): Hay {
        val hit = hayCache[d.id]
        if (hit != null && hit.device === d) return hit
        val text = haystack(d)
        val fresh = Hay(d, text, text.split(" ").filter { it.isNotBlank() }.toSet())
        if (hayCache.size > 20_000) hayCache.clear()
        hayCache[d.id] = fresh
        return fresh
    }

    private fun haystack(d: Device): String = normalize(buildString {
        append(d.brand).append(' ').append(d.name).append(' ').append(d.soc).append(' ').append(d.os).append(' ')
        append(d.panel).append(' ').append(d.resolution).append(' ').append(d.year).append(' ')
        append(d.refreshHz ?: "").append("hz ").append(d.batteryMah).append("mah ")
        append(d.displayInches).append("inch ").append(d.weightG).append("g ")
        append(d.ramGb.joinToString(" ")).append(' ').append(d.storageGb.joinToString(" ")).append(' ')
        append(d.cameras.joinToString(" ")).append(' ')
        d.ip?.let { append(it).append(' ') }
        d.usb?.let { append(it).append(' ') }
        append(d.series).append(' ').append(d.id.replace('-', ' '))
    })

    private fun score(h: Hay, tokens: List<String>): Int {
        var total = 0
        for (token in tokens) {
            val s = when {
                h.text.contains(token) -> 3 + if (h.words.any { it.startsWith(token) }) 1 else 0
                token.length >= 4 && h.words.any { word ->
                    kotlin.math.abs(word.length - token.length) <= 1 &&
                        com.devicebase.domain.util.editDistance(word, token) <= 1
                } -> 1
                else -> 0
            }
            if (s == 0) return 0
            total += s
        }
        return total
    }

    fun score(d: Device, query: String): Int {
        val tokens = normalize(query).split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return 1
        return score(hay(d), tokens)
    }

    /** Normalize and split the query once, not once per device in a large catalogue. */
    fun rank(devices: List<Device>, query: String): List<Device> {
        val tokens = normalize(query).split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return devices
        return devices.asSequence()
            .mapNotNull { d -> score(hay(d), tokens).takeIf { it > 0 }?.let { d to it } }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
    }
}

object CatalogLogic {

    fun filter(devices: List<Device>, f: CatalogFilter, socs: Map<String, Soc>): List<Device> {
        val ranked = devices.filter { d ->
            (f.brands.isEmpty() || d.brand in f.brands) &&
                (f.yearFrom == null || d.year >= f.yearFrom) &&
                (f.maxPriceUsd == null || (d.launchPriceUsd != null && d.launchPriceUsd <= f.maxPriceUsd)) &&
                (f.minInches == null || d.displayInches >= f.minInches) &&
                (f.maxInches == null || d.displayInches <= f.maxInches) &&
                (f.minRefreshHz == null || (d.refreshHz ?: 0) >= f.minRefreshHz) &&
                (f.minRamGb == null || d.maxRam >= f.minRamGb) &&
                (f.minStorageGb == null || d.maxStorage >= f.minStorageGb) &&
                (f.minBatteryMah == null || d.batteryMah >= f.minBatteryMah) &&
                (f.minWiredW == null || (d.wiredW != null && d.wiredW >= f.minWiredW)) &&
                (!f.onlyIp || (d.ip != null && d.ip.startsWith("IP"))) &&
                (!f.only5g || d.has5g == true) &&
                (!f.onlyWireless || ((d.wirelessW ?: 0.0) > 0.0)) &&
                matchesOs(d, f.os) &&
                (f.socVendors.isEmpty() || socs[d.soc]?.vendor.let { v -> v != null && v in f.socVendors }) &&
                (f.frames.isEmpty() || (d.frame != null && d.frame in f.frames)) &&
                matchesResolution(d, f.resolutionMinHeight)
        }
        if (f.query.isBlank()) return ranked
        // Результаты поиска сортируются по релевантности (сортировка по умолчанию стабильная).
        return SearchEngine.rank(ranked, f.query)
    }

    private fun matchesOs(d: Device, os: String?): Boolean = when (os) {
        null -> true
        "iOS" -> d.isIos
        "Android" -> !d.isIos
        else -> true
    }

    private fun matchesResolution(d: Device, minHeight: Int?): Boolean {
        if (minHeight == null) return true
        val parts = d.resolution.lowercase().split("x")
        val h = parts.mapNotNull { it.trim().toIntOrNull() }.maxOrNull() ?: return false
        return h >= minHeight
    }

    fun sort(list: List<Device>, option: SortOption, scoring: Scoring): List<Device> = when (option) {
        SortOption.NEWEST -> list.sortedWith(compareByDescending<Device> { it.year }.thenBy { it.fullName })
        SortOption.PRICE_ASC -> list.sortedWith(
            compareBy<Device> { it.launchPriceUsd == null }.thenBy { it.launchPriceUsd }
        )
        SortOption.PRICE_DESC -> list.sortedWith(
            compareBy<Device> { it.launchPriceUsd == null }.thenByDescending { it.launchPriceUsd }
        )
        SortOption.PERFORMANCE -> list.sortedByDescending { scoring.score(it, Category.PERFORMANCE) ?: 0.0 }
        SortOption.RATING -> list.sortedByDescending { scoring.overall(it) }
        SortOption.BATTERY -> list.sortedByDescending { it.batteryMah }
        SortOption.CAMERA -> list.sortedByDescending { scoring.score(it, Category.CAMERA) ?: 0.0 }
        SortOption.DIAGONAL -> list.sortedByDescending { it.displayInches }
        SortOption.MEMORY -> list.sortedWith(
            compareByDescending<Device> { it.maxRam }.thenByDescending { it.maxStorage }
        )
        SortOption.NAME -> list.sortedBy { it.fullName }
    }

    fun apply(
        devices: List<Device>,
        filter: CatalogFilter,
        sort: SortOption,
        scoring: Scoring,
        socs: Map<String, Soc>
    ): List<Device> {
        val filtered = filter(devices, filter, socs)
        // При текстовом поиске порядок по релевантности сохраняется, пока не выбрана другая сортировка.
        return if (filter.query.isNotBlank() && sort == SortOption.NEWEST) filtered
        else sort(filtered, sort, scoring)
    }
}

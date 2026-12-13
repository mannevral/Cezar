package com.devicebase.domain.usecase

import com.devicebase.domain.model.CatalogFilter
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.SortOption
import com.devicebase.domain.model.Soc
import com.devicebase.domain.util.editDistance

object SearchEngine {
    private val splitter = Regex("[^\\p{L}\\p{N}+]+")

    fun normalize(s: String): String = s.lowercase().replace(splitter, " ").trim()

    private class Hay(val device: Device, val text: String, val words: List<String>)

    // Строка для поиска строится один раз на устройство, а не при каждой букве запроса.
    private val hayCache = java.util.concurrent.ConcurrentHashMap<String, Hay>()

    private fun hay(d: Device): Hay {
        val hit = hayCache[d.id]
        if (hit != null && hit.device === d) return hit
        val text = haystack(d)
        return Hay(d, text, text.split(" ")).also { hayCache[d.id] = it }
    }

    private fun haystack(d: Device): String {
        val extra = buildString {
            append(d.refreshHz ?: "").append("hz ")
            append(d.batteryMah).append("mah ")
            d.ramGb.forEach { append(it).append("gb ") }
            d.storageGb.forEach { append(it).append("gb ") }
            append(d.panel).append(' ')
            d.ip?.let { append(it).append(' ') }
            append(d.year).append(' ')
            append(d.series).append(' ')
            append(d.id.replace('-', ' '))
        }
        return normalize("${d.brand} ${d.name} ${d.soc} ${d.os} $extra")
    }

    /** 0 — не найдено; чем больше, тем лучше совпадение. Все слова запроса должны совпасть. */
    fun score(d: Device, query: String): Int {
        val q = normalize(query)
        if (q.isEmpty()) return 1
        val h = hay(d)
        val hay = h.text
        val words = h.words
        var total = 0
        for (token in q.split(" ")) {
            val s = when {
                hay.contains(token) -> 3 + (if (words.any { it.startsWith(token) }) 1 else 0)
                token.length >= 4 && words.any {
                    editDistance(it, token) <= 1 || editDistance(it.take(token.length), token) <= 1
                } -> 1
                else -> 0
            }
            if (s == 0) return 0
            total += s
        }
        return total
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
        return ranked
            .map { it to SearchEngine.score(it, f.query) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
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

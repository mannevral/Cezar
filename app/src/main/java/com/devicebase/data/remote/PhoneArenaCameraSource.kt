package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * PhoneArena publishes separate controlled photo/video camera scores.
 * Values are kept in their original scale in Device.benchmarks; conversion is
 * performed only by Scoring, never in the parser.
 *
 * Model matching is deliberately exact: substring/token-overlap matching makes
 * "HONOR 90" match "HONOR 90 Lite", "HONOR 90 GT", etc. The previous parser then
 * overwrote the requested model's values with whichever sibling row appeared last.
 */
internal fun parsePhoneArenaCameraRows(document: Document, fullName: String): Map<String, String>? {
    fun modelTokens(value: String): List<String> = value.lowercase()
        .replace("+", " plus ")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() && it !in setOf("5g", "global", "version", "international") }

    val expected = modelTokens(fullName)
    if (expected.isEmpty()) return null

    val candidates = mutableListOf<Map<String, String>>()
    document.select("table").forEach tableLoop@ { table ->
        val headerRow = table.select("thead tr").lastOrNull()
            ?: table.select("tr").firstOrNull { it.select("th").isNotEmpty() }
        val headers = headerRow?.select("th,td")?.map { modelTokens(it.text()).joinToString(" ") }.orEmpty()
        if (headers.isEmpty()) return@tableLoop

        table.select("tr").forEach rowLoop@ { row ->
            if (row === headerRow) return@rowLoop
            val cells = row.select("th,td").map { it.text().trim() }
            if (cells.size < 3 || modelTokens(cells.first()) != expected) return@rowLoop

            val values = linkedMapOf<String, String>()
            headers.forEachIndexed { index, header ->
                val raw = cells.getOrNull(index) ?: return@forEachIndexed
                val key = when {
                    header.contains("camera score") -> "phonearena.cameraScore"
                    header.contains("photo score") -> "phonearena.photoScore"
                    header.contains("video score") -> "phonearena.videoScore"
                    header.contains("main") -> "phonearena.mainCamera"
                    header.contains("ultra") -> "phonearena.ultraWide"
                    header.contains("selfie") -> "phonearena.selfie"
                    header.contains("zoom") -> "phonearena.zoom"
                    else -> null
                }
                val number = Regex("\\d+(?:\\.\\d+)?").find(raw)?.value
                if (key != null && number != null) values[key] = number
            }
            if (values.isNotEmpty()) candidates += values
        }
    }

    if (candidates.isEmpty()) return null
    // Merge duplicate exact rows only when overlapping values agree. Never silently
    // let row order decide which model's camera scores become authoritative.
    val merged = linkedMapOf<String, String>()
    for (candidate in candidates) {
        for ((key, value) in candidate) {
            val previous = merged[key]
            if (previous != null && previous != value) return null
            merged[key] = value
        }
    }
    return merged.takeIf { it.isNotEmpty() }
}

internal fun applyPhoneArenaCameraScores(device: Device, values: Map<String, String>): Device? {
    val staleBenchmarkKeys = device.benchmarks.keys.filter { it.startsWith("phonearena.") }
    val staleFieldKeys = device.fieldSources.keys.filter { it.startsWith("phonearena.") }
    if (values.isEmpty() && staleBenchmarkKeys.isEmpty() && staleFieldKeys.isEmpty() &&
        "PhoneArena camera tests" !in device.sources
    ) return null

    val cleanBenchmarks = device.benchmarks.filterKeys { !it.startsWith("phonearena.") }
    val cleanFieldSources = device.fieldSources.filterKeys { !it.startsWith("phonearena.") }
    val cleanSources = device.sources.filterNot { it == "PhoneArena camera tests" }
    return device.copy(
        benchmarks = cleanBenchmarks + values,
        fieldSources = cleanFieldSources + values.keys.associateWith { "phonearena-measured" },
        sources = if (values.isEmpty()) cleanSources else (cleanSources + "PhoneArena camera tests").distinct()
    )
}

class PhoneArenaCameraSource {
    suspend fun fetch(device: Device): Device? = withContext(Dispatchers.IO) {
        val url = "https://www.phonearena.com/phones/benchmarks/camera"
        val doc = runCatching {
            Jsoup.connect(url)
                .userAgent("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131 Safari/537.36")
                .timeout(20_000)
                .followRedirects(true)
                .get()
        }.getOrNull() ?: return@withContext null

        // A successful page fetch with no exact model row must clear old fuzzy-match
        // values already stored in Room. Network failure above still preserves cached data.
        val exactValues = parsePhoneArenaCameraRows(doc, device.fullName)
            ?.plus("phonearena.model" to device.fullName)
            .orEmpty()
        applyPhoneArenaCameraScores(device, exactValues)
    }
}

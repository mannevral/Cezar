package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * PhoneArena publishes separate controlled photo/video camera scores.
 * Values are kept in their original scale in Device.benchmarks; conversion is
 * performed only by Scoring, never in the parser.
 */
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

        fun normalize(value: String): String = value.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ").trim()
        val expected = normalize(device.fullName).split(" ").filter { it.length > 1 }
        if (expected.isEmpty()) return@withContext null

        val values = linkedMapOf<String, String>()
        doc.select("table").forEach tableLoop@ { table ->
            val headerRow = table.select("thead tr").lastOrNull()
                ?: table.select("tr").firstOrNull { it.select("th").isNotEmpty() }
            val headers = headerRow?.select("th,td")?.map { normalize(it.text()) }.orEmpty()
            if (headers.isEmpty()) return@tableLoop
            table.select("tbody tr, tr").forEach rowLoop@ { row ->
                if (row === headerRow) return@rowLoop
                val cells = row.select("th,td").map { it.text().trim() }
                if (cells.size < 3) return@rowLoop
                val actual = normalize(cells.first()).split(" ").filter { it.length > 1 }
                val overlap = expected.count { it in actual }.toDouble() / expected.size
                if (overlap < 0.90) return@rowLoop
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
            }
        }
        if (values.isEmpty()) return@withContext null
        device.copy(
            benchmarks = device.benchmarks + values,
            fieldSources = device.fieldSources + values.keys.associateWith { "phonearena-measured" },
            sources = (device.sources + "PhoneArena camera tests").distinct()
        )
    }
}

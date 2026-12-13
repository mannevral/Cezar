package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup

/**
 * Reads the public DXOMARK smartphone camera ranking.
 * DXOMARK scores are stored on their native scale: they are proprietary and
 * must not be normalized or averaged with NanoReview/PhoneArena scores.
 */
class DxOMarkCameraSource {
    suspend fun fetch(device: Device): Device? = withContext(Dispatchers.IO) {
        val doc = runCatching {
            Jsoup.connect("https://www.dxomark.com/smartphones/")
                .userAgent("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131 Safari/537.36")
                .timeout(25_000)
                .followRedirects(true)
                .get()
        }.getOrNull() ?: return@withContext null

        fun normalize(value: String): String = value.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ").trim()
        val expected = normalize(device.fullName).split(" ").filter { it.length > 1 }
        if (expected.isEmpty()) return@withContext null

        val values = linkedMapOf<String, String>()
        doc.select("table").forEach tableLoop@ { table ->
            val header = table.select("thead tr").lastOrNull()
                ?: table.select("tr").firstOrNull { it.select("th").isNotEmpty() }
                ?: return@tableLoop
            val headers = header.select("th,td").map { normalize(it.text()) }
            if (headers.isEmpty()) return@tableLoop

            table.select("tbody tr, tr").forEach rowLoop@ { row ->
                if (row === header) return@rowLoop
                val cells = row.select("th,td").map { it.text().trim() }
                if (cells.size < 2) return@rowLoop
                // Ranking tables may put rank in the first column and device name in the second.
                val matchingName = cells.any { cell ->
                    val actual = normalize(cell).split(" ").filter { it.length > 1 }
                    expected.all { it in actual } && actual.size <= expected.size + 2
                }
                // Exact token coverage avoids confusing e.g. Pro and Pro XL variants.
                if (!matchingName) return@rowLoop

                headers.forEachIndexed { index, label ->
                    val raw = cells.getOrNull(index) ?: return@forEachIndexed
                    val key = when {
                        label == "camera" || label.contains("overall camera") -> "dxomark.cameraScore"
                        label == "photo" || label.contains("photo score") -> "dxomark.photoScore"
                        label == "video" || label.contains("video score") -> "dxomark.videoScore"
                        label.contains("portrait") -> "dxomark.portraitScore"
                        label.contains("lowlight") || label.contains("low light") -> "dxomark.lowLightScore"
                        label == "zoom" || label.contains("zoom score") -> "dxomark.zoomScore"
                        else -> null
                    }
                    val number = Regex("(?<![A-Za-z])\\d{2,3}(?:\\.\\d+)?").find(raw)?.value
                    if (key != null && number != null) values[key] = number
                }
            }
        }
        if (values.isEmpty()) return@withContext null
        device.copy(
            benchmarks = device.benchmarks + values,
            fieldSources = device.fieldSources + values.keys.associateWith { "dxomark-measured" },
            sources = (device.sources + "DXOMARK camera tests").distinct()
        )
    }
}

package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.Locale

/**
 * Independent fallback source. Resolves the exact GSMArena device page by name,
 * then reads labelled rows from its specification table. No guessed values.
 */
class GsmArenaDeviceSource {
    suspend fun fetch(device: Device): Device? = withContext(Dispatchers.IO) {
        val query = URLEncoder.encode(device.fullName, StandardCharsets.UTF_8.name())
        val search = runCatching {
            Jsoup.connect("https://www.gsmarena.com/results.php3?sQuickSearch=yes&sName=$query")
                .userAgent(UA).timeout(18_000).followRedirects(true).get()
        }.getOrNull() ?: return@withContext null

        val expected = tokens(device.fullName)
        val candidate = search.select("a[href]")
            .filter { it.attr("href").matches(Regex("(?i).+-\\d+\\.php")) }
            .mapNotNull { a ->
                val title = a.text().trim()
                val actual = tokens(title)
                val modelTokens = expected.drop(1)
                val matches = title.isNotBlank() &&
                    expected.firstOrNull()?.let { it in actual } == true &&
                    modelTokens.count { it in actual } >= maxOf(1, (modelTokens.size * 0.75).toInt())
                if (matches) a.attr("abs:href") to title else null
            }
            .firstOrNull() ?: return@withContext null

        val page = runCatching {
            Jsoup.connect(candidate.first).userAgent(UA).timeout(18_000).followRedirects(true).get()
        }.getOrNull() ?: return@withContext null
        val title = page.selectFirst("h1")?.text().orEmpty()
        if (title.isBlank() || !identityMatches(device, title)) return@withContext null

        val rows = linkedMapOf<String, String>()
        var section = ""
        page.select("#specs-list tr, table.specs-list-table tr").forEach { row ->
            val heading = row.selectFirst("th[colspan], th")?.text()?.trim().orEmpty()
            if (heading.isNotBlank() && row.selectFirst("td.ttl") == null) section = norm(heading)
            val key = row.selectFirst("td.ttl")?.text()?.trim().orEmpty()
            val value = row.selectFirst("td.nfo")?.text()?.trim().orEmpty()
            if (key.isNotBlank() && value.isNotBlank()) rows["${section} ${norm(key)}".trim()] = value
        }
        fun field(vararg labels: String): String? {
            val wanted = labels.map(::norm)
            return rows.entries.firstOrNull { (k, _) ->
                wanted.any { k == it || k.endsWith(" $it") || k.contains(" $it ") }
            }?.value
        }
        fun int(raw: String?, range: IntRange): Int? =
            raw?.let { Regex("\\d{1,6}").find(it)?.value?.toIntOrNull() }?.takeIf { it in range }
        fun decimal(raw: String?, min: Double, max: Double): Double? =
            raw?.let { Regex("\\d+(?:\\.\\d+)?").find(it)?.value?.toDoubleOrNull() }?.takeIf { it in min..max }
        fun dimensions(): Triple<Double?, Double?, Double?> {
            val raw = field("Dimensions")
            val nums = Regex("\\d+(?:\\.\\d+)?").findAll(raw.orEmpty()).mapNotNull { it.value.toDoubleOrNull() }.toList()
            return Triple(nums.getOrNull(0)?.takeIf { it in 70.0..250.0 }, nums.getOrNull(1)?.takeIf { it in 30.0..150.0 }, nums.getOrNull(2)?.takeIf { it in 1.0..25.0 })
        }
        val chipset = field("Chipset")?.substringBefore(" (")?.trim()
            ?.takeIf { Regex("(?i)(Snapdragon|Dimensity|Helio|Exynos|Tensor|Kirin|Unisoc|Apple|Bionic|XRING)").containsMatchIn(it) }
        val displayType = field("Type")?.takeIf { Regex("(?i)(AMOLED|OLED|IPS|LCD|LTPO|TFT)").containsMatchIn(it) }
        val size = decimal(field("Size"), 3.0, 11.5)
        val resolution = field("Resolution")?.let {
            Regex("(\\d{3,4})\\s*[x×]\\s*(\\d{3,4})").find(it)?.let { m ->
                "${maxOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}x${minOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}"
            }
        }
        val hz = rows.entries.firstOrNull { it.key.startsWith("display ") && it.value.contains("Hz", true) }?.value?.let { int(it, 30..250) }
        val battery = rows.entries.firstOrNull { it.key.startsWith("battery ") && it.value.contains("mAh", true) }?.value?.let { int(it, 1000..12000) }
        val weight = int(field("Weight"), 70..800)
        val dims = dimensions()
        val internal = field("Internal").orEmpty()
        val ram = Regex("(?i)(\\d{1,2})\\s*GB\\s*RAM").findAll(internal).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 1..64 }.distinct().sorted().toList()
        val storageText = internal.replace(Regex("(?i)\\d{1,2}\\s*GB\\s*RAM"), "")
        val storage = Regex("(?i)(\\d{2,4})\\s*GB").findAll(storageText).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 16..4096 }.distinct().sorted().toList()
        val mainCamera = field("Single", "Dual", "Triple", "Quad")?.let { int(it, 2..300) }
            ?: rows.entries.firstOrNull { it.key.contains("main camera") }?.value?.let { int(it, 2..300) }
        val os = field("OS")?.takeIf { Regex("(?i)(Android|iOS)").containsMatchIn(it) }
        val ip = rows.entries.firstOrNull { it.key.contains("protection") || it.key.contains("water") }?.value
            ?.let { Regex("(?i)IP\\d{2}(?:/IP\\d{2})?").find(it)?.value }
        val fiveG = field("Technology")?.contains("5G", true)
        val usb = field("USB")?.takeIf { it.contains("USB", true) }
        val gpu = field("GPU")
        val cpu = field("CPU")
        val antutu = rows.entries.firstOrNull { it.key.contains("performance") }?.value
        val added = listOf(chipset, displayType, size, resolution, hz, battery, weight, ram.takeIf { it.isNotEmpty() }, storage.takeIf { it.isNotEmpty() }, mainCamera, os, ip, fiveG, usb, gpu, cpu).count { it != null }
        if (added == 0) return@withContext null

        val enriched = device.copy(
            soc = chipset ?: device.soc,
            displayInches = size ?: device.displayInches,
            resolution = resolution ?: device.resolution,
            panel = displayType ?: device.panel,
            refreshHz = hz ?: device.refreshHz,
            batteryMah = battery ?: device.batteryMah,
            weightG = weight ?: device.weightG,
            heightMm = dims.first ?: device.heightMm,
            widthMm = dims.second ?: device.widthMm,
            thicknessMm = dims.third ?: device.thicknessMm,
            ramGb = (device.ramGb + ram).distinct().sorted(),
            storageGb = (device.storageGb + storage).distinct().sorted(),
            mainCameraMp = mainCamera ?: device.mainCameraMp,
            os = os ?: device.os,
            ip = ip ?: device.ip,
            has5g = fiveG ?: device.has5g,
            usb = usb ?: device.usb,
            benchmarks = if (antutu != null) device.benchmarks + ("GSMArena performance" to antutu) else device.benchmarks,
            sources = (device.sources + "GSMArena (онлайн)").distinct(),
            updatedAt = LocalDate.now().toString()
        )
        enriched.takeIf { it != device }
    }

    private fun identityMatches(device: Device, title: String): Boolean {
        val expected = tokens(device.fullName)
        val actual = tokens(title)
        if (expected.isEmpty() || expected.first() !in actual) return false
        val model = expected.drop(1)
        return model.isNotEmpty() && model.count { it in actual } >= maxOf(1, (model.size * 0.75).toInt())
    }

    private fun tokens(value: String): List<String> = norm(value)
        .split(" ").filter { it.length > 1 && it !in setOf("the", "5g", "global", "version") }

    private fun norm(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ").trim()

    private companion object {
        const val UA = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36"
    }
}

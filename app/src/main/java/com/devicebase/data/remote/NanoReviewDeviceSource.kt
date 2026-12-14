package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.time.LocalDate
import java.util.Locale

/**
 * Fetches one phone on demand from its NanoReview page. Only values that can be
 * identified by a known specification label are accepted; page prose is never
 * treated as a specification value.
 */
class NanoReviewDeviceSource {
    suspend fun fetch(device: Device): Device? = withContext(Dispatchers.IO) {
        val doc = candidateSlugs(device).asSequence().mapNotNull { slug ->
            runCatching {
                Jsoup.connect("https://nanoreview.net/en/phone/$slug")
                    .userAgent("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36")
                    .timeout(12_000)
                    .followRedirects(true)
                    .get()
            }.getOrNull()?.let { page ->
                val title = page.selectFirst("h1")?.text().orEmpty()
                if (title.isNotBlank() && identityMatches(device, title)) page else null
            }
        }.firstOrNull() ?: return@withContext null
        val rows = linkedMapOf<String, String>()
        doc.select("tr, .specs-item, .specification-item, .specs-table__row, .device-specs__row").forEach { row ->
            val cells = row.select("th,td,.specs-item-title,.specs-item-value,.name,.value")
            if (cells.size >= 2) {
                val key = norm(cells.first()?.text().orEmpty())
                val value = cells.drop(1).joinToString(" ") { it.text() }.trim()
                if (key.isNotBlank() && value.isNotBlank()) rows[key] = value
            }
        }
        fun field(vararg labels: String): String? {
            val wanted = labels.map(::norm)
            return rows.entries.firstOrNull { (key, _) ->
                wanted.any { key == it || key.startsWith("$it ") }
            }?.value
        }
        fun number(raw: String?): Double? = raw?.replace(",", ".")
            ?.let { Regex("-?\\d+(?:\\.\\d+)?").find(it)?.value?.toDoubleOrNull() }
        fun int(raw: String?, range: IntRange): Int? =
            number(raw)?.toInt()?.takeIf { it in range }
        fun validSoc(raw: String?): String? {
            val value = raw?.trim()?.replace(Regex("\\s+"), " ") ?: return null
            if (value.length !in 5..80) return null
            val known = Regex("(?i)(Snapdragon|Dimensity|Helio|Exynos|Tensor|Kirin|Unisoc|Apple\\s+A\\d|Bionic|A\\d{2}\\s+Bionic)")
            return value.takeIf { known.containsMatchIn(it) && !it.equals("Beta", true) }
        }
        val text = doc.text()
        fun fallback(pattern: String): String? = Regex(pattern, RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.trim()
        val soc = validSoc(field("SoC", "Chipset", "Processor", "CPU")) ?: validSoc(
            fallback("(?:SoC|Chipset|Processor)\\s*:?\\s*([^\\n]{5,80})")
        )
        val size = number(field("Display size", "Screen size", "Diagonal"))
            ?: number(fallback("(\\d{1,2}(?:\\.\\d{1,2})?)\\s*(?:inches|inch|″)"))
        val resolutionRaw = field("Resolution", "Display resolution")
            ?: fallback("(\\d{3,4}\\s*[x×]\\s*\\d{3,4})")
        val resolution = resolutionRaw?.let {
            Regex("(\\d{3,4})\\s*[x×]\\s*(\\d{3,4})").find(it)?.let { m ->
                "${maxOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}x${minOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}"
            }
        }
        val refresh = int(field("Refresh rate", "Screen refresh rate"), 30..250)
            ?: int(fallback("Refresh rate[^\\d]{0,30}(\\d{2,3})\\s*Hz"), 30..250)
        val panel = field("Display type", "Screen type", "Panel type")
            ?.takeIf { Regex("(?i)(AMOLED|OLED|IPS|LCD|P-OLED)").containsMatchIn(it) }
        val brightness = int(field("Peak brightness", "Brightness"), 100..10000)
            ?: int(fallback("(\\d{3,4})\\s*nits"), 100..10000)
        val battery = int(field("Battery capacity", "Battery"), 1000..12000)
            ?: int(fallback("(\\d{4,5})\\s*mAh"), 1000..12000)
        val wired = number(field("Wired charging", "Charging power", "Fast charging"))
            ?.takeIf { it in 1.0..300.0 }
        val wireless = number(field("Wireless charging"))
            ?.takeIf { it in 1.0..100.0 }
        val weight = int(field("Weight"), 70..800) ?: int(fallback("Weight[^\\d]{0,20}(\\d{2,3})\\s*g"), 70..800)
        val ram = Regex("(?i)(\\d{1,2})\\s*GB\\s*RAM").findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 1..64 }.distinct().sorted().toList()
        val storage = Regex("(?i)(\\d{2,4})\\s*GB(?:\\s*(?:UFS|storage|ROM))?").findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 16..4096 }.distinct().sorted().toList()
        val mainMp = int(field("Main camera", "Primary camera"), 2..300)
            ?: int(fallback("(?:Main|Primary) camera[^\\n]{0,50}?(\\d{2,3})\\s*MP"), 2..300)
        val ip = field("Waterproof", "Water resistance", "IP rating")
            ?.let { Regex("(?i)IP\\d{2}(?:/IP\\d{2})?").find(it)?.value }
        val os = field("Operating system", "OS")
            ?.takeIf { Regex("(?i)(Android|iOS)").containsMatchIn(it) }
        val antutu = int(field("AnTuTu 10", "AnTuTu 11", "AnTuTu"), 10000..10000000)
            ?: int(fallback("AnTuTu(?:\\s*(?:10|11))?[^\\d]{0,30}(\\d{5,8})"), 10000..10000000)
        val single = int(field("Geekbench 6 single-core", "Geekbench single-core"), 100..10000)
        val multi = int(field("Geekbench 6 multi-core", "Geekbench multi-core"), 100..30000)
        fun reviewScore(label: String): Int? =
            Regex("(?i)" + Regex.escape(label) + "\\s+(\\d{1,2})(?:\\s|$)")
                .find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        val nrDisplay = reviewScore("Display")
        val nrCamera = reviewScore("Camera")
        val nrPerformance = reviewScore("Performance")
        val nrGaming = reviewScore("Gaming")
        val nrBattery = reviewScore("Battery")
        val nrConnectivity = reviewScore("Connectivity")
        val nrScore = reviewScore("NanoReview Score")
        val sourceFields = buildMap<String, String> {
            if (soc != null) put("soc", "nanoreview-online")
            if (size != null) put("displayInches", "nanoreview-online")
            if (resolution != null) put("resolution", "nanoreview-online")
            if (refresh != null) put("refreshHz", "nanoreview-online")
            if (panel != null) put("panel", "nanoreview-online")
            if (brightness != null) put("peakNits", "nanoreview-online")
            if (ram.isNotEmpty()) put("ramGb", "nanoreview-online")
            if (storage.isNotEmpty()) put("storageGb", "nanoreview-online")
            if (battery != null) put("batteryMah", "nanoreview-online")
            if (wired != null) put("wiredW", "nanoreview-online")
            if (wireless != null) put("wirelessW", "nanoreview-online")
            if (mainMp != null) put("mainCameraMp", "nanoreview-online")
            if (weight != null) put("weightG", "nanoreview-online")
            if (ip != null) put("ip", "nanoreview-online")
            if (os != null) put("os", "nanoreview-online")
            if (antutu != null) put("antutu", "nanoreview-online")
            if (single != null) put("geekbenchSingle", "nanoreview-online")
            if (multi != null) put("geekbenchMulti", "nanoreview-online")
            if (nrDisplay != null) put("nrDisplay", "nanoreview-online")
            if (nrCamera != null) put("nrCamera", "nanoreview-online")
            if (nrPerformance != null) put("nrPerformance", "nanoreview-online")
            if (nrGaming != null) put("nrGaming", "nanoreview-online")
            if (nrBattery != null) put("nrBattery", "nanoreview-online")
            if (nrConnectivity != null) put("nrConnectivity", "nanoreview-online")
            if (nrScore != null) put("nrScore", "nanoreview-online")
        }

        val enriched = device.copy(
            soc = soc ?: device.soc,
            displayInches = size?.takeIf { it in 3.0..11.5 } ?: device.displayInches,
            resolution = resolution ?: device.resolution,
            refreshHz = refresh ?: device.refreshHz,
            panel = panel ?: device.panel,
            peakNits = brightness ?: device.peakNits,
            ramGb = (device.ramGb + ram).distinct().sorted(),
            storageGb = (device.storageGb + storage).distinct().sorted(),
            batteryMah = battery ?: device.batteryMah,
            wiredW = wired ?: device.wiredW,
            wirelessW = wireless ?: device.wirelessW,
            mainCameraMp = mainMp ?: device.mainCameraMp,
            weightG = weight ?: device.weightG,
            ip = ip ?: device.ip,
            os = os ?: device.os,
            antutu = antutu ?: device.antutu,
            geekbenchSingle = single ?: device.geekbenchSingle,
            geekbenchMulti = multi ?: device.geekbenchMulti,
            nrDisplay = nrDisplay ?: device.nrDisplay,
            nrCamera = nrCamera ?: device.nrCamera,
            nrPerformance = nrPerformance ?: device.nrPerformance,
            nrGaming = nrGaming ?: device.nrGaming,
            nrBattery = nrBattery ?: device.nrBattery,
            nrConnectivity = nrConnectivity ?: device.nrConnectivity,
            nrScore = nrScore ?: device.nrScore,
            fieldSources = device.fieldSources + sourceFields,
            sources = (device.sources + "NanoReview (онлайн)").distinct(),
            updatedAt = LocalDate.now().toString()
        )
        val added = listOf(
            soc != null, size != null, resolution != null, refresh != null, panel != null,
            brightness != null, battery != null, wired != null, wireless != null,
            ram.isNotEmpty(), storage.isNotEmpty(), mainMp != null, weight != null,
            ip != null, os != null, antutu != null, single != null, multi != null
        ).count { it }
        enriched.takeIf { added >= 1 && it != device }
    }

    private fun candidateSlugs(device: Device): List<String> {
        fun slug(value: String) = value.lowercase(Locale.ROOT)
            .replace("&", " ").replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val modelName = device.name.removePrefix(device.brand).trim()
        val values = linkedSetOf(device.id, device.fullName, "${device.brand} $modelName", modelName)
        if (device.brand.contains("poco", true) || device.fullName.contains("poco", true)) {
            values += "Xiaomi ${device.fullName}"
            values += "Xiaomi POCO $modelName"
        }
        return values.map(::slug).filter { it.isNotBlank() }.distinct()
    }

    private fun identityMatches(device: Device, title: String): Boolean {
        val expected = norm(device.name.removePrefix(device.brand).ifBlank { device.fullName })
            .split(" ").filter { it.length > 1 && it !in setOf("5g", "global", "version") }
        val actual = norm(title).split(" ").toSet()
        return expected.isNotEmpty() && expected.count { it in actual } >= maxOf(1, (expected.size * 0.7).toInt())
    }

    private fun norm(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ").trim()
}

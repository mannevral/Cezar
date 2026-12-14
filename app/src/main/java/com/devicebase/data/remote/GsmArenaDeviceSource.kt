package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import com.devicebase.domain.model.Soc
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
data class GsmArenaDeviceData(val device: Device, val soc: Soc?)

class GsmArenaDeviceSource {
    suspend fun fetch(device: Device): GsmArenaDeviceData? = withContext(Dispatchers.IO) {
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
        fun fieldIn(sectionName: String, vararg labels: String): String? {
            val sectionKey = norm(sectionName)
            val wanted = labels.map(::norm)
            return rows.entries.firstOrNull { (key, _) ->
                key.startsWith("$sectionKey ") &&
                    wanted.any { key == "$sectionKey $it" || key.endsWith(" $it") }
            }?.value
        }
        fun field(vararg labels: String): String? {
            val wanted = labels.map(::norm)
            return rows.entries.firstOrNull { (key, _) ->
                wanted.any { key.endsWith(" $it") || key == it }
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
        val chipsetFull = fieldIn("Platform", "Chipset")?.trim()
        val chipset = chipsetFull?.substringBefore(" (")?.trim()
            ?.takeIf { Regex("(?i)(Snapdragon|Dimensity|Helio|Exynos|Tensor|Kirin|Unisoc|Apple|Bionic|XRING)").containsMatchIn(it) }
        val displayType = fieldIn("Display", "Type")?.takeIf { Regex("(?i)(AMOLED|OLED|IPS|LCD|LTPO|TFT|Retina)").containsMatchIn(it) }
        val size = decimal(fieldIn("Display", "Size"), 3.0, 11.5)
        val displayLine = rows.entries.firstOrNull { it.key == "display display" || it.key == "display type" }?.value.orEmpty()
        val peakNits = Regex("(?i)(\\d{3,4})\\s*nits?").find(displayLine)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 100..10000 }
        val resolution = fieldIn("Display", "Resolution")?.let {
            Regex("(\\d{3,4})\\s*[x×]\\s*(\\d{3,4})").find(it)?.let { m ->
                "${maxOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}x${minOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}"
            }
        }
        val hz = fieldIn("Display", "Type")?.let { Regex("(?i)(\\d{2,3})\\s*Hz").find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it in 30..250 }
        val battery = fieldIn("Battery", "Type")?.let { int(it, 1000..12000) }
        val weight = int(fieldIn("Body", "Weight"), 70..800)
        val dims = dimensions()
        val internal = fieldIn("Memory", "Internal").orEmpty()
        // GSMArena publishes RAM and internal storage in separate rows. Reading RAM
        // from the "Internal" row silently returned an empty list on most phones.
        val ramText = fieldIn("Memory", "RAM").orEmpty()
        val ram = Regex("(?i)(\\d{1,2})\\s*GB").findAll(ramText).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 1..64 }.distinct().sorted().toList()
        val storage = Regex("(?i)(\\d{2,4})\\s*GB").findAll(internal).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 16..4096 }.distinct().sorted().toList()
        val mainCameraText = fieldIn("Main Camera", "Single", "Dual", "Triple", "Quad")
        val mainCamera = mainCameraText?.let { int(it, 2..300) }
            ?: rows.entries.firstOrNull { it.key.startsWith("main camera") }?.value?.let { int(it, 2..300) }
        val cameraModules = rows.entries.filter { (key, _) ->
            (key.startsWith("main camera ") || key.startsWith("selfie camera ")) &&
                (key.endsWith(" single") || key.endsWith(" dual") || key.endsWith(" triple") || key.endsWith("quad"))
        }.map { (key, value) ->
            (if (key.startsWith("main camera")) "Основная" else "Фронтальная") + ": " + value
        }.distinct()
        val os = fieldIn("Platform", "OS")?.takeIf { Regex("(?i)(Android|iOS)").containsMatchIn(it) }
        val ip = rows.entries.firstOrNull { it.key.contains("protection") || it.key.contains("water") }?.value
            ?.let { Regex("(?i)IP\\d{2}(?:/IP\\d{2})?").find(it)?.value }
        val fiveG = field("Technology")?.contains("5G", true)
        val usb = fieldIn("Comms", "USB")?.takeIf { it.contains("USB", true) }
        val gpu = fieldIn("Platform", "GPU")
        val cpu = fieldIn("Platform", "CPU")
        val announced = fieldIn("Launch", "Announced") ?: fieldIn("Launch", "Status")
        val year = announced?.let { Regex("(20\\d{2})").find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it in 2005..2035 }
        val build = fieldIn("Body", "Build").orEmpty()
        val frame = Regex("(?i)(aluminum|aluminium|titanium|stainless steel|plastic)").find(build)?.value
        val back = build.split(",").lastOrNull()?.trim()?.takeIf { it.isNotBlank() }
        val chargingText = fieldIn("Battery", "Charging").orEmpty()
        val wiredW = Regex("(?i)(\\d{1,3})\\s*W").find(chargingText)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 1.0..300.0 }
        val antutu = rows.entries.firstOrNull { it.key.contains("performance") }?.value
        val nm = chipsetFull?.let { Regex("(?i)(\\d{1,2})\\s*nm").find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it in 1..10 }
        val cores = cpu?.let { Regex("(?i)(dual|quad|hexa|octa|deca)-core").find(it)?.groupValues?.get(1)?.lowercase() }?.let {
            when (it) { "dual" -> 2; "quad" -> 4; "hexa" -> 6; "octa" -> 8; "deca" -> 10; else -> 0 }
        } ?: 0
        val vendor = when {
            chipset.orEmpty().contains("Apple", true) -> "Apple"
            chipset.orEmpty().contains("Snapdragon", true) -> "Qualcomm"
            chipset.orEmpty().contains("Dimensity", true) || chipset.orEmpty().contains("Helio", true) -> "MediaTek"
            chipset.orEmpty().contains("Exynos", true) -> "Samsung"
            chipset.orEmpty().contains("Tensor", true) -> "Google"
            chipset.orEmpty().contains("Kirin", true) -> "HiSilicon"
            chipset.orEmpty().contains("Unisoc", true) -> "Unisoc"
            else -> "Другой"
        }
        val socDetails = chipset?.let {
            Soc(name = it, vendor = vendor, nm = nm ?: 0, cores = cores,
                cpu = cpu?.takeIf(String::isNotBlank) ?: "Нет данных",
                gpu = gpu?.takeIf(String::isNotBlank) ?: "Нет данных",
                year = year ?: 0, classIndex = 0,
                note = "Характеристики CPU/GPU из GSMArena; класс производительности не оценивался.")
        }
        val added = listOf(chipset, displayType, size, resolution, hz, battery, weight, ram.takeIf { it.isNotEmpty() }, storage.takeIf { it.isNotEmpty() }, mainCamera, os, ip, fiveG, usb, gpu, cpu, peakNits, year, frame, wiredW).count { it != null }
        if (added == 0) return@withContext null
        val sourceFields = buildMap<String, String> {
            if (chipset != null) put("soc", "gsmarena-online")
            if (displayType != null) put("panel", "gsmarena-online")
            if (size != null) put("displayInches", "gsmarena-online")
            if (resolution != null) put("resolution", "gsmarena-online")
            if (hz != null) put("refreshHz", "gsmarena-online")
            if (battery != null) put("batteryMah", "gsmarena-online")
            if (weight != null) put("weightG", "gsmarena-online")
            if (ram.isNotEmpty()) put("ramGb", "gsmarena-online")
            if (storage.isNotEmpty()) put("storageGb", "gsmarena-online")
            if (mainCamera != null) put("mainCameraMp", "gsmarena-online")
            if (cameraModules.isNotEmpty()) put("cameras", "gsmarena-online")
            if (os != null) put("os", "gsmarena-online")
            if (ip != null) put("ip", "gsmarena-online")
            if (fiveG != null) put("has5g", "gsmarena-online")
            if (usb != null) put("usb", "gsmarena-online")
            if (peakNits != null) put("peakNits", "gsmarena-online")
            if (year != null) put("year", "gsmarena-online")
            if (frame != null) put("frame", "gsmarena-online")
            if (back != null) put("back", "gsmarena-online")
            if (wiredW != null) put("wiredW", "gsmarena-online")
        }

        val enriched = device.copy(
            soc = chipset ?: device.soc,
            displayInches = size ?: device.displayInches,
            resolution = resolution ?: device.resolution,
            panel = displayType ?: device.panel,
            refreshHz = hz ?: device.refreshHz,
            peakNits = peakNits ?: device.peakNits,
            batteryMah = battery ?: device.batteryMah,
            wiredW = wiredW ?: device.wiredW,
            weightG = weight ?: device.weightG,
            heightMm = dims.first ?: device.heightMm,
            widthMm = dims.second ?: device.widthMm,
            thicknessMm = dims.third ?: device.thicknessMm,
            ramGb = (device.ramGb + ram).distinct().sorted(),
            storageGb = (device.storageGb + storage).distinct().sorted(),
            mainCameraMp = mainCamera ?: device.mainCameraMp,
            cameras = (device.cameras + cameraModules).distinct(),
            os = os ?: device.os,
            ip = ip ?: device.ip,
            year = year ?: device.year,
            frame = frame ?: device.frame,
            back = back ?: device.back,
            has5g = fiveG ?: device.has5g,
            fieldSources = device.fieldSources + sourceFields,
            usb = usb ?: device.usb,
            benchmarks = if (antutu != null) device.benchmarks + ("GSMArena performance" to antutu) else device.benchmarks,
            sources = (device.sources + "GSMArena (онлайн)").distinct(),
            updatedAt = LocalDate.now().toString()
        )
        if (enriched == device) return@withContext null
        GsmArenaDeviceData(enriched, socDetails)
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

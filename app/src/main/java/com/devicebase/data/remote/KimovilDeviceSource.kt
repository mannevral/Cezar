package com.devicebase.data.remote

import com.devicebase.domain.model.Device
import com.devicebase.domain.model.Soc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.time.LocalDate
import java.util.Locale

/** Kimovil fallback. Accepts only a page whose heading matches the requested model. */
data class KimovilDeviceData(val device: Device, val soc: Soc?)

class KimovilDeviceSource {
    suspend fun fetch(device: Device): KimovilDeviceData? = withContext(Dispatchers.IO) {
        val model = device.name.removePrefix(device.brand).trim().ifBlank { device.fullName }
        val candidates = linkedSetOf(slug(device.fullName), slug("${device.brand} $model"), slug(model))
        val page = candidates.asSequence().mapNotNull { candidate ->
            runCatching {
                Jsoup.connect("https://www.kimovil.com/en/where-to-buy-$candidate")
                    .userAgent(UA).timeout(15_000).followRedirects(true).get()
            }.getOrNull()?.let { doc ->
                val title = doc.selectFirst("h1")?.text().orEmpty()
                if (title.isNotBlank() && matches(device, title)) doc else null
            }
        }.firstOrNull() ?: return@withContext null

        val rows = linkedMapOf<String, String>()
        page.select("tr").forEach { row ->
            val cells = row.select("th,td")
            if (cells.size >= 2) {
                val key = norm(cells.first()?.text().orEmpty())
                val value = cells.drop(1).joinToString(" ") { it.text() }.trim()
                if (key.isNotBlank() && value.isNotBlank()) rows.putIfAbsent(key, value)
            }
        }
        val body = page.text().replace(Regex("\\s+"), " ")
        fun field(vararg names: String): String? {
            val wanted = names.map(::norm)
            return rows.entries.firstOrNull { (key, _) -> wanted.any { key == it || key.startsWith("$it ") } }?.value
        }
        fun int(raw: String?, range: IntRange): Int? =
            raw?.let { Regex("\\d{1,6}").find(it)?.value?.toIntOrNull() }?.takeIf { it in range }
        fun decimal(raw: String?, min: Double, max: Double): Double? =
            raw?.let { Regex("\\d+(?:[.,]\\d+)?").find(it)?.value?.replace(',', '.')?.toDoubleOrNull() }?.takeIf { it in min..max }

        val diagonal = decimal(field("Inches", "Diagonal"), 3.0, 11.5)
            ?: Regex("(?i)([0-9.]+)\\s*\\\"\\s*(?:AMOLED|OLED|IPS)").find(body)?.groupValues?.get(1)?.toDoubleOrNull()
        val panel = field("Type")?.takeIf { Regex("(?i)(AMOLED|OLED|IPS|LCD|LTPO)").containsMatchIn(it) }
            ?: Regex("(?i)(AMOLED|OLED|IPS LCD)").find(body)?.value
        val resolution = field("Resolution")?.let {
            Regex("(\\d{3,4})\\s*[x×]\\s*(\\d{3,4})").find(it)?.let { m ->
                "${maxOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}x${minOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())}"
            }
        }
        val refresh = Regex("(?i)(?:1\\s*[-–]\\s*)?(\\d{2,3})\\s*Hz").find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 30..250 }
        val peakNits = field("Peak brightness")?.let { int(it, 100..10000) }
            ?: Regex("(?i)(\\d{3,4})\\s*nits").find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 100..10000 }
        val weight = int(field("Weight"), 70..800)
        val dimensionText = field("Size", "Dimensions").orEmpty()
        val dimensionNumbers = Regex("\\d+(?:[.,]\\d+)?").findAll(dimensionText)
            .mapNotNull { it.value.replace(',', '.').toDoubleOrNull() }.toList()
        val widthMm = dimensionNumbers.getOrNull(0)?.takeIf { it in 40.0..120.0 }
        val heightMm = dimensionNumbers.getOrNull(1)?.takeIf { it in 90.0..250.0 }
        val thicknessMm = dimensionNumbers.getOrNull(2)?.takeIf { it in 3.0..25.0 }
        val battery = int(field("Capacity"), 1000..12000)
            ?: Regex("(?i)(\\d{4,5})\\s*mAh").find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1000..12000 }
        val wired = decimal(field("Fast charge", "Fast charging"), 1.0, 300.0)
            ?: Regex("(?i)(\\d{1,3}(?:[.,]\\d)?)\\s*W").find(body)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 1.0..300.0 }
        val ram = Regex("(?i)(\\d{1,2})\\s*GB\\s*RAM").findAll(body).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 1..64 }.distinct().sorted().toList()
        val storage = Regex("(?i)(\\d{2,4})\\s*GB(?:\\s*(?:storage|ROM))").findAll(body).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 16..4096 }.distinct().sorted().toList()
        val chipset = field("Model")?.takeIf { Regex("(?i)(Snapdragon|Dimensity|Helio|Exynos|Tensor|Kirin|Unisoc|Apple|Bionic)").containsMatchIn(it) }
            ?: Regex("(?i)(Snapdragon [A-Za-z0-9 +]+|Dimensity [A-Za-z0-9 +]+|Exynos [A-Za-z0-9 +]+|Tensor [A-Za-z0-9 +]+|Kirin [A-Za-z0-9 +]+)").find(body)?.value
        val cpu = field("CPU")
        val gpu = field("GPU")
        val nm = int(field("Nanometer"), 1..10)
        val cores = Regex("(?i)(dual|quad|hexa|octa|deca)-core").find(body)?.groupValues?.get(1)?.lowercase()?.let {
            when (it) { "dual" -> 2; "quad" -> 4; "hexa" -> 6; "octa" -> 8; "deca" -> 10; else -> 0 }
        } ?: 0
        val vendor = when {
            chipset.orEmpty().contains("Snapdragon", true) -> "Qualcomm"
            chipset.orEmpty().contains("Dimensity", true) || chipset.orEmpty().contains("Helio", true) -> "MediaTek"
            chipset.orEmpty().contains("Exynos", true) -> "Samsung"
            chipset.orEmpty().contains("Tensor", true) -> "Google"
            chipset.orEmpty().contains("Kirin", true) -> "HiSilicon"
            chipset.orEmpty().contains("Unisoc", true) -> "Unisoc"
            chipset.orEmpty().contains("Apple", true) -> "Apple"
            else -> "Другой"
        }
        val soc = chipset?.let {
            Soc(name = it, vendor = vendor, nm = nm ?: 0, cores = cores,
                cpu = cpu?.takeIf(String::isNotBlank) ?: "Нет данных",
                gpu = gpu?.takeIf(String::isNotBlank) ?: "Нет данных",
                year = device.year, classIndex = 0,
                note = "Характеристики чипа из Kimovil; класс производительности не оценивался.")
        }
        val ip = Regex("(?i)IP\\d{2}(?:/IP\\d{2})?").find(body)?.value
        val os = Regex("(?i)Android\\s+\\d+(?:\\.\\d+)?|iOS\\s+\\d+(?:\\.\\d+)?").find(body)?.value
        val antutu = Regex("(?i)(\\d{5,8})\\s*v(?:10|11)").find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 10000..10000000 }
        val mainCameraMp = Regex("(?i)Standard\\s+1\\s+Resolution\\s+(\\d{1,3})\\s*Mpx").find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..300 }
        val cameraModules = buildList {
            Regex("(?i)(Standard|Telephoto lens|Wide Angle lens|Selfie)\\s*(?:camera)?\\s*(?:1)?\\s*Resolution\\s*(\\d{1,3})\\s*Mpx").findAll(body).forEach { m ->
                add("${m.groupValues[1]}: ${m.groupValues[2]} MP")
            }
        }.distinct()
        val has5g = Regex("(?i)\\b5G\\b").containsMatchIn(body).takeIf { it }
        val usb = Regex("(?i)USB Type[- ]C(?:\\s*\\d(?:\\.\\d)?)?").find(body)?.value
        val updateYears = Regex("(?i)OS updates?:\\s*(\\d+)\\s*years?").find(body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..10 }
        val added = listOf(diagonal, panel, resolution, refresh, peakNits, weight, battery, wired, chipset, cpu, gpu, ip, os, antutu, mainCameraMp, widthMm, heightMm, thicknessMm).count { it != null } +
            listOf(ram.isNotEmpty(), storage.isNotEmpty()).count { it }
        if (added == 0) return@withContext null
        val sourceFields = buildMap<String, String> {
            if (chipset != null) put("soc", "kimovil-online")
            if (diagonal != null) put("displayInches", "kimovil-online")
            if (panel != null) put("panel", "kimovil-online")
            if (resolution != null) put("resolution", "kimovil-online")
            if (refresh != null) put("refreshHz", "kimovil-online")
            if (peakNits != null) put("peakNits", "kimovil-online")
            if (weight != null) put("weightG", "kimovil-online")
            if (widthMm != null) put("widthMm", "kimovil-online")
            if (heightMm != null) put("heightMm", "kimovil-online")
            if (thicknessMm != null) put("thicknessMm", "kimovil-online")
            if (battery != null) put("batteryMah", "kimovil-online")
            if (wired != null) put("wiredW", "kimovil-online")
            if (ram.isNotEmpty()) put("ramGb", "kimovil-online")
            if (storage.isNotEmpty()) put("storageGb", "kimovil-online")
            if (ip != null) put("ip", "kimovil-online")
            if (os != null) put("os", "kimovil-online")
            if (antutu != null) put("antutu", "kimovil-online")
            if (mainCameraMp != null) put("mainCameraMp", "kimovil-online")
            if (cameraModules.isNotEmpty()) put("cameras", "kimovil-online")
            if (has5g != null) put("has5g", "kimovil-online")
            if (usb != null) put("usb", "kimovil-online")
            if (updateYears != null) put("updateYears", "kimovil-online")
        }

        val enriched = device.copy(
            soc = chipset ?: device.soc,
            displayInches = diagonal ?: device.displayInches,
            panel = panel ?: device.panel,
            resolution = resolution ?: device.resolution,
            refreshHz = refresh ?: device.refreshHz,
            peakNits = peakNits ?: device.peakNits,
            weightG = weight ?: device.weightG,
            widthMm = widthMm ?: device.widthMm,
            heightMm = heightMm ?: device.heightMm,
            thicknessMm = thicknessMm ?: device.thicknessMm,
            batteryMah = battery ?: device.batteryMah,
            wiredW = wired ?: device.wiredW,
            mainCameraMp = mainCameraMp ?: device.mainCameraMp,
            cameras = (device.cameras + cameraModules).distinct(),
            has5g = has5g ?: device.has5g,
            usb = usb ?: device.usb,
            updateYears = updateYears ?: device.updateYears,
            ramGb = (device.ramGb + ram).distinct().sorted(),
            storageGb = (device.storageGb + storage).distinct().sorted(),
            ip = ip ?: device.ip,
            os = os ?: device.os,
            antutu = antutu ?: device.antutu,
            sources = (device.sources + "Kimovil (онлайн)").distinct(),
            updatedAt = LocalDate.now().toString()
        )
        if (enriched == device) return@withContext null
        KimovilDeviceData(enriched, soc)
    }

    private fun matches(device: Device, title: String): Boolean {
        val expected = norm(device.name.removePrefix(device.brand).ifBlank { device.fullName })
            .split(" ").filter { it.length > 1 && it !in setOf("5g", "global", "version") }
        val actual = norm(title).split(" ").toSet()
        return expected.isNotEmpty() && expected.count { it in actual } >= maxOf(1, (expected.size * 0.7).toInt())
    }

    private fun slug(value: String): String = value.lowercase(Locale.ROOT)
        .replace("&", " ").replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun norm(value: String): String = value.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ").trim()

    private companion object {
        const val UA = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36"
    }
}

package com.devicebase.data.source

import com.devicebase.domain.model.Device

/** Приводит данные разных источников к единому виду: единицы, названия брендов, формат разрешения. */
object CatalogBrandPolicy {
    val supportedBrands: Set<String> = setOf(
        "Apple", "Samsung", "Google", "OnePlus", "Xiaomi", "Redmi", "POCO",
        "Nothing", "OPPO", "Vivo", "Realme", "iQOO", "Motorola", "Sony", "ASUS",
        "Huawei", "Honor", "ZTE", "Nubia", "Tecno", "Infinix", "Meizu",
        "Fairphone", "Sharp", "TCL", "Lenovo"
    )
    const val MIN_COMPACT_RANKING_YEAR = 2020
    fun isSupported(brand: String): Boolean =
        supportedBrands.any { it.equals(brand.trim(), ignoreCase = true) }
}

object Normalizer {

    private val brandAliases = mapOf(
        "apple" to "Apple",
        "samsung" to "Samsung",
        "samsung electronics" to "Samsung",
        "google" to "Google",
        "oneplus" to "OnePlus",
        "one plus" to "OnePlus",
        "xiaomi" to "Xiaomi",
        "redmi" to "Redmi",
        "poco" to "POCO",
        "xiaomi poco" to "POCO",
        "nothing" to "Nothing",
        "oppo" to "OPPO",
        "vivo" to "Vivo",
        "realme" to "Realme",
        "motorola" to "Motorola",
        "sony" to "Sony",
        "asus" to "ASUS",
        "huawei" to "Huawei",
        "honor" to "Honor",
        "zte" to "ZTE",
        "nubia" to "Nubia",
        "lenovo" to "Lenovo",
        "tecno" to "Tecno",
        "honor" to "Honor",
        "iqoo" to "iQOO",
        "meizu" to "Meizu",
        "fairphone" to "Fairphone",
        "sharp" to "Sharp",
        "tcl" to "TCL",
        "lenovo" to "Lenovo",
        "infinix" to "Infinix"
    )

    fun brand(raw: String): String {
        val key = raw.trim().lowercase().replace(Regex("\\s+"), " ")
        return brandAliases[key] ?: raw.trim()
    }

    /** «1080 x 2400», «1080×2400», «2400x1080» → «2400x1080» (большая сторона первой). */
    fun resolution(raw: String): String? {
        val m = Regex("(\\d{3,5})\\s*[x×хХ*]\\s*(\\d{3,5})").find(raw) ?: return null
        val a = m.groupValues[1].toInt()
        val b = m.groupValues[2].toInt()
        return "${maxOf(a, b)}x${minOf(a, b)}"
    }

    private fun number(raw: String): Double? {
        val cleaned = raw.replace(',', '.').replace(Regex("(?<=\\d)[\\s ](?=\\d{3}\\b)"), "")
        return Regex("\\d+(?:\\.\\d+)?").find(cleaned)?.value?.toDoubleOrNull()
    }

    fun batteryMah(raw: String): Int? = number(raw)?.toInt()?.takeIf { it > 0 }

    fun watts(raw: String): Double? = number(raw)

    /** «6.7 inches», «6,7″», «6.7"» → 6.7 */
    fun inches(raw: String): Double? = number(raw)

    fun normalize(d: Device): Device {
        val res = resolution(d.resolution) ?: d.resolution
        val rawSoc = d.soc.trim().replace(Regex("\\s+"), " ")
        val validSoc = Regex("(?i)(Snapdragon|Dimensity|Helio|Exynos|Tensor|Kirin|Unisoc|Apple\\s+A\\d|Bionic|A\\d{2}\\s+Bionic)")
            .containsMatchIn(rawSoc) && !rawSoc.equals("Beta", ignoreCase = true)
        return d.copy(
            brand = brand(d.brand),
            name = d.name.trim().replace(Regex("\\s+"), " "),
            resolution = res,
            soc = rawSoc.takeIf { validSoc } ?: "Нет данных"
        )
    }
}

/** Проверка правдоподобия. Устройство с ошибками не попадает в базу. */
object Validator {
    /**
     * Validation is intentionally permissive: only a stable phone identity is mandatory.
     * Each present value is sanity-checked independently; missing RAM/cores/camera/battery
     * or release year must not discard an otherwise valid smartphone.
     */
    fun validate(d: Device, currentYear: Int = java.time.LocalDate.now().year): List<String> {
        val problems = mutableListOf<String>()
        if (d.id.isBlank()) problems += "пустой id"
        if (d.brand.isBlank() || d.name.isBlank()) problems += "нет бренда или названия"
        if (d.year > 0 && d.year !in 2005..(currentYear + 1)) problems += "год ${d.year} вне диапазона"
        if (d.displayInches > 0.0 && d.displayInches !in 3.0..11.5) problems += "диагональ ${d.displayInches}″ вне диапазона"
        d.refreshHz?.let { if (it !in 30..250) problems += "частота $it Гц вне диапазона" }
        if (d.batteryMah > 0 && d.batteryMah !in 1000..12000) problems += "аккумулятор ${d.batteryMah} мАч вне диапазона"
        if (d.weightG > 0 && d.weightG !in 70..800) problems += "вес ${d.weightG} г вне диапазона"
        d.thicknessMm?.let { if (it !in 1.0..25.0) problems += "толщина $it мм вне диапазона" }
        if (d.resolution.isNotBlank() && d.resolution != "Нет данных" &&
            !Regex("\\d{3,5}x\\d{3,5}").matches(d.resolution)) {
            problems += "разрешение «${d.resolution}» не распознано"
        }
        d.wiredW?.let { if (it < 0 || it > 300) problems += "зарядка $it Вт вне диапазона" }
        d.launchPriceUsd?.let { if (it <= 0 || it > 5000) problems += "цена $$it вне диапазона" }
        return problems
    }
}

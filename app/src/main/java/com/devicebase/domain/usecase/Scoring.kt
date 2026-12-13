package com.devicebase.domain.usecase

import com.devicebase.domain.model.Device
import com.devicebase.domain.model.Soc
import kotlin.math.ln
import kotlin.math.sqrt

enum class Category(val label: String, val weight: Double) {
    DISPLAY("Дисплей", 1.5),
    PERFORMANCE("Производительность", 2.0),
    CAMERA("Камеры", 1.5),
    BATTERY("Автономность", 1.5),
    CHARGING("Зарядка", 1.0),
    MEMORY("Память", 1.0),
    CONNECTIVITY("Связь", 0.5),
    BODY("Корпус", 1.0),
    SOFTWARE("Поддержка ПО", 1.0)
}

data class ScorePart(
    val category: Category,
    val score: Double?,
    val weight: Double,
    val contribution: Double?,
    val method: String
)

enum class RatingKind(val label: String, val unit: String) {
    OVERALL("Общий балл", "из 100"),
    PERFORMANCE("Производительность", "из 100"),
    GAMING("Игры", "из 100"),
    CAMERA("Камеры", "из 100"),
    BATTERY("Автономность", "из 100"),
    CHARGING("Зарядка", "из 100"),
    DISPLAY("Дисплей", "из 100"),
    VALUE("Цена / баллы", "баллов на 100 $"),
    COMPACT("Компактность", "из 100"),
    SOFTWARE("Поддержка ПО", "из 100")
}

class Scoring(private val socs: Map<String, Soc>) {
    private val normalizedSocs = socs.values.associateBy { normalizeSocName(it.name) }

    private fun normalizeSocName(raw: String): String = raw.lowercase()
        .replace(Regex("^(qualcomm|mediatek|samsung|apple|google|huawei|hisilicon|unisoc)\\s+"), "")
        .replace(Regex("[^a-z0-9]+"), "")
    fun soc(d: Device): Soc? = socs[d.soc] ?: normalizedSocs[normalizeSocName(d.soc)]
    private fun frac(v: Double, max: Double): Double = (v / max).coerceIn(0.0, 1.0)
    private fun available(parts: List<Pair<Double?, Double>>): Double? {
        val known = parts.filter { it.first != null }
        val weight = known.sumOf { it.second }
        return if (weight == 0.0) null else known.sumOf { it.first!! * it.second } / weight
    }

    private fun sourceScore(d: Device, key: String): Double? {
        // Approximate/estimated source scores are annotations only, never ranking evidence.
        if (d.benchmarks["${key}Approximate"] == "true") return null
        return d.benchmarks[key]?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
    }

    fun pixelsPerInch(d: Device): Double? {
        val parts = d.resolution.lowercase().split("x")
        if (parts.size != 2 || d.displayInches <= 0.0) return null
        val w = parts[0].trim().toDoubleOrNull() ?: return null
        val h = parts[1].trim().toDoubleOrNull() ?: return null
        return sqrt(w * w + h * h) / d.displayInches
    }

    fun ipRank(ip: String?): Double? {
        if (ip == null) return null
        if (ip.startsWith("Нет")) return 0.0
        return ip.filter { it.isDigit() }.take(2).toDoubleOrNull()
    }

    fun score(d: Device, c: Category): Double? = when (c) {
        Category.DISPLAY -> sourceScore(d, "nanoReviewDisplay") ?: available(listOf(
            d.refreshHz?.takeIf { it > 0 }?.let { frac(it.toDouble(), 144.0) * 100 } to 30.0,
            d.peakNits?.takeIf { it > 0 }?.let { frac(it.toDouble(), 4500.0) * 100 } to 30.0,
            pixelsPerInch(d)?.let { frac(it, 500.0) * 100 } to 25.0,
            (if (d.panel.contains("OLED", true) && !d.panel.contains("Нет данных", true)) 100.0 else
                if (d.panel.isBlank() || d.panel.contains("Нет данных", true)) null else 0.0) to 15.0
        ))
        Category.PERFORMANCE -> sourceScore(d, "nanoReviewPerformance") ?: run {
            // Только измеренные результаты конкретного смартфона. classIndex и RAM не являются бенчмарками.
            val antutu = d.antutu?.takeIf { it > 0 }?.let { frac(it.toDouble(), 3_000_000.0) * 100 }
            val single = d.geekbenchSingle?.takeIf { it > 0 }?.let { frac(it.toDouble(), 3_500.0) * 100 }
            val multi = d.geekbenchMulti?.takeIf { it > 0 }?.let { frac(it.toDouble(), 12_000.0) * 100 }
            available(listOf(antutu to 1.0, single to 1.0, multi to 1.0))
        }
        Category.CAMERA -> {
            // Отдельная оценка NanoReview, не производная от MP или количества объективов.
            sourceScore(d, "cameraScore")
        }
        Category.BATTERY -> sourceScore(d, "nanoReviewBattery") ?: d.batteryMah.takeIf { it in 1000..12000 }?.let { frac(it.toDouble(), 6000.0) * 100 }
        Category.CHARGING -> {
            val wired = d.wiredW
            if (wired == null || wired <= 0.0) null
            else frac(wired, 100.0) * 75 + frac(d.wirelessW ?: 0.0, 50.0) * 25
        }
        Category.MEMORY -> {
            val ram = d.maxRam.takeIf { it > 0 }?.let { frac(it.toDouble(), 16.0) * 100 }
            val storage = d.maxStorage.takeIf { it > 0 }?.let {
                (ln(it / 64.0) / ln(16.0)).coerceIn(0.0, 1.0) * 100
            }
            available(listOf(ram to 60.0, storage to 40.0))
        }
        Category.CONNECTIVITY -> sourceScore(d, "nanoReviewConnectivity") ?: run {
            val fiveG = d.has5g?.let { if (it) 100.0 else 0.0 }
            val usb = d.usb?.let {
                when {
                    it.contains("Lightning", true) -> 20.0
                    it.contains("3") -> 100.0
                    it.contains("2") -> 50.0
                    else -> 50.0
                }
            }
            available(listOf(fiveG to 50.0, usb to 50.0))
        }
        Category.BODY -> {
            val ip = ipRank(d.ip)?.let { when {
                it >= 68 -> 100.0
                it >= 67 -> 80.0
                it >= 65 -> 60.0
                it > 0 -> 40.0
                else -> 0.0
            } }
            val weight = d.weightG.takeIf { it in 80..800 }?.let { frac(230.0 - it, 100.0) * 100 }
            val thickness = d.thicknessMm?.takeIf { it in 1.0..25.0 }?.let { frac(9.5 - it, 2.5) * 100 }
            available(listOf(ip to 40.0, weight to 30.0, thickness to 30.0))
        }
        Category.SOFTWARE -> d.updateYears?.takeIf { it > 0 }?.let { frac(it.toDouble(), 7.0) * 100 }
    }

    fun methodology(c: Category): String = when (c) {
        Category.DISPLAY -> "При наличии используется отдельная оценка NanoReview (0–100); иначе рассчитывается по частоте (30%), яркости (30%), плотности пикселей (25%) и типу матрицы (15%)."
        Category.PERFORMANCE -> "При наличии используется отдельная оценка NanoReview Performance (0–100); иначе — результаты AnTuTu и Geekbench конкретного смартфона. Редакторский индекс SoC и объём RAM не подменяют измерения."
        Category.CAMERA -> "Отдельная оценка NanoReview Camera (0–100). Значение и отметка приблизительности сохраняются вместе с источником. Мегапиксели и количество объективов не считаются показателями качества."
        Category.BATTERY -> "При наличии используется оценка автономности NanoReview; иначе — ёмкость аккумулятора (6000 мАч и больше — 100 баллов)."
        Category.CHARGING -> "Проводная зарядка (до 75 баллов) + беспроводная (до 25). Без данных о проводной мощности оценка не строится."
        Category.MEMORY -> "RAM (60%) + накопитель (40%). Неизвестные параметры исключаются из расчёта."
        Category.CONNECTIVITY -> "При наличии используется отдельная оценка NanoReview; иначе — поддержка 5G (50%) + поколение USB (50%). Неизвестные параметры исключаются из расчёта."
        Category.BODY -> "Защита IP (40%) + вес (30%) + толщина (30%). Неизвестные параметры исключаются из расчёта."
        Category.SOFTWARE -> "Заявленный срок обновлений: 7 лет и больше — 100 баллов."
    }

    fun explain(d: Device): List<ScorePart> {
        val raw = Category.values().map { c -> Triple(c, score(d, c), c.weight) }
        val totalWeight = raw.filter { it.second != null }.sumOf { it.third }
        return raw.map { (c, s, w) ->
            ScorePart(c, s, w, if (s != null && totalWeight > 0) s * w / totalWeight else null, methodology(c))
        }
    }

    private fun overallIfAvailable(d: Device): Double? {
        val values = Category.values().mapNotNull { c -> score(d, c)?.let { it to c.weight } }
        val weight = values.sumOf { it.second }
        return if (weight == 0.0) null else values.sumOf { it.first * it.second } / weight
    }

    /** Legacy numeric API for comparisons; use rating(OVERALL) to exclude devices with no evidence. */
    fun overall(d: Device): Double = overallIfAvailable(d) ?: 0.0

    fun compactness(d: Device): Double? {
        val weight = d.weightG.takeIf { it in 80..800 }?.let { frac(230.0 - it, 100.0) * 50 }
        val size = d.displayInches.takeIf { it in 3.0..11.5 }?.let { frac(7.0 - it, 1.5) * 50 }
        return available(listOf(weight to 1.0, size to 1.0))
    }

    fun gaming(d: Device): Double? = sourceScore(d, "nanoReviewGaming")
        ?: d.benchmarks["3dmarkWildLifeExtreme"]?.toDoubleOrNull()?.takeIf { it > 0 }?.let { frac(it, 10_000.0) * 100 }

    fun value(d: Device): Double? {
        val p = d.launchPriceUsd ?: return null
        if (p <= 0) return null
        return (overallIfAvailable(d) ?: return null) / p * 100
    }

    fun rating(d: Device, kind: RatingKind): Double? = when (kind) {
        RatingKind.OVERALL -> overallIfAvailable(d)
        RatingKind.PERFORMANCE -> score(d, Category.PERFORMANCE)
        RatingKind.GAMING -> gaming(d)
        RatingKind.CAMERA -> score(d, Category.CAMERA)
        RatingKind.BATTERY -> score(d, Category.BATTERY)
        RatingKind.CHARGING -> score(d, Category.CHARGING)
        RatingKind.DISPLAY -> score(d, Category.DISPLAY)
        RatingKind.VALUE -> value(d)
        RatingKind.COMPACT -> compactness(d)
        RatingKind.SOFTWARE -> score(d, Category.SOFTWARE)
    }
}

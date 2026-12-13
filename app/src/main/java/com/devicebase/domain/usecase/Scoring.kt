package com.devicebase.domain.usecase

import com.devicebase.domain.model.Device
import com.devicebase.domain.model.Soc
import kotlin.math.ln
import java.util.concurrent.ConcurrentHashMap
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

/** Одна строка разбора итоговой оценки. contribution — вклад категории в итоговый балл. */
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
    SOFTWARE("Поддержка ПО", "из 100"),
    NR_OVERALL("NanoReview: общий", "из 100"),
    NR_CAMERA("NanoReview: камера", "из 100"),
    NR_PERFORMANCE("NanoReview: мощность", "из 100"),
    NR_DISPLAY("NanoReview: дисплей", "из 100"),
    NR_BATTERY("NanoReview: батарея", "из 100")
}

/**
 * Все баллы считаются по ЗАЯВЛЕННЫМ характеристикам устройства, а не по случайным числам
 * и не по результатам собственных тестов. Формулы описаны в README.
 * Если данных для категории нет, возвращается null и категория не участвует в сравнении.
 */
class Scoring(private val socs: Map<String, Soc>) {

    private companion object { const val MIN_OVERALL_CATEGORIES = 5 }

    /** Stable across app launches; used to validate persisted rating indexes. */
    fun cacheKey(): Int = socs.hashCode()

    fun soc(d: Device): Soc? = socs[d.soc]

    private fun frac(v: Double, max: Double): Double = (v / max).coerceIn(0.0, 1.0)

    /** Weighted average over known measurements only; missing fields are not treated as zero. */
    private fun weightedScore(parts: List<Pair<Double, Double>>): Double? {
        val weight = parts.sumOf { it.second }
        if (weight <= 0.0) return null
        return parts.sumOf { it.first * it.second } / weight * 100.0
    }

    fun pixelsPerInch(d: Device): Double? {
        val parts = d.resolution.lowercase().split("x")
        if (parts.size != 2) return null
        val w = parts[0].trim().toDoubleOrNull() ?: return null
        val h = parts[1].trim().toDoubleOrNull() ?: return null
        if (d.displayInches <= 0.0 || d.resolution == "Нет данных") return null
        return sqrt(w * w + h * h) / d.displayInches
    }

    /** Числовой ранг защиты: IP68 -> 68, «Нет» -> 0, неизвестно -> null. */
    fun ipRank(ip: String?): Double? {
        if (ip == null) return null
        if (ip.startsWith("Нет")) return 0.0
        return ip.filter { it.isDigit() }.take(2).toDoubleOrNull()
    }

    private class Cached(val device: Device, val scores: DoubleArray, val overall: Double, val knownCategories: Int)

    // Кэш посчитанных оценок: тысячи устройств сортируются и показываются много раз, считать каждый раз незачем.
    // Запись актуальна, пока в списке тот же самый объект устройства (проверка по ссылке).
    private val cache = ConcurrentHashMap<String, Cached>()

    private fun cached(d: Device): Cached {
        val hit = cache[d.id]
        if (hit != null && hit.device === d) return hit
        if (cache.size > 20_000) cache.clear()
        val cats = Category.values()
        val arr = DoubleArray(cats.size) { compute(d, cats[it]) ?: Double.NaN }
        var sum = 0.0
        var w = 0.0
        for (c in cats) {
            val v = arr[c.ordinal]
            if (!v.isNaN()) { sum += v * c.weight; w += c.weight }
        }
        val known = arr.count { !it.isNaN() }
        val fresh = Cached(d, arr, if (w == 0.0) 0.0 else sum / w, known)
        cache[d.id] = fresh
        return fresh
    }

    fun score(d: Device, c: Category): Double? = cached(d).scores[c.ordinal].let { if (it.isNaN()) null else it }

    /** Производительность по измеренным бенчмаркам (AnTuTu, Geekbench 6). Null, если измерений нет. */
    private fun benchPerformance(d: Device): Double? {
        var sum = 0.0
        var w = 0.0
        d.antutu?.takeIf { it > 0 }?.let { sum += frac(it.toDouble(), 5_200_000.0) * 0.5; w += 0.5 }
        d.geekbenchMulti?.takeIf { it > 0 }?.let { sum += frac(it.toDouble(), 13_000.0) * 0.25; w += 0.25 }
        d.geekbenchSingle?.takeIf { it > 0 }?.let { sum += frac(it.toDouble(), 4_200.0) * 0.25; w += 0.25 }
        return if (w == 0.0) null else sum / w * 100
    }

    private fun compute(d: Device, c: Category): Double? = when (c) {
        Category.DISPLAY -> {
            val ppi = pixelsPerInch(d)
            val parts = buildList {
                d.refreshHz?.let { add(frac(it.toDouble(), 144.0) to 30.0) }
                d.peakNits?.let { add(frac(it.toDouble(), 4500.0) to 30.0) }
                ppi?.let { add(frac(it, 500.0) to 25.0) }
                if (d.panel != "Нет данных" && d.panel.isNotBlank()) {
                    add((if (d.panel.contains("OLED", ignoreCase = true)) 1.0 else 0.0) to 15.0)
                }
            }
            weightedScore(parts)
        }
        Category.PERFORMANCE -> {
            // Если чип не найден в справочнике процессоров, оценки производительности нет (не ноль).
            benchPerformance(d)
                ?: d.nrPerformance?.toDouble()
                ?: soc(d)?.takeIf { it.classIndex > 0 }?.let { it.classIndex * 0.85 + frac(d.maxRam.toDouble(), 16.0) * 15 }
        }
        Category.CAMERA -> {
            val phoneArena = d.benchmarks["phonearena.cameraScore"]?.toDoubleOrNull()
                ?.div(160.0)?.times(100.0)?.coerceIn(0.0, 100.0)
            when {
                phoneArena != null && d.nrCamera != null -> (phoneArena + d.nrCamera.toDouble()) / 2.0
                phoneArena != null -> phoneArena
                d.nrCamera != null -> d.nrCamera.toDouble()
                d.cameras.isEmpty() && d.mainCameraMp == null -> null
                else -> {
                    // By specs alone image quality cannot be measured; cap is deliberately low.
                    val tele = d.cameras.any { it.contains("Телефото") || it.contains("Перископ") }
                    (frac((d.mainCameraMp ?: 0).toDouble(), 50.0) * 30 +
                        frac(d.cameras.size.toDouble(), 4.0) * 35 +
                        (if (tele) 35.0 else 0.0)) * 0.55
                }
            }
        }
        /* legacy camera formula replaced by source-backed score above */
        /*
            if (d.cameras.isEmpty() && d.mainCameraMp == null) {
                null
        }
        Category.BATTERY -> d.batteryMah.takeIf { it > 0 }?.let { frac(it.toDouble(), 6000.0) * 100 }
        Category.CHARGING -> weightedScore(buildList {
            d.wiredW?.takeIf { it > 0.0 }?.let { add(frac(it, 100.0) to 75.0) }
            d.wirelessW?.takeIf { it > 0.0 }?.let { add(frac(it, 50.0) to 25.0) }
        })
        Category.MEMORY -> {
            val parts = buildList {
                if (d.maxRam > 0) add(frac(d.maxRam.toDouble(), 16.0) to 60.0)
                if (d.maxStorage > 0) {
                    val storage = (ln(d.maxStorage / 64.0) / ln(16.0)).coerceIn(0.0, 1.0)
                    add(storage to 40.0)
                }
            }
            weightedScore(parts)
        }
        Category.CONNECTIVITY -> weightedScore(buildList {
            d.has5g?.let { add((if (it) 1.0 else 0.0) to 50.0) }
            d.usb?.let { usb ->
                val value = when {
                    usb.contains("Lightning", ignoreCase = true) -> 0.2
                    usb.contains("3") -> 1.0
                    usb.contains("2") -> 0.5
                    else -> 0.25
                }
                add(value to 50.0)
            }
        })
        Category.BODY -> weightedScore(buildList {
            ipRank(d.ip)?.let { add(frac(it, 69.0) to 40.0) }
            if (d.weightG > 0) add(frac(230.0 - d.weightG, 100.0) to 30.0)
            d.thicknessMm?.let { add(frac(9.5 - it, 2.5) to 30.0) }
        })
        Category.SOFTWARE -> d.updateYears?.let { frac(it.toDouble(), 7.0) * 100 }
    }

    /** Как устроена оценка категории (показывается пользователю). */
    fun methodology(c: Category): String = when (c) {
        Category.DISPLAY -> "Частота обновления (до 30 баллов, максимум при 144 Гц) + яркость (до 30, максимум 4500 нит) + плотность пикселей (до 25, максимум 500 ppi) + OLED-матрица (15)."
        Category.PERFORMANCE -> "По измерениям: AnTuTu (вес 50%, шкала до 5,2 млн) и Geekbench 6 — все ядра (25%, до 13 000) и одно ядро (25%, до 4 200). Результаты берутся у самого телефона, а если их нет — у его чипа (NanoReview). Если измерений нет совсем, берётся оценка производительности NanoReview, а затем редакторский индекс чипа."
        Category.CAMERA -> "Если доступны оба источника, усредняются NanoReview и PhoneArena (его camera score нормализуется по шкале до 160). Если доступен только один тестовый источник, используется его оценка. Иначе только по характеристикам: мегапиксели (до 30, предел 50 МП) + число модулей (до 35) + телефото (35), результат умножается на 0,55, то есть максимум 55 баллов: по спецификации качество снимков не оценить."
        Category.BATTERY -> "Ёмкость аккумулятора: 6000 мАч и больше — 100 баллов."
        Category.CHARGING -> "Проводная зарядка (до 75, максимум 100 Вт) + беспроводная (до 25, максимум 50 Вт). Если мощность неизвестна, категория не учитывается."
        Category.MEMORY -> "Оперативная память (до 60, максимум 16 ГБ) + накопитель (до 40, шкала логарифмическая от 64 ГБ до 1 ТБ)."
        Category.CONNECTIVITY -> "5G (50) + порт USB (USB 3.x — 50, USB 2.0 — 25, Lightning — 10)."
        Category.BODY -> "Защита от воды и пыли (до 40) + лёгкость (до 30, лучше меньше 230 г) + тонкость (до 30, лучше тоньше 9,5 мм)."
        Category.SOFTWARE -> "Срок обновлений: 7 лет и больше — 100 баллов. Если срок неизвестен, категория не учитывается."
    }

    fun explain(d: Device): List<ScorePart> {
        val raw = Category.values().map { c -> Triple(c, score(d, c), c.weight) }
        val totalWeight = raw.filter { it.second != null }.sumOf { it.third }
        return raw.map { (c, s, w) ->
            ScorePart(c, s, w, if (s != null && totalWeight > 0) s * w / totalWeight else null, methodology(c))
        }
    }

    /** An overall ranking needs meaningful coverage; one known category must never create a 100/100 flagship. */
    fun hasOverallCoverage(d: Device): Boolean = cached(d).knownCategories >= MIN_OVERALL_CATEGORIES

    fun overall(d: Device): Double = cached(d).let {
        if (it.knownCategories >= MIN_OVERALL_CATEGORIES) it.overall else 0.0
    }

    fun compactness(d: Device): Double = weightedScore(buildList {
        if (d.weightG > 0) add(frac(230.0 - d.weightG, 100.0) to 50.0)
        if (d.displayInches > 0.0) add(frac(7.0 - d.displayInches, 1.5) to 50.0)
    }) ?: 0.0

    fun gaming(d: Device): Double? =
        score(d, Category.PERFORMANCE)?.let { it * 0.7 + (d.refreshHz?.let { hz -> frac(hz.toDouble(), 144.0) * 30 } ?: 0.0) }

    /** Баллы общего рейтинга на каждые 100 долларов стартовой цены. */
    fun value(d: Device): Double? {
        val p = d.launchPriceUsd ?: return null
        if (p <= 0) return null
        if (!hasOverallCoverage(d)) return null
        return overall(d) / p * 100
    }

    fun rating(d: Device, kind: RatingKind): Double? = when (kind) {
        RatingKind.OVERALL -> overall(d).takeIf { hasOverallCoverage(d) }
        RatingKind.PERFORMANCE -> score(d, Category.PERFORMANCE)
        RatingKind.GAMING -> gaming(d)
        RatingKind.CAMERA -> score(d, Category.CAMERA)
        RatingKind.BATTERY -> score(d, Category.BATTERY)
        RatingKind.CHARGING -> score(d, Category.CHARGING)
        RatingKind.DISPLAY -> score(d, Category.DISPLAY)
        RatingKind.VALUE -> value(d)
        RatingKind.COMPACT -> compactness(d)
        RatingKind.SOFTWARE -> score(d, Category.SOFTWARE)
        RatingKind.NR_OVERALL -> d.nrScore?.toDouble()
        RatingKind.NR_CAMERA -> d.nrCamera?.toDouble()
        RatingKind.NR_PERFORMANCE -> d.nrPerformance?.toDouble()
        RatingKind.NR_DISPLAY -> d.nrDisplay?.toDouble()
        RatingKind.NR_BATTERY -> d.nrBattery?.toDouble()
    }
}

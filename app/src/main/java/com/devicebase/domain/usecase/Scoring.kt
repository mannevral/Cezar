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
        Category.CAMERA -> cameraScore(d)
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

    /**
     * Camera rating prioritizes controlled test results. Provider scales are normalized
     * independently; NanoReview is a fallback, never averaged with unlike lab protocols.
     * Missing test dimensions (notably a dedicated night score) are omitted and remaining
     * weights are renormalized. Hardware contributes only to versatility, not image quality.
     */
    data class CameraScoreBreakdown(
        val total: Double?,
        val photo: Double?,
        val video: Double?,
        val zoom: Double?,
        val night: Double?,
        val versatility: Double?,
        val evidence: String
    )

    private fun normalizedBenchmark(d: Device, key: String, ceiling: Double): Double? =
        d.benchmarks[key]?.toDoubleOrNull()?.takeIf { it > 0.0 }
            ?.let { (it / ceiling * 100.0).coerceIn(0.0, 100.0) }

    private fun averageKnown(values: List<Double?>): Double? {
        val known = values.filterNotNull()
        return known.takeIf { it.isNotEmpty() }?.average()
    }

    private fun cameraVersatility(d: Device): Double? {
        if (d.cameras.isEmpty()) return null
        val text = d.cameras.joinToString(" ").lowercase()
        val ultraWide = listOf("ультрашир", "сверхшир", "ultra-wide", "ultrawide", "ultra wide").any { text.contains(it) }
        val periscope = listOf("перископ", "periscope").any { text.contains(it) }
        val tele = periscope || listOf("телефото", "telephoto", "телеобъектив", "оптический зум").any { text.contains(it) }
        // This is a hardware-coverage score only, deliberately capped at 100.
        return (40.0 + (if (ultraWide) 20.0 else 0.0) +
            (if (tele) 25.0 else 0.0) + (if (periscope) 15.0 else 0.0)).coerceAtMost(100.0)
    }

    fun cameraBreakdown(d: Device): CameraScoreBreakdown {
        // DXOMARK native camera/photo/video/zoom scores are on an approximately 0–200 scale.
        // PhoneArena's published camera benchmark is normalized against its 0–160 reference.
        val dxoPhoto = normalizedBenchmark(d, "dxomark.photoScore", 200.0)
        val paPhoto = normalizedBenchmark(d, "phonearena.photoScore", 160.0)
        val dxoVideo = normalizedBenchmark(d, "dxomark.videoScore", 200.0)
        val paVideo = normalizedBenchmark(d, "phonearena.videoScore", 160.0)
        val dxoZoom = normalizedBenchmark(d, "dxomark.zoomScore", 200.0)
        val paZoom = normalizedBenchmark(d, "phonearena.zoom", 160.0)
        val dxoNight = normalizedBenchmark(d, "dxomark.nightScore", 200.0)
        val photo = averageKnown(listOf(dxoPhoto, paPhoto))
        val video = averageKnown(listOf(dxoVideo, paVideo))
        val zoom = averageKnown(listOf(dxoZoom, paZoom))
        val night = dxoNight
        val versatility = cameraVersatility(d)

        val measured = listOf(photo, video, zoom, night).any { it != null } ||
            normalizedBenchmark(d, "dxomark.cameraScore", 200.0) != null ||
            normalizedBenchmark(d, "phonearena.cameraScore", 160.0) != null

        if (!measured) {
            val fallback = d.nrCamera?.toDouble()?.takeIf { it >= 0.0 }
                ?: versatility?.times(0.55)
            return CameraScoreBreakdown(
                total = fallback, photo = null, video = null, zoom = null, night = null,
                versatility = versatility,
                evidence = when {
                    d.nrCamera != null -> "Только агрегированная оценка NanoReview; независимых тестов по компонентам нет."
                    versatility != null -> "Только набор модулей камеры; качество фото и видео не измерено. Балл ограничен 55/100."
                    else -> "Недостаточно данных для оценки камеры."
                }
            )
        }

        val dxoOverall = normalizedBenchmark(d, "dxomark.cameraScore", 200.0)
        val paOverall = normalizedBenchmark(d, "phonearena.cameraScore", 160.0)
        // If a lab has only a global result, use it as a broad test component without
        // pretending it is a separate photo or video result.
        val broadTest = averageKnown(listOf(dxoOverall, paOverall))
        // A lab's global camera score is already an aggregate test result. When no
        // category-specific lab measurements exist, use it directly rather than
        // blending it with a hardware checklist or NanoReview's unrelated scale.
        if (photo == null && video == null && zoom == null && night == null && broadTest != null) {
            return CameraScoreBreakdown(
                total = broadTest, photo = null, video = null, zoom = null, night = null,
                versatility = versatility,
                evidence = "Агрегированная оценка независимого теста; разбивки по фото/видео/зуму нет."
            )
        }
        val components = buildList {
            if (photo != null) add(photo to 35.0)
            if (video != null) add(video to 25.0)
            if (zoom != null) add(zoom to 15.0)
            if (night != null) add(night to 15.0)
            if (versatility != null) add(versatility to 10.0)
            if (isEmpty() && broadTest != null) add(broadTest to 100.0)
            else if (photo == null && video == null && zoom == null && night == null && broadTest != null) {
                add(broadTest to 90.0)
                if (versatility != null) add(versatility to 10.0)
            }
        }
        val totalWeight = components.sumOf { it.second }
        val total = components.takeIf { totalWeight > 0.0 }
            ?.sumOf { it.first * it.second }?.div(totalWeight)
        val evidence = buildList {
            if (photo != null) add("фото")
            if (video != null) add("видео")
            if (zoom != null) add("зум")
            if (night != null) add("ночная съёмка")
            if (versatility != null) add("набор модулей")
            if (night == null) add("ночной тест не найден")
        }.joinToString(", ")
        return CameraScoreBreakdown(total, photo, video, zoom, night, versatility, evidence)
    }

    private fun cameraScore(d: Device): Double? = cameraBreakdown(d).total

    /** Как устроена оценка категории (показывается пользователю). */
    fun methodology(c: Category): String = when (c) {
        Category.DISPLAY -> "Частота обновления (до 30 баллов, максимум при 144 Гц) + яркость (до 30, максимум 4500 нит) + плотность пикселей (до 25, максимум 500 ppi) + OLED-матрица (15)."
        Category.PERFORMANCE -> "По измерениям: AnTuTu (вес 50%, шкала до 5,2 млн) и Geekbench 6 — все ядра (25%, до 13 000) и одно ядро (25%, до 4 200). Результаты берутся у самого телефона, а если их нет — у его чипа (NanoReview). Если измерений нет совсем, берётся оценка производительности NanoReview, а затем редакторский индекс чипа."
        Category.CAMERA -> "Приоритет независимым тестам: фото — 35%, видео — 25%, зум — 15%, ночная съёмка — 15%, универсальность набора модулей — 10%. DXOMARK и PhoneArena нормализуются отдельно и усредняются только внутри одинакового типа теста. Отсутствующие компоненты исключаются с пересчётом весов; ночной балл не выдумывается. Если доступен только общий балл лабораторного теста без разбивки, используется он отдельно. NanoReview — запасной источник без искусственного ограничения балла; оценка только по набору модулей ограничена 55/100."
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

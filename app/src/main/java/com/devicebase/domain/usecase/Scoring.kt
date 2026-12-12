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
    SOFTWARE("Поддержка ПО", "из 100")
}

/**
 * Все баллы считаются по ЗАЯВЛЕННЫМ характеристикам устройства, а не по случайным числам
 * и не по результатам собственных тестов. Формулы описаны в README.
 * Если данных для категории нет, возвращается null и категория не участвует в сравнении.
 */
class Scoring(private val socs: Map<String, Soc>) {

    fun soc(d: Device): Soc? = socs[d.soc]

    private fun frac(v: Double, max: Double): Double = (v / max).coerceIn(0.0, 1.0)

    fun pixelsPerInch(d: Device): Double? {
        val parts = d.resolution.lowercase().split("x")
        if (parts.size != 2) return null
        val w = parts[0].trim().toDoubleOrNull() ?: return null
        val h = parts[1].trim().toDoubleOrNull() ?: return null
        if (d.displayInches <= 0.0) return null
        return sqrt(w * w + h * h) / d.displayInches
    }

    /** Числовой ранг защиты: IP68 -> 68, «Нет» -> 0, неизвестно -> null. */
    fun ipRank(ip: String?): Double? {
        if (ip == null) return null
        if (ip.startsWith("Нет")) return 0.0
        return ip.filter { it.isDigit() }.take(2).toDoubleOrNull()
    }

    fun score(d: Device, c: Category): Double? = when (c) {
        Category.DISPLAY -> {
            val ppi = pixelsPerInch(d)
            val oled = if (d.panel.contains("OLED", ignoreCase = true)) 15.0 else 0.0
            (d.refreshHz?.let { frac(it.toDouble(), 144.0) * 30 } ?: 0.0) +
                (d.peakNits?.let { frac(it.toDouble(), 4500.0) * 30 } ?: 0.0) +
                (ppi?.let { frac(it, 500.0) * 25 } ?: 0.0) + oled
        }
        Category.PERFORMANCE -> {
            // Если чип не найден в справочнике процессоров, оценки производительности нет (не ноль).
            soc(d)?.let { it.classIndex * 0.85 + frac(d.maxRam.toDouble(), 16.0) * 15 }
        }
        Category.CAMERA -> {
            if (d.cameras.isEmpty() && d.mainCameraMp == null) {
                null
            } else {
                val tele = d.cameras.any { it.contains("Телефото") || it.contains("Перископ") }
                frac((d.mainCameraMp ?: 0).toDouble(), 50.0) * 40 +
                    frac(d.cameras.size.toDouble(), 4.0) * 30 +
                    (if (tele) 30.0 else 0.0)
            }
        }
        Category.BATTERY -> frac(d.batteryMah.toDouble(), 6000.0) * 100
        Category.CHARGING -> {
            val wired = d.wiredW
            if (wired == null) null
            else frac(wired, 100.0) * 75 + frac(d.wirelessW ?: 0.0, 50.0) * 25
        }
        Category.MEMORY -> {
            val storage = if (d.maxStorage > 0) (ln(d.maxStorage / 64.0) / ln(16.0)).coerceIn(0.0, 1.0) else 0.0
            frac(d.maxRam.toDouble(), 16.0) * 60 + storage * 40
        }
        Category.CONNECTIVITY -> {
            val usb = d.usb
            val usbScore = when {
                usb == null -> 0.0
                usb.contains("Lightning") -> 10.0
                usb.contains("3") -> 50.0
                usb.contains("2") -> 25.0
                else -> 0.0
            }
            (if (d.has5g == true) 50.0 else 0.0) + usbScore
        }
        Category.BODY -> {
            val ip = d.ip
            val ipPart = when {
                ip == null -> 0.0
                ip.startsWith("IP68") || ip.startsWith("IP69") -> 40.0
                ip.startsWith("IP67") -> 32.0
                ip.startsWith("IP6") || ip.startsWith("IP5") -> 20.0
                else -> 0.0
            }
            ipPart + frac(230.0 - d.weightG, 100.0) * 30 + (d.thicknessMm?.let { frac(9.5 - it, 2.5) * 30 } ?: 15.0)
        }
        Category.SOFTWARE -> d.updateYears?.let { frac(it.toDouble(), 7.0) * 100 }
    }

    /** Как устроена оценка категории (показывается пользователю). */
    fun methodology(c: Category): String = when (c) {
        Category.DISPLAY -> "Частота обновления (до 30 баллов, максимум при 144 Гц) + яркость (до 30, максимум 4500 нит) + плотность пикселей (до 25, максимум 500 ppi) + OLED-матрица (15)."
        Category.PERFORMANCE -> "Индекс класса чипа × 0,85 + оперативная память (до 15, максимум при 16 ГБ). Индекс — редакторская оценка поколения и класса чипа, а не результат бенчмарка."
        Category.CAMERA -> "Разрешение основной камеры (до 40, предел 50 МП: больше мегапикселей баллов не добавляет) + число модулей (до 30, максимум 4) + телефото или перископ (30)."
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

    fun overall(d: Device): Double {
        var sum = 0.0
        var w = 0.0
        for (c in Category.values()) {
            val s = score(d, c)
            if (s != null) {
                sum += s * c.weight
                w += c.weight
            }
        }
        return if (w == 0.0) 0.0 else sum / w
    }

    fun compactness(d: Device): Double =
        frac(230.0 - d.weightG, 100.0) * 50 + frac(7.0 - d.displayInches, 1.5) * 50

    fun gaming(d: Device): Double? =
        score(d, Category.PERFORMANCE)?.let { it * 0.7 + (d.refreshHz?.let { hz -> frac(hz.toDouble(), 144.0) * 30 } ?: 0.0) }

    /** Баллы общего рейтинга на каждые 100 долларов стартовой цены. */
    fun value(d: Device): Double? {
        val p = d.launchPriceUsd ?: return null
        if (p <= 0) return null
        return overall(d) / p * 100
    }

    fun rating(d: Device, kind: RatingKind): Double? = when (kind) {
        RatingKind.OVERALL -> overall(d)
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

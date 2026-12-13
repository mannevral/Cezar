package com.devicebase.domain.usecase

import com.devicebase.domain.model.Device

enum class Focus(val label: String) {
    CAMERA("Камера"),
    PERFORMANCE("Производительность"),
    BATTERY("Автономность"),
    DISPLAY("Дисплей"),
    COMPACT("Компактность"),
    SOFTWARE("Обновления")
}

data class FinderCriteria(
    val budgetUsd: Int? = null,
    val minInches: Double? = null,
    val maxInches: Double? = null,
    /** Важность каждого критерия от 0 до 1. */
    val weights: Map<Focus, Float> = Focus.values().associateWith { 0.5f },
    val brands: Set<String> = emptySet(),
    val minRamGb: Int = 0,
    val minStorageGb: Int = 0
)

data class FinderResult(
    val device: Device,
    val score: Double,
    val met: List<String>,
    val unmet: List<String>,
    val summary: String
)

object SmartphoneFinder {

    private const val STRONG = 70.0
    private const val WEAK = 50.0
    private const val MIN_WEIGHT = 0.3f
    private const val PENALTY = 10.0

    fun focusScore(d: Device, f: Focus, scoring: Scoring): Double? = when (f) {
        Focus.CAMERA -> scoring.score(d, Category.CAMERA)
        Focus.PERFORMANCE -> scoring.score(d, Category.PERFORMANCE)
        Focus.BATTERY -> scoring.score(d, Category.BATTERY)
        Focus.DISPLAY -> scoring.score(d, Category.DISPLAY)
        Focus.COMPACT -> scoring.compactness(d)
        Focus.SOFTWARE -> scoring.score(d, Category.SOFTWARE)
    }

    fun find(devices: List<Device>, criteria: FinderCriteria, scoring: Scoring): List<FinderResult> {
        val candidates = devices.filter { d ->
            (criteria.brands.isEmpty() || d.brand in criteria.brands) &&
                (d.maxRam == 0 || d.maxRam >= criteria.minRamGb) &&
                (d.maxStorage == 0 || d.maxStorage >= criteria.minStorageGb) &&
                (criteria.budgetUsd == null || d.launchPriceUsd == null || d.launchPriceUsd <= criteria.budgetUsd)
        }
        // Вес критерия возводим в квадрат, чтобы сдвиг ползунка заметно менял выдачу.
        fun w2(f: Focus): Double = (criteria.weights[f] ?: 0f).toDouble().let { it * it }
        val totalWeight = Focus.values().sumOf { w2(it) }
        // Абсолютный балл у похожих флагманов почти одинаков, поэтому половина оценки — место среди кандидатов (перцентиль).
        val sorted: Map<Focus, DoubleArray> = Focus.values().associateWith { f ->
            candidates.mapNotNull { d -> focusScore(d, f, scoring) }.toDoubleArray().also { it.sort() }
        }
        fun lowerBound(a: DoubleArray, x: Double): Int {
            var lo = 0; var hi = a.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] < x) lo = m + 1 else hi = m }
            return lo
        }
        fun upperBound(a: DoubleArray, x: Double): Int {
            var lo = 0; var hi = a.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] <= x) lo = m + 1 else hi = m }
            return lo
        }
        fun percentile(f: Focus, s: Double): Double {
            val all = sorted.getValue(f)
            if (all.size < 2) return s
            val below = lowerBound(all, s)
            val equal = upperBound(all, s) - below
            return (below + 0.5 * equal) / all.size * 100.0
        }

        return candidates.map { d ->
            val met = mutableListOf<String>()
            val unmet = mutableListOf<String>()
            var weighted = 0.0
            var availableWeight = 0.0
            var penalty = 0.0

            for (f in Focus.values()) {
                val w = (criteria.weights[f] ?: 0f)
                val s = focusScore(d, f, scoring)
                if (s == null) {
                    if (w >= MIN_WEIGHT) unmet += "${f.label}: нет подтверждённых данных"
                    continue
                }
                val criterionWeight = if (totalWeight > 0) w2(f) else 1.0
                val blended = 0.5 * s + 0.5 * percentile(f, s)
                weighted += blended * criterionWeight
                availableWeight += criterionWeight
                if (w >= MIN_WEIGHT) {
                    if (s >= STRONG) met += "${f.label}: ${s.toInt()}/100"
                    else if (s < WEAK) unmet += "${f.label}: только ${s.toInt()}/100"
                }
            }

            if (criteria.budgetUsd != null) {
                if (d.launchPriceUsd == null) {
                    unmet += "Цена неизвестна — бюджет проверить нельзя"
                    penalty += PENALTY / 2
                } else {
                    met += "Укладывается в бюджет (\$${d.launchPriceUsd})"
                }
            }
            if (criteria.minRamGb > 0) {
                when {
                    d.maxRam == 0 -> {
                        unmet += "Оперативная память неизвестна — требование ${criteria.minRamGb} ГБ проверить нельзя"
                        penalty += PENALTY / 2
                    }
                    d.maxRam >= criteria.minRamGb -> met += "Оперативной памяти не менее ${criteria.minRamGb} ГБ"
                }
            }
            if (criteria.minStorageGb > 0) {
                when {
                    d.maxStorage == 0 -> {
                        unmet += "Объём накопителя неизвестен — требование ${criteria.minStorageGb} ГБ проверить нельзя"
                        penalty += PENALTY / 2
                    }
                    d.maxStorage >= criteria.minStorageGb -> met += "Накопитель не менее ${criteria.minStorageGb} ГБ"
                }
            }

            val minIn = criteria.minInches
            val maxIn = criteria.maxInches
            if (minIn != null || maxIn != null) {
                if (d.displayInches <= 0.0) {
                    unmet += "Диагональ неизвестна — проверить диапазон нельзя"
                } else {
                    val tooSmall = minIn != null && d.displayInches < minIn
                    val tooBig = maxIn != null && d.displayInches > maxIn
                    if (tooSmall || tooBig) {
                        unmet += "Диагональ ${d.displayInches}″ вне желаемого диапазона"
                        penalty += PENALTY
                    } else {
                        met += "Диагональ ${d.displayInches}″ подходит"
                    }
                }
            }

            val score = (if (availableWeight > 0.0) weighted / availableWeight else 0.0).minus(penalty).coerceIn(0.0, 100.0)
            val top = met.firstOrNull { it.contains("/100") }
            val summary = when {
                top != null && unmet.isEmpty() -> "Рекомендуем: подходит по всем важным критериям, сильнее всего — $top."
                top != null -> "Рекомендуем с оговорками: сильные стороны — $top, но есть компромиссы."
                else -> "Подходит частично: нет явных лидерских качеств по выбранным приоритетам."
            }
            FinderResult(d, score, met, unmet, summary)
        }.sortedByDescending { it.score }
    }
}

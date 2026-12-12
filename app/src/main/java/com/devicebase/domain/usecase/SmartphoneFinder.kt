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

    fun focusScore(d: Device, f: Focus, scoring: Scoring): Double = when (f) {
        Focus.CAMERA -> scoring.score(d, Category.CAMERA) ?: 0.0
        Focus.PERFORMANCE -> scoring.score(d, Category.PERFORMANCE) ?: 0.0
        Focus.BATTERY -> scoring.score(d, Category.BATTERY) ?: 0.0
        Focus.DISPLAY -> scoring.score(d, Category.DISPLAY) ?: 0.0
        Focus.COMPACT -> scoring.compactness(d)
        Focus.SOFTWARE -> scoring.score(d, Category.SOFTWARE) ?: 0.0
    }

    fun find(devices: List<Device>, criteria: FinderCriteria, scoring: Scoring): List<FinderResult> {
        val candidates = devices.filter { d ->
            (criteria.brands.isEmpty() || d.brand in criteria.brands) &&
                d.maxRam >= criteria.minRamGb &&
                d.maxStorage >= criteria.minStorageGb &&
                (criteria.budgetUsd == null || d.launchPriceUsd == null || d.launchPriceUsd <= criteria.budgetUsd)
        }
        val totalWeight = Focus.values().sumOf { (criteria.weights[it] ?: 0f).toDouble() }

        return candidates.map { d ->
            val met = mutableListOf<String>()
            val unmet = mutableListOf<String>()
            var weighted = 0.0
            var penalty = 0.0

            for (f in Focus.values()) {
                val w = (criteria.weights[f] ?: 0f)
                val s = focusScore(d, f, scoring)
                weighted += if (totalWeight > 0) s * w / totalWeight else s / Focus.values().size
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
            val minIn = criteria.minInches
            val maxIn = criteria.maxInches
            if (minIn != null || maxIn != null) {
                val tooSmall = minIn != null && d.displayInches < minIn
                val tooBig = maxIn != null && d.displayInches > maxIn
                if (tooSmall || tooBig) {
                    unmet += "Диагональ ${d.displayInches}″ вне желаемого диапазона"
                    penalty += PENALTY
                } else {
                    met += "Диагональ ${d.displayInches}″ подходит"
                }
            }

            val score = (weighted - penalty).coerceIn(0.0, 100.0)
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

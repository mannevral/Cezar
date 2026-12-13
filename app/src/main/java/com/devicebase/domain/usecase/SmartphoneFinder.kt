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

    fun find(devices: List<Device>, criteria: FinderCriteria, scoring: Scoring): List<FinderResult> =
        findInternal(devices, criteria, scoring, null)

    /** Memory-bounded variant for screens that display only the best few recommendations. */
    fun findTop(devices: List<Device>, criteria: FinderCriteria, scoring: Scoring, limit: Int = 10): List<FinderResult> =
        findInternal(devices, criteria, scoring, limit.coerceAtLeast(1))

    /**
     * Two-pass finder for very large catalogs. It keeps only six primitive score arrays and the
     * final top-N devices in memory; device objects are decoded from Room in small batches.
     */
    suspend fun findTopStreaming(
        totalRows: Int,
        loadBatch: suspend (offset: Int, limit: Int) -> List<Device>,
        criteria: FinderCriteria,
        scoring: Scoring,
        limit: Int = 10
    ): List<FinderResult> {
        if (totalRows <= 0) return emptyList()
        fun eligible(d: Device): Boolean =
            (criteria.brands.isEmpty() || d.brand in criteria.brands) &&
                d.maxRam >= criteria.minRamGb &&
                d.maxStorage >= criteria.minStorageGb &&
                (criteria.budgetUsd == null || d.launchPriceUsd == null || d.launchPriceUsd <= criteria.budgetUsd)

        val scoreArrays = Focus.values().associateWith { DoubleArray(totalRows) }
        var candidateCount = 0
        var offset = 0
        while (offset < totalRows) {
            val batch = loadBatch(offset, 200)
            if (batch.isEmpty()) break
            for (device in batch) if (eligible(device)) {
                for (focus in Focus.values()) {
                    scoreArrays.getValue(focus)[candidateCount] = focusScore(device, focus, scoring)
                }
                candidateCount++
            }
            offset += batch.size
        }
        if (candidateCount == 0) return emptyList()

        val sorted = scoreArrays.mapValues { (_, values) ->
            values.copyOf(candidateCount).also { it.sort() }
        }
        fun lowerBound(a: DoubleArray, x: Double): Int {
            var lo = 0
            var hi = a.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (a[m] < x) lo = m + 1 else hi = m
            }
            return lo
        }
        fun upperBound(a: DoubleArray, x: Double): Int {
            var lo = 0
            var hi = a.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (a[m] <= x) lo = m + 1 else hi = m
            }
            return lo
        }
        fun percentile(focus: Focus, score: Double): Double {
            val values = sorted.getValue(focus)
            val below = lowerBound(values, score)
            val equal = upperBound(values, score) - below
            return if (values.size < 2) score else (below + 0.5 * equal) / values.size * 100.0
        }

        fun w2(focus: Focus): Double {
            val weight = (criteria.weights[focus] ?: 0f).toDouble()
            return weight * weight
        }
        val totalWeight = Focus.values().sumOf { w2(it) }
        val best = java.util.PriorityQueue<FinderResult>(compareBy { it.score })
        offset = 0
        while (offset < totalRows) {
            val batch = loadBatch(offset, 200)
            if (batch.isEmpty()) break
            for (device in batch) {
                if (!eligible(device)) continue
                val met = mutableListOf<String>()
                val unmet = mutableListOf<String>()
                var weighted = 0.0
                var penalty = 0.0
                for (focus in Focus.values()) {
                    val weight = criteria.weights[focus] ?: 0f
                    val score = focusScore(device, focus, scoring)
                    val blended = 0.5 * score + 0.5 * percentile(focus, score)
                    weighted += if (totalWeight > 0) blended * w2(focus) / totalWeight else blended / Focus.values().size
                    if (weight >= MIN_WEIGHT) {
                        if (score >= STRONG) met += "${focus.label}: ${score.toInt()}/100"
                        else if (score < WEAK) unmet += "${focus.label}: только ${score.toInt()}/100"
                    }
                }
                if (criteria.budgetUsd != null) {
                    if (device.launchPriceUsd == null) {
                        unmet += "Цена неизвестна — бюджет проверить нельзя"
                        penalty += PENALTY / 2
                    } else met += "Укладывается в бюджет (\${device.launchPriceUsd})"
                }
                val minIn = criteria.minInches
                val maxIn = criteria.maxInches
                if (minIn != null || maxIn != null) {
                    val outOfRange = (minIn != null && device.displayInches < minIn) ||
                        (maxIn != null && device.displayInches > maxIn)
                    if (outOfRange) {
                        unmet += "Диагональ ${device.displayInches}″ вне желаемого диапазона"
                        penalty += PENALTY
                    } else met += "Диагональ ${device.displayInches}″ подходит"
                }
                val finalScore = (weighted - penalty).coerceIn(0.0, 100.0)
                val top = met.firstOrNull { it.contains("/100") }
                val summary = when {
                    top != null && unmet.isEmpty() -> "Рекомендуем: подходит по всем важным критериям, сильнее всего — $top."
                    top != null -> "Рекомендуем с оговорками: сильные стороны — $top, но есть компромиссы."
                    else -> "Подходит частично: нет явных лидерских качеств по выбранным приоритетам."
                }
                val result = FinderResult(device, finalScore, met, unmet, summary)
                if (best.size < limit.coerceAtLeast(1)) best.add(result)
                else if (finalScore > best.peek().score) {
                    best.poll()
                    best.add(result)
                }
            }
            offset += batch.size
        }
        return best.toList().sortedByDescending { it.score }
    }

    private fun findInternal(devices: List<Device>, criteria: FinderCriteria, scoring: Scoring, limit: Int?): List<FinderResult> {
        val candidates = devices.filter { d ->
            (criteria.brands.isEmpty() || d.brand in criteria.brands) &&
                d.maxRam >= criteria.minRamGb &&
                d.maxStorage >= criteria.minStorageGb &&
                (criteria.budgetUsd == null || d.launchPriceUsd == null || d.launchPriceUsd <= criteria.budgetUsd)
        }
        // Вес критерия возводим в квадрат, чтобы сдвиг ползунка заметно менял выдачу.
        fun w2(f: Focus): Double = (criteria.weights[f] ?: 0f).toDouble().let { it * it }
        val totalWeight = Focus.values().sumOf { w2(it) }
        // Абсолютный балл у похожих флагманов почти одинаков, поэтому половина оценки — место среди кандидатов (перцентиль).
        // Calculate each criterion once per candidate. This avoids repeating expensive scoring
        // while ranking large catalogs (e.g. 100k imported phones).
        val rawScores: Map<Focus, DoubleArray> = Focus.values().associateWith { f ->
            DoubleArray(candidates.size) { i -> focusScore(candidates[i], f, scoring) }
        }
        val sorted: Map<Focus, DoubleArray> = rawScores.mapValues { (_, values) -> values.copyOf().also { it.sort() } }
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

        val results = ArrayList<FinderResult>(if (limit == null) candidates.size else limit)
        val best = if (limit == null) null else java.util.PriorityQueue<FinderResult>(compareBy { it.score })
        candidates.forEachIndexed { index, d ->
            val met = mutableListOf<String>()
            val unmet = mutableListOf<String>()
            var weighted = 0.0
            var penalty = 0.0

            for (f in Focus.values()) {
                val w = (criteria.weights[f] ?: 0f)
                val s = rawScores.getValue(f)[index]
                val blended = 0.5 * s + 0.5 * percentile(f, s)
                weighted += if (totalWeight > 0) blended * w2(f) / totalWeight else blended / Focus.values().size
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
            val result = FinderResult(d, score, met, unmet, summary)
            if (best == null) {
                results += result
            } else if (best.size < limit!!) {
                best.add(result)
            } else if (score > best.peek().score) {
                best.poll()
                best.add(result)
            }
        }
        return (best?.toList() ?: results).sortedByDescending { it.score }
    }
}

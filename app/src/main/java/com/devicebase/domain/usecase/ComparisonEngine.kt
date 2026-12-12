package com.devicebase.domain.usecase

import com.devicebase.domain.model.Device

data class CompareRow(
    val spec: Spec,
    val texts: List<String>,
    /** Индексы устройств с лучшим значением (пусто, если все равны или сравнить нельзя). */
    val best: Set<Int>,
    val allEqual: Boolean
)

data class CompareResult(
    val devices: List<Device>,
    val rows: List<CompareRow>,
    val categoryScores: Map<Category, List<Double?>>,
    /** Победители по категориям. Пустое множество — ничья или нет данных. */
    val winners: Map<Category, Set<Int>>,
    val wins: List<Int>,
    val overallWinner: Int?,
    val strengths: List<List<String>>,
    val weaknesses: List<List<String>>,
    val differences: List<String>,
    val scenarios: List<String>
)

object ComparisonEngine {

    private const val TIE_EPS = 1.0
    private const val WEAK_SPREAD = 10.0

    fun compare(devices: List<Device>, scoring: Scoring, units: UnitSystem = UnitSystem.METRIC): CompareResult {
        val ctx = SpecContext(scoring, units)
        val rows = Specs.all.map { spec -> buildRow(spec, devices, ctx) }

        val scores = Category.values().associateWith { c -> devices.map { scoring.score(it, c) } }

        val winners = Category.values().associateWith { c -> winnersOf(scores.getValue(c)) }
        val wins = devices.indices.map { i -> winners.values.count { i in it } }

        val overalls = devices.map { scoring.overall(it) }
        val overallWinner: Int? = if (devices.isEmpty()) null else {
            val maxWins = wins.maxOrNull() ?: 0
            val leaders = devices.indices.filter { wins[it] == maxWins }
            leaders.maxByOrNull { overalls[it] }
        }

        val strengths = devices.indices.map { i ->
            Category.values().filter { i in winners.getValue(it) }.map { it.label }
        }
        val weaknesses = devices.indices.map { i ->
            Category.values().filter { c -> isWeakest(i, scores.getValue(c)) }.map { it.label }
        }

        return CompareResult(
            devices = devices,
            rows = rows,
            categoryScores = scores,
            winners = winners,
            wins = wins,
            overallWinner = overallWinner,
            strengths = strengths,
            weaknesses = weaknesses,
            differences = differences(rows, devices),
            scenarios = scenarios(devices, scoring)
        )
    }

    private fun buildRow(spec: Spec, devices: List<Device>, ctx: SpecContext): CompareRow {
        val texts = devices.map { spec.text(it, ctx) }
        val allEqual = texts.distinct().size <= 1
        var best: Set<Int> = emptySet()
        if (spec.direction != Direction.NONE && devices.size >= 2) {
            val values = devices.map { spec.numeric(it, ctx) }
            val known = values.filterNotNull()
            if (known.size >= 2 && known.distinct().size > 1) {
                val target = if (spec.direction == Direction.HIGHER) known.max() else known.min()
                best = values.indices.filter { values[it] == target }.toSet()
            }
        }
        return CompareRow(spec, texts, best, allEqual)
    }

    private fun winnersOf(scores: List<Double?>): Set<Int> {
        val known = scores.filterNotNull()
        if (known.size < 2) return emptySet()
        val max = known.max()
        val min = known.min()
        if (max - min < TIE_EPS) return emptySet()
        return scores.indices.filter { val s = scores[it]; s != null && max - s < 0.01 }.toSet()
    }

    private fun isWeakest(i: Int, scores: List<Double?>): Boolean {
        val known = scores.filterNotNull()
        val mine = scores[i] ?: return false
        if (known.size < 2) return false
        val max = known.max()
        val min = known.min()
        return max - min >= WEAK_SPREAD && mine - min < 0.01
    }

    private fun differences(rows: List<CompareRow>, devices: List<Device>): List<String> {
        if (devices.size < 2) return emptyList()
        return rows
            .filter { !it.allEqual && it.spec.direction != Direction.NONE }
            .mapNotNull { row ->
                val ctxValues = row.texts
                val spread = relativeSpread(row, devices) ?: return@mapNotNull null
                Triple(spread, row.spec.label, ctxValues)
            }
            .sortedByDescending { it.first }
            .take(5)
            .map { (_, label, texts) -> label + ": " + texts.joinToString(" / ") }
    }

    private fun relativeSpread(row: CompareRow, devices: List<Device>): Double? {
        val ctx = SpecContext(Scoring(emptyMap()))
        val values = devices.mapNotNull { row.spec.numeric(it, ctx) }
        if (values.size < 2) return null
        val max = values.max()
        val min = values.min()
        if (max <= 0.0) return null
        return (max - min) / max
    }

    private fun scenarios(devices: List<Device>, scoring: Scoring): List<String> {
        if (devices.size < 2) return emptyList()
        val out = mutableListOf<String>()
        fun add(title: String, values: List<Double?>, higherIsBetter: Boolean = true) {
            val known = values.filterNotNull()
            if (known.size < 2) return
            val target = if (higherIsBetter) known.max() else known.min()
            val idx = values.indices.filter { val v = values[it]; v != null && Math.abs(v - target) < 0.5 }
            if (idx.size == 1 && known.max() - known.min() >= 1.0) out += "$title — ${devices[idx[0]].fullName}"
        }
        add("Игры и тяжёлые приложения", devices.map { scoring.gaming(it) })
        add("Фото и видео", devices.map { scoring.score(it, Category.CAMERA) })
        add("Долгая автономность", devices.map { scoring.score(it, Category.BATTERY) })
        add("Быстрая зарядка", devices.map { scoring.score(it, Category.CHARGING) })
        add("Компактность", devices.map { scoring.compactness(it) })
        add("Долгая поддержка обновлениями", devices.map { scoring.score(it, Category.SOFTWARE) })
        add("Меньшая цена при выпуске", devices.map { it.launchPriceUsd?.toDouble() }, higherIsBetter = false)
        return out
    }
}

package com.devicebase.domain.usecase

import com.devicebase.domain.model.Device

enum class FactCheckLevel(val label: String) {
    HIGH("Высокая"),
    MEDIUM("Средняя"),
    LOW("Низкая")
}

data class FactCheckReport(
    val level: FactCheckLevel,
    val fieldCoverage: Int,
    val recognizedSources: List<String>,
    val findings: List<String>,
    val cameraEvidenceLevel: FactCheckLevel,
    val cameraNote: String
)

/**
 * Conservative fact-checking: this layer reports evidence quality, it never invents
 * measurements and never applies brand-specific score multipliers.
 *
 * Aggregators can corroborate specifications, but they are not treated as laboratory
 * camera tests. Camera quality is therefore not "verified" by spec-sheet agreement.
 */
object FactCheckEngine {
    // Approximate display-only reference, not a DXOMARK score ceiling or a scoring formula.
    private const val DXOMARK_APPROX_REFERENCE = 180.0
    private val sourceGroups = listOf(
        "nanoreview" to "NanoReview",
        "gsmarena" to "GSMArena",
        "kimovil" to "Kimovil",
        "dxomark" to "DXOMARK",
        "notebookcheck" to "Notebookcheck",
        "phonearena" to "PhoneArena",
        "official" to "Официальный источник",
        "maker" to "Официальный источник",
        "measured" to "Независимые измерения"
    )

    fun analyze(device: Device): FactCheckReport {
        val rawSources = (device.sources + device.fieldSources.values).distinct()
        val groups = rawSources.mapNotNull { raw ->
            sourceGroups.firstOrNull { (needle, _) -> raw.contains(needle, ignoreCase = true) }?.second
        }.distinct()

        val findings = buildList {
            if (groups.isEmpty()) add("Не удалось определить независимые источники данных.")
            if (groups.size == 1) add("Данные опираются только на один распознанный источник.")
            if (device.verification == "conflict") {
                add(device.verifyNote?.takeIf { it.isNotBlank() } ?: "Обнаружено расхождение характеристик между источниками.")
            } else if (device.verification == "confirmed") {
                add("Ключевые характеристики сверены между источниками.")
            } else {
                add("Независимая сверка ключевых характеристик пока не подтверждена.")
            }
            if (device.fieldSources.isEmpty()) add("Нет происхождения отдельных полей — проверить каждую характеристику отдельно нельзя.")
        }

        // Coverage is a measurable fact: fraction of tracked fields with explicit provenance.
        // It is NOT a probability that the data is true.
        val trackedFields = listOf(
            "soc", "displayInches", "resolution", "refreshHz", "panel", "peakNits",
            "ramGb", "storageGb", "batteryMah", "wiredW", "wirelessW", "cameras",
            "mainCameraMp", "weightG", "ip", "has5g", "usb", "os", "updateYears",
            "antutu", "geekbenchSingle", "geekbenchMulti", "nrDisplay", "nrCamera",
            "nrPerformance", "nrGaming", "nrBattery", "nrConnectivity", "nrScore"
        )
        val fieldCoverage = (trackedFields.count { it in device.fieldSources } * 100 / trackedFields.size)
        val level = when {
            device.verification == "conflict" -> FactCheckLevel.LOW
            device.verification == "confirmed" && groups.size >= 2 -> FactCheckLevel.HIGH
            groups.size >= 2 && fieldCoverage >= 35 -> FactCheckLevel.MEDIUM
            else -> FactCheckLevel.LOW
        }

        val hasNanoReviewCamera = device.nrCamera != null
        val phoneArenaCamera = device.benchmarks["phonearena.cameraScore"]
        val dxomarkCamera = device.benchmarks["dxomark.cameraScore"]
        val dxomarkApprox = dxomarkCamera?.toDoubleOrNull()
            ?.takeIf { it > 0.0 }
            ?.let { (it / DXOMARK_APPROX_REFERENCE * 100.0).coerceIn(0.0, 100.0).toInt() }
        val cameraLevel = when {
            dxomarkCamera != null || phoneArenaCamera != null -> FactCheckLevel.MEDIUM
            else -> FactCheckLevel.LOW
        }
        val dxomarkDisplay = if (dxomarkCamera != null && dxomarkApprox != null) {
            "DXOMARK: $dxomarkCamera баллов (примерно $dxomarkApprox/100 по ориентировочному пересчёту)"
        } else if (dxomarkCamera != null) {
            "DXOMARK: $dxomarkCamera баллов"
        } else null
        val cameraNote = when {
            dxomarkDisplay != null && phoneArenaCamera != null ->
                "$dxomarkDisplay; PhoneArena: $phoneArenaCamera; NanoReview: ${device.nrCamera ?: "нет данных"}/100. Пересчёт DXOMARK приблизительный; он не подменяет оценку Cezar и не усредняется с другими методиками."
            dxomarkDisplay != null ->
                "Есть лабораторный тест камеры. $dxomarkDisplay. Это ориентир для понимания шкалы, а не новая оценка Cezar: исходные баллы DXOMARK не имеют фиксированного потолка и не переводятся в нашу шкалу напрямую."
            phoneArenaCamera != null && hasNanoReviewCamera ->
                "Есть две отдельные оценки: NanoReview ${device.nrCamera}/100 и PhoneArena $phoneArenaCamera. Cezar усредняет их после нормализации; это разные методики, не абсолютная истина."
            phoneArenaCamera != null ->
                "Есть независимый тест PhoneArena: camera score $phoneArenaCamera. Сравнение ограничено моделями, которые тестировала PhoneArena."
            hasNanoReviewCamera ->
                "NanoReview: ${device.nrCamera}/100. Независимые лабораторные оценки DXOMARK и PhoneArena для этой модели пока не найдены."
            else -> "Нет независимого теста камеры для точной модели. По одним мегапикселям качество снимков не подтверждается."
        }

        return FactCheckReport(
            level = level,
            fieldCoverage = fieldCoverage,
            recognizedSources = groups,
            findings = findings,
            cameraEvidenceLevel = cameraLevel,
            cameraNote = cameraNote
        )
    }
}

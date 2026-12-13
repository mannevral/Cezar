package com.devicebase.domain.usecase

import com.devicebase.domain.model.Device

enum class FactCheckLevel(val label: String) {
    HIGH("Высокая"),
    MEDIUM("Средняя"),
    LOW("Низкая")
}

data class FactCheckReport(
    val level: FactCheckLevel,
    val confidence: Int,
    val independentSources: List<String>,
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

        val confidence = (
            25 +
                (groups.size.coerceAtMost(4) * 15) +
                (if (device.verification == "confirmed") 15 else 0) -
                (if (device.verification == "conflict") 20 else 0) -
                (if (device.fieldSources.isEmpty()) 10 else 0)
            ).coerceIn(10, 90)

        val level = when {
            confidence >= 70 -> FactCheckLevel.HIGH
            confidence >= 45 -> FactCheckLevel.MEDIUM
            else -> FactCheckLevel.LOW
        }

        val hasCameraScore = device.nrCamera != null
        val hasIndependentCameraTest = rawSources.any { source ->
            listOf("dxomark", "notebookcheck", "phonearena", "measured").any { source.contains(it, true) }
        }
        val cameraLevel = when {
            !hasCameraScore -> FactCheckLevel.LOW
            hasIndependentCameraTest -> FactCheckLevel.MEDIUM
            else -> FactCheckLevel.LOW
        }
        val cameraNote = when {
            !hasCameraScore -> "Нет сторонней оценки качества камеры. По одним мегапикселям качество снимков не подтверждается."
            hasIndependentCameraTest -> "Есть сторонний балл NanoReview и упоминание независимого тестового источника. Нужна проверка совпадения именно модели и методики."
            else -> "Оценка NanoReview пока не подтверждена независимым лабораторным тестом. Она показывается как оценка источника, но не считается доказанным качеством камеры."
        }

        return FactCheckReport(
            level = level,
            confidence = confidence,
            independentSources = groups,
            findings = findings,
            cameraEvidenceLevel = cameraLevel,
            cameraNote = cameraNote
        )
    }
}

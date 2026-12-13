package com.devicebase.data.source

import android.util.Log
import com.devicebase.data.repository.DeviceRepository
import com.devicebase.domain.model.CatalogPayload
import com.devicebase.domain.model.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val TAG = "CezarDevices"

/**
 * Общий путь для любых внешних данных: нормализация → проверка → слияние с локальной базой по приоритету источников.
 * Используется и экраном (ручное обновление), и фоновой синхронизацией.
 */
object CatalogIngestor {

    /** @return сообщение для пользователя */
    suspend fun ingest(
        payload: CatalogPayload,
        defaultKind: SourceKind,
        defaultName: String,
        current: List<Device>,
        repo: DeviceRepository
    ): String {
        val kind = SourceKind.parse(payload.sourceKind, defaultKind)
        val name = payload.sourceName.ifBlank { defaultName }
        val id = payload.sourceId.ifBlank { name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }.ifBlank { "source" }
        val date = payload.updatedAt.ifBlank { LocalDate.now().toString() }

        val prepared = withContext(Dispatchers.Default) {
            val normalized = payload.devices.map { raw ->
                val d = Normalizer.normalize(raw)
                d.copy(sources = (d.sources + name).distinct(), updatedAt = d.updatedAt ?: date)
            }
            val reasons = mutableListOf<String>()
            val (valid, rejected) = normalized.partition { d ->
                val problems = Validator.validate(d)
                if (problems.isNotEmpty()) {
                    Log.w(TAG, "Отклонено ${d.id}: ${problems.joinToString()}")
                    if (reasons.size < 2) reasons += "${d.id}: ${problems.joinToString()}"
                }
                problems.isEmpty()
            }
            val currentById = current.associateBy { it.id }
            val merged = CatalogMerger.merge(
                listOf(
                    SourceResult(SourceInfo("local", "Локальная база", SourceKind.LOCAL), current),
                    SourceResult(SourceInfo(id, name, kind), valid)
                )
            )
            merged.conflicts.forEach {
                Log.i(TAG, "Расхождение ${it.deviceId}.${it.field}: оставлено ${it.keptValue} (${it.keptSource}), отброшено ${it.droppedValue} (${it.droppedSource})")
            }
            val changed = merged.devices.filter { it != currentById[it.id] }
            Triple(merged, changed, rejected.size to reasons)
        }
        val merged = prepared.first
        val changed = prepared.second
        val rejectedCount = prepared.third.first
        val reasons = prepared.third.second
        if (changed.isNotEmpty()) repo.upsertDevices(changed)

        return buildString {
            append("Обновлено устройств: ${changed.size}")
            if (rejectedCount > 0) append(", отклонено при проверке: $rejectedCount (${reasons.joinToString("; ")})")
            append(". В файле было устройств: ${payload.devices.size}")
            if (merged.conflicts.isNotEmpty()) append(", расхождений между источниками: ${merged.conflicts.size}")
            if (changed.isEmpty() && rejectedCount == 0) append(" — данные уже актуальны")
        }
    }
}

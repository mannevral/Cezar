package com.devicebase.data.source

import com.devicebase.domain.model.Device

data class Conflict(
    val deviceId: String,
    val field: String,
    val keptValue: String,
    val keptSource: String,
    val droppedValue: String,
    val droppedSource: String
)

data class MergeResult(val devices: List<Device>, val conflicts: List<Conflict>)

/**
 * Объединяет данные нескольких источников.
 * Правила: при расхождении побеждает источник с большим приоритетом, значение другого источника не теряется бесследно
 * (расхождение попадает в список conflicts). Пустые поля заполняются из менее приоритетных источников.
 * Для каждого поля хранится, из какого источника оно пришло (Device.fieldSources).
 */
object CatalogMerger {

    private class Field(val name: String, val get: (Device) -> Any?, val set: (Device, Any?) -> Device)

    private val noSet: (Device, Any?) -> Device = { d, _ -> d }

    private val fields = listOf(
        Field("year", { it.year }, noSet),
        Field("displayInches", { it.displayInches }, noSet),
        Field("resolution", { it.resolution }, noSet),
        Field("refreshHz", { it.refreshHz }, { d, v -> d.copy(refreshHz = v as Int) }),
        Field("batteryMah", { it.batteryMah }, noSet),
        Field("weightG", { it.weightG }, noSet),
        Field("thicknessMm", { it.thicknessMm }, { d, v -> d.copy(thicknessMm = v as Double) }),
        Field("launchPriceUsd", { it.launchPriceUsd }, { d, v -> d.copy(launchPriceUsd = v as Int) }),
        Field("peakNits", { it.peakNits }, { d, v -> d.copy(peakNits = v as Int) }),
        Field("wiredW", { it.wiredW }, { d, v -> d.copy(wiredW = v as Double) }),
        Field("wirelessW", { it.wirelessW }, { d, v -> d.copy(wirelessW = v as Double) }),
        Field("heightMm", { it.heightMm }, { d, v -> d.copy(heightMm = v as Double) }),
        Field("widthMm", { it.widthMm }, { d, v -> d.copy(widthMm = v as Double) }),
        Field("mainCameraMp", { it.mainCameraMp }, { d, v -> d.copy(mainCameraMp = v as Int) }),
        Field("updateYears", { it.updateYears }, { d, v -> d.copy(updateYears = v as Int) }),
        Field("ip", { it.ip }, { d, v -> d.copy(ip = v as String) }),
        Field("frame", { it.frame }, { d, v -> d.copy(frame = v as String) }),
        Field("back", { it.back }, { d, v -> d.copy(back = v as String) }),
        Field("usb", { it.usb }, { d, v -> d.copy(usb = v as String) })
    )

    private fun same(a: Any?, b: Any?): Boolean =
        if (a is Number && b is Number) Math.abs(a.toDouble() - b.toDouble()) < 1e-6 else a == b

    fun merge(results: List<SourceResult>): MergeResult {
        val ordered = results.sortedByDescending { it.source.kind.priority }
        val byId = LinkedHashMap<String, Device>()
        val conflicts = mutableListOf<Conflict>()
        for (r in ordered) {
            for (incoming in r.devices) {
                val existing = byId[incoming.id]
                byId[incoming.id] =
                    if (existing == null) stamp(incoming, r.source) else combine(existing, incoming, r.source, conflicts)
            }
        }
        return MergeResult(byId.values.toList(), conflicts)
    }

    private fun stamp(d: Device, src: SourceInfo): Device {
        val origins = d.fieldSources.toMutableMap()
        for (f in fields) if (f.get(d) != null && f.name !in origins) origins[f.name] = src.id
        return d.copy(fieldSources = origins, sources = if (d.sources.isEmpty()) listOf(src.title) else d.sources)
    }

    private fun combine(base: Device, other: Device, src: SourceInfo, conflicts: MutableList<Conflict>): Device {
        var d = base
        for (f in fields) {
            val bv = f.get(d)
            val ov = f.get(other)
            when {
                ov == null -> {}
                bv == null -> d = f.set(d, ov).copy(fieldSources = d.fieldSources + (f.name to src.id))
                !same(bv, ov) -> conflicts += Conflict(
                    deviceId = d.id, field = f.name,
                    keptValue = bv.toString(), keptSource = d.fieldSources[f.name] ?: "?",
                    droppedValue = ov.toString(), droppedSource = src.id
                )
            }
        }
        val updated = listOfNotNull(d.updatedAt, other.updatedAt).maxOrNull()
        return d.copy(sources = (d.sources + other.sources + src.title).distinct(), updatedAt = updated)
    }
}

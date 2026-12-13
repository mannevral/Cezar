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

/** Priority merge: missing values are filled; conflicting non-empty values keep the higher-priority source. */
object CatalogMerger {
    private class Field(
        val name: String,
        val get: (Device) -> Any?,
        val set: (Device, Any?) -> Device,
        val missing: (Any?) -> Boolean = { it == null }
    )

    private fun <T> field(
        name: String,
        get: (Device) -> T?,
        set: (Device, T) -> Device,
        missing: (T?) -> Boolean = { it == null }
    ) = Field(name, get, { d, v -> set(d, v as T) }, { missing(it as T?) })

    private val fields = listOf(
        field("year", { it.year }, { d, v -> d.copy(year = v) }, { it == null || it <= 0 }),
        field("notes", { it.notes }, { d, v -> d.copy(notes = v) }, { it.isNullOrBlank() }),
        field("soc", { it.soc }, { d, v -> d.copy(soc = v) }, { it.isNullOrBlank() || it == "Нет данных" }),
        field("displayInches", { it.displayInches }, { d, v -> d.copy(displayInches = v) }, { it == null || it <= 0.0 }),
        field("resolution", { it.resolution }, { d, v -> d.copy(resolution = v) }, { it.isNullOrBlank() || it == "Нет данных" }),
        field("refreshHz", { it.refreshHz }, { d, v -> d.copy(refreshHz = v) }),
        field("panel", { it.panel }, { d, v -> d.copy(panel = v) }, { it.isNullOrBlank() || it == "Нет данных" }),
        field("peakNits", { it.peakNits }, { d, v -> d.copy(peakNits = v) }),
        field("ramGb", { it.ramGb }, { d, v -> d.copy(ramGb = v) }, { it.isNullOrEmpty() }),
        field("storageGb", { it.storageGb }, { d, v -> d.copy(storageGb = v) }, { it.isNullOrEmpty() }),
        field("batteryMah", { it.batteryMah }, { d, v -> d.copy(batteryMah = v) }, { it == null || it <= 0 }),
        field("wiredW", { it.wiredW }, { d, v -> d.copy(wiredW = v) }),
        field("wirelessW", { it.wirelessW }, { d, v -> d.copy(wirelessW = v) }),
        field("cameras", { it.cameras }, { d, v -> d.copy(cameras = v) }, { it.isNullOrEmpty() }),
        field("mainCameraMp", { it.mainCameraMp }, { d, v -> d.copy(mainCameraMp = v) }),
        field("heightMm", { it.heightMm }, { d, v -> d.copy(heightMm = v) }),
        field("widthMm", { it.widthMm }, { d, v -> d.copy(widthMm = v) }),
        field("thicknessMm", { it.thicknessMm }, { d, v -> d.copy(thicknessMm = v) }),
        field("weightG", { it.weightG }, { d, v -> d.copy(weightG = v) }, { it == null || it <= 0 }),
        field("ip", { it.ip }, { d, v -> d.copy(ip = v) }),
        field("frame", { it.frame }, { d, v -> d.copy(frame = v) }),
        field("back", { it.back }, { d, v -> d.copy(back = v) }),
        field("has5g", { it.has5g }, { d, v -> d.copy(has5g = v) }),
        field("usb", { it.usb }, { d, v -> d.copy(usb = v) }),
        field("os", { it.os }, { d, v -> d.copy(os = v) }, { it.isNullOrBlank() || it == "Нет данных" }),
        field("updateYears", { it.updateYears }, { d, v -> d.copy(updateYears = v) }),
        field("antutu", { it.antutu }, { d, v -> d.copy(antutu = v) }),
        field("geekbenchSingle", { it.geekbenchSingle }, { d, v -> d.copy(geekbenchSingle = v) }),
        field("geekbenchMulti", { it.geekbenchMulti }, { d, v -> d.copy(geekbenchMulti = v) }),
        field("launchPriceUsd", { it.launchPriceUsd }, { d, v -> d.copy(launchPriceUsd = v) }),
        field("priceEur", { it.priceEur }, { d, v -> d.copy(priceEur = v) }),
        field("priceMedianEur", { it.priceMedianEur }, { d, v -> d.copy(priceMedianEur = v) }),
        field("priceOffers", { it.priceOffers }, { d, v -> d.copy(priceOffers = v) }),
        field("priceUpdatedAt", { it.priceUpdatedAt }, { d, v -> d.copy(priceUpdatedAt = v) }, { it.isNullOrBlank() }),
        field("priceHistory", { it.priceHistory }, { d, v -> d.copy(priceHistory = v) }, { it.isNullOrEmpty() }),
    )

    private fun same(a: Any?, b: Any?): Boolean =
        if (a is Number && b is Number) kotlin.math.abs(a.toDouble() - b.toDouble()) < 1e-6 else a == b

    fun merge(results: List<SourceResult>): MergeResult {
        val ordered = results.sortedByDescending { it.source.kind.priority }
        val byId = LinkedHashMap<String, Device>()
        val conflicts = mutableListOf<Conflict>()
        for (r in ordered) for (incoming in r.devices) {
            val existing = byId[incoming.id]
            byId[incoming.id] = if (existing == null) stamp(incoming, r.source)
            else combine(existing, incoming, r.source, conflicts)
        }
        return MergeResult(byId.values.toList(), conflicts)
    }

    private fun stamp(d: Device, src: SourceInfo): Device {
        val origins = d.fieldSources.toMutableMap()
        for (f in fields) if (!f.missing(f.get(d)) && f.name !in origins) origins[f.name] = src.id
        for (key in d.benchmarks.keys) origins.putIfAbsent("benchmarks.$key", src.id)
        return d.copy(fieldSources = origins, sources = (d.sources + src.title).distinct())
    }

    private fun combine(base: Device, other: Device, src: SourceInfo, conflicts: MutableList<Conflict>): Device {
        var d = base
        for (f in fields) {
            val bv = f.get(d)
            val ov = f.get(other)
            when {
                f.missing(ov) -> Unit
                f.missing(bv) -> {
                    d = f.set(d, ov)
                    d = d.copy(fieldSources = d.fieldSources + (f.name to (other.fieldSources[f.name] ?: src.id)))
                }
                !same(bv, ov) -> conflicts += Conflict(
                    deviceId = d.id, field = f.name, keptValue = bv.toString(),
                    keptSource = d.fieldSources[f.name] ?: "?", droppedValue = ov.toString(),
                    droppedSource = other.fieldSources[f.name] ?: src.id
                )
            }
        }
        for ((key, value) in other.benchmarks) {
            val existing = d.benchmarks[key]
            when {
                existing == null -> d = d.copy(
                    benchmarks = d.benchmarks + (key to value),
                    fieldSources = d.fieldSources + ("benchmarks.$key" to (other.fieldSources["benchmarks.$key"] ?: src.id))
                )
                existing != value -> conflicts += Conflict(
                    deviceId = d.id, field = "benchmarks.$key", keptValue = existing,
                    keptSource = d.fieldSources["benchmarks.$key"] ?: "?",
                    droppedValue = value, droppedSource = other.fieldSources["benchmarks.$key"] ?: src.id
                )
            }
        }
        return d.copy(
            sources = (d.sources + other.sources + src.title).distinct(),
            updatedAt = listOfNotNull(d.updatedAt, other.updatedAt).maxOrNull()
        )
    }
}

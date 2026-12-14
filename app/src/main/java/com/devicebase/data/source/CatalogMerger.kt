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
 * Field-level merge. Higher-priority sources win, but missing values (including sentinel
 * zeroes and "Нет данных") never overwrite real specifications from another source.
 */
object CatalogMerger {

    private class Field(
        val name: String,
        val get: (Device) -> Any?,
        val set: (Device, Any?) -> Device
    )

    private val fields = listOf(
        Field("year", { it.year }, { d, v -> d.copy(year = v as Int) }),
        Field("launchPriceUsd", { it.launchPriceUsd }, { d, v -> d.copy(launchPriceUsd = v as Int) }),
        Field("soc", { it.soc }, { d, v -> d.copy(soc = v as String) }),
        Field("displayInches", { it.displayInches }, { d, v -> d.copy(displayInches = v as Double) }),
        Field("resolution", { it.resolution }, { d, v -> d.copy(resolution = v as String) }),
        Field("refreshHz", { it.refreshHz }, { d, v -> d.copy(refreshHz = v as Int) }),
        Field("panel", { it.panel }, { d, v -> d.copy(panel = v as String) }),
        Field("peakNits", { it.peakNits }, { d, v -> d.copy(peakNits = v as Int) }),
        Field("ramGb", { it.ramGb }, { d, v -> d.copy(ramGb = v as List<Int>) }),
        Field("storageGb", { it.storageGb }, { d, v -> d.copy(storageGb = v as List<Int>) }),
        Field("batteryMah", { it.batteryMah }, { d, v -> d.copy(batteryMah = v as Int) }),
        Field("wiredW", { it.wiredW }, { d, v -> d.copy(wiredW = v as Double) }),
        Field("wirelessW", { it.wirelessW }, { d, v -> d.copy(wirelessW = v as Double) }),
        Field("cameras", { it.cameras }, { d, v -> d.copy(cameras = v as List<String>) }),
        Field("mainCameraMp", { it.mainCameraMp }, { d, v -> d.copy(mainCameraMp = v as Int) }),
        Field("heightMm", { it.heightMm }, { d, v -> d.copy(heightMm = v as Double) }),
        Field("widthMm", { it.widthMm }, { d, v -> d.copy(widthMm = v as Double) }),
        Field("thicknessMm", { it.thicknessMm }, { d, v -> d.copy(thicknessMm = v as Double) }),
        Field("weightG", { it.weightG }, { d, v -> d.copy(weightG = v as Int) }),
        Field("ip", { it.ip }, { d, v -> d.copy(ip = v as String) }),
        Field("frame", { it.frame }, { d, v -> d.copy(frame = v as String) }),
        Field("back", { it.back }, { d, v -> d.copy(back = v as String) }),
        Field("has5g", { it.has5g }, { d, v -> d.copy(has5g = v as Boolean) }),
        Field("usb", { it.usb }, { d, v -> d.copy(usb = v as String) }),
        Field("os", { it.os }, { d, v -> d.copy(os = v as String) }),
        Field("updateYears", { it.updateYears }, { d, v -> d.copy(updateYears = v as Int) }),
        Field("benchmarks", { it.benchmarks }, { d, v -> d.copy(benchmarks = v as Map<String, String>) }),
        Field("antutu", { it.antutu }, { d, v -> d.copy(antutu = v as Int) }),
        Field("geekbenchSingle", { it.geekbenchSingle }, { d, v -> d.copy(geekbenchSingle = v as Int) }),
        Field("geekbenchMulti", { it.geekbenchMulti }, { d, v -> d.copy(geekbenchMulti = v as Int) }),
        Field("nrDisplay", { it.nrDisplay }, { d, v -> d.copy(nrDisplay = v as Int) }),
        Field("nrCamera", { it.nrCamera }, { d, v -> d.copy(nrCamera = v as Int) }),
        Field("nrPerformance", { it.nrPerformance }, { d, v -> d.copy(nrPerformance = v as Int) }),
        Field("nrGaming", { it.nrGaming }, { d, v -> d.copy(nrGaming = v as Int) }),
        Field("nrBattery", { it.nrBattery }, { d, v -> d.copy(nrBattery = v as Int) }),
        Field("nrConnectivity", { it.nrConnectivity }, { d, v -> d.copy(nrConnectivity = v as Int) }),
        Field("nrScore", { it.nrScore }, { d, v -> d.copy(nrScore = v as Int) }),
        Field("priceEur", { it.priceEur }, { d, v -> d.copy(priceEur = v as Int) }),
        Field("priceMedianEur", { it.priceMedianEur }, { d, v -> d.copy(priceMedianEur = v as Int) }),
        Field("priceOffers", { it.priceOffers }, { d, v -> d.copy(priceOffers = v as Int) }),
        Field("priceHistory", { it.priceHistory }, { d, v -> d.copy(priceHistory = v as Map<String, Int>) })
    )

    private fun missing(value: Any?): Boolean = when (value) {
        null -> true
        is Number -> value.toDouble() == 0.0
        is String -> value.isBlank() || value == "Нет данных"
        is Collection<*> -> value.isEmpty()
        is Map<*, *> -> value.isEmpty()
        else -> false
    }

    private fun isFieldScopedSource(sourceId: String): Boolean =
        sourceId == "nanoreview-online" || sourceId == "gsmarena-online" || sourceId == "kimovil-online" || sourceId == "phonearena-measured"

    private fun fieldSourcePriority(sourceId: String?): Int = when {
        sourceId == null || sourceId == "local" -> SourceKind.LOCAL.priority
        sourceId.contains("nanoreview", ignoreCase = true) -> SourceKind.PREFERRED_AGGREGATOR.priority
        sourceId.contains("gsmarena", ignoreCase = true) || sourceId.contains("kimovil", ignoreCase = true) -> SourceKind.AGGREGATOR.priority
        sourceId.contains("official", ignoreCase = true) || sourceId == "maker" -> SourceKind.OFFICIAL.priority
        else -> SourceKind.LOCAL.priority
    }

    private fun same(a: Any?, b: Any?): Boolean =
        if (a is Number && b is Number) kotlin.math.abs(a.toDouble() - b.toDouble()) < 1e-6 else a == b

    fun merge(results: List<SourceResult>): MergeResult {
        val ordered = results.sortedByDescending { it.source.kind.priority }
        val byId = LinkedHashMap<String, Device>()
        val conflicts = mutableListOf<Conflict>()
        for (result in ordered) {
            for (incoming in result.devices) {
                val existing = byId[incoming.id]
                byId[incoming.id] = if (existing == null) stamp(incoming, result.source)
                else combine(existing, incoming, result.source, conflicts)
            }
        }
        return MergeResult(byId.values.toList(), conflicts)
    }

    private fun stamp(device: Device, source: SourceInfo): Device {
        val origins = device.fieldSources.toMutableMap()
        for (field in fields) {
            if (!missing(field.get(device)) && field.name !in origins && !isFieldScopedSource(source.id)) origins[field.name] = source.id
        }
        return device.copy(
            fieldSources = origins,
            sources = if (device.sources.isEmpty()) listOf(source.title) else device.sources
        )
    }

    private fun combine(
        base: Device,
        other: Device,
        source: SourceInfo,
        conflicts: MutableList<Conflict>
    ): Device {
        var device = base
        for (field in fields) {
            val baseValue = field.get(device)
            val incomingValue = field.get(other)
            val incomingOrigin = other.fieldSources[field.name]
            if (field.name == "benchmarks" && incomingValue is Map<*, *> &&
                (incomingValue.isNotEmpty() || source.id == "phonearena-measured")
            ) {
                @Suppress("UNCHECKED_CAST")
                val current = (baseValue as? Map<String, String>).orEmpty()
                @Suppress("UNCHECKED_CAST")
                val additions = incomingValue as Map<String, String>
                if (source.id == "phonearena-measured") {
                    // PhoneArena is refreshed as a complete snapshot of its own keys.
                    // This removes fuzzy-matched legacy rows while preserving DXOMARK
                    // and every other provider's independent benchmark fields.
                    val phoneArenaValues = additions.filterKeys { it.startsWith("phonearena.") }
                    val otherProviders = current.filterKeys { !it.startsWith("phonearena.") }
                    device = field.set(device, otherProviders + phoneArenaValues)
                    device = device.copy(
                        fieldSources = device.fieldSources.filterKeys { !it.startsWith("phonearena.") } +
                            phoneArenaValues.keys.associateWith { source.id }
                    )
                } else {
                    // Lower-priority/local snapshots must not restore stale PhoneArena
                    // keys after the measured source has refreshed or removed them.
                    val currentPhoneArena = current.filterKeys { it.startsWith("phonearena.") }
                    val currentOtherProviders = current.filterKeys { !it.startsWith("phonearena.") }
                    val otherProviders = additions.filterKeys { !it.startsWith("phonearena.") }
                    device = field.set(device, currentPhoneArena + currentOtherProviders + otherProviders)
                    val incomingOrigins = other.fieldSources.filterKeys { it in otherProviders.keys }
                    device = device.copy(fieldSources = device.fieldSources + incomingOrigins)
                }
                continue
            }
            when {
                isFieldScopedSource(source.id) && incomingOrigin != source.id -> Unit
                incomingOrigin != null && incomingOrigin != source.id -> Unit
                missing(incomingValue) -> Unit
                missing(baseValue) -> {
                    device = field.set(device, incomingValue)
                    device = device.copy(fieldSources = device.fieldSources + (field.name to source.id))
                }
                same(baseValue, incomingValue) && source.kind.priority >= fieldSourcePriority(device.fieldSources[field.name]) -> {
                    device = device.copy(fieldSources = device.fieldSources + (field.name to source.id))
                }
                !same(baseValue, incomingValue) && source.kind.priority > fieldSourcePriority(device.fieldSources[field.name]) -> {
                    conflicts += Conflict(
                    deviceId = device.id,
                    field = field.name,
                    keptValue = baseValue.toString(),
                    keptSource = device.fieldSources[field.name] ?: "?",
                    droppedValue = incomingValue.toString(),
                    droppedSource = source.id
                    )
                    device = field.set(device, incomingValue)
                    device = device.copy(fieldSources = device.fieldSources + (field.name to source.id))
                }
                !same(baseValue, incomingValue) -> conflicts += Conflict(
                    deviceId = device.id,
                    field = field.name,
                    keptValue = baseValue.toString(),
                    keptSource = device.fieldSources[field.name] ?: "local",
                    droppedValue = incomingValue.toString(),
                    droppedSource = source.id
                )
            }
        }
        val updated = listOfNotNull(device.updatedAt, other.updatedAt).maxOrNull()
        val notes = listOfNotNull(device.notes, other.notes).distinct().joinToString(" · ").takeIf { it.isNotBlank() }
        return device.copy(
            sources = (device.sources + other.sources + source.title).distinct(),
            updatedAt = updated,
            notes = notes
        )
    }
}

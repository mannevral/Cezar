package com.devicebase.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DeviceStatus(val label: String) {
    ANNOUNCED("Анонсирован"),
    AVAILABLE("Доступен"),
    DISCONTINUED("Снят с производства")
}

/** Смартфон. Неизвестные значения хранятся как null и показываются как «Нет данных». */
@Serializable
data class Device(
    val id: String,
    val brand: String,
    val name: String,
    val series: String = "",
    val year: Int = 0,
    val status: DeviceStatus = DeviceStatus.AVAILABLE,
    val launchPriceUsd: Int? = null,
    val soc: String = "Нет данных",
    val displayInches: Double = 0.0,
    val resolution: String = "Нет данных",
    /** null — в источнике не указано. */
    val refreshHz: Int? = null,
    val panel: String = "Нет данных",
    val peakNits: Int? = null,
    val ramGb: List<Int> = emptyList(),
    val storageGb: List<Int> = emptyList(),
    val batteryMah: Int = 0,
    val wiredW: Double? = null,
    val wirelessW: Double? = null,
    val cameras: List<String> = emptyList(),
    val mainCameraMp: Int? = null,
    val heightMm: Double? = null,
    val widthMm: Double? = null,
    /** null — в источнике не указано. */
    val thicknessMm: Double? = null,
    val weightG: Int = 0,
    val ip: String? = null,
    val frame: String? = null,
    val back: String? = null,
    /** null — в источнике не указано. */
    val has5g: Boolean? = null,
    val usb: String? = null,
    val os: String = "Нет данных",
    val updateYears: Int? = null,
    val benchmarks: Map<String, String> = emptyMap(),
    val notes: String? = null,
    /** Названия источников, из которых собраны данные. */
    val sources: List<String> = emptyList(),
    /** Дата последнего обновления данных об устройстве (ГГГГ-ММ-ДД). */
    val updatedAt: String? = null,
    /** Из какого источника пришло каждое поле: имя поля -> id источника. */
    val fieldSources: Map<String, String> = emptyMap(),
    val antutu: Int? = null,
    val geekbenchSingle: Int? = null,
    val geekbenchMulti: Int? = null,
    /** Текущая минимальная цена в магазинах, евро (Kimovil). */
    val priceEur: Int? = null,
    /** Медианная цена по найденным предложениям, евро. */
    val priceMedianEur: Int? = null,
    val priceOffers: Int? = null,
    val priceUpdatedAt: String? = null,
    /** История цены: дата (ГГГГ-ММ-ДД) -> медианная цена, евро. Накапливается при каждом обновлении каталога. */
    val priceHistory: Map<String, Int> = emptyMap(),
    /** Оценки NanoReview (0–100) для этого устройства. Это чужие оценки, они показываются отдельно от наших. */
    val nrDisplay: Int? = null,
    val nrCamera: Int? = null,
    val nrPerformance: Int? = null,
    val nrGaming: Int? = null,
    val nrBattery: Int? = null,
    val nrConnectivity: Int? = null,
    val nrScore: Int? = null,
    /** confirmed — ключевые параметры совпали у двух источников; conflict — расходятся; null — источник один. */
    val verification: String? = null,
    val verifyNote: String? = null
) {
    val fullName: String
        get() = if (name.startsWith(brand, ignoreCase = true)) name else "$brand $name"
    val maxRam: Int get() = ramGb.maxOrNull() ?: 0
    val maxStorage: Int get() = storageGb.maxOrNull() ?: 0
    val isIos: Boolean get() = os.startsWith("iOS")
}

@Serializable
data class Soc(
    val name: String,
    val vendor: String,
    /** 0 — неизвестно. */
    val nm: Int = 0,
    val cores: Int = 0,
    val cpu: String = "Нет данных",
    val gpu: String = "Нет данных",
    /** 0 — неизвестно. */
    val year: Int = 0,
    /** Индекс класса чипа 0–100: редакторский у встроенных чипов, оценка NanoReview у чипов из обновления каталога. */
    val classIndex: Int = 0,
    val note: String? = null
)

@Serializable
data class UserData(
    val deviceId: String,
    val favorite: Boolean = false,
    val owned: Boolean = false,
    val wishlist: Boolean = false,
    val note: String = "",
    val lastViewed: Long? = null
)

@Serializable
data class SavedComparison(
    val id: Long,
    val name: String,
    val deviceIds: List<String>,
    val createdAt: Long
)

@Serializable
data class CatalogPayload(
    val version: Int = 1,
    val source: String = "",
    /** Необязательные сведения об источнике: id, название, тип (OFFICIAL, MEASURED, AGGREGATOR, MANUAL), дата. */
    val sourceId: String = "",
    val sourceName: String = "",
    val sourceKind: String = "",
    val updatedAt: String = "",
    val devices: List<Device> = emptyList(),
    val socs: List<Soc> = emptyList()
)

enum class SortOption(val label: String) {
    NEWEST("Сначала новые"),
    PRICE_ASC("Цена: по возрастанию"),
    PRICE_DESC("Цена: по убыванию"),
    PERFORMANCE("Производительность"),
    RATING("Общий балл"),
    BATTERY("Автономность"),
    CAMERA("Камеры"),
    DIAGONAL("Диагональ"),
    MEMORY("Объём памяти"),
    NAME("По названию")
}

data class CatalogFilter(
    val query: String = "",
    val brands: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val maxPriceUsd: Int? = null,
    val minInches: Double? = null,
    val maxInches: Double? = null,
    val minRefreshHz: Int? = null,
    val minRamGb: Int? = null,
    val minStorageGb: Int? = null,
    val minBatteryMah: Int? = null,
    val minWiredW: Int? = null,
    val onlyIp: Boolean = false,
    val only5g: Boolean = false,
    val onlyWireless: Boolean = false,
    val os: String? = null,
    val socVendors: Set<String> = emptySet(),
    val frames: Set<String> = emptySet(),
    val resolutionMinHeight: Int? = null
) {
    /** Сколько фильтров включено (без текстового запроса). */
    fun activeCount(): Int {
        var n = 0
        if (brands.isNotEmpty()) n++
        if (yearFrom != null) n++
        if (maxPriceUsd != null) n++
        if (minInches != null || maxInches != null) n++
        if (minRefreshHz != null) n++
        if (minRamGb != null) n++
        if (minStorageGb != null) n++
        if (minBatteryMah != null) n++
        if (minWiredW != null) n++
        if (onlyIp) n++
        if (only5g) n++
        if (onlyWireless) n++
        if (os != null) n++
        if (socVendors.isNotEmpty()) n++
        if (frames.isNotEmpty()) n++
        if (resolutionMinHeight != null) n++
        return n
    }
}

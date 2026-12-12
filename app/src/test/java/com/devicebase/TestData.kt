package com.devicebase

import com.devicebase.domain.model.Device
import com.devicebase.domain.model.Soc
import com.devicebase.domain.usecase.Scoring

/** Тестовые устройства. Значения выдуманы ТОЛЬКО для проверки логики и не относятся к реальным моделям. */
fun testDevice(
    id: String,
    brand: String = "Test",
    name: String = id,
    year: Int = 2024,
    soc: String = "TestChip",
    inches: Double = 6.5,
    refresh: Int = 120,
    ram: List<Int> = listOf(8),
    storage: List<Int> = listOf(256),
    battery: Int = 5000,
    wired: Double? = 50.0,
    wireless: Double? = 0.0,
    weight: Int = 190,
    thickness: Double = 8.0,
    price: Int? = 500,
    os: String = "Android 14",
    ip: String? = "IP68",
    has5g: Boolean = true,
    updateYears: Int? = 5,
    cameras: List<String> = listOf("Основная 50 МП", "Ультраширокая 12 МП"),
    mainMp: Int? = 50
) = Device(
    id = id, brand = brand, name = name, series = "Series", year = year, launchPriceUsd = price,
    soc = soc, displayInches = inches, resolution = "2400x1080", refreshHz = refresh, panel = "AMOLED",
    peakNits = 2000, ramGb = ram, storageGb = storage, batteryMah = battery, wiredW = wired,
    wirelessW = wireless, cameras = cameras, mainCameraMp = mainMp, heightMm = 150.0, widthMm = 70.0,
    thicknessMm = thickness, weightG = weight, ip = ip, has5g = has5g, usb = "USB-C 3.2", os = os,
    updateYears = updateYears
)

val testSocs: Map<String, Soc> = mapOf(
    "TestChip" to Soc("TestChip", "Qualcomm", 4, 8, "8 cores", "GPU", 2024, 80),
    "FastChip" to Soc("FastChip", "Apple", 3, 6, "6 cores", "GPU", 2024, 95),
    "SlowChip" to Soc("SlowChip", "MediaTek", 6, 8, "8 cores", "GPU", 2022, 30)
)

val testScoring = Scoring(testSocs)

package com.devicebase.ui

data class BrandInfo(val country: String, val website: String, val about: String)

/** Справочные сведения о брендах. Для брендов, которых здесь нет, показывается «Нет данных». */
val BrandInfos: Map<String, BrandInfo> = mapOf(
    "Apple" to BrandInfo("США", "apple.com", "Американская компания из Купертино. Выпускает iPhone на собственной iOS."),
    "Samsung" to BrandInfo("Южная Корея", "samsung.com", "Крупнейший производитель Android-смартфонов. Флагманы Galaxy S, массовые Galaxy A."),
    "Google" to BrandInfo("США", "store.google.com", "Линейка Pixel на «чистом» Android и собственных чипах Tensor."),
    "OnePlus" to BrandInfo("Китай", "oneplus.com", "Флагманы с быстрой зарядкой и оболочкой OxygenOS."),
    "Xiaomi" to BrandInfo("Китай", "mi.com", "Один из крупнейших производителей смартфонов, оболочка HyperOS."),
    "Redmi" to BrandInfo("Китай", "mi.com", "Бюджетный и среднебюджетный суббренд Xiaomi."),
    "POCO" to BrandInfo("Китай", "mi.com", "Суббренд Xiaomi с упором на производительность за разумные деньги."),
    "Nothing" to BrandInfo("Великобритания", "nothing.tech", "Компания с узнаваемым прозрачным дизайном и минималистичной Nothing OS.")
)

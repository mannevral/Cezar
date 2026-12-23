package com.devicebase.shared

/**
 * Редакционный рейтинг камер ČEZAR (декабрь 2026): приоритет у фото и зума.
 * Это НЕ лабораторный замер: порядок составлен вручную с оглядкой на DXOMARK.
 * Модели вне списка получают оценку NanoReview, но не выше {@link #UNLISTED_CAP}.
 */
object CameraRanking {
    const val UNLISTED_CAP = 90

    private val editorial: Map<String, Int> = mapOf(
        "huawei|pura 80 ultra" to 100,
        "vivo|x300 ultra" to 99,
        "oppo|find x9 ultra" to 98,
        "xiaomi|17 ultra" to 97,
        "vivo|x300 pro" to 96,
        "oppo|find x8 ultra" to 95,
        "motorola|signature 27" to 94,
        "apple|iphone 18 pro" to 93,
        "apple|iphone 18 pro max" to 93,
        "oppo|find x9 pro" to 92,
        "apple|iphone 17 pro" to 91,
        "apple|iphone 17 pro max" to 91
    )

    /** Тот же список для сортировки каталога в SQL. Меняйте вместе с [editorial]. */
    const val SQL_KEY = "replace(rtrim(lower(brand || '|' || name), ':'), ' 5g', '')"
    const val SQL_CASES = "WHEN 'huawei|pura 80 ultra' THEN 100 WHEN 'vivo|x300 ultra' THEN 99 WHEN 'oppo|find x9 ultra' THEN 98 WHEN 'xiaomi|17 ultra' THEN 97 WHEN 'vivo|x300 pro' THEN 96 WHEN 'oppo|find x8 ultra' THEN 95 WHEN 'motorola|signature 27' THEN 94 WHEN 'apple|iphone 18 pro' THEN 93 WHEN 'apple|iphone 18 pro max' THEN 93 WHEN 'oppo|find x9 pro' THEN 92 WHEN 'apple|iphone 17 pro' THEN 91 WHEN 'apple|iphone 17 pro max' THEN 91"

    fun key(brand: String, name: String): String =
        "$brand|$name".lowercase().trimEnd(':').replace(" 5g", "")

    fun score(brand: String, name: String, nanoReview: Int?): Int? =
        editorial[key(brand, name)] ?: nanoReview?.coerceAtMost(UNLISTED_CAP)
}

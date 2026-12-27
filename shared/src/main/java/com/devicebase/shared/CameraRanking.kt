package com.devicebase.shared

/**
 * Редакционный рейтинг камер ČEZAR (декабрь 2026): приоритет у фото и зума.
 * Это НЕ лабораторный замер: порядок составлен вручную и местами расходится с DXOMARK.
 * Модели вне списка получают оценку NanoReview, но не выше {@link #UNLISTED_CAP}.
 */
object CameraRanking {
    const val UNLISTED_CAP = 80

    private val editorial: Map<String, Int> = mapOf(
        "huawei|pura 80 ultra" to 100,
        "huawei|mate 90 pro max" to 99,
        "vivo|x300 ultra" to 98,
        "oppo|find x9 ultra" to 97,
        "vivo|x300 pro" to 96,
        "xiaomi|17 ultra" to 95,
        "huawei|pura 90s pro max" to 94,
        "vivo|x200 ultra" to 93,
        "xiaomi|18 pro max" to 92,
        "xiaomi|18 pro" to 91,
        "oppo|find x10 pro max" to 90,
        "motorola|signature 27" to 89,
        "oppo|find x8 ultra" to 88,
        "vivo|x200 pro" to 87,
        "google|pixel 11 pro xl" to 86,
        "vivo|x100 ultra" to 85,
        "apple|iphone 18 pro" to 84,
        "apple|iphone 18 pro max" to 84,
        "samsung|galaxy s26 ultra" to 83,
        "oppo|find x9 pro" to 82,
        "apple|iphone 17 pro" to 81,
        "apple|iphone 17 pro max" to 81
    )

    /** Тот же список для сортировки каталога в SQL. Меняйте вместе с [editorial]. */
    const val SQL_KEY = "replace(rtrim(lower(brand || '|' || name), ':'), ' 5g', '')"
    const val SQL_CASES = "WHEN 'huawei|pura 80 ultra' THEN 100 WHEN 'huawei|mate 90 pro max' THEN 99 WHEN 'vivo|x300 ultra' THEN 98 WHEN 'oppo|find x9 ultra' THEN 97 WHEN 'vivo|x300 pro' THEN 96 WHEN 'xiaomi|17 ultra' THEN 95 WHEN 'huawei|pura 90s pro max' THEN 94 WHEN 'vivo|x200 ultra' THEN 93 WHEN 'xiaomi|18 pro max' THEN 92 WHEN 'xiaomi|18 pro' THEN 91 WHEN 'oppo|find x10 pro max' THEN 90 WHEN 'motorola|signature 27' THEN 89 WHEN 'oppo|find x8 ultra' THEN 88 WHEN 'vivo|x200 pro' THEN 87 WHEN 'google|pixel 11 pro xl' THEN 86 WHEN 'vivo|x100 ultra' THEN 85 WHEN 'apple|iphone 18 pro' THEN 84 WHEN 'apple|iphone 18 pro max' THEN 84 WHEN 'samsung|galaxy s26 ultra' THEN 83 WHEN 'oppo|find x9 pro' THEN 82 WHEN 'apple|iphone 17 pro' THEN 81 WHEN 'apple|iphone 17 pro max' THEN 81"

    fun key(brand: String, name: String): String =
        "$brand|$name".lowercase().trimEnd(':').replace(" 5g", "")

    fun score(brand: String, name: String, nanoReview: Int?): Int? =
        editorial[key(brand, name)] ?: nanoReview?.coerceAtMost(UNLISTED_CAP)
}

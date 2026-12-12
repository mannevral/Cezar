package com.devicebase.domain.util

import java.util.Locale

/** Форматирует число без лишних нулей: 6.10 -> "6.1", 100.0 -> "100". */
fun Double.fmt(digits: Int = 1): String {
    val s = String.format(Locale.US, "%." + digits + "f", this)
    return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

/** Расстояние Дамерау–Левенштейна (с транспозициями) для поиска с опечатками. */
fun editDistance(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                v = minOf(v, d[i - 2][j - 2] + 1)
            }
            d[i][j] = v
        }
    }
    return d[a.length][b.length]
}

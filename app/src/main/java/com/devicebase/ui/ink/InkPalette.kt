package com.devicebase.ui.ink

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Цвета «нефти». По умолчанию всё монохромное: элементы чёрные, без разноцветных переливов.
 * [colorful] — тумблер «Цветная нефть»: лавандовая палитра и радужный ободок.
 */
data class InkPalette(
    val oil: Color,
    val onOil: Color,
    val accent: Color,
    val accentSoft: Color,
    val glint: Color,
    /** Подложка «комментария», по которой течёт нефть. */
    val card: Color,
    val colorful: Boolean
)

private val Lavender = Color(0xFF9C8DBA)
val InkTeal = Color(0xFF6FB3B8)
val InkPink = Color(0xFFC995B4)

fun inkPalette(dark: Boolean, colorful: Boolean): InkPalette {
    val oil = if (dark) Color(0xFF151419) else Color(0xFF161519)
    val white = Color(0xFFF4F2F8)
    val card = if (dark) Color(0xFF2E2D34) else Color(0xFFEDEBF1)
    return if (colorful) InkPalette(oil, white, Lavender, Color(0xFFCBBFE6), Lavender, card, true)
    else InkPalette(oil, white, white, white, Color(0xFF8C8A94), card, false)
}

val LocalInkPalette = compositionLocalOf { inkPalette(dark = true, colorful = false) }

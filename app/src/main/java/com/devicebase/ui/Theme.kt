package com.devicebase.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devicebase.data.settings.AppSettings
import com.devicebase.data.settings.ThemeMode

val Accents: List<Pair<String, Color>> = listOf(
    "Синий" to Color(0xFF2E6BE6),
    "Зелёный" to Color(0xFF2E8B57),
    "Красный" to Color(0xFFD64545),
    "Фиолетовый" to Color(0xFF7B4FD6),
    "Оранжевый" to Color(0xFFD9731A)
)

/** Базовый отступ интерфейса: зависит от настройки плотности. */
val LocalPad = compositionLocalOf<Dp> { 16.dp }

/** Включены ли анимации интерфейса. */
val LocalAnimations = compositionLocalOf { true }

private fun accentScheme(accent: Color, dark: Boolean): ColorScheme =
    if (dark) {
        darkColorScheme(
            primary = lerp(accent, Color.White, 0.35f),
            onPrimary = Color(0xFF101114),
            primaryContainer = lerp(accent, Color.Black, 0.55f),
            onPrimaryContainer = Color.White,
            secondaryContainer = lerp(accent, Color(0xFF1B1C20), 0.7f),
            onSecondaryContainer = Color(0xFFE8EAF0),
            tertiary = Color(0xFF8FD3B6),
            background = Color(0xFF111215),
            onBackground = Color(0xFFE5E6EA),
            surface = Color(0xFF111215),
            onSurface = Color(0xFFE5E6EA),
            surfaceVariant = Color(0xFF2A2C33),
            onSurfaceVariant = Color(0xFFC3C6D0),
            surfaceContainerLow = Color(0xFF181A1E),
            surfaceContainer = Color(0xFF1C1E23),
            surfaceContainerHigh = Color(0xFF25272D),
            outlineVariant = Color(0xFF3A3D45)
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = Color.White,
            primaryContainer = lerp(accent, Color.White, 0.82f),
            onPrimaryContainer = lerp(accent, Color.Black, 0.6f),
            secondaryContainer = lerp(accent, Color.White, 0.9f),
            onSecondaryContainer = lerp(accent, Color.Black, 0.7f),
            tertiary = Color(0xFF2E7D5B),
            background = Color(0xFFF9F9FB),
            onBackground = Color(0xFF1A1B1F),
            surface = Color(0xFFF9F9FB),
            onSurface = Color(0xFF1A1B1F),
            surfaceVariant = Color(0xFFE3E4EA),
            onSurfaceVariant = Color(0xFF45474F),
            surfaceContainerLow = Color(0xFFF2F3F7),
            surfaceContainer = Color(0xFFECEDF2),
            surfaceContainerHigh = Color(0xFFE6E7EC),
            outlineVariant = Color(0xFFCBCDD6)
        )
    }

@Composable
fun DeviceBaseTheme(settings: AppSettings, content: @Composable () -> Unit) {
    // На часах всегда тёмная тема: AMOLED и читаемость.
    val dark = LocalContext.current.isWatch() || when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        accentScheme(Accents[settings.accentIndex.coerceIn(0, Accents.lastIndex)].second, dark)
    }
    CompositionLocalProvider(
        LocalPad provides (if (settings.lightMode) 10.dp else if (settings.compact) 12.dp else 16.dp),
        LocalAnimations provides (settings.animations && !settings.lightMode)
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

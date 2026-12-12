package com.devicebase.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Brand {
    const val APP_NAME = "ČEZAR Devices"
    const val DEVELOPER = "ČEZAR"
    const val TELEGRAM_HANDLE = "cezarurod"
    const val TELEGRAM_WEB = "https://t.me/cezarurod"
    const val VERSION = "1.1.0"

    /** Фирменные цвета ČEZAR. Используются только как небольшие акценты поверх Material 3. */
    val Navy = Color(0xFF13203F)
    val Blue = Color(0xFF1F3A78)
    val Glow = Color(0xFF6FA8FF)
}

/** Открывает канал в приложении Telegram, а если его нет — в браузере. */
fun openTelegram(context: Context) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=${Brand.TELEGRAM_HANDLE}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(app)
    } catch (e: ActivityNotFoundException) {
        val web = Intent(Intent.ACTION_VIEW, Uri.parse(Brand.TELEGRAM_WEB)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(web)
        } catch (e2: ActivityNotFoundException) {
            // Нет ни Telegram, ни браузера — открывать нечем.
        }
    }
}

/** Квадратная монограмма Č для шапок и экрана About. */
@Composable
fun BrandMark(size: Dp = 40.dp, textSize: TextUnit = 22.sp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size / 4))
            .background(Brush.linearGradient(listOf(Brand.Navy, Brand.Blue))),
        contentAlignment = Alignment.Center
    ) {
        Text("Č", color = Color.White, fontSize = textSize, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun brandAccent(): Color = MaterialTheme.colorScheme.primary

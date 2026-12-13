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
    const val APP_NAME = "CezarDevices"
    const val DEVELOPER = "ČEZAR"
    const val TELEGRAM_HANDLE = "cezarurod"
    const val TELEGRAM_WEB = "https://t.me/cezarurod"
    const val VERSION = "1.3.0"

    /** Фирменные цвета ČEZAR. Используются только как небольшие акценты поверх Material 3. */
    val Navy = Color(0xFF14101F)
    val Blue = Color(0xFF2A1F45)
    val Glow = Color(0xFFB69CFF)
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

/** Логотип приложения (скруглённые края встроены в картинку). */
@Composable
fun BrandMark(size: Dp = 40.dp, textSize: TextUnit = 22.sp, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.devicebase.R.drawable.brand_logo),
        contentDescription = Brand.APP_NAME,
        modifier = modifier.size(size)
    )
}

@Composable
fun brandAccent(): Color = MaterialTheme.colorScheme.primary

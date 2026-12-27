package com.devicebase.ui.ink

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.devicebase.ui.LocalAnimations
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/*
 * Стиль «ink machine». Идея и оригинальный дизайн «нефти» — Нарезанный (TikTok-мод MargyT).
 * Реализация здесь своя, код мода не использовался.
 */

/** Включён ли нефтяной интерфейс. */
val LocalInk = compositionLocalOf { false }

object InkColors {
    val Oil = Color(0xFF141318)
    val Background = Color(0xFF222126)
    val Accent = Color(0xFF9C8DBA)
    val AccentSoft = Color(0xFFCBBFE6)
    val Pink = Color(0xFFC995B4)
    val Teal = Color(0xFF6FB3B8)
    val Text = Color(0xFFECEAF0)
}

private val TwoPi = (2 * PI).toFloat()

/** Бегущая фаза волны 0..2π. Без анимаций стоит на месте. */
@androidx.compose.runtime.Composable
fun rememberWavePhase(periodMs: Int = 4200): State<Float> {
    if (!LocalAnimations.current) return remember { mutableFloatStateOf(0f) }
    return rememberInfiniteTransition(label = "ink").animateFloat(
        initialValue = 0f,
        targetValue = TwoPi,
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
}

/**
 * Нефтяная «шапка»: тёмная заливка с волнистым нижним краем и каплей примерно раз в 10 секунд.
 * [underStatusBar] — true, если шапка стоит под строкой состояния и должна дотянуться до верха экрана.
 */
fun Modifier.inkHeader(underStatusBar: Boolean): Modifier = composed {
    if (!LocalInk.current) return@composed this
    val phase = rememberWavePhase()
    val animated = LocalAnimations.current
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val drop = remember { Animatable(0f) }
    var dropX by remember { mutableFloatStateOf(0.7f) }
    LaunchedEffect(animated) {
        if (!animated) return@LaunchedEffect
        delay(2500)
        while (true) {
            dropX = 0.1f + Random.nextFloat() * 0.8f
            drop.snapTo(0f)
            drop.animateTo(1f, tween(1900, easing = LinearEasing))
            drop.snapTo(0f)
            delay(8100)
        }
    }
    // zIndex: падающая капля должна быть поверх содержимого под шапкой.
    zIndex(1f)
        .drawBehind {
            val top = if (underStatusBar) -statusTop else 0f
            drawInkWave(top, phase.value)
            val t = drop.value
            if (t > 0f) drawDrop(Offset(size.width * dropX, waveY(size.width * dropX, phase.value)), t)
        }
        .padding(bottom = 14.dp)
}

/** Высота нижней кромки шапки в точке x. */
private fun DrawScope.waveY(x: Float, phase: Float): Float {
    val k = x / size.width * TwoPi
    return size.height - 8.dp.toPx() +
        sin(k * 1.3f + phase) * 4.dp.toPx() +
        sin(k * 2.7f - phase * 2f) * 2.dp.toPx()
}

private fun DrawScope.drawInkWave(top: Float, phase: Float) {
    val path = Path().apply {
        moveTo(0f, top)
        lineTo(size.width, top)
        val steps = 48
        for (i in steps downTo 0) {
            val x = size.width * i / steps
            lineTo(x, waveY(x, phase))
        }
        close()
    }
    drawPath(path, InkColors.Oil)
}

/** Капля: набухает, тянет перемычку, отрывается и падает. */
private fun DrawScope.drawDrop(origin: Offset, t: Float) {
    val r = 5.dp.toPx()
    if (t < 0.45f) {
        val p = t / 0.45f
        val y = origin.y + 16.dp.toPx() * p * p
        val half = r * (1.8f - p)
        val neck = Path().apply {
            moveTo(origin.x - half * 1.6f, origin.y - 2.dp.toPx())
            quadraticTo(origin.x - half * 0.3f, (origin.y + y) / 2f, origin.x - r * p, y)
            lineTo(origin.x + r * p, y)
            quadraticTo(origin.x + half * 0.3f, (origin.y + y) / 2f, origin.x + half * 1.6f, origin.y - 2.dp.toPx())
            close()
        }
        drawPath(neck, InkColors.Oil)
        drawCircle(InkColors.Oil, r * p, Offset(origin.x, y))
    } else {
        val p = (t - 0.45f) / 0.55f
        val center = Offset(origin.x, origin.y + 16.dp.toPx() + 90.dp.toPx() * p * p)
        val alpha = (1f - p * p).coerceIn(0f, 1f)
        val tail = Path().apply {
            moveTo(center.x - r * 0.85f, center.y - r * 0.5f)
            quadraticTo(center.x, center.y - r * (1.6f + p), center.x, center.y - r * (2.2f + p))
            quadraticTo(center.x, center.y - r * (1.6f + p), center.x + r * 0.85f, center.y - r * 0.5f)
            close()
        }
        drawPath(tail, InkColors.Oil, alpha = alpha)
        drawCircle(InkColors.Oil, r, center, alpha = alpha)
        drawCircle(InkColors.Accent, r * 0.28f, center + Offset(-r * 0.3f, -r * 0.2f), alpha = alpha * 0.8f)
    }
}

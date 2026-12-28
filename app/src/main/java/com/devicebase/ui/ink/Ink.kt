package com.devicebase.ui.ink

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.devicebase.ui.LocalAnimations
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/*
 * Стиль «ink machine». Идея и оригинальный дизайн «нефти» — Нарезанный (TikTok-мод MargyT).
 * Реализация здесь своя, код мода не использовался.
 */

/** Включён ли нефтяной интерфейс. */
val LocalInk = compositionLocalOf { false }

/**
 * Раскачивание струй при прокрутке: список толкает пружину, она отклоняется
 * влево-вправо и, качаясь, успокаивается. [value] — от -1 до 1.
 */
class InkSway {
    var value by mutableFloatStateOf(0f)
        private set
    private var velocity = 0f
    private val kicks = Channel<Unit>(Channel.CONFLATED)

    fun push(dy: Float) {
        if (dy == 0f) return
        velocity = (velocity + dy * 0.045f).coerceIn(-14f, 14f)
        kicks.trySend(Unit)
    }

    suspend fun run() {
        for (kick in kicks) {
            var last = withFrameNanos { it }
            do {
                withFrameNanos { now ->
                    val dt = ((now - last) / 1e9f).coerceIn(0f, 1f / 30f)
                    last = now
                    velocity += (-160f * value - 6f * velocity) * dt
                    value = (value + velocity * dt).coerceIn(-1f, 1f)
                }
            } while (abs(value) > 0.01f || abs(velocity) > 0.05f)
            value = 0f
            velocity = 0f
        }
    }
}

val LocalInkSway = compositionLocalOf<InkSway?> { null }

/** Общая фаза волн для списков: одна на всё приложение, чтобы соседние пункты стыковались. */
val LocalInkWave = compositionLocalOf<State<Float>?> { null }

/** Слушает прокрутку всех списков внутри, ничего у них не забирая. */
fun Modifier.trackInkSway(sway: InkSway): Modifier = composed {
    if (!LocalInk.current || !LocalAnimations.current) return@composed this
    LaunchedEffect(sway) { sway.run() }
    val connection = remember(sway) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                sway.push(consumed.y)
                return Offset.Zero
            }
        }
    }
    nestedScroll(connection)
}

/** Где сейчас палец: волна шапки вытягивается бугром в его сторону. */
class InkTouch {
    val x = Animatable(0f)
    val strength = Animatable(0f)
    var y by mutableFloatStateOf(0f)
}

val LocalInkTouch = compositionLocalOf<InkTouch?> { null }

/** Следит за пальцем по всему экрану, не перехватывая нажатия и прокрутку. */
fun Modifier.trackInkTouch(touch: InkTouch): Modifier = composed {
    if (!LocalInk.current || !LocalAnimations.current) return@composed this
    val scope = rememberCoroutineScope()
    pointerInput(touch) {
        awaitEachGesture {
            var first = true
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.firstOrNull { it.pressed }
                if (finger != null) {
                    touch.y = finger.position.y
                    val x = finger.position.x
                    val jump = first && touch.strength.value < 0.05f
                    first = false
                    scope.launch {
                        if (jump) touch.x.snapTo(x)
                        else touch.x.animateTo(x, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow))
                    }
                    if (touch.strength.targetValue != 1f) {
                        scope.launch { touch.strength.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 220f)) }
                    }
                }
            } while (event.changes.any { it.pressed })
            // Палец убран: бугор пружинит обратно.
            scope.launch { touch.strength.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 180f)) }
        }
    }
}

private val TwoPi = (2 * PI).toFloat()

/** Бегущая фаза волны 0..2π. Без анимаций стоит на месте. */
@Composable
fun rememberWavePhase(periodMs: Int = 4200): State<Float> {
    if (!LocalAnimations.current) return remember { mutableFloatStateOf(0f) }
    return rememberInfiniteTransition(label = "ink").animateFloat(
        initialValue = 0f,
        targetValue = TwoPi,
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
}

/** Всё, что лежит на нефти, рисуется светлым — и в белой теме тоже. */
@Composable
fun OnOil(content: @Composable () -> Unit) {
    val color = if (LocalInk.current) LocalInkPalette.current.onOil else LocalContentColor.current
    CompositionLocalProvider(LocalContentColor provides color, content = content)
}

/**
 * Нефтяная «шапка»: заливка с волнистым нижним краем, бугор в сторону пальца
 * и капля примерно раз в 10 секунд.
 * [underStatusBar] — true, если шапка стоит под строкой состояния и должна дотянуться до верха экрана.
 */
fun Modifier.inkHeader(underStatusBar: Boolean): Modifier = composed {
    if (!LocalInk.current) return@composed this
    val phase = rememberWavePhase()
    val animated = LocalAnimations.current
    val palette = LocalInkPalette.current
    val touch = LocalInkTouch.current
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val drop = remember { Animatable(0f) }
    var dropX by remember { mutableFloatStateOf(0.7f) }
    LaunchedEffect(animated) {
        if (!animated) return@LaunchedEffect
        delay(2500)
        while (true) {
            dropX = 0.1f + Random.nextFloat() * 0.8f
            drop.snapTo(0f)
            drop.animateTo(1f, tween(2100, easing = LinearEasing))
            drop.snapTo(0f)
            delay(7900)
        }
    }
    // zIndex: бугор и падающая капля должны быть поверх содержимого под шапкой.
    zIndex(1f)
        .drawBehind {
            val top = if (underStatusBar) -statusTop else 0f
            val time = phase.value
            fun edge(x: Float): Float {
                val k = x / size.width * TwoPi
                var y = size.height - 8.dp.toPx() +
                    sin(k * 1.3f + time) * 4.dp.toPx() +
                    sin(k * 2.7f - time * 2f) * 2.dp.toPx()
                if (touch != null) {
                    // Чем ближе палец к шапке, тем сильнее тянется нефть.
                    val near = 1f - (touch.y / (640.dp.toPx())).coerceIn(0f, 1f) * 0.45f
                    val d = (x - touch.x.value) / 54.dp.toPx()
                    y += touch.strength.value * near * 30.dp.toPx() * exp(-d * d)
                }
                return y
            }
            val path = Path().apply {
                moveTo(0f, top)
                lineTo(size.width, top)
                val steps = 72
                for (i in steps downTo 0) {
                    val x = size.width * i / steps
                    lineTo(x, edge(x))
                }
                close()
            }
            drawPath(path, palette.oil)
            val t = drop.value
            if (t > 0f) drawInkDrop(Offset(size.width * dropX, edge(size.width * dropX)), t, 150.dp.toPx(), palette)
        }
        .padding(bottom = 14.dp)
}

/**
 * Капля: набухает из кромки, отрывается и падает. Заострённый верх, круглый низ
 * и полумесяц-блик по нижнему краю.
 */
fun DrawScope.drawInkDrop(origin: Offset, t: Float, fall: Float, palette: InkPalette) {
    val r = 6.5.dp.toPx()
    val detach = 0.4f
    val center: Offset
    val scale: Float
    var alpha = 1f
    if (t < detach) {
        val p = t / detach
        scale = 0.4f + 0.6f * p
        center = Offset(origin.x, origin.y + 18.dp.toPx() * p * p)
        val half = r * (1.7f - p)
        val neck = Path().apply {
            moveTo(origin.x - half * 1.6f, origin.y - 2.dp.toPx())
            quadraticTo(origin.x - half * 0.25f, (origin.y + center.y) / 2f, origin.x - r * scale * 0.8f, center.y)
            lineTo(origin.x + r * scale * 0.8f, center.y)
            quadraticTo(origin.x + half * 0.25f, (origin.y + center.y) / 2f, origin.x + half * 1.6f, origin.y - 2.dp.toPx())
            close()
        }
        drawPath(neck, palette.oil)
    } else {
        val p = (t - detach) / (1f - detach)
        scale = 1f
        center = Offset(origin.x, origin.y + 18.dp.toPx() + fall * p * p)
        alpha = (1f - p * p * p).coerceIn(0f, 1f)
    }
    val rr = r * scale
    val tipY = center.y - rr * 2.3f
    val shape = Path().apply {
        moveTo(center.x, tipY)
        cubicTo(center.x + rr * 0.25f, center.y - rr * 1.5f, center.x + rr, center.y - rr * 0.8f, center.x + rr, center.y)
        arcTo(Rect(center.x - rr, center.y - rr, center.x + rr, center.y + rr), 0f, 180f, false)
        cubicTo(center.x - rr, center.y - rr * 0.8f, center.x - rr * 0.25f, center.y - rr * 1.5f, center.x, tipY)
        close()
    }
    drawPath(shape, palette.oil, alpha = alpha)
    val inset = rr * 0.66f
    drawArc(
        color = palette.glint,
        startAngle = 20f, sweepAngle = 140f, useCenter = false,
        topLeft = Offset(center.x - inset, center.y - inset),
        size = Size(inset * 2, inset * 2),
        alpha = alpha,
        style = Stroke(width = rr * 0.34f, cap = StrokeCap.Round)
    )
}

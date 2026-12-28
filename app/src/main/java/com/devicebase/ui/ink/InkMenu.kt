package com.devicebase.ui.ink

import androidx.compose.animation.core.LinearEasing
import kotlinx.coroutines.delay
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devicebase.ui.LocalAnimations
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

data class InkMenuItem(val route: String, val label: String, val icon: ImageVector)

/**
 * Нефтяная капля-меню вместо нижней панели. Её можно таскать: она тянется по скорости,
 * пружинит и прилипает к краю. По нажатию растекается в список разделов.
 */
@Composable
fun InkMenu(items: List<InkMenuItem>, current: String?, onSelect: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var onLeft by rememberSaveable { mutableStateOf(false) }
    var yFraction by rememberSaveable { mutableStateOf(1f) }
    val animated = LocalAnimations.current
    val phase = rememberWavePhase(3200)
    // Волны раскрытого меню идут медленнее, чем дышит кнопка.
    val panelPhase = rememberWavePhase(4100)
    val palette = LocalInkPalette.current
    val panelDrop = remember { Animatable(0f) }
    LaunchedEffect(expanded, animated) {
        panelDrop.snapTo(0f)
        if (!expanded || !animated) return@LaunchedEffect
        delay(1400)
        while (true) {
            panelDrop.animateTo(1f, tween(1700, easing = LinearEasing))
            panelDrop.snapTo(0f)
            delay(2600)
        }
    }
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(if (expanded) 1f else 0f) }
    val jiggle = remember { Animatable(0f) }
    var dragVelocity by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(expanded) {
        val target = if (expanded) 1f else 0f
        if (!animated) progress.snapTo(target)
        else {
            launch {
                jiggle.snapTo(1f)
                jiggle.animateTo(0f, tween(1100))
            }
            progress.animateTo(
                target,
                spring(dampingRatio = if (expanded) 0.68f else 0.9f, stiffness = Spring.StiffnessLow)
            )
        }
    }
    BackHandler(enabled = expanded) { expanded = false }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
        // Нижний системный отступ уже учтён родителем.
        val navBottom = 0f

        val radius = with(density) { 31.dp.toPx() }
        val margin = with(density) { 14.dp.toPx() }
        val minX = margin + radius
        val maxX = (width - margin - radius).coerceAtLeast(minX)
        val minY = statusTop + margin + radius
        // Кнопка стоит почти впритык к низу.
        val maxY = (height - navBottom - with(density) { 6.dp.toPx() } - radius).coerceAtLeast(minY)

        fun rest() = Offset(if (onLeft) minX else maxX, minY + (maxY - minY) * yFraction)
        val position = remember(width, height) { Animatable(rest(), Offset.VectorConverter) }

        // Список: прямоугольник рядом с каплей, целиком внутри экрана.
        val rowHeight = 54.dp
        val panelWidth = with(density) { 236.dp.toPx() }.coerceAtMost(width - 2 * margin)
        val panelHeight = with(density) { (rowHeight * items.size + 24.dp).toPx() }
            .coerceAtMost((height - statusTop - navBottom - 2 * margin).coerceAtLeast(radius * 2))
        val anchor = position.value
        val panelLeft = (if (onLeft) anchor.x - radius else anchor.x + radius - panelWidth)
            .coerceIn(margin, (width - margin - panelWidth).coerceAtLeast(margin))
        // Под списком оставлено место, чтобы капле было куда падать.
        val dripRoom = with(density) { 54.dp.toPx() }
        val panelTop = (anchor.y + radius - panelHeight)
            .coerceIn(statusTop + margin, (height - dripRoom - panelHeight).coerceAtLeast(statusTop + margin))

        val p = progress.value
        if (expanded || p > 0.01f) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f * p.coerceIn(0f, 1f)))
                    .pointerInput(Unit) { detectTapGestures { expanded = false } }
            )
        }

        Canvas(Modifier.fillMaxSize()) {
            val pos = position.value
            val velocity = position.velocity + dragVelocity
            val speed = hypot(velocity.x, velocity.y)
            val stretch = (speed / 9000f).coerceAtMost(0.28f)
            val direction = if (speed > 1f) atan2(velocity.y, velocity.x) else 0f
            if (p <= 0.01f) {
                val path = blobPath(pos, radius, phase.value, 0.035f + jiggle.value * 0.1f, stretch, direction)
                drawOil(path, pos, radius, phase.value, palette)
                drawBurger(pos, 0f, palette.onOil)
            } else {
                val q = p.coerceIn(0f, 1.15f)
                val left = mix(pos.x - radius, panelLeft, q)
                val top = mix(pos.y - radius, panelTop, q)
                val w = mix(radius * 2, panelWidth, q)
                val h = mix(radius * 2, panelHeight, q)
                val corner = mix(radius, 34.dp.toPx(), q.coerceAtMost(1f))
                val amplitude = 2.5.dp.toPx() + jiggle.value * 9.dp.toPx()
                val path = wavyRect(left, top, w, h, corner, amplitude, panelPhase.value)
                drawOil(path, Offset(left + w / 2, top + h / 2), maxOf(w, h) / 2, panelPhase.value, palette)
                val t = panelDrop.value
                if (expanded && t > 0f) {
                    drawInkDrop(Offset(left + 30.dp.toPx(), top + h - 2.dp.toPx()), t, 26.dp.toPx(), palette)
                }
            }
        }

        if (p > 0.55f) {
            Column(
                Modifier
                    .offset { IntOffset(panelLeft.roundToInt(), panelTop.roundToInt()) }
                    .size(with(density) { panelWidth.toDp() }, with(density) { panelHeight.toDp() })
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                items.forEachIndexed { index, item ->
                    val selected = item.route == current
                    val appear = ((p - 0.55f - index * 0.025f) / 0.3f).coerceIn(0f, 1f)
                    Row(
                        Modifier
                            .weight(1f)
                            .width(with(density) { panelWidth.toDp() })
                            .graphicsLayer { translationY = (1f - appear) * 24f }
                            .alpha(appear)
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (selected) palette.accent.copy(alpha = if (palette.colorful) 0.24f else 0.16f) else Color.Transparent)
                            .clickable(enabled = expanded) {
                                expanded = false
                                onSelect(item.route)
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val tint = if (selected) palette.accentSoft else palette.onOil
                        Icon(item.icon, null, tint = tint)
                        Spacer(Modifier.width(14.dp))
                        Text(
                            item.label, color = tint, fontSize = 17.sp, maxLines = 1,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Невидимая область касания поверх свёрнутой капли.
        if (!expanded && p <= 0.01f) {
            Box(
                Modifier
                    .offset {
                        val pos = position.value
                        IntOffset((pos.x - radius).roundToInt(), (pos.y - radius).roundToInt())
                    }
                    .size(with(density) { (radius * 2).toDp() })
                    .semantics {
                        contentDescription = "Меню"
                        role = Role.Button
                        onClick { expanded = true; true }
                    }
                    .clickable(remember { MutableInteractionSource() }, indication = null) { expanded = true }
                    .pointerInput(width, height) {
                        var target = position.value
                        var velocity = Offset.Zero
                        fun release() {
                            onLeft = target.x + velocity.x * 0.12f < width / 2
                            val y = (target.y + velocity.y * 0.08f).coerceIn(minY, maxY)
                            yFraction = if (maxY > minY) (y - minY) / (maxY - minY) else 0f
                            val start = velocity
                            dragVelocity = Offset.Zero
                            scope.launch {
                                jiggle.snapTo(abs(start.x + start.y).coerceAtMost(2500f) / 2500f)
                                jiggle.animateTo(0f, tween(900))
                            }
                            scope.launch {
                                position.animateTo(
                                    Offset(if (onLeft) minX else maxX, y),
                                    spring(dampingRatio = 0.55f, stiffness = 240f),
                                    initialVelocity = start
                                )
                            }
                        }
                        val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                        detectDragGestures(
                            onDragStart = {
                                tracker.resetTracking()
                                target = position.value
                                velocity = Offset.Zero
                            },
                            onDragEnd = { release() },
                            onDragCancel = { release() }
                        ) { change, amount ->
                            change.consume()
                            target = Offset(
                                (target.x + amount.x).coerceIn(minX, maxX),
                                (target.y + amount.y).coerceIn(minY, maxY)
                            )
                            // Область касания движется вместе с пальцем, поэтому скорость считаем по позиции капли.
                            tracker.addPosition(change.uptimeMillis, target)
                            val v = tracker.calculateVelocity()
                            velocity = Offset(v.x, v.y)
                            dragVelocity = velocity
                            val next = target
                            scope.launch { position.snapTo(next) }
                        }
                    }
            )
        }
    }
}

private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private const val TWO_PI = (2.0 * PI).toFloat()

/** Дышащая капля: круг, края которого колышутся и вытягиваются по направлению движения. */
private fun blobPath(c: Offset, r: Float, phase: Float, wobble: Float, stretch: Float, direction: Float): Path {
    val path = Path()
    val steps = 64
    for (i in 0..steps) {
        val a = TWO_PI * i / steps
        val k = 1f +
            wobble * sin(3 * a + phase) +
            wobble * 0.6f * sin(5 * a - phase * 2) +
            stretch * cos(2 * (a - direction))
        val x = c.x + cos(a) * r * k
        val y = c.y + sin(a) * r * k
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/** Скруглённый прямоугольник, по контуру которого бегут волны. */
private fun wavyRect(left: Float, top: Float, w: Float, h: Float, corner: Float, amplitude: Float, phase: Float): Path {
    val r = corner.coerceAtMost(minOf(w, h) / 2)
    val sx = (w - 2 * r).coerceAtLeast(0f)
    val sy = (h - 2 * r).coerceAtLeast(0f)
    val arc = (PI / 2).toFloat() * r
    val total = 2 * sx + 2 * sy + 4 * arc
    // Целое число волн по периметру, чтобы на стыке не было излома.
    val waves = (total / 320f).roundToInt().coerceAtLeast(3)
    val path = Path()
    val steps = 140
    for (i in 0 until steps) {
        var d = total * i / steps
        var x = 0f
        var y = 0f
        var nx = 0f
        var ny = 0f
        fun arcPoint(cx: Float, cy: Float, from: Float, dist: Float) {
            val a = from + dist / r
            nx = cos(a); ny = sin(a)
            x = cx + nx * r; y = cy + ny * r
        }
        val half = (PI / 2).toFloat()
        if (d < sx) { x = left + r + d; y = top; ny = -1f }
        else if (d - sx < arc) { arcPoint(left + w - r, top + r, -half, d - sx) }
        else if (d - sx - arc < sy) { d -= sx + arc; x = left + w; y = top + r + d; nx = 1f }
        else if (d - sx - arc - sy < arc) { arcPoint(left + w - r, top + h - r, 0f, d - sx - arc - sy) }
        else if (d - sx - 2 * arc - sy < sx) { d -= sx + 2 * arc + sy; x = left + w - r - d; y = top + h; ny = 1f }
        else if (d - 2 * sx - 2 * arc - sy < arc) { arcPoint(left + r, top + h - r, half, d - 2 * sx - 2 * arc - sy) }
        else if (d - 2 * sx - 3 * arc - sy < sy) { d -= 2 * sx + 3 * arc + sy; x = left; y = top + h - r - d; nx = -1f }
        else { arcPoint(left + r, top + r, 2 * half, d - 2 * sx - 3 * arc - 2 * sy) }
        val s = TWO_PI * i / steps
        val wave = amplitude * (sin(s * waves + phase) * 0.7f + sin(s * (waves + 3) - phase * 2) * 0.3f)
        val px = x + nx * wave
        val py = y + ny * wave
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    return path
}

/** Тело капли. Радужный ободок и блик — только в режиме «Цветная нефть». */
private fun DrawScope.drawOil(path: Path, center: Offset, radius: Float, phase: Float, palette: InkPalette) {
    drawPath(path, palette.oil)
    if (!palette.colorful) return
    val shift = Offset(cos(phase) * radius, sin(phase) * radius)
    drawPath(
        path,
        Brush.linearGradient(
            listOf(
                palette.accent,
                InkTeal.copy(alpha = 0.5f),
                InkPink,
                lerp(palette.accent, Color.White, 0.3f).copy(alpha = 0.35f)
            ),
            start = center - shift,
            end = center + shift
        ),
        style = Stroke(width = 2.dp.toPx())
    )
    drawPath(
        path,
        Brush.radialGradient(
            listOf(palette.accent.copy(alpha = 0.22f), Color.Transparent),
            center = center + Offset(-radius * 0.45f, -radius * 0.55f),
            radius = radius.coerceAtLeast(1f)
        )
    )
}

/** Три полоски меню. */
private fun DrawScope.drawBurger(c: Offset, tilt: Float, color: Color) {
    val half = 11.dp.toPx()
    for (i in -1..1) {
        val y = c.y + i * 7.dp.toPx()
        drawLine(
            color,
            Offset(c.x - half, y + tilt), Offset(c.x + half, y - tilt),
            strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round
        )
    }
}

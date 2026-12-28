package com.devicebase.ui.ink

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import com.devicebase.ui.LocalAnimations
import com.devicebase.ui.LocalPad

/** Фаза волны или -1, когда анимации выключены. Читать только при рисовании. */
@Composable
private fun rememberTreeWave(): () -> Float {
    val wave = LocalInkWave.current
    val animated = LocalAnimations.current
    return { if (animated && wave != null) wave.value else -1f }
}

/** Насколько край струи отходит в сторону на стыке пунктов: (слева, справа). */
private fun DrawScope.edgeRipple(phase: Float): Pair<Float, Float> {
    if (phase < 0f) return 0f to 0f
    val a = Ripple.toPx()
    return a * sin(-phase) to a * sin(RightShift - phase)
}

/** Пункты под заголовком-каплей. */
class InkTreeScope {
    internal val nodes = mutableListOf<@Composable () -> Unit>()
    fun node(content: @Composable () -> Unit) {
        nodes.add(content)
    }
}

/**
 * Группа в стиле ветки комментариев: сверху «аватарка» в капле нефти, из неё вниз
 * толстая струя, в конце — капля со стрелкой, которая сворачивает и разворачивает список.
 */
@Composable
fun InkTree(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    open: Boolean = true,
    onToggle: (() -> Unit)? = null,
    content: InkTreeScope.() -> Unit
) {
    var ownOpen by rememberSaveable(title) { mutableStateOf(open) }
    val expanded = if (onToggle != null) open else ownOpen
    val toggle: () -> Unit = onToggle ?: { ownOpen = !ownOpen }
    val nodes = if (expanded) InkTreeScope().apply(content).nodes else emptyList()
    Column(
        modifier.fillMaxWidth().padding(horizontal = LocalPad.current, vertical = 8.dp)
            .then(if (LocalAnimations.current) Modifier.animateContentSize() else Modifier)
    ) {
        InkTreeTitle(title, trailing, onToggle = toggle)
        nodes.forEach { node -> InkTreeNode { node() } }
        InkTreeEnd(open = expanded, onToggle = toggle)
    }
}

private val StemX = 40.dp
private val StemHalf = 8.dp
private val AvatarY = 32.dp
private val SwayMax = 5.dp
private val Ripple = 1.6.dp
private val TwoPiF = (2 * PI).toFloat()
/** Сдвиг волны правого края относительно левого. */
private const val RightShift = 2f

/** Верх ветки: подложка с вырезом, капля-нефть, волнистая «аватарка» и заголовок. */
@Composable
fun InkTreeTitle(
    title: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null
) {
    val palette = LocalInkPalette.current
    val wave = rememberTreeWave()
    val letter = title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: ""
    Row(
        modifier.fillMaxWidth()
            .drawBehind { drawTreeHead(palette, wave()) }
            .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
            .heightIn(min = 84.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Буква-аватарка строго по центру волнистого кружка.
        Box(Modifier.padding(start = StemX - 20.dp, top = AvatarY - 20.dp).width(40.dp).height(40.dp), contentAlignment = Alignment.Center) {
            Text(letter, color = palette.oil, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
        }
        Text(
            title, Modifier.weight(1f).padding(start = 32.dp, top = 20.dp, bottom = 16.dp, end = 12.dp),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
        )
        if (trailing != null) Text(
            trailing, Modifier.padding(top = 22.dp, end = 12.dp),
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge
        )
    }
}

private fun DrawScope.drawTreeHead(palette: InkPalette, phase: Float) {
    fun d(v: Int) = v.dp.toPx()
    val w = size.width
    val h = size.height
    val x = StemX.toPx()
    val y = AvatarY.toPx()
    val half = StemHalf.toPx()

    // Подложка: слева бугорок, под аватаркой ложбина, справа поднимается до самого верха.
    val card = Path().apply {
        moveTo(0f, h + 1f)
        lineTo(0f, d(46))
        quadraticTo(0f, d(34), d(10), d(34))
        cubicTo(d(16), d(40), x - d(18), d(68), x, d(70))
        cubicTo(x + d(24), d(68), x + d(38), d(52), x + d(38), d(28))
        quadraticTo(x + d(38), 0f, x + d(66), 0f)
        lineTo(w - d(28), 0f)
        quadraticTo(w, 0f, w, d(28))
        lineTo(w, h + 1f)
        close()
    }
    drawPath(card, palette.card)

    // Большая капля вокруг аватарки и её перетекание в струю.
    // Капля вокруг аватарки чуть переливается волной.
    val (edgeL, edgeR) = edgeRipple(phase)
    val blob = Path()
    val points = 72
    for (i in 0..points) {
        val a = i * TwoPiF / points
        val r = d(30) + if (phase < 0f) 0f else Ripple.toPx() * sin(a * 3 + phase)
        val px = x + r * cos(a)
        val py = y + r * sin(a)
        if (i == 0) blob.moveTo(px, py) else blob.lineTo(px, py)
    }
    blob.close()
    drawPath(blob, palette.oil)
    val funnel = Path().apply {
        moveTo(x - d(28), y + d(11))
        cubicTo(x - d(18), y + d(28), x - half, y + d(30), x - half - edgeL, h - d(6))
        lineTo(x - half - edgeL, h + 1f)
        lineTo(x + half + edgeR, h + 1f)
        lineTo(x + half + edgeR, h - d(6))
        cubicTo(x + half, y + d(30), x + d(18), y + d(28), x + d(28), y + d(11))
        close()
    }
    drawPath(funnel, palette.oil)

    // Волнистый кружок, как у аватарок в комментариях.
    val avatar = Path()
    val steps = 108
    for (i in 0..steps) {
        val a = i * 2.0 * PI / steps
        val r = d(22) + d(2) * cos(a * 9).toFloat()
        val px = x + r * cos(a).toFloat()
        val py = y + r * sin(a).toFloat()
        if (i == 0) avatar.moveTo(px, py) else avatar.lineTo(px, py)
    }
    avatar.close()
    drawPath(avatar, palette.accentSoft)
}

/** Один пункт: подложка и струя нефти, которая у заголовка пункта расширяется в маленькую каплю. */
@Composable
fun InkTreeNode(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val palette = LocalInkPalette.current
    val sway = LocalInkSway.current
    val wave = rememberTreeWave()
    // Базовая линия первой строки пункта — по ней ставим каплю.
    var baseline by remember { mutableFloatStateOf(-1f) }
    Box(
        modifier.fillMaxWidth()
            .drawBehind {
                drawRect(palette.card, size = size.copy(height = size.height + 1f))
                // Середина строки чуть выше базовой линии.
                val line = if (baseline >= 0f) baseline - 5.dp.toPx() else 10.dp.toPx()
                drawStem(palette, 8.dp.toPx() + line, (sway?.value ?: 0f) * SwayMax.toPx(), wave())
            }
            .padding(start = 64.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val first = placeable[FirstBaseline]
                baseline = if (first == AlignmentLine.Unspecified) -1f else first.toFloat()
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
    ) {
        // ListItem и прочие поверхности внутри ветки берут цвет подложки.
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(surface = palette.card),
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            content = content
        )
    }
}

/**
 * Струя пункта: на уровне заголовка расширяется в маленькую каплю. При прокрутке капля
 * уходит в сторону на [shift], а струя плавно тянется за ней; на краях пункта она всегда по центру.
 */
private fun DrawScope.drawStem(palette: InkPalette, dropY: Float, shift: Float, phase: Float) {
    val x = StemX.toPx()
    val half = StemHalf.toPx()
    // Капля — настоящий круг, а к струе он переходит короткой вогнутой шейкой.
    val r = 15.dp.toPx()
    val neck = 7.dp.toPx()
    val neckY = sqrt((r + neck) * (r + neck) - (half + neck) * (half + neck))
    val joinY = neckY * r / (r + neck)
    val h = size.height
    val cy = dropY.coerceIn(1f, (h - 1f).coerceAtLeast(1f))
    val step = 1.5.dp.toPx()
    val quarter = (PI / 2).toFloat()

    fun center(y: Float): Float {
        val k = if (y <= cy) sin(quarter * (y / cy).coerceIn(0f, 1f))
        else cos(quarter * ((y - cy) / (h - cy).coerceAtLeast(1f)).coerceIn(0f, 1f))
        return x + shift * k * k
    }
    fun width(y: Float): Float {
        val d = abs(y - cy)
        return when {
            d >= neckY -> half
            d <= joinY -> sqrt(r * r - d * d)
            else -> half + neck - sqrt((neck * neck - (d - neckY) * (d - neckY)).coerceAtLeast(0f))
        }
    }

    // Целое число волн на пункт: на стыках края совпадают у любых соседей.
    val waves = (h / 44.dp.toPx()).roundToInt().coerceAtLeast(1)
    val amplitude = if (phase < 0f) 0f else Ripple.toPx()
    fun ripple(y: Float, offset: Float) = amplitude * sin(TwoPiF * waves * y / h - phase + offset)
    val (edgeL, edgeR) = edgeRipple(phase)

    val ys = ArrayList<Float>()
    var y = 0f
    while (y < h) {
        ys.add(y)
        y += step
    }
    ys.add(h)
    val path = Path().apply {
        moveTo(x - half - edgeL, -1f)
        ys.forEach { lineTo(center(it) - width(it) - ripple(it, 0f), it) }
        lineTo(x - half - edgeL, h + 1f)
        lineTo(x + half + edgeR, h + 1f)
        ys.asReversed().forEach { lineTo(center(it) + width(it) + ripple(it, RightShift), it) }
        lineTo(x + half + edgeR, -1f)
        close()
    }
    drawPath(path, palette.oil)
}

/** Низ ветки: струя заканчивается каплей со стрелкой. */
@Composable
fun InkTreeEnd(open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalInkPalette.current
    val sway = LocalInkSway.current
    val wave = rememberTreeWave()
    Box(
        modifier.fillMaxWidth().height(76.dp)
            .drawBehind {
                fun d(v: Int) = v.dp.toPx()
                val w = size.width
                val h = size.height
                val card = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w, 0f)
                    lineTo(w, h - d(32))
                    quadraticTo(w, h, w - d(32), h)
                    lineTo(d(32), h)
                    quadraticTo(0f, h, 0f, h - d(32))
                    close()
                }
                drawPath(card, palette.card)

                val x = StemX.toPx()
                val half = StemHalf.toPx()
                val phase = wave()
                val (edgeL, edgeR) = edgeRipple(phase)
                val r = d(22) + if (phase < 0f) 0f else d(1) * sin(phase)
                val cy = h - d(32)
                // Капля качается, а верх струи остаётся на месте.
                val xs = x + (sway?.value ?: 0f) * SwayMax.toPx() * 0.6f
                val drop = Path().apply {
                    moveTo(x - half - edgeL, -1f)
                    cubicTo(x - half - edgeL, cy - r - d(2), xs - r, cy - r * 0.7f, xs - r, cy)
                    cubicTo(xs - r, cy + r * 0.55f, xs - r * 0.55f, cy + r, xs, cy + r)
                    cubicTo(xs + r * 0.55f, cy + r, xs + r, cy + r * 0.55f, xs + r, cy)
                    cubicTo(xs + r, cy - r * 0.7f, x + half + edgeR, cy - r - d(2), x + half + edgeR, -1f)
                    close()
                }
                drawPath(drop, palette.oil)

                val tip = if (open) cy - d(4) else cy + d(4)
                val ends = if (open) cy + d(4) else cy - d(4)
                val chevron = Path().apply {
                    moveTo(xs - d(8), ends)
                    lineTo(xs, tip)
                    lineTo(xs + d(8), ends)
                }
                drawPath(
                    chevron, if (palette.colorful) palette.accent else palette.glint,
                    style = Stroke(width = d(4), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
    ) {
        Box(
            Modifier.padding(start = StemX - 28.dp, top = 16.dp).width(56.dp).height(56.dp)
                .clickable(onClickLabel = if (open) "Свернуть" else "Развернуть", onClick = onToggle)
        )
    }
}

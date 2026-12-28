package com.devicebase.ui.ink

import android.media.AudioManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

/** Состояние своего ползунка громкости: вместо системного в режиме ink machine. */
class InkVolume {
    /** Включается только в ink machine; иначе кнопки громкости работают как обычно. */
    var enabled = false

    var level by mutableFloatStateOf(0f)
        private set

    /** Растёт при каждом изменении — по нему ползунок показывается и отсчитывает время до скрытия. */
    var changes by mutableIntStateOf(0)
        private set

    /** Нажатие кнопки громкости. */
    fun step(audio: AudioManager, direction: Int) {
        val before = audio.getStreamVolume(STREAM)
        audio.adjustStreamVolume(STREAM, direction, 0)
        // Телефон не пускает выше безопасной громкости без своего предупреждения — тогда показываем системное.
        if (direction == AudioManager.ADJUST_RAISE && audio.getStreamVolume(STREAM) == before &&
            before < audio.getStreamMaxVolume(STREAM)
        ) {
            audio.adjustStreamVolume(STREAM, direction, AudioManager.FLAG_SHOW_UI)
        }
        read(audio)
    }

    /** Перетаскивание пальцем по ползунку. */
    fun set(audio: AudioManager, fraction: Float) {
        val max = audio.getStreamMaxVolume(STREAM)
        runCatching { audio.setStreamVolume(STREAM, (fraction.coerceIn(0f, 1f) * max).roundToInt(), 0) }
        read(audio)
    }

    private fun read(audio: AudioManager) {
        level = audio.getStreamVolume(STREAM) / audio.getStreamMaxVolume(STREAM).coerceAtLeast(1).toFloat()
        changes++
    }

    private companion object {
        const val STREAM = AudioManager.STREAM_MUSIC
    }
}

private val PanelWidth = 76.dp
private val PanelHeight = 270.dp

/** Наплыв с правого края с дорожкой громкости по изгибу, как в MargyT. */
@Composable
fun InkVolumePanel(volume: InkVolume, audio: AudioManager, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(volume.changes, dragging) {
        if (volume.changes == 0) return@LaunchedEffect
        visible = true
        if (!dragging) {
            delay(1800)
            visible = false
        }
    }
    val appear by animateFloatAsState(
        if (visible) 1f else 0f,
        spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
        label = "volume"
    )
    if (!visible && appear < 0.01f) return

    val palette = LocalInkPalette.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val panel = if (dark) palette.oil else Color(0xFFF6F4FA)
    val content = if (dark) palette.onOil else Color(0xFF1B1A21)
    val accent = when {
        palette.colorful -> Color(0xFF9C8DBA)
        dark -> Color(0xFFE9E7EF)
        else -> Color(0xFF26252C)
    }
    val wave = rememberWavePhase(2600)

    Box(
        modifier.width(PanelWidth).height(PanelHeight)
            .offset { IntOffset(((1f - appear) * PanelWidth.toPx()).roundToInt(), 0) }
            .semantics { contentDescription = "Громкость ${(volume.level * 100).roundToInt()} процентов" }
            .pointerInput(audio) {
                var value = 0f
                detectVerticalDragGestures(
                    onDragStart = {
                        value = volume.level
                        dragging = true
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false }
                ) { change, amount ->
                    change.consume()
                    value = (value - amount / (size.height * 0.5f)).coerceIn(0f, 1f)
                    volume.set(audio, value)
                }
            }
            .drawBehind {
                val w = size.width
                val h = size.height
                val ripple = sin(wave.value) * 2.dp.toPx()
                val shape = Path().apply {
                    moveTo(w + 1f, 0f)
                    cubicTo(w, h * 0.16f, w * 0.14f + ripple, h * 0.17f, w * 0.10f, h * 0.31f)
                    cubicTo(w * 0.06f - ripple, h * 0.44f, ripple, h * 0.52f, 0f, h * 0.64f)
                    cubicTo(-ripple, h * 0.82f, w, h * 0.82f, w + 1f, h)
                    close()
                }
                // В белой теме белый наплыв на белом не виден — даём ему мягкую тень.
                if (!dark) {
                    drawPath(shape, Color.Black.copy(alpha = 0.04f), style = Stroke(width = 12.dp.toPx()))
                    drawPath(shape, Color.Black.copy(alpha = 0.08f), style = Stroke(width = 4.dp.toPx()))
                }
                drawPath(shape, panel)

                // Дорожка идёт по левому изгибу и заполняется снизу вверх.
                val inset = 4.dp.toPx()
                val track = Path().apply {
                    moveTo(w * 0.10f + inset, h * 0.31f)
                    cubicTo(w * 0.06f + inset - ripple, h * 0.44f, inset + ripple, h * 0.52f, inset, h * 0.64f)
                    cubicTo(inset, h * 0.71f, w * 0.12f + inset, h * 0.745f, w * 0.30f, h * 0.765f)
                }
                val stroke = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                drawPath(track, accent.copy(alpha = 0.3f), style = stroke)
                if (volume.level > 0f) {
                    val measure = PathMeasure().apply { setPath(track, false) }
                    val filled = Path()
                    measure.getSegment(measure.length * (1f - volume.level), measure.length, filled, true)
                    drawPath(filled, accent, style = stroke)
                }
            }
    ) {
        Column(
            Modifier.align(Alignment.Center).padding(start = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("${(volume.level * 100).roundToInt()}", color = content, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Icon(
                when {
                    volume.level == 0f -> Icons.Filled.VolumeOff
                    volume.level < 0.5f -> Icons.Filled.VolumeDown
                    else -> Icons.Filled.VolumeUp
                },
                contentDescription = null, tint = content.copy(alpha = 0.75f)
            )
        }
    }
}

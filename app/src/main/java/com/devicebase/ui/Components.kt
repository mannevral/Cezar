package com.devicebase.ui

import com.devicebase.ui.ink.LocalInk
import com.devicebase.ui.ink.LocalInkPalette
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devicebase.domain.model.Device
import com.devicebase.domain.usecase.Category
import com.devicebase.domain.usecase.Scoring
import com.devicebase.domain.util.fmt

fun brandColor(brand: String): Color {
    val palette = listOf(
        Color(0xFF3B6FE0), Color(0xFF2E9E78), Color(0xFFD9573F), Color(0xFF8A5CD6),
        Color(0xFFDB8A1F), Color(0xFF2B9FB5), Color(0xFFC2457B), Color(0xFF6B7A8F)
    )
    return palette[Math.floorMod(brand.hashCode(), palette.size)]
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = LocalPad.current, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (LocalInk.current) {
            val palette = LocalInkPalette.current
            Box(Modifier.weight(1f)) {
                Text(
                    text, Modifier.clip(RoundedCornerShape(24.dp)).background(palette.oil).padding(horizontal = 18.dp, vertical = 10.dp),
                    color = palette.onOil, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                )
            }
        } else Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/**
 * Схематичное изображение смартфона. Настоящих фотографий в базе нет (права на изображения),
 * поэтому рисуется силуэт в реальных пропорциях корпуса.
 */
@Composable
fun DeviceThumb(d: Device, modifier: Modifier = Modifier) {
    val color = brandColor(d.brand)
    val ratio = ((d.widthMm ?: 72.0) / (d.heightMm ?: 150.0)).toFloat().coerceIn(0.35f, 0.7f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxHeight().aspectRatio(ratio)) {
            val r = size.width * 0.16f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(color, color.copy(alpha = 0.55f))),
                cornerRadius = CornerRadius(r, r)
            )
            val bezel = size.width * 0.06f
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.22f),
                topLeft = Offset(bezel, bezel),
                size = Size(size.width - 2 * bezel, size.height - 2 * bezel),
                cornerRadius = CornerRadius(r * 0.75f, r * 0.75f)
            )
            drawCircle(Color.White.copy(alpha = 0.85f), radius = size.width * 0.035f, center = Offset(size.width / 2, bezel * 2.2f))
        }
    }
}

@Composable
fun ScoreBadge(score: Double, modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.primaryContainer
    Box(
        modifier.size(44.dp).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center
    ) {
        Text(score.toInt().toString(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
fun DeviceRow(
    d: Device,
    scoring: Scoring,
    favorite: Boolean,
    inCompare: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    onCompare: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(horizontal = LocalPad.current, vertical = 4.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceThumb(d, Modifier.width(56.dp).height(96.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.brand, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    d.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${d.year} · ${d.displayInches.fmt(2)}″ · ${d.refreshHz?.let { "$it Гц · " } ?: ""}${d.batteryMah} мАч",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    d.soc, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    cameraSummary(d), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    (d.launchPriceUsd?.let { "от \$$it" } ?: "Цена: нет данных") +
                        when (d.verification) {
                            "confirmed" -> "  ·  ✓ данные сверены"
                            "conflict" -> "  ·  ⚠ источники расходятся"
                            else -> ""
                        },
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ScoreBadge(scoring.overall(d))
                Row {
                    IconToggleButton(checked = favorite, onCheckedChange = { onFavorite() }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = "Избранное",
                            tint = if (favorite) Color(0xFFE5484D) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconToggleButton(checked = inCompare, onCheckedChange = { onCompare() }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.Compare,
                            contentDescription = "Сравнить",
                            tint = if (inCompare) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MiniTile(d: Device, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.width(150.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(12.dp)) {
            DeviceThumb(d, Modifier.fillMaxWidth().height(110.dp))
            Spacer(Modifier.height(8.dp))
            Text(d.brand, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(d.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Filled.Info,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.Warning, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
        Text("Не удалось загрузить данные", style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Повторить") }
    }
}

@Composable
fun SkeletonList(count: Int = 6) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f, targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha"
    )
    val color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        repeat(count) {
            Row(Modifier.fillMaxWidth().padding(horizontal = LocalPad.current, vertical = 6.dp)) {
                Box(Modifier.size(56.dp, 96.dp).clip(RoundedCornerShape(12.dp)).background(color))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(0.3f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(color))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(0.7f).height(18.dp).clip(RoundedCornerShape(6.dp)).background(color))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(0.9f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(color))
                }
            }
        }
    }
}

/** Горизонтальная полоска значения (0..1) для рейтингов. */
@Composable
fun ValueBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

fun categoryLabel(c: Category?): String = c?.label ?: "Общее"

@Composable
fun InfoIconButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(Icons.Filled.Info, "Что это значит?", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


/** Кратко о камерах: «Камеры: 50+12+8 МП · ОЗУ до 12 ГБ». */
fun cameraSummary(d: Device): String {
    val mps = d.cameras.mapNotNull { Regex("(\\d+)\\s*МП").find(it)?.groupValues?.get(1) }
    val cam = when {
        mps.isNotEmpty() -> "Камеры: ${mps.joinToString("+")} МП"
        d.mainCameraMp != null -> "Камера: ${d.mainCameraMp} МП"
        else -> "Камеры: нет данных"
    }
    return if (d.maxRam > 0) "$cam · ОЗУ до ${d.maxRam} ГБ" else cam
}

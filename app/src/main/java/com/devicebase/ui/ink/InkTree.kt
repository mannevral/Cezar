package com.devicebase.ui.ink

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devicebase.ui.LocalAnimations
import com.devicebase.ui.LocalPad

/** Пункты под заголовком-каплей. */
class InkTreeScope {
    internal val nodes = mutableListOf<@Composable () -> Unit>()
    fun node(content: @Composable () -> Unit) {
        nodes.add(content)
    }
}

/**
 * «Дерево» как в комментариях MargyT: заголовок — большая капля,
 * под ней пункты на маленьких каплях, соединённых нефтяными протоками.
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
    val nodes = if (open) InkTreeScope().apply(content).nodes else emptyList()
    Column(
        modifier.fillMaxWidth().padding(horizontal = LocalPad.current, vertical = 6.dp)
            .then(if (LocalAnimations.current) Modifier.animateContentSize() else Modifier)
    ) {
        InkTreeTitle(title, trailing, hasNodes = nodes.isNotEmpty(), open = open, onToggle = onToggle)
        nodes.forEachIndexed { i, node -> InkTreeNode(last = i == nodes.lastIndex) { node() } }
    }
}

/** Большая капля-заголовок. */
@Composable
fun InkTreeTitle(
    title: String,
    trailing: String? = null,
    hasNodes: Boolean = true,
    open: Boolean = true,
    onToggle: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalInkPalette.current
    Row(
        modifier.fillMaxWidth()
            .drawBehind {
                if (!hasNodes) return@drawBehind
                // Перемычка: капля плавно перетекает в вертикальный проток.
                val x = TrunkX.toPx()
                val half = TrunkWidth.toPx() / 2
                val flare = 14.dp.toPx()
                val path = Path().apply {
                    moveTo(x - half - flare, size.height - 8.dp.toPx())
                    quadraticTo(x - half, size.height - 4.dp.toPx(), x - half, size.height + flare * 0.6f)
                    lineTo(x + half, size.height + flare * 0.6f)
                    quadraticTo(x + half, size.height - 1.dp.toPx(), x + half + flare, size.height - 1.dp.toPx())
                    close()
                }
                drawPath(path, palette.oil)
            }
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp, bottomEnd = 30.dp, bottomStart = 22.dp))
            .background(palette.oil)
            .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title, Modifier.weight(1f), color = palette.onOil,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
        )
        if (trailing != null) Text(trailing, color = palette.accentSoft, style = MaterialTheme.typography.labelLarge)
        if (onToggle != null) {
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Свернуть" else "Развернуть", tint = palette.onOil)
        }
    }
}

private val TrunkX = 22.dp
private val TrunkWidth = 6.dp

/** Один пункт: проток, ответвление и маленькая капля слева от содержимого. */
@Composable
fun InkTreeNode(last: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val palette = LocalInkPalette.current
    Box(
        modifier.fillMaxWidth()
            .drawBehind {
                val x = TrunkX.toPx()
                val nodeX = 45.dp.toPx()
                val nodeY = 22.dp.toPx().coerceAtMost(size.height / 2)
                val bend = 14.dp.toPx()
                val width = TrunkWidth.toPx()
                drawLine(
                    palette.oil, Offset(x, 0f),
                    Offset(x, if (last) (nodeY - bend).coerceAtLeast(0f) else size.height),
                    strokeWidth = width
                )
                val branch = Path().apply {
                    moveTo(x, (nodeY - bend).coerceAtLeast(0f))
                    quadraticTo(x, nodeY, x + bend, nodeY)
                    lineTo(nodeX, nodeY)
                }
                drawPath(branch, palette.oil, style = Stroke(width = width * 0.8f, cap = StrokeCap.Round))
                drawCircle(palette.oil, 8.dp.toPx(), Offset(nodeX, nodeY))
                drawCircle(palette.glint, 2.dp.toPx(), Offset(nodeX - 2.dp.toPx(), nodeY - 2.dp.toPx()))
            }
            .padding(start = 62.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)
    ) {
        content()
    }
}

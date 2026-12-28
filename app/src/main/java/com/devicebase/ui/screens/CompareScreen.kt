package com.devicebase.ui.screens

import com.devicebase.ui.ink.InkTree
import com.devicebase.ui.ink.InkTreeTitle
import com.devicebase.ui.ink.InkTreeNode
import com.devicebase.ui.ink.InkTreeEnd
import com.devicebase.ui.ink.LocalInk
import androidx.compose.foundation.lazy.itemsIndexed
import com.devicebase.ui.ink.OnOil
import com.devicebase.ui.ink.inkHeader
import com.devicebase.ui.rememberIsWatch
import com.devicebase.ui.AppLazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.navigation.NavHostController
import com.devicebase.domain.model.Device
import com.devicebase.domain.usecase.Category
import com.devicebase.domain.usecase.CompareResult
import com.devicebase.domain.usecase.CompareRow
import com.devicebase.domain.usecase.ComparisonEngine
import com.devicebase.domain.usecase.NO_DATA
import com.devicebase.domain.usecase.UnitSystem
import com.devicebase.domain.util.fmt
import com.devicebase.presentation.MAX_COMPARE
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.EmptyState
import com.devicebase.ui.LocalPad
import com.devicebase.ui.Routes
import com.devicebase.ui.SectionTitle
import com.devicebase.ui.ValueBar
import com.devicebase.ui.brandColor
import com.devicebase.ui.categoryLabel

private sealed interface TableItem {
    data class Header(val title: String) : TableItem
    data class Data(val row: CompareRow) : TableItem
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(vm: MainViewModel, nav: NavHostController) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val enrichingIds by vm.enrichingDeviceIds.collectAsStateWithLifecycle()
    val isEnriching = settings.compareIds.any { it in enrichingIds }
    val saved by vm.savedComparisons.collectAsStateWithLifecycle()
    val lookupIds = remember(settings.compareIds, saved) {
        (settings.compareIds + saved.flatMap { it.deviceIds }).distinct()
    }
    val lookupFlow = remember(lookupIds) { vm.devicesByIds(lookupIds) }
    val lookupDevices by lookupFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val pad = LocalPad.current

    LaunchedEffect(settings.compareIds) { vm.enrichDevices(settings.compareIds) }

    val selected = remember(settings.compareIds, lookupDevices) {
        settings.compareIds.mapNotNull { id -> lookupDevices.firstOrNull { it.id == id } }
    }
    val units = if (settings.imperial) UnitSystem.IMPERIAL else UnitSystem.METRIC
    val result: CompareResult? = remember(selected, scoring, units) {
        if (selected.size >= 2) ComparisonEngine.compare(selected, scoring, units) else null
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var hideEqual by rememberSaveable { mutableStateOf(false) }
    var highlightDiff by rememberSaveable { mutableStateOf(true) }
    var categories by remember { mutableStateOf(setOf<String>()) }
    var showAdd by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OnOil {
            Row(Modifier.fillMaxWidth().inkHeader(underStatusBar = true).padding(start = pad, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Сравнение", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (result != null) {
                    IconButton(onClick = { showSave = true }) { Icon(Icons.Filled.Save, "Сохранить сравнение") }
                    IconButton(onClick = { shareText(context, "Сравнение CezarDevices", compareText(result)) }) {
                        Icon(Icons.Filled.Share, "Поделиться")
                    }
                }
                if (selected.isNotEmpty()) {
                    IconButton(onClick = { vm.setCompare(emptyList()) }) { Icon(Icons.Filled.Delete, "Очистить") }
                }
            }
        }

        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pad, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            selected.forEach { d ->
                InputChip(
                    selected = false,
                    onClick = { nav.navigate("device/${android.net.Uri.encode(d.id)}") },
                    label = { Text(d.fullName) },
                    trailingIcon = {
                        Icon(
                            Icons.Filled.Close, "Убрать из сравнения",
                            Modifier.size(18.dp).clickable { vm.toggleCompare(d.id) }
                        )
                    }
                )
            }
            if (selected.size < MAX_COMPARE) {
                AssistChip(onClick = { showAdd = true }, label = { Text("Добавить") }, leadingIcon = { Icon(Icons.Filled.Add, null) })
            }
        }

        if (isEnriching) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Собираем характеристики из источников…", style = MaterialTheme.typography.titleMedium)
                }
            }
        } else if (result == null) {
            AppLazyColumn(Modifier.fillMaxSize()) {
                item {
                    EmptyState(
                        title = if (selected.isEmpty()) "Сравнение пусто" else "Нужно минимум два устройства",
                        text = "Добавьте от 2 до $MAX_COMPARE смартфонов: кнопкой «Добавить» или значком сравнения в каталоге.",
                        icon = Icons.Filled.Compare,
                        actionLabel = "Добавить устройство",
                        onAction = { showAdd = true }
                    )
                }
                if (saved.isNotEmpty()) {
                    item { SectionTitle("Сохранённые сравнения") }
                    items(saved, key = { it.id }) { c ->
                        ListItem(
                            headlineContent = { Text(c.name) },
                            supportingContent = {
                                Text(c.deviceIds.mapNotNull { id -> lookupDevices.firstOrNull { it.id == id }?.fullName }.joinToString(" vs "))
                            },
                            trailingContent = {
                                IconButton(onClick = { vm.deleteComparison(c.id) }) { Icon(Icons.Filled.Delete, "Удалить") }
                            },
                            modifier = Modifier.clickable { vm.setCompare(c.deviceIds) }
                        )
                    }
                }
            }
        } else {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp)) {
                listOf("Таблица", "Итоги", "Размеры").forEachIndexed { i, title ->
                    SegmentedButton(
                        selected = tab == i,
                        onClick = { tab = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 3),
                        label = { Text(title) }
                    )
                }
            }
            when (tab) {
                0 -> TableTab(
                    result, hideEqual, highlightDiff, categories,
                    onHideEqual = { hideEqual = it },
                    onHighlight = { highlightDiff = it },
                    onCategories = { categories = it }
                )
                1 -> SummaryTab(result)
                else -> SizesTab(result.devices)
            }
        }
    }

    if (showAdd) {
        ModalBottomSheet(
            onDismissRequest = { showAdd = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            AddSheet(vm, settings.compareIds, onToggle = { vm.toggleCompare(it) }, onClose = { showAdd = false })
        }
    }

    if (showSave) {
        var name by remember { mutableStateOf(selected.joinToString(" vs ") { it.name }.take(60)) }
        AlertDialog(
            onDismissRequest = { showSave = false },
            title = { Text("Сохранить сравнение") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveComparison(name)
                    showSave = false
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { showSave = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun AddSheet(vm: MainViewModel, selectedIds: List<String>, onToggle: (String) -> Unit, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val pageFlow = remember(q) { vm.pagedSearch(q) }
    val list = pageFlow.collectAsLazyPagingItems()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("Добавить в сравнение", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            placeholder = { Text("Найти модель") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        AppLazyColumn(Modifier.weight(1f, fill = false).height(if (rememberIsWatch()) 160.dp else 420.dp)) {
            if (list.itemCount == 0 && list.loadState.refresh is androidx.paging.LoadState.Loading) {
                item { androidx.compose.material3.CircularProgressIndicator(Modifier.padding(16.dp)) }
            }
            if (list.itemCount == 0 && list.loadState.refresh !is androidx.paging.LoadState.Loading) {
                item { Text("Ничего не найдено", Modifier.padding(16.dp)) }
            }
            items(
                count = list.itemCount,
                key = { index -> list.peek(index)?.id ?: "compare-search-$index" }
            ) { index ->
                list[index]?.let { d ->
                    ListItem(
                        headlineContent = { Text(d.fullName) },
                        supportingContent = { Text("${d.year.takeIf { it > 0 }?.toString() ?: "Год неизвестен"} · ${d.soc}") },
                        trailingContent = { Checkbox(checked = d.id in selectedIds, onCheckedChange = { onToggle(d.id) }) },
                        modifier = Modifier.clickable { onToggle(d.id) }
                    )
                }
            }
        }
        Button(onClick = onClose, Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Text("Готово") }
    }
}

@Composable
private fun TableTab(
    result: CompareResult,
    hideEqual: Boolean,
    highlightDiff: Boolean,
    categories: Set<String>,
    onHideEqual: (Boolean) -> Unit,
    onHighlight: (Boolean) -> Unit,
    onCategories: (Set<String>) -> Unit
) {
    val pad = LocalPad.current
    // Свёрнутые категории в режиме ink machine.
    var collapsed by rememberSaveable { mutableStateOf(listOf<String>()) }
    val labels = remember { listOf<String>("Общее") + Category.values().map { it.label } }

    val tableItems = remember(result, hideEqual, categories) {
        val out = mutableListOf<TableItem>()
        var last: String? = null
        for (row in result.rows) {
            val cat = categoryLabel(row.spec.category)
            if (categories.isNotEmpty() && cat !in categories) continue
            if (hideEqual && row.allEqual) continue
            if (cat != last) {
                out += TableItem.Header(cat)
                last = cat
            }
            out += TableItem.Data(row)
        }
        out
    }

    // Весь экран — один прокручиваемый список: фильтры уходят вверх, таблица всегда получает место.
    // Каждая характеристика — карточка, где устройства идут столбиком, поэтому горизонтальной прокрутки нет.
    AppLazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)
    ) {
        item {
            Column {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(selected = categories.isEmpty(), onClick = { onCategories(emptySet()) }, label = { Text("Все категории") })
                    labels.forEach { l ->
                        FilterChip(
                            selected = l in categories,
                            onClick = { onCategories(if (l in categories) categories - l else categories + l) },
                            label = { Text(l) }
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = pad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Скрыть одинаковые", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = hideEqual, onCheckedChange = onHideEqual)
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = pad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Подсветить отличия", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = highlightDiff, onCheckedChange = onHighlight)
                }
            }
        }

        if (tableItems.isEmpty()) {
            item { EmptyState("Различий нет", "По выбранным категориям все характеристики совпадают.") }
        }

        itemsIndexed(tableItems) { index, item ->
            val ink = LocalInk.current
            when (item) {
                is TableItem.Header -> if (ink) {
                    val closed = item.title in collapsed
                    val toggle: () -> Unit = { collapsed = if (closed) collapsed - item.title else collapsed + item.title }
                    Column(Modifier.padding(start = pad, end = pad, top = 16.dp)) {
                        InkTreeTitle(item.title, onToggle = toggle)
                        if (closed) InkTreeEnd(open = false, onToggle = toggle)
                    }
                } else Text(
                    item.title,
                    Modifier.fillMaxWidth().padding(start = pad, end = pad, top = 16.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                is TableItem.Data -> {
                    val row = item.row
                    val differs = highlightDiff && !row.allEqual
                    if (ink) {
                        val cat = categoryLabel(row.spec.category)
                        if (cat !in collapsed) Column(Modifier.padding(horizontal = pad)) {
                            InkTreeNode {
                                Column {
                                    Text(row.spec.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    result.devices.forEachIndexed { i, d ->
                                        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                                            Text(d.fullName, Modifier.weight(0.45f), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                            Text(
                                                row.texts.getOrNull(i) ?: NO_DATA, Modifier.weight(0.55f), textAlign = TextAlign.End,
                                                fontWeight = if (i in row.best) FontWeight.ExtraBold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                            if (tableItems.getOrNull(index + 1) !is TableItem.Data) {
                                InkTreeEnd(open = true, onToggle = { collapsed = collapsed + cat })
                            }
                        }
                    } else Card(
                        Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (differs) MaterialTheme.colorScheme.surfaceContainerHigh
                            else MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(
                                row.spec.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            result.devices.forEachIndexed { i, d ->
                                val text = row.texts.getOrNull(i) ?: NO_DATA
                                val best = i in row.best
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (best) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(brandColor(d.brand)))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        d.fullName,
                                        Modifier.weight(0.42f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (best) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text,
                                        Modifier.weight(0.58f),
                                        textAlign = TextAlign.End,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (best) FontWeight.Bold else FontWeight.Medium,
                                        color = when {
                                            best -> MaterialTheme.colorScheme.onPrimaryContainer
                                            text == NO_DATA -> MaterialTheme.colorScheme.outline
                                            else -> MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryTab(r: CompareResult) {
    val pad = LocalPad.current
    val ink = LocalInk.current
    AppLazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item {
            Card(
                Modifier.fillMaxWidth().padding(pad),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(Modifier.padding(20.dp)) {
                    val w = r.overallWinner
                    if (w == null || r.wins.all { it == 0 }) {
                        Text("Явного победителя нет", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("По большинству категорий устройства равны.")
                    } else {
                        val leaders = r.wins.indices.filter { r.wins[it] == r.wins[w] }
                        Text(
                            if (leaders.size > 1) "Ничья по числу побед" else r.devices[w].fullName,
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (leaders.size > 1)
                                "Лидеры: " + leaders.joinToString { r.devices[it].fullName } + ". Итоговый балл учтён при выборе первого."
                            else "Побед в ${r.wins[w]} из ${Category.values().size} категорий"
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    r.devices.forEachIndexed { i, d ->
                        Text("${d.fullName}: побед — ${r.wins[i]}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item { SectionTitle("Победители по категориям") }
        items(Category.values().toList()) { c ->
            val scores = r.categoryScores.getValue(c)
            val winners = r.winners.getValue(c)
            if (LocalInk.current) {
                InkTree(
                    c.label, trailing = when {
                        winners.isNotEmpty() -> winners.joinToString { r.devices[it].name }
                        scores.filterNotNull().size < 2 -> "нет данных"
                        else -> "ничья"
                    }
                ) {
                    r.devices.forEachIndexed { i, d ->
                        node {
                            Column {
                                Text("${d.name}: ${scores[i]?.toInt() ?: "—"}", style = MaterialTheme.typography.bodyMedium)
                                ValueBar(((scores[i] ?: 0.0) / 100.0).toFloat())
                            }
                        }
                    }
                }
            } else Column(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 6.dp)) {
                Row {
                    Text(c.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            winners.isNotEmpty() -> winners.joinToString { r.devices[it].name }
                            scores.filterNotNull().size < 2 -> "нет данных"
                            else -> "ничья"
                        },
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary
                    )
                }
                r.devices.forEachIndexed { i, d ->
                    val s = scores[i]
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(d.name, Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.weight(1f)) { ValueBar(((s ?: 0.0) / 100.0).toFloat()) }
                        Text(if (s == null) "  —" else "  ${s.toInt()}", Modifier.width(44.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item { SectionTitle("Сильные и слабые стороны") }
        items(r.devices.indices.toList()) { i ->
            if (LocalInk.current) {
                InkTree(r.devices[i].fullName) {
                    node { Text("Сильные: " + r.strengths[i].joinToString().ifEmpty { "выраженных нет" }) }
                    node { Text("Слабые: " + r.weaknesses[i].joinToString().ifEmpty { "выраженных нет" }) }
                }
            } else Card(
                Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(r.devices[i].fullName, fontWeight = FontWeight.Bold)
                    Text(
                        "Сильные: " + r.strengths[i].joinToString().ifEmpty { "выраженных нет" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Слабые: " + r.weaknesses[i].joinToString().ifEmpty { "выраженных нет" },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (r.differences.isNotEmpty()) {
            if (ink) item { InkTree("Главные различия") { r.differences.forEach { line -> node { Text(line) } } } }
            else {
                item { SectionTitle("Главные различия") }
                items(r.differences) { line ->
                    Text("• $line", Modifier.padding(horizontal = pad, vertical = 2.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (r.scenarios.isNotEmpty()) {
            if (ink) item { InkTree("Что выбрать в зависимости от задачи") { r.scenarios.forEach { line -> node { Text(line) } } } }
            else {
                item { SectionTitle("Что выбрать в зависимости от задачи") }
                items(r.scenarios) { line ->
                    Text("• $line", Modifier.padding(horizontal = pad, vertical = 2.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            Text(
                "Баллы рассчитаны по заявленным характеристикам, а не по лабораторным тестам.",
                Modifier.padding(pad), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SizesTab(devices: List<Device>) {
    val pad = LocalPad.current
    val metrics = LocalContext.current.resources.displayMetrics
    val density = LocalDensity.current.density
    val xdpi = if (metrics.xdpi > 50f) metrics.xdpi else metrics.densityDpi.toFloat()
    // 1 мм в dp: физические пиксели на мм делим на плотность.
    val dpPerMm = (xdpi / 25.4f) / density
    val sized = devices.filter { it.heightMm != null && it.widthMm != null }
    val maxT = devices.mapNotNull { it.thicknessMm }.maxOrNull() ?: 1.0
    val maxW = devices.maxOf { it.weightG }

    if (LocalInk.current) {
        AppLazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 90.dp)) {
            item {
                InkTree("Толщина") {
                    devices.forEach { d ->
                        node {
                            Column {
                                Text("${d.name}: ${d.thicknessMm?.let { "${it.fmt(2)} мм" } ?: "Нет данных"}")
                                ValueBar(((d.thicknessMm ?: 0.0) / maxT).toFloat())
                            }
                        }
                    }
                }
            }
            item {
                InkTree("Вес") {
                    devices.forEach { d ->
                        node {
                            Column {
                                Text("${d.name}: ${d.weightG} г")
                                ValueBar(d.weightG.toFloat() / maxW)
                            }
                        }
                    }
                }
            }
            item {
                InkTree("Экраны") {
                    devices.forEach { d ->
                        node { Text("${d.fullName}: ${d.displayInches.fmt(2)}″, ${d.resolution.replace("x", "×")}, ${d.refreshHz?.let { "$it Гц" } ?: "Нет данных"}, ${d.panel}") }
                    }
                }
            }
        }
        return
    }

    AppLazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item { SectionTitle("Толщина") }
        items(devices) { d ->
            Row(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f)) { ValueBar(((d.thicknessMm ?: 0.0) / maxT).toFloat()) }
                Text(d.thicknessMm?.let { "  ${it.fmt(2)} мм" } ?: "  Нет данных", Modifier.width(80.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        item { SectionTitle("Вес") }
        items(devices) { d ->
            Row(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f)) { ValueBar(d.weightG.toFloat() / maxW) }
                Text("  ${d.weightG} г", Modifier.width(80.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        item { SectionTitle("Экраны") }
        items(devices) { d ->
            Text(
                "${d.fullName}: ${d.displayInches.fmt(2)}″, ${d.resolution.replace("x", "×")}, ${d.refreshHz?.let { "$it Гц" } ?: "Нет данных"}, ${d.panel}",
                Modifier.padding(horizontal = pad, vertical = 3.dp), style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private fun compareText(r: CompareResult): String = buildString {
    appendLine("Сравнение: " + r.devices.joinToString(" vs ") { it.fullName })
    appendLine()
    r.rows.filter { !it.allEqual }.forEach { row ->
        appendLine(row.spec.label + ": " + row.texts.joinToString(" | ") { it.replace("\n", ", ") })
    }
    appendLine()
    Category.values().forEach { c ->
        val w = r.winners.getValue(c)
        if (w.isNotEmpty()) appendLine("${c.label}: ${w.joinToString { r.devices[it].name }}")
    }
    append("— CezarDevices")
}

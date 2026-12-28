package com.devicebase.ui.screens

import com.devicebase.ui.ink.InkTree
import com.devicebase.ui.ink.LocalInk
import com.devicebase.ui.AppLazyColumn
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.devicebase.domain.model.Device
import com.devicebase.domain.usecase.Category
import com.devicebase.domain.usecase.FactCheckEngine
import com.devicebase.domain.usecase.ScorePart
import com.devicebase.domain.usecase.Scoring
import com.devicebase.domain.usecase.NO_DATA
import com.devicebase.domain.usecase.Spec
import com.devicebase.domain.usecase.SpecContext
import com.devicebase.domain.usecase.Specs
import com.devicebase.domain.usecase.UnitSystem
import com.devicebase.domain.util.fmt
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.DeviceThumb
import com.devicebase.ui.EmptyState
import com.devicebase.ui.InfoIconButton
import com.devicebase.ui.LocalAnimations
import com.devicebase.ui.LocalPad
import com.devicebase.ui.ScoreBadge
import com.devicebase.ui.SectionTitle
import com.devicebase.ui.ValueBar
import com.devicebase.ui.categoryLabel
import com.devicebase.ui.openBrand
import com.devicebase.ui.openChip
import com.devicebase.ui.openDevice
import kotlinx.coroutines.flow.flowOf

fun shareText(context: android.content.Context, title: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Поделиться"))
}

fun deviceCardText(d: Device, ctx: SpecContext): String = buildString {
    appendLine("${d.fullName} (${d.year.takeIf { it > 0 }?.toString() ?: "Год неизвестен"})")
    appendLine("Общий балл CezarDevices: ${ctx.scoring.overall(d).toInt()}/100")
    Specs.all.forEach { s ->
        val t = s.text(d, ctx)
        if (t != NO_DATA) appendLine("${s.label}: ${t.replace("\n", ", ")}")
    }
    append("— CezarDevices")
}

@Composable
fun DeviceScreen(vm: MainViewModel, nav: NavHostController, id: String) {
    val deviceFlow = remember(id) { vm.observeDevice(id) }
    val observedDevice by deviceFlow.collectAsStateWithLifecycle(initialValue = null)
    val generationsFlow = remember(observedDevice?.brand, observedDevice?.series) {
        val current = observedDevice
        if (current == null) flowOf(emptyList<Device>()) else vm.devicesBySeries(current.brand, current.series)
    }
    val generations by generationsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val user by vm.userData.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val enrichingIds by vm.enrichingDeviceIds.collectAsStateWithLifecycle()
    val isEnriching = id in enrichingIds
    val context = LocalContext.current
    val pad = LocalPad.current
    val animate = LocalAnimations.current
    LaunchedEffect(id) { vm.enrichDevice(id) }
    LaunchedEffect(id, observedDevice != null) { if (observedDevice != null) vm.markViewed(id) }

    if (observedDevice == null) {
        Column(Modifier.fillMaxSize()) {
            BackTopBar("Устройство", nav)
            EmptyState("Устройство не найдено", "Возможно, оно было удалено из каталога.")
        }
        return
    }
    val d = observedDevice!!
    val ink = LocalInk.current

    val ctx = SpecContext(scoring, if (settings.imperial) UnitSystem.IMPERIAL else UnitSystem.METRIC)
    val u = user[id]
    var info by remember { mutableStateOf<Spec?>(null) }
    var expanded by remember(id) { mutableStateOf(setOf("Общее", "Дисплей", "Производительность")) }
    var note by rememberSaveable(id) { mutableStateOf("") }
    LaunchedEffect(u?.note) { if (note.isEmpty()) note = u?.note.orEmpty() }
    val inCompare = id in settings.compareIds
    Column(Modifier.fillMaxSize()) {
        BackTopBar(d.fullName, nav) {
            IconButton(onClick = { shareText(context, d.fullName, deviceCardText(d, ctx)) }) { Icon(Icons.Filled.Share, "Поделиться") }
            IconButton(onClick = { vm.toggleFavorite(id) }) {
                Icon(
                    if (u?.favorite == true) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Избранное",
                    tint = if (u?.favorite == true) androidx.compose.ui.graphics.Color(0xFFE5484D) else androidx.compose.material3.LocalContentColor.current
                )
            }
        }
        if (isEnriching) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Проверяем NanoReview, GSMArena и Kimovil…", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("Собираем характеристики из нескольких источников. Это может занять время.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else AppLazyColumn(Modifier.fillMaxSize()) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(pad),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DeviceThumb(d, Modifier.width(96.dp).height(170.dp))
                            Spacer(Modifier.width(20.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    d.brand, style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { nav.openBrand(d.brand) }
                                )
                                Text(d.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                Text("${d.year.takeIf { it > 0 }?.toString() ?: "Год неизвестен"} · ${d.status.label}", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    d.launchPriceUsd?.let { "Цена при выпуске: \$$it" } ?: "Цена при выпуске: $NO_DATA",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    "RAM: ${d.ramGb.joinToString("/")} ГБ",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "Память: ${d.storageGb.joinToString("/") { if (it >= 1024) "1 ТБ" else "$it ГБ" }}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ScoreBadge(scoring.overall(d))
                                    Text("  общий балл", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (inCompare) {
                                FilledTonalButton(onClick = { vm.toggleCompare(id) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.Check, null); Text(" В сравнении")
                                }
                            } else {
                                Button(onClick = { vm.toggleCompare(id) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.Compare, null); Text(" Сравнить")
                                }
                            }
                            OutlinedButton(onClick = { vm.toggleWishlist(id) }, modifier = Modifier.weight(1f)) {
                                Icon(if (u?.wishlist == true) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, null)
                                Text(if (u?.wishlist == true) " В желаемом" else " Хочу")
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        FilterChip(
                            selected = u?.owned == true,
                            onClick = { vm.toggleOwned(id) },
                            label = { Text("У меня есть это устройство") }
                        )
                    }
                }
            }

            item { ScoreBreakdownCard(d, scoring) }
            item { FactCheckCard(d) }

            val categories: List<Category?> = listOf(null) + Category.values().toList()
            items(categories, key = { categoryLabel(it) }) { c ->
                val specs = Specs.forCategory(c)
                if (specs.isNotEmpty() && LocalInk.current) {
                    val key = categoryLabel(c)
                    val open = key in expanded
                    InkTree(
                        key, trailing = c?.let { scoring.score(d, it) }?.let { "${it.toInt()}/100  " },
                        open = open, onToggle = { expanded = if (open) expanded - key else expanded + key }
                    ) {
                        specs.forEach { spec -> node { SpecLine(spec, d, ctx) { info = spec } } }
                    }
                } else if (specs.isNotEmpty()) {
                    val key = categoryLabel(c)
                    val open = key in expanded
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp)
                            .then(if (animate) Modifier.animateContentSize() else Modifier)
                    ) {
                        Card(
                            onClick = { expanded = if (open) expanded - key else expanded + key },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(key, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                if (c != null) {
                                    val s = scoring.score(d, c)
                                    if (s != null) Text("${s.toInt()}/100  ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Свернуть" else "Развернуть")
                            }
                            if (open) {
                                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                                    specs.forEachIndexed { i, spec ->
                                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Box(Modifier.padding(vertical = 8.dp)) { SpecLine(spec, d, ctx) { info = spec } }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (d.verification != null) item { VerifyCard(d) }
            if (d.nrScore != null || d.nrCamera != null) item { NanoScoresCard(d) }
            if (d.antutu != null || d.geekbenchSingle != null) item { BenchmarkCard(d) }
            if (d.priceEur != null) item { PriceCard(d) }
            item { SourcesCard(d) }

            if (d.notes != null) {
                item {
                    Text(
                        "Примечание: ${d.notes}",
                        modifier = Modifier.padding(horizontal = pad, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                Column {
                    val c = scoring.soc(d)
                    if (LocalInk.current) {
                        InkTree("Процессор") {
                            node {
                                if (c != null) AssistChip(onClick = { nav.openChip(c.name) }, label = { Text("${c.name} · подробнее") })
                                else Text(NO_DATA)
                            }
                        }
                    } else {
                    SectionTitle("Процессор")
                    if (c != null) {
                        AssistChip(
                            onClick = { nav.openChip(c.name) },
                            label = { Text("${c.name} · подробнее") },
                            modifier = Modifier.padding(horizontal = pad)
                        )
                    }
                    }
                }
            }

            if (generations.size > 1) {
                if (ink) item {
                    InkTree("Поколения серии «${d.series}»") {
                        generations.forEach { g ->
                            node {
                                Column(Modifier.fillMaxWidth().clickable { nav.openDevice(g.id) }) {
                                    Text("${g.year.takeIf { it > 0 } ?: "—"} · ${g.name}" + if (g.id == id) "  (текущее)" else "")
                                    ValueBar((scoring.overall(g) / 100.0).toFloat(), Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                } else {
                    item { SectionTitle("Поколения серии «${d.series}»") }
                    items(generations, key = { "g" + it.id }) { g ->
                        Row(
                            Modifier.fillMaxWidth().clickable { nav.openDevice(g.id) }.padding(horizontal = pad, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(g.year.takeIf { it > 0 }?.toString() ?: "—", Modifier.width(56.dp), fontWeight = FontWeight.SemiBold)
                            Column(Modifier.weight(1f)) {
                                Text(g.name + if (g.id == id) "  (текущее)" else "")
                                ValueBar(
                                    (scoring.overall(g) / 100.0).toFloat(), Modifier.padding(top = 4.dp)
                                )
                            }
                            Text("  ${scoring.overall(g).toInt()}", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    TextButton(
                        onClick = {
                            vm.setCompare(generations.take(5).map { it.id })
                            nav.navigate(com.devicebase.ui.Routes.COMPARE)
                        },
                        modifier = Modifier.padding(horizontal = pad)
                    ) { Text("Сравнить поколения серии") }
                }
            }

            item {
              Column {
                SectionTitle("Моя заметка")
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = pad),
                    placeholder = { Text("Например: ждать скидку") },
                    minLines = 2
                )
                TextButton(onClick = { vm.saveNote(id, note) }, modifier = Modifier.padding(horizontal = pad)) { Text("Сохранить заметку") }
                Spacer(Modifier.height(24.dp))
              }
            }
        }
    }

    info?.let { spec ->
        AlertDialog(
            onDismissRequest = { info = null },
            confirmButton = { TextButton(onClick = { info = null }) { Text("Понятно") } },
            title = { Text(spec.label) },
            text = { Text(spec.info) }
        )
    }
}

/** Строка характеристики: название с подсказкой и значение. */
@Composable
private fun SpecLine(spec: Spec, d: Device, ctx: SpecContext, onInfo: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Row(Modifier.weight(0.45f), verticalAlignment = Alignment.CenterVertically) {
            Text(spec.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
            InfoIconButton { onInfo() }
        }
        val text = spec.text(d, ctx)
        Text(
            text, Modifier.weight(0.55f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (text == NO_DATA) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ScoreBreakdownCard(d: Device, scoring: Scoring) {
    val parts = remember(d, scoring) { scoring.explain(d) }
    var open by rememberSaveable(d.id) { mutableStateOf(false) }
    var info by remember { mutableStateOf<ScorePart?>(null) }
    if (LocalInk.current) {
        InkTree("Из чего складывается оценка", trailing = "${scoring.overall(d).toInt()}/100  ", open = open, onToggle = { open = !open }) {
            parts.forEach { p ->
                node {
                    Row(Modifier.fillMaxWidth().clickable { info = p }) {
                        Text(p.category.label, Modifier.weight(1f))
                        Text(p.score?.let { "${it.toInt()}" } ?: "нет данных", fontWeight = FontWeight.Bold)
                        Text(p.contribution?.let { "  +${it.fmt(1)}" } ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            node { Text("Взвешенное среднее категорий с данными. Нажмите на категорию, чтобы увидеть формулу.", style = MaterialTheme.typography.bodySmall) }
        }
    } else Card(
        onClick = { open = !open },
        modifier = Modifier.fillMaxWidth().padding(horizontal = LocalPad.current, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Из чего складывается оценка", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                )
                Text("${scoring.overall(d).toInt()}/100  ", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
            }
            if (open) {
                Spacer(Modifier.height(8.dp))
                parts.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { info = p }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(p.category.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            p.score?.let { "${it.toInt()}" } ?: "нет данных", Modifier.width(78.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (p.score == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                        )
                        Text("вес ${p.weight.fmt(1)}", Modifier.width(64.dp), style = MaterialTheme.typography.labelSmall)
                        Text(
                            p.contribution?.let { "+${it.fmt(1)}" } ?: "—", Modifier.width(48.dp),
                            fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Итоговый балл — взвешенное среднее категорий, по которым есть данные. Нажмите на категорию, чтобы увидеть формулу.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Виды оценок не смешиваются: расчёт по заявленным характеристикам — есть; синтетические бенчмарки — нет данных; оценки пользователей — нет данных.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    info?.let { p ->
        AlertDialog(
            onDismissRequest = { info = null },
            confirmButton = { TextButton(onClick = { info = null }) { Text("Понятно") } },
            title = { Text(p.category.label) },
            text = { Text(p.method) }
        )
    }
}

@Composable
private fun BenchmarkCard(d: Device) {
    val pad = LocalPad.current
    if (LocalInk.current) {
        InkTree("Бенчмарки") {
            d.antutu?.let { node { Text("AnTuTu: $it") } }
            d.geekbenchSingle?.let { node { Text("Geekbench 6, одно ядро: $it") } }
            d.geekbenchMulti?.let { node { Text("Geekbench 6, все ядра: $it") } }
            d.benchmarks["phonearena.cameraScore"]?.let { node { Text("PhoneArena camera score: $it") } }
            d.benchmarks["phonearena.photoScore"]?.let { node { Text("PhoneArena фото: $it") } }
            d.benchmarks["phonearena.videoScore"]?.let { node { Text("PhoneArena видео: $it") } }
            node { Text("Данные NanoReview: результаты телефона или его чипа. Это чужие тесты.", style = MaterialTheme.typography.bodySmall) }
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Бенчмарки", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            d.antutu?.let { Text("AnTuTu: $it", style = MaterialTheme.typography.bodyLarge) }
            d.geekbenchSingle?.let { Text("Geekbench 6, одно ядро: $it", style = MaterialTheme.typography.bodyLarge) }
            d.geekbenchMulti?.let { Text("Geekbench 6, все ядра: $it", style = MaterialTheme.typography.bodyLarge) }
            d.benchmarks["phonearena.cameraScore"]?.let { Text("PhoneArena camera score: $it", style = MaterialTheme.typography.bodyLarge) }
            d.benchmarks["phonearena.photoScore"]?.let { Text("PhoneArena фото: $it", style = MaterialTheme.typography.bodyMedium) }
            d.benchmarks["phonearena.videoScore"]?.let { Text("PhoneArena видео: $it", style = MaterialTheme.typography.bodyMedium) }
            Text(
                "Данные NanoReview: результаты телефона или, если их нет, его чипа. Это чужие тесты, а не измерения приложения.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PriceCard(d: Device) {
    val pad = LocalPad.current
    if (LocalInk.current) {
        InkTree("Цена в магазинах") {
            node { Text("От ${d.priceEur} €", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
            d.priceMedianEur?.let { node { Text("Медиана: $it €") } }
            d.priceOffers?.let { node { Text("Предложений: $it") } }
            d.priceHistory.entries.sortedBy { it.key }.takeLast(8).forEach { (date, eur) -> node { Text("$date — $eur €") } }
            node { Text("Данные Kimovil на ${d.priceUpdatedAt ?: NO_DATA}. Проверяйте цену в магазине.", style = MaterialTheme.typography.bodySmall) }
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Цена в магазинах", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("От ${d.priceEur} €", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                buildString {
                    d.priceMedianEur?.let { append("Медиана: $it €") }
                    d.priceOffers?.let { append(" · предложений: $it") }
                },
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Данные Kimovil на ${d.priceUpdatedAt ?: NO_DATA}. Цены меняются, проверяйте в магазине.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val history = d.priceHistory.entries.sortedBy { it.key }
            if (history.size >= 2) {
                Spacer(Modifier.height(8.dp))
                Text("История цены (медиана)", style = MaterialTheme.typography.labelLarge)
                history.takeLast(8).forEach { (date, eur) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(date, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text("$eur €", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                Text(
                    "История цены начнёт накапливаться при следующих обновлениях каталога.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SourcesCard(d: Device) {
    val pad = LocalPad.current
    if (LocalInk.current) {
        InkTree("Источники и актуальность") {
            node { Text("Данные обновлены: ${d.updatedAt ?: NO_DATA}") }
            if (d.sources.isEmpty()) node { Text("Источник: $NO_DATA") }
            d.sources.forEach { node { Text(it) } }
            d.fieldSources.entries.groupBy({ it.value }, { it.key }).forEach { (src, names) ->
                node { Text("$src: ${names.joinToString()}", style = MaterialTheme.typography.bodySmall) }
            }
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Источники и актуальность", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Данные обновлены: ${d.updatedAt ?: NO_DATA}", style = MaterialTheme.typography.bodyMedium)
            if (d.sources.isEmpty()) {
                Text("Источник: $NO_DATA", style = MaterialTheme.typography.bodyMedium)
            } else {
                d.sources.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
            if (d.fieldSources.isNotEmpty()) {
                val bySource = d.fieldSources.entries.groupBy({ it.value }, { it.key })
                Spacer(Modifier.height(6.dp))
                Text("Происхождение полей:", style = MaterialTheme.typography.labelLarge)
                bySource.forEach { (src, names) ->
                    Text("$src: ${names.joinToString()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}


@Composable
private fun FactCheckCard(d: Device) {
    val report = FactCheckEngine.analyze(d)
    val pad = LocalPad.current
    val levelColor = when (report.level) {
        com.devicebase.domain.usecase.FactCheckLevel.HIGH -> MaterialTheme.colorScheme.primary
        com.devicebase.domain.usecase.FactCheckLevel.MEDIUM -> MaterialTheme.colorScheme.tertiary
        com.devicebase.domain.usecase.FactCheckLevel.LOW -> MaterialTheme.colorScheme.error
    }
    if (LocalInk.current) {
        InkTree("Фактчекинг Cezar") {
            node { Text("Статус проверки: ${report.level.label}", color = levelColor, fontWeight = FontWeight.SemiBold) }
            if (report.recognizedSources.isNotEmpty()) {
                node { Text("Распознанные источники: ${report.recognizedSources.joinToString()}") }
                node { Text("Поля с установленным происхождением: ${report.fieldCoverage}%. Это полнота атрибуции, а не вероятность истинности.", style = MaterialTheme.typography.bodySmall) }
            }
            report.findings.forEach { node { Text(it, style = MaterialTheme.typography.bodySmall) } }
            node { Text("Проверка камеры: ${report.cameraEvidenceLevel.label}. ${report.cameraNote}", style = MaterialTheme.typography.bodySmall) }
            node { Text("Достоверность не изменяет оценку смартфона.", style = MaterialTheme.typography.bodySmall) }
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Фактчекинг Cezar", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Статус проверки: ", style = MaterialTheme.typography.bodyMedium)
                Text(report.level.label, color = levelColor, fontWeight = FontWeight.SemiBold)
            }
            if (report.recognizedSources.isNotEmpty()) {
                Text("Распознанные источники: ${report.recognizedSources.joinToString()}", style = MaterialTheme.typography.bodySmall)
            Text("Поля с установленным происхождением: ${report.fieldCoverage}%. Это полнота атрибуции, а не вероятность истинности.", style = MaterialTheme.typography.bodySmall)
            }
            report.findings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Text("Проверка камеры: ${report.cameraEvidenceLevel.label}", style = MaterialTheme.typography.labelLarge)
            Text(report.cameraNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                "Важно: достоверность не изменяет оценку смартфона. Балл корректируется только при наличии сопоставимых независимых измерений.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun VerifyCard(d: Device) {
    val pad = LocalPad.current
    val ok = d.verification == "confirmed"
    if (LocalInk.current) {
        InkTree(if (d.verification == "confirmed") "✓ Данные сверены по двум источникам" else "⚠ Источники расходятся") {
            d.verifyNote?.let { node { Text(it, style = MaterialTheme.typography.bodySmall) } }
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (ok) "✓ Данные сверены по двум источникам" else "⚠ Источники расходятся",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold
            )
            d.verifyNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun NanoScoresCard(d: Device) {
    val pad = LocalPad.current
    if (LocalInk.current) {
        InkTree("Оценки NanoReview") {
            listOf(
                "Общая" to d.nrScore, "Дисплей" to d.nrDisplay, "Камера" to d.nrCamera,
                "Производительность" to d.nrPerformance, "Игры" to d.nrGaming,
                "Батарея" to d.nrBattery, "Связь" to d.nrConnectivity
            ).forEach { (label, v) -> if (v != null) node { Text("$label: $v из 100") } }
            node { Text("Это оценки стороннего сайта.", style = MaterialTheme.typography.bodySmall) }
        }
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Оценки NanoReview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            listOf(
                "Общая" to d.nrScore, "Дисплей" to d.nrDisplay, "Камера" to d.nrCamera,
                "Производительность" to d.nrPerformance, "Игры" to d.nrGaming,
                "Батарея" to d.nrBattery, "Связь" to d.nrConnectivity
            ).forEach { (label, v) ->
                if (v != null) Text("$label: $v из 100", style = MaterialTheme.typography.bodyLarge)
            }
            Text(
                "Это оценки стороннего сайта. Наши баллы считаются отдельно и могут отличаться.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

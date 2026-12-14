package com.devicebase.ui.screens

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.onEach
import androidx.navigation.NavHostController
import com.devicebase.data.settings.CameraCriterion
import com.devicebase.data.settings.CameraCriteriaSettings
import com.devicebase.domain.usecase.FinderCriteria
import com.devicebase.domain.usecase.Focus
import com.devicebase.domain.usecase.RatingKind
import com.devicebase.domain.usecase.SmartphoneFinder
import com.devicebase.domain.util.fmt
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.EmptyState
import com.devicebase.ui.LocalPad
import com.devicebase.ui.Routes
import com.devicebase.ui.ScoreBadge
import com.devicebase.ui.ValueBar
import com.devicebase.ui.openDevice
import com.devicebase.ui.openTop

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RatingsScreen(vm: MainViewModel, nav: NavHostController) {
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val appSettings by vm.settings.collectAsStateWithLifecycle()
    val cameraCriteria = appSettings.cameraCriteria
    val kind by vm.ratingKind.collectAsStateWithLifecycle()
    val allBrands by vm.catalogBrands.collectAsStateWithLifecycle()
    val maxYear by vm.catalogMaxYear.collectAsStateWithLifecycle()
    val pad = LocalPad.current

    var brands by remember { mutableStateOf(setOf<String>()) }
    var yearFrom by remember { mutableStateOf<Int?>(null) }
    var ascending by remember { mutableStateOf(false) }
    var minPriceText by rememberSaveable { mutableStateOf("") }
    var maxPriceText by rememberSaveable { mutableStateOf("") }
    var showFilters by rememberSaveable { mutableStateOf(false) }

    val minPrice = minPriceText.toIntOrNull()
    val maxPrice = maxPriceText.toIntOrNull()

    val yearOptions = remember(maxYear) { (2018..maxYear).toList() }
    val rankedFlow = remember(kind, ascending, brands, yearFrom, minPrice, maxPrice, scoring) {
        vm.pagedRatings(kind, ascending, brands, yearFrom, minPrice, maxPrice)
    }
    val ranked = rankedFlow.collectAsLazyPagingItems()
    val maxValue = ranked.itemSnapshotList.items.maxOfOrNull { it.value } ?: 100.0
    val filtersActive = brands.isNotEmpty() || yearFrom != null || minPrice != null || maxPrice != null

    // Один прокручиваемый список: фильтры больше не вытесняют рейтинг с экрана.
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item {
            Text(
                "Рейтинги", Modifier.padding(start = pad, top = 12.dp, bottom = 4.dp),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
            )
        }
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RatingKind.values().forEach { k ->
                    FilterChip(selected = k == kind, onClick = { vm.ratingKind.value = k }, label = { Text(k.label) })
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { showFilters = !showFilters }) {
                    Text(if (filtersActive) "Фильтры (включены)" else "Фильтры")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { ascending = !ascending }) { Text(if (ascending) "С конца" else "С лучших") }
            }
        }
        if (showFilters) {
            item {
                Column(Modifier.padding(horizontal = pad)) {
                    Text("Цена при выходе, \$", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = minPriceText,
                            onValueChange = { minPriceText = it.filter(Char::isDigit).take(5) },
                            label = { Text("От") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = maxPriceText,
                            onValueChange = { maxPriceText = it.filter(Char::isDigit).take(5) },
                            label = { Text("До") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    BrandPicker("Производитель", allBrands, brands) { brands = it }
                    ChoiceRow("Год выпуска, от", listOf<Pair<String, Int?>>("Любой" to null) + yearOptions.map { it.toString() to it }, yearFrom) {
                        yearFrom = it
                    }
                    if (filtersActive) {
                        OutlinedButton(
                            onClick = { brands = emptySet(); yearFrom = null; minPriceText = ""; maxPriceText = "" },
                            Modifier.padding(top = 4.dp)
                        ) { Text("Сбросить фильтры") }
                    }
                }
            }
        }
        if (kind == RatingKind.CAMERA) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Критерии оценки камеры", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Включайте критерии и задавайте их относительный вес. Учитываются только реальные раздельные тесты; общий балл NanoReview не подменяет фото, видео или зум.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Важно: если у модели есть данные только по одному включённому критерию, изменение его веса не изменит балл — после нормализации он всё равно составляет 100% доступного веса. Для заметного изменения нужны независимые результаты минимум по двум критериям.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
                        )
                        CameraCriterionControl("Фото", cameraCriteria.photo) { vm.setCameraCriteria(cameraCriteria.copy(photo = it)) }
                        CameraCriterionControl("Видео", cameraCriteria.video) { vm.setCameraCriteria(cameraCriteria.copy(video = it)) }
                        CameraCriterionControl("Зум", cameraCriteria.zoom) { vm.setCameraCriteria(cameraCriteria.copy(zoom = it)) }
                        CameraCriterionControl("Ночная съёмка", cameraCriteria.night) { vm.setCameraCriteria(cameraCriteria.copy(night = it)) }
                        CameraCriterionControl("Универсальность модулей", cameraCriteria.versatility) { vm.setCameraCriteria(cameraCriteria.copy(versatility = it)) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            androidx.compose.material3.TextButton(onClick = { vm.setCameraCriteria(CameraCriteriaSettings()) }) {
                                Text("Сбросить веса")
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${kind.label} · загружено ${ranked.itemCount}",
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge
                )
                OutlinedButton(
                    enabled = ranked.itemCount >= 2,
                    onClick = {
                        vm.setCompare((0 until minOf(3, ranked.itemCount)).mapNotNull { ranked.peek(it)?.device?.id })
                        nav.openTop(Routes.COMPARE)
                    }
                ) { Text("Топ-3 в сравнение") }
            }
        }

        if (ranked.itemCount == 0 && ranked.loadState.refresh !is androidx.paging.LoadState.Loading) {
            item {
                EmptyState(
                    "Нет данных для рейтинга", "Для выбранных фильтров нет устройств с известной ценой или характеристиками.",
                    icon = Icons.Filled.Leaderboard,
                    actionLabel = "Сбросить фильтры",
                    onAction = { brands = emptySet(); yearFrom = null; minPriceText = ""; maxPriceText = "" }
                )
            }
        } else {
            if (ranked.itemCount == 0 && ranked.loadState.refresh is androidx.paging.LoadState.Loading) {
                item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        androidx.compose.material3.CircularProgressIndicator()
                        Text("Подготавливаем рейтинг из каталога…", Modifier.padding(top = 12.dp))
                    }
                }
            }
            items(
                count = ranked.itemCount,
                key = { index -> ranked.peek(index)?.device?.id ?: "rating-placeholder-$index" }
            ) { i ->
                ranked[i]?.let { item ->
                    val d = item.device
                    val value = item.value
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.openDevice(d.id) }.padding(horizontal = pad, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${i + 1}", Modifier.width(32.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(d.fullName, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${d.year} · ${d.launchPriceUsd?.let { "\$${it}" } ?: "цена: нет данных"}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ValueBar((value / maxValue).toFloat().coerceIn(0f, 1f), Modifier.padding(top = 4.dp))
                        }
                        Text(
                            if (kind == RatingKind.VALUE) "  ${value.fmt(1)}" else "  ${value.toInt()}",
                            Modifier.width(56.dp), fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            if (ranked.loadState.append is androidx.paging.LoadState.Loading) {
                item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            item {
                Text(
                    if (kind == RatingKind.CAMERA) {
                        "Рейтинг строится по включённым критериям и их весам. Отсутствующие тесты не заменяются догадками. Общий балл NanoReview или лаборатории без разбивки остаётся отдельной агрегированной оценкой и не раскладывается на фото, видео и зум."
                    } else {
                        "Баллы рассчитываются по заявленным характеристикам. Это не лабораторные измерения."
                    },
                    Modifier.padding(pad), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CameraCriterionControl(
    label: String,
    criterion: CameraCriterion,
    onChange: (CameraCriterion) -> Unit
) {
    var sliderValue by remember(criterion.weight) { mutableStateOf(criterion.weight.toFloat()) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontWeight = FontWeight.Medium)
            Text("${sliderValue.toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Switch(checked = criterion.enabled, onCheckedChange = { onChange(criterion.copy(enabled = it)) })
        }
        Slider(
            value = sliderValue,
            onValueChange = { sliderValue = it },
            onValueChangeFinished = { onChange(criterion.copy(weight = sliderValue.toInt().coerceIn(0, 100))) },
            valueRange = 0f..100f,
            enabled = criterion.enabled,
            steps = 19
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinderScreen(vm: MainViewModel, nav: NavHostController) {
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val allBrands by vm.catalogBrands.collectAsStateWithLifecycle()
    val pad = LocalPad.current

    var useBudget by remember { mutableStateOf(false) }
    var budget by remember { mutableStateOf(800f) }
    var size by remember { mutableStateOf(5.8f..6.9f) }
    var useSize by remember { mutableStateOf(false) }
    var weights by remember { mutableStateOf(Focus.values().associateWith { 0.5f }) }
    var brands by remember { mutableStateOf(setOf<String>()) }
    var minRam by remember { mutableStateOf<Int?>(null) }
    var minStorage by remember { mutableStateOf<Int?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val criteria = FinderCriteria(
        budgetUsd = if (useBudget) budget.toInt() else null,
        minInches = if (useSize) size.start.toDouble() else null,
        maxInches = if (useSize) size.endInclusive.toDouble() else null,
        weights = weights,
        brands = brands,
        minRamGb = minRam ?: 0,
        minStorageGb = minStorage ?: 0
    )
    var calculating by remember { mutableStateOf(false) }
    val resultsFlow = remember(criteria, scoring) {
        vm.findRecommendations(criteria)
            .onStart { calculating = true }
            .onEach { calculating = false }
    }
    val results by resultsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    Column(Modifier.fillMaxSize()) {
        BackTopBar("Подбор смартфона", nav)
        // Критерии и результаты на одном экране: двигаете ползунок — рекомендации ниже меняются сразу.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = pad)) {
                    Text("Что для вас важно?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Двигайте ползунки: чем правее, тем важнее критерий.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Focus.values().forEach { f ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.label, Modifier.width(150.dp), style = MaterialTheme.typography.bodyMedium)
                            Slider(
                                value = weights.getValue(f),
                                onValueChange = { v -> weights = weights + (f to v) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ограничить бюджет", Modifier.weight(1f))
                        Switch(checked = useBudget, onCheckedChange = { useBudget = it })
                    }
                    if (useBudget) {
                        Text("До \$${budget.toInt()} (цена при выпуске)")
                        Slider(value = budget, onValueChange = { budget = it }, valueRange = 200f..1500f)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Желаемая диагональ", Modifier.weight(1f))
                        Switch(checked = useSize, onCheckedChange = { useSize = it })
                    }
                    if (useSize) {
                        Text("${size.start.toDouble().fmt(1)}″ – ${size.endInclusive.toDouble().fmt(1)}″")
                        RangeSlider(value = size, onValueChange = { size = it }, valueRange = 4.5f..7.2f)
                    }
                    ChoiceRow("Минимум оперативной памяти", listOf("Любая" to null, "8 ГБ" to 8, "12 ГБ" to 12, "16 ГБ" to 16), minRam) { minRam = it }
                    ChoiceRow("Минимум накопителя", listOf("Любой" to null, "256 ГБ" to 256, "512 ГБ" to 512, "1 ТБ" to 1024), minStorage) { minStorage = it }
                    BrandPicker("Производители (пусто — любые)", allBrands, brands) { brands = it }
                }
        }
        androidx.compose.material3.HorizontalDivider()
        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            item {
                Text(
                    "Рекомендации (${results.size})", Modifier.padding(horizontal = pad, vertical = 12.dp),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                )
            }
            if (results.isEmpty() && calculating) {
                item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        androidx.compose.material3.CircularProgressIndicator()
                        Text("Сканируем каталог пакетами и рассчитываем рекомендации…", Modifier.padding(top = 12.dp))
                    }
                }
            } else if (results.isEmpty()) {
                item { EmptyState("Ничего не подошло", "Увеличьте бюджет, уберите бренды или снизьте требования к памяти.") }
            }
            itemsIndexed(results, key = { _, r -> r.device.id }) { i, r ->
                val open = expandedId == r.device.id
                Card(
                    onClick = { expandedId = if (open) null else r.device.id },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", Modifier.width(28.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text(r.device.fullName, fontWeight = FontWeight.Bold)
                                Text(
                                    "${r.device.year} · ${r.device.launchPriceUsd?.let { "\$$it" } ?: "цена: нет данных"}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            ScoreBadge(r.score)
                        }
                        Text(r.summary, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                        if (open) {
                            Spacer(Modifier.height(8.dp))
                            r.met.forEach {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.tertiary)
                                    Text("  $it", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            r.unmet.forEach {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
                                    Text("  $it", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (i == 0 && results.size > 1) {
                                Text(
                                    "Альтернативы: " + results.drop(1).take(2).joinToString { it.device.fullName },
                                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Button(onClick = { nav.openDevice(r.device.id) }, Modifier.padding(top = 8.dp)) { Text("Открыть") }
                        } else {
                            Text("Нажмите, чтобы увидеть причины", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }
}

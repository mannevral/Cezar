package com.devicebase.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.devicebase.domain.usecase.SearchEngine
import com.devicebase.domain.util.editDistance
import com.devicebase.ui.BrandInfos
import com.devicebase.ui.EmptyState
import com.devicebase.ui.LocalPad
import com.devicebase.ui.Routes
import com.devicebase.ui.SectionTitle
import com.devicebase.ui.openBrand
import com.devicebase.ui.openChip
import com.devicebase.ui.openDevice
import com.devicebase.presentation.MainViewModel

private val suggestions = listOf("Snapdragon 8 Elite", "120 Гц", "iPhone", "5000 мАч", "Pixel", "16 ГБ", "Tensor", "Титан")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(vm: MainViewModel, nav: NavHostController) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val socs by vm.socs.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val saved by vm.savedComparisons.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val pad = LocalPad.current
    LaunchedEffect(Unit) { focus.requestFocus() }

    val q = query.trim()
    val devResults = remember(q, devices) {
        if (q.isEmpty()) emptyList()
        else devices.map { it to SearchEngine.score(it, q) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.map { it.first }.take(30)
    }
    val chipResults = remember(q, socs) {
        if (q.isEmpty()) emptyList()
        else {
            val n = SearchEngine.normalize(q)
            socs.filter {
                val name = SearchEngine.normalize(it.name)
                name.contains(n) || (n.length >= 4 && name.split(" ").any { w -> editDistance(w, n) <= 1 })
            }
        }
    }
    val brandResults = remember(q, devices) {
        if (q.isEmpty()) emptyList()
        else {
            val n = SearchEngine.normalize(q)
            devices.map { it.brand }.distinct().filter {
                val b = SearchEngine.normalize(it)
                b.contains(n) || (n.length >= 4 && editDistance(b, n) <= 2)
            }
        }
    }
    val compareResults = remember(q, saved) {
        if (q.isEmpty()) emptyList() else saved.filter { it.name.contains(q, ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f).focusRequester(focus).padding(end = pad),
                placeholder = { Text("Модель, бренд, процессор, 120 Гц…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Очистить") }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp)
            )
        }

        if (q.isEmpty()) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (settings.searchHistory.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = pad, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("История запросов", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { vm.clearSearchHistory() }) { Text("Очистить") }
                        }
                    }
                    items(settings.searchHistory) { h ->
                        ListItem(
                            headlineContent = { Text(h) },
                            leadingContent = { Icon(Icons.Filled.History, null) },
                            modifier = Modifier.clickable { query = h }
                        )
                    }
                }
                item { SectionTitle("Попробуйте найти") }
                item {
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(suggestions) { s -> AssistChip(onClick = { query = s }, label = { Text(s) }) }
                    }
                }
            }
        } else if (devResults.isEmpty() && chipResults.isEmpty() && brandResults.isEmpty() && compareResults.isEmpty()) {
            EmptyState("Ничего не найдено", "Проверьте написание или попробуйте другое слово.", icon = Icons.Filled.Search)
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                if (devResults.isNotEmpty()) {
                    item { SectionTitle("Смартфоны (${devResults.size})") }
                    items(devResults, key = { "d" + it.id }) { d ->
                        ListItem(
                            headlineContent = { Text(d.fullName) },
                            supportingContent = { Text("${d.year.takeIf { it > 0 }?.toString() ?: "Год неизвестен"} · ${d.soc}") },
                            modifier = Modifier.clickable {
                                vm.recordSearch(q)
                                nav.openDevice(d.id)
                            }
                        )
                    }
                }
                if (chipResults.isNotEmpty()) {
                    item { SectionTitle("Процессоры") }
                    items(chipResults, key = { "c" + it.name }) { c ->
                        ListItem(
                            headlineContent = { Text(c.name) },
                            supportingContent = { Text("${c.vendor} · ${c.nm} нм · ${c.cores} ядер") },
                            modifier = Modifier.clickable {
                                vm.recordSearch(q)
                                nav.openChip(c.name)
                            }
                        )
                    }
                }
                if (brandResults.isNotEmpty()) {
                    item { SectionTitle("Производители") }
                    items(brandResults, key = { "b" + it }) { b ->
                        ListItem(
                            headlineContent = { Text(b) },
                            supportingContent = { Text(BrandInfos[b]?.country ?: "Нет данных") },
                            modifier = Modifier.clickable {
                                vm.recordSearch(q)
                                nav.openBrand(b)
                            }
                        )
                    }
                }
                if (compareResults.isNotEmpty()) {
                    item { SectionTitle("Сохранённые сравнения") }
                    items(compareResults, key = { "s" + it.id }) { c ->
                        ListItem(
                            headlineContent = { Text(c.name) },
                            supportingContent = { Text("${c.deviceIds.size} устройств") },
                            modifier = Modifier.clickable {
                                vm.setCompare(c.deviceIds)
                                nav.navigate(Routes.COMPARE)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BrandsScreen(vm: MainViewModel, nav: NavHostController) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val brands = remember(devices) { devices.groupBy { it.brand }.toList().sortedByDescending { it.second.size } }
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Производители", nav)
        if (brands.isEmpty()) {
            EmptyState("Каталог пуст", "Пока нет устройств. Загрузите каталог в настройках.")
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(brands, key = { it.first }) { (brand, list) ->
                    ListItem(
                        headlineContent = { Text(brand, fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            Text("${BrandInfos[brand]?.country ?: "Страна: нет данных"} · устройств: ${list.size}")
                        },
                        modifier = Modifier.clickable { nav.openBrand(brand) }
                    )
                }
                item {
                    Text(
                        "В базе пока только перечисленные бренды. Остальных производителей можно добавить через импорт JSON в настройках.",
                        modifier = Modifier.padding(LocalPad.current),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun BrandScreen(vm: MainViewModel, nav: NavHostController, brand: String) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val user by vm.userData.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    val all = remember(devices, brand) { devices.filter { it.brand == brand }.sortedByDescending { it.year } }
    var series by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    val shown = all.filter { (series == null || it.series == series) && (year == null || it.year == year) }
    val info = BrandInfos[brand]

    Column(Modifier.fillMaxSize()) {
        BackTopBar(brand, nav)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(pad),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text(brand, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(info?.about ?: "Нет данных", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        Text("Страна: ${info?.country ?: "Нет данных"}")
                        Text("Сайт: ${info?.website ?: "Нет данных"}")
                        Text("Устройств в базе: ${all.size}")
                    }
                }
            }
            if (all.isEmpty()) {
                item { EmptyState("Нет устройств", "Для этого бренда в базе пока нет моделей.") }
            } else {
                item {
                  Column(Modifier.padding(horizontal = pad)) {
                    ChoiceRow(
                        "Серия",
                        listOf<Pair<String, String?>>("Все" to null) + all.map { it.series }.distinct().map { it to it },
                        series
                    ) { series = it }
                  }
                }
                item {
                  Column(Modifier.padding(horizontal = pad)) {
                    ChoiceRow(
                        "Год",
                        listOf<Pair<String, Int?>>("Все" to null) + all.map { it.year }.filter { it > 0 }.distinct().sortedDescending().map { it.toString() to it },
                        year
                    ) { year = it }
                  }
                }
                if (shown.isEmpty()) {
                    item { EmptyState("Ничего нет", "По выбранной серии и году устройств не найдено.") }
                }
                items(shown, key = { it.id }) { d -> DeviceRowVm(vm, nav, d, scoring, user, settings.compareIds) }
            }
        }
    }
}

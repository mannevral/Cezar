package com.devicebase.ui.screens

import com.devicebase.ui.ink.LocalInk
import com.devicebase.ui.AppLazyColumn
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
import androidx.compose.material3.FilterChip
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
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.PagingData
import kotlinx.coroutines.flow.flowOf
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
    val socs by vm.socs.collectAsStateWithLifecycle()
    val allBrands by vm.catalogBrands.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val saved by vm.savedComparisons.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var searchMode by rememberSaveable { mutableStateOf("Смартфоны") }
    val focus = remember { FocusRequester() }
    val pad = LocalPad.current
    LaunchedEffect(Unit) { focus.requestFocus() }

    val q = query.trim()
    val devicePageFlow = remember(q) { if (q.isEmpty()) flowOf(PagingData.empty<com.devicebase.domain.model.Device>()) else vm.pagedSearch(q) }
    val devResults = devicePageFlow.collectAsLazyPagingItems()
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
    val brandResults = remember(q, allBrands) {
        if (q.isEmpty()) emptyList()
        else {
            val n = SearchEngine.normalize(q)
            allBrands.filter {
                val b = SearchEngine.normalize(it)
                b.contains(n) || (n.length >= 4 && editDistance(b, n) <= 2)
            }
        }
    }
    val compareResults = remember(q, saved) {
        if (q.isEmpty()) emptyList() else saved.filter { it.name.contains(q, ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (LocalInk.current) InkTitle("Поиск")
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

        Row(
            Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = searchMode == "Производители", onClick = { searchMode = "Производители" }, label = { Text("Производители") })
            FilterChip(selected = searchMode == "Смартфоны", onClick = { searchMode = "Смартфоны" }, label = { Text("Смартфоны") })
        }
        if (q.isEmpty()) {
            AppLazyColumn(Modifier.fillMaxSize()) {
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
        } else if (
            (searchMode == "Смартфоны" && devResults.itemCount == 0 && chipResults.isEmpty() && compareResults.isEmpty() ||
             searchMode == "Производители" && brandResults.isEmpty()) &&
            devResults.loadState.refresh !is androidx.paging.LoadState.Loading
        ) {
            EmptyState("Ничего не найдено", "Проверьте написание или попробуйте другое слово.", icon = Icons.Filled.Search)
        } else {
            AppLazyColumn(Modifier.fillMaxSize()) {
                if (searchMode == "Смартфоны" && devResults.itemCount > 0) {
                    item { SectionTitle("Смартфоны · ${devResults.itemCount} загружено") }
                    items(
                        count = devResults.itemCount,
                        key = { index -> devResults.peek(index)?.id ?: "search-device-$index" }
                    ) { index ->
                        devResults[index]?.let { d ->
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
                    if (devResults.loadState.append is androidx.paging.LoadState.Loading) {
                        item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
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
                if (searchMode == "Производители" && brandResults.isNotEmpty()) {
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
    val brands by vm.homeBrands.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Производители", nav)
        if (brands.isEmpty()) {
            EmptyState("Каталог пуст", "Пока нет устройств. Загрузите каталог в настройках.")
        } else {
            AppLazyColumn(Modifier.fillMaxSize()) {
                items(brands, key = { it.brand }) { row ->
                    val brand = row.brand
                    ListItem(
                        headlineContent = { Text(brand, fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            Text("${BrandInfos[brand]?.country ?: "Страна: нет данных"} · устройств: ${row.count}")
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
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val user by vm.userData.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    var series by rememberSaveable { mutableStateOf<String?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    val seriesFlow = remember(brand) { vm.brandSeries(brand) }
    val seriesOptions by seriesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val yearsFlow = remember(brand) { vm.brandYears(brand) }
    val yearOptions by yearsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val countFlow = remember(brand) { vm.brandDeviceCount(brand) }
    val deviceCount by countFlow.collectAsStateWithLifecycle(initialValue = 0)
    val pageFlow = remember(brand, series, year) { vm.pagedBrand(brand, series, year) }
    val shown = pageFlow.collectAsLazyPagingItems()
    val info = BrandInfos[brand]

    Column(Modifier.fillMaxSize()) {
        BackTopBar(brand, nav)
        AppLazyColumn(Modifier.fillMaxSize()) {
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
                        Text("Устройств в базе: $deviceCount")
                    }
                }
            }
            if (deviceCount == 0) {
                item { EmptyState("Нет устройств", "Для этого бренда в базе пока нет моделей.") }
            } else {
                item {
                  Column(Modifier.padding(horizontal = pad)) {
                    ChoiceRow(
                        "Серия",
                        listOf<Pair<String, String?>>("Все" to null) + seriesOptions.map { it to it },
                        series
                    ) { series = it }
                  }
                }
                item {
                  Column(Modifier.padding(horizontal = pad)) {
                    ChoiceRow(
                        "Год",
                        listOf<Pair<String, Int?>>("Все" to null) + yearOptions.map { it.toString() to it },
                        year
                    ) { year = it }
                  }
                }
                if (shown.itemCount == 0 && shown.loadState.refresh !is androidx.paging.LoadState.Loading) {
                    item { EmptyState("Ничего нет", "По выбранной серии и году устройств не найдено.") }
                }
                items(
                    count = shown.itemCount,
                    key = { index -> shown.peek(index)?.id ?: "brand-device-$index" }
                ) { index -> shown[index]?.let { d -> DeviceRowVm(vm, nav, d, scoring, user, settings.compareIds) } }
                if (shown.loadState.append is androidx.paging.LoadState.Loading) {
                    item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
            }
        }
    }
}

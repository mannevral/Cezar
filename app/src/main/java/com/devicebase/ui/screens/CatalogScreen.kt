package com.devicebase.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.navigation.NavHostController
import com.devicebase.domain.model.CatalogFilter
import com.devicebase.domain.model.SortOption
import com.devicebase.presentation.LoadStatus
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.EmptyState
import com.devicebase.ui.ErrorState
import com.devicebase.ui.LocalPad
import com.devicebase.ui.SkeletonList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(vm: MainViewModel, nav: NavHostController) {
    val status by vm.status.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val list by vm.catalog.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val user by vm.userData.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val pad = LocalPad.current

    var showFilters by remember { mutableStateOf(false) }
    var showSort by remember { mutableStateOf(false) }
    val brands = remember(devices) { devices.map { it.brand }.distinct().sorted() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            value = filter.query,
            onValueChange = { vm.filter.value = filter.copy(query = it) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 8.dp),
            placeholder = { Text("Поиск в каталоге") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) {
                    IconButton(onClick = { vm.filter.value = filter.copy(query = "") }) { Icon(Icons.Filled.Close, "Очистить") }
                }
            },
            singleLine = true,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
        )
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(brands) { brand ->
                FilterChip(
                    selected = brand in filter.brands,
                    onClick = {
                        val b = if (brand in filter.brands) filter.brands - brand else filter.brands + brand
                        vm.filter.value = filter.copy(brands = b)
                    },
                    label = { Text(brand) }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Найдено: ${list.size}",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            Box {
                TextButton(onClick = { showSort = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, null)
                    Text("  ${sort.label}")
                }
                DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                    SortOption.values().forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = {
                                vm.sort.value = option
                                showSort = false
                            }
                        )
                    }
                }
            }
            OutlinedButton(onClick = { showFilters = true }) {
                Icon(Icons.Filled.Tune, null)
                val n = filter.activeCount()
                Text(if (n > 0) "  Фильтры ($n)" else "  Фильтры")
            }
        }

        when (val s = status) {
            is LoadStatus.Loading -> SkeletonList()
            is LoadStatus.Error -> ErrorState(s.message, onRetry = { vm.loadInitial() })
            is LoadStatus.Ready -> PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { vm.sync() },
                modifier = Modifier.fillMaxSize()
            ) {
                if (list.isEmpty()) {
                    EmptyState(
                        title = "Ничего не найдено",
                        text = "Попробуйте изменить запрос или ослабить фильтры.",
                        actionLabel = "Сбросить всё",
                        onAction = { vm.filter.value = CatalogFilter() }
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(list, key = { it.id }) { d ->
                            DeviceRowVm(vm, nav, d, scoring, user, settings.compareIds)
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    if (showFilters) {
        ModalBottomSheet(
            onDismissRequest = { showFilters = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            FilterSheet(
                filter = filter,
                count = list.size,
                onChange = { vm.filter.value = it },
                onClose = { showFilters = false }
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun FilterSheet(filter: CatalogFilter, count: Int, onChange: (CatalogFilter) -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Фильтры", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { onChange(CatalogFilter(query = filter.query)) }) { Text("Сбросить") }
        }
        ChoiceRow("Цена при выпуске, до", listOf("Любая" to null, "\$300" to 300, "\$500" to 500, "\$800" to 800, "\$1000" to 1000),
            filter.maxPriceUsd) { onChange(filter.copy(maxPriceUsd = it)) }
        ChoiceRow("Год выпуска, от", listOf("Любой" to null, "2022" to 2022, "2023" to 2023, "2024" to 2024, "2025" to 2025),
            filter.yearFrom) { onChange(filter.copy(yearFrom = it)) }
        ChoiceRow(
            "Диагональ",
            listOf("Любая" to "any", "Компактные (до 6,2″)" to "small", "Средние (6,2–6,7″)" to "mid", "Большие (6,7″+)" to "big"),
            when {
                filter.minInches == null && filter.maxInches == null -> "any"
                filter.maxInches == 6.2 -> "small"
                filter.minInches == 6.2 && filter.maxInches == 6.7 -> "mid"
                filter.minInches == 6.7 -> "big"
                else -> "any"
            }
        ) {
            onChange(
                when (it) {
                    "small" -> filter.copy(minInches = null, maxInches = 6.2)
                    "mid" -> filter.copy(minInches = 6.2, maxInches = 6.7)
                    "big" -> filter.copy(minInches = 6.7, maxInches = null)
                    else -> filter.copy(minInches = null, maxInches = null)
                }
            )
        }
        ChoiceRow("Разрешение", listOf("Любое" to null, "FHD+ и выше" to 2340, "QHD+" to 3000), filter.resolutionMinHeight) {
            onChange(filter.copy(resolutionMinHeight = it))
        }
        ChoiceRow("Частота обновления", listOf("Любая" to null, "90 Гц+" to 90, "120 Гц+" to 120, "144 Гц+" to 144), filter.minRefreshHz) {
            onChange(filter.copy(minRefreshHz = it))
        }
        ChoiceRow("Оперативная память", listOf("Любая" to null, "8 ГБ+" to 8, "12 ГБ+" to 12, "16 ГБ+" to 16), filter.minRamGb) {
            onChange(filter.copy(minRamGb = it))
        }
        ChoiceRow("Накопитель", listOf("Любой" to null, "256 ГБ+" to 256, "512 ГБ+" to 512, "1 ТБ" to 1024), filter.minStorageGb) {
            onChange(filter.copy(minStorageGb = it))
        }
        ChoiceRow("Аккумулятор", listOf("Любой" to null, "4500+" to 4500, "5000+" to 5000, "5500+" to 5500), filter.minBatteryMah) {
            onChange(filter.copy(minBatteryMah = it))
        }
        ChoiceRow("Проводная зарядка", listOf("Любая" to null, "30 Вт+" to 30, "65 Вт+" to 65, "100 Вт+" to 100), filter.minWiredW) {
            onChange(filter.copy(minWiredW = it))
        }
        ChoiceRow("Операционная система", listOf("Любая" to null, "Android" to "Android", "iOS" to "iOS"), filter.os) {
            onChange(filter.copy(os = it))
        }
        MultiChoiceRow("Производитель процессора", listOf("Qualcomm", "MediaTek", "Apple", "Samsung", "Google"), filter.socVendors) {
            onChange(filter.copy(socVendors = it))
        }
        MultiChoiceRow("Материал рамки", listOf("Алюминий", "Титан", "Металл", "Пластик"), filter.frames) {
            onChange(filter.copy(frames = it))
        }
        Spacer(Modifier.height(4.dp))
        SwitchRow("Только с 5G", filter.only5g) { onChange(filter.copy(only5g = it)) }
        SwitchRow("Есть защита IP", filter.onlyIp) { onChange(filter.copy(onlyIp = it)) }
        SwitchRow("Есть беспроводная зарядка", filter.onlyWireless) { onChange(filter.copy(onlyWireless = it)) }
        Spacer(Modifier.height(12.dp))
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Показать результаты ($count)") }
        Spacer(Modifier.height(24.dp))
    }
}

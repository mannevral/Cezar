package com.devicebase.ui.screens

import com.devicebase.ui.ink.InkTree
import com.devicebase.ui.ink.OnOil
import com.devicebase.ui.ink.LocalInk
import com.devicebase.ui.ink.inkHeader
import com.devicebase.ui.AppLazyColumn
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.navigation.NavHostController
import com.devicebase.domain.model.Soc
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.EmptyState
import com.devicebase.ui.LocalPad
import com.devicebase.ui.Routes
import com.devicebase.ui.SectionTitle
import com.devicebase.ui.ValueBar
import com.devicebase.ui.openChip
import com.devicebase.ui.openDevice

@Composable
fun ChipsScreen(vm: MainViewModel, nav: NavHostController) {
    val socs by vm.socs.collectAsStateWithLifecycle()
    val counts by vm.socDeviceCounts.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    var vendor by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(listOf<String>()) }

    val vendors = remember(socs) { socs.map { it.vendor }.distinct().sorted() }
    val list = remember(socs, vendor) { socs.filter { vendor == null || it.vendor == vendor }.sortedByDescending { it.classIndex } }
    val chosen = picked.mapNotNull { n -> socs.firstOrNull { it.name == n } }

    Column(Modifier.fillMaxSize()) {
        BackTopBar("Процессоры", nav)
        AppLazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = pad)) {
                    ChoiceRow("Производитель", listOf<Pair<String, String?>>("Все" to null) + vendors.map { it to it }, vendor) { vendor = it }
                    Text(
                        "Индекс класса — редакторская оценка поколения и класса чипа (0–100), а не результат бенчмарка. Отметьте 2–3 чипа, чтобы сравнить.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            if (chosen.size >= 2) {
                item { ChipCompareTable(chosen) }
            }
            if (list.isEmpty()) {
                item { EmptyState("Нет процессоров", "Для выбранного производителя в базе пока ничего нет.") }
            }
            items(list, key = { it.name }) { c ->
                val count = counts[c.name] ?: 0
                Row(
                    Modifier.fillMaxWidth().clickable { nav.openChip(c.name) }.padding(horizontal = pad, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = c.name in picked,
                        onCheckedChange = {
                            picked = if (c.name in picked) picked - c.name else (picked + c.name).takeLast(3)
                        }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${c.vendor}${if (c.nm > 0) " · ${c.nm} нм" else ""}${if (c.cores > 0) " · ${c.cores} ядер" else ""} · смартфонов в базе: $count",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ValueBar(c.classIndex / 100f, Modifier.padding(top = 4.dp))
                    }
                    Text(if (c.classIndex > 0) "  ${c.classIndex}" else "  —", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ChipCompareTable(chips: List<Soc>) {
    val pad = LocalPad.current
    Card(
        Modifier.fillMaxWidth().padding(pad),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Сравнение процессоров", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            val rows = listOf<Pair<String, (Soc) -> String>>(
                "Производитель" to { c: Soc -> c.vendor },
                "Год" to { c: Soc -> if (c.year > 0) c.year.toString() else "Нет данных" },
                "Техпроцесс" to { c: Soc -> if (c.nm > 0) "${c.nm} нм" else "Нет данных" },
                "Ядер" to { c: Soc -> if (c.cores > 0) c.cores.toString() else "Нет данных" },
                "CPU" to { c: Soc -> c.cpu },
                "GPU" to { c: Soc -> c.gpu },
                "Индекс класса" to { c: Soc -> c.classIndex.takeIf { it > 0 }?.toString() ?: "Нет данных" }
            )
            Row {
                Spacer(Modifier.width(96.dp))
                chips.forEach { Text(it.name, Modifier.weight(1f).padding(horizontal = 2.dp), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium) }
            }
            rows.forEach { (label, f) ->
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Row {
                    Text(label, Modifier.width(96.dp), style = MaterialTheme.typography.labelSmall)
                    chips.forEach { Text(f(it), Modifier.weight(1f).padding(horizontal = 2.dp), style = MaterialTheme.typography.bodySmall) }
                }
            }
            Text(
                "Энергоэффективность и бенчмарки не показаны: проверенных измерений в базе пока нет.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
fun ChipDetailScreen(vm: MainViewModel, nav: NavHostController, name: String) {
    val socs by vm.socs.collectAsStateWithLifecycle()
    val counts by vm.socDeviceCounts.collectAsStateWithLifecycle()
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val user by vm.userData.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    val chip = socs.firstOrNull { it.name == name }
    val phoneFlow = remember(name) { vm.pagedSocDevices(name) }
    val phones = phoneFlow.collectAsLazyPagingItems()

    Column(Modifier.fillMaxSize()) {
        BackTopBar(name, nav)
        if (chip == null) {
            EmptyState("Процессор не найден", "В базе нет сведений об этом чипе.")
        } else {
            AppLazyColumn(Modifier.fillMaxSize()) {
                item {
                    if (LocalInk.current) {
                        InkTree(chip.name) {
                            node { Text(if (chip.year > 0) "${chip.vendor} · ${chip.year}" else chip.vendor) }
                            node { Text(if (chip.nm > 0) "Техпроцесс: ${chip.nm} нм" else "Техпроцесс: нет данных") }
                            node { Text(if (chip.cores > 0) "Ядер CPU: ${chip.cores}" else "Ядер CPU: нет данных") }
                            chip.note?.let { node { Text(it) } }
                            node { Text("CPU: ${chip.cpu}") }
                            node { Text("GPU: ${chip.gpu}") }
                            node { Text(if (chip.classIndex > 0) "Индекс класса: ${chip.classIndex}/100" else "Индекс класса: нет данных") }
                            node { Text("NPU, модем, бенчмарки: Нет данных") }
                        }
                    } else Card(
                        Modifier.fillMaxWidth().padding(pad),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Column(Modifier.padding(20.dp)) {
                            Text(chip.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(if (chip.year > 0) "${chip.vendor} · ${chip.year}" else chip.vendor)
                            Spacer(Modifier.height(8.dp))
                            Text(if (chip.nm > 0) "Техпроцесс: ${chip.nm} нм" else "Техпроцесс: нет данных")
                            Text(if (chip.cores > 0) "Ядер CPU: ${chip.cores}" else "Ядер CPU: нет данных")
                            chip.note?.let { Text(it) }
                            Text("CPU: ${chip.cpu}")
                            Text("GPU: ${chip.gpu}")
                            Text(if (chip.classIndex > 0) "Индекс класса: ${chip.classIndex}/100" else "Индекс класса: нет данных")
                            Text("NPU, модем, бенчмарки: Нет данных", color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f))
                        }
                    }
                }
                item { SectionTitle("Смартфоны с этим процессором (${counts[name] ?: 0})") }
                if (phones.itemCount == 0 && phones.loadState.refresh !is androidx.paging.LoadState.Loading) item { EmptyState("Нет устройств", "В базе нет смартфонов с этим чипом.") }
                items(
                    count = phones.itemCount,
                    key = { index -> phones.peek(index)?.id ?: "chip-phone-$index" }
                ) { index -> phones[index]?.let { d -> DeviceRowVm(vm, nav, d, scoring, user, settings.compareIds) } }
                if (phones.loadState.append is androidx.paging.LoadState.Loading) {
                    item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(vm: MainViewModel, nav: NavHostController) {
    val user by vm.userData.collectAsStateWithLifecycle()
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val saved by vm.savedComparisons.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    var tab by remember { mutableStateOf(0) }
    val tabs = listOf("Избранное", "Хочу купить", "Мои", "История", "Сравнения")

    val deviceIds = remember(tab, user) {
        when (tab) {
            0 -> user.values.filter { it.favorite }.map { it.deviceId }
            1 -> user.values.filter { it.wishlist }.map { it.deviceId }
            2 -> user.values.filter { it.owned }.map { it.deviceId }
            3 -> user.values.filter { it.lastViewed != null }.sortedByDescending { it.lastViewed }.map { it.deviceId }
            else -> emptyList()
        }
    }
    val deviceFlow = remember(deviceIds) { vm.devicesByIds(deviceIds) }
    val deviceList by deviceFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val historyIds = remember(user) { user.values.filter { it.lastViewed != null }.map { it.deviceId } }
    val savedIds = remember(saved) { saved.flatMap { it.deviceIds }.distinct() }
    val savedDeviceFlow = remember(savedIds) { vm.devicesByIds(savedIds) }
    val savedDevices by savedDeviceFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OnOil {
            Row(Modifier.fillMaxWidth().inkHeader(underStatusBar = true).padding(start = pad, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Моё", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (!LocalInk.current) IconButton(onClick = { nav.navigate(Routes.SETTINGS) }) { Icon(Icons.Filled.Settings, "Настройки") }
                else Spacer(Modifier.height(48.dp))
            }
        }
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = pad) {
            tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        AppLazyColumn(Modifier.fillMaxSize()) {
            if (tab == 4) {
                if (saved.isEmpty()) {
                    item {
                        EmptyState(
                            "Нет сохранённых сравнений", "Откройте вкладку «Сравнение», выберите устройства и нажмите значок сохранения.",
                            icon = Icons.Filled.Compare
                        )
                    }
                }
                items(saved, key = { it.id }) { c ->
                    ListItem(
                        headlineContent = { Text(c.name) },
                        supportingContent = {
                            Text(c.deviceIds.mapNotNull { id -> savedDevices.firstOrNull { it.id == id }?.fullName }.joinToString(" vs "))
                        },
                        trailingContent = { IconButton(onClick = { vm.deleteComparison(c.id) }) { Icon(Icons.Filled.Delete, "Удалить") } },
                        modifier = Modifier.clickable {
                            vm.setCompare(c.deviceIds)
                            nav.navigate(Routes.COMPARE)
                        }
                    )
                }
            } else {
                if (tab == 3 && historyIds.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = pad), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { vm.clearHistory() }) { Text("Очистить историю") }
                        }
                    }
                }
                if (deviceList.isEmpty()) {
                    item {
                        when (tab) {
                            0 -> EmptyState("Избранное пусто", "Нажмите сердечко на карточке смартфона, чтобы сохранить его здесь.", icon = Icons.Filled.Favorite)
                            1 -> EmptyState("Список желаний пуст", "На странице смартфона нажмите «Хочу», чтобы добавить устройство.", icon = Icons.Filled.Bookmark)
                            2 -> EmptyState("Пока нет ваших устройств", "Отметьте на странице смартфона «У меня есть это устройство».", icon = Icons.Filled.PhoneAndroid)
                            else -> EmptyState("История пуста", "Здесь появятся смартфоны, которые вы открывали.", icon = Icons.Filled.History)
                        }
                    }
                }
                items(deviceList, key = { it.id }) { d -> DeviceRowVm(vm, nav, d, scoring, user, settings.compareIds) }
            }
        }
    }
}

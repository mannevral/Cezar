package com.devicebase.ui.screens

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.devicebase.ui.Brand
import com.devicebase.ui.BrandMark
import com.devicebase.ui.openTelegram
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.DeviceStatus
import com.devicebase.domain.usecase.RatingKind
import com.devicebase.presentation.LoadStatus
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.ErrorState
import com.devicebase.ui.LocalPad
import com.devicebase.ui.MiniTile
import com.devicebase.ui.Routes
import com.devicebase.ui.SectionTitle
import com.devicebase.ui.SkeletonList
import com.devicebase.ui.openBrand
import com.devicebase.ui.openDevice
import com.devicebase.ui.openTop

/** Готовые сравнения: подборка редакции, а не статистика пользователей. */
private val curated = listOf(
    "Флагманы 2025" to listOf("apple-iphone-16-pro", "samsung-galaxy-s25-ultra", "google-pixel-9-pro"),
    "Компактные флагманы" to listOf("samsung-galaxy-s25", "apple-iphone-16", "google-pixel-9"),
    "Средний класс" to listOf("samsung-galaxy-a55-5g", "google-pixel-8a", "nothing-phone-2a"),
    "Китайские флагманы" to listOf("xiaomi-14-ultra", "oneplus-13", "poco-f6-pro")
)

@Composable
fun HomeScreen(vm: MainViewModel, nav: NavHostController) {
    val status by vm.status.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val scoring by vm.scoring.collectAsStateWithLifecycle()
    val user by vm.userData.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = pad, end = 4.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrandMark(size = 40.dp, textSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    Brand.APP_NAME,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { openTelegram(context) }
                )
            }
            IconButton(onClick = { nav.navigate(Routes.SETTINGS) }) { Icon(Icons.Filled.Settings, "Настройки") }
        }

        when (val s = status) {
            is LoadStatus.Loading -> SkeletonList()
            is LoadStatus.Error -> ErrorState(s.message, onRetry = { vm.loadInitial() })
            is LoadStatus.Ready -> {
                val best = rememberAsync(emptyList<Device>(), devices, scoring) { devices.sortedByDescending { scoring.overall(it) }.take(10) }
                val newest = rememberAsync(emptyList<Device>(), devices) { devices.sortedByDescending { it.year }.take(10) }
                val announced = rememberAsync(emptyList<Device>(), devices) { devices.filter { it.status == DeviceStatus.ANNOUNCED } }
                val brands = rememberAsync(emptyList<Pair<String, Int>>(), devices) { devices.groupingBy { it.brand }.eachCount().toList().sortedByDescending { it.second } }
                val recent = remember(devices, user) {
                    devices.filter { user[it.id]?.lastViewed != null }
                        .sortedByDescending { user[it.id]?.lastViewed }.take(10)
                }
                val recommendations = rememberAsync(emptyList<Device>(), devices, user, scoring) { recommend(devices, user.filterValues { it.favorite }.keys) }

                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Card(
                            onClick = { nav.navigate(Routes.SEARCH) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 8.dp),
                            shape = RoundedCornerShape(28.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "  Модель, бренд, процессор…",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                    item {
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                AssistChip(
                                    onClick = { nav.navigate(Routes.FINDER) },
                                    label = { Text("Подобрать смартфон") },
                                    leadingIcon = { Icon(Icons.Filled.Tune, null) }
                                )
                            }
                            item {
                                AssistChip(
                                    onClick = { nav.navigate(Routes.CHIPS) },
                                    label = { Text("Процессоры") },
                                    leadingIcon = { Icon(Icons.Filled.Memory, null) }
                                )
                            }
                            item {
                                AssistChip(
                                    onClick = { nav.navigate(Routes.BRANDS) },
                                    label = { Text("Производители") },
                                    leadingIcon = { Icon(Icons.Filled.Apps, null) }
                                )
                            }
                        }
                    }

                    if (recent.isNotEmpty()) {
                        item { SectionTitle("Недавно просмотренные") }
                        item { TileRow(recent, nav) { it.year.takeIf { year -> year > 0 }?.toString() ?: "Год неизвестен" } }
                    }
                    item { SectionTitle("Лучшие по общему баллу", action = "Все") { openRating(vm, nav, RatingKind.OVERALL, 0) } }
                    item { TileRow(best, nav) { "${scoring.overall(it).toInt()} из 100" } }

                    item { SectionTitle("Новинки рынка", action = "Каталог") { nav.openTop(Routes.CATALOG) } }
                    item { TileRow(newest, nav) { "${it.year.takeIf { year -> year > 0 }?.toString() ?: "Год неизвестен"} · ${it.launchPriceUsd?.let { p -> "\$$p" } ?: "—"}" } }

                    if (announced.isNotEmpty()) {
                        item { SectionTitle("Ожидаемые устройства") }
                        item { TileRow(announced, nav) { "Анонсирован" } }
                    }

                    item { SectionTitle("Лучшие смартфоны по категориям") }
                    item {
                        val categories = listOf(
                            Triple("Лучшие камеры", RatingKind.CAMERA, 0),
                            Triple("Лучшая автономность", RatingKind.BATTERY, 0),
                            Triple("Игровые", RatingKind.GAMING, 0),
                            Triple("Компактные", RatingKind.COMPACT, 0),
                            Triple("Бюджетные", RatingKind.OVERALL, 1),
                            Triple("Флагманы", RatingKind.OVERALL, 3),
                            Triple("Цена / характеристики", RatingKind.VALUE, 0)
                        )
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(categories) { (title, kind, band) ->
                                Card(
                                    onClick = { openRating(vm, nav, kind, band) },
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                                ) {
                                    Box(Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
                                        Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    }
                                }
                            }
                        }
                    }

                    if (recommendations.isNotEmpty()) {
                        item { SectionTitle("Рекомендации по вашему избранному") }
                        item { TileRow(recommendations, nav) { it.series } }
                    }

                    val ready = curated.map { (title, ids) -> title to ids.filter { id -> devices.any { it.id == id } } }
                        .filter { it.second.size >= 2 }
                    if (ready.isNotEmpty()) {
                        item { SectionTitle("Готовые сравнения") }
                        items(ready) { (title, ids) ->
                            Card(
                                onClick = {
                                    vm.setCompare(ids)
                                    nav.openTop(Routes.COMPARE)
                                },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(title, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        ids.mapNotNull { id -> devices.firstOrNull { it.id == id }?.fullName }.joinToString("  vs  "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item { SectionTitle("Производители", action = "Все") { nav.navigate(Routes.BRANDS) } }
                    item {
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(brands) { (brand, count) ->
                                AssistChip(onClick = { nav.openBrand(brand) }, label = { Text("$brand · $count") })
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TileRow(list: List<Device>, nav: NavHostController, subtitle: (Device) -> String) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = LocalPad.current),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(list, key = { it.id }) { d ->
            MiniTile(d, subtitle(d), onClick = { nav.openDevice(d.id) })
        }
    }
}

private fun openRating(vm: MainViewModel, nav: NavHostController, kind: RatingKind, band: Int) {
    vm.ratingKind.value = kind
    vm.ratingBand.value = band
    nav.openTop(Routes.RATINGS)
}

/** Подбирает устройства, похожие на избранные: тот же бренд или серия, ближайшие по году. */
fun recommend(devices: List<Device>, favoriteIds: Set<String>): List<Device> {
    val favs = devices.filter { it.id in favoriteIds }
    if (favs.isEmpty()) return emptyList()
    val brands = favs.map { it.brand }.toSet()
    val series = favs.map { it.series }.toSet()
    return devices.filter { it.id !in favoriteIds }
        .map { d ->
            val s = (if (d.series in series) 2 else 0) + (if (d.brand in brands) 1 else 0)
            d to s
        }
        .filter { it.second > 0 }
        .sortedWith(compareByDescending<Pair<Device, Int>> { it.second }.thenByDescending { it.first.year })
        .map { it.first }
        .take(10)
}

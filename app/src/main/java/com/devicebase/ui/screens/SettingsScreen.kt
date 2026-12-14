package com.devicebase.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.devicebase.data.settings.ThemeMode
import com.devicebase.data.settings.CameraCriterion
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.Accents
import com.devicebase.ui.Brand
import com.devicebase.ui.LocalPad
import com.devicebase.ui.Routes
import com.devicebase.ui.openTelegram
import kotlin.math.roundToInt

@Composable
private fun Group(title: String) {
    Text(
        title, Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold
    )
}

@Composable
private fun SwitchItem(title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) }
    )
}

@Composable
private fun CameraCriterionControl(
    title: String,
    criterion: CameraCriterion,
    onChange: (CameraCriterion) -> Unit,
    onCommit: (CameraCriterion) -> Unit
) {
    var latestWeight by remember(criterion) { mutableStateOf(criterion.weight) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.Medium)
            Text("вес ${criterion.weight}", style = MaterialTheme.typography.labelMedium)
            Switch(
                checked = criterion.enabled,
                onCheckedChange = {
                    val updated = criterion.copy(enabled = it)
                    onChange(updated)
                    onCommit(updated)
                }
            )
        }
        Slider(
            value = latestWeight.toFloat(),
            onValueChange = {
                latestWeight = it.roundToInt()
                onChange(criterion.copy(weight = latestWeight))
            },
            onValueChangeFinished = { onCommit(criterion.copy(weight = latestWeight)) },
            valueRange = 0f..100f,
            enabled = criterion.enabled
        )
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel, nav: NavHostController) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val deviceCount by vm.catalogDeviceCount.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var showLicenses by remember { mutableStateOf(false) }
    var urlText by remember(s.remoteUrl) { mutableStateOf(s.remoteUrl) }
    var cameraCriteria by remember(s.cameraCriteria) { mutableStateOf(s.cameraCriteria) }

    val importCatalog = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCatalog(uri)
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }

    Column(Modifier.fillMaxSize()) {
        BackTopBar("Настройки", nav)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Group("Внешний вид")
            Column(Modifier.padding(horizontal = pad)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.values().forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = s.theme == mode,
                            onClick = { vm.setTheme(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.values().size),
                            label = { Text(mode.label) }
                        )
                    }
                }
            }
            val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            SwitchItem(
                "Динамические цвета (Material You)",
                if (dynamicSupported) "Цвета берутся из обоев" else "Нужен Android 12 или новее",
                checked = s.dynamicColor && dynamicSupported, enabled = dynamicSupported
            ) { vm.setDynamicColor(it) }
            ListItem(
                headlineContent = { Text("Акцентный цвет") },
                supportingContent = {
                    Column {
                        if (s.dynamicColor && dynamicSupported) Text("Применяется, когда динамические цвета выключены")
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Accents.forEachIndexed { i, (name, color) ->
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape).background(color).clickable { vm.setAccent(i) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (s.accentIndex == i) Icon(Icons.Filled.Check, name, tint = androidx.compose.ui.graphics.Color.White)
                                }
                            }
                        }
                    }
                }
            )
            SwitchItem("Компактный интерфейс", "Меньше отступов", s.compact) { vm.setCompact(it) }
            SwitchItem("Анимации интерфейса", "Переходы и раскрытие блоков", s.animations) { vm.setAnimations(it) }
            SwitchItem("Лёгкий режим", "Отключает переходы и уменьшает отступы интерфейса на слабых устройствах", s.lightMode) { vm.setLightMode(it) }

            Group("Единицы измерения")
            SwitchItem("Имперские единицы", "Дюймы и унции вместо миллиметров и граммов", s.imperial) { vm.setImperial(it) }

            Group("Критерии рейтинга камер")
            Text(
                "Учитываются только доступные независимые тесты. Если данных по критерию нет, его вес не влияет на итог. Изменения веса сохраняются после отпускания ползунка.",
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CameraCriterionControl(
                "Фото", cameraCriteria.photo,
                onChange = { cameraCriteria = cameraCriteria.copy(photo = it) },
                onCommit = { vm.setCameraCriteria(cameraCriteria.copy(photo = it)) }
            )
            CameraCriterionControl(
                "Видео", cameraCriteria.video,
                onChange = { cameraCriteria = cameraCriteria.copy(video = it) },
                onCommit = { vm.setCameraCriteria(cameraCriteria.copy(video = it)) }
            )
            CameraCriterionControl(
                "Зум", cameraCriteria.zoom,
                onChange = { cameraCriteria = cameraCriteria.copy(zoom = it) },
                onCommit = { vm.setCameraCriteria(cameraCriteria.copy(zoom = it)) }
            )
            CameraCriterionControl(
                "Ночная съёмка", cameraCriteria.night,
                onChange = { cameraCriteria = cameraCriteria.copy(night = it) },
                onCommit = { vm.setCameraCriteria(cameraCriteria.copy(night = it)) }
            )
            CameraCriterionControl(
                "Универсальность модулей", cameraCriteria.versatility,
                onChange = { cameraCriteria = cameraCriteria.copy(versatility = it) },
                onCommit = { vm.setCameraCriteria(cameraCriteria.copy(versatility = it)) }
            )

            Group("Данные каталога")
            ListItem(
                headlineContent = { Text("Устройств в базе: ${deviceCount}") },
                supportingContent = { Text("Встроенный каталог работает без интернета. Данные могут содержать неточности — сверяйтесь с сайтами производителей.") }
            )
            ListItem(
                headlineContent = { Text("Последнее обновление с сервера") },
                supportingContent = {
                    Text(
                        if (s.lastSync == 0L) "ещё не обновлялось"
                        else java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(s.lastSync))
                    )
                }
            )
            Column(Modifier.padding(horizontal = pad)) {
                OutlinedTextField(
                    value = urlText, onValueChange = { urlText = it },
                    label = { Text("Адрес JSON-каталога (необязательно)") },
                    placeholder = { Text("https://example.com/catalog.json") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.setRemoteUrl(urlText) }) { Text("Сохранить адрес") }
                    Button(onClick = {
                        vm.setRemoteUrl(urlText)
                        vm.sync()
                    }) { Text("Обновить сейчас") }
                }
            }
            SwitchItem("Автоматическая синхронизация", "При запуске и раз в 12 часов в фоне, если задан адрес каталога", s.autoSync) { vm.setAutoSync(it) }
            ListItem(
                headlineContent = { Text("Импорт каталога из JSON") },
                supportingContent = { Text("Формат такой же, как у файла assets/catalog.json") },
                modifier = Modifier.clickable { importCatalog.launch(arrayOf("*/*")) }
            )

            Group("Ваши данные")
            ListItem(
                headlineContent = { Text("Резервная копия: сохранить в файл") },
                supportingContent = { Text("Избранное, заметки, списки и сохранённые сравнения") },
                modifier = Modifier.clickable { exportBackup.launch("devicebase-backup.json") }
            )
            ListItem(
                headlineContent = { Text("Резервная копия: восстановить из файла") },
                modifier = Modifier.clickable { importBackup.launch(arrayOf("*/*")) }
            )
            ListItem(
                headlineContent = { Text("Очистить историю просмотров и поиска") },
                modifier = Modifier.clickable { vm.clearHistory() }
            )

            Group("О приложении")
            ListItem(
                headlineContent = { Text(Brand.APP_NAME) },
                supportingContent = { Text("Версия ${Brand.VERSION} · разработчик ${Brand.DEVELOPER}") },
                modifier = Modifier.clickable { nav.navigate(Routes.ABOUT) }
            )
            ListItem(
                headlineContent = { Text("Telegram-канал ${Brand.DEVELOPER}") },
                supportingContent = { Text("t.me/${Brand.TELEGRAM_HANDLE}") },
                modifier = Modifier.clickable { openTelegram(context) }
            )
            ListItem(
                headlineContent = { Text("Лицензии") },
                modifier = Modifier.clickable { showLicenses = true }
            )
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            confirmButton = { TextButton(onClick = { showLicenses = false }) { Text("Закрыть") } },
            title = { Text("Лицензии") },
            text = {
                Text(
                    "Приложение использует открытые библиотеки под лицензией Apache 2.0:\n\n" +
                        "• AndroidX (Compose, Material 3, Navigation, Room, DataStore, Lifecycle)\n" +
                        "• Kotlin и kotlinx.coroutines\n" +
                        "• kotlinx.serialization\n\n" +
                        "Названия брендов принадлежат их владельцам. CezarDevices не связан с производителями."
                )
            }
        )
    }
}

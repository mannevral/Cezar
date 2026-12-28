package com.devicebase.ui.screens

import com.devicebase.ui.ink.InkTree
import com.devicebase.ui.ink.InkTreeScope
import com.devicebase.ui.ink.LocalInk
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.IconButton
import com.devicebase.data.settings.UiStyle
import com.devicebase.ui.rememberIsWatch
import com.devicebase.ui.appVerticalScroll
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.devicebase.data.settings.ThemeMode
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.Accents
import com.devicebase.ui.Brand
import com.devicebase.ui.LocalPad
import com.devicebase.ui.Routes
import com.devicebase.ui.openTelegram

private const val MARGYT_URL = "https://git.narez.xyz/narezany/MargyT"

/** Группа настроек: в ink machine — дерево из капель, в material — обычный список. */
@Composable
private fun SettingsGroup(title: String, content: InkTreeScope.() -> Unit) {
    if (LocalInk.current) {
        InkTree(title, content = content)
    } else {
        Group(title)
        InkTreeScope().apply(content).nodes.forEach { it() }
    }
}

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
fun SettingsScreen(vm: MainViewModel, nav: NavHostController) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val deviceCount by vm.catalogDeviceCount.collectAsStateWithLifecycle()
    val pad = LocalPad.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var showLicenses by remember { mutableStateOf(false) }
    var urlText by remember(s.remoteUrl) { mutableStateOf(s.remoteUrl) }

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
        Column(Modifier.fillMaxSize().appVerticalScroll()) {
            val watch = rememberIsWatch()
            val ink = s.uiStyle == UiStyle.INK && !watch
            if (!watch) {
            SettingsGroup("Интерфейс") {
                node {
                    Column(Modifier.padding(horizontal = if (ink) 8.dp else pad)) {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            UiStyle.values().forEachIndexed { i, style ->
                                SegmentedButton(
                                    selected = s.uiStyle == style,
                                    onClick = { vm.setUiStyle(style) },
                                    shape = SegmentedButtonDefaults.itemShape(i, UiStyle.values().size),
                                    icon = {},
                                    label = { Text(style.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                    }
                }
                node {
                    ListItem(
                        headlineContent = {
                            Text(
                                "Дизайн «ink machine» придуман и разработан Нарезанным в тик-ток моде «margyT».",
                                fontStyle = FontStyle.Italic,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        trailingContent = {
                            IconButton(onClick = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MARGYT_URL))) }
                            }) { Icon(Icons.Filled.Code, "Исходники MargyT") }
                        }
                    )
                }
                if (ink) node {
                    SwitchItem("Цветная нефть", "Радужный ободок у меню и лавандовая палитра. Выключено — всё чёрное.", s.inkColorful) { vm.setInkColorful(it) }
                }
            }
            }
            SettingsGroup("Внешний вид") {
                node {
                Column(Modifier.padding(horizontal = if (ink) 8.dp else pad)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ThemeMode.values().forEachIndexed { i, mode ->
                            SegmentedButton(
                                selected = s.theme == mode,
                                onClick = { vm.setTheme(mode) },
                                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.values().size),
                                icon = {},
                                label = { Text(mode.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
                }
            val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            if (!ink) {
                node {
                SwitchItem(
                    "Динамические цвета (Material You)",
                    if (dynamicSupported) "Цвета берутся из обоев" else "Нужен Android 12 или новее",
                    checked = s.dynamicColor && dynamicSupported, enabled = dynamicSupported
                ) { vm.setDynamicColor(it) }
                }
                node {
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
                }
            }
            }
            SettingsGroup("Поведение") {
                node {
                SwitchItem("Компактный интерфейс", "Меньше отступов", s.compact) { vm.setCompact(it) }
                }
                node {
                SwitchItem("Анимации интерфейса", "Переходы и раскрытие блоков", s.animations) { vm.setAnimations(it) }
                }
                node {
                SwitchItem("Лёгкий режим", "Отключает переходы и уменьшает отступы интерфейса на слабых устройствах", s.lightMode) { vm.setLightMode(it) }
                }
            }
            SettingsGroup("Единицы измерения") {
                node {
                SwitchItem("Имперские единицы", "Дюймы и унции вместо миллиметров и граммов", s.imperial) { vm.setImperial(it) }
                }
            }
            SettingsGroup("Данные каталога") {
                node {
                ListItem(
                    headlineContent = { Text("Устройств в базе: ${deviceCount}") },
                    supportingContent = { Text("Встроенный каталог работает без интернета. Данные могут содержать неточности — сверяйтесь с сайтами производителей.") }
                )
                }
                node {
                ListItem(
                    headlineContent = { Text("Последнее обновление с сервера") },
                    supportingContent = {
                        Text(
                            if (s.lastSync == 0L) "ещё не обновлялось"
                            else java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(s.lastSync))
                        )
                    }
                )
                }
                node {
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
                }
                node {
                if (!watch) SwitchItem("Автоматическая синхронизация", "При запуске и раз в 12 часов в фоне, если задан адрес каталога", s.autoSync) { vm.setAutoSync(it) }
                }
                node {
                ListItem(
                    headlineContent = { Text("Импорт каталога из JSON") },
                    supportingContent = { Text("Формат такой же, как у файла assets/catalog.json") },
                    modifier = Modifier.clickable { importCatalog.launch(arrayOf("*/*")) }
                )
                }
            }
            SettingsGroup("Ваши данные") {
                node {
                ListItem(
                    headlineContent = { Text("Резервная копия: сохранить в файл") },
                    supportingContent = { Text("Избранное, заметки, списки и сохранённые сравнения") },
                    modifier = Modifier.clickable { exportBackup.launch("devicebase-backup.json") }
                )
                }
                node {
                ListItem(
                    headlineContent = { Text("Резервная копия: восстановить из файла") },
                    modifier = Modifier.clickable { importBackup.launch(arrayOf("*/*")) }
                )
                }
                node {
                ListItem(
                    headlineContent = { Text("Очистить историю просмотров и поиска") },
                    modifier = Modifier.clickable { vm.clearHistory() }
                )
                }
            }
            SettingsGroup("О приложении") {
                node {
                ListItem(
                    headlineContent = { Text(Brand.APP_NAME) },
                    supportingContent = { Text("Версия ${Brand.VERSION} · разработчик ${Brand.DEVELOPER}") },
                    modifier = Modifier.clickable { nav.navigate(Routes.ABOUT) }
                )
                }
                node {
                ListItem(
                    headlineContent = { Text("Telegram-канал ${Brand.DEVELOPER}") },
                    supportingContent = { Text("t.me/${Brand.TELEGRAM_HANDLE}") },
                    modifier = Modifier.clickable { openTelegram(context) }
                )
                }
                node {
                ListItem(
                    headlineContent = { Text("Лицензии") },
                    modifier = Modifier.clickable { showLicenses = true }
                )
                }
            }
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

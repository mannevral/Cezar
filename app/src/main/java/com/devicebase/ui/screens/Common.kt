package com.devicebase.ui.screens

import com.devicebase.ui.ink.OnOil
import com.devicebase.ui.ink.LocalInkPalette
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import com.devicebase.ui.ink.LocalInk
import com.devicebase.ui.ink.inkHeader
import com.devicebase.ui.rememberIsWatch
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.UserData
import com.devicebase.domain.usecase.Scoring
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.DeviceRow
import com.devicebase.ui.LocalPad
import com.devicebase.ui.openDevice

@Composable
fun DeviceRowVm(
    vm: MainViewModel,
    nav: NavHostController,
    d: Device,
    scoring: Scoring,
    user: Map<String, UserData>,
    compareIds: List<String>
) {
    DeviceRow(
        d = d,
        scoring = scoring,
        favorite = user[d.id]?.favorite == true,
        inCompare = d.id in compareIds,
        onClick = { nav.openDevice(d.id) },
        onFavorite = { vm.toggleFavorite(d.id) },
        onCompare = { vm.toggleCompare(d.id) }
    )
}

/** Строка выбора одного значения. null означает «Любой». */
@Composable
fun <T> ChoiceRow(
    label: String,
    options: List<Pair<String, T?>>,
    selected: T?,
    onSelect: (T?) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (title, value) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text(title) }
                )
            }
        }
    }
}

/** Строка множественного выбора. */
@Composable
fun MultiChoiceRow(
    label: String,
    options: List<String>,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option in selected,
                    onClick = { onChange(if (option in selected) selected - option else selected + option) },
                    label = { Text(option) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, nav: NavHostController, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    if (rememberIsWatch()) {
        // Круглый экран: заголовок по центру, кнопки под ним, чтобы не уезжали за край.
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 48.dp))
            Row {
                IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                actions()
            }
        }
    } else Box(Modifier.inkHeader(underStatusBar = false)) {
        TopAppBar(
            title = { Text(title, maxLines = 1) },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            },
            actions = { OnOil { actions() } },
            colors = if (LocalInk.current) LocalInkPalette.current.let {
                TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent, titleContentColor = it.onOil,
                    navigationIconContentColor = it.onOil, actionIconContentColor = it.onOil
                )
            } else TopAppBarDefaults.topAppBarColors()
        )
    }
}

/** Заголовок раздела в нефтяной шапке (под строкой состояния). */
@Composable
fun InkTitle(title: String) {
    Box(Modifier.fillMaxWidth().inkHeader(underStatusBar = true)) {
        Text(
            title, Modifier.padding(horizontal = LocalPad.current, vertical = 10.dp),
            color = LocalInkPalette.current.onOil,
            style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
        )
    }
}

@Composable
fun screenPad() = LocalPad.current


/** Выбор производителей из длинного списка: поиск + несколько подсказок вместо огромной полосы чипов. */
@Composable
fun BrandPicker(label: String, options: List<String>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    var query by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val shown = androidx.compose.runtime.remember(options, query, selected) {
        val q = query.trim()
        (if (q.isEmpty()) options else options.filter { it.contains(q, ignoreCase = true) })
            .filter { it !in selected }.take(15)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (selected.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                selected.sorted().forEach { b ->
                    FilterChip(
                        selected = true,
                        onClick = { onChange(selected - b) },
                        label = { Text(b) },
                        trailingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Close, "Убрать", Modifier.size(16.dp)) }
                    )
                }
            }
        }
        androidx.compose.material3.OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Найти производителя") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            shown.forEach { b -> FilterChip(selected = false, onClick = { onChange(selected + b) }, label = { Text(b) }) }
        }
    }
}


/**
 * Считает тяжёлое значение (сортировки по тысячам устройств) в фоновом потоке, чтобы интерфейс не подвисал.
 * Пока считается, показывается initial; при смене любого из keys расчёт запускается заново.
 */
@androidx.compose.runtime.Composable
fun <T> rememberAsync(initial: T, vararg keys: Any?, calc: () -> T): T {
    val state = androidx.compose.runtime.produceState(initial, *keys) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { calc() }
    }
    return state.value
}

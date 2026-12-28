package com.devicebase.ui.screens

import com.devicebase.ui.ink.InkTree
import com.devicebase.ui.ink.LocalInk
import com.devicebase.ui.appVerticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.devicebase.ui.Brand
import com.devicebase.ui.BrandMark
import com.devicebase.ui.LocalPad
import com.devicebase.ui.openTelegram

@Composable
fun AboutScreen(nav: NavHostController) {
    val context = LocalContext.current
    val pad = LocalPad.current
    Column(Modifier.fillMaxSize()) {
        BackTopBar("О приложении", nav)
        Column(
            Modifier.fillMaxSize().appVerticalScroll().padding(pad),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))
            BrandMark(size = 88.dp, textSize = 48.sp)
            Spacer(Modifier.height(16.dp))
            Text(Brand.APP_NAME, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Версия ${Brand.VERSION}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(
                "Энциклопедия смартфонов: каталог, сравнение, рейтинги и подбор устройства.",
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = { openTelegram(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("Telegram-канал ${Brand.DEVELOPER}")
            }
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Section("Разработчик", "${Brand.DEVELOPER} — автор и владелец проекта. Новости и обратная связь: t.me/${Brand.TELEGRAM_HANDLE}.")
                Section(
                    "Откуда данные",
                    "Базовый каталог составлен вручную по публичным спецификациям производителей. " +
                        "У каждого устройства указаны источник и дата обновления. Приложение работает без интернета " +
                        "и показывает последние сохранённые данные. Дополнительные данные можно подключить через импорт JSON или адрес каталога в настройках."
                )
                Section(
                    "Как считаются оценки",
                    "Оценки считаются по заявленным характеристикам по открытой формуле. Это не лабораторные измерения и не пользовательские отзывы. " +
                        "Разбор оценки есть на странице каждого устройства."
                )
                Section(
                    "Права",
                    "Названия брендов и моделей принадлежат их владельцам. ${Brand.APP_NAME} не связан с производителями устройств."
                )
            }
            Spacer(Modifier.height(24.dp))
            Text("Часть данных: TechAPI (github.com/GetTechAPI/TechAPI), лицензия CC-BY-SA 4.0. Цены: Kimovil. Характеристики и бенчмарки: NanoReview.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text("© ${Brand.DEVELOPER}", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Section(title: String, text: String) {
    if (LocalInk.current) {
        InkTree(title) { node { Text(text, style = MaterialTheme.typography.bodyMedium) } }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

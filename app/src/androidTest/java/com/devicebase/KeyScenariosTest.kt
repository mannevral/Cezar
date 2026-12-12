package com.devicebase

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import org.junit.Rule
import org.junit.Test

/** Запускается на устройстве или эмуляторе: ./gradlew connectedDebugAndroidTest */
class KeyScenariosTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeScreenShowsSearchAndNavigation() {
        rule.waitUntilAtLeastOneExists(hasText("ČEZAR Devices"), 10_000)
        rule.onNodeWithText("Модель, бренд, процессор…", substring = true).assertExists()
        rule.onNodeWithText("Каталог").assertExists()
    }

    @Test
    fun catalogSearchFindsDevice() {
        rule.waitUntilAtLeastOneExists(hasText("Каталог"), 10_000)
        rule.onNodeWithText("Каталог").performClick()
        rule.onNodeWithText("Поиск в каталоге").performTextInput("Pixel 9")
        rule.waitUntilAtLeastOneExists(hasText("Pixel 9", substring = true), 5_000)
    }

    @Test
    fun emptyCompareExplainsWhatToDo() {
        rule.waitUntilAtLeastOneExists(hasText("Сравнение"), 10_000)
        rule.onNodeWithText("Сравнение").performClick()
        rule.onNodeWithText("Сравнение пусто").assertExists()
    }

    @Test
    fun settingsOpensFromHome() {
        rule.waitUntilAtLeastOneExists(hasText("ČEZAR Devices"), 10_000)
        rule.onNodeWithContentDescription("Настройки").performClick()
        rule.onNodeWithText("Внешний вид").assertExists()
    }
}

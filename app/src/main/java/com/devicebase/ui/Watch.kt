package com.devicebase.ui

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

fun Context.isWatch(): Boolean = packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)

/** Уменьшает масштаб интерфейса на часах (действует и на диалоги с нижними листами). */
fun Context.withWatchDensity(): Context {
    if (!isWatch()) return this
    val config = Configuration(resources.configuration)
    config.densityDpi = (config.densityDpi * 0.75f).toInt()
    return createConfigurationContext(config)
}

@Composable
fun rememberIsWatch(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.isWatch() }
}

/** false, пока экран закрыт меню: после закрытия он снова забирает фокус коронки. */
val LocalCrownActive = compositionLocalOf { true }

/** Прокрутка коронкой или безелем. */
fun Modifier.crownScroll(state: ScrollableState): Modifier = composed {
    if (!rememberIsWatch()) return@composed this
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val active = LocalCrownActive.current
    LaunchedEffect(active) { if (active) runCatching { focus.requestFocus() } }
    onRotaryScrollEvent { event ->
        scope.launch { state.scrollBy(event.verticalScrollPixels) }
        true
    }.focusRequester(focus).focusable()
}

/** LazyColumn с коронкой и отступами под круглый экран. */
@Composable
fun AppLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: LazyListScope.() -> Unit
) {
    val watch = rememberIsWatch()
    LazyColumn(
        modifier = modifier.crownScroll(state),
        state = state,
        contentPadding = if (watch) PaddingValues(start = 10.dp, end = 10.dp, top = 24.dp, bottom = 72.dp) else contentPadding,
        content = content
    )
}

/** Вертикальная прокрутка обычного экрана. */
fun Modifier.appVerticalScroll(): Modifier = composed {
    val state: ScrollState = rememberScrollState()
    val watch = rememberIsWatch()
    crownScroll(state).verticalScroll(state)
        .then(if (watch) Modifier.padding(start = 10.dp, end = 10.dp, bottom = 72.dp) else Modifier)
}

/** Свайп от левого края вместо системной кнопки «Назад». */
fun Modifier.edgeSwipeBack(enabled: Boolean, onBack: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(onBack) {
        var fromEdge = false
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { fromEdge = it.x < size.width * 0.2f; total = 0f },
            onDragEnd = { if (fromEdge && total > size.width * 0.25f) onBack() },
            onHorizontalDrag = { change, dx -> if (fromEdge) { total += dx; change.consume() } }
        )
    }

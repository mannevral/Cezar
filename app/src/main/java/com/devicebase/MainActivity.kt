package com.devicebase

import android.media.AudioManager
import android.view.KeyEvent
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.SideEffect
import com.devicebase.ui.ink.InkVolume
import com.devicebase.ui.ink.InkVolumePanel
import com.devicebase.ui.ink.InkTouch
import com.devicebase.ui.ink.InkSway
import com.devicebase.ui.ink.LocalInkSway
import com.devicebase.ui.ink.LocalInkWave
import com.devicebase.ui.ink.rememberWavePhase
import com.devicebase.ui.ink.trackInkSway
import com.devicebase.ui.ink.LocalInkTouch
import com.devicebase.ui.ink.trackInkTouch
import android.content.Context
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ScaffoldDefaults
import com.devicebase.ui.ink.InkMenu
import com.devicebase.ui.ink.InkMenuItem
import com.devicebase.ui.ink.LocalInk
import androidx.compose.runtime.CompositionLocalProvider
import com.devicebase.ui.LocalCrownActive
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import com.devicebase.ui.AppLazyColumn
import com.devicebase.ui.edgeSwipeBack
import com.devicebase.ui.rememberIsWatch
import com.devicebase.ui.withWatchDensity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devicebase.ui.Brand
import com.devicebase.ui.BrandMark
import kotlinx.coroutines.delay
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.devicebase.presentation.MainViewModel
import com.devicebase.ui.DeviceBaseTheme
import com.devicebase.ui.LocalAnimations
import com.devicebase.ui.Routes
import com.devicebase.ui.screens.AboutScreen
import com.devicebase.ui.screens.BrandScreen
import com.devicebase.ui.screens.BrandsScreen
import com.devicebase.ui.screens.CatalogScreen
import com.devicebase.ui.screens.ChipDetailScreen
import com.devicebase.ui.screens.ChipsScreen
import com.devicebase.ui.screens.CompareScreen
import com.devicebase.ui.screens.DeviceScreen
import com.devicebase.ui.screens.FinderScreen
import com.devicebase.ui.screens.HomeScreen
import com.devicebase.ui.screens.LibraryScreen
import com.devicebase.ui.screens.RatingsScreen
import com.devicebase.ui.screens.SearchScreen
import com.devicebase.ui.screens.SettingsScreen

class MainActivity : ComponentActivity() {
    val inkVolume = InkVolume()

    /** В ink machine кнопки громкости не открывают системный ползунок, а показывают свой. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val direction = volumeDirection(keyCode) ?: return super.onKeyDown(keyCode, event)
        val audio = getSystemService(AudioManager::class.java)
        inkVolume.step(audio, direction)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
        if (volumeDirection(keyCode) != null) true else super.onKeyUp(keyCode, event)

    /** null — кнопку обрабатывает система: не та кнопка, не тот режим или идёт звонок. */
    private fun volumeDirection(keyCode: Int): Int? {
        if (!inkVolume.enabled) return null
        if (getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return null
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> AudioManager.ADJUST_RAISE
            KeyEvent.KEYCODE_VOLUME_DOWN -> AudioManager.ADJUST_LOWER
            else -> null
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withWatchDensity())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: MainViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            DeviceBaseTheme(settings) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    AppRoot(vm)
                }
            }
        }
    }
}

private data class TopDest(val route: String, val label: String, val icon: ImageVector)

private val topDestinations = listOf(
    TopDest(Routes.HOME, "Главная", Icons.Filled.Home),
    TopDest(Routes.CATALOG, "Каталог", Icons.Filled.Apps),
    TopDest(Routes.COMPARE, "Сравнение", Icons.Filled.Compare),
    TopDest(Routes.RATINGS, "Рейтинги", Icons.Filled.Leaderboard),
    TopDest(Routes.LIBRARY, "Моё", Icons.Filled.Bookmark)
)

private val inkMenuItems = listOf(
    InkMenuItem(Routes.HOME, "Главная", Icons.Filled.Home),
    InkMenuItem(Routes.CATALOG, "Каталог", Icons.Filled.Apps),
    InkMenuItem(Routes.COMPARE, "Сравнение", Icons.Filled.Compare),
    InkMenuItem(Routes.RATINGS, "Рейтинг", Icons.Filled.Leaderboard),
    InkMenuItem(Routes.LIBRARY, "Моё", Icons.Filled.Bookmark),
    InkMenuItem(Routes.SETTINGS, "Настройки", Icons.Filled.Settings)
)

private fun NavHostController.goTop(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun AppRoot(vm: MainViewModel) {
    // На часах без заставки: запуск быстрее.
    val noIntro = rememberIsWatch()
    var showIntro by rememberSaveable { mutableStateOf(!noIntro) }
    LaunchedEffect(Unit) {
        delay(1100)
        showIntro = false
    }
    val inkTouch = remember { InkTouch() }
    val inkSway = remember { InkSway() }
    val inkWave = if (LocalInk.current) rememberWavePhase(3200) else null
    CompositionLocalProvider(LocalInkTouch provides inkTouch, LocalInkSway provides inkSway, LocalInkWave provides inkWave) {
        Box(Modifier.fillMaxSize().trackInkTouch(inkTouch).trackInkSway(inkSway)) {
            AppScaffold(vm)
            val activity = LocalContext.current as? MainActivity
            val ink = LocalInk.current
            SideEffect { activity?.inkVolume?.enabled = ink }
            if (ink && activity != null) {
                val audio = remember(activity) { activity.getSystemService(AudioManager::class.java) }
                InkVolumePanel(
                    activity.inkVolume, audio,
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 110.dp)
                )
            }
            AnimatedVisibility(visible = showIntro, exit = fadeOut()) { IntroOverlay() }
        }
    }
}

@Composable
private fun IntroOverlay() {
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Brand.Navy, Brand.Blue)))
            .pointerInput(Unit) {},
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BrandMark(size = 96.dp, textSize = 52.sp)
            Spacer(Modifier.height(20.dp))
            Text(Brand.APP_NAME, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("by ${Brand.DEVELOPER}", color = Brand.Glow, fontSize = 14.sp)
        }
    }
}

@Composable
private fun AppScaffold(vm: MainViewModel) {
    val nav = rememberNavController()
    val activity = LocalContext.current as? ComponentActivity
    val snackbar = remember { SnackbarHostState() }
    val animations = LocalAnimations.current
    val backEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backEntry?.destination?.route
    val showBar = topDestinations.any { it.route == currentRoute }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    val watch = rememberIsWatch()
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val ink = LocalInk.current
    val back: () -> Unit = remember(nav) { { nav.popBackStack(); Unit } }
    Scaffold(
        modifier = Modifier.edgeSwipeBack(watch) { if (menuOpen) menuOpen = false else if (nav.previousBackStackEntry != null) back() else activity?.finish() },
        snackbarHost = { SnackbarHost(snackbar) },
        // Нефтяная шапка сама доходит до верха экрана, поэтому верхний отступ здесь не нужен.
        contentWindowInsets = if (ink) WindowInsets.navigationBars else ScaffoldDefaults.contentWindowInsets,
        bottomBar = {
            if (watch) {
                if (!menuOpen) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    FilledTonalButton(onClick = { menuOpen = true }, modifier = Modifier.padding(bottom = 4.dp)) {
                        Text("Меню", fontSize = 12.sp)
                    }
                }
            } else if (showBar && !ink) {
                NavigationBar {
                    topDestinations.forEach { dest ->
                        NavigationBarItem(
                            selected = currentRoute == dest.route,
                            onClick = { nav.goTop(dest.route) },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = {
                                Text(
                                    dest.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                                    fontSize = 11.sp
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
        CompositionLocalProvider(LocalCrownActive provides !menuOpen) {
        NavHost(
            navController = nav,
            startDestination = Routes.HOME,
            enterTransition = { if (animations) fadeIn() else androidx.compose.animation.EnterTransition.None },
            exitTransition = { if (animations) fadeOut() else androidx.compose.animation.ExitTransition.None },
            popEnterTransition = { if (animations) fadeIn() else androidx.compose.animation.EnterTransition.None },
            popExitTransition = { if (animations) fadeOut() else androidx.compose.animation.ExitTransition.None }
        ) {
            composable(Routes.HOME) { HomeScreen(vm, nav) }
            composable(Routes.CATALOG) { CatalogScreen(vm, nav) }
            composable(Routes.COMPARE) { CompareScreen(vm, nav) }
            composable(Routes.RATINGS) { RatingsScreen(vm, nav) }
            composable(Routes.LIBRARY) { LibraryScreen(vm, nav) }
            composable(Routes.SETTINGS) { SettingsScreen(vm, nav) }
            composable(Routes.SEARCH) { SearchScreen(vm, nav) }
            composable(Routes.FINDER) { FinderScreen(vm, nav) }
            composable(Routes.CHIPS) { ChipsScreen(vm, nav) }
            composable(Routes.BRANDS) { BrandsScreen(vm, nav) }
            composable(Routes.ABOUT) { AboutScreen(nav) }
            composable("device/{id}") { e -> DeviceScreen(vm, nav, e.arguments?.getString("id").orEmpty()) }
            composable("brand/{name}") { e -> BrandScreen(vm, nav, e.arguments?.getString("name").orEmpty()) }
            composable("chip/{name}") { e -> ChipDetailScreen(vm, nav, e.arguments?.getString("name").orEmpty()) }
        }
        }
        BackHandler(enabled = menuOpen) { menuOpen = false }
        if (ink && (showBar || currentRoute == Routes.SETTINGS)) {
            InkMenu(inkMenuItems, currentRoute) { route ->
                // Настройки не должны сохраняться в стеке раздела, иначе они «прилипают» к нему.
                if (currentRoute == Routes.SETTINGS && route != Routes.SETTINGS) nav.popBackStack()
                if (route == Routes.SETTINGS) nav.navigate(route) { launchSingleTop = true }
                else nav.goTop(route)
            }
        }
        if (watch && menuOpen) WatchMenu { route ->
            menuOpen = false
            if (topDestinations.any { it.route == route }) nav.goTop(route)
            else nav.navigate(route) { launchSingleTop = true }
        }
        }
    }
}

/** Все разделы одним списком: на круглом экране нижняя панель не помещается. */
@Composable
private fun WatchMenu(onSelect: (String) -> Unit) {
    val entries = topDestinations.map { it.route to it.label } + listOf(
        Routes.SEARCH to "Поиск",
        Routes.FINDER to "Подбор смартфона",
        Routes.CHIPS to "Процессоры",
        Routes.BRANDS to "Производители",
        Routes.SETTINGS to "Настройки",
        Routes.ABOUT to "О приложении"
    )
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AppLazyColumn(Modifier.fillMaxSize()) {
            items(entries.size) { i ->
                FilledTonalButton(
                    onClick = { onSelect(entries[i].first) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                ) { Text(entries[i].second) }
            }
        }
    }
}

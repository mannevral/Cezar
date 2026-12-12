package com.devicebase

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

private fun NavHostController.goTop(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun AppRoot(vm: MainViewModel) {
    var showIntro by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(1100)
        showIntro = false
    }
    Box(Modifier.fillMaxSize()) {
        AppScaffold(vm)
        AnimatedVisibility(visible = showIntro, exit = fadeOut()) { IntroOverlay() }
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
    val snackbar = remember { SnackbarHostState() }
    val animations = LocalAnimations.current
    val backEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backEntry?.destination?.route
    val showBar = topDestinations.any { it.route == currentRoute }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showBar) {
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
        NavHost(
            navController = nav,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding),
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
}

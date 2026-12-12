package com.devicebase

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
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
                            label = { Text(dest.label) }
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
            composable("device/{id}") { e -> DeviceScreen(vm, nav, e.arguments?.getString("id").orEmpty()) }
            composable("brand/{name}") { e -> BrandScreen(vm, nav, e.arguments?.getString("name").orEmpty()) }
            composable("chip/{name}") { e -> ChipDetailScreen(vm, nav, e.arguments?.getString("name").orEmpty()) }
        }
    }
}

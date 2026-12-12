package com.devicebase.ui

import android.net.Uri
import androidx.navigation.NavController

object Routes {
    const val HOME = "home"
    const val CATALOG = "catalog"
    const val COMPARE = "compare"
    const val RATINGS = "ratings"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val FINDER = "finder"
    const val CHIPS = "chips"
    const val BRANDS = "brands"
    const val ABOUT = "about"
}

fun NavController.openDevice(id: String) = navigate("device/${Uri.encode(id)}")
fun NavController.openBrand(name: String) = navigate("brand/${Uri.encode(name)}")
fun NavController.openChip(name: String) = navigate("chip/${Uri.encode(name)}")

fun NavController.openTop(route: String) {
    navigate(route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

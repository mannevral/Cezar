package com.devicebase.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { SYSTEM("Системная"), LIGHT("Светлая"), DARK("Тёмная") }

/** Каталог, который собирает GitHub Actions (tools/build_catalog.py) и публикует GitHub Pages. */
const val DEFAULT_CATALOG_URL = "https://raw.githubusercontent.com/mannevral/Cezar/main/app/src/main/assets/catalog.json"
private const val LEGACY_DEFAULT_CATALOG_URL = "https://github.com/mannevral/Cezar/blob/main/app/src/main/assets/catalog.json"

/** Оформление: обычный Material 3 или нефтяной «ink machine». */
enum class UiStyle(val label: String) { MATERIAL("material"), INK("ink machine") }

data class AppSettings(
    val uiStyle: UiStyle = UiStyle.MATERIAL,
    val inkColorful: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val accentIndex: Int = 0,
    val compact: Boolean = false,
    val animations: Boolean = true,
    val lightMode: Boolean = false,
    val imperial: Boolean = false,
    val autoSync: Boolean = true,
    val remoteUrl: String = DEFAULT_CATALOG_URL,
    val compareIds: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val lastSync: Long = 0L
)

private val Context.dataStore by preferencesDataStore(name = "devicebase_settings")

class SettingsRepository(private val context: Context) {

    private object K {
        val uiStyle = stringPreferencesKey("ui_style")
        val inkColorful = booleanPreferencesKey("ink_colorful")
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic")
        val accent = intPreferencesKey("accent")
        val compact = booleanPreferencesKey("compact")
        val animations = booleanPreferencesKey("animations")
        val lightMode = booleanPreferencesKey("light_mode")
        val imperial = booleanPreferencesKey("imperial")
        val autoSync = booleanPreferencesKey("auto_sync")
        val remoteUrl = stringPreferencesKey("remote_url")
        val compare = stringPreferencesKey("compare_ids")
        val history = stringPreferencesKey("search_history")
        val seedVersion = intPreferencesKey("seed_version")
        val catalogIndexVersion = intPreferencesKey("catalog_index_version")
        val lastSync = androidx.datastore.preferences.core.longPreferencesKey("last_sync")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            uiStyle = runCatching { UiStyle.valueOf(p[K.uiStyle] ?: "MATERIAL") }.getOrDefault(UiStyle.MATERIAL),
            inkColorful = p[K.inkColorful] ?: false,
            theme = runCatching { ThemeMode.valueOf(p[K.theme] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = p[K.dynamic] ?: true,
            accentIndex = p[K.accent] ?: 0,
            compact = p[K.compact] ?: false,
            animations = p[K.animations] ?: true,
            lightMode = p[K.lightMode] ?: false,
            imperial = p[K.imperial] ?: false,
            autoSync = p[K.autoSync] ?: true,
            remoteUrl = (p[K.remoteUrl] ?: DEFAULT_CATALOG_URL).let { saved ->
                if (saved == LEGACY_DEFAULT_CATALOG_URL) DEFAULT_CATALOG_URL else saved
            },
            compareIds = (p[K.compare] ?: "").split(",").filter { it.isNotBlank() },
            searchHistory = (p[K.history] ?: "").split("\n").filter { it.isNotBlank() },
            lastSync = p[K.lastSync] ?: 0L
        )
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    suspend fun seedVersion(): Int = context.dataStore.data.first()[K.seedVersion] ?: 0
    suspend fun catalogIndexVersion(): Int = context.dataStore.data.first()[K.catalogIndexVersion] ?: 0
    suspend fun setCatalogIndexVersion(v: Int) = edit { it[K.catalogIndexVersion] = v }
    suspend fun setLastSync(v: Long) = edit { it[K.lastSync] = v }
    suspend fun setSeedVersion(v: Int) = edit { it[K.seedVersion] = v }
    suspend fun setUiStyle(v: UiStyle) = edit { it[K.uiStyle] = v.name }
    suspend fun setInkColorful(v: Boolean) = edit { it[K.inkColorful] = v }
    suspend fun setTheme(v: ThemeMode) = edit { it[K.theme] = v.name }
    suspend fun setDynamicColor(v: Boolean) = edit { it[K.dynamic] = v }
    suspend fun setAccent(v: Int) = edit { it[K.accent] = v }
    suspend fun setCompact(v: Boolean) = edit { it[K.compact] = v }
    suspend fun setAnimations(v: Boolean) = edit { it[K.animations] = v }
    suspend fun setLightMode(v: Boolean) = edit { it[K.lightMode] = v }
    suspend fun setImperial(v: Boolean) = edit { it[K.imperial] = v }
    suspend fun setAutoSync(v: Boolean) = edit { it[K.autoSync] = v }
    suspend fun setRemoteUrl(v: String) = edit { it[K.remoteUrl] = v.trim() }
    suspend fun setCompare(ids: List<String>) = edit { it[K.compare] = ids.joinToString(",") }
    suspend fun setHistory(items: List<String>) = edit { it[K.history] = items.joinToString("\n") }
}

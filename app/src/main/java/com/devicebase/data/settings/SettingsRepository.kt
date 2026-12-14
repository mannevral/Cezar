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

data class CameraCriterion(val enabled: Boolean = true, val weight: Int = 10)

data class CameraCriteriaSettings(
    val photo: CameraCriterion = CameraCriterion(weight = 35),
    val video: CameraCriterion = CameraCriterion(weight = 25),
    val zoom: CameraCriterion = CameraCriterion(weight = 15),
    val night: CameraCriterion = CameraCriterion(weight = 15),
    val versatility: CameraCriterion = CameraCriterion(weight = 10)
) {
    fun cacheKey(): Int = listOf(photo, video, zoom, night, versatility).hashCode()

    fun encode(): String = listOf(photo, video, zoom, night, versatility)
        .joinToString(",") { "${if (it.enabled) 1 else 0}:${it.weight.coerceIn(0, 100)}" }

    companion object {
        fun decode(raw: String?): CameraCriteriaSettings {
            val defaults = CameraCriteriaSettings()
            val parts = raw?.split(",") ?: return defaults
            if (parts.size != 5) return defaults
            fun parse(index: Int, fallback: CameraCriterion): CameraCriterion {
                val pair = parts[index].split(":")
                if (pair.size != 2) return fallback
                val enabled = pair[0].toIntOrNull()?.let { it != 0 } ?: return fallback
                val weight = pair[1].toIntOrNull()?.coerceIn(0, 100) ?: return fallback
                return CameraCriterion(enabled, weight)
            }
            return CameraCriteriaSettings(
                photo = parse(0, defaults.photo),
                video = parse(1, defaults.video),
                zoom = parse(2, defaults.zoom),
                night = parse(3, defaults.night),
                versatility = parse(4, defaults.versatility)
            )
        }
    }
}

/** Каталог, который собирает GitHub Actions (tools/build_catalog.py) и публикует GitHub Pages. */
const val DEFAULT_CATALOG_URL = "https://raw.githubusercontent.com/mannevral/Cezar/perf/streaming-100k-catalog/app/src/main/assets/catalog.json"

data class AppSettings(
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
    val lastSync: Long = 0L,
    val cameraCriteria: CameraCriteriaSettings = CameraCriteriaSettings()
)

private val Context.dataStore by preferencesDataStore(name = "devicebase_settings")

class SettingsRepository(private val context: Context) {

    private object K {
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
        val cameraCriteria = stringPreferencesKey("camera_criteria")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            theme = runCatching { ThemeMode.valueOf(p[K.theme] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = p[K.dynamic] ?: true,
            accentIndex = p[K.accent] ?: 0,
            compact = p[K.compact] ?: false,
            animations = p[K.animations] ?: true,
            lightMode = p[K.lightMode] ?: false,
            imperial = p[K.imperial] ?: false,
            autoSync = p[K.autoSync] ?: true,
            remoteUrl = p[K.remoteUrl] ?: DEFAULT_CATALOG_URL,
            compareIds = (p[K.compare] ?: "").split(",").filter { it.isNotBlank() },
            searchHistory = (p[K.history] ?: "").split("\n").filter { it.isNotBlank() },
            lastSync = p[K.lastSync] ?: 0L,
            cameraCriteria = CameraCriteriaSettings.decode(p[K.cameraCriteria])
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
    suspend fun setCameraCriteria(value: CameraCriteriaSettings) = edit { it[K.cameraCriteria] = value.encode() }
}

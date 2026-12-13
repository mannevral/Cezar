package com.devicebase.data.remote

import android.content.Context
import com.devicebase.domain.model.CatalogPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

object AppJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
}

/** Встроенный каталог из assets/catalog.json — работает без интернета. */
object SeedLoader {
    fun load(context: Context, json: Json = AppJson.instance): CatalogPayload {
        val text = context.assets.open("catalog.json").bufferedReader().use { it.readText() }
        return json.decodeFromString(CatalogPayload.serializer(), text)
    }
}

/**
 * Удалённый источник каталога. Ожидает JSON той же структуры, что и assets/catalog.json
 * (поля version, devices, socs). Адрес задаётся в настройках приложения.
 */
class HttpCatalogSource(private val json: Json = AppJson.instance) {
    /** Streams HTTP catalog records in small batches instead of readText()+decodeFromString(). */
    suspend fun fetchStream(
        url: String,
        onMeta: suspend (StreamCatalogMeta) -> Unit,
        onBatch: suspend (List<com.devicebase.domain.model.Device>) -> Unit,
        onSocs: suspend (List<com.devicebase.domain.model.Soc>) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 120_000
        try {
            if (conn.responseCode !in 200..299) throw IOException("Сервер ответил кодом ${conn.responseCode}")
            conn.inputStream.use { input ->
                StreamingCatalogReader.read(
                    input = input,
                    json = json,
                    onMeta = onMeta,
                    onDevices = onBatch,
                    onSocs = onSocs
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetch(url: String): CatalogPayload = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 90_000
        try {
            if (conn.responseCode !in 200..299) throw IOException("Сервер ответил кодом ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            json.decodeFromString(CatalogPayload.serializer(), body)
        } finally {
            conn.disconnect()
        }
    }
}

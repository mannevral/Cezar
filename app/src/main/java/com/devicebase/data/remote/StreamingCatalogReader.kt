package com.devicebase.data.remote

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.devicebase.domain.model.Device
import com.devicebase.domain.model.Soc
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.StringWriter

/**
 * Reads large catalog JSON incrementally. Never materializes the complete devices array.
 * Batches are deliberately small so parsing, validation and Room writes can be interleaved.
 */
data class StreamCatalogMeta(
    val version: Int = 1,
    val source: String = "",
    val sourceId: String = "",
    val sourceName: String = "",
    val sourceKind: String = "",
    val updatedAt: String = ""
)

object StreamingCatalogReader {
    private const val BATCH_SIZE = 200

    suspend fun read(
        input: InputStream,
        json: Json = AppJson.instance,
        onMeta: suspend (StreamCatalogMeta) -> Unit = {},
        shouldReadDevices: () -> Boolean = { true },
        onDevices: suspend (List<Device>) -> Unit,
        onSocs: suspend (List<Soc>) -> Unit = {}
    ) {
        val reader = JsonReader(input.bufferedReader())
        reader.isLenient = true
        var meta = StreamCatalogMeta()
        val deviceBatch = ArrayList<Device>(BATCH_SIZE)
        val socBatch = ArrayList<Soc>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (val key = reader.nextName()) {
                "version" -> meta = meta.copy(version = reader.nextInt())
                "source" -> meta = meta.copy(source = reader.nextString())
                "sourceId" -> meta = meta.copy(sourceId = reader.nextString())
                "sourceName" -> meta = meta.copy(sourceName = reader.nextString())
                "sourceKind" -> meta = meta.copy(sourceKind = reader.nextString())
                "updatedAt" -> meta = meta.copy(updatedAt = reader.nextString())
                "devices" -> {
                    onMeta(meta)
                    reader.beginArray()
                    while (reader.hasNext()) {
                        if (!shouldReadDevices()) {
                            reader.skipValue()
                            continue
                        }
                        val raw = readValue(reader)
                        runCatching { json.decodeFromString(Device.serializer(), raw) }
                            .getOrNull()?.let(deviceBatch::add)
                        if (deviceBatch.size >= BATCH_SIZE) {
                            onDevices(deviceBatch.toList())
                            deviceBatch.clear()
                        }
                    }
                    reader.endArray()
                    if (deviceBatch.isNotEmpty()) {
                        onDevices(deviceBatch.toList())
                        deviceBatch.clear()
                    }
                }
                "socs" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val raw = readValue(reader)
                        runCatching { json.decodeFromString(Soc.serializer(), raw) }
                            .getOrNull()?.let(socBatch::add)
                    }
                    reader.endArray()
                    if (socBatch.isNotEmpty()) onSocs(socBatch.toList())
                    socBatch.clear()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        onMeta(meta)
        reader.close()
    }

    private fun readValue(reader: JsonReader): String {
        val out = StringWriter()
        val writer = JsonWriter(out)
        writer.isLenient = true
        copyValue(reader, writer)
        writer.close()
        return out.toString()
    }

    private fun copyValue(reader: JsonReader, writer: JsonWriter) {
        when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject(); writer.beginObject()
                while (reader.hasNext()) {
                    writer.name(reader.nextName())
                    copyValue(reader, writer)
                }
                reader.endObject(); writer.endObject()
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray(); writer.beginArray()
                while (reader.hasNext()) copyValue(reader, writer)
                reader.endArray(); writer.endArray()
            }
            JsonToken.STRING -> writer.value(reader.nextString())
            JsonToken.NUMBER -> writer.value(reader.nextString().toBigDecimal())
            JsonToken.BOOLEAN -> writer.value(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); writer.nullValue() }
            else -> reader.skipValue()
        }
    }
}

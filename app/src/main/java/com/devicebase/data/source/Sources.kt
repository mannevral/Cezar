package com.devicebase.data.source

import com.devicebase.domain.model.Device
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Тип источника определяет, чьим данным верить при расхождении.
 * Чем больше priority, тем выше доверие.
 */
enum class SourceKind(val priority: Int, val label: String) {
    PREFERRED_AGGREGATOR(5, "Приоритетный агрегатор характеристик"),
    OFFICIAL(4, "Официальный сайт производителя"),
    MEASURED(3, "Независимые измерения"),
    AGGREGATOR(2, "Агрегатор характеристик"),
    MANUAL(1, "Ручной ввод"),
    LOCAL(0, "Локальная база приложения");

    companion object {
        fun parse(raw: String?, default: SourceKind): SourceKind =
            values().firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

data class SourceInfo(val id: String, val title: String, val kind: SourceKind)

data class SourceResult(val source: SourceInfo, val devices: List<Device>)

/** Любой новый источник данных добавляется реализацией этого интерфейса без переписывания остального приложения. */
interface CatalogSource {
    val info: SourceInfo
    suspend fun fetch(): SourceResult
}

/** Повтор с нарастающей паузой: 0,5 с, 1 с, 2 с… Последняя ошибка пробрасывается наружу. */
suspend fun <T> withRetry(attempts: Int = 3, baseDelayMs: Long = 500, block: suspend () -> T): T {
    var lastError: Exception? = null
    repeat(attempts) { i ->
        try {
            return block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            if (i < attempts - 1) delay(baseDelayMs shl i)
        }
    }
    throw lastError ?: IllegalStateException("Неизвестная ошибка")
}

/** Ограничитель частоты запросов к одному источнику. */
class RateLimiter(private val minIntervalMs: Long, private val clock: () -> Long = System::currentTimeMillis) {
    private val mutex = Mutex()
    private var last = 0L

    suspend fun acquire() = mutex.withLock {
        val wait = last + minIntervalMs - clock()
        if (wait > 0) delay(wait)
        last = clock()
    }
}

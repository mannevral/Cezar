package com.devicebase.data.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.devicebase.data.local.AppDatabase
import com.devicebase.data.remote.AppJson
import com.devicebase.data.remote.HttpCatalogSource
import com.devicebase.data.remote.StreamCatalogMeta
import com.devicebase.data.repository.DeviceRepository
import com.devicebase.data.settings.SettingsRepository
import com.devicebase.data.source.CatalogIngestor
import com.devicebase.data.source.SourceKind
import com.devicebase.data.source.withRetry
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** Фоновая синхронизация каталога: раз в 12 часов, только при наличии сети. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settingsRepo = SettingsRepository(applicationContext)
        val s = settingsRepo.settings.first()
        if (!s.autoSync || s.remoteUrl.isBlank()) return Result.success()
        return try {
            val json = AppJson.instance
            val db = AppDatabase.get(applicationContext)
            val repo = DeviceRepository(db.deviceDao(), db.userDao(), db.comparisonDao(), json)
            var meta = StreamCatalogMeta()
            var changed = 0
            var rejected = 0
            withRetry {
                HttpCatalogSource(json).fetchStream(
                    url = s.remoteUrl,
                    onMeta = { meta = it },
                    onBatch = { batch ->
                        val counts = CatalogIngestor.ingestBatch(batch, meta, SourceKind.AGGREGATOR, "Удалённый каталог", repo)
                        changed += counts.first
                        rejected += counts.second
                    }
                )
            }
            Log.i("CezarDevices", "Фоновая синхронизация: обновлено $changed, отклонено $rejected")
            settingsRepo.setLastSync(System.currentTimeMillis())
            Result.success()
        } catch (e: Exception) {
            Log.w("CezarDevices", "Фоновая синхронизация не удалась", e)
            Result.retry()
        }
    }

    companion object {
        private const val NAME = "cezar-catalog-sync"

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

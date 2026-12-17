package com.matteolobello.launcher.volvo.ui

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.data.RefreshTrigger
import java.util.concurrent.TimeUnit

/** «Aggiorna in background» (spento di default): un aggiornamento ogni 30 minuti con la rete. */
object BackgroundRefresh {

    private const val WORK_NAME = "volvo_background_refresh"
    const val INTERVAL_MINUTES = 30L

    fun apply(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<VolvoRefreshWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

class VolvoRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val module = VolvoModule.get(applicationContext)
        val config = module.configStore.load()
        if (!config.isComplete || !config.backgroundRefresh) return Result.success()
        // AUTO: rispetta età dei dati, pausa per 429 e limite giornaliero.
        module.repository.refresh(RefreshTrigger.AUTO)
        return Result.success()
    }
}

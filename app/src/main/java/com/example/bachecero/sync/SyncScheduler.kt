package com.example.bachecero.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

/** Programa la sincronización con WorkManager: sobrevive a cierres de la app y reinicios. */
class SyncScheduler(context: Context) {

    private val workManager = WorkManager.getInstance(context)

    private fun restricciones(soloWifi: Boolean) = Constraints.Builder()
        .setRequiredNetworkType(if (soloWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()

    /** Sincronización inmediata en cuanto haya red (p. ej. tras crear un reporte sin conexión). */
    fun sincronizarAhora(soloWifi: Boolean) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(restricciones(soloWifi))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(TRABAJO_INMEDIATO, ExistingWorkPolicy.REPLACE, request)
    }

    /** Sincronización periódica para refrescar la caché con reportes de otros ciudadanos. */
    fun programarPeriodica(soloWifi: Boolean) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(restricciones(soloWifi))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(TRABAJO_PERIODICO, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    val sincronizando: Flow<Boolean> =
        workManager.getWorkInfosForUniqueWorkFlow(TRABAJO_INMEDIATO).map { infos ->
            infos.any { it.state == WorkInfo.State.RUNNING }
        }

    companion object {
        private const val TRABAJO_INMEDIATO = "sync_inmediata"
        private const val TRABAJO_PERIODICO = "sync_periodica"
    }
}

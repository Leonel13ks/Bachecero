package com.example.bachecero

import android.app.Application
import android.content.Context
import com.example.bachecero.data.AutoridadRepository
import com.example.bachecero.data.BacheRepository
import com.example.bachecero.data.local.AppDatabase
import com.example.bachecero.data.local.Preferencias
import com.example.bachecero.data.remote.SupabaseDataSource
import com.example.bachecero.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.io.File

/** Contenedor de dependencias simple (service locator) para toda la app. */
class BacheCeroApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database by lazy { AppDatabase.crear(this) }
    val preferencias by lazy { Preferencias(this) }
    val remoto by lazy { SupabaseDataSource() }
    val syncScheduler by lazy { SyncScheduler(this) }
    val repository by lazy {
        BacheRepository(database.bacheDao(), database.eventoDao(), preferencias, remoto, syncScheduler)
    }
    val autoridadRepository by lazy { AutoridadRepository(preferencias, remoto, repository) }

    override fun onCreate() {
        super.onCreate()

        // Mapas OpenStreetMap: los mosaicos se guardan en caché para verse sin conexión.
        // La política de uso de OSM exige un User-Agent que identifique a la app; con uno
        // genérico (p. ej. "com.example.*" u "osmdroid") el servidor devuelve "Access blocked".
        val baseOsm = File(cacheDir, "osmdroid")
        File(baseOsm, "tiles").deleteRecursively() // caché v1: puede contener mosaicos bloqueados
        Configuration.getInstance().apply {
            userAgentValue = "BacheCero/${BuildConfig.VERSION_NAME} " +
                "(Android ${android.os.Build.VERSION.RELEASE}; $packageName)"
            osmdroidBasePath = baseOsm
            osmdroidTileCache = File(baseOsm, "tiles-v2")
        }

        appScope.launch {
            val soloWifi = preferencias.soloWifi.first()
            syncScheduler.programarPeriodica(soloWifi)
            syncScheduler.sincronizarAhora(soloWifi)
        }
    }

    companion object {
        fun de(context: Context): BacheCeroApp = context.applicationContext as BacheCeroApp
    }
}

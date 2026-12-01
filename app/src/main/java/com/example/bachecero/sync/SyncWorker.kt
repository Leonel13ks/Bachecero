package com.example.bachecero.sync

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.bachecero.BacheCeroApp
import com.example.bachecero.BuildConfig
import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.data.remote.HttpException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Patrón de sincronización offline-first en dos fases:
 *  1. PUSH: sube los reportes PENDIENTES/ERROR (primero la foto al bucket, luego la fila SQL)
 *     y aplica en la nube los borrados hechos en el teléfono.
 *  2. PULL: descarga cambios, borrados e historial de atención incrementales y los mezcla
 *     en la caché Room.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as BacheCeroApp
        val remoto = app.remoto
        if (!remoto.estaConfigurado) {
            Log.i(TAG, "Backend no configurado: la app funciona en modo solo-local.")
            return Result.success()
        }
        val dao = app.database.bacheDao()
        val eventoDao = app.database.eventoDao()
        val prefs = app.preferencias
        val deviceId = prefs.deviceId()

        var errorTransitorio = false

        // ---- 1. PUSH ----
        for (bache in dao.obtenerPendientes()) {
            try {
                val fotoUrl = bache.fotoUrl ?: bache.fotoLocalPath
                    ?.let(::File)
                    ?.takeIf { it.exists() }
                    ?.let { remoto.subirFoto(bache.id, it) }
                remoto.insertarBache(bache, fotoUrl, deviceId, detalles(bache))
                dao.marcarSincronizado(bache.id, fotoUrl)
            } catch (e: HttpException) {
                Log.w(TAG, "Error del servidor al subir ${bache.id}", e)
                dao.marcarError(bache.id, e.message ?: "Error del servidor")
                if (!e.esPermanente) errorTransitorio = true
            } catch (e: IOException) {
                Log.w(TAG, "Sin conexión al subir ${bache.id}", e)
                dao.marcarError(bache.id, "Sin conexión, se reintentará")
                errorTransitorio = true
            }
        }

        // Va después de subir: así también se borra un reporte que se estaba subiendo.
        for (bache in dao.obtenerEliminacionesPendientes()) {
            try {
                remoto.eliminarBache(bache.id, deviceId)
                remoto.eliminarFoto(bache.id)
                bache.fotoLocalPath?.let { File(it).delete() }
                dao.eliminar(bache.id)
            } catch (e: HttpException) {
                Log.w(TAG, "Error del servidor al eliminar ${bache.id}", e)
                if (!e.esPermanente) errorTransitorio = true
            } catch (e: IOException) {
                Log.w(TAG, "Sin conexión al eliminar ${bache.id}", e)
                errorTransitorio = true
            }
        }

        // ---- 2. PULL (caché incremental) ----
        try {
            var cursor = prefs.cursorSync()
            do {
                val pagina = remoto.descargarCambios(cursor, TAM_PAGINA)
                dao.mezclarDesdeRemoto(pagina.baches)
                cursor = pagina.cursor
                prefs.guardarSync(cursor, System.currentTimeMillis())
            } while (pagina.baches.size == TAM_PAGINA)

            var cursorEliminados = prefs.cursorEliminados()
            do {
                val pagina = remoto.descargarEliminados(cursorEliminados, TAM_PAGINA)
                dao.aplicarEliminacionesRemotas(pagina.ids).forEach { File(it).delete() }
                cursorEliminados = pagina.cursor
                cursorEliminados?.let { prefs.guardarCursorEliminados(it) }
            } while (pagina.ids.size == TAM_PAGINA)

            // Historial de atención: después de los reportes, así sus baches ya están en caché.
            var cursorEventos = prefs.cursorEventos()
            do {
                val pagina = remoto.descargarEventos(cursorEventos, TAM_PAGINA)
                eventoDao.guardarTodos(pagina.eventos)
                cursorEventos = pagina.cursor
                cursorEventos?.let { prefs.guardarCursorEventos(it) }
            } while (pagina.eventos.size == TAM_PAGINA)
        } catch (e: IOException) {
            Log.w(TAG, "No se pudieron descargar cambios", e)
            errorTransitorio = true
        } catch (e: org.json.JSONException) {
            Log.e(TAG, "Respuesta del servidor con formato inesperado", e)
        }

        return if (errorTransitorio && runAttemptCount < MAX_REINTENTOS) Result.retry() else Result.success()
    }

    /** Documento JSON libre (NoSQL / JSONB) con metadatos técnicos del reporte. */
    private fun detalles(bache: BacheEntity) = JSONObject().apply {
        put("app_version", BuildConfig.VERSION_NAME)
        put("dispositivo", "${Build.MANUFACTURER} ${Build.MODEL}")
        put("android_sdk", Build.VERSION.SDK_INT)
        bache.precisionMetros?.let { put("precision_m", it.toDouble()) }
        put("reportado_en_ms", bache.creadoEn)
    }

    companion object {
        private const val TAG = "SyncWorker"
        private const val TAM_PAGINA = 500
        private const val MAX_REINTENTOS = 8
    }
}

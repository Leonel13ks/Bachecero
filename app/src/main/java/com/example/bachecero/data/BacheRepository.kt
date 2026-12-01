package com.example.bachecero.data

import com.example.bachecero.data.local.BacheDao
import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.data.local.BacheEventoEntity
import com.example.bachecero.data.local.EventoDao
import com.example.bachecero.data.local.Preferencias
import com.example.bachecero.data.local.Severidad
import com.example.bachecero.data.remote.SupabaseDataSource
import com.example.bachecero.sync.SyncScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Repositorio offline-first:
 *  - Lecturas: siempre desde Room (caché local), nunca directo de la red.
 *  - Escrituras: se guardan en Room como PENDIENTE y se encola la sincronización.
 */
class BacheRepository(
    private val dao: BacheDao,
    private val eventoDao: EventoDao,
    private val preferencias: Preferencias,
    private val remoto: SupabaseDataSource,
    private val scheduler: SyncScheduler,
) {
    val baches: Flow<List<BacheEntity>> = dao.observarTodos()
    val pendientes: Flow<Int> = dao.observarConteoPendientes()
    val backendConfigurado: Boolean get() = remoto.estaConfigurado

    fun bache(id: String): Flow<BacheEntity?> = dao.observarPorId(id)

    /** Historial de atención cacheado en Room (llega con la sincronización). */
    fun eventos(bacheId: String): Flow<List<BacheEventoEntity>> = eventoDao.observarPorBache(bacheId)

    suspend fun crearReporte(
        id: String,
        descripcion: String,
        severidad: Severidad,
        latitud: Double,
        longitud: Double,
        precisionMetros: Float?,
        direccion: String?,
        municipio: String?,
        estado: String?,
        foto: File,
    ) {
        dao.guardar(
            BacheEntity.nuevoReporte(
                id = id,
                descripcion = descripcion,
                severidad = severidad,
                latitud = latitud,
                longitud = longitud,
                precisionMetros = precisionMetros,
                direccion = direccion,
                municipio = municipio,
                estado = estado,
                fotoLocalPath = foto.absolutePath,
                autor = preferencias.alias.first(),
            )
        )
        sincronizarAhora()
    }

    /** Borra un reporte propio; con nube configurada, el borrado se confirma al sincronizar. */
    suspend fun eliminar(bache: BacheEntity): Boolean {
        if (!bache.esPropio) return false
        if (remoto.estaConfigurado) {
            dao.marcarEliminacionPendiente(bache.id)
            sincronizarAhora()
        } else {
            bache.fotoLocalPath?.let { File(it).delete() }
            dao.eliminar(bache.id)
        }
        return true
    }

    suspend fun sincronizarAhora() {
        scheduler.sincronizarAhora(preferencias.soloWifi.first())
    }
}

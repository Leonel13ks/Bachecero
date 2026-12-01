package com.example.bachecero.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BacheDao {

    @Query("SELECT * FROM baches WHERE eliminacionPendiente = 0 ORDER BY creadoEn DESC")
    fun observarTodos(): Flow<List<BacheEntity>>

    @Query("SELECT * FROM baches WHERE id = :id AND eliminacionPendiente = 0")
    fun observarPorId(id: String): Flow<BacheEntity?>

    @Query("SELECT * FROM baches WHERE id = :id")
    suspend fun obtenerPorId(id: String): BacheEntity?

    @Query("SELECT * FROM baches WHERE syncStatus != 'SINCRONIZADO' AND eliminacionPendiente = 0 ORDER BY creadoEn ASC")
    suspend fun obtenerPendientes(): List<BacheEntity>

    @Query("SELECT COUNT(*) FROM baches WHERE syncStatus != 'SINCRONIZADO' AND eliminacionPendiente = 0")
    fun observarConteoPendientes(): Flow<Int>

    @Query("SELECT * FROM baches WHERE eliminacionPendiente = 1")
    suspend fun obtenerEliminacionesPendientes(): List<BacheEntity>

    @Query("UPDATE baches SET eliminacionPendiente = 1 WHERE id = :id")
    suspend fun marcarEliminacionPendiente(id: String)

    @Query("SELECT fotoLocalPath FROM baches WHERE id IN (:ids) AND fotoLocalPath IS NOT NULL")
    suspend fun obtenerFotosLocales(ids: List<String>): List<String>

    @Query("DELETE FROM baches WHERE id IN (:ids)")
    suspend fun eliminarFilas(ids: List<String>)

    @Query("DELETE FROM bache_eventos WHERE bacheId IN (:ids)")
    suspend fun eliminarEventos(ids: List<String>)

    /** Borra reportes de la caché junto con su historial de atención. */
    @Transaction
    suspend fun eliminarVarios(ids: List<String>) {
        eliminarEventos(ids)
        eliminarFilas(ids)
    }

    /** Quita de la caché los reportes borrados en la nube y devuelve sus fotos locales. */
    @Transaction
    suspend fun aplicarEliminacionesRemotas(ids: List<String>): List<String> {
        if (ids.isEmpty()) return emptyList()
        val fotos = obtenerFotosLocales(ids)
        eliminarVarios(ids)
        return fotos
    }

    @Upsert
    suspend fun guardar(bache: BacheEntity)

    @Upsert
    suspend fun guardarTodos(baches: List<BacheEntity>)

    @Query("UPDATE baches SET syncStatus = 'SINCRONIZADO', syncError = NULL, fotoUrl = :fotoUrl WHERE id = :id")
    suspend fun marcarSincronizado(id: String, fotoUrl: String?)

    @Query("UPDATE baches SET syncStatus = 'ERROR', syncError = :error WHERE id = :id")
    suspend fun marcarError(id: String, error: String)

    suspend fun eliminar(id: String) = eliminarVarios(listOf(id))

    /**
     * Mezcla registros que llegan de la nube con la caché local.
     * Regla de conflicto: un cambio local aún no subido (PENDIENTE/ERROR) gana;
     * en cualquier otro caso gana el servidor, conservando los datos solo-locales.
     */
    @Transaction
    suspend fun mezclarDesdeRemoto(remotos: List<BacheEntity>) {
        val aGuardar = remotos.mapNotNull { remoto ->
            val local = obtenerPorId(remoto.id)
            when {
                local == null -> remoto
                local.eliminacionPendiente -> null
                local.syncStatus != SyncStatus.SINCRONIZADO -> null
                else -> remoto.copy(
                    fotoLocalPath = local.fotoLocalPath,
                    esPropio = local.esPropio || remoto.esPropio,
                    precisionMetros = remoto.precisionMetros ?: local.precisionMetros,
                )
            }
        }
        if (aGuardar.isNotEmpty()) guardarTodos(aGuardar)
    }
}

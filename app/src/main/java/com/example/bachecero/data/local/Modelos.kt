package com.example.bachecero.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.io.File

enum class Severidad(val etiqueta: String) {
    LEVE("Leve"),
    MODERADO("Moderado"),
    GRAVE("Grave");

    companion object {
        fun desde(valor: String?): Severidad =
            entries.firstOrNull { it.name.equals(valor, ignoreCase = true) } ?: MODERADO
    }
}

/** Estatus de atención. Lo actualiza la autoridad / moderador desde el backend. */
enum class EstatusBache(val etiqueta: String) {
    REPORTADO("Reportado"),
    EN_REVISION("En revisión"),
    EN_REPARACION("En reparación"),
    REPARADO("Reparado");

    companion object {
        fun desde(valor: String?): EstatusBache =
            entries.firstOrNull { it.name.equals(valor, ignoreCase = true) } ?: REPORTADO
    }
}

/** Estado de sincronización del registro local respecto a la nube (patrón offline-first). */
enum class SyncStatus { PENDIENTE, SINCRONIZADO, ERROR }

/**
 * Tabla local de Room. Es la ÚNICA fuente de verdad para la UI:
 * los reportes nuevos se guardan aquí primero y los datos de la nube se
 * cachean aquí al sincronizar.
 */
@Entity(
    tableName = "baches",
    indices = [Index("syncStatus"), Index("creadoEn")]
)
data class BacheEntity(
    @PrimaryKey val id: String,
    val descripcion: String,
    val severidad: Severidad,
    val latitud: Double,
    val longitud: Double,
    val precisionMetros: Float?,
    val direccion: String?,
    val municipio: String?,
    val estado: String?,
    /** Ruta de la foto en el almacenamiento interno (solo existe en el dispositivo que reportó). */
    val fotoLocalPath: String?,
    /** URL pública de la foto en el bucket multimedia. */
    val fotoUrl: String?,
    val estatus: EstatusBache,
    val autor: String?,
    val esPropio: Boolean,
    val creadoEn: Long,
    val actualizadoEn: Long,
    val syncStatus: SyncStatus,
    val syncError: String? = null,
    /** El usuario lo borró: queda oculto hasta confirmar el borrado en la nube. */
    @ColumnInfo(defaultValue = "0") val eliminacionPendiente: Boolean = false,
) {
    /** Fuente de imagen preferida: archivo local si existe, si no la URL remota (cacheada por Coil). */
    val fotoModelo: Any?
        get() = fotoLocalPath?.let { File(it) }?.takeIf { it.exists() } ?: fotoUrl

    companion object {
        /** Reporte recién creado en este dispositivo: inicia PENDIENTE de sincronizar con la nube. */
        fun nuevoReporte(
            id: String,
            descripcion: String,
            severidad: Severidad,
            latitud: Double,
            longitud: Double,
            precisionMetros: Float?,
            direccion: String?,
            municipio: String?,
            estado: String?,
            fotoLocalPath: String,
            autor: String?,
            ahora: Long = System.currentTimeMillis(),
        ) = BacheEntity(
            id = id,
            descripcion = descripcion.trim(),
            severidad = severidad,
            latitud = latitud,
            longitud = longitud,
            precisionMetros = precisionMetros,
            direccion = direccion,
            municipio = municipio,
            estado = estado,
            fotoLocalPath = fotoLocalPath,
            fotoUrl = null,
            estatus = EstatusBache.REPORTADO,
            autor = autor?.ifBlank { null },
            esPropio = true,
            creadoEn = ahora,
            actualizadoEn = ahora,
            syncStatus = SyncStatus.PENDIENTE,
        )
    }
}

/**
 * Historial de atención de un reporte (tabla `bache_eventos` en la nube).
 * Los eventos son inmutables: se descargan de forma incremental por [id] y solo se leen.
 */
@Entity(tableName = "bache_eventos", indices = [Index("bacheId")])
data class BacheEventoEntity(
    @PrimaryKey val id: Long,
    val bacheId: String,
    val estatus: EstatusBache,
    val nota: String?,
    /** Nombre público de la dependencia que hizo el cambio. */
    val autor: String?,
    val creadoEn: Long,
)

/** Funcionario con sesión iniciada (registro activo en la tabla `autoridades`). */
data class Autoridad(val nombre: String)

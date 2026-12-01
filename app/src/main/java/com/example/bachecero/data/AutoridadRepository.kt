package com.example.bachecero.data

import com.example.bachecero.data.local.Autoridad
import com.example.bachecero.data.local.EstatusBache
import com.example.bachecero.data.local.Preferencias
import com.example.bachecero.data.remote.HttpException
import com.example.bachecero.data.remote.SupabaseDataSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Error de una acción de autoridad, ya clasificado para mostrarlo al usuario. */
class FalloAutoridad(val motivo: Motivo, causa: Throwable? = null) : Exception(motivo.name, causa) {
    enum class Motivo {
        CREDENCIALES, NO_ES_AUTORIDAD, SIN_CAMBIOS,
        SESION_EXPIRADA, NO_ENCONTRADO, SIN_CONEXION, SERVIDOR,
    }
}

/**
 * Acciones de funcionarios. A diferencia de los reportes ciudadanos (offline-first), estas
 * operaciones son en línea: el servidor debe validar la cuenta en el momento
 * y la persona necesita saber si el cambio se aplicó. Después se sincroniza para que el nuevo
 * estatus y el evento del historial lleguen a Room.
 */
class AutoridadRepository(
    private val preferencias: Preferencias,
    private val remoto: SupabaseDataSource,
    private val bacheRepository: BacheRepository,
) {
    val sesion: Flow<Autoridad?> = preferencias.autoridad
    private val mutexToken = Mutex()

    suspend fun iniciarSesion(correo: String, contrasena: String): Autoridad = traducirErrores {
        val tokens = try {
            remoto.iniciarSesion(correo, contrasena)
        } catch (e: HttpException) {
            if (e.codigo == 400 || e.codigo == 401) throw FalloAutoridad(FalloAutoridad.Motivo.CREDENCIALES, e)
            throw e
        }
        val autoridad = remoto.miAutoridad(tokens.access)
        if (autoridad == null) {
            runCatching { remoto.cerrarSesion(tokens.access) }
            throw FalloAutoridad(FalloAutoridad.Motivo.NO_ES_AUTORIDAD)
        }
        preferencias.guardarSesionAutoridad(tokens, autoridad)
        autoridad
    }

    /** Cierra la sesión local siempre; la revocación en el servidor es de mejor esfuerzo. */
    suspend fun cerrarSesion() {
        val tokens = preferencias.tokensAutoridad()
        preferencias.borrarSesionAutoridad()
        if (tokens != null && tokens.vigente()) runCatching { remoto.cerrarSesion(tokens.access) }
    }

    suspend fun atender(bacheId: String, estatus: EstatusBache, nota: String?) = traducirErrores {
        try {
            remoto.atenderBache(tokenVigente(), bacheId, estatus, nota)
        } catch (e: HttpException) {
            if (e.codigo != 401) throw e
            // Token revocado o vencido antes de tiempo: se renueva una vez y se reintenta.
            remoto.atenderBache(tokenVigente(forzarRenovacion = true), bacheId, estatus, nota)
        }
        bacheRepository.sincronizarAhora()
    }

    private suspend fun tokenVigente(forzarRenovacion: Boolean = false): String = mutexToken.withLock {
        val tokens = preferencias.tokensAutoridad()
            ?: throw FalloAutoridad(FalloAutoridad.Motivo.SESION_EXPIRADA)
        if (!forzarRenovacion && tokens.vigente()) return tokens.access
        val nuevos = try {
            remoto.renovarSesion(tokens.refresh)
        } catch (e: HttpException) {
            if (e.esPermanente) {
                preferencias.borrarSesionAutoridad()
                throw FalloAutoridad(FalloAutoridad.Motivo.SESION_EXPIRADA, e)
            }
            throw e
        }
        preferencias.guardarTokensAutoridad(nuevos)
        nuevos.access
    }

    private inline fun <T> traducirErrores(bloque: () -> T): T = try {
        bloque()
    } catch (e: FalloAutoridad) {
        throw e
    } catch (e: HttpException) {
        val mensaje = e.mensajeServidor.orEmpty()
        val motivo = when {
            "no_autorizado" in mensaje -> FalloAutoridad.Motivo.NO_ES_AUTORIDAD
            "sin_cambios" in mensaje -> FalloAutoridad.Motivo.SIN_CAMBIOS
            "reporte_no_encontrado" in mensaje -> FalloAutoridad.Motivo.NO_ENCONTRADO
            e.codigo == 401 -> FalloAutoridad.Motivo.SESION_EXPIRADA
            else -> FalloAutoridad.Motivo.SERVIDOR
        }
        throw FalloAutoridad(motivo, e)
    } catch (e: IOException) {
        throw FalloAutoridad(FalloAutoridad.Motivo.SIN_CONEXION, e)
    } catch (e: org.json.JSONException) {
        throw FalloAutoridad(FalloAutoridad.Motivo.SERVIDOR, e)
    }
}

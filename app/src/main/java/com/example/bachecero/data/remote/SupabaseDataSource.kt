package com.example.bachecero.data.remote

import com.example.bachecero.BuildConfig
import com.example.bachecero.data.local.Autoridad
import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.data.local.BacheEventoEntity
import com.example.bachecero.data.local.EstatusBache
import com.example.bachecero.data.local.Severidad
import com.example.bachecero.data.local.SyncStatus
import com.example.bachecero.data.local.TokensAutoridad
import com.example.bachecero.util.Tiempo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Página de resultados del servidor + nuevo cursor de sincronización incremental. */
class PaginaRemota(val baches: List<BacheEntity>, val cursor: String?)

/** Página de ids borrados en la nube + nuevo cursor. */
class PaginaEliminados(val ids: List<String>, val cursor: String?)

/** Página del historial de atención + id del último evento recibido. */
class PaginaEventos(val eventos: List<BacheEventoEntity>, val cursor: Long?)

class HttpException(val codigo: Int, val cuerpo: String) : IOException("HTTP $codigo: $cuerpo") {
    /** 4xx (excepto 408/429) no se arreglan reintentando. */
    val esPermanente: Boolean get() = codigo in 400..499 && codigo != 408 && codigo != 429

    /** Mensaje de error de PostgREST (`message`) o de Supabase Auth (`error_code`/`msg`). */
    val mensajeServidor: String?
        get() = runCatching {
            val o = JSONObject(cuerpo)
            listOf("message", "error_code", "msg", "error").firstNotNullOfOrNull { k -> o.optString(k).ifBlank { null } }
        }.getOrNull()
}

/**
 * Backend en la nube (Supabase):
 *  - SQL: tabla Postgres `baches` expuesta vía PostgREST.
 *  - NoSQL: columna `detalles` JSONB (documento libre con metadatos del reporte).
 *  - Bucket multimedia: Supabase Storage para las fotos.
 */
class SupabaseDataSource(
    private val baseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY,
    private val bucket: String = BuildConfig.SUPABASE_BUCKET,
) {
    val estaConfigurado: Boolean get() = baseUrl.startsWith("http") && anonKey.isNotBlank()

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Llave publishable nueva (sb_publishable_...): solo va en `apikey`.
     * Llave legacy `anon` (JWT "eyJ..."): además se envía como Bearer.
     */
    private fun Request.Builder.auth(): Request.Builder = apply {
        header("apikey", anonKey)
        if (anonKey.startsWith("eyJ")) header("Authorization", "Bearer $anonKey")
    }

    /** Petición a nombre de un usuario de Supabase Auth (rol `authenticated`). */
    private fun Request.Builder.authUsuario(accessToken: String): Request.Builder = apply {
        header("apikey", anonKey)
        header("Authorization", "Bearer $accessToken")
    }

    private val tipoJson = "application/json".toMediaType()

    private fun ejecutar(request: Request): String =
        http.newCall(request).execute().use { resp ->
            val cuerpo = resp.body.string()
            if (!resp.isSuccessful) throw HttpException(resp.code, cuerpo.take(300))
            cuerpo
        }

    /** Sube la foto al bucket y devuelve su URL pública. Idempotente (x-upsert). */
    suspend fun subirFoto(id: String, archivo: File): String = withContext(Dispatchers.IO) {
        val ruta = "reportes/$id.jpg"
        val request = Request.Builder()
            .url("$baseUrl/storage/v1/object/$bucket/$ruta")
            .auth()
            .header("x-upsert", "true")
            .header("cache-control", "max-age=31536000")
            .post(archivo.asRequestBody("image/jpeg".toMediaType()))
            .build()
        ejecutar(request)
        "$baseUrl/storage/v1/object/public/$bucket/$ruta"
    }

    /** Inserta el reporte. Si ya existe (reintento) se ignora: la operación es idempotente. */
    suspend fun insertarBache(
        bache: BacheEntity,
        fotoUrl: String?,
        deviceId: String,
        detalles: JSONObject,
    ): Unit = withContext(Dispatchers.IO) {
        val json = JSONObject().apply {
            put("id", bache.id)
            put("descripcion", bache.descripcion)
            put("severidad", bache.severidad.name)
            put("latitud", bache.latitud)
            put("longitud", bache.longitud)
            put("direccion", bache.direccion ?: JSONObject.NULL)
            put("municipio", bache.municipio ?: JSONObject.NULL)
            put("estado", bache.estado ?: JSONObject.NULL)
            put("foto_url", fotoUrl ?: JSONObject.NULL)
            put("autor", bache.autor?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("device_id", deviceId)
            put("detalles", detalles)
        }
        val url = "$baseUrl/rest/v1/baches".toHttpUrl().newBuilder()
            .addQueryParameter("on_conflict", "id")
            .build()
        val request = Request.Builder()
            .url(url)
            .auth()
            .header("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        ejecutar(request)
    }

    /** Borra el reporte si pertenece a [deviceId]. Idempotente: repetirlo no tiene efecto. */
    suspend fun eliminarBache(id: String, deviceId: String): Unit = withContext(Dispatchers.IO) {
        val json = JSONObject().apply {
            put("p_id", id)
            put("p_device_id", deviceId)
        }
        val request = Request.Builder()
            .url("$baseUrl/rest/v1/rpc/eliminar_bache")
            .auth()
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        ejecutar(request)
    }

    /** Borra la foto de un reporte eliminado. Si ya no existe, no falla. */
    suspend fun eliminarFoto(id: String): Unit = withContext(Dispatchers.IO) {
        val json = JSONObject().put("prefixes", JSONArray().put("reportes/$id.jpg"))
        val request = Request.Builder()
            .url("$baseUrl/storage/v1/object/$bucket")
            .auth()
            .delete(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        ejecutar(request)
    }

    /** Descarga los ids de reportes borrados después de [cursor]. */
    suspend fun descargarEliminados(cursor: String?, limite: Int): PaginaEliminados =
        withContext(Dispatchers.IO) {
            val url = "$baseUrl/rest/v1/baches_eliminados".toHttpUrl().newBuilder()
                .addQueryParameter("select", "id,eliminado_en")
                .addQueryParameter("order", "eliminado_en.asc")
                .addQueryParameter("limit", limite.toString())
                .apply { if (cursor != null) addQueryParameter("eliminado_en", "gt.$cursor") }
                .build()
            val request = Request.Builder().url(url).auth().get().build()
            val arreglo = JSONArray(ejecutar(request))

            var nuevoCursor = cursor
            val ids = (0 until arreglo.length()).map { i ->
                val o = arreglo.getJSONObject(i)
                Tiempo.parseIso(o.optStringOrNull("eliminado_en"))?.let { nuevoCursor = it.toString() }
                o.getString("id")
            }
            PaginaEliminados(ids, nuevoCursor)
        }

    /** Descarga los reportes modificados después de [cursor] (sincronización incremental). */
    suspend fun descargarCambios(cursor: String?, limite: Int): PaginaRemota =
        withContext(Dispatchers.IO) {
            val url = "$baseUrl/rest/v1/baches".toHttpUrl().newBuilder()
                .addQueryParameter("select", COLUMNAS_PUBLICAS)
                .addQueryParameter("order", "actualizado_en.asc")
                .addQueryParameter("limit", limite.toString())
                .apply { if (cursor != null) addQueryParameter("actualizado_en", "gt.$cursor") }
                .build()
            val request = Request.Builder().url(url).auth().get().build()
            val arreglo = JSONArray(ejecutar(request))

            var nuevoCursor = cursor
            val baches = (0 until arreglo.length()).map { i ->
                val o = arreglo.getJSONObject(i)
                Tiempo.parseIso(o.optStringOrNull("actualizado_en"))?.let { nuevoCursor = it.toString() }
                aEntidad(o)
            }
            PaginaRemota(baches, nuevoCursor)
        }

    // ------------------------------------------------------------------
    // Autoridades: Supabase Auth + RPC atender_bache()
    // ------------------------------------------------------------------

    /** Inicia sesión con correo y contraseña (grant_type=password). */
    suspend fun iniciarSesion(correo: String, contrasena: String): TokensAutoridad = withContext(Dispatchers.IO) {
        val json = JSONObject().put("email", correo.trim()).put("password", contrasena)
        pedirTokens("password", json)
    }

    /** Renueva el access token con el refresh token (cada refresh token es de un solo uso). */
    suspend fun renovarSesion(refreshToken: String): TokensAutoridad = withContext(Dispatchers.IO) {
        pedirTokens("refresh_token", JSONObject().put("refresh_token", refreshToken))
    }

    private fun pedirTokens(tipo: String, cuerpo: JSONObject): TokensAutoridad {
        val url = "$baseUrl/auth/v1/token".toHttpUrl().newBuilder()
            .addQueryParameter("grant_type", tipo)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("apikey", anonKey)
            .post(cuerpo.toString().toRequestBody(tipoJson))
            .build()
        val o = JSONObject(ejecutar(request))
        return TokensAutoridad(
            access = o.getString("access_token"),
            refresh = o.getString("refresh_token"),
            expiraMs = System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000,
        )
    }

    /** Revoca la sesión en el servidor. */
    suspend fun cerrarSesion(accessToken: String): Unit = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/logout")
            .authUsuario(accessToken)
            .post(ByteArray(0).toRequestBody(null))
            .build()
        ejecutar(request)
    }

    /** Registro de autoridad activa de la cuenta, o null si la cuenta no es autoridad. */
    suspend fun miAutoridad(accessToken: String): Autoridad? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/rest/v1/autoridades".toHttpUrl().newBuilder()
            .addQueryParameter("select", "nombre")
            .addQueryParameter("activo", "eq.true")
            .build()
        val arreglo = JSONArray(ejecutar(Request.Builder().url(url).authUsuario(accessToken).get().build()))
        if (arreglo.length() == 0) null
        else Autoridad(arreglo.getJSONObject(0).getString("nombre"))
    }

    /** Cambia el estatus (o agrega una nota); el servidor valida que la cuenta sea autoridad. */
    suspend fun atenderBache(
        accessToken: String,
        id: String,
        estatus: EstatusBache,
        nota: String?,
    ): Unit = withContext(Dispatchers.IO) {
        val json = JSONObject()
            .put("p_id", id)
            .put("p_estatus", estatus.name)
            .put("p_nota", nota?.trim()?.ifEmpty { null } ?: JSONObject.NULL)
        val request = Request.Builder()
            .url("$baseUrl/rest/v1/rpc/atender_bache")
            .authUsuario(accessToken)
            .post(json.toString().toRequestBody(tipoJson))
            .build()
        ejecutar(request)
    }

    /** Descarga el historial de atención con id mayor que [cursor] (los eventos no cambian). */
    suspend fun descargarEventos(cursor: Long?, limite: Int): PaginaEventos = withContext(Dispatchers.IO) {
        val url = "$baseUrl/rest/v1/bache_eventos".toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,bache_id,estatus,nota,autor,creado_en")
            .addQueryParameter("order", "id.asc")
            .addQueryParameter("limit", limite.toString())
            .apply { if (cursor != null) addQueryParameter("id", "gt.$cursor") }
            .build()
        val arreglo = JSONArray(ejecutar(Request.Builder().url(url).auth().get().build()))

        var nuevoCursor = cursor
        val eventos = (0 until arreglo.length()).map { i ->
            val o = arreglo.getJSONObject(i)
            BacheEventoEntity(
                id = o.getLong("id"),
                bacheId = o.getString("bache_id"),
                estatus = EstatusBache.desde(o.optStringOrNull("estatus")),
                nota = o.optStringOrNull("nota"),
                autor = o.optStringOrNull("autor"),
                creadoEn = Tiempo.parseIso(o.optStringOrNull("creado_en"))?.toEpochMilli() ?: System.currentTimeMillis(),
            ).also { nuevoCursor = it.id }
        }
        PaginaEventos(eventos, nuevoCursor)
    }

    private fun aEntidad(o: JSONObject): BacheEntity {
        val creado = Tiempo.parseIso(o.optStringOrNull("creado_en"))?.toEpochMilli()
            ?: System.currentTimeMillis()
        val actualizado = Tiempo.parseIso(o.optStringOrNull("actualizado_en"))?.toEpochMilli() ?: creado
        val detalles = o.optJSONObject("detalles")
        return BacheEntity(
            id = o.getString("id"),
            descripcion = o.optStringOrNull("descripcion").orEmpty(),
            severidad = Severidad.desde(o.optStringOrNull("severidad")),
            latitud = o.getDouble("latitud"),
            longitud = o.getDouble("longitud"),
            precisionMetros = detalles?.optDouble("precision_m")?.takeIf { !it.isNaN() }?.toFloat(),
            direccion = o.optStringOrNull("direccion"),
            municipio = o.optStringOrNull("municipio"),
            estado = o.optStringOrNull("estado"),
            fotoLocalPath = null,
            fotoUrl = o.optStringOrNull("foto_url"),
            estatus = EstatusBache.desde(o.optStringOrNull("estatus")),
            autor = o.optStringOrNull("autor"),
            esPropio = false, // device_id no es público; la propiedad se conserva localmente
            creadoEn = creado,
            actualizadoEn = actualizado,
            syncStatus = SyncStatus.SINCRONIZADO,
        )
    }

    private companion object {
        /** Columnas con permiso de lectura pública (device_id queda oculto). */
        const val COLUMNAS_PUBLICAS = "id,descripcion,severidad,latitud,longitud,direccion,municipio," +
            "estado,foto_url,estatus,autor,detalles,creado_en,actualizado_en"
    }

    private fun JSONObject.optStringOrNull(clave: String): String? =
        if (!has(clave) || isNull(clave)) null else optString(clave).takeIf { it.isNotEmpty() }
}

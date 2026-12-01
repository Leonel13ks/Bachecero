package com.example.bachecero.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "preferencias")

/** Preferencias ligeras del usuario y metadatos de sincronización (Jetpack DataStore). */
class Preferencias(private val context: Context) {

    private object Claves {
        val ALIAS = stringPreferencesKey("alias")
        val SOLO_WIFI = booleanPreferencesKey("solo_wifi")
        val DEVICE_ID = stringPreferencesKey("device_id")
        /** Marca de agua (hora del servidor, ISO-8601) para la sincronización incremental. */
        val CURSOR_SYNC = stringPreferencesKey("cursor_sync")
        val ULTIMA_SYNC_MS = longPreferencesKey("ultima_sync_ms")
        /** Marca de agua de los reportes borrados en la nube. */
        val CURSOR_ELIMINADOS = stringPreferencesKey("cursor_eliminados")
        /** Último id descargado del historial de atención (los eventos son inmutables). */
        val CURSOR_EVENTOS = longPreferencesKey("cursor_eventos")

        // Sesión de autoridad (Supabase Auth). Vive en el almacenamiento privado de la app.
        val AUT_ACCESS = stringPreferencesKey("aut_access_token")
        val AUT_REFRESH = stringPreferencesKey("aut_refresh_token")
        val AUT_EXPIRA_MS = longPreferencesKey("aut_expira_ms")
        val AUT_NOMBRE = stringPreferencesKey("aut_nombre")
        /** Versiones anteriores guardaban la jurisdicción; solo se borran al cerrar sesión. */
        val AUT_ESTADO = stringPreferencesKey("aut_estado")
        val AUT_MUNICIPIO = stringPreferencesKey("aut_municipio")
    }

    val alias: Flow<String> = context.dataStore.data.map { it[Claves.ALIAS].orEmpty() }
    val soloWifi: Flow<Boolean> = context.dataStore.data.map { it[Claves.SOLO_WIFI] ?: false }
    val ultimaSyncMs: Flow<Long?> = context.dataStore.data.map { it[Claves.ULTIMA_SYNC_MS] }

    suspend fun guardarAlias(valor: String) {
        context.dataStore.edit { it[Claves.ALIAS] = valor.trim() }
    }

    suspend fun guardarSoloWifi(valor: Boolean) {
        context.dataStore.edit { it[Claves.SOLO_WIFI] = valor }
    }

    suspend fun cursorSync(): String? = context.dataStore.data.first()[Claves.CURSOR_SYNC]

    suspend fun guardarSync(cursor: String?, ahoraMs: Long) {
        context.dataStore.edit {
            if (cursor != null) it[Claves.CURSOR_SYNC] = cursor
            it[Claves.ULTIMA_SYNC_MS] = ahoraMs
        }
    }

    suspend fun cursorEliminados(): String? = context.dataStore.data.first()[Claves.CURSOR_ELIMINADOS]

    suspend fun guardarCursorEliminados(cursor: String) {
        context.dataStore.edit { it[Claves.CURSOR_ELIMINADOS] = cursor }
    }

    suspend fun cursorEventos(): Long? = context.dataStore.data.first()[Claves.CURSOR_EVENTOS]

    suspend fun guardarCursorEventos(cursor: Long) {
        context.dataStore.edit { it[Claves.CURSOR_EVENTOS] = cursor }
    }

    /** Funcionario con sesión iniciada en este teléfono, o null. */
    val autoridad: Flow<Autoridad?> = context.dataStore.data.map { p ->
        val nombre = p[Claves.AUT_NOMBRE]
        if (p[Claves.AUT_REFRESH] == null || nombre == null) null else Autoridad(nombre)
    }

    suspend fun tokensAutoridad(): TokensAutoridad? {
        val p = context.dataStore.data.first()
        val refresh = p[Claves.AUT_REFRESH] ?: return null
        return TokensAutoridad(p[Claves.AUT_ACCESS].orEmpty(), refresh, p[Claves.AUT_EXPIRA_MS] ?: 0L)
    }

    suspend fun guardarTokensAutoridad(tokens: TokensAutoridad) {
        context.dataStore.edit {
            it[Claves.AUT_ACCESS] = tokens.access
            it[Claves.AUT_REFRESH] = tokens.refresh
            it[Claves.AUT_EXPIRA_MS] = tokens.expiraMs
        }
    }

    suspend fun guardarSesionAutoridad(tokens: TokensAutoridad, autoridad: Autoridad) {
        context.dataStore.edit {
            it[Claves.AUT_ACCESS] = tokens.access
            it[Claves.AUT_REFRESH] = tokens.refresh
            it[Claves.AUT_EXPIRA_MS] = tokens.expiraMs
            it[Claves.AUT_NOMBRE] = autoridad.nombre
        }
    }

    suspend fun borrarSesionAutoridad() {
        context.dataStore.edit {
            listOf(Claves.AUT_ACCESS, Claves.AUT_REFRESH, Claves.AUT_NOMBRE, Claves.AUT_ESTADO, Claves.AUT_MUNICIPIO)
                .forEach(it::remove)
            it.remove(Claves.AUT_EXPIRA_MS)
        }
    }

    /** Identificador anónimo de instalación (no se recolectan datos personales). */
    suspend fun deviceId(): String {
        var id: String? = null
        context.dataStore.edit { prefs ->
            id = prefs[Claves.DEVICE_ID] ?: UUID.randomUUID().toString().also { prefs[Claves.DEVICE_ID] = it }
        }
        return id!!
    }
}

/** Tokens de Supabase Auth: [access] (JWT de corta vida) y [refresh] para renovarlo. */
data class TokensAutoridad(val access: String, val refresh: String, val expiraMs: Long) {
    fun vigente(ahoraMs: Long = System.currentTimeMillis()): Boolean =
        access.isNotEmpty() && ahoraMs < expiraMs - 60_000
}

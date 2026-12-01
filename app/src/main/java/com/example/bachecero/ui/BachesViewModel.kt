package com.example.bachecero.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bachecero.BacheCeroApp
import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.data.local.EstatusBache
import com.example.bachecero.data.local.Severidad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Filtro { TODOS, MIOS, GRAVES, SIN_REPARAR }

/** ViewModel compartido por las pestañas Reportes, Mapa y Ajustes. */
class BachesViewModel(application: Application) : AndroidViewModel(application) {

    private val app = BacheCeroApp.de(application)
    private val repo = app.repository

    val filtro = MutableStateFlow(Filtro.TODOS)

    val todos: StateFlow<List<BacheEntity>> =
        repo.baches.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filtrados: StateFlow<List<BacheEntity>> =
        combine(repo.baches, filtro) { lista, f ->
            when (f) {
                Filtro.TODOS -> lista
                Filtro.MIOS -> lista.filter { it.esPropio }
                Filtro.GRAVES -> lista.filter { it.severidad == Severidad.GRAVE }
                Filtro.SIN_REPARAR -> lista.filter { it.estatus != EstatusBache.REPARADO }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pendientes: StateFlow<Int> =
        repo.pendientes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val sincronizando: StateFlow<Boolean> =
        app.syncScheduler.sincronizando.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val alias = app.preferencias.alias
    val soloWifi = app.preferencias.soloWifi
    val ultimaSyncMs = app.preferencias.ultimaSyncMs
    val backendConfigurado: Boolean get() = repo.backendConfigurado

    val autoridad = app.autoridadRepository.sesion

    /** Lanza [com.example.bachecero.data.FalloAutoridad] si falla. */
    suspend fun iniciarSesionAutoridad(correo: String, contrasena: String) =
        app.autoridadRepository.iniciarSesion(correo, contrasena)

    fun cerrarSesionAutoridad() {
        viewModelScope.launch { app.autoridadRepository.cerrarSesion() }
    }

    fun sincronizar() {
        viewModelScope.launch { repo.sincronizarAhora() }
    }

    fun guardarAlias(valor: String) {
        viewModelScope.launch { app.preferencias.guardarAlias(valor) }
    }

    fun cambiarSoloWifi(valor: Boolean) {
        viewModelScope.launch {
            app.preferencias.guardarSoloWifi(valor)
            app.syncScheduler.programarPeriodica(valor)
        }
    }
}

package com.example.bachecero.ui.reporte

import android.annotation.SuppressLint
import android.app.Application
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.bachecero.BacheCeroApp
import com.example.bachecero.R
import com.example.bachecero.data.local.Severidad
import com.example.bachecero.util.Fotos
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

data class Punto(val lat: Double, val lon: Double, val precisionMetros: Float?)

data class DireccionInfo(val texto: String?, val municipio: String?, val estado: String?)

sealed interface EventoReporte {
    data class Mensaje(val resId: Int) : EventoReporte
    data object Guardado : EventoReporte
}

class ReporteViewModel(application: Application, private val estado: SavedStateHandle) :
    AndroidViewModel(application) {

    private val app = BacheCeroApp.de(application)

    /** El id se genera al abrir la pantalla: sirve de nombre de la foto y de llave primaria (UUID). */
    val id: String = estado.get<String>(CLAVE_ID) ?: UUID.randomUUID().toString().also { estado[CLAVE_ID] = it }

    private val _foto = MutableStateFlow(estado.get<String>(CLAVE_FOTO)?.let(::File)?.takeIf { it.exists() })
    val foto: StateFlow<File?> = _foto

    private val _procesandoFoto = MutableStateFlow(false)
    val procesandoFoto: StateFlow<Boolean> = _procesandoFoto

    private val _punto = MutableStateFlow(
        estado.get<DoubleArray>(CLAVE_PUNTO)?.let { Punto(it[0], it[1], it[2].takeIf { p -> p >= 0 }?.toFloat()) }
    )
    val punto: StateFlow<Punto?> = _punto

    private val _direccion = MutableStateFlow<DireccionInfo?>(null)
    val direccion: StateFlow<DireccionInfo?> = _direccion

    private val _buscandoUbicacion = MutableStateFlow(false)
    val buscandoUbicacion: StateFlow<Boolean> = _buscandoUbicacion

    private val eventosCanal = Channel<EventoReporte>(Channel.BUFFERED)
    val eventos = eventosCanal.receiveAsFlow()

    private var trabajoGeocoder: Job? = null
    private var guardando = false

    init {
        _punto.value?.let { geocodificar(it) }
    }

    fun procesarFoto(uri: Uri) {
        viewModelScope.launch {
            _procesandoFoto.value = true
            try {
                val destino = File(Fotos.carpeta(app), "$id.jpg")
                val archivo = Fotos.procesar(app, uri, destino)
                estado[CLAVE_FOTO] = archivo.absolutePath
                _foto.value = null // fuerza recarga aunque la ruta sea la misma
                _foto.value = archivo
            } catch (e: Exception) {
                eventosCanal.send(EventoReporte.Mensaje(R.string.error_foto))
            } finally {
                _procesandoFoto.value = false
            }
        }
    }

    @SuppressLint("MissingPermission") // La Activity verifica el permiso antes de llamar.
    fun obtenerUbicacionActual() {
        if (_buscandoUbicacion.value) return
        viewModelScope.launch {
            _buscandoUbicacion.value = true
            val cliente = LocationServices.getFusedLocationProviderClient(app)
            val ubicacion = runCatching {
                withTimeoutOrNull(15_000) {
                    cliente.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token).await()
                } ?: cliente.lastLocation.await()
            }.getOrNull()
            _buscandoUbicacion.value = false
            if (ubicacion != null) {
                fijarPunto(ubicacion.latitude, ubicacion.longitude, ubicacion.accuracy)
            } else {
                eventosCanal.send(EventoReporte.Mensaje(R.string.ubicacion_no_disponible))
            }
        }
    }

    fun fijarPunto(lat: Double, lon: Double, precision: Float?) {
        val p = Punto(lat, lon, precision)
        _punto.value = p
        estado[CLAVE_PUNTO] = doubleArrayOf(lat, lon, precision?.toDouble() ?: -1.0)
        geocodificar(p)
    }

    /** Geocodificación inversa (dirección legible). Si no hay red simplemente queda sin dirección. */
    private fun geocodificar(p: Punto) {
        trabajoGeocoder?.cancel()
        _direccion.value = null
        if (!Geocoder.isPresent()) return
        trabajoGeocoder = viewModelScope.launch {
            val geocoder = Geocoder(app, Locale.forLanguageTag("es-MX"))
            val resultado: Address? = withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(p.lat, p.lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(direcciones: MutableList<Address>) {
                            if (cont.isActive) cont.resume(direcciones.firstOrNull())
                        }

                        override fun onError(mensaje: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            }
            _direccion.value = DireccionInfo(
                texto = resultado?.getAddressLine(0),
                municipio = resultado?.locality ?: resultado?.subAdminArea,
                estado = resultado?.adminArea,
            )
        }
    }

    fun guardar(descripcion: String, severidad: Severidad) {
        if (guardando) return
        val foto = _foto.value
        val punto = _punto.value
        val error = when {
            foto == null -> R.string.falta_foto
            punto == null -> R.string.falta_ubicacion
            descripcion.isBlank() -> R.string.falta_descripcion
            else -> null
        }
        viewModelScope.launch {
            if (error != null) {
                eventosCanal.send(EventoReporte.Mensaje(error))
                return@launch
            }
            guardando = true
            val dir = _direccion.value
            app.repository.crearReporte(
                id = id,
                descripcion = descripcion,
                severidad = severidad,
                latitud = punto!!.lat,
                longitud = punto.lon,
                precisionMetros = punto.precisionMetros,
                direccion = dir?.texto,
                municipio = dir?.municipio,
                estado = dir?.estado,
                foto = foto!!,
            )
            eventosCanal.send(EventoReporte.Guardado)
        }
    }

    /** Si el usuario abandona sin guardar, borra la foto huérfana. */
    fun descartar() {
        if (!guardando) _foto.value?.delete()
    }

    companion object {
        private const val CLAVE_ID = "id"
        private const val CLAVE_FOTO = "foto"
        private const val CLAVE_PUNTO = "punto"
    }
}

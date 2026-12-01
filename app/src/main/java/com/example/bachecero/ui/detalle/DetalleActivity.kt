package com.example.bachecero.ui.detalle

import android.content.Context
import android.content.Intent
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.RadioButton
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import com.example.bachecero.BacheCeroApp
import com.example.bachecero.R
import com.example.bachecero.data.FalloAutoridad
import com.example.bachecero.data.local.Autoridad
import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.data.local.BacheEventoEntity
import com.example.bachecero.data.local.EstatusBache
import com.example.bachecero.data.local.SyncStatus
import com.example.bachecero.databinding.ActivityDetalleBinding
import com.example.bachecero.databinding.DialogAtenderBinding
import com.example.bachecero.databinding.ItemEventoBinding
import com.example.bachecero.ui.aplicarInsets
import com.example.bachecero.ui.color
import com.example.bachecero.ui.comoEtiqueta
import com.example.bachecero.ui.configurarBasico
import com.example.bachecero.ui.marcadorSeveridad
import com.example.bachecero.ui.mensaje
import com.example.bachecero.ui.permitirGestosDentroDeScroll
import com.example.bachecero.util.Tiempo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import java.util.Locale

class DetalleActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetalleBinding
    private val repo by lazy { BacheCeroApp.de(this).repository }
    private val autoridadRepo by lazy { BacheCeroApp.de(this).autoridadRepository }
    private var marcador: Marker? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDetalleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.raiz.aplicarInsets()
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.mapa.configurarBasico(zoom = 17.0)
        binding.mapa.permitirGestosDentroDeScroll()

        val id = intent.getStringExtra(EXTRA_ID) ?: return finish()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    repo.bache(id).collect { bache ->
                        if (bache == null) finish() else mostrar(bache)
                    }
                }
                launch {
                    combine(repo.bache(id), repo.eventos(id)) { b, e -> b to e }
                        .collect { (b, eventos) -> if (b != null) mostrarHistorial(b, eventos) }
                }
                launch {
                    combine(repo.bache(id), autoridadRepo.sesion) { b, a -> b to a }
                        .collect { (b, autoridad) -> if (b != null) mostrarAccionAutoridad(b, autoridad) }
                }
            }
        }
    }

    private fun mostrar(b: BacheEntity) = with(binding) {
        foto.load(b.fotoModelo) {
            crossfade(true)
            error(R.drawable.ic_galeria)
        }
        severidad.comoEtiqueta(b.severidad.etiqueta, b.severidad.color(this@DetalleActivity))
        estatus.comoEtiqueta(b.estatus.etiqueta, b.estatus.color(this@DetalleActivity))
        direccion.text = b.direccion ?: getString(R.string.sin_direccion)
        coordenadas.text = buildString {
            append(String.format(Locale.US, "%.6f, %.6f", b.latitud, b.longitud))
            listOfNotNull(b.municipio, b.estado).takeIf { it.isNotEmpty() }?.let { append(" · ${it.joinToString(", ")}") }
        }
        descripcion.text = b.descripcion
        meta.text = "${Tiempo.formatear(b.creadoEn)} · " +
            getString(R.string.reportado_por, b.autor ?: getString(R.string.anonimo))

        val (icono, texto, color) = when (b.syncStatus) {
            SyncStatus.SINCRONIZADO -> Triple(R.drawable.ic_nube_ok, getString(R.string.sync_ok), R.color.estatus_reparado)
            SyncStatus.PENDIENTE -> Triple(R.drawable.ic_nube_pendiente, getString(R.string.sync_pendiente), R.color.estatus_reportado)
            SyncStatus.ERROR -> Triple(
                R.drawable.ic_nube_pendiente,
                getString(R.string.sync_error) + (b.syncError?.let { "\n$it" } ?: ""),
                R.color.severidad_grave,
            )
        }
        sync.text = texto
        sync.setTextColor(ContextCompat.getColor(this@DetalleActivity, color))
        sync.setCompoundDrawablesRelativeWithIntrinsicBounds(
            ContextCompat.getDrawable(this@DetalleActivity, icono)?.mutate()?.apply {
                setTint(ContextCompat.getColor(this@DetalleActivity, color))
            }, null, null, null
        )

        val punto = GeoPoint(b.latitud, b.longitud)
        marcador?.let { mapa.overlays.remove(it) }
        marcador = Marker(mapa).apply {
            position = punto
            icon = marcadorSeveridad(this@DetalleActivity, b.severidad)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setInfoWindow(null)
        }.also { mapa.overlays.add(it) }
        mapa.controller.setCenter(punto)
        mapa.invalidate()

        btnAbrirMapas.setOnClickListener {
            val uri = "geo:${b.latitud},${b.longitud}?q=${b.latitud},${b.longitud}(Bache)".toUri()
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), getString(R.string.abrir_en_mapas)))
        }
        btnCompartir.setOnClickListener {
            val lat = String.format(Locale.US, "%.6f", b.latitud)
            val lon = String.format(Locale.US, "%.6f", b.longitud)
            val texto = getString(
                R.string.compartir_texto,
                b.severidad.etiqueta.lowercase(),
                b.direccion ?: "$lat, $lon",
                b.descripcion,
                lat,
                lon,
            )
            val envio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto)
            startActivity(Intent.createChooser(envio, getString(R.string.compartir)))
        }

        btnEliminar.isVisible = b.esPropio
        btnEliminar.setOnClickListener {
            MaterialAlertDialogBuilder(this@DetalleActivity)
                .setMessage(R.string.confirmar_eliminar)
                .setNegativeButton(R.string.cancelar, null)
                .setPositiveButton(R.string.eliminar) { _, _ ->
                    lifecycleScope.launch { if (repo.eliminar(b)) finish() }
                }
                .show()
        }
    }

    /** Línea de tiempo: el alta ciudadana (dato local) seguida de los eventos de la autoridad. */
    private fun mostrarHistorial(b: BacheEntity, eventos: List<BacheEventoEntity>) = with(binding) {
        historial.removeAllViews()
        agregarEvento(
            EstatusBache.REPORTADO,
            Tiempo.formatear(b.creadoEn),
            getString(R.string.historial_reportado, b.autor ?: getString(R.string.anonimo)),
            nota = null,
        )
        eventos.forEach { e ->
            agregarEvento(e.estatus, Tiempo.formatear(e.creadoEn), e.autor ?: getString(R.string.anonimo), e.nota)
        }
        historialVacio.isVisible = eventos.isEmpty()
    }

    private fun agregarEvento(estatus: EstatusBache, fecha: String, autor: String, nota: String?) {
        val fila = ItemEventoBinding.inflate(layoutInflater, binding.historial, true)
        val color = estatus.color(this)
        fila.punto.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        fila.estatus.text = estatus.etiqueta
        fila.estatus.setTextColor(color)
        fila.meta.text = getString(R.string.evento_meta, fecha, autor)
        fila.nota.isVisible = !nota.isNullOrBlank()
        fila.nota.text = nota
    }

    /** Solo un funcionario con sesión ve el botón; el servidor vuelve a validar la cuenta. */
    private fun mostrarAccionAutoridad(b: BacheEntity, autoridad: Autoridad?) = with(binding) {
        btnAtender.isVisible = autoridad != null
        btnAtender.setOnClickListener {
            when {
                autoridad == null -> Unit
                b.syncStatus != SyncStatus.SINCRONIZADO -> avisar(getString(R.string.atender_requiere_nube))
                else -> dialogoAtender(b)
            }
        }
    }

    private fun avisar(texto: String) = Toast.makeText(this, texto, Toast.LENGTH_LONG).show()

    private fun dialogoAtender(b: BacheEntity) {
        val vista = DialogAtenderBinding.inflate(layoutInflater)
        EstatusBache.entries.forEach { estatus ->
            vista.opciones.addView(RadioButton(this).apply {
                id = View.generateViewId()
                tag = estatus
                text = estatus.etiqueta
                buttonTintList = ColorStateList.valueOf(estatus.color(this@DetalleActivity))
                isChecked = estatus == b.estatus
            })
        }
        val dialogo = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.atender_titulo)
            .setView(vista.root)
            .setNegativeButton(R.string.cancelar, null)
            .setPositiveButton(R.string.atender_aplicar, null) // se maneja abajo para no cerrar si falla
            .create()
        dialogo.setOnShowListener {
            val aplicar = dialogo.getButton(DialogInterface.BUTTON_POSITIVE)
            aplicar.setOnClickListener {
                val elegido = vista.opciones.findViewById<RadioButton>(vista.opciones.checkedRadioButtonId)
                    ?.tag as? EstatusBache ?: return@setOnClickListener
                val nota = vista.nota.text?.toString()?.trim().orEmpty()
                if (elegido == b.estatus && nota.isEmpty()) {
                    vista.campoNota.error = getString(R.string.error_sin_cambios)
                    return@setOnClickListener
                }
                vista.campoNota.error = null
                aplicar.isEnabled = false
                aplicar.setText(R.string.enviando)
                lifecycleScope.launch {
                    try {
                        autoridadRepo.atender(b.id, elegido, nota)
                        Toast.makeText(this@DetalleActivity, R.string.atender_ok, Toast.LENGTH_SHORT).show()
                        dialogo.dismiss()
                    } catch (e: FalloAutoridad) {
                        if (e.motivo == FalloAutoridad.Motivo.SESION_EXPIRADA) {
                            avisar(getString(e.motivo.mensaje()))
                            dialogo.dismiss()
                        } else {
                            vista.campoNota.error = getString(e.motivo.mensaje())
                            aplicar.isEnabled = true
                            aplicar.setText(R.string.atender_aplicar)
                        }
                    }
                }
            }
        }
        dialogo.show()
    }

    override fun onResume() {
        super.onResume()
        binding.mapa.onResume()
    }

    override fun onPause() {
        binding.mapa.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        binding.mapa.onDetach()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_ID = "id"
        fun intent(context: Context, id: String) =
            Intent(context, DetalleActivity::class.java).putExtra(EXTRA_ID, id)
    }
}

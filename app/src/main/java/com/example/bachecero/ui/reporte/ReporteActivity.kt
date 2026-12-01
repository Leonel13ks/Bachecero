package com.example.bachecero.ui.reporte

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import coil.memory.MemoryCache
import com.example.bachecero.R
import com.example.bachecero.data.local.Severidad
import com.example.bachecero.databinding.ActivityReporteBinding
import com.example.bachecero.ui.aplicarInsets
import com.example.bachecero.ui.configurarBasico
import com.example.bachecero.ui.permitirGestosDentroDeScroll
import com.example.bachecero.util.Fotos
import com.example.bachecero.util.GeoMexico
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker

class ReporteActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReporteBinding
    private val viewModel: ReporteViewModel by viewModels()
    private lateinit var pin: Marker
    private var guardado = false

    private val camara = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) viewModel.procesarFoto(Uri.fromFile(Fotos.archivoCamara(this)))
    }

    private val galeria = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.procesarFoto(uri)
    }

    private val permisoUbicacion = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultado ->
        if (resultado.values.any { it }) viewModel.obtenerUbicacionActual()
        else binding.avisoUbicacion.setText(R.string.permiso_ubicacion_negado)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityReporteBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.raiz.aplicarInsets()
        binding.toolbar.setNavigationOnClickListener { finish() }

        configurarMapa()

        binding.btnCamara.setOnClickListener {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", Fotos.archivoCamara(this))
            camara.launch(uri)
        }
        binding.btnGaleria.setOnClickListener {
            galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnMiUbicacion.setOnClickListener { pedirUbicacion() }
        binding.btnEnviar.setOnClickListener {
            val severidad = when (binding.grupoSeveridad.checkedButtonId) {
                R.id.btnLeve -> Severidad.LEVE
                R.id.btnGrave -> Severidad.GRAVE
                else -> Severidad.MODERADO
            }
            viewModel.guardar(binding.descripcion.text?.toString().orEmpty(), severidad)
        }

        if (savedInstanceState == null && viewModel.punto.value == null) pedirUbicacion()

        observar()
    }

    private fun configurarMapa() = with(binding.mapa) {
        configurarBasico(zoom = 17.0)
        permitirGestosDentroDeScroll()
        controller.setCenter(GeoPoint(GeoMexico.LAT_CDMX, GeoMexico.LON_CDMX))
        pin = Marker(this).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = ContextCompat.getDrawable(this@ReporteActivity, R.drawable.ic_lugar)?.mutate()?.apply {
                setTint(ContextCompat.getColor(this@ReporteActivity, R.color.severidad_grave))
                val d = resources.displayMetrics.density
                setBounds(0, 0, (40 * d).toInt(), (40 * d).toInt())
            }
            setInfoWindow(null)
            isEnabled = false
        }
        // Tocar el mapa mueve el pin al punto exacto del bache.
        overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                viewModel.fijarPunto(p.latitude, p.longitude, null)
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean = false
        }))
        overlays.add(pin)
    }

    private fun observar() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.foto.collect { archivo ->
                        binding.fotoPlaceholder.isVisible = archivo == null
                        if (archivo != null) {
                            binding.foto.load(archivo) {
                                memoryCacheKey(MemoryCache.Key("${archivo.path}:${archivo.lastModified()}"))
                                crossfade(true)
                            }
                        } else binding.foto.setImageDrawable(null)
                    }
                }
                launch {
                    viewModel.procesandoFoto.collect {
                        binding.progresoFoto.isVisible = it
                        binding.btnCamara.isEnabled = !it
                        binding.btnGaleria.isEnabled = !it
                    }
                }
                launch {
                    viewModel.punto.collect { p ->
                        if (p == null) return@collect
                        val gp = GeoPoint(p.lat, p.lon)
                        pin.position = gp
                        pin.isEnabled = true
                        binding.mapa.controller.animateTo(gp)
                        binding.avisoUbicacion.text = when {
                            !GeoMexico.estaEnMexico(p.lat, p.lon) -> getString(R.string.fuera_de_mexico)
                            p.precisionMetros != null ->
                                getString(R.string.precision_aprox, p.precisionMetros.toInt())
                            else -> "%.5f, %.5f".format(p.lat, p.lon)
                        }
                        binding.mapa.invalidate()
                    }
                }
                launch {
                    viewModel.direccion.collect { dir ->
                        binding.direccion.text = when {
                            viewModel.punto.value == null -> getString(R.string.buscando_ubicacion)
                            dir == null -> getString(R.string.buscando_ubicacion)
                            else -> dir.texto ?: getString(R.string.sin_direccion)
                        }
                    }
                }
                launch {
                    viewModel.buscandoUbicacion.collect { buscando ->
                        binding.btnMiUbicacion.isEnabled = !buscando
                        if (buscando) binding.direccion.setText(R.string.buscando_ubicacion)
                    }
                }
                launch {
                    viewModel.eventos.collect { evento ->
                        when (evento) {
                            is EventoReporte.Mensaje ->
                                Toast.makeText(this@ReporteActivity, evento.resId, Toast.LENGTH_SHORT).show()
                            EventoReporte.Guardado -> {
                                guardado = true
                                Toast.makeText(this@ReporteActivity, R.string.reporte_guardado, Toast.LENGTH_LONG).show()
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun pedirUbicacion() {
        val concedido = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
        if (concedido) viewModel.obtenerUbicacionActual()
        else permisoUbicacion.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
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
        if (isFinishing && !guardado) viewModel.descartar()
        binding.mapa.onDetach()
        super.onDestroy()
    }
}

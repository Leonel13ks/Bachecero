package com.example.bachecero.ui.mapa

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.databinding.FragmentMapaBinding
import com.example.bachecero.ui.BachesViewModel
import com.example.bachecero.ui.configurarBasico
import com.example.bachecero.ui.detalle.DetalleActivity
import com.example.bachecero.ui.marcadorSeveridad
import com.example.bachecero.util.GeoMexico
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

class MapaFragment : Fragment() {

    private var _binding: FragmentMapaBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BachesViewModel by activityViewModels()

    private var miUbicacion: MyLocationNewOverlay? = null
    private val marcadores = mutableListOf<Marker>()

    private val permisoUbicacion = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultado -> if (resultado.values.any { it }) activarMiUbicacion(centrar = true) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMapaBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.mapa.configurarBasico(zoom = 12.0)
        binding.mapa.controller.setCenter(GeoPoint(GeoMexico.LAT_CDMX, GeoMexico.LON_CDMX))

        if (tienePermisoUbicacion()) activarMiUbicacion(centrar = true)

        binding.btnMiUbicacion.setOnClickListener {
            if (tienePermisoUbicacion()) activarMiUbicacion(centrar = true)
            else permisoUbicacion.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.todos.collect(::dibujarMarcadores)
            }
        }
    }

    private fun dibujarMarcadores(baches: List<BacheEntity>) {
        val mapa = _binding?.mapa ?: return
        mapa.overlays.removeAll(marcadores.toSet())
        marcadores.clear()
        baches.forEach { bache ->
            marcadores += Marker(mapa).apply {
                position = GeoPoint(bache.latitud, bache.longitud)
                icon = marcadorSeveridad(requireContext(), bache.severidad)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = "${bache.severidad.etiqueta} · ${bache.estatus.etiqueta}"
                setOnMarkerClickListener { _, _ ->
                    startActivity(DetalleActivity.intent(requireContext(), bache.id))
                    true
                }
            }
        }
        mapa.overlays.addAll(marcadores)
        mapa.invalidate()
    }

    private fun tienePermisoUbicacion() =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(requireContext(), it) == PackageManager.PERMISSION_GRANTED }

    private fun activarMiUbicacion(centrar: Boolean) {
        val mapa = _binding?.mapa ?: return
        val overlay = miUbicacion ?: MyLocationNewOverlay(GpsMyLocationProvider(requireContext()), mapa).also {
            it.enableMyLocation()
            mapa.overlays.add(it)
            miUbicacion = it
        }
        if (centrar) {
            overlay.myLocation?.let { mapa.controller.animateTo(it, 16.0, 800L) }
                ?: overlay.runOnFirstFix {
                    activity?.runOnUiThread {
                        overlay.myLocation?.let { _binding?.mapa?.controller?.animateTo(it, 16.0, 800L) }
                    }
                }
        }
    }

    override fun onResume() {
        super.onResume()
        binding.mapa.onResume()
        miUbicacion?.enableMyLocation()
    }

    override fun onPause() {
        miUbicacion?.disableMyLocation()
        binding.mapa.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        binding.mapa.onDetach()
        miUbicacion = null
        marcadores.clear()
        super.onDestroyView()
        _binding = null
    }
}

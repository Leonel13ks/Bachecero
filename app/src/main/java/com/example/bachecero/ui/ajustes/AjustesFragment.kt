package com.example.bachecero.ui.ajustes

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.bachecero.R
import com.example.bachecero.data.FalloAutoridad
import com.example.bachecero.data.local.Autoridad
import com.example.bachecero.databinding.DialogLoginBinding
import com.example.bachecero.databinding.FragmentAjustesBinding
import com.example.bachecero.ui.BachesViewModel
import com.example.bachecero.ui.mensaje
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.example.bachecero.util.Tiempo
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AjustesFragment : Fragment() {

    private var _binding: FragmentAjustesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BachesViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAjustesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.estadoBackend.setText(
            if (viewModel.backendConfigurado) R.string.backend_ok else R.string.backend_no
        )
        binding.btnSincronizar.isEnabled = viewModel.backendConfigurado

        viewLifecycleOwner.lifecycleScope.launch {
            // Valores iniciales (una sola vez para no pisar lo que el usuario escribe).
            binding.alias.setText(viewModel.alias.first())
            binding.switchWifi.isChecked = viewModel.soloWifi.first()
            binding.switchWifi.setOnCheckedChangeListener { _, activo -> viewModel.cambiarSoloWifi(activo) }

            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.autoridad.collect(::mostrarAutoridad) }
                combine(viewModel.ultimaSyncMs, viewModel.sincronizando) { ms, sync -> ms to sync }
                    .collect { (ms, sync) ->
                        binding.ultimaSync.text = if (sync) getString(R.string.sincronizando)
                        else getString(R.string.ultima_sync, ms?.let(Tiempo::formatear) ?: getString(R.string.nunca))
                    }
            }
        }

        binding.btnGuardarAlias.setOnClickListener {
            viewModel.guardarAlias(binding.alias.text?.toString().orEmpty())
            Toast.makeText(requireContext(), R.string.alias_guardado, Toast.LENGTH_SHORT).show()
        }
        binding.btnSincronizar.setOnClickListener { viewModel.sincronizar() }
    }

    private fun mostrarAutoridad(autoridad: Autoridad?) = with(binding) {
        btnAutoridad.isEnabled = viewModel.backendConfigurado
        if (autoridad == null) {
            autoridadEstado.setText(R.string.autoridad_explicacion)
            btnAutoridad.setText(R.string.autoridad_iniciar)
            btnAutoridad.setOnClickListener { dialogoLogin() }
        } else {
            autoridadEstado.text = getString(R.string.autoridad_sesion, autoridad.nombre)
            btnAutoridad.setText(R.string.autoridad_cerrar)
            btnAutoridad.setOnClickListener {
                viewModel.cerrarSesionAutoridad()
                Toast.makeText(requireContext(), R.string.sesion_cerrada, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun dialogoLogin() {
        val vista = DialogLoginBinding.inflate(layoutInflater)
        val dialogo = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.autoridad_iniciar)
            .setView(vista.root)
            .setNegativeButton(R.string.cancelar, null)
            .setPositiveButton(R.string.iniciar_sesion, null) // se maneja abajo para no cerrar si falla
            .create()
        dialogo.setOnShowListener {
            val entrar = dialogo.getButton(DialogInterface.BUTTON_POSITIVE)
            entrar.setOnClickListener {
                val correo = vista.correo.text?.toString()?.trim().orEmpty()
                val contrasena = vista.contrasena.text?.toString().orEmpty()
                if (correo.isEmpty() || contrasena.isEmpty()) {
                    vista.error.setText(R.string.faltan_credenciales)
                    vista.error.isVisible = true
                    return@setOnClickListener
                }
                vista.error.isVisible = false
                entrar.isEnabled = false
                entrar.setText(R.string.enviando)
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        val autoridad = viewModel.iniciarSesionAutoridad(correo, contrasena)
                        Toast.makeText(
                            requireContext(), getString(R.string.sesion_iniciada, autoridad.nombre), Toast.LENGTH_SHORT,
                        ).show()
                        dialogo.dismiss()
                    } catch (e: FalloAutoridad) {
                        vista.error.setText(e.motivo.mensaje())
                        vista.error.isVisible = true
                        entrar.isEnabled = true
                        entrar.setText(R.string.iniciar_sesion)
                    }
                }
            }
        }
        dialogo.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

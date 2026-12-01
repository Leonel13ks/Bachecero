package com.example.bachecero.ui.lista

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.bachecero.R
import com.example.bachecero.databinding.FragmentListaBinding
import com.example.bachecero.ui.BachesViewModel
import com.example.bachecero.ui.Filtro
import com.example.bachecero.ui.detalle.DetalleActivity
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ListaFragment : Fragment() {

    private var _binding: FragmentListaBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BachesViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentListaBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val adapter = BacheAdapter { bache ->
            startActivity(DetalleActivity.intent(requireContext(), bache.id))
        }
        binding.lista.layoutManager = LinearLayoutManager(requireContext())
        binding.lista.adapter = adapter

        val chipPorFiltro = mapOf(
            Filtro.TODOS to R.id.chipTodos,
            Filtro.MIOS to R.id.chipMios,
            Filtro.GRAVES to R.id.chipGraves,
            Filtro.SIN_REPARAR to R.id.chipSinReparar,
        )
        binding.filtros.check(chipPorFiltro.getValue(viewModel.filtro.value))
        binding.filtros.setOnCheckedStateChangeListener { _, ids ->
            val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
            viewModel.filtro.value = chipPorFiltro.entries.first { it.value == id }.key
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.filtrados.collect { lista ->
                        adapter.submitList(lista)
                        binding.vacio.isVisible = lista.isEmpty()
                    }
                }
                launch {
                    combine(viewModel.todos, viewModel.pendientes) { t, p -> t.size to p }
                        .collect { (total, pendientes) ->
                            binding.resumen.text = getString(R.string.resumen_lista, total, pendientes)
                        }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

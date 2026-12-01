package com.example.bachecero

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.bachecero.databinding.ActivityMainBinding
import com.example.bachecero.ui.BachesViewModel
import com.example.bachecero.ui.ajustes.AjustesFragment
import com.example.bachecero.ui.aplicarInsets
import com.example.bachecero.ui.lista.ListaFragment
import com.example.bachecero.ui.mapa.MapaFragment
import com.example.bachecero.ui.reporte.ReporteActivity
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: BachesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // La barra inferior gestiona su propio inset inferior.
        binding.main.aplicarInsets(abajo = false)

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.accion_sincronizar) {
                viewModel.sincronizar(); true
            } else false
        }

        binding.fabReportar.setOnClickListener {
            startActivity(Intent(this, ReporteActivity::class.java))
        }

        binding.navegacion.setOnItemSelectedListener { item ->
            mostrar(item.itemId)
            true
        }
        if (savedInstanceState == null) mostrar(R.id.nav_reportes)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.sincronizando.collect { binding.progresoSync.isVisible = it }
            }
        }
    }

    private fun mostrar(itemId: Int) {
        val fragment: Fragment = when (itemId) {
            R.id.nav_mapa -> MapaFragment()
            R.id.nav_ajustes -> AjustesFragment()
            else -> ListaFragment()
        }
        binding.fabReportar.isVisible = itemId != R.id.nav_ajustes
        supportFragmentManager.beginTransaction()
            .replace(R.id.contenedor, fragment)
            .commit()
    }
}

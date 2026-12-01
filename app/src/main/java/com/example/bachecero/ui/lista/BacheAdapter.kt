package com.example.bachecero.ui.lista

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.example.bachecero.R
import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.data.local.SyncStatus
import com.example.bachecero.databinding.ItemBacheBinding
import com.example.bachecero.ui.color
import com.example.bachecero.ui.comoEtiqueta
import com.example.bachecero.util.Tiempo

class BacheAdapter(
    private val alTocar: (BacheEntity) -> Unit,
) : ListAdapter<BacheEntity, BacheAdapter.VH>(DIFF) {

    class VH(val binding: ItemBacheBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemBacheBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val bache = getItem(position)
        val ctx = holder.itemView.context
        with(holder.binding) {
            foto.load(bache.fotoModelo) {
                crossfade(true)
                placeholder(R.drawable.ic_galeria)
                error(R.drawable.ic_galeria)
            }
            severidad.comoEtiqueta(bache.severidad.etiqueta, bache.severidad.color(ctx))
            estatus.comoEtiqueta(bache.estatus.etiqueta, bache.estatus.color(ctx))
            direccion.text = bache.direccion ?: ctx.getString(R.string.sin_direccion)
            descripcion.text = bache.descripcion
            fecha.text = listOfNotNull(Tiempo.formatear(bache.creadoEn), bache.municipio).joinToString(" · ")

            val (icono, texto, color) = when (bache.syncStatus) {
                SyncStatus.SINCRONIZADO -> Triple(R.drawable.ic_nube_ok, R.string.sync_ok, R.color.estatus_reparado)
                SyncStatus.PENDIENTE -> Triple(R.drawable.ic_nube_pendiente, R.string.sync_pendiente, R.color.estatus_reportado)
                SyncStatus.ERROR -> Triple(R.drawable.ic_nube_pendiente, R.string.sync_error, R.color.severidad_grave)
            }
            iconoSync.setImageResource(icono)
            iconoSync.setColorFilter(ContextCompat.getColor(ctx, color))
            iconoSync.contentDescription = ctx.getString(texto)

            root.setOnClickListener { alTocar(bache) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<BacheEntity>() {
            override fun areItemsTheSame(a: BacheEntity, b: BacheEntity) = a.id == b.id
            override fun areContentsTheSame(a: BacheEntity, b: BacheEntity) = a == b
        }
    }
}

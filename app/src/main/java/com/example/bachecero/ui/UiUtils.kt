package com.example.bachecero.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.bachecero.R
import com.example.bachecero.data.FalloAutoridad
import com.example.bachecero.data.local.EstatusBache
import com.example.bachecero.data.local.Severidad
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay

fun Severidad.color(context: Context): Int = ContextCompat.getColor(
    context,
    when (this) {
        Severidad.LEVE -> R.color.severidad_leve
        Severidad.MODERADO -> R.color.severidad_moderado
        Severidad.GRAVE -> R.color.severidad_grave
    }
)

fun EstatusBache.color(context: Context): Int = ContextCompat.getColor(
    context,
    when (this) {
        EstatusBache.REPORTADO -> R.color.estatus_reportado
        EstatusBache.EN_REVISION -> R.color.estatus_revision
        EstatusBache.EN_REPARACION -> R.color.estatus_reparacion
        EstatusBache.REPARADO -> R.color.estatus_reparado
    }
)

/** Pinta un TextView como "etiqueta" redondeada del color indicado. */
fun TextView.comoEtiqueta(texto: String, colorFondo: Int) {
    text = texto
    background = GradientDrawable().apply {
        cornerRadius = 12f * resources.displayMetrics.density
        setColor(colorFondo)
    }
}

/** Marcador circular para el mapa, coloreado por severidad. */
fun marcadorSeveridad(context: Context, severidad: Severidad): GradientDrawable {
    val d = context.resources.displayMetrics.density
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(severidad.color(context))
        setStroke((3 * d).toInt(), ContextCompat.getColor(context, R.color.white))
        setSize((22 * d).toInt(), (22 * d).toInt())
    }
}

/** Aplica como padding los insets de barras del sistema (y teclado), necesario con edge-to-edge. */
fun View.aplicarInsets(arriba: Boolean = true, abajo: Boolean = true) {
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        v.updatePadding(
            left = barras.left,
            right = barras.right,
            top = if (arriba) barras.top else 0,
            bottom = if (abajo) barras.bottom else 0,
        )
        insets
    }
}

/** Evita que un ScrollView padre robe los gestos del mapa. */
@Suppress("ClickableViewAccessibility")
fun MapView.permitirGestosDentroDeScroll() {
    setOnTouchListener { v, _ ->
        v.parent.requestDisallowInterceptTouchEvent(true)
        false
    }
}

fun MapView.configurarBasico(zoom: Double) {
    setMultiTouchControls(true)
    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
    controller.setZoom(zoom)
    isTilesScaledToDpi = true
    // Atribución obligatoria según la política de uso de OpenStreetMap.
    overlays.add(CopyrightOverlay(context))
}

/** Texto para mostrar al usuario según el motivo de error de una acción de autoridad. */
fun FalloAutoridad.Motivo.mensaje(): Int = when (this) {
    FalloAutoridad.Motivo.CREDENCIALES -> R.string.error_credenciales
    FalloAutoridad.Motivo.NO_ES_AUTORIDAD -> R.string.error_no_autoridad
    FalloAutoridad.Motivo.SIN_CAMBIOS -> R.string.error_sin_cambios
    FalloAutoridad.Motivo.SESION_EXPIRADA -> R.string.error_sesion_expirada
    FalloAutoridad.Motivo.NO_ENCONTRADO -> R.string.error_no_encontrado
    FalloAutoridad.Motivo.SIN_CONEXION -> R.string.error_sin_conexion
    FalloAutoridad.Motivo.SERVIDOR -> R.string.error_servidor
}

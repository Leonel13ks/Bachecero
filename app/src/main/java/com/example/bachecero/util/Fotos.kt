package com.example.bachecero.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object Fotos {
    private const val LADO_MAXIMO = 1600
    private const val CALIDAD_JPEG = 80

    /** Carpeta privada donde viven las fotos de reportes propios (persisten offline). */
    fun carpeta(context: Context): File = File(context.filesDir, "fotos").apply { mkdirs() }

    /** Archivo temporal para la cámara (compartido vía FileProvider). */
    fun archivoCamara(context: Context): File =
        File(File(context.cacheDir, "camara").apply { mkdirs() }, "captura.jpg")

    /**
     * Decodifica, corrige orientación, reduce a [LADO_MAXIMO] px y recomprime en JPEG.
     * Al recomprimir se descartan los metadatos EXIF (incluida la ubicación GPS del archivo original).
     */
    suspend fun procesar(context: Context, origen: Uri, destino: File): File = withContext(Dispatchers.IO) {
        val fuente = ImageDecoder.createSource(context.contentResolver, origen)
        val bitmap = ImageDecoder.decodeBitmap(fuente) { decoder, info, _ ->
            val (w, h) = info.size.width to info.size.height
            val escala = minOf(1f, LADO_MAXIMO.toFloat() / maxOf(w, h))
            decoder.setTargetSize((w * escala).toInt().coerceAtLeast(1), (h * escala).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val temporal = File(destino.parentFile, destino.name + ".tmp")
        temporal.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, CALIDAD_JPEG, it) }
        bitmap.recycle()
        if (!temporal.renameTo(destino)) {
            temporal.copyTo(destino, overwrite = true)
            temporal.delete()
        }
        destino
    }
}

package com.example.bachecero

import com.example.bachecero.data.local.BacheEntity
import com.example.bachecero.data.local.EstatusBache
import com.example.bachecero.data.local.Severidad
import com.example.bachecero.data.local.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Paso 3 (Subtema 5.2.2): verificación de la lógica de dominio antes de empaquetar. */
class ExampleUnitTest {

    private fun nuevoBache(descripcion: String = "Bache en Av. Té 950", autor: String? = "") =
        BacheEntity.nuevoReporte(
            id = UUID.randomUUID().toString(),
            descripcion = descripcion,
            severidad = Severidad.GRAVE,
            latitud = 19.3953,
            longitud = -99.0914,
            precisionMetros = 8f,
            direccion = null,
            municipio = "Iztacalco",
            estado = "Ciudad de México",
            fotoLocalPath = "/data/user/0/fotos/bache.jpg",
            autor = autor,
            ahora = 1_000L,
        )

    @Test
    fun nuevoBache_iniciaNoSincronizadoConIdValido() {
        val bache = nuevoBache()
        assertEquals("Un bache nuevo debe iniciar pendiente de sincronizar", SyncStatus.PENDIENTE, bache.syncStatus)
        assertTrue("El UUID generado no debe estar vacío", bache.id.isNotBlank())
        assertEquals(bache.id, UUID.fromString(bache.id).toString())
    }

    @Test
    fun nuevoBache_esPropioReportadoYSinFotoRemota() {
        val bache = nuevoBache()
        assertTrue(bache.esPropio)
        assertEquals(EstatusBache.REPORTADO, bache.estatus)
        assertNull("La URL pública solo existe después de subir al bucket", bache.fotoUrl)
        assertFalse(bache.eliminacionPendiente)
        assertEquals(bache.creadoEn, bache.actualizadoEn)
    }

    @Test
    fun nuevoBache_normalizaDescripcionYAlias() {
        assertEquals("Bache profundo", nuevoBache(descripcion = "  Bache profundo \n").descripcion)
        assertNull("Alias vacío = reporte anónimo", nuevoBache(autor = "  ").autor)
        assertEquals("Leo", nuevoBache(autor = "Leo").autor)
    }
}

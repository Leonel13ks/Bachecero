package com.example.bachecero

import com.example.bachecero.data.local.EstatusBache
import com.example.bachecero.data.local.Severidad
import com.example.bachecero.util.GeoMexico
import com.example.bachecero.util.Tiempo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class UtilidadesTest {

    @Test
    fun parseIso_aceptaFormatoPostgrest() {
        val instante = Tiempo.parseIso("2026-11-14T20:01:02.123456+00:00")
        assertEquals(Instant.parse("2026-11-14T20:01:02.123456Z"), instante)
    }

    @Test
    fun parseIso_aceptaZonaMexico() {
        val instante = Tiempo.parseIso("2026-11-14T14:00:00-06:00")
        assertEquals(Instant.parse("2026-11-14T20:00:00Z"), instante)
    }

    @Test
    fun parseIso_valoresInvalidos() {
        assertNull(Tiempo.parseIso(null))
        assertNull(Tiempo.parseIso(""))
        assertNull(Tiempo.parseIso("ayer"))
    }

    @Test
    fun cursorSync_seSerializaSinSignoMas() {
        // El cursor se envía como query param; con "Z" evitamos problemas de codificación del "+".
        val cursor = Tiempo.parseIso("2026-11-14T20:01:02+00:00").toString()
        assertEquals("2026-11-14T20:01:02Z", cursor)
    }

    @Test
    fun geoMexico_ciudadesMexicanas() {
        assertTrue(GeoMexico.estaEnMexico(GeoMexico.LAT_CDMX, GeoMexico.LON_CDMX))
        assertTrue(GeoMexico.estaEnMexico(20.6597, -103.3496)) // Guadalajara
        assertTrue(GeoMexico.estaEnMexico(25.6866, -100.3161)) // Monterrey
        assertTrue(GeoMexico.estaEnMexico(21.1619, -86.8515)) // Cancún
        assertTrue(GeoMexico.estaEnMexico(32.5149, -117.0382)) // Tijuana
    }

    @Test
    fun geoMexico_fueraDeMexico() {
        assertFalse(GeoMexico.estaEnMexico(40.4168, -3.7038)) // Madrid
        assertFalse(GeoMexico.estaEnMexico(0.0, 0.0))
    }

    @Test
    fun enums_toleranValoresDesconocidos() {
        assertEquals(Severidad.GRAVE, Severidad.desde("grave"))
        assertEquals(Severidad.MODERADO, Severidad.desde("???"))
        assertEquals(EstatusBache.REPARADO, EstatusBache.desde("REPARADO"))
        assertEquals(EstatusBache.REPORTADO, EstatusBache.desde(null))
    }
}

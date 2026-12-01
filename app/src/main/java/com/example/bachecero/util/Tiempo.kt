package com.example.bachecero.util

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Tiempo {
    private val formato = DateTimeFormatter
        .ofPattern("d MMM yyyy, HH:mm", Locale.forLanguageTag("es-MX"))
        .withZone(ZoneId.systemDefault())

    /** Acepta timestamps de Postgres/PostgREST ("2026-11-14T20:01:02.123456+00:00") o con "Z". */
    fun parseIso(valor: String?): Instant? {
        if (valor.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(valor).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(valor) }.getOrNull()
    }

    fun formatear(ms: Long): String = formato.format(Instant.ofEpochMilli(ms))
}

object GeoMexico {
    /** Centro de referencia: Zócalo de la CDMX. */
    const val LAT_CDMX = 19.4326
    const val LON_CDMX = -99.1332

    /** Caja aproximada que contiene el territorio nacional. */
    fun estaEnMexico(lat: Double, lon: Double): Boolean =
        lat in 14.3..32.8 && lon in -118.5..-86.6
}

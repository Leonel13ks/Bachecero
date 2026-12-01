package com.example.bachecero

import com.example.bachecero.data.local.TokensAutoridad
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoridadTest {

    @Test
    fun token_seRenuevaUnMinutoAntesDeVencer() {
        val ahora = 1_000_000L
        assertTrue(TokensAutoridad("a", "r", ahora + 120_000).vigente(ahora))
        assertFalse(TokensAutoridad("a", "r", ahora + 30_000).vigente(ahora))
        assertFalse(TokensAutoridad("", "r", ahora + 120_000).vigente(ahora))
    }
}

package com.futebadosparcas.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SecurityCenterModelsTest {

    @Test
    fun `score de seguranca espelha pesos do backend`() {
        val base = SecurityScoreBreakdown(pqcActive = true)
        assertEquals(20, base.computeScore())

        val withPasskey = base.copy(emailVerified = true, passkey = true)
        assertEquals(55, withPasskey.computeScore())

        val full = SecurityScoreBreakdown(
            pqcActive = true,
            emailVerified = true,
            multipleProviders = true,
            cpfVerified = true,
            passkey = true,
            mfaEnabled = true
        )
        assertEquals(100, full.computeScore())
    }

    @Test
    fun `postura pos-quantica declara padroes NIST FIPS 203 e 204`() {
        val posture = PqcPosture()
        assertTrue(posture.enabled)
        assertEquals("X25519-ML-KEM-768-AES-256-GCM", posture.kemAlgorithm)
        assertEquals("HYBRID-ED25519-ML-DSA-65", posture.sigAlgorithm)
        assertEquals(listOf("NIST-FIPS-203", "NIST-FIPS-204"), posture.standards)
    }
}

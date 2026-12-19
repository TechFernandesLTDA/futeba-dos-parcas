package com.futebadosparcas.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class PasskeySummary(
    val credentialId: String = "",
    val deviceName: String = "",
    val platform: String = "web",
    val backedUp: Boolean = false,
    val createdAt: String = "",
    val lastUsedAt: String = ""
)

@Serializable
data class ActiveSessionSummary(
    val sessionId: String = "",
    val platform: String = "web",
    val deviceLabel: String = "",
    val authMethod: String = "firebase",
    val lastSeenAt: String = "",
    val revoked: Boolean = false
)

@Serializable
data class HybridPqcSignatureDto(
    val alg: String = "",
    val standard: String = "NIST-FIPS-204",
    val keyId: String = "",
    val payloadHashSha256: String = "",
    val ed25519Sig: String = "",
    val mlDsa65Sig: String = "",
    val signedAt: String = ""
)

@Serializable
data class SecurityAuditEvent(
    val id: String = "",
    val eventType: String = "",
    val occurredAt: String = "",
    val canonicalPayload: String = "",
    val signature: HybridPqcSignatureDto? = null
)

@Serializable
data class PqcPublicKeyBundle(
    val keyId: String = "",
    val kemAlgorithm: String = "X25519-ML-KEM-768-AES-256-GCM",
    val sigAlgorithm: String = "HYBRID-ED25519-ML-DSA-65",
    val standards: List<String> = listOf("NIST-FIPS-203", "NIST-FIPS-204"),
    val x25519PublicKey: String = "",
    val mlKem768PublicKey: String = "",
    val ed25519PublicKey: String = "",
    val mlDsa65PublicKey: String = ""
)

@Serializable
data class PqcPosture(
    val enabled: Boolean = true,
    val kemAlgorithm: String = "X25519-ML-KEM-768-AES-256-GCM",
    val sigAlgorithm: String = "HYBRID-ED25519-ML-DSA-65",
    val standards: List<String> = listOf("NIST-FIPS-203", "NIST-FIPS-204"),
    val publicKeys: PqcPublicKeyBundle = PqcPublicKeyBundle()
)

@Serializable
data class SecurityScoreBreakdown(
    val passkey: Boolean = false,
    val mfaEnabled: Boolean = false,
    val multipleProviders: Boolean = false,
    val emailVerified: Boolean = false,
    val cpfVerified: Boolean = false,
    val pqcActive: Boolean = true
) {
    /**
     * Espelha `calculateSecurityScore` do backend (`functions/src/auth/session-security.ts`).
     */
    fun computeScore(): Int {
        var score = 0
        if (pqcActive) score += 20
        if (emailVerified) score += 10
        if (multipleProviders) score += 10
        if (cpfVerified) score += 10
        if (passkey) score += 25
        if (mfaEnabled) score += 25
        return score.coerceAtMost(100)
    }
}

@Serializable
data class SecurityCenterState(
    val securityScore: Int = 20,
    val breakdown: SecurityScoreBreakdown = SecurityScoreBreakdown(),
    val passkeys: List<PasskeySummary> = emptyList(),
    val mfaEnabled: Boolean = false,
    val recoveryCodesRemaining: Int = 0,
    val activeSessions: List<ActiveSessionSummary> = emptyList(),
    val recentEvents: List<SecurityAuditEvent> = emptyList(),
    val pqcPosture: PqcPosture = PqcPosture()
)

@Serializable
data class TotpEnrollmentResult(
    val otpauthUri: String = "",
    val manualSecret: String = "",
    val issuer: String = "Futeba dos Parças"
)

@Serializable
data class TotpConfirmResult(
    val enabled: Boolean = false,
    val recoveryCodes: List<String> = emptyList(),
    val enabledAt: String = ""
)

@Serializable
data class PasskeyChallengeResult(
    val challengeId: String = "",
    val optionsJson: String = ""
)

@Serializable
data class PasskeyAuthResult(
    val verified: Boolean = false,
    val uid: String = "",
    val customToken: String = "",
    val sessionId: String = ""
)

@Serializable
data class SecurityReceiptVerificationResult(
    val eventId: String = "",
    val valid: Boolean = false,
    val alg: String = "",
    val standard: String = "NIST-FIPS-204",
    val payloadHashSha256: String = "",
    val verifiedAt: String = ""
)

@Serializable
data class RevokeSessionsResult(
    val revoked: Boolean = false,
    val revokedCount: Int = 0,
    val revokedAt: String = ""
)

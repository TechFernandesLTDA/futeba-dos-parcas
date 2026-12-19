package com.futebadosparcas.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.compose.auth.SocialAuthBridge
import com.futebadosparcas.compose.auth.SocialAuthHolder
import com.futebadosparcas.compose.auth.SocialAuthOutcome
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.cancel
import com.futebadosparcas.compose.resources.cd_back
import com.futebadosparcas.domain.model.ActiveSessionSummary
import com.futebadosparcas.domain.model.PasskeySummary
import com.futebadosparcas.domain.model.SecurityAuditEvent
import com.futebadosparcas.domain.model.SecurityCenterState
import com.futebadosparcas.domain.model.SecurityReceiptVerificationResult
import com.futebadosparcas.domain.model.TotpEnrollmentResult
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.getPlatformName
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

internal const val SECURITY_PQC_BADGE_TITLE =
    "Proteção Pós-Quântica Ativa"

internal const val SECURITY_PQC_BADGE_SUBTITLE =
    "NIST FIPS 203 ML-KEM-768 + FIPS 204 ML-DSA-65"

internal fun securityScoreLevelLabel(score: Int): String = when {
    score >= 90 -> "Proteção máxima"
    score >= 70 -> "Proteção forte"
    score >= 45 -> "Proteção intermediária"
    else -> "Ação recomendada"
}

internal fun isValidTotpCode(code: String): Boolean {
    val digits = code.trim()
    return digits.length == 6 && digits.all { it.isDigit() }
}

private fun securityPlatformKey(): String =
    if (getPlatformName() == "iOS") "ios" else "android"

private fun defaultPasskeyDeviceLabel(): String =
    if (getPlatformName() == "iOS") "iPhone / iPad" else "Android"

@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SecurityCenterRouteScreen(
    authRepository: AuthRepository?,
    socialAuthBridge: SocialAuthBridge? = SocialAuthHolder.bridge,
    onNavigateBack: () -> Unit,
    onOpenConnectedAccounts: (() -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var refreshTick by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableStateOf<SecurityCenterState?>(null) }

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    // Biometria local
    var biometricVerified by remember { mutableStateOf(false) }
    var isCheckingBiometrics by remember { mutableStateOf(false) }

    // Passkeys
    var passkeyDeviceName by rememberSaveable { mutableStateOf(defaultPasskeyDeviceLabel()) }
    var isCreatingPasskey by remember { mutableStateOf(false) }
    var revokingPasskeyId by remember { mutableStateOf<String?>(null) }
    var pendingRevokePasskey by remember { mutableStateOf<PasskeySummary?>(null) }

    // 2FA TOTP
    var pendingEnrollment by remember { mutableStateOf<TotpEnrollmentResult?>(null) }
    var totpConfirmCode by rememberSaveable { mutableStateOf("") }
    var totpActionCode by rememberSaveable { mutableStateOf("") }
    var oneTimeRecoveryCodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var isTotpBusy by remember { mutableStateOf(false) }
    var showDisableTotpDialog by remember { mutableStateOf(false) }

    // Sessões
    var isRevokingSessions by remember { mutableStateOf(false) }
    var showRevokeSessionsDialog by remember { mutableStateOf(false) }

    // Recibos de auditoria PQC
    var verifyingEventId by remember { mutableStateOf<String?>(null) }
    val receiptResults = remember { mutableStateMapOf<String, SecurityReceiptVerificationResult>() }

    fun showFeedback(message: String, isError: Boolean = false) {
        statusMessage = message
        statusIsError = isError
    }

    LaunchedEffect(authRepository, refreshTick) {
        if (authRepository == null) {
            isLoading = false
            loadError = "Central de Segurança indisponível neste ambiente."
            return@LaunchedEffect
        }
        isLoading = true
        loadError = null
        authRepository.getSecurityCenterState().fold(
            onSuccess = { loaded ->
                state = loaded
                isLoading = false
            },
            onFailure = { error ->
                loadError = FirestoreErrorMapper.toUserMessage(
                    error.message,
                    "carregar a Central de Segurança"
                )
                isLoading = false
            }
        )
    }

    // Diálogo: revogar Passkey
    pendingRevokePasskey?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRevokePasskey = null },
            title = { Text("Revogar passkey?") },
            text = {
                Text(
                    "O dispositivo \"${target.deviceName.ifBlank { "Passkey" }}\" não poderá mais entrar usando esta chave."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val repo = authRepository ?: return@Button
                        val credId = target.credentialId
                        pendingRevokePasskey = null
                        revokingPasskeyId = credId
                        scope.launch {
                            try {
                                repo.revokeUserPasskey(credId).fold(
                                    onSuccess = {
                                        showFeedback("Passkey revogada com sucesso.")
                                        refreshTick += 1
                                    },
                                    onFailure = { err ->
                                        showFeedback(
                                            FirestoreErrorMapper.toUserMessage(err.message, "revogar passkey"),
                                            isError = true
                                        )
                                    }
                                )
                            } finally {
                                revokingPasskeyId = null
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Revogar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRevokePasskey = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }

    // Diálogo: desativar 2FA TOTP
    if (showDisableTotpDialog) {
        AlertDialog(
            onDismissRequest = { showDisableTotpDialog = false },
            title = { Text("Desativar 2FA TOTP?") },
            text = {
                Text("Sua conta perderá a proteção adicional do aplicativo autenticador. Confirme usando o código de 6 dígitos informado.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        val repo = authRepository ?: return@Button
                        val code = totpActionCode.trim()
                        showDisableTotpDialog = false
                        isTotpBusy = true
                        scope.launch {
                            try {
                                repo.disableTotpMfa(code).fold(
                                    onSuccess = {
                                        totpActionCode = ""
                                        oneTimeRecoveryCodes = emptyList()
                                        showFeedback("2FA TOTP desativado.")
                                        refreshTick += 1
                                    },
                                    onFailure = { err ->
                                        showFeedback(
                                            FirestoreErrorMapper.toUserMessage(err.message, "desativar 2FA"),
                                            isError = true
                                        )
                                    }
                                )
                            } finally {
                                isTotpBusy = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Desativar 2FA")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisableTotpDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }

    // Diálogo: encerrar todas as outras sessões
    if (showRevokeSessionsDialog) {
        AlertDialog(
            onDismissRequest = { showRevokeSessionsDialog = false },
            title = { Text("Encerrar outras sessões?") },
            text = {
                Text("Todos os demais aparelhos e navegadores conectados à sua conta precisarão fazer login novamente.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        val repo = authRepository ?: return@Button
                        showRevokeSessionsDialog = false
                        isRevokingSessions = true
                        scope.launch {
                            try {
                                repo.revokeAllOtherSessions(keepSessionId = null).fold(
                                    onSuccess = { res ->
                                        showFeedback(
                                            if (res.revokedCount > 0) {
                                                "${res.revokedCount} sessão(ões) encerrada(s) com sucesso."
                                            } else {
                                                "Nenhuma outra sessão ativa para encerrar."
                                            }
                                        )
                                        refreshTick += 1
                                    },
                                    onFailure = { err ->
                                        showFeedback(
                                            FirestoreErrorMapper.toUserMessage(err.message, "encerrar sessões"),
                                            isError = true
                                        )
                                    }
                                )
                            } finally {
                                isRevokingSessions = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Encerrar sessões")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRevokeSessionsDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = "Central de Segurança",
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.cd_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { refreshTick += 1 },
                        enabled = !isLoading
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Atualizar status de segurança"
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
                .adaptiveContentWidth(maxWidth = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!statusMessage.isNullOrBlank()) {
                    SecurityStatusBanner(
                        message = statusMessage.orEmpty(),
                        isError = statusIsError
                    )
                }

                // Selo Pós-Quântico (sempre visível para transparência criptográfica)
                PostQuantumBadgeCard(
                    kemAlgorithm = state?.pqcPosture?.kemAlgorithm ?: "X25519-ML-KEM-768-AES-256-GCM",
                    sigAlgorithm = state?.pqcPosture?.sigAlgorithm ?: "HYBRID-ED25519-ML-DSA-65",
                    keyId = state?.pqcPosture?.publicKeys?.keyId.orEmpty()
                )

                when {
                    isLoading && state == null -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.5.dp
                                )
                                Text(
                                    text = "Carregando postura de segurança...",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    loadError != null && state == null -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = loadError.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Button(
                                    onClick = { refreshTick += 1 },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Tentar novamente")
                                }
                            }
                        }
                    }
                }

                val currentState = state
                if (currentState != null) {
                    val computedScore = currentState.securityScore.coerceIn(0, 100)
                    SecurityScoreCard(
                        score = computedScore,
                        breakdown = currentState.breakdown
                    )
                }

                // Verificação biométrica Face ID / Touch ID
                BiometricsVerificationCard(
                    available = socialAuthBridge?.biometricsAvailable == true,
                    verified = biometricVerified,
                    isChecking = isCheckingBiometrics,
                    onVerify = {
                        val bridge = socialAuthBridge ?: return@BiometricsVerificationCard
                        isCheckingBiometrics = true
                        statusMessage = null
                        bridge.authenticateWithBiometrics(
                            reason = "Confirme sua identidade com Face ID ou Touch ID para validar este dispositivo."
                        ) { outcome, errorMessage ->
                            isCheckingBiometrics = false
                            when (outcome) {
                                SocialAuthOutcome.SUCCESS -> {
                                    biometricVerified = true
                                    showFeedback("Identidade confirmada por biometria nativa.")
                                }
                                SocialAuthOutcome.CANCELLED -> Unit
                                SocialAuthOutcome.FAILED -> {
                                    showFeedback(
                                        errorMessage ?: "Não foi possível confirmar por biometria.",
                                        isError = true
                                    )
                                }
                            }
                        }
                    }
                )

                // Passkeys (FIDO2 / WebAuthn)
                if (currentState != null) {
                    PasskeysSectionCard(
                        passkeys = currentState.passkeys,
                        deviceName = passkeyDeviceName,
                        onDeviceNameChange = { passkeyDeviceName = it.take(64) },
                        bridgeAvailable = socialAuthBridge?.passkeysAvailable == true,
                        isCreating = isCreatingPasskey,
                        revokingCredentialId = revokingPasskeyId,
                        onCreatePasskey = {
                            val repo = authRepository ?: return@PasskeysSectionCard
                            val bridge = socialAuthBridge ?: run {
                                showFeedback("Passkeys nativos indisponíveis neste ambiente.", isError = true)
                                return@PasskeysSectionCard
                            }
                            if (isCreatingPasskey) return@PasskeysSectionCard
                            isCreatingPasskey = true
                            statusMessage = null
                            val resolvedDeviceName = passkeyDeviceName.trim()
                                .ifEmpty { defaultPasskeyDeviceLabel() }
                            scope.launch {
                                val optionsRes = repo.generatePasskeyRegistrationOptions()
                                val challenge = optionsRes.getOrElse { err ->
                                    isCreatingPasskey = false
                                    showFeedback(
                                        FirestoreErrorMapper.toUserMessage(err.message, "iniciar registro de passkey"),
                                        isError = true
                                    )
                                    return@launch
                                }
                                bridge.createPasskey(challenge.optionsJson) { outcome, responseOrError ->
                                    when (outcome) {
                                        SocialAuthOutcome.CANCELLED -> {
                                            isCreatingPasskey = false
                                        }
                                        SocialAuthOutcome.FAILED -> {
                                            isCreatingPasskey = false
                                            showFeedback(
                                                responseOrError ?: "Não foi possível criar a passkey neste aparelho.",
                                                isError = true
                                            )
                                        }
                                        SocialAuthOutcome.SUCCESS -> {
                                            val responseJson = responseOrError.orEmpty()
                                            if (responseJson.isBlank()) {
                                                isCreatingPasskey = false
                                                showFeedback("Resposta vazia ao registrar passkey.", isError = true)
                                                return@createPasskey
                                            }
                                            scope.launch {
                                                try {
                                                    repo.verifyPasskeyRegistration(
                                                        challengeId = challenge.challengeId,
                                                        responseJson = responseJson,
                                                        deviceName = resolvedDeviceName,
                                                        platform = securityPlatformKey()
                                                    ).fold(
                                                        onSuccess = {
                                                            showFeedback("Passkey criada e protegida com biometria!")
                                                            refreshTick += 1
                                                        },
                                                        onFailure = { err ->
                                                            showFeedback(
                                                                FirestoreErrorMapper.toUserMessage(
                                                                    err.message,
                                                                    "validar nova passkey"
                                                                ),
                                                                isError = true
                                                            )
                                                        }
                                                    )
                                                } finally {
                                                    isCreatingPasskey = false
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        onRequestRevoke = { pendingRevokePasskey = it }
                    )

                    // Códigos de recuperação (exibidos uma única vez)
                    if (oneTimeRecoveryCodes.isNotEmpty()) {
                        OneTimeRecoveryCodesCard(
                            codes = oneTimeRecoveryCodes,
                            onCopyAll = {
                                clipboard.setText(AnnotatedString(oneTimeRecoveryCodes.joinToString("\n")))
                                showFeedback("Códigos de recuperação copiados.")
                            },
                            onDismiss = { oneTimeRecoveryCodes = emptyList() }
                        )
                    }

                    // Autenticação em 2 Fatores (2FA TOTP)
                    TotpSectionCard(
                        mfaEnabled = currentState.mfaEnabled,
                        recoveryCodesRemaining = currentState.recoveryCodesRemaining,
                        enrollment = pendingEnrollment,
                        confirmCode = totpConfirmCode,
                        onConfirmCodeChange = { totpConfirmCode = it.filter(Char::isDigit).take(6) },
                        actionCode = totpActionCode,
                        onActionCodeChange = { totpActionCode = it.filter(Char::isDigit).take(6) },
                        isBusy = isTotpBusy,
                        onStartEnrollment = {
                            val repo = authRepository ?: return@TotpSectionCard
                            isTotpBusy = true
                            statusMessage = null
                            scope.launch {
                                try {
                                    repo.enrollTotpMfa().fold(
                                        onSuccess = { enrolled ->
                                            pendingEnrollment = enrolled
                                            totpConfirmCode = ""
                                            showFeedback("Adicione o segredo ao seu aplicativo autenticador e confirme com o código de 6 dígitos.")
                                        },
                                        onFailure = { err ->
                                            showFeedback(
                                                FirestoreErrorMapper.toUserMessage(err.message, "iniciar ativação do 2FA"),
                                                isError = true
                                            )
                                        }
                                    )
                                } finally {
                                    isTotpBusy = false
                                }
                            }
                        },
                        onCopySecret = { secret ->
                            clipboard.setText(AnnotatedString(secret))
                            showFeedback("Chave TOTP copiada para a área de transferência.")
                        },
                        onConfirmEnrollment = {
                            val repo = authRepository ?: return@TotpSectionCard
                            if (!isValidTotpCode(totpConfirmCode)) {
                                showFeedback("Informe o código de 6 dígitos do aplicativo autenticador.", isError = true)
                                return@TotpSectionCard
                            }
                            isTotpBusy = true
                            statusMessage = null
                            scope.launch {
                                try {
                                    repo.confirmTotpMfa(totpConfirmCode.trim()).fold(
                                        onSuccess = { result ->
                                            pendingEnrollment = null
                                            totpConfirmCode = ""
                                            oneTimeRecoveryCodes = result.recoveryCodes
                                            showFeedback("2FA TOTP ativado! Salve seus códigos de recuperação agora — eles serão exibidos apenas uma vez.")
                                            refreshTick += 1
                                        },
                                        onFailure = { err ->
                                            showFeedback(
                                                FirestoreErrorMapper.toUserMessage(err.message, "confirmar código 2FA"),
                                                isError = true
                                            )
                                        }
                                    )
                                } finally {
                                    isTotpBusy = false
                                }
                            }
                        },
                        onCancelEnrollment = {
                            pendingEnrollment = null
                            totpConfirmCode = ""
                        },
                        onRegenerateRecoveryCodes = {
                            val repo = authRepository ?: return@TotpSectionCard
                            if (!isValidTotpCode(totpActionCode)) {
                                showFeedback("Informe um código TOTP de 6 dígitos para regenerar os códigos.", isError = true)
                                return@TotpSectionCard
                            }
                            isTotpBusy = true
                            statusMessage = null
                            scope.launch {
                                try {
                                    repo.regenerateRecoveryCodes(totpActionCode.trim()).fold(
                                        onSuccess = { codes ->
                                            totpActionCode = ""
                                            oneTimeRecoveryCodes = codes
                                            showFeedback("Novos códigos de recuperação gerados! Salve-os agora.")
                                            refreshTick += 1
                                        },
                                        onFailure = { err ->
                                            showFeedback(
                                                FirestoreErrorMapper.toUserMessage(err.message, "regenerar códigos de recuperação"),
                                                isError = true
                                            )
                                        }
                                    )
                                } finally {
                                    isTotpBusy = false
                                }
                            }
                        },
                        onRequestDisable = {
                            if (!isValidTotpCode(totpActionCode)) {
                                showFeedback("Informe um código TOTP de 6 dígitos para desativar o 2FA.", isError = true)
                            } else {
                                showDisableTotpDialog = true
                            }
                        }
                    )

                    // Sessões ativas
                    ActiveSessionsCard(
                        sessions = currentState.activeSessions,
                        isRevoking = isRevokingSessions,
                        onRequestRevokeAll = { showRevokeSessionsDialog = true }
                    )

                    // Log de Auditoria Assinado com verificação PQC
                    AuditEventsCard(
                        events = currentState.recentEvents,
                        verifyingEventId = verifyingEventId,
                        receiptResults = receiptResults,
                        onVerifyReceipt = { eventId ->
                            val repo = authRepository ?: return@AuditEventsCard
                            verifyingEventId = eventId
                            scope.launch {
                                try {
                                    repo.verifySecurityReceipt(eventId).fold(
                                        onSuccess = { res ->
                                            receiptResults[eventId] = res
                                            showFeedback(
                                                if (res.valid) {
                                                    "Assinatura pós-quântica verificada (${res.standard})."
                                                } else {
                                                    "Atenção: assinatura do evento não pôde ser validada."
                                                },
                                                isError = !res.valid
                                            )
                                        },
                                        onFailure = { err ->
                                            showFeedback(
                                                FirestoreErrorMapper.toUserMessage(err.message, "verificar recibo assinado"),
                                                isError = true
                                            )
                                        }
                                    )
                                } finally {
                                    verifyingEventId = null
                                }
                            }
                        }
                    )
                }

                if (onOpenConnectedAccounts != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Provedores de Login",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Gerencie Google, Apple e senha vinculados ao mesmo perfil.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilledTonalButton(
                                onClick = onOpenConnectedAccounts,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Link, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Abrir Contas Conectadas")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityStatusBanner(message: String, isError: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(
            containerColor = if (isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isError) Icons.Filled.WarningAmber else Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
            )
        }
    }
}

@Composable
private fun PostQuantumBadgeCard(
    kemAlgorithm: String,
    sigAlgorithm: String,
    keyId: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Column {
                    Text(
                        text = SECURITY_PQC_BADGE_TITLE,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = SECURITY_PQC_BADGE_SUBTITLE,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Text(
                text = "KEM: $kemAlgorithm · Assinatura: $sigAlgorithm" +
                    if (keyId.isNotBlank()) " · Key ID: ${keyId.take(12)}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SecurityScoreCard(
    score: Int,
    breakdown: com.futebadosparcas.domain.model.SecurityScoreBreakdown
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Score de Segurança",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = securityScoreLevelLabel(score),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "$score/100",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            LinearProgressIndicator(
                progress = { score / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScoreChip("PQC Ativo (+20)", breakdown.pqcActive)
                ScoreChip("Passkey (+25)", breakdown.passkey)
                ScoreChip("2FA TOTP (+25)", breakdown.mfaEnabled)
                ScoreChip("Múltiplos provedores (+10)", breakdown.multipleProviders)
                ScoreChip("E-mail verificado (+10)", breakdown.emailVerified)
                ScoreChip("CPF verificado (+10)", breakdown.cpfVerified)
            }
        }
    }
}

@Composable
private fun ScoreChip(label: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (active) Icons.Filled.CheckCircle else Icons.Filled.Lock,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = if (active) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun BiometricsVerificationCard(
    available: Boolean,
    verified: Boolean,
    isChecking: Boolean,
    onVerify: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Fingerprint,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Face ID / Touch ID",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = when {
                                verified -> "Identidade verificada nesta sessão"
                                available -> "Disponível neste dispositivo"
                                else -> "Indisponível ou não configurado neste aparelho"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (verified) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = "Verificado",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedButton(
                onClick = onVerify,
                enabled = available && !isChecking,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                if (isChecking) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (verified) "Verificar novamente" else "Confirmar com biometria")
            }
        }
    }
}

@Composable
private fun PasskeysSectionCard(
    passkeys: List<PasskeySummary>,
    deviceName: String,
    onDeviceNameChange: (String) -> Unit,
    bridgeAvailable: Boolean,
    isCreating: Boolean,
    revokingCredentialId: String?,
    onCreatePasskey: () -> Unit,
    onRequestRevoke: (PasskeySummary) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Passkeys (FIDO2)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Entre sem senha usando Face ID, Touch ID ou Chaves do iCloud.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedTextField(
                value = deviceName,
                onValueChange = onDeviceNameChange,
                label = { Text("Nome do dispositivo") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = onCreatePasskey,
                enabled = bridgeAvailable && !isCreating,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                if (isCreating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Filled.Key, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Criar Passkey neste aparelho")
            }

            if (!bridgeAvailable) {
                Text(
                    text = "Passkeys nativos requerem iOS 16+ ou dispositivo compatível com Credential Manager.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (passkeys.isEmpty()) {
                Text(
                    text = "Nenhuma passkey cadastrada ainda.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                HorizontalDivider()
                passkeys.forEach { pk ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pk.deviceName.ifBlank { "Passkey" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(pk.platform.uppercase())
                                    if (pk.backedUp) append(" · Sincronizada")
                                    if (pk.lastUsedAt.isNotBlank()) append(" · Uso: ${pk.lastUsedAt.take(10)}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onRequestRevoke(pk) },
                            enabled = revokingCredentialId != pk.credentialId,
                            modifier = Modifier.size(48.dp)
                        ) {
                            if (revokingCredentialId == pk.credentialId) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Revogar passkey",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OneTimeRecoveryCodesCard(
    codes: List<String>,
    onCopyAll: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Códigos de recuperação (exibição única)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Text(
                text = "Guarde estes ${codes.size} códigos em local seguro. Eles não serão exibidos novamente após fechar este aviso.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    codes.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            pair.forEach { code ->
                                Text(
                                    text = code,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCopyAll,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Copiar todos")
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Já salvei")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TotpSectionCard(
    mfaEnabled: Boolean,
    recoveryCodesRemaining: Int,
    enrollment: TotpEnrollmentResult?,
    confirmCode: String,
    onConfirmCodeChange: (String) -> Unit,
    actionCode: String,
    onActionCodeChange: (String) -> Unit,
    isBusy: Boolean,
    onStartEnrollment: () -> Unit,
    onCopySecret: (String) -> Unit,
    onConfirmEnrollment: () -> Unit,
    onCancelEnrollment: () -> Unit,
    onRegenerateRecoveryCodes: () -> Unit,
    onRequestDisable: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Autenticação em 2 Fatores (TOTP)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = if (mfaEnabled) {
                                "Ativo · $recoveryCodesRemaining código(s) de recuperação restante(s)"
                            } else {
                                "Proteja sua conta com um aplicativo autenticador (RFC 6238)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (mfaEnabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    }
                ) {
                    Text(
                        text = if (mfaEnabled) "Ativo" else "Inativo",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (mfaEnabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (!mfaEnabled) {
                if (enrollment == null) {
                    Button(
                        onClick = onStartEnrollment,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Ativar 2FA TOTP")
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Chave secreta manual",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = enrollment.manualSecret,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            IconButton(
                                onClick = { onCopySecret(enrollment.manualSecret) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = "Copiar chave secreta"
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = confirmCode,
                        onValueChange = onConfirmCodeChange,
                        label = { Text("Código de 6 dígitos") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onConfirmEnrollment,
                            enabled = !isBusy && isValidTotpCode(confirmCode),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Confirmar ativação")
                        }
                        TextButton(
                            onClick = onCancelEnrollment,
                            enabled = !isBusy,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(Res.string.cancel))
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = actionCode,
                    onValueChange = onActionCodeChange,
                    label = { Text("Código TOTP de 6 dígitos") },
                    supportingText = { Text("Necessário para regenerar códigos ou desativar o 2FA.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onRegenerateRecoveryCodes,
                        enabled = !isBusy && isValidTotpCode(actionCode),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Regenerar códigos")
                    }
                    OutlinedButton(
                        onClick = onRequestDisable,
                        enabled = !isBusy && isValidTotpCode(actionCode),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Desativar 2FA", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveSessionsCard(
    sessions: List<ActiveSessionSummary>,
    isRevoking: Boolean,
    onRequestRevokeAll: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Devices,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Sessões Ativas",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "${sessions.count { !it.revoked }} sessão(ões) registrada(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (sessions.isEmpty()) {
                Text(
                    text = "Nenhuma sessão adicional registrada.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                sessions.filter { !it.revoked }.forEach { session ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.deviceLabel.ifBlank { session.platform.uppercase() },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${session.platform.uppercase()} · ${session.authMethod}" +
                                    if (session.lastSeenAt.isNotBlank()) " · ${session.lastSeenAt.take(10)}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onRequestRevokeAll,
                enabled = !isRevoking,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                if (isRevoking) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Filled.Logout, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Encerrar todas as outras sessões")
            }
        }
    }
}

@Composable
private fun AuditEventsCard(
    events: List<SecurityAuditEvent>,
    verifyingEventId: String?,
    receiptResults: Map<String, SecurityReceiptVerificationResult>,
    onVerifyReceipt: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Verified,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Log de Auditoria Assinado",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Eventos protegidos com assinatura híbrida Ed25519 + ML-DSA-65.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (events.isEmpty()) {
                Text(
                    text = "Nenhum evento de segurança registrado ainda.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                events.forEachIndexed { index, event ->
                    if (index > 0) HorizontalDivider()
                    val receipt = receiptResults[event.id]
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = event.eventType.ifBlank { "SECURITY_EVENT" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = buildString {
                                if (event.occurredAt.isNotBlank()) append(event.occurredAt.take(19).replace('T', ' '))
                                val standard = event.signature?.standard
                                if (!standard.isNullOrBlank()) {
                                    if (isNotEmpty()) append(" · ")
                                    append(standard)
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (receipt != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (receipt.valid) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                }
                            ) {
                                Text(
                                    text = if (receipt.valid) {
                                        "Recibo válido · ${receipt.alg.ifBlank { receipt.standard }} · SHA-256 ${receipt.payloadHashSha256.take(12)}..."
                                    } else {
                                        "Falha na verificação da assinatura."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (receipt.valid) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        if (event.id.isNotBlank()) {
                            TextButton(
                                onClick = { onVerifyReceipt(event.id) },
                                enabled = verifyingEventId != event.id,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                if (verifyingEventId == event.id) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                } else {
                                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("Verificar assinatura")
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.futebadosparcas.ui.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.R
import com.futebadosparcas.data.auth.PasskeyManager
import com.futebadosparcas.domain.model.ActiveSessionSummary
import com.futebadosparcas.domain.model.PasskeySummary
import com.futebadosparcas.domain.model.PqcPosture
import com.futebadosparcas.domain.model.SecurityAuditEvent
import com.futebadosparcas.domain.model.SecurityReceiptVerificationResult
import com.futebadosparcas.domain.model.SecurityScoreBreakdown
import com.futebadosparcas.domain.model.TotpEnrollmentResult
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.SecureScreenEffect
import com.futebadosparcas.ui.theme.AppDimensions
import kotlinx.coroutines.launch

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

private fun copySensitiveToClipboard(
    context: Context,
    label: String,
    value: String
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, value).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
    }
    clipboard.setPrimaryClip(clip)
}

/**
 * Central de Segurança (Etapa 3.2 Android):
 * - Protegida por `FLAG_SECURE` via [SecureScreenEffect]
 * - Score 0–100 e detalhamento
 * - Selo Pós-Quântico **NIST FIPS 203 ML-KEM-768 + FIPS 204 ML-DSA-65**
 * - Gerenciamento de Passkeys (`CredentialManager`)
 * - 2FA TOTP (chave copiável + 8 códigos de recuperação)
 * - Sessões ativas e encerramento global de outras sessões
 * - Bloqueio biométrico no app
 * - Log de Auditoria Assinado com verificação server-side
 */
@Composable
fun SecurityCenterScreen(
    viewModel: SecurityCenterViewModel
) {
    SecureScreenEffect(enabled = true)

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showAddPasskeyDialog by remember { mutableStateOf(false) }
    var passkeyToRevoke by remember { mutableStateOf<PasskeySummary?>(null) }
    var showRevokeSessionsDialog by remember { mutableStateOf(false) }
    var showDisableTotpDialog by remember { mutableStateOf(false) }
    var showRegenerateCodesDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            val msg = when (event) {
                is SecurityCenterEvent.ShowSuccess -> {
                    if (event.formatArg != null) {
                        resources.getString(event.messageRes, event.formatArg)
                    } else {
                        resources.getString(event.messageRes)
                    }
                }
                is SecurityCenterEvent.ShowError -> {
                    if (event.formatArg != null) {
                        resources.getString(event.messageRes, event.formatArg)
                    } else {
                        resources.getString(event.messageRes)
                    }
                }
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    val copiedMessage = stringResource(R.string.security_center_totp_copied)
    fun copyWithFeedback(label: String, value: String) {
        copySensitiveToClipboard(context, label, value)
        scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            uiState.loadErrorRes != null -> {
                val errRes = uiState.loadErrorRes ?: R.string.security_center_load_error
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(AppDimensions.spacing_extraLarge),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(errRes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.loadState() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.security_center_retry))
                    }
                }
            }

            else -> {
                val state = uiState.securityState
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .adaptiveContentWidth()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(AppDimensions.spacing_medium),
                    verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.security_center_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { viewModel.loadState() },
                            enabled = !uiState.isBusy
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.security_center_refresh)
                            )
                        }
                    }

                    // 1. Score de Segurança 0–100
                    SecurityScoreCard(
                        score = uiState.displayScore,
                        breakdown = state.breakdown
                    )

                    // 2. Selo Pós-Quântico
                    PostQuantumSealCard(posture = state.pqcPosture)

                    // 3. Passkeys (WebAuthn / FIDO2)
                    PasskeysCard(
                        passkeys = state.passkeys,
                        isBusy = uiState.isBusy,
                        isAdding = uiState.busyAction == SecurityCenterViewModel.ACTION_PASSKEY_ADD,
                        onAddClick = { showAddPasskeyDialog = true },
                        onRevokeClick = { passkeyToRevoke = it }
                    )

                    // 4. Autenticação em duas etapas (2FA TOTP)
                    TotpCard(
                        mfaEnabled = state.mfaEnabled,
                        recoveryCodesRemaining = state.recoveryCodesRemaining,
                        pendingEnrollment = uiState.pendingTotpEnrollment,
                        generatedRecoveryCodes = uiState.generatedRecoveryCodes,
                        isBusy = uiState.isBusy,
                        onStartEnroll = { viewModel.startTotpEnrollment() },
                        onCancelEnroll = { viewModel.cancelTotpEnrollment() },
                        onConfirmEnroll = { viewModel.confirmTotpEnrollment(it) },
                        onDisableClick = { showDisableTotpDialog = true },
                        onRegenerateClick = { showRegenerateCodesDialog = true },
                        onDismissRecoveryCodes = { viewModel.dismissRecoveryCodes() },
                        onCopySensitive = ::copyWithFeedback
                    )

                    // 5. Bloqueio Biométrico no app
                    BiometricLockCard(
                        enabled = uiState.biometricLockEnabled,
                        onToggle = { viewModel.setBiometricLockEnabled(it) }
                    )

                    // 6. Sessões Ativas
                    ActiveSessionsCard(
                        sessions = state.activeSessions,
                        isBusy = uiState.isBusy,
                        isRevoking = uiState.busyAction == SecurityCenterViewModel.ACTION_REVOKE_SESSIONS,
                        onRevokeAllClick = { showRevokeSessionsDialog = true }
                    )

                    // 7. Log de Auditoria Assinado (PQC)
                    AuditLogCard(
                        events = state.recentEvents,
                        verifiedReceipts = uiState.verifiedReceipts,
                        verifyingEventId = uiState.verifyingEventId,
                        onVerifyClick = { viewModel.verifySecurityReceipt(it) }
                    )

                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (showAddPasskeyDialog) {
        AddPasskeyDialog(
            defaultDeviceName = remember { PasskeyManager.defaultDeviceName() },
            onDismiss = { showAddPasskeyDialog = false },
            onConfirm = { deviceName ->
                showAddPasskeyDialog = false
                val activity = context.findActivityOrNull()
                if (activity != null) {
                    viewModel.registerPasskey(activity, deviceName)
                } else {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            resources.getString(R.string.security_center_passkeys_add_error)
                        )
                    }
                }
            }
        )
    }

    passkeyToRevoke?.let { passkey ->
        AlertDialog(
            onDismissRequest = { passkeyToRevoke = null },
            title = { Text(stringResource(R.string.security_center_passkeys_revoke_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.security_center_passkeys_revoke_desc,
                        passkey.deviceName.ifBlank { passkey.platform }
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        passkeyToRevoke = null
                        viewModel.revokePasskey(passkey.credentialId)
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        stringResource(R.string.security_center_passkeys_revoke),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { passkeyToRevoke = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showRevokeSessionsDialog) {
        AlertDialog(
            onDismissRequest = { showRevokeSessionsDialog = false },
            title = { Text(stringResource(R.string.security_center_sessions_revoke_title)) },
            text = { Text(stringResource(R.string.security_center_sessions_revoke_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRevokeSessionsDialog = false
                        viewModel.revokeAllOtherSessions()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        stringResource(R.string.security_center_confirm_label),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRevokeSessionsDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showDisableTotpDialog) {
        TotpCodeDialog(
            title = stringResource(R.string.security_center_totp_disable_dialog_title),
            description = stringResource(R.string.security_center_totp_disable_dialog_desc),
            confirmLabel = stringResource(R.string.security_center_totp_disable),
            isDestructive = true,
            allowRecoveryCode = true,
            onDismiss = { showDisableTotpDialog = false },
            onConfirm = { code ->
                showDisableTotpDialog = false
                viewModel.disableTotp(code)
            }
        )
    }

    if (showRegenerateCodesDialog) {
        TotpCodeDialog(
            title = stringResource(R.string.security_center_totp_regenerate_dialog_title),
            description = stringResource(R.string.security_center_totp_regenerate_dialog_desc),
            confirmLabel = stringResource(R.string.security_center_confirm_label),
            isDestructive = false,
            allowRecoveryCode = false,
            onDismiss = { showRegenerateCodesDialog = false },
            onConfirm = { code ->
                showRegenerateCodesDialog = false
                viewModel.regenerateRecoveryCodes(code)
            }
        )
    }
}

@Composable
private fun SecurityScoreCard(
    score: Int,
    breakdown: SecurityScoreBreakdown
) {
    val labelRes = when {
        score >= 85 -> R.string.security_center_score_strong
        score >= 55 -> R.string.security_center_score_good
        else -> R.string.security_center_score_basic
    }
    val scoreColor = when {
        score >= 85 -> MaterialTheme.colorScheme.primary
        score >= 55 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = scoreColor
                    )
                    Text(
                        text = stringResource(R.string.security_center_score_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                Text(
                    text = stringResource(R.string.security_center_score_value, score),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scoreColor
                )
            }

            LinearProgressIndicator(
                progress = { (score / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = scoreColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()

            ScoreFactorRow(stringResource(R.string.security_center_factor_pqc), breakdown.pqcActive)
            ScoreFactorRow(stringResource(R.string.security_center_factor_passkey), breakdown.passkey)
            ScoreFactorRow(stringResource(R.string.security_center_factor_mfa), breakdown.mfaEnabled)
            ScoreFactorRow(stringResource(R.string.security_center_factor_email), breakdown.emailVerified)
            ScoreFactorRow(stringResource(R.string.security_center_factor_providers), breakdown.multipleProviders)
            ScoreFactorRow(stringResource(R.string.security_center_factor_cpf), breakdown.cpfVerified)
        }
    }
}

@Composable
private fun ScoreFactorRow(label: String, active: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (active) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PostQuantumSealCard(posture: PqcPosture) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.security_center_pqc_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.semantics { heading() }
                )
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary
            ) {
                Text(
                    text = stringResource(R.string.security_center_pqc_badge),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Text(
                text = stringResource(R.string.security_center_pqc_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )

            if (posture.publicKeys.keyId.isNotBlank()) {
                Text(
                    text = stringResource(R.string.security_center_pqc_key_id, posture.publicKeys.keyId),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PasskeysCard(
    passkeys: List<PasskeySummary>,
    isBusy: Boolean,
    isAdding: Boolean,
    onAddClick: () -> Unit,
    onRevokeClick: (PasskeySummary) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.security_center_passkeys_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
            }
            Text(
                text = stringResource(R.string.security_center_passkeys_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (passkeys.isEmpty()) {
                Text(
                    text = stringResource(R.string.security_center_passkeys_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                passkeys.forEachIndexed { index, passkey ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = passkey.deviceName.ifBlank { passkey.platform },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = buildString {
                                append(passkey.platform)
                                if (passkey.backedUp) {
                                    append(" • ")
                                    append(stringResource(R.string.security_center_passkeys_backed_up))
                                }
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (passkey.lastUsedAt.isNotBlank()) {
                                Text(
                                    text = stringResource(
                                        R.string.security_center_passkeys_last_used,
                                        passkey.lastUsedAt.take(10)
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = { onRevokeClick(passkey) },
                            enabled = !isBusy
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.security_center_passkeys_revoke),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    if (index < passkeys.lastIndex) HorizontalDivider()
                }
            }

            Button(
                onClick = onAddClick,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = AppDimensions.height_button_large)
            ) {
                if (isAdding) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.security_center_passkeys_add))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TotpCard(
    mfaEnabled: Boolean,
    recoveryCodesRemaining: Int,
    pendingEnrollment: TotpEnrollmentResult?,
    generatedRecoveryCodes: List<String>,
    isBusy: Boolean,
    onStartEnroll: () -> Unit,
    onCancelEnroll: () -> Unit,
    onConfirmEnroll: (String) -> Unit,
    onDisableClick: () -> Unit,
    onRegenerateClick: () -> Unit,
    onDismissRecoveryCodes: () -> Unit,
    onCopySensitive: (label: String, value: String) -> Unit
) {
    var totpCodeInput by remember(pendingEnrollment) { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = stringResource(R.string.security_center_totp_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            stringResource(
                                if (mfaEnabled) R.string.security_center_totp_status_enabled
                                else R.string.security_center_totp_status_disabled
                            )
                        )
                    }
                )
            }

            Text(
                text = stringResource(R.string.security_center_totp_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Códigos de recuperação recém-gerados (8 códigos)
            if (generatedRecoveryCodes.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.security_center_totp_recovery_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = stringResource(R.string.security_center_totp_recovery_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            generatedRecoveryCodes.forEach { code ->
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Text(
                                        text = code,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onCopySensitive(
                                        "recovery_codes",
                                        generatedRecoveryCodes.joinToString("\n")
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.security_center_totp_copy_all_codes))
                            }
                            TextButton(
                                onClick = onDismissRecoveryCodes,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.confirm))
                            }
                        }
                    }
                }
            }

            when {
                pendingEnrollment != null -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.security_center_totp_secret_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = pendingEnrollment.manualSecret,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        onCopySensitive("totp_secret", pendingEnrollment.manualSecret)
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = stringResource(R.string.security_center_totp_copy)
                                    )
                                }
                            }
                            if (pendingEnrollment.otpauthUri.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        onCopySensitive("totp_uri", pendingEnrollment.otpauthUri)
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.security_center_totp_uri_label))
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = totpCodeInput,
                        onValueChange = { input ->
                            totpCodeInput = input.filter { it.isDigit() }.take(6)
                        },
                        label = { Text(stringResource(R.string.security_center_totp_code_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancelEnroll,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.cancel))
                        }
                        Button(
                            onClick = { onConfirmEnroll(totpCodeInput) },
                            enabled = !isBusy && totpCodeInput.length == 6,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.security_center_totp_confirm))
                        }
                    }
                }

                mfaEnabled -> {
                    Text(
                        text = stringResource(
                            R.string.security_center_totp_recovery_remaining,
                            recoveryCodesRemaining
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRegenerateClick,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.security_center_totp_regenerate),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onDisableClick,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.security_center_totp_disable),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                else -> {
                    Button(
                        onClick = onStartEnroll,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = AppDimensions.height_button_large)
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.security_center_totp_enable))
                    }
                }
            }
        }
    }
}

@Composable
private fun BiometricLockCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Fingerprint,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = stringResource(R.string.security_center_biometric_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.security_center_biometric_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@Composable
private fun ActiveSessionsCard(
    sessions: List<ActiveSessionSummary>,
    isBusy: Boolean,
    isRevoking: Boolean,
    onRevokeAllClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.security_center_sessions_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
            }

            if (sessions.isEmpty()) {
                Text(
                    text = stringResource(R.string.security_center_sessions_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                sessions.forEachIndexed { index, session ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = session.deviceLabel.ifBlank { session.platform },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = listOfNotNull(
                            session.platform.takeIf { it.isNotBlank() },
                            session.authMethod.takeIf { it.isNotBlank() },
                            session.lastSeenAt.take(16).takeIf { it.isNotBlank() }
                        ).joinToString(" • ")
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (index < sessions.lastIndex) HorizontalDivider()
                }
            }

            OutlinedButton(
                onClick = onRevokeAllClick,
                enabled = !isBusy,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = AppDimensions.height_button_large)
            ) {
                if (isRevoking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Default.Logout, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.security_center_sessions_revoke_all),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun AuditLogCard(
    events: List<SecurityAuditEvent>,
    verifiedReceipts: Map<String, SecurityReceiptVerificationResult>,
    verifyingEventId: String?,
    onVerifyClick: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.security_center_audit_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
            }

            if (events.isEmpty()) {
                Text(
                    text = stringResource(R.string.security_center_audit_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                events.forEachIndexed { index, event ->
                    val receipt = verifiedReceipts[event.id]
                    val isVerifying = verifyingEventId == event.id
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = event.eventType,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = event.occurredAt.take(19).replace('T', ' '),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        event.signature?.let { sig ->
                            Text(
                                text = "${sig.alg.ifBlank { sig.standard }} • ${sig.payloadHashSha256.take(16)}…",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (receipt != null) {
                            Text(
                                text = if (receipt.valid) {
                                    stringResource(
                                        R.string.security_center_audit_verified_valid,
                                        receipt.alg.ifBlank { receipt.standard }
                                    )
                                } else {
                                    stringResource(R.string.security_center_audit_verified_invalid)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (receipt.valid) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        } else {
                            TextButton(
                                onClick = { onVerifyClick(event.id) },
                                enabled = !isVerifying,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                if (isVerifying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(stringResource(R.string.security_center_audit_verify))
                                }
                            }
                        }
                    }
                    if (index < events.lastIndex) HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun AddPasskeyDialog(
    defaultDeviceName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var deviceName by remember { mutableStateOf(defaultDeviceName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.security_center_passkeys_dialog_title)) },
        text = {
            OutlinedTextField(
                value = deviceName,
                onValueChange = { deviceName = it },
                label = { Text(stringResource(R.string.security_center_passkeys_device_label)) },
                placeholder = { Text(stringResource(R.string.security_center_passkeys_device_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(deviceName.trim().ifEmpty { defaultDeviceName }) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.security_center_passkeys_add))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun TotpCodeDialog(
    title: String,
    description: String,
    confirmLabel: String,
    isDestructive: Boolean,
    allowRecoveryCode: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    val isValid = if (allowRecoveryCode) code.trim().length >= 6 else code.length == 6 && code.all { it.isDigit() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { input ->
                        code = if (allowRecoveryCode) {
                            input.take(20)
                        } else {
                            input.filter { it.isDigit() }.take(6)
                        }
                    },
                    label = { Text(stringResource(R.string.security_center_totp_code_label)) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (allowRecoveryCode) KeyboardType.Ascii else KeyboardType.Number
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(code.trim()) },
                enabled = isValid,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

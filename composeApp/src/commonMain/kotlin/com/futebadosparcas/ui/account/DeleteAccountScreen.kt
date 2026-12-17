package com.futebadosparcas.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.compose.auth.SocialAuthBridge
import com.futebadosparcas.compose.auth.SocialAuthHolder
import com.futebadosparcas.compose.auth.SocialAuthOutcome
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.cancel
import com.futebadosparcas.compose.resources.cd_back
import com.futebadosparcas.compose.resources.delete_account_acknowledge
import com.futebadosparcas.compose.resources.delete_account_blocking_groups_body
import com.futebadosparcas.compose.resources.delete_account_blocking_groups_body_no_names
import com.futebadosparcas.compose.resources.delete_account_blocking_groups_close
import com.futebadosparcas.compose.resources.delete_account_blocking_groups_list_cd
import com.futebadosparcas.compose.resources.delete_account_blocking_groups_title
import com.futebadosparcas.compose.resources.delete_account_blocking_groups_unnamed
import com.futebadosparcas.compose.resources.delete_account_button
import com.futebadosparcas.compose.resources.delete_account_button_cd
import com.futebadosparcas.compose.resources.delete_account_confirm_action
import com.futebadosparcas.compose.resources.delete_account_confirm_body
import com.futebadosparcas.compose.resources.delete_account_confirm_title
import com.futebadosparcas.compose.resources.delete_account_error_generic
import com.futebadosparcas.compose.resources.delete_account_error_recent_login
import com.futebadosparcas.compose.resources.delete_account_error_recent_login_action
import com.futebadosparcas.compose.resources.delete_account_error_unavailable
import com.futebadosparcas.compose.resources.delete_account_error_unavailable_action
import com.futebadosparcas.compose.resources.delete_account_headline
import com.futebadosparcas.compose.resources.delete_account_in_progress
import com.futebadosparcas.compose.resources.delete_account_intro
import com.futebadosparcas.compose.resources.delete_account_item_groups
import com.futebadosparcas.compose.resources.delete_account_item_messages
import com.futebadosparcas.compose.resources.delete_account_item_profile
import com.futebadosparcas.compose.resources.delete_account_item_stats
import com.futebadosparcas.compose.resources.delete_account_retention_note
import com.futebadosparcas.compose.resources.delete_account_title
import com.futebadosparcas.compose.resources.delete_account_web_url
import com.futebadosparcas.compose.resources.retry
import com.futebadosparcas.platform.firebase.CallableGroup
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import org.jetbrains.compose.resources.stringResource

/**
 * Tela de exclusão de conta (#4391/#4401, App Store 5.1.1(v), LGPD art. 18, VI).
 *
 * Confirmação dupla: (1) o usuário marca "Entendo que a exclusão é permanente", o que
 * habilita o botão destrutivo; (2) um alerta pede a confirmação final. Quando o servidor
 * exige login recente (`RECENT_LOGIN_REQUIRED`), oferece reautenticação in-place via
 * [SocialAuthBridge] (Apple, Google ou senha) antes do fallback de logout.
 */
@Composable
fun DeleteAccountScreen(
    viewModel: DeleteAccountViewModel,
    onNavigateBack: () -> Unit,
    onAccountDeleted: () -> Unit,
    onSignedOutForReauthentication: () -> Unit,
    socialAuthBridge: SocialAuthBridge? = SocialAuthHolder.bridge
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state) {
        if (state == DeleteAccountUiState.Deleted) onAccountDeleted()
    }

    DeleteAccountContent(
        state = state,
        socialAuthBridge = socialAuthBridge,
        onNavigateBack = onNavigateBack,
        onConfirmDeletion = viewModel::confirmDeletion,
        onDismissError = viewModel::dismissError,
        onSignOutForReauthentication = {
            viewModel.signOutForReauthentication(onSignedOutForReauthentication)
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeleteAccountContent(
    state: DeleteAccountUiState,
    socialAuthBridge: SocialAuthBridge?,
    onNavigateBack: () -> Unit,
    onConfirmDeletion: () -> Unit,
    onDismissError: () -> Unit,
    onSignOutForReauthentication: () -> Unit
) {
    var acknowledged by remember { mutableStateOf(false) }
    var showFinalConfirmation by remember { mutableStateOf(false) }
    val isDeleting = state == DeleteAccountUiState.Deleting
    val haptics = LocalHapticFeedback.current

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = stringResource(Res.string.delete_account_title),
                navigationIcon = {
                    // Sem voltar durante a exclusão: a operação não pode ser interrompida.
                    if (!isDeleting) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.cd_back)
                            )
                        }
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
                .adaptiveContentWidth(maxWidth = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(Res.string.delete_account_headline),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() }
                    )
                }

                Text(
                    text = stringResource(Res.string.delete_account_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Res.string.delete_account_item_profile,
                            Res.string.delete_account_item_stats,
                            Res.string.delete_account_item_groups,
                            Res.string.delete_account_item_messages
                        ).forEach { item ->
                            BulletLine(text = stringResource(item))
                        }
                    }
                }

                Text(
                    text = stringResource(Res.string.delete_account_retention_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Confirmação 1: a linha inteira é o alvo de toque (≥ 48dp), com papel de checkbox.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = acknowledged,
                            enabled = !isDeleting,
                            role = Role.Checkbox,
                            onValueChange = { acknowledged = it }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = acknowledged,
                        onCheckedChange = null,
                        enabled = !isDeleting
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(Res.string.delete_account_acknowledge),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (state is DeleteAccountUiState.Error &&
                    state.reason != DeleteAccountError.SOLE_OWNER_GROUPS
                ) {
                    DeleteAccountErrorCard(
                        error = state.reason,
                        socialAuthBridge = socialAuthBridge,
                        onReauthenticatedAndRetry = {
                            onDismissError()
                            onConfirmDeletion()
                        },
                        onRetry = {
                            onDismissError()
                            showFinalConfirmation = true
                        },
                        onSignOutForReauthentication = onSignOutForReauthentication
                    )
                }

                val buttonDescription = stringResource(Res.string.delete_account_button_cd)
                Button(
                    onClick = { showFinalConfirmation = true },
                    enabled = acknowledged && !isDeleting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = buttonDescription }
                ) {
                    if (isDeleting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(Res.string.delete_account_in_progress))
                    } else {
                        Text(stringResource(Res.string.delete_account_button))
                    }
                }
            }
        }
    }

    // #4440: dono único de grupos com outros membros; reautenticar não resolve.
    if (state is DeleteAccountUiState.Error &&
        state.reason == DeleteAccountError.SOLE_OWNER_GROUPS
    ) {
        BlockingGroupsDialog(groups = state.blockingGroups, onDismiss = onDismissError)
    }

    // Confirmação 2: alerta final com a ação destrutiva destacada em vermelho.
    if (showFinalConfirmation) {
        AlertDialog(
            onDismissRequest = { showFinalConfirmation = false },
            title = { Text(stringResource(Res.string.delete_account_confirm_title)) },
            text = { Text(stringResource(Res.string.delete_account_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showFinalConfirmation = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onConfirmDeletion()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(
                        text = stringResource(Res.string.delete_account_confirm_action),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinalConfirmation = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun BulletLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeleteAccountErrorCard(
    error: DeleteAccountError,
    socialAuthBridge: SocialAuthBridge?,
    onReauthenticatedAndRetry: () -> Unit,
    onRetry: () -> Unit,
    onSignOutForReauthentication: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val webUrl = stringResource(Res.string.delete_account_web_url)
    val message = when (error) {
        DeleteAccountError.RECENT_LOGIN_REQUIRED -> Res.string.delete_account_error_recent_login
        DeleteAccountError.BACKEND_UNAVAILABLE -> Res.string.delete_account_error_unavailable
        // SOLE_OWNER_GROUPS tem diálogo próprio; aqui só por exaustividade.
        DeleteAccountError.GENERIC,
        DeleteAccountError.SOLE_OWNER_GROUPS -> Res.string.delete_account_error_generic
    }

    val linkedProviders = remember(error, socialAuthBridge) {
        if (error == DeleteAccountError.RECENT_LOGIN_REQUIRED) {
            socialAuthBridge?.getLinkedProviders().orEmpty()
        } else {
            emptyList()
        }
    }
    val hasApple = linkedProviders.any { it.providerId == "apple.com" } &&
        socialAuthBridge?.appleSignInAvailable == true
    val hasGoogle = linkedProviders.any { it.providerId == "google.com" } &&
        socialAuthBridge?.googleSignInAvailable == true
    val hasPassword = linkedProviders.any { it.providerId == "password" }

    var passwordInput by remember { mutableStateOf("") }
    var reauthInProgressProvider by remember { mutableStateOf<String?>(null) }
    var reauthFeedbackError by remember { mutableStateOf<String?>(null) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        ),
        // Anuncia o erro ao VoiceOver assim que aparece.
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(message),
                style = MaterialTheme.typography.bodyMedium
            )

            if (error == DeleteAccountError.RECENT_LOGIN_REQUIRED &&
                socialAuthBridge != null &&
                (hasApple || hasGoogle || hasPassword)
            ) {
                Text(
                    text = "Confirme sua identidade sem sair da conta para concluir a exclusão:",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )

                if (hasPassword) {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            reauthFeedbackError = null
                        },
                        label = { Text("Senha atual") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = reauthInProgressProvider == null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (passwordInput.isBlank()) {
                                reauthFeedbackError = "Informe sua senha atual."
                                return@Button
                            }
                            reauthInProgressProvider = "password"
                            reauthFeedbackError = null
                            socialAuthBridge.reauthenticateWithProvider("password", passwordInput) { outcome, err ->
                                reauthInProgressProvider = null
                                if (outcome == SocialAuthOutcome.SUCCESS) {
                                    passwordInput = ""
                                    onReauthenticatedAndRetry()
                                } else if (outcome == SocialAuthOutcome.FAILED) {
                                    reauthFeedbackError = err ?: "Senha incorreta ou falha ao confirmar."
                                }
                            }
                        },
                        enabled = reauthInProgressProvider == null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        if (reauthInProgressProvider == "password") {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onError
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Confirmar senha e excluir")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasApple) {
                        Button(
                            onClick = {
                                reauthInProgressProvider = "apple.com"
                                reauthFeedbackError = null
                                socialAuthBridge.reauthenticateWithProvider("apple.com", null) { outcome, err ->
                                    reauthInProgressProvider = null
                                    if (outcome == SocialAuthOutcome.SUCCESS) {
                                        onReauthenticatedAndRetry()
                                    } else if (outcome == SocialAuthOutcome.FAILED) {
                                        reauthFeedbackError = err ?: "Não foi possível confirmar com a Apple."
                                    }
                                }
                            },
                            enabled = reauthInProgressProvider == null,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            if (reauthInProgressProvider == "apple.com") {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Confirmar com Apple")
                        }
                    }

                    if (hasGoogle) {
                        Button(
                            onClick = {
                                reauthInProgressProvider = "google.com"
                                reauthFeedbackError = null
                                socialAuthBridge.reauthenticateWithProvider("google.com", null) { outcome, err ->
                                    reauthInProgressProvider = null
                                    if (outcome == SocialAuthOutcome.SUCCESS) {
                                        onReauthenticatedAndRetry()
                                    } else if (outcome == SocialAuthOutcome.FAILED) {
                                        reauthFeedbackError = err ?: "Não foi possível confirmar com o Google."
                                    }
                                }
                            },
                            enabled = reauthInProgressProvider == null,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            if (reauthInProgressProvider == "google.com") {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Confirmar com Google")
                        }
                    }
                }

                if (!reauthFeedbackError.isNullOrBlank()) {
                    Text(
                        text = reauthFeedbackError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            OutlinedButton(
                onClick = when (error) {
                    DeleteAccountError.RECENT_LOGIN_REQUIRED -> onSignOutForReauthentication
                    DeleteAccountError.BACKEND_UNAVAILABLE -> {
                        { runCatching { uriHandler.openUri(webUrl) }; Unit }
                    }
                    DeleteAccountError.GENERIC,
                    DeleteAccountError.SOLE_OWNER_GROUPS -> onRetry
                },
                enabled = reauthInProgressProvider == null,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    stringResource(
                        when (error) {
                            DeleteAccountError.RECENT_LOGIN_REQUIRED ->
                                Res.string.delete_account_error_recent_login_action
                            DeleteAccountError.BACKEND_UNAVAILABLE ->
                                Res.string.delete_account_error_unavailable_action
                            DeleteAccountError.GENERIC,
                            DeleteAccountError.SOLE_OWNER_GROUPS -> Res.string.retry
                        }
                    )
                )
            }
        }
    }
}

/** Lista os grupos que bloqueiam a exclusão (#4440), com a saída: transferir posse ou remover membros. */
@Composable
private fun BlockingGroupsDialog(
    groups: List<CallableGroup>,
    onDismiss: () -> Unit
) {
    val listDescription = stringResource(Res.string.delete_account_blocking_groups_list_cd)
    val unnamed = stringResource(Res.string.delete_account_blocking_groups_unnamed)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = { Text(stringResource(Res.string.delete_account_blocking_groups_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(
                        if (groups.isEmpty()) {
                            Res.string.delete_account_blocking_groups_body_no_names
                        } else {
                            Res.string.delete_account_blocking_groups_body
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (groups.isNotEmpty()) {
                    Column(
                        modifier = Modifier.semantics { contentDescription = listDescription },
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        groups.forEach { group ->
                            BulletLine(text = group.name.ifBlank { unnamed })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(Res.string.delete_account_blocking_groups_close),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}

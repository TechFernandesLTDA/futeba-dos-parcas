package com.futebadosparcas.ui.onboarding

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.R
import com.futebadosparcas.domain.util.CpfValidator
import com.futebadosparcas.ui.components.SecureScreenEffect
import com.futebadosparcas.ui.components.design.CenteredScrollColumn
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.ui.theme.systemBarsAndImePadding
import com.futebadosparcas.util.AppLogger
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/**
 * Tempo de exibicao do estado de sucesso antes de prosseguir (#1310 L7).
 * Paridade com o web (CheckCircle ~1,4s antes de navegar).
 */
private const val SUCCESS_DISPLAY_MS = 1400L
private const val TAG = "CpfVerificationScreen"

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

/**
 * Tela 2/2 do onboarding obrigatorio: verificacao de CPF e conclusão de mesclagem de contas.
 * Spec: SPEC_FEATURE_PHONE_CPF_VERIFICATION.md (R3, R6, Fase 3 #446)
 */
@Composable
fun CpfVerificationScreen(
    onSuccess: () -> Unit = {},
    viewModel: CpfVerificationViewModel = koinViewModel(),
) {
    SecureScreenEffect(enabled = true)

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingMerge by viewModel.pendingMerge.collectAsStateWithLifecycle()
    var cpf by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    val serverClientId = stringResource(R.string.default_web_client_id)

    LaunchedEffect(Unit) {
        viewModel.refreshPendingMerge()
    }

    LaunchedEffect(state) {
        if (state is CpfVerificationUiState.Success) {
            // #1310 L7: mostra feedback de sucesso antes de prosseguir (paridade web)
            delay(SUCCESS_DISPLAY_MS)
            onSuccess()
        }
    }

    fun startGoogleRelink(useSignInWithGoogleFlow: Boolean = false) {
        scope.launch {
            try {
                val option = if (useSignInWithGoogleFlow) {
                    GetSignInWithGoogleOption.Builder(serverClientId).build()
                } else {
                    GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(serverClientId)
                        .build()
                }
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(option)
                    .build()
                val result = credentialManager.getCredential(request = request, context = context)
                val credential = result.credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    try {
                        val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                        viewModel.relinkGoogle(googleId.idToken)
                    } catch (e: GoogleIdTokenParsingException) {
                        AppLogger.e(TAG, "Invalid Google ID token on relink", e)
                    }
                }
            } catch (e: GetCredentialCancellationException) {
                AppLogger.d(TAG) { "Google relink cancelled by user" }
            } catch (e: NoCredentialException) {
                if (!useSignInWithGoogleFlow) {
                    startGoogleRelink(useSignInWithGoogleFlow = true)
                }
            } catch (e: GetCredentialException) {
                AppLogger.e(TAG, "Google relink credential error: ${e.message}", e)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Google relink unexpected error: ${e.message}", e)
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        CenteredScrollColumn(
            modifier = Modifier
                .systemBarsAndImePadding()
                .padding(AppDimensions.spacing_extraLarge),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center,
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                when (val currentState = state) {
                    is CpfVerificationUiState.Success -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppDimensions.spacing_extraLarge),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = stringResource(
                                    R.string.cpf_success_icon_desc,
                                ),
                                modifier = Modifier.size(72.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(AppDimensions.spacing_medium))
                            Text(
                                text = stringResource(R.string.cpf_success_message),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    is CpfVerificationUiState.RelinkProviders -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppDimensions.spacing_extraLarge),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.account_merge_relink_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.account_merge_relink_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            currentState.errorMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }

                            val isBusy = currentState.busyProvider != null

                            if (CpfVerificationViewModel.PROVIDER_GOOGLE in currentState.providersToRelink) {
                                val linked = CpfVerificationViewModel.PROVIDER_GOOGLE in currentState.relinkedProviders
                                Button(
                                    onClick = { startGoogleRelink() },
                                    enabled = !isBusy && !linked,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    if (currentState.busyProvider == CpfVerificationViewModel.PROVIDER_GOOGLE) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_google),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (linked) {
                                                stringResource(R.string.connected_accounts_link_success)
                                            } else {
                                                stringResource(R.string.account_merge_relink_google)
                                            },
                                        )
                                    }
                                }
                            }

                            if (CpfVerificationViewModel.PROVIDER_APPLE in currentState.providersToRelink) {
                                val linked = CpfVerificationViewModel.PROVIDER_APPLE in currentState.relinkedProviders
                                Button(
                                    onClick = {
                                        context.findActivityOrNull()?.let { viewModel.relinkApple(it) }
                                    },
                                    enabled = !isBusy && !linked,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.onSurface,
                                        contentColor = MaterialTheme.colorScheme.surface,
                                    ),
                                ) {
                                    if (currentState.busyProvider == CpfVerificationViewModel.PROVIDER_APPLE) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.surface,
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_apple),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (linked) {
                                                stringResource(R.string.connected_accounts_link_apple_success)
                                            } else {
                                                stringResource(R.string.account_merge_relink_apple)
                                            },
                                        )
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = { viewModel.finishAfterRelink() },
                                enabled = !isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.account_merge_relink_continue))
                            }
                        }
                    }

                    else -> {
                        val loading = currentState is CpfVerificationUiState.Verifying
                        val errorState = currentState as? CpfVerificationUiState.Error
                        val errorMsg = errorState?.errorResId?.let { stringResource(it) }
                            ?: errorState?.message

                        Column(modifier = Modifier.padding(AppDimensions.spacing_extraLarge)) {
                            if (pendingMerge?.isReady == true) {
                                Box(
                                    modifier = Modifier.size(AppDimensions.icon_extraLarge),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.MergeType,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.height(AppDimensions.spacing_small))
                                Text(
                                    text = stringResource(R.string.account_merge_ready_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                )
                                Spacer(Modifier.height(AppDimensions.spacing_small))
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.account_merge_ready_card_message),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(AppDimensions.spacing_medium),
                                    )
                                }
                                Spacer(Modifier.height(AppDimensions.spacing_medium))

                                if (errorMsg != null) {
                                    Text(
                                        text = errorMsg,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(Modifier.height(AppDimensions.spacing_small))
                                }

                                Button(
                                    onClick = { viewModel.completeReadyMerge() },
                                    enabled = !loading,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    if (loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Spacer(Modifier.size(AppDimensions.spacing_small))
                                        Text(stringResource(R.string.cpf_verifying))
                                    } else {
                                        Text(stringResource(R.string.account_merge_ready_action))
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier.size(AppDimensions.icon_extraLarge),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Badge,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.height(AppDimensions.spacing_small))
                                Text(
                                    text = stringResource(R.string.cpf_verification_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                )
                                Spacer(Modifier.height(AppDimensions.spacing_small))
                                Text(
                                    text = if (pendingMerge?.isPendingCpf == true) {
                                        stringResource(R.string.account_merge_pending_cpf_subtitle)
                                    } else {
                                        stringResource(R.string.cpf_verification_subtitle)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(AppDimensions.spacing_medium))

                                if (errorMsg != null) {
                                    Text(
                                        text = errorMsg,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(Modifier.height(AppDimensions.spacing_small))
                                }

                                OutlinedTextField(
                                    value = cpf,
                                    onValueChange = { input ->
                                        val digits = input.filter { it.isDigit() }.take(11)
                                        cpf = formatProgressive(digits)
                                    },
                                    label = { Text(stringResource(R.string.cpf_label)) },
                                    placeholder = { Text(stringResource(R.string.cpf_placeholder)) },
                                    singleLine = true,
                                    enabled = !loading,
                                    modifier = Modifier.fillMaxWidth(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                    ),
                                    supportingText = { Text(stringResource(R.string.cpf_supporting_text)) },
                                )
                                Spacer(Modifier.height(AppDimensions.spacing_medium))
                                Button(
                                    onClick = { viewModel.verifyCpf(cpf) },
                                    enabled = !loading && CpfValidator.isValid(cpf),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    if (loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Spacer(Modifier.size(AppDimensions.spacing_small))
                                        Text(stringResource(R.string.cpf_verifying))
                                    } else {
                                        Text(
                                            if (pendingMerge?.isPendingCpf == true) {
                                                stringResource(R.string.account_merge_ready_action)
                                            } else {
                                                stringResource(R.string.cpf_finish)
                                            }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(AppDimensions.spacing_medium))
                                Text(
                                    text = stringResource(R.string.cpf_privacy_terms),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Aplica mascara progressiva ao CPF (999.999.999-99) enquanto digita.
 */
private fun formatProgressive(digits: String): String {
    return when {
        digits.length <= 3 -> digits
        digits.length <= 6 -> "${digits.substring(0, 3)}.${digits.substring(3)}"
        digits.length <= 9 ->
            "${digits.substring(0, 3)}.${digits.substring(3, 6)}.${digits.substring(6)}"
        else ->
            "${digits.substring(0, 3)}.${digits.substring(3, 6)}." +
                "${digits.substring(6, 9)}-${digits.substring(9)}"
    }
}

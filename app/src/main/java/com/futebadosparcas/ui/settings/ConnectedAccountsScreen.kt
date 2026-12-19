package com.futebadosparcas.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.R
import com.futebadosparcas.data.repository.LinkedProviderDetail
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.SecureScreenEffect
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.GoogleCredentialErrorMapper
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.launch

private const val TAG = "ConnectedAccountsScreen"
private val PRIMARY_PROVIDER_IDS = setOf("password", "google.com", "apple.com")

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

/**
 * #3190 + Multi-provider: Tela "Contas conectadas" — lista provedores vinculados com detalhes
 * de e-mail/telefone, permite vincular/desvincular Google e Conta Apple, definir senha de acesso
 * e orienta unificação caso a conta OAuth já esteja associada a outro cadastro.
 */
@Composable
fun ConnectedAccountsScreen(
    viewModel: ConnectedAccountsViewModel,
    onOpenSecurityCenter: (() -> Unit)? = null
) {
    SecureScreenEffect(enabled = true)

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    // Eventos transitórios → snackbar
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            val msg = when (event) {
                is ConnectedAccountsEvent.ShowSuccess -> resources.getString(event.messageRes)
                is ConnectedAccountsEvent.ShowError -> resources.getString(event.messageRes)
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    val success = uiState as? ConnectedAccountsUiState.Success
    val providers = success?.providers.orEmpty()
    val providerDetailsByProvider = remember(success?.providerDetails) {
        success?.providerDetails.orEmpty().associateBy { it.providerId }
    }
    val hasGoogle = providers.contains(ConnectedAccountsViewModel.PROVIDER_GOOGLE)
    val hasApple = providers.contains(ConnectedAccountsViewModel.PROVIDER_APPLE)
    val hasPassword = providers.contains(ConnectedAccountsViewModel.PROVIDER_PASSWORD)
    val canSetPassword = !hasPassword && !success?.primaryEmail.isNullOrBlank()
    val primaryCount = providers.count { it in PRIMARY_PROVIDER_IDS }
    val canUnlinkGoogle = hasGoogle && primaryCount > 1
    val canUnlinkApple = hasApple && primaryCount > 1

    val busyProvider = success?.busyProvider
    val isAnyBusy = busyProvider != null
    val isGoogleBusy = busyProvider == ConnectedAccountsViewModel.PROVIDER_GOOGLE
    val isAppleBusy = busyProvider == ConnectedAccountsViewModel.PROVIDER_APPLE
    val isPasswordBusy = busyProvider == ConnectedAccountsViewModel.PROVIDER_PASSWORD

    var confirmUnlinkProvider by remember { mutableStateOf<String?>(null) }
    var showSetPasswordDialog by remember { mutableStateOf(false) }

    // Lança o fluxo do Credential Manager com fallback GetSignInWithGoogleOption em NoCredentialException.
    fun startGoogleLink(useSignInWithGoogleFlow: Boolean = false) {
        scope.launch {
            val serverClientId = resources.getString(R.string.default_web_client_id)
            try {
                val credentialOption = if (useSignInWithGoogleFlow) {
                    GetSignInWithGoogleOption.Builder(serverClientId).build()
                } else {
                    GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(serverClientId)
                        .build()
                }
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(credentialOption)
                    .build()
                val result = credentialManager.getCredential(request = request, context = context)
                val credential = result.credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    try {
                        val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                        viewModel.linkGoogleAccount(googleId.idToken)
                    } catch (e: GoogleIdTokenParsingException) {
                        AppLogger.e(TAG, "Invalid Google ID token", e)
                        snackbarHostState.showSnackbar(resources.getString(R.string.connected_accounts_link_error))
                    }
                } else {
                    AppLogger.e(TAG, "Unexpected credential type: ${credential.type}")
                    snackbarHostState.showSnackbar(resources.getString(R.string.connected_accounts_link_error))
                }
            } catch (e: GetCredentialCancellationException) {
                // Cancelamento pelo usuário é silencioso
                AppLogger.d(TAG) { "Google link cancelled by user" }
            } catch (e: NoCredentialException) {
                if (!useSignInWithGoogleFlow) {
                    AppLogger.d(TAG) { "No credential in sheet; retrying with Sign in with Google flow" }
                    startGoogleLink(useSignInWithGoogleFlow = true)
                } else {
                    val errRes = GoogleCredentialErrorMapper.map(e)
                    snackbarHostState.showSnackbar(resources.getString(errRes))
                }
            } catch (e: GetCredentialException) {
                AppLogger.e(TAG, "Google link GetCredentialException: ${e.type}", e)
                val errRes = GoogleCredentialErrorMapper.map(e)
                snackbarHostState.showSnackbar(resources.getString(errRes))
            } catch (e: Exception) {
                AppLogger.e(TAG, "Google link credential failed", e)
                snackbarHostState.showSnackbar(resources.getString(R.string.connected_accounts_link_error))
            }
        }
    }

    fun startAppleLink() {
        val activity = context.findActivityOrNull()
        if (activity == null) {
            scope.launch {
                snackbarHostState.showSnackbar(resources.getString(R.string.connected_accounts_link_apple_error))
            }
            return
        }
        viewModel.linkAppleAccount(activity)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .adaptiveContentWidth()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.connected_accounts_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            ) {
                Text(
                    text = stringResource(R.string.connected_accounts_sync_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }

            // Lista de provedores vinculados com detalhe de e-mail / relay privado Apple / telefone
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    if (providers.isEmpty()) {
                        Text(
                            text = stringResource(R.string.connected_accounts_subtitle),
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        providers.forEachIndexed { index, providerId ->
                            ProviderRow(
                                providerId = providerId,
                                detail = providerDetailsByProvider[providerId],
                                fallbackEmail = success?.primaryEmail
                            )
                            if (index < providers.lastIndex) HorizontalDivider()
                        }
                    }
                }
            }

            // Ações Google
            if (!hasGoogle) {
                Button(
                    onClick = { startGoogleLink() },
                    enabled = !isAnyBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large)
                ) {
                    if (isGoogleBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_google),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.connected_accounts_link_google),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { confirmUnlinkProvider = ConnectedAccountsViewModel.PROVIDER_GOOGLE },
                    enabled = canUnlinkGoogle && !isAnyBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    if (isGoogleBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.LinkOff, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.connected_accounts_unlink_google),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Ações Apple
            if (!hasApple) {
                Button(
                    onClick = { startAppleLink() },
                    enabled = !isAnyBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    if (isAppleBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.surface
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_apple),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.connected_accounts_link_apple),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { confirmUnlinkProvider = ConnectedAccountsViewModel.PROVIDER_APPLE },
                    enabled = canUnlinkApple && !isAnyBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    if (isAppleBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.LinkOff, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.connected_accounts_unlink_apple),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Definir senha de acesso quando usuário tem e-mail mas ainda não vinculou "password"
            if (canSetPassword) {
                OutlinedButton(
                    onClick = { showSetPasswordDialog = true },
                    enabled = !isAnyBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large)
                ) {
                    if (isPasswordBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.Lock, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.connected_accounts_set_password),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if ((hasGoogle && !canUnlinkGoogle) || (hasApple && !canUnlinkApple)) {
                Text(
                    text = stringResource(R.string.connected_accounts_cannot_unlink),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (onOpenSecurityCenter != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Card(
                    onClick = onOpenSecurityCenter,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.security_center_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = stringResource(R.string.security_center_entry_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }

    val pendingProvider = confirmUnlinkProvider
    if (pendingProvider != null) {
        val isAppleDialog = pendingProvider == ConnectedAccountsViewModel.PROVIDER_APPLE
        AlertDialog(
            onDismissRequest = { confirmUnlinkProvider = null },
            title = {
                Text(
                    stringResource(
                        if (isAppleDialog) R.string.connected_accounts_unlink_apple_confirm_title
                        else R.string.connected_accounts_unlink_confirm_title
                    )
                )
            },
            text = {
                Text(
                    stringResource(
                        if (isAppleDialog) R.string.connected_accounts_unlink_apple_confirm_desc
                        else R.string.connected_accounts_unlink_confirm_desc
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUnlinkProvider = null
                        if (isAppleDialog) viewModel.unlinkAppleAccount()
                        else viewModel.unlinkGoogleAccount()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        stringResource(
                            if (isAppleDialog) R.string.connected_accounts_unlink_apple
                            else R.string.connected_accounts_unlink_google
                        ),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmUnlinkProvider = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showSetPasswordDialog) {
        SetAccessPasswordDialog(
            email = success?.primaryEmail.orEmpty(),
            onDismiss = { showSetPasswordDialog = false },
            onConfirm = { newPassword ->
                showSetPasswordDialog = false
                viewModel.linkEmailPassword(newPassword)
            }
        )
    }

    val duplicateProvider = success?.duplicateCredentialProvider
    if (duplicateProvider != null) {
        val providerLabel = if (duplicateProvider == ConnectedAccountsViewModel.PROVIDER_APPLE) {
            stringResource(R.string.connected_accounts_provider_apple)
        } else {
            stringResource(R.string.connected_accounts_provider_google)
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissDuplicateCredentialDialog() },
            icon = {
                Icon(
                    imageVector = Icons.Default.MergeType,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(stringResource(R.string.connected_accounts_duplicate_title, providerLabel))
            },
            text = {
                Text(stringResource(R.string.connected_accounts_duplicate_message, providerLabel))
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.dismissDuplicateCredentialDialog() },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.confirm))
                }
            }
        )
    }
}

@Composable
private fun SetAccessPasswordDialog(
    email: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    val passwordsMatch = password.length >= 6 && password == confirmPassword

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(R.string.connected_accounts_set_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (email.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.connected_accounts_set_password_desc, email),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.delete_account_reauth_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text(stringResource(R.string.connected_accounts_confirm_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    isError = confirmPassword.isNotEmpty() && password != confirmPassword,
                    supportingText = {
                        if (confirmPassword.isNotEmpty() && password != confirmPassword) {
                            Text(stringResource(R.string.connected_accounts_password_mismatch))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password) },
                enabled = passwordsMatch,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.confirm))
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
private fun ProviderRow(
    providerId: String,
    detail: LinkedProviderDetail?,
    fallbackEmail: String?
) {
    val labelRes: Int? = when (providerId) {
        "password" -> R.string.connected_accounts_provider_password
        "google.com" -> R.string.connected_accounts_provider_google
        "apple.com" -> R.string.connected_accounts_provider_apple
        "phone" -> R.string.connected_accounts_provider_phone
        else -> null
    }
    val icon: ImageVector? = when (providerId) {
        "password" -> Icons.Default.Lock
        "phone" -> Icons.Default.Phone
        else -> Icons.Default.AccountCircle
    }

    val isPrivateRelay = detail?.isApplePrivateRelay == true
    val secondaryIdentifier = when {
        providerId == "phone" -> detail?.phoneNumber
        isPrivateRelay -> null
        !detail?.email.isNullOrBlank() -> detail?.email
        providerId == "password" && !fallbackEmail.isNullOrBlank() -> fallbackEmail
        else -> null
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (providerId) {
            "google.com" -> Icon(
                painter = painterResource(R.drawable.ic_google),
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            "apple.com" -> Icon(
                painter = painterResource(R.drawable.ic_apple),
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            else -> icon?.let {
                Icon(it, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = labelRes?.let { stringResource(it) } ?: providerId,
                fontWeight = FontWeight.Medium
            )
            if (isPrivateRelay) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.connected_accounts_apple_private_email),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            } else if (!secondaryIdentifier.isNullOrBlank()) {
                Text(
                    text = secondaryIdentifier,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        SuggestionChip(
            onClick = {},
            label = { Text(stringResource(R.string.connected_accounts_connected)) }
        )
    }
}

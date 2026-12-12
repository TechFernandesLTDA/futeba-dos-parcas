package com.futebadosparcas.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.theme.AppDimensions
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.R
import com.futebadosparcas.util.AppLogger
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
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
 * #3190 + Multi-provider: Tela "Contas conectadas" — lista provedores vinculados e
 * permite vincular/desvincular Google e Conta Apple sincronizados entre Android, iOS e Web.
 */
@Composable
fun ConnectedAccountsScreen(
    viewModel: ConnectedAccountsViewModel
) {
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
    val providers = success?.providers ?: emptyList()
    val hasGoogle = providers.contains("google.com")
    val hasApple = providers.contains("apple.com")
    val primaryCount = providers.count { it in PRIMARY_PROVIDER_IDS }
    val canUnlinkGoogle = hasGoogle && primaryCount > 1
    val canUnlinkApple = hasApple && primaryCount > 1
    val isBusy = (success?.isLinking == true) || (success?.isUnlinking == true)

    var confirmUnlinkProvider by remember { mutableStateOf<String?>(null) }

    // Lança o fluxo do Credential Manager para obter o idToken do Google.
    fun startGoogleLink() {
        scope.launch {
            try {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(resources.getString(R.string.default_web_client_id))
                    .build()
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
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
            } catch (e: GetCredentialException) {
                AppLogger.d(TAG) { "Google link credential cancelled: ${e.message}" }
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

            // Lista de provedores vinculados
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
                            ProviderRow(providerId)
                            if (index < providers.lastIndex) HorizontalDivider()
                        }
                    }
                }
            }

            // Ações Google
            if (!hasGoogle) {
                Button(
                    onClick = { startGoogleLink() },
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large)
                ) {
                    if (success?.isLinking == true) {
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
                    onClick = { confirmUnlinkProvider = "google.com" },
                    enabled = canUnlinkGoogle && !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    if (success?.isUnlinking == true) {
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
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    if (success?.isLinking == true) {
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
                    onClick = { confirmUnlinkProvider = "apple.com" },
                    enabled = canUnlinkApple && !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    if (success?.isUnlinking == true) {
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

            if ((hasGoogle && !canUnlinkGoogle) || (hasApple && !canUnlinkApple)) {
                Text(
                    text = stringResource(R.string.connected_accounts_cannot_unlink),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    val pendingProvider = confirmUnlinkProvider
    if (pendingProvider != null) {
        val isAppleDialog = pendingProvider == "apple.com"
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
                    }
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
                TextButton(onClick = { confirmUnlinkProvider = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun ProviderRow(providerId: String) {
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
        }
        SuggestionChip(
            onClick = {},
            label = { Text(stringResource(R.string.connected_accounts_connected)) }
        )
    }
}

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
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.futebadosparcas.compose.auth.LinkedProviderInfo
import com.futebadosparcas.compose.auth.SocialAuthBridge
import com.futebadosparcas.compose.auth.SocialAuthHolder
import com.futebadosparcas.compose.auth.SocialAuthOutcome
import com.futebadosparcas.compose.di.koinInjectOrNull
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.cancel
import com.futebadosparcas.compose.resources.cd_back
import com.futebadosparcas.domain.model.AccountMergeRequestResult
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.platform.storage.PreferencesService
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Armazena pedido pendente de unificação de contas (`requestAccountMerge`) em memória e
 * `PreferencesService`, permitindo transição contínua entre `ConnectedAccountsRouteScreen`
 * e `VerificationRouteScreen`.
 */
internal object PendingAccountMergeStore {
    private const val KEY_REQUEST_ID = "pending_account_merge_request_id"
    private const val KEY_STATUS = "pending_account_merge_status"
    private const val KEY_CPF_RELATION = "pending_account_merge_cpf_relation"

    private var cached: AccountMergeRequestResult? = null

    fun save(result: AccountMergeRequestResult, preferences: PreferencesService?) {
        cached = result
        preferences?.putString(KEY_REQUEST_ID, result.requestId)
        preferences?.putString(KEY_STATUS, result.status)
        preferences?.putString(KEY_CPF_RELATION, result.cpfRelation)
    }

    fun load(preferences: PreferencesService?): AccountMergeRequestResult? {
        cached?.takeIf { it.requestId.isNotBlank() }?.let { return it }
        val reqId = preferences?.getString(KEY_REQUEST_ID, null)?.trim().orEmpty()
        if (reqId.isEmpty()) return null
        val status = preferences?.getString(KEY_STATUS, "pending_cpf")?.trim().orEmpty().ifEmpty { "pending_cpf" }
        val relation = preferences?.getString(KEY_CPF_RELATION, "")?.trim().orEmpty()
        return AccountMergeRequestResult(
            requestId = reqId,
            status = status,
            cpfRelation = relation
        ).also { cached = it }
    }

    fun clear(preferences: PreferencesService?) {
        cached = null
        preferences?.remove(KEY_REQUEST_ID)
        preferences?.remove(KEY_STATUS)
        preferences?.remove(KEY_CPF_RELATION)
    }
}

private val PRIMARY_PROVIDER_IDS = setOf("apple.com", "google.com", "password")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ConnectedAccountsRouteScreen(
    dataSource: FirebaseDataSource?,
    socialAuthBridge: SocialAuthBridge? = SocialAuthHolder.bridge,
    onNavigateBack: () -> Unit,
    onOpenVerification: () -> Unit,
    onOpenSecurityCenter: (() -> Unit)? = null
) {
    val preferences = koinInjectOrNull<PreferencesService>()
    val scope = rememberCoroutineScope()

    var refreshTick by remember { mutableIntStateOf(0) }
    var currentUser by remember { mutableStateOf<User?>(null) }
    var linkedProviders by remember(socialAuthBridge, refreshTick) {
        mutableStateOf(socialAuthBridge?.getLinkedProviders().orEmpty())
    }
    var loadingProvider by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var hasCollisionError by remember { mutableStateOf(false) }
    var isClaimingCollision by remember { mutableStateOf(false) }

    var showSetPasswordDialog by remember { mutableStateOf(false) }
    var pendingUnlinkProviderId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(dataSource, socialAuthBridge, refreshTick) {
        linkedProviders = socialAuthBridge?.getLinkedProviders().orEmpty()
        if (dataSource != null) {
            currentUser = dataSource.getCurrentUser().getOrNull()
        }
    }

    val appleProvider = linkedProviders.firstOrNull { it.providerId == "apple.com" }
    val googleProvider = linkedProviders.firstOrNull { it.providerId == "google.com" }
    val passwordProvider = linkedProviders.firstOrNull { it.providerId == "password" }
    val phoneProvider = linkedProviders.firstOrNull { it.providerId == "phone" }

    val linkedPrimaryCount = remember(linkedProviders) {
        linkedProviders.map { it.providerId }.filter { it in PRIMARY_PROVIDER_IDS }.distinct().size
    }

    val resolvedEmail = remember(linkedProviders, currentUser, socialAuthBridge, refreshTick) {
        passwordProvider?.email?.takeIf { it.isNotBlank() }
            ?: googleProvider?.email?.takeIf { it.isNotBlank() }
            ?: appleProvider?.email?.takeIf { it.isNotBlank() }
            ?: socialAuthBridge?.getCurrentUserEmail()?.takeIf { it.isNotBlank() }
            ?: currentUser?.email?.takeIf { it.isNotBlank() }
    }

    fun handleBridgeOutcome(
        providerLabel: String,
        actionVerb: String,
        outcome: SocialAuthOutcome,
        errorMessage: String?
    ) {
        loadingProvider = null
        when (outcome) {
            SocialAuthOutcome.SUCCESS -> {
                hasCollisionError = false
                statusIsError = false
                statusMessage = "$providerLabel $actionVerb com sucesso!"
                refreshTick += 1
            }
            SocialAuthOutcome.CANCELLED -> {
                // Cancelamento voluntário pelo usuário: não polui a tela com erro.
            }
            SocialAuthOutcome.FAILED -> {
                val raw = errorMessage.orEmpty()
                val isCollision = raw.contains(SocialAuthHolder.CREDENTIAL_ALREADY_IN_USE_MARKER, ignoreCase = true) ||
                    raw.contains("credential-already-in-use", ignoreCase = true)
                hasCollisionError = isCollision
                statusIsError = true
                statusMessage = if (isCollision) {
                    "Esta conta $providerLabel já está vinculada a outro perfil do Futeba dos Parças. Você pode unificar os dois perfis abaixo sem perder seu histórico."
                } else {
                    raw.removePrefix("REQUIRES_RECENT_LOGIN:").trim()
                        .ifEmpty { "Não foi possível atualizar o vínculo com $providerLabel." }
                }
                refreshTick += 1
            }
        }
    }

    if (showSetPasswordDialog) {
        SetAccountPasswordDialog(
            email = resolvedEmail.orEmpty(),
            isSubmitting = loadingProvider == "password",
            onDismiss = {
                if (loadingProvider != "password") {
                    showSetPasswordDialog = false
                }
            },
            onConfirm = { newPassword ->
                val bridge = socialAuthBridge
                if (bridge == null) {
                    statusIsError = true
                    statusMessage = "Definição de senha não disponível neste ambiente."
                    showSetPasswordDialog = false
                    return@SetAccountPasswordDialog
                }
                loadingProvider = "password"
                statusMessage = null
                bridge.linkEmailPassword(newPassword) { outcome, error ->
                    if (outcome == SocialAuthOutcome.SUCCESS) {
                        showSetPasswordDialog = false
                    }
                    handleBridgeOutcome("Senha de acesso", "definida", outcome, error)
                }
            }
        )
    }

    pendingUnlinkProviderId?.let { targetProviderId ->
        val targetName = providerDisplayName(targetProviderId)
        AlertDialog(
            onDismissRequest = { pendingUnlinkProviderId = null },
            title = { Text("Desvincular $targetName?") },
            text = {
                Text(
                    "Você continuará acessando sua conta pelos demais métodos conectados. " +
                        "Deseja remover o vínculo com $targetName agora?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val providerToUnlink = targetProviderId
                        pendingUnlinkProviderId = null
                        val bridge = socialAuthBridge ?: return@Button
                        loadingProvider = providerToUnlink
                        statusMessage = null
                        bridge.unlinkProvider(providerToUnlink) { outcome, error ->
                            handleBridgeOutcome(targetName, "desvinculado", outcome, error)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Desvincular")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingUnlinkProviderId = null },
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
                title = "Contas Conectadas",
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.cd_back)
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
                Text(
                    text = "Métodos de acesso da sua conta",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Conecte Apple, Google e senha ao mesmo perfil para entrar de qualquer aparelho sem criar contas duplicadas.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!statusMessage.isNullOrBlank()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        colors = CardDefaults.cardColors(
                            containerColor = if (statusIsError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (statusIsError) Icons.Filled.WarningAmber else Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = if (statusIsError) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    }
                                )
                                Text(
                                    text = statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (statusIsError) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    }
                                )
                            }

                            if (hasCollisionError) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (socialAuthBridge?.hasPendingCollisionCredential == true && dataSource != null) {
                                        Button(
                                            onClick = {
                                                if (isClaimingCollision) return@Button
                                                isClaimingCollision = true
                                                socialAuthBridge.claimCollidingCredentialForMerge { outcome, tokenOrErr ->
                                                    if (outcome != SocialAuthOutcome.SUCCESS || tokenOrErr.isNullOrBlank()) {
                                                        isClaimingCollision = false
                                                        statusIsError = true
                                                        statusMessage = tokenOrErr ?: "Não foi possível iniciar a unificação de contas."
                                                        return@claimCollidingCredentialForMerge
                                                    }
                                                    scope.launch {
                                                        try {
                                                            dataSource.requestAccountMergeViaCallable(tokenOrErr).fold(
                                                                onSuccess = { mergeReq ->
                                                                    PendingAccountMergeStore.save(mergeReq, preferences)
                                                                    hasCollisionError = false
                                                                    onOpenVerification()
                                                                },
                                                                onFailure = { err ->
                                                                    statusIsError = true
                                                                    statusMessage = FirestoreErrorMapper.toUserMessage(
                                                                        err.message,
                                                                        "solicitar unificação de contas"
                                                                    )
                                                                }
                                                            )
                                                        } finally {
                                                            isClaimingCollision = false
                                                            refreshTick += 1
                                                        }
                                                    }
                                                }
                                            },
                                            enabled = !isClaimingCollision && loadingProvider == null,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            if (isClaimingCollision) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Spacer(Modifier.width(8.dp))
                                            } else {
                                                Icon(Icons.Filled.MergeType, contentDescription = null)
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            Text("Entrar e unificar perfis")
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = onOpenVerification,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Verificação de CPF")
                                    }
                                }
                            }
                        }
                    }
                }

                // 1. Apple
                val appleEmail = appleProvider?.email?.takeIf { it.isNotBlank() }
                val isPrivateAppleRelay = appleEmail?.endsWith("@privaterelay.appleid.com", ignoreCase = true) == true
                ConnectedProviderCard(
                    title = "Apple",
                    subtitle = when {
                        appleProvider != null && !appleEmail.isNullOrBlank() -> appleEmail
                        appleProvider != null -> "ID Apple conectado"
                        socialAuthBridge?.appleSignInAvailable == true -> "Não conectado"
                        else -> "Disponível em aparelhos iOS"
                    },
                    badgeText = if (isPrivateAppleRelay) "E-mail privado Apple" else null,
                    helperNote = if (isPrivateAppleRelay) {
                        "Você escolheu ocultar seu e-mail no Sign in with Apple. A Apple encaminha mensagens automaticamente para seu ID Apple."
                    } else null,
                    isLinked = appleProvider != null,
                    isLoading = loadingProvider == "apple.com",
                    canLink = socialAuthBridge?.appleSignInAvailable == true && loadingProvider == null && !isClaimingCollision,
                    canUnlink = appleProvider != null && linkedPrimaryCount > 1 && loadingProvider == null && !isClaimingCollision,
                    solePrimaryWarning = appleProvider != null && linkedPrimaryCount <= 1,
                    linkLabel = "Conectar Apple",
                    onLink = {
                        val bridge = socialAuthBridge ?: return@ConnectedProviderCard
                        loadingProvider = "apple.com"
                        statusMessage = null
                        hasCollisionError = false
                        bridge.linkWithApple { outcome, error ->
                            handleBridgeOutcome("Apple", "vinculada", outcome, error)
                        }
                    },
                    onUnlink = { pendingUnlinkProviderId = "apple.com" }
                )

                // 2. Google
                val googleEmail = googleProvider?.email?.takeIf { it.isNotBlank() }
                ConnectedProviderCard(
                    title = "Google",
                    subtitle = when {
                        googleProvider != null && !googleEmail.isNullOrBlank() -> googleEmail
                        googleProvider != null -> "Conta Google conectada"
                        socialAuthBridge?.googleSignInAvailable == true -> "Não conectado"
                        else -> "Indisponível neste ambiente"
                    },
                    badgeText = null,
                    helperNote = null,
                    isLinked = googleProvider != null,
                    isLoading = loadingProvider == "google.com",
                    canLink = socialAuthBridge?.googleSignInAvailable == true && loadingProvider == null && !isClaimingCollision,
                    canUnlink = googleProvider != null && linkedPrimaryCount > 1 && loadingProvider == null && !isClaimingCollision,
                    solePrimaryWarning = googleProvider != null && linkedPrimaryCount <= 1,
                    linkLabel = "Conectar Google",
                    onLink = {
                        val bridge = socialAuthBridge ?: return@ConnectedProviderCard
                        loadingProvider = "google.com"
                        statusMessage = null
                        hasCollisionError = false
                        bridge.linkWithGoogle { outcome, error ->
                            handleBridgeOutcome("Google", "vinculado", outcome, error)
                        }
                    },
                    onUnlink = { pendingUnlinkProviderId = "google.com" }
                )

                // 3. E-mail e Senha
                ConnectedProviderCard(
                    title = "E-mail e Senha",
                    subtitle = when {
                        passwordProvider != null && !resolvedEmail.isNullOrBlank() -> "Senha ativa para $resolvedEmail"
                        passwordProvider != null -> "Senha de acesso configurada"
                        !resolvedEmail.isNullOrBlank() -> "Sem senha própria ($resolvedEmail)"
                        else -> "Nenhum e-mail identificado na conta"
                    },
                    badgeText = if (passwordProvider == null) "Login social" else null,
                    helperNote = if (passwordProvider == null && !resolvedEmail.isNullOrBlank()) {
                        "Defina uma senha para também poder entrar com e-mail e senha na Web, Android e iOS."
                    } else null,
                    isLinked = passwordProvider != null,
                    isLoading = loadingProvider == "password",
                    canLink = passwordProvider == null &&
                        !resolvedEmail.isNullOrBlank() &&
                        socialAuthBridge != null &&
                        loadingProvider == null &&
                        !isClaimingCollision,
                    canUnlink = passwordProvider != null && linkedPrimaryCount > 1 && loadingProvider == null && !isClaimingCollision,
                    solePrimaryWarning = passwordProvider != null && linkedPrimaryCount <= 1,
                    linkLabel = "Definir senha",
                    onLink = { showSetPasswordDialog = true },
                    onUnlink = { pendingUnlinkProviderId = "password" }
                )

                // 4. Telefone
                val phoneNumber = phoneProvider?.phoneNumber?.takeIf { it.isNotBlank() }
                    ?: currentUser?.phone?.takeIf { it.isNotBlank() }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Phone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "Telefone",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = phoneNumber ?: "Não vinculado",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            ProviderStatusChip(isLinked = !phoneNumber.isNullOrBlank())
                        }
                    }
                }

                if (onOpenSecurityCenter != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Central de Segurança",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "Configure Passkeys (Face ID / Touch ID), 2FA TOTP, sessões ativas e verifique recibos pós-quânticos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                            Button(
                                onClick = onOpenSecurityCenter,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Security, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Abrir Central de Segurança")
                            }
                        }
                    }
                }

                // Atalho para Verificação de CPF e Unificação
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Verified,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Verificação de CPF e Unificação",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = "Valide seu CPF para liberar criação de grupos e jogos, ou conclua uma unificação pendente entre duas contas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onOpenVerification,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Security, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Abrir Verificação de CPF")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectedProviderCard(
    title: String,
    subtitle: String,
    badgeText: String?,
    helperNote: String?,
    isLinked: Boolean,
    isLoading: Boolean,
    canLink: Boolean,
    canUnlink: Boolean,
    solePrimaryWarning: Boolean,
    linkLabel: String,
    onLink: () -> Unit,
    onUnlink: () -> Unit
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = when (title) {
                            "E-mail e Senha" -> Icons.Filled.Lock
                            "Apple" -> Icons.Filled.Security
                            else -> Icons.Filled.Email
                        },
                        contentDescription = null,
                        tint = if (isLinked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                ProviderStatusChip(isLinked = isLinked)
            }

            if (!badgeText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (!helperNote.isNullOrBlank()) {
                Text(
                    text = helperNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isLinked) {
                if (solePrimaryWarning) {
                    Text(
                        text = "Este é seu único método principal de login. Conecte outro método antes de desvincular.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    OutlinedButton(
                        onClick = onUnlink,
                        enabled = canUnlink && !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                        } else {
                            Icon(Icons.Filled.LinkOff, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Desvincular $title")
                    }
                }
            } else {
                Button(
                    onClick = onLink,
                    enabled = canLink && !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Filled.Link, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(linkLabel)
                }
            }
        }
    }
}

@Composable
private fun ProviderStatusChip(isLinked: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isLinked) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }
    ) {
        Text(
            text = if (isLinked) "Conectado" else "Não conectado",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isLinked) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SetAccountPasswordDialog(
    email: String,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Definir senha") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (email.isNotBlank()) {
                        "Defina uma senha para acessar sua conta também pelo e-mail $email."
                    } else {
                        "Defina uma senha de pelo menos 6 caracteres para sua conta."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        validationError = null
                    },
                    label = { Text("Nova senha") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (passwordVisible) "Ocultar senha" else "Mostrar senha"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        validationError = null
                    },
                    label = { Text("Confirmar nova senha") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = password.trim()
                    when {
                        clean.length < 6 -> {
                            validationError = "A senha deve ter pelo menos 6 caracteres."
                        }
                        clean != confirmPassword.trim() -> {
                            validationError = "As senhas informadas não coincidem."
                        }
                        else -> onConfirm(clean)
                    }
                },
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("Salvar senha")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(Res.string.cancel))
            }
        }
    )
}

internal fun providerDisplayName(providerId: String): String = when (providerId.trim().lowercase()) {
    "apple.com" -> "Apple"
    "google.com" -> "Google"
    "password" -> "Senha"
    "phone" -> "Telefone"
    else -> providerId
}

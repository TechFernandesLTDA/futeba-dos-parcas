package com.futebadosparcas.compose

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.futebadosparcas.compose.auth.SocialAuthBridge
import com.futebadosparcas.compose.auth.SocialAuthHolder
import com.futebadosparcas.compose.auth.SocialAuthOutcome
import com.futebadosparcas.compose.di.koinInjectOrNull
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.cd_back
import com.futebadosparcas.domain.model.AccountMergeRequestResult
import com.futebadosparcas.domain.util.CpfValidator
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.platform.storage.PreferencesService
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Tela de Verificação de CPF (antifraude / perfil completo) e Conclusão de Unificação de Contas
 * (`verifyCpfViaCallable` + `completeAccountMergeViaCallable` + revinculação OAuth).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VerificationRouteScreen(
    dataSource: FirebaseDataSource?,
    socialAuthBridge: SocialAuthBridge? = SocialAuthHolder.bridge,
    onNavigateBack: () -> Unit,
    onOpenConnectedAccounts: () -> Unit,
    onVerificationCompleted: (() -> Unit)? = null
) {
    val preferences = koinInjectOrNull<PreferencesService>()
    val scope = rememberCoroutineScope()

    var pendingMerge by remember {
        mutableStateOf<AccountMergeRequestResult?>(PendingAccountMergeStore.load(preferences))
    }
    var cpfInput by rememberSaveable { mutableStateOf("") }
    var cpfTouched by rememberSaveable { mutableStateOf(false) }
    var cpfError by remember { mutableStateOf<String?>(null) }

    var showManualMergeInput by rememberSaveable { mutableStateOf(false) }
    var manualMergeRequestId by rememberSaveable { mutableStateOf("") }

    var isSubmitting by remember { mutableStateOf(false) }
    var relinkingProvider by remember { mutableStateOf<String?>(null) }
    var providersToRelink by remember { mutableStateOf<List<String>>(emptyList()) }
    var verifiedSuccess by rememberSaveable { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    val strippedCpf = remember(cpfInput) { CpfValidator.strip(cpfInput) }

    fun validateCpfOrSetError(): String? {
        if (strippedCpf.isEmpty()) {
            cpfError = "Informe os 11 dígitos do seu CPF."
            return null
        }
        if (!CpfValidator.isValid(strippedCpf)) {
            cpfError = "CPF inválido. Confira os dígitos informados."
            return null
        }
        cpfError = null
        return strippedCpf
    }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = "Verificação de CPF",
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
                .adaptiveContentWidth(maxWidth = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Verified,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = "Proteção antifraude e perfil verificado",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                }

                Text(
                    text = "A verificação de CPF protege as peladas contra perfis falsos, garante uma única conta por jogador e libera a criação de grupos, jogos e controle ao vivo. Seu CPF nunca aparece publicamente (LGPD).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Card de Unificação Pendente (quando veio de colisão Multi-Account)
                pendingMerge?.let { mergeReq ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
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
                                    imageVector = Icons.Filled.MergeType,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = "Unificação de contas pronta para conclusão",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            Text(
                                text = if (mergeReq.isReady) {
                                    "Seu CPF já foi reconciliado entre os dois perfis. Toque abaixo para consolidar seu histórico, jogos e conquistas na conta atual."
                                } else {
                                    "Confirme seu CPF abaixo para comprovar titularidade e unificar os dois perfis em uma única conta."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )

                            if (mergeReq.isReady) {
                                Button(
                                    onClick = {
                                        if (isSubmitting || dataSource == null) return@Button
                                        isSubmitting = true
                                        feedbackMessage = null
                                        scope.launch {
                                            try {
                                                dataSource.completeAccountMergeViaCallable(
                                                    requestId = mergeReq.requestId,
                                                    cpf = null
                                                ).fold(
                                                    onSuccess = { mergeResult ->
                                                        PendingAccountMergeStore.clear(preferences)
                                                        pendingMerge = null
                                                        providersToRelink = mergeResult.providersToRelink
                                                        verifiedSuccess = true
                                                        feedbackIsError = false
                                                        feedbackMessage = "Contas unificadas com sucesso! Seu histórico foi consolidado."
                                                    },
                                                    onFailure = { err ->
                                                        feedbackIsError = true
                                                        feedbackMessage = FirestoreErrorMapper.toUserMessage(
                                                            err.message,
                                                            "concluir a unificação de contas"
                                                        )
                                                    }
                                                )
                                            } finally {
                                                isSubmitting = false
                                            }
                                        }
                                    },
                                    enabled = !isSubmitting && dataSource != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    if (isSubmitting) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text("Concluir Unificação Agora")
                                }
                            }

                            TextButton(
                                onClick = {
                                    PendingAccountMergeStore.clear(preferences)
                                    pendingMerge = null
                                },
                                enabled = !isSubmitting,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Cancelar pedido de unificação")
                            }
                        }
                    }
                }

                // Banner de feedback (Sucesso / Erro)
                if (!feedbackMessage.isNullOrBlank()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        colors = CardDefaults.cardColors(
                            containerColor = if (feedbackIsError) {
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
                                imageVector = if (feedbackIsError) Icons.Filled.WarningAmber else Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (feedbackIsError) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                }
                            )
                            Text(
                                text = feedbackMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (feedbackIsError) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                }
                            )
                        }
                    }
                }

                // Card de Revinculação de Provedores pós-unificação
                if (providersToRelink.isNotEmpty() && socialAuthBridge != null) {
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
                                text = "Reconecte seus logins sociais",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "A conta anterior foi unificada. Você já pode vincular os provedores abaixo diretamente neste perfil canônico:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                providersToRelink.forEach { providerId ->
                                    val label = providerDisplayName(providerId)
                                    Button(
                                        onClick = {
                                            if (relinkingProvider != null) return@Button
                                            relinkingProvider = providerId
                                            val callback: (SocialAuthOutcome, String?) -> Unit = { outcome, err ->
                                                relinkingProvider = null
                                                if (outcome == SocialAuthOutcome.SUCCESS) {
                                                    providersToRelink = providersToRelink.filterNot { it == providerId }
                                                    feedbackIsError = false
                                                    feedbackMessage = "$label revinculado com sucesso!"
                                                } else if (outcome == SocialAuthOutcome.FAILED) {
                                                    feedbackIsError = true
                                                    feedbackMessage = err ?: "Falha ao revincular $label."
                                                }
                                            }
                                            when (providerId) {
                                                "apple.com" -> socialAuthBridge.linkWithApple(callback)
                                                "google.com" -> socialAuthBridge.linkWithGoogle(callback)
                                                else -> {
                                                    relinkingProvider = null
                                                    onOpenConnectedAccounts()
                                                }
                                            }
                                        },
                                        enabled = relinkingProvider == null,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        if (relinkingProvider == providerId) {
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
                                        Text("Revincular $label")
                                    }
                                }
                            }
                        }
                    }
                }

                // Formulário de CPF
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
                        Text(
                            text = "Confirmar CPF",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        OutlinedTextField(
                            value = cpfInput,
                            onValueChange = { raw ->
                                val digitsOnly = raw.filter { it in '0'..'9' }.take(11)
                                cpfInput = if (digitsOnly.length == 11) {
                                    CpfValidator.format(digitsOnly)
                                } else {
                                    digitsOnly
                                }
                                if (cpfError != null && CpfValidator.isValid(digitsOnly)) {
                                    cpfError = null
                                }
                            },
                            label = { Text("CPF (somente números)") },
                            isError = cpfError != null,
                            supportingText = {
                                if (cpfError != null) {
                                    Text(
                                        text = cpfError.orEmpty(),
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                    )
                                } else {
                                    Text("Ex.: 123.456.789-00")
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        cpfTouched = true
                                    } else if (cpfTouched && strippedCpf.isNotEmpty() && !CpfValidator.isValid(strippedCpf)) {
                                        cpfError = "CPF inválido. Confira os 11 dígitos."
                                    }
                                }
                        )

                        val activeMerge = pendingMerge
                        val manualReqId = manualMergeRequestId.trim()
                        val effectiveMergeRequestId = activeMerge?.requestId?.takeIf { it.isNotBlank() }
                            ?: manualReqId.takeIf { showManualMergeInput && it.isNotBlank() }

                        Button(
                            onClick = {
                                if (isSubmitting) return@Button
                                val validCpf = validateCpfOrSetError() ?: return@Button
                                if (dataSource == null) {
                                    feedbackIsError = true
                                    feedbackMessage = "Serviço Firebase indisponível neste ambiente."
                                    return@Button
                                }

                                isSubmitting = true
                                feedbackMessage = null
                                scope.launch {
                                    try {
                                        if (!effectiveMergeRequestId.isNullOrBlank()) {
                                            dataSource.completeAccountMergeViaCallable(
                                                requestId = effectiveMergeRequestId,
                                                cpf = validCpf
                                            ).fold(
                                                onSuccess = { mergeResult ->
                                                    PendingAccountMergeStore.clear(preferences)
                                                    pendingMerge = null
                                                    manualMergeRequestId = ""
                                                    providersToRelink = mergeResult.providersToRelink
                                                    verifiedSuccess = true
                                                    feedbackIsError = false
                                                    feedbackMessage = "CPF verificado e contas unificadas com sucesso!"
                                                },
                                                onFailure = { err ->
                                                    feedbackIsError = true
                                                    feedbackMessage = FirestoreErrorMapper.toUserMessage(
                                                        err.message,
                                                        "verificar CPF e concluir unificação"
                                                    )
                                                }
                                            )
                                        } else {
                                            dataSource.verifyCpfViaCallable(validCpf).fold(
                                                onSuccess = {
                                                    verifiedSuccess = true
                                                    feedbackIsError = false
                                                    feedbackMessage = "CPF verificado com sucesso! Seu perfil está liberado."
                                                    onVerificationCompleted?.invoke()
                                                },
                                                onFailure = { err ->
                                                    feedbackIsError = true
                                                    feedbackMessage = FirestoreErrorMapper.toUserMessage(
                                                        err.message,
                                                        "verificar seu CPF"
                                                    )
                                                }
                                            )
                                        }
                                    } finally {
                                        isSubmitting = false
                                    }
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Filled.Security, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                if (!effectiveMergeRequestId.isNullOrBlank()) {
                                    "Verificar CPF e Concluir Unificação"
                                } else {
                                    "Verificar CPF"
                                }
                            )
                        }

                        if (pendingMerge == null) {
                            TextButton(
                                onClick = { showManualMergeInput = !showManualMergeInput },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    if (showManualMergeInput) {
                                        "Ocultar código de unificação manual"
                                    } else {
                                        "Possuo um pedido de unificação pendente"
                                    }
                                )
                            }

                            if (showManualMergeInput) {
                                OutlinedTextField(
                                    value = manualMergeRequestId,
                                    onValueChange = { manualMergeRequestId = it },
                                    label = { Text("Código do pedido de unificação") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // Ações finais de navegação
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalButton(
                        onClick = onOpenConnectedAccounts,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Contas Conectadas")
                    }
                    if (verifiedSuccess) {
                        OutlinedButton(
                            onClick = onNavigateBack,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Concluir e Voltar")
                        }
                    }
                }
            }
        }
    }
}

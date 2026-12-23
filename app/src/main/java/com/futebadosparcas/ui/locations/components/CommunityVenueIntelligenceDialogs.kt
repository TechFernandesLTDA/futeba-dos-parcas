package com.futebadosparcas.ui.locations.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.data.service.CommunityVenueIntelligenceService
import com.futebadosparcas.data.service.DuplicateVenueCandidate
import com.futebadosparcas.data.service.VenueIntelligenceRankingsResult
import com.futebadosparcas.domain.model.CommunityVenueIntelligenceFormatter
import com.futebadosparcas.domain.model.OwnershipClaimRole
import com.futebadosparcas.domain.model.PriceTimeSlot
import com.futebadosparcas.domain.model.VenueModality
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunityPriceReportDialog(
    locationName: String,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (
        modality: VenueModality,
        timeSlot: PriceTimeSlot,
        hourlyPrice: Double?,
        perPlayerPrice: Double?,
        notes: String?
    ) -> Unit
) {
    var selectedModality by remember { mutableStateOf(VenueModality.SOCIETY) }
    var selectedSlot by remember { mutableStateOf(PriceTimeSlot.WEEKDAY_NIGHT) }
    var hourlyInput by remember { mutableStateOf("") }
    var perPlayerInput by remember { mutableStateOf("") }
    var notesInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Text(
                text = "Informar preço",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = locationName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Modalidade",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        VenueModality.SOCIETY,
                        VenueModality.FUTSAL,
                        VenueModality.CAMPO,
                        VenueModality.AREIA
                    ).forEach { modality ->
                        FilterChip(
                            selected = selectedModality == modality,
                            onClick = { selectedModality = modality },
                            label = { Text(modality.displayName) }
                        )
                    }
                }
                Text(
                    text = "Horário",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PriceTimeSlot.entries.forEach { slot ->
                        FilterChip(
                            selected = selectedSlot == slot,
                            onClick = { selectedSlot = slot },
                            label = { Text(slot.displayName) }
                        )
                    }
                }
                OutlinedTextField(
                    value = hourlyInput,
                    onValueChange = { hourlyInput = it; errorText = null },
                    label = { Text("Valor por hora (R$)") },
                    placeholder = { Text("Ex: 180") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = perPlayerInput,
                    onValueChange = { perPlayerInput = it; errorText = null },
                    label = { Text("Valor por jogador (R$, opcional)") },
                    placeholder = { Text("Ex: 20") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it.take(240) },
                    label = { Text("Observação (opcional)") },
                    placeholder = { Text("Ex: inclui colete e bola") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                errorText?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val hourly = hourlyInput.replace(",", ".").toDoubleOrNull()?.takeIf { it > 0.0 }
                    val perPlayer = perPlayerInput.replace(",", ".").toDoubleOrNull()?.takeIf { it > 0.0 }
                    if (hourly == null && perPlayer == null) {
                        errorText = "Informe o valor por hora ou por jogador."
                    } else {
                        onSubmit(selectedModality, selectedSlot, hourly, perPlayer, notesInput.ifBlank { null })
                    }
                },
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Enviar preço")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancelar")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwnerClaimDialog(
    locationName: String,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (
        ownerName: String,
        role: OwnershipClaimRole,
        phone: String,
        email: String,
        cnpj: String?,
        proofNote: String?
    ) -> Unit
) {
    var ownerName by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf(OwnershipClaimRole.OWNER) }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var cnpj by remember { mutableStateOf("") }
    var proofNote by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Text(
                text = "Reivindicar quadra",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Envie seus dados para assumir o perfil oficial de \"$locationName\". O CNPJ é salvo apenas mascarado.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = ownerName,
                    onValueChange = { ownerName = it; errorText = null },
                    label = { Text("Seu nome completo *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Vínculo",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OwnershipClaimRole.entries.forEach { role ->
                        FilterChip(
                            selected = selectedRole == role,
                            onClick = { selectedRole = role },
                            label = { Text(role.displayName) }
                        )
                    }
                }
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it; errorText = null },
                    label = { Text("WhatsApp / Telefone *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it; errorText = null },
                    label = { Text("E-mail *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cnpj,
                    onValueChange = { cnpj = it },
                    label = { Text("CNPJ (opcional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = proofNote,
                    onValueChange = { proofNote = it.take(300) },
                    label = { Text("Como podemos confirmar? (opcional)") },
                    placeholder = { Text("Ex: Instagram oficial ou site") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                errorText?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        ownerName.trim().length < 2 -> errorText = "Informe seu nome."
                        phone.filter(Char::isDigit).length < 10 -> errorText = "Informe um telefone válido com DDD."
                        !email.contains("@") || !email.contains(".") -> errorText = "Informe um e-mail válido."
                        else -> onSubmit(
                            ownerName.trim(),
                            selectedRole,
                            phone.trim(),
                            email.trim(),
                            cnpj.ifBlank { null },
                            proofNote.ifBlank { null }
                        )
                    }
                },
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Enviar solicitação")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancelar")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunityVenueCreateDialog(
    onDismiss: () -> Unit,
    onVenueCreated: (locationId: String) -> Unit,
    onOpenExistingVenue: (locationId: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var stateUf by remember { mutableStateOf("PR") }
    var neighborhood by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var hourlyPrice by remember { mutableStateOf("") }
    val modalities = remember { mutableStateListOf(VenueModality.SOCIETY) }
    var duplicates by remember { mutableStateOf<List<DuplicateVenueCandidate>>(emptyList()) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun submit(confirmNotDuplicate: Boolean) {
        when {
            name.trim().length < 3 -> {
                errorText = "Informe o nome da quadra (mínimo 3 letras)."
                return
            }
            city.trim().length < 2 -> {
                errorText = "Informe a cidade."
                return
            }
            stateUf.trim().length != 2 -> {
                errorText = "Informe a UF com 2 letras."
                return
            }
            modalities.isEmpty() -> {
                errorText = "Selecione ao menos uma modalidade."
                return
            }
        }
        errorText = null
        isSubmitting = true
        scope.launch {
            val priceValue = hourlyPrice.replace(",", ".").toDoubleOrNull()?.takeIf { it > 0.0 }
            CommunityVenueIntelligenceService.createCommunityLocation(
                name = name,
                city = city,
                state = stateUf,
                address = address.ifBlank { null },
                neighborhood = neighborhood.ifBlank { null },
                modalities = modalities.toList(),
                hourlyPrice = priceValue,
                confirmNotDuplicate = confirmNotDuplicate
            ).fold(
                onSuccess = { res ->
                    if (res.duplicateFound && res.duplicateCandidates.isNotEmpty()) {
                        duplicates = res.duplicateCandidates
                    } else if (res.created && !res.locationId.isNullOrBlank()) {
                        onVenueCreated(res.locationId)
                    } else {
                        errorText = "Não foi possível confirmar o cadastro."
                    }
                },
                onFailure = { err ->
                    errorText = err.message ?: "Erro ao cadastrar quadra."
                }
            )
            isSubmitting = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Text(
                text = "Cadastrar nova quadra",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; duplicates = emptyList(); errorText = null },
                    label = { Text("Nome da quadra *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = city,
                        onValueChange = { city = it; duplicates = emptyList(); errorText = null },
                        label = { Text("Cidade *") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = stateUf,
                        onValueChange = { stateUf = it.uppercase().take(2); errorText = null },
                        label = { Text("UF *") },
                        singleLine = true,
                        modifier = Modifier.width(72.dp)
                    )
                }
                OutlinedTextField(
                    value = neighborhood,
                    onValueChange = { neighborhood = it },
                    label = { Text("Bairro (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Endereço (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = hourlyPrice,
                    onValueChange = { hourlyPrice = it },
                    label = { Text("Preço médio por hora (R$, opcional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Modalidades",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        VenueModality.SOCIETY,
                        VenueModality.FUTSAL,
                        VenueModality.CAMPO,
                        VenueModality.AREIA
                    ).forEach { modality ->
                        val selected = modalities.contains(modality)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (selected) modalities.remove(modality) else modalities.add(modality)
                            },
                            label = { Text(modality.displayName) }
                        )
                    }
                }
                if (duplicates.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Encontramos quadras parecidas já cadastradas:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            duplicates.forEach { candidate ->
                                OutlinedButton(
                                    onClick = { onOpenExistingVenue(candidate.locationId) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Text(
                                        text = "${candidate.name} (${candidate.city})",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Button(
                                onClick = { submit(confirmNotDuplicate = true) },
                                enabled = !isSubmitting,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text("Não é duplicada — criar mesmo assim")
                            }
                        }
                    }
                }
                errorText?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            if (duplicates.isEmpty()) {
                Button(
                    onClick = { submit(confirmNotDuplicate = false) },
                    enabled = !isSubmitting,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Cadastrar")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Fechar")
            }
        }
    )
}

@Composable
fun VenueIntelligenceRankingDialog(
    onDismiss: () -> Unit,
    onVenueClick: (locationId: String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var data by remember { mutableStateOf<VenueIntelligenceRankingsResult?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        loading = true
        errorMsg = null
        CommunityVenueIntelligenceService.getVenueIntelligenceRankings(limit = 10)
            .onSuccess { data = it }
            .onFailure { errorMsg = it.message ?: "Não foi possível carregar o ranking." }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.EmojiEvents,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Ranking Comunitário",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Curadores", maxLines = 1) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Quadras", maxLines = 1) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Ajudar", maxLines = 1) }
                    )
                }

                when {
                    loading -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    errorMsg != null -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = errorMsg.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            OutlinedButton(
                                onClick = { reloadKey += 1 },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Tentar novamente")
                            }
                        }
                    }
                    else -> {
                        val rankings = data
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (selectedTab) {
                                0 -> {
                                    val list = rankings?.topContributors.orEmpty()
                                    if (list.isEmpty()) {
                                        Text(
                                            text = "Nenhum contribuidor ainda. Seja o primeiro!",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        list.forEachIndexed { index, item ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow
                                            ) {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "#${index + 1} ${item.displayName}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    ContributorTierBadge(tier = item.tier, points = item.points)
                                                }
                                            }
                                        }
                                    }
                                }
                                1 -> {
                                    val list = rankings?.topVenues.orEmpty()
                                    if (list.isEmpty()) {
                                        Text(
                                            text = "Ainda não há quadras ranqueadas.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        list.forEachIndexed { index, venue ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .clickable { onVenueClick(venue.locationId) }
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text(
                                                        text = "#${index + 1} ${venue.name}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val priceInfo = venue.medianHourlyPrice?.takeIf { it > 0.0 }?.let {
                                                        " · ${CommunityVenueIntelligenceFormatter.formatBrl(it)}/h"
                                                    }.orEmpty()
                                                    Text(
                                                        text = "Score ${venue.communityIntelligenceScore}/100$priceInfo",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    val list = rankings?.venuesNeedingHelp.orEmpty()
                                    if (list.isEmpty()) {
                                        Text(
                                            text = "Todas as quadras estão bem completas!",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        list.forEach { venue ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .clickable { onVenueClick(venue.locationId) }
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text(
                                                        text = venue.name,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "Score ${venue.communityIntelligenceScore}/100 · toque para contribuir",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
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
                Text("Fechar")
            }
        }
    )
}

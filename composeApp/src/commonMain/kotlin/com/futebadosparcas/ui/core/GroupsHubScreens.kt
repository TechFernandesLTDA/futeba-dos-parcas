package com.futebadosparcas.ui.core

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameGender
import com.futebadosparcas.domain.model.Group
import com.futebadosparcas.domain.model.GroupMember
import com.futebadosparcas.domain.model.GroupMemberRole
import com.futebadosparcas.domain.model.UserGroup
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.domain.util.GroupWhatsAppBuilder
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.PlatformChromeKind
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.adaptive.platformChromeKind
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Tela principal da aba Grupos no `:composeApp` (iOS/CMP 2027).
 * - Lista em tempo real dos grupos do usuário + busca
 * - Aba "Descobrir Públicos" via `searchPublicGroups`
 * - Criação real de grupo (nome, descrição, gênero padrão, público/privado)
 * - Barra Cupertino com botão `+` (Apple HIG) ou FAB no Material
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupsHubScreen(
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    userGroups: List<UserGroup>,
    onGroupClick: (String) -> Unit,
    onCreateGameClick: () -> Unit,
    onRefresh: () -> Unit,
    onOpenVerification: (() -> Unit)? = null
) {
    val isCupertino = platformChromeKind == PlatformChromeKind.Cupertino
    val scope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableStateOf("MINE") } // MINE | DISCOVER
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }

    // Descobrir grupos públicos
    var publicGroups by remember { mutableStateOf<List<Group>>(emptyList()) }
    var publicLoading by remember { mutableStateOf(false) }
    var publicError by remember { mutableStateOf<String?>(null) }

    // Criar novo grupo
    var showCreateDialog by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab, searchQuery, dataSource) {
        if (selectedTab != "DISCOVER") return@LaunchedEffect
        if (dataSource == null) {
            publicError = "Descoberta indisponível neste ambiente."
            return@LaunchedEffect
        }
        if (searchQuery.isNotBlank()) {
            delay(300)
        }
        publicLoading = true
        publicError = null
        dataSource.searchPublicGroups(searchQuery.trim(), limit = 40).fold(
            onSuccess = {
                publicGroups = it
                publicLoading = false
            },
            onFailure = { err ->
                publicError = FirestoreErrorMapper.toUserMessage(err.message, "buscar grupos públicos")
                publicLoading = false
            }
        )
    }

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            kotlinx.coroutines.delay(450)
            isRefreshing = false
        }
    }

    val filteredMyGroups = remember(userGroups, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) userGroups
        else userGroups.filter { it.groupName.lowercase().contains(q) }
    }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = "Grupos",
                actions = {
                    if (isCupertino) {
                        IconButton(onClick = { showCreateDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Criar grupo",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (!isCupertino) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Criar grupo")
                }
            }
        }
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                onRefresh()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .adaptiveContentWidth(maxWidth = 880.dp),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = if (isCupertino) 24.dp else 88.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "groups_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    if (selectedTab == "MINE") "Buscar nos meus grupos"
                                    else "Buscar grupos públicos por nome"
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = if (searchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Limpar busca")
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedTab == "MINE",
                                onClick = { selectedTab = "MINE" },
                                label = { Text("Meus Grupos (${userGroups.size})") },
                                modifier = Modifier.heightIn(min = 40.dp)
                            )
                            FilterChip(
                                selected = selectedTab == "DISCOVER",
                                onClick = { selectedTab = "DISCOVER" },
                                label = { Text("Descobrir Públicos") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Public,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier.heightIn(min = 40.dp)
                            )
                        }
                    }
                }

                if (selectedTab == "MINE") {
                    if (filteredMyGroups.isEmpty()) {
                        item(key = "mine_empty") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Group,
                                        contentDescription = null,
                                        modifier = Modifier.size(44.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = if (searchQuery.isNotBlank()) {
                                            "Nenhum grupo encontrado para \"$searchQuery\""
                                        } else {
                                            "Você ainda não participa de um grupo"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Crie seu grupo da pelada para gerenciar jogos, caixa e ranking ou explore grupos abertos.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { showCreateDialog = true },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Criar Grupo")
                                        }
                                        OutlinedButton(
                                            onClick = { selectedTab = "DISCOVER" },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text("Descobrir Públicos")
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(filteredMyGroups, key = { it.groupId }) { group ->
                            UserGroupCard(
                                group = group,
                                onClick = { onGroupClick(group.groupId) }
                            )
                        }
                        item(key = "quick_create_game") {
                            OutlinedButton(
                                onClick = onCreateGameClick,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.SportsSoccer, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Agendar novo jogo")
                            }
                        }
                    }
                } else {
                    when {
                        publicLoading -> {
                            item(key = "discover_loading") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                        publicError != null -> {
                            item(key = "discover_error") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer
                                    )
                                ) {
                                    Text(
                                        text = publicError.orEmpty(),
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        }
                        publicGroups.isEmpty() -> {
                            item(key = "discover_empty") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(20.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Nenhum grupo público encontrado",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = "Tente outro termo ou crie um grupo aberto para novos parças encontrarem sua pelada.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            items(publicGroups, key = { it.id }) { group ->
                                PublicGroupCard(
                                    group = group,
                                    onClick = { onGroupClick(group.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateGroupDialogCmp(
            isSaving = isCreating,
            errorMessage = createError,
            onOpenVerification = if (onOpenVerification != null) {
                {
                    showCreateDialog = false
                    createError = null
                    onOpenVerification()
                }
            } else null,
            onDismiss = {
                if (!isCreating) {
                    showCreateDialog = false
                    createError = null
                }
            },
            onCreate = { name, description, defaultGender, isPublic ->
                if (isCreating) return@CreateGroupDialogCmp
                if (dataSource == null || currentUserId.isNullOrBlank()) {
                    createError = "Faça login para criar um grupo."
                    return@CreateGroupDialogCmp
                }
                isCreating = true
                createError = null
                scope.launch {
                    try {
                        val user = dataSource.getCurrentUser().getOrNull()
                        val newGroup = Group(
                            name = name,
                            description = description,
                            ownerId = currentUserId,
                            ownerName = user?.name?.ifBlank { "Organizador" } ?: "Organizador",
                            isPublic = isPublic,
                            defaultGender = defaultGender
                        )
                        dataSource.createGroup(newGroup).fold(
                            onSuccess = { created ->
                                showCreateDialog = false
                                onRefresh()
                                if (created.id.isNotBlank()) {
                                    onGroupClick(created.id)
                                }
                            },
                            onFailure = { err ->
                                createError = FirestoreErrorMapper.toUserMessage(err.message, "criar o grupo")
                            }
                        )
                    } finally {
                        isCreating = false
                    }
                }
            }
        )
    }
}

@Composable
private fun UserGroupCard(
    group: UserGroup,
    onClick: () -> Unit
) {
    val roleLabel = when (group.role.uppercase()) {
        "OWNER" -> "Dono"
        "ADMIN" -> "Admin"
        else -> "Membro"
    }
    val (roleBg, roleFg) = when (group.role.uppercase()) {
        "OWNER" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        "ADMIN" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = group.groupName.firstOrNull()?.uppercase() ?: "G",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.groupName.ifBlank { "Grupo" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Toque para abrir jogos, caixa e membros",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = roleBg
            ) {
                Text(
                    text = roleLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = roleFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PublicGroupCard(
    group: Group,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = group.name.ifBlank { "Grupo público" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "Público",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            if (group.description.isNotBlank()) {
                Text(
                    text = group.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "${group.membersCount} membro(s)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateGroupDialogCmp(
    isSaving: Boolean,
    errorMessage: String?,
    onOpenVerification: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String, defaultGender: String?, isPublic: Boolean) -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var defaultGender by rememberSaveable { mutableStateOf<String?>(null) }
    var isPublic by rememberSaveable { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Criar Novo Grupo") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        if (it.length <= 50) {
                            name = it
                            localError = null
                        }
                    },
                    label = { Text("Nome do grupo *") },
                    singleLine = true,
                    isError = localError != null,
                    supportingText = {
                        Text(localError ?: "${name.length}/50")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= 200) description = it },
                    label = { Text("Descrição (opcional)") },
                    minLines = 2,
                    maxLines = 4,
                    supportingText = { Text("${description.length}/200") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Categoria padrão dos jogos",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        null to "Sem padrão",
                        GameGender.MIXED.name to "Misto",
                        GameGender.MALE.name to "Masculino",
                        GameGender.FEMALE.name to "Feminino"
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = defaultGender == value,
                            onClick = { defaultGender = value },
                            label = { Text(label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Grupo aberto (público)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Aparece em Descobrir Públicos",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                }
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    if (onOpenVerification != null &&
                        (errorMessage.contains("CPF", ignoreCase = true) ||
                            errorMessage.contains("perfil", ignoreCase = true))
                    ) {
                        FilledTonalButton(
                            onClick = onOpenVerification,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("Completar Verificação de CPF")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.length < 3) {
                        localError = "Informe pelo menos 3 caracteres."
                        return@Button
                    }
                    onCreate(trimmed, description.trim(), defaultGender, isPublic)
                },
                enabled = !isSaving
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("Criar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text("Cancelar")
            }
        }
    )
}

/**
 * Painel completo de detalhes do grupo no `:composeApp` (iOS/CMP 2027).
 * Carrega dados reais (`getGroupDetails`, `getGroupMembers`, `getGamesByGroup`) e
 * envia o nome real do grupo nos links e chamados do WhatsApp.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupDetailRouteScreen(
    groupId: String?,
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    onNavigateBack: () -> Unit,
    onCreateGameClick: (String) -> Unit,
    onOpenGameDetail: (String) -> Unit,
    onOpenCashbox: (String) -> Unit,
    onOpenInvitePlayers: (String) -> Unit,
    onShareWhatsApp: (message: String, title: String) -> Unit,
    onReportGroupClick: (groupName: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var retryKey by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isLoading by remember(groupId, retryKey) { mutableStateOf(true) }
    var errorMessage by remember(groupId, retryKey) { mutableStateOf<String?>(null) }
    var group by remember(groupId, retryKey) { mutableStateOf<Group?>(null) }
    var members by remember(groupId, retryKey) { mutableStateOf<List<GroupMember>>(emptyList()) }
    var groupGames by remember(groupId, retryKey) { mutableStateOf<List<Game>>(emptyList()) }
    var joinFeedback by remember(groupId, retryKey) { mutableStateOf<String?>(null) }
    var joinFeedbackIsError by remember(groupId, retryKey) { mutableStateOf(false) }
    var joinSubmitting by remember(groupId, retryKey) { mutableStateOf(false) }

    LaunchedEffect(groupId, dataSource, retryKey) {
        if (groupId.isNullOrBlank()) {
            errorMessage = "Selecione um grupo válido."
            isLoading = false
            isRefreshing = false
            return@LaunchedEffect
        }
        if (dataSource == null) {
            errorMessage = "Detalhes do grupo indisponíveis neste ambiente."
            isLoading = false
            isRefreshing = false
            return@LaunchedEffect
        }
        isLoading = group == null
        errorMessage = null
        val detailsResult = dataSource.getGroupDetails(groupId)
        detailsResult.fold(
            onSuccess = { loadedGroup ->
                group = loadedGroup
                val (loadedMembers, loadedGames) = coroutineScope {
                    val membersDeferred = async { dataSource.getGroupMembers(groupId).getOrDefault(emptyList()) }
                    val gamesDeferred = async { dataSource.getGamesByGroup(groupId, 20).getOrDefault(emptyList()) }
                    membersDeferred.await() to gamesDeferred.await()
                }
                members = loadedMembers
                groupGames = loadedGames
                isLoading = false
                isRefreshing = false
            },
            onFailure = { err ->
                errorMessage = FirestoreErrorMapper.toUserMessage(err.message, "carregar o grupo")
                isLoading = false
                isRefreshing = false
            }
        )
    }

    val loadedGroup = group
    val resolvedName = loadedGroup?.name?.ifBlank { "Grupo" } ?: "Detalhes do grupo"
    val isMember = remember(loadedGroup, members, currentUserId) {
        !currentUserId.isNullOrBlank() && (
            loadedGroup?.ownerId == currentUserId ||
                members.any { it.userId == currentUserId }
        )
    }
    val isAdminOrOwner = remember(loadedGroup, members, currentUserId) {
        !currentUserId.isNullOrBlank() && (
            loadedGroup?.ownerId == currentUserId ||
                members.any {
                    it.userId == currentUserId &&
                        (it.getRoleEnum() == GroupMemberRole.OWNER || it.getRoleEnum() == GroupMemberRole.ADMIN)
                }
        )
    }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = resolvedName,
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar"
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                retryKey += 1
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                errorMessage != null || loadedGroup == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = errorMessage ?: "Grupo não encontrado.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { retryKey += 1 }) {
                            Text("Tentar novamente")
                        }
                    }
                }
                else -> {
                    val effectiveId = loadedGroup.id.ifBlank { groupId.orEmpty() }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .adaptiveContentWidth(maxWidth = 880.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Hero card com dados reais do grupo
                        item(key = "group_hero") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = loadedGroup.name,
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier
                                                .weight(1f)
                                                .semantics { heading() }
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surface
                                        ) {
                                            Text(
                                                text = if (loadedGroup.isPublic) "Público" else "Privado",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    if (loadedGroup.description.isNotBlank()) {
                                        Text(
                                            text = loadedGroup.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    Text(
                                        text = "${maxOf(loadedGroup.membersCount, members.size)} membro(s) • ${groupGames.size} jogo(s)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }

                        // Solicitação de entrada para não-membro em grupo público
                        if (!isMember && loadedGroup.isPublic && !currentUserId.isNullOrBlank()) {
                            item(key = "join_request_cta") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Grupo aberto para novos jogadores",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Button(
                                            onClick = {
                                                if (joinSubmitting || dataSource == null) return@Button
                                                joinSubmitting = true
                                                joinFeedback = null
                                                joinFeedbackIsError = false
                                                scope.launch {
                                                    try {
                                                        val user = dataSource.getCurrentUser().getOrNull()
                                                        dataSource.createGroupJoinRequest(
                                                            groupId = effectiveId,
                                                            userId = currentUserId,
                                                            userName = user?.name?.ifBlank { "Jogador" } ?: "Jogador",
                                                            userPhoto = user?.photoUrl
                                                        ).fold(
                                                            onSuccess = {
                                                                joinFeedbackIsError = false
                                                                joinFeedback = "Pedido enviado! Aguarde a aprovação do dono do grupo."
                                                            },
                                                            onFailure = { err ->
                                                                joinFeedbackIsError = true
                                                                joinFeedback = FirestoreErrorMapper.toUserMessage(
                                                                    err.message,
                                                                    "enviar o pedido"
                                                                )
                                                            }
                                                        )
                                                    } finally {
                                                        joinSubmitting = false
                                                    }
                                                }
                                            },
                                            enabled = !joinSubmitting,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Text(if (joinSubmitting) "Enviando pedido..." else "Pedir para entrar")
                                        }
                                        if (!joinFeedback.isNullOrBlank()) {
                                            Text(
                                                text = joinFeedback.orEmpty(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (joinFeedbackIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Ações principais do grupo (com nome real no WhatsApp!)
                        if (isMember) {
                            item(key = "group_actions") {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = { onCreateGameClick(effectiveId) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Criar Jogo")
                                    }
                                    FilledTonalButton(
                                        onClick = { onOpenCashbox(effectiveId) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.AttachMoney, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Caixa")
                                    }
                                    if (isAdminOrOwner) {
                                        FilledTonalButton(
                                            onClick = { onOpenInvitePlayers(effectiveId) },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Convidar")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val msg = GroupWhatsAppBuilder.buildGameSummonMessage(
                                                groupName = loadedGroup.name
                                            )
                                            onShareWhatsApp(msg, "Chamado da pelada")
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Chamar pelada")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val msg = GroupWhatsAppBuilder.buildGroupInviteMessage(
                                                groupId = effectiveId,
                                                groupName = loadedGroup.name,
                                                description = loadedGroup.description,
                                                memberCount = maxOf(loadedGroup.membersCount, members.size)
                                            )
                                            onShareWhatsApp(msg, "Convite do grupo")
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Group, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Convite WhatsApp")
                                    }
                                }
                            }
                        }

                        // Jogos do grupo
                        item(key = "group_games_header") {
                            Text(
                                text = "Jogos do grupo (${groupGames.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { heading() }
                            )
                        }
                        if (groupGames.isEmpty()) {
                            item(key = "group_games_empty") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                ) {
                                    Text(
                                        text = "Nenhum jogo agendado neste grupo ainda.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        } else {
                            items(groupGames.take(6), key = { "game_${it.id}" }) { game ->
                                Card(
                                    onClick = { onOpenGameDetail(game.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = game.locationName.ifBlank { "Pelada" },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${game.date} • ${game.time.ifBlank { "Horário a definir" }}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "${game.playersCount}/${game.maxPlayers}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        // Lista real de membros
                        item(key = "group_members_header") {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "Membros (${members.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { heading() }
                            )
                        }
                        if (members.isEmpty()) {
                            item(key = "group_members_empty") {
                                Text(
                                    text = "Lista de membros indisponível.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(members, key = { "member_${it.userId.ifBlank { it.id }}" }) { member ->
                                val roleEnum = member.getRoleEnum()
                                val (badgeBg, badgeFg) = when (roleEnum) {
                                    GroupMemberRole.OWNER -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                                    GroupMemberRole.ADMIN -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                                    GroupMemberRole.MEMBER -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = member.userName.firstOrNull()?.uppercase() ?: "?",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = member.nickname?.takeIf { it.isNotBlank() } ?: member.userName.ifBlank { "Jogador" },
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (member.gamesPlayed > 0) {
                                                Text(
                                                    text = "${member.gamesPlayed} jogo(s)",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = badgeBg
                                        ) {
                                            Text(
                                                text = roleEnum.displayName,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = badgeFg,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Ação de denúncia preservada
                        item(key = "group_report") {
                            Spacer(Modifier.height(4.dp))
                            TextButton(
                                onClick = { onReportGroupClick(loadedGroup.name) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Denunciar grupo")
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.futebadosparcas.ui.groups

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextOverflow
import com.futebadosparcas.domain.util.GroupWhatsAppBuilder
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.domain.model.CashboxCategory
import com.futebadosparcas.domain.model.CashboxEntryType as KmpCashboxEntryType
import com.futebadosparcas.data.model.CashboxEntryType as AndroidCashboxEntryType
import com.futebadosparcas.domain.model.GroupMemberRole
import com.futebadosparcas.data.model.AndroidCashboxEntry
import com.futebadosparcas.data.model.AndroidCashboxFilter
import com.futebadosparcas.data.model.AndroidCashboxSummary
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.components.dialogs.ConfirmationDialog
import com.futebadosparcas.ui.components.dialogs.ConfirmationDialogType
import com.futebadosparcas.ui.components.states.ErrorState
import com.futebadosparcas.ui.components.states.LoadingState
import com.futebadosparcas.ui.components.states.LoadingItemType
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.ui.theme.systemBarsPadding
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth

/**
 * CashboxScreen - Gestão financeira do grupo
 *
 * Screen Compose para gerenciar receitas e despesas do grupo.
 * Inclui resumo financeiro, histórico de transações, filtros e relatórios.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashboxScreen(
    viewModel: CashboxViewModel,
    groupId: String,
    onNavigateBack: () -> Unit = {}
) {
    val summaryState by viewModel.summaryState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val userRole by viewModel.userRole.collectAsStateWithLifecycle()
    val currentFilter by viewModel.currentFilter.collectAsStateWithLifecycle()
    val groupName by viewModel.groupName.collectAsStateWithLifecycle()
    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            kotlinx.coroutines.delay(500)
            isRefreshing = false
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showRecalculateDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var selectedEntry by remember { mutableStateOf<AndroidCashboxEntry?>(null) }
    var showEntryDetails by remember { mutableStateOf(false) }
    var showReportMenu by remember { mutableStateOf(false) }
    var showTotalsDialog by remember { mutableStateOf(false) }
    var totalsDialogTitle by remember { mutableStateOf("") }
    var totalsDialogData by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var showAddEntryDialog by remember { mutableStateOf<KmpCashboxEntryType?>(null) }

    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val canManage = userRole == GroupMemberRole.ADMIN || userRole == GroupMemberRole.OWNER
    // Alinha com as Firestore Rules que permitem OWNER ou ADMIN estornar entradas (#951)
    val canDelete = userRole == GroupMemberRole.OWNER || userRole == GroupMemberRole.ADMIN

    LaunchedEffect(groupId) {
        viewModel.loadCashbox(groupId)
    }

    // Observa ações
    LaunchedEffect(actionState) {
        when (val state = actionState) {
            is CashboxActionState.Success -> {
                snackbarHostState.showSnackbar(state.message)
                viewModel.resetActionState()
            }
            is CashboxActionState.Error -> {
                snackbarHostState.showSnackbar(state.message)
                viewModel.resetActionState()
            }
            is CashboxActionState.TotalsByCategory -> {
                totalsDialogTitle = resources.getString(R.string.cashbox_totals_by_category)
                totalsDialogData = state.totals.mapKeys { it.key.displayName }
                showTotalsDialog = true
                viewModel.resetActionState()
            }
            is CashboxActionState.TotalsByPlayer -> {
                totalsDialogTitle = resources.getString(R.string.cashbox_totals_by_player)
                totalsDialogData = state.totals
                showTotalsDialog = true
                viewModel.resetActionState()
            }
            else -> {}
        }
    }

    // Dialog de Adicionar Entrada
    showAddEntryDialog?.let { type ->
        com.futebadosparcas.ui.groups.dialogs.AddCashboxEntryDialog(
            type = type,
            onDismiss = { showAddEntryDialog = null },
            onSave = { description, amount, category, receiptUri ->
                if (type == KmpCashboxEntryType.INCOME) {
                    viewModel.addIncome(category, amount, description, receiptUri = receiptUri)
                } else {
                    viewModel.addExpense(category, amount, description, receiptUri = receiptUri)
                }
                showAddEntryDialog = null
            }
        )
    }

    // Dialog de confirmação de recálculo
    if (showRecalculateDialog) {
        ConfirmationDialog(
            visible = true,
            title = stringResource(R.string.cashbox_recalculate_balance),
            message = stringResource(R.string.cashbox_recalculate_message),
            confirmText = stringResource(R.string.cashbox_recalculate),
            type = ConfirmationDialogType.WARNING,
            icon = Icons.Default.Refresh,
            onConfirm = {
                viewModel.recalculateBalance()
                showRecalculateDialog = false
            },
            onDismiss = { showRecalculateDialog = false }
        )
    }

    // Dialog de confirmação de exclusão
    if (showDeleteDialog) {
        selectedEntry?.let { entry ->
            ConfirmationDialog(
                visible = true,
                title = stringResource(R.string.cashbox_void_entry),
                message = stringResource(R.string.cashbox_void_message),
                confirmText = stringResource(R.string.cashbox_void),
                type = ConfirmationDialogType.DESTRUCTIVE,
                icon = Icons.Default.Delete,
                onConfirm = {
                    viewModel.deleteEntry(entry.id)
                    showDeleteDialog = false
                    selectedEntry = null
                },
                onDismiss = {
                    showDeleteDialog = false
                    selectedEntry = null
                }
            )
        }
    }

    // Dialog de detalhes da entrada
    if (showEntryDetails) {
        selectedEntry?.let { entry ->
            EntryDetailsDialog(
                entry = entry,
                canDelete = canDelete && entry.status != "VOIDED",
                onVoidClick = {
                    showEntryDetails = false
                    showDeleteDialog = true
                },
                onDismiss = {
                    showEntryDetails = false
                    selectedEntry = null
                }
            )
        }
    }

    // Dialog de totais
    if (showTotalsDialog) {
        TotalsDialog(
            title = totalsDialogTitle,
            totals = totalsDialogData,
            onDismiss = { showTotalsDialog = false }
        )
    }

    Scaffold(
        topBar = {
            CashboxTopBar(
                canManage = canManage,
                showFilterMenu = showFilterMenu,
                showReportMenu = showReportMenu,
                onNavigateBack = onNavigateBack,
                onFilterClick = { showFilterMenu = true },
                onFilterDismiss = { showFilterMenu = false },
                onFilterAll = {
                    viewModel.clearFilter()
                    showFilterMenu = false
                },
                onFilterIncome = {
                    viewModel.filterByType(KmpCashboxEntryType.INCOME)
                    showFilterMenu = false
                },
                onFilterExpense = {
                    viewModel.filterByType(KmpCashboxEntryType.EXPENSE)
                    showFilterMenu = false
                },
                onRecalculateClick = { showRecalculateDialog = true },
                onReportClick = { showReportMenu = true },
                onReportDismiss = { showReportMenu = false },
                onReportByCategory = {
                    viewModel.getTotalsByCategory()
                    showReportMenu = false
                },
                onReportByPlayer = {
                    viewModel.getTotalsByPlayer()
                    showReportMenu = false
                }
            )
        },
        floatingActionButton = {
            if (canManage) {
                CashboxFABs(
                    onAddIncome = { showAddEntryDialog = KmpCashboxEntryType.INCOME },
                    onAddExpense = { showAddEntryDialog = KmpCashboxEntryType.EXPENSE }
                )
            }
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        }
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                viewModel.loadCashbox(groupId)
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .adaptiveContentWidth(),
                contentPadding = PaddingValues(bottom = if (canManage) 136.dp else 16.dp)
            ) {
                // Card de resumo rola com a lista para dar área útil ao histórico em telas menores
                item(key = "summary") {
                    when (val summary = summaryState) {
                        is CashboxSummaryState.Loading -> {
                            Box(modifier = Modifier.padding(16.dp)) {
                                LoadingState(shimmerCount = 1, itemType = LoadingItemType.CARD)
                            }
                        }
                        is CashboxSummaryState.Success -> {
                            SummaryCard(
                                summary = summary.summary,
                                groupId = groupId,
                                groupName = groupName
                            )
                        }
                        is CashboxSummaryState.Error -> {
                            Text(
                                text = summary.message,
                                modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // Filtros horizontais roláveis (sem cortar em telas estreitas ou fonte grande)
                item(key = "filters") {
                    FilterChips(
                        currentFilter = currentFilter,
                        onFilterAll = { viewModel.clearFilter() },
                        onFilterIncome = { viewModel.filterByType(KmpCashboxEntryType.INCOME) },
                        onFilterExpense = { viewModel.filterByType(KmpCashboxEntryType.EXPENSE) }
                    )
                }

                // Histórico
                when (val history = historyState) {
                    is CashboxHistoryState.Loading -> {
                        item(key = "history_loading") {
                            LoadingState(shimmerCount = 6, itemType = LoadingItemType.LIST_ITEM)
                        }
                    }
                    is CashboxHistoryState.Empty -> {
                        item(key = "history_empty") {
                            Box(modifier = Modifier.fillParentMaxHeight(0.55f)) {
                                EmptyState(
                                    type = EmptyStateType.NoData(
                                        title = stringResource(R.string.cashbox_no_movement),
                                        description = if (canManage) {
                                            stringResource(R.string.cashbox_add_first)
                                        } else {
                                            stringResource(R.string.cashbox_no_movements)
                                        },
                                        icon = Icons.Default.Receipt
                                    )
                                )
                            }
                        }
                    }
                    is CashboxHistoryState.Success -> {
                        items(history.items, key = { item ->
                            when (item) {
                                is CashboxListItem.Header -> "header_${item.title}"
                                is CashboxListItem.Entry -> item.entry.id
                            }
                        }) { item ->
                            when (item) {
                                is CashboxListItem.Header -> {
                                    MonthHeader(title = item.title)
                                }
                                is CashboxListItem.Entry -> {
                                    EntryCard(
                                        entry = item.entry,
                                        canDelete = canDelete && item.entry.status != "VOIDED",
                                        onClick = {
                                            selectedEntry = item.entry
                                            showEntryDetails = true
                                        },
                                        onVoidClick = {
                                            selectedEntry = item.entry
                                            showDeleteDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                    is CashboxHistoryState.Error -> {
                        item(key = "history_error") {
                            ErrorState(
                                message = history.message,
                                onRetry = { viewModel.loadCashbox(groupId) }
                            )
                        }
                    }
                }
            }
        }
    }
}

// ... existing helper composables ...

/**
 * Representa os itens que podem aparecer na lista do caixa
 */
sealed class CashboxListItem {
    data class Header(val title: String) : CashboxListItem()
    data class Entry(val entry: AndroidCashboxEntry) : CashboxListItem()
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CashboxTopBar(
    canManage: Boolean,
    showFilterMenu: Boolean,
    showReportMenu: Boolean,
    onNavigateBack: () -> Unit,
    onFilterClick: () -> Unit,
    onFilterDismiss: () -> Unit,
    onFilterAll: () -> Unit,
    onFilterIncome: () -> Unit,
    onFilterExpense: () -> Unit,
    onRecalculateClick: () -> Unit,
    onReportClick: () -> Unit,
    onReportDismiss: () -> Unit,
    onReportByCategory: () -> Unit,
    onReportByPlayer: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = stringResource(R.string.cashbox_group_title),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
        },
        navigationIcon = {
            IconButton(onClick = onNavigateBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        },
        actions = {
            // Menu de Filtros ancorado ao botão
            Box {
                IconButton(onClick = onFilterClick) {
                    Icon(Icons.Default.FilterList, contentDescription = stringResource(R.string.cashbox_filter))
                }
                DropdownMenu(
                    expanded = showFilterMenu,
                    onDismissRequest = onFilterDismiss
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cashbox_all)) },
                        onClick = onFilterAll,
                        leadingIcon = { Icon(Icons.Default.FilterList, contentDescription = stringResource(R.string.cd_filter_all)) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cashbox_income_short)) },
                        onClick = onFilterIncome,
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = stringResource(R.string.cd_filter_income)) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cashbox_expense_short)) },
                        onClick = onFilterExpense,
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.TrendingDown, contentDescription = stringResource(R.string.cd_filter_expense)) }
                    )
                }
            }

            if (canManage) {
                IconButton(onClick = onRecalculateClick) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cashbox_recalculate))
                }
            }

            // Menu de Relatórios ancorado ao botão
            Box {
                IconButton(onClick = onReportClick) {
                    Icon(Icons.Default.BarChart, contentDescription = stringResource(R.string.cashbox_reports))
                }
                DropdownMenu(
                    expanded = showReportMenu,
                    onDismissRequest = onReportDismiss
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cashbox_totals_by_category)) },
                        onClick = onReportByCategory,
                        leadingIcon = { Icon(Icons.Default.Category, contentDescription = stringResource(R.string.cd_report_by_category)) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cashbox_totals_by_player)) },
                        onClick = onReportByPlayer,
                        leadingIcon = { Icon(Icons.Default.Person, contentDescription = stringResource(R.string.cd_report_by_player)) }
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@Composable
private fun SummaryCard(
    summary: AndroidCashboxSummary,
    groupId: String,
    groupName: String = ""
) {
    // Evitar alocação de NumberFormat a cada recomposição (#1553)
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")) }
    val context = LocalContext.current
    val resolvedGroupName = groupName.ifBlank { stringResource(R.string.cashbox_title) }
    val whatsAppError = stringResource(R.string.location_whatsapp_open_error)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.cashbox_current_balance),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = summary.getFormattedBalance(),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                // Receitas
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.cashbox_income_short),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                    }
                    Text(
                        text = "+ ${currencyFormat.format(summary.totalIncome)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Despesas
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.TrendingDown,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = stringResource(R.string.cashbox_expense_short),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                    }
                    Text(
                        text = "- ${currencyFormat.format(summary.totalExpense)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedButton(
                onClick = {
                    val message = GroupWhatsAppBuilder.buildCashboxStatementMessage(
                        groupId = groupId,
                        groupName = resolvedGroupName,
                        balance = summary.balance,
                        totalIncome = summary.totalIncome,
                        totalExpense = summary.totalExpense
                    )
                    val url = GroupWhatsAppBuilder.buildWhatsAppShareUrl(message)
                    val launched = runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }.isSuccess
                    if (!launched) {
                        val fallback = runCatching {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, message)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, null))
                        }.isSuccess
                        if (!fallback) {
                            Toast.makeText(context, whatsAppError, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.cashbox_whatsapp_statement_cta),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FilterChips(
    currentFilter: AndroidCashboxFilter?,
    onFilterAll: () -> Unit,
    onFilterIncome: () -> Unit,
    onFilterExpense: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = currentFilter == null,
            onClick = onFilterAll,
            label = { Text(stringResource(R.string.cashbox_all)) },
            leadingIcon = if (currentFilter == null) {
                { Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_filter_selected), Modifier.size(18.dp)) }
            } else null
        )

        FilterChip(
            selected = currentFilter?.type == KmpCashboxEntryType.INCOME,
            onClick = onFilterIncome,
            label = { Text(stringResource(R.string.cashbox_income_short)) },
            leadingIcon = if (currentFilter?.type == KmpCashboxEntryType.INCOME) {
                { Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_filter_selected), Modifier.size(18.dp)) }
            } else null
        )

        FilterChip(
            selected = currentFilter?.type == KmpCashboxEntryType.EXPENSE,
            onClick = onFilterExpense,
            label = { Text(stringResource(R.string.cashbox_expense_short)) },
            leadingIcon = if (currentFilter?.type == KmpCashboxEntryType.EXPENSE) {
                { Icon(Icons.Default.Check, contentDescription = stringResource(R.string.cd_filter_selected), Modifier.size(18.dp)) }
            } else null
        )
    }
}

@Composable
private fun MonthHeader(title: String) {
    Text(
        text = title,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun EntryCard(
    entry: AndroidCashboxEntry,
    canDelete: Boolean,
    onClick: () -> Unit,
    onVoidClick: () -> Unit
) {
    // entry.getTypeEnum() retorna AndroidCashboxEntryType (data.model)
    val isIncome = entry.getTypeEnum() == AndroidCashboxEntryType.INCOME
    // Evitar alocação de NumberFormat a cada recomposição (#1553)
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")) }

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Ícone com cor
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (isIncome) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.errorContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isIncome) Icons.Default.Add else Icons.Default.Remove,
                    contentDescription = null,
                    tint = if (isIncome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Descrição e categoria
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = entry.getCategoryEnum().displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )

                    if (!entry.playerName.isNullOrEmpty()) {
                        Text(
                            text = "• ${entry.playerName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }

                    if (entry.status == "VOIDED") {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = stringResource(R.string.cashbox_entry_status_voided),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Valor + ação acessível de estorno (sem depender apenas de gesto oculto)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${if (isIncome) "+" else "-"} ${currencyFormat.format(entry.amount)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isIncome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                if (canDelete) {
                    IconButton(onClick = onVoidClick) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = stringResource(R.string.cashbox_void_entry),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CashboxFABs(
    onAddIncome: () -> Unit,
    onAddExpense: () -> Unit
) {
    val haptics = LocalHapticFeedback.current

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.End
    ) {
        // Ação Despesa com alvo >= 48dp (WCAG 2.2 AA / M3 Expressive)
        ExtendedFloatingActionButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onAddExpense()
            },
            icon = { Icon(Icons.Default.Remove, contentDescription = null) },
            text = { Text(stringResource(R.string.cashbox_add_expense_short)) },
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.heightIn(min = 48.dp)
        )

        // Ação Receita
        ExtendedFloatingActionButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onAddIncome()
            },
            icon = { Icon(Icons.Default.Add, contentDescription = null) },
            text = { Text(stringResource(R.string.cashbox_add_income_short)) },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.heightIn(min = 48.dp)
        )
    }
}

@Composable
private fun EntryDetailsDialog(
    entry: AndroidCashboxEntry,
    canDelete: Boolean = false,
    onVoidClick: () -> Unit = {},
    onDismiss: () -> Unit
) {
    // Evitar alocação de NumberFormat a cada recomposição (#1553)
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(Icons.Default.Receipt, contentDescription = null)
        },
        title = { Text(stringResource(R.string.cashbox_entry_details)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow(stringResource(R.string.label_description), entry.description)
                DetailRow(stringResource(R.string.label_category), entry.getCategoryEnum().displayName)
                DetailRow(stringResource(R.string.label_value), currencyFormat.format(entry.amount))

                val playerName = entry.playerName
                if (!playerName.isNullOrEmpty()) {
                    DetailRow(stringResource(R.string.cashbox_player), playerName)
                }

                if (entry.status == "VOIDED") {
                    DetailRow(stringResource(R.string.cashbox_status), stringResource(R.string.cashbox_status_cancelled))
                }

                if (!entry.receiptUrl.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.cashbox_receipt) + ":",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    coil3.compose.AsyncImage(
                        model = entry.receiptUrl,
                        contentDescription = stringResource(R.string.cashbox_receipt),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = if (canDelete) {
            {
                TextButton(
                    onClick = onVoidClick,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(R.string.cashbox_void_button))
                }
            }
        } else null
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun TotalsDialog(
    title: String,
    totals: Map<String, Double>,
    onDismiss: () -> Unit
) {
    // Evitar alocação de NumberFormat a cada recomposição (#1553)
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(Icons.Default.BarChart, contentDescription = null)
        },
        title = { Text(title) },
        text = {
            if (totals.isEmpty()) {
                Text(stringResource(R.string.cashbox_no_data))
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    totals.forEach { (name, amount) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = currencyFormat.format(amount),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_ok))
            }
        }
    )
}

// NOTA: CashboxListItem está definido em CashboxEntriesAdapter.kt

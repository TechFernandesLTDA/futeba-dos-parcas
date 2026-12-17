package com.futebadosparcas.ui.about

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.futebadosparcas.BuildConfig
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.design.AppLogo
import com.futebadosparcas.ui.components.design.AppLogoShape
import com.futebadosparcas.ui.components.design.AppLogoSize
import com.futebadosparcas.util.ExternalIntentHelper
@Composable
fun AboutScreen(
    onNavigateBack: () -> Unit,
    onDeleteAccount: () -> Unit,
    onLogout: () -> Unit,
    onNavigateToWhatsNew: () -> Unit = {},
    deleteState: DeleteAccountUiState = DeleteAccountUiState(),
    onReauthWithPassword: (String) -> Unit = {},
    onReauthWithGoogleToken: (String) -> Unit = {},
    onReauthGoogleFailed: () -> Unit = {},
    onReauthWithApple: (Activity) -> Unit = {},
    onDismissReauth: () -> Unit = {},
    onDismissBlockingGroups: () -> Unit = {},
    onDismissDeleteError: () -> Unit = {},
    // #4483: baixar meus dados (LGPD art. 18, V)
    exportState: ExportMyDataUiState = ExportMyDataUiState.Idle,
    exportSuggestedFileName: () -> String = { "" },
    onExportFileChosen: (Uri?) -> Unit = {},
    onExportPickerUnavailable: () -> Unit = {},
    onDismissExportResult: () -> Unit = {}
) {
    val context = LocalContext.current
    val feedbackSubject = stringResource(R.string.about_feedback_subject)
    // Seletor do sistema ANTES da callable: cancelar não gasta a cota diária.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(EXPORT_MIME_TYPE)
    ) { uri -> onExportFileChosen(uri) }
    val isExporting = exportState is ExportMyDataUiState.Loading
    var showFirstStepDialog by remember { mutableStateOf(false) }
    var showSecondStepDialog by remember { mutableStateOf(false) }
    var confirmEmail by remember { mutableStateOf("") }
    val isDeleting = deleteState.isDeleting
    val deleteError = deleteState.errorRes?.let { stringResource(it) }

    DeleteAccountReauthDialog(
        state = deleteState,
        onReauthWithPassword = onReauthWithPassword,
        onReauthWithGoogleToken = onReauthWithGoogleToken,
        onReauthGoogleFailed = onReauthGoogleFailed,
        onReauthWithApple = onReauthWithApple,
        onDismiss = onDismissReauth
    )
    DeleteAccountBlockingGroupsDialog(
        groups = deleteState.blockingGroups,
        onDismiss = onDismissBlockingGroups
    )
    ExportMyDataResultDialog(
        state = exportState,
        onDismiss = onDismissExportResult
    )

    if (showFirstStepDialog) {
        AlertDialog(
            onDismissRequest = { showFirstStepDialog = false },
            icon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.about_delete_account)) },
            text = { Text(stringResource(R.string.about_delete_account_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showFirstStepDialog = false
                        showSecondStepDialog = true
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(R.string.about_delete_account_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { showFirstStepDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showSecondStepDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isDeleting) showSecondStepDialog = false
            },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.about_delete_account_confirm_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.about_delete_account_confirm_message))
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = confirmEmail,
                        onValueChange = { confirmEmail = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.about_delete_account_type_email)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Done
                        ),
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        enabled = !isDeleting
                    )
                    if (deleteError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = deleteError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (isDeleting) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDismissDeleteError()
                        onDeleteAccount()
                    },
                    enabled = confirmEmail.isNotBlank() && !isDeleting,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(R.string.about_delete_account_confirm_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSecondStepDialog = false },
                    enabled = !isDeleting
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            AboutHeader()
        }

        item {
            VersionCard()
        }

        item {
            DescriptionCard()
        }

        item {
            LinksCard(
                onWhatsNewClick = onNavigateToWhatsNew,
                onRateClick = {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        data = Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")
                    }
                    ExternalIntentHelper.startActivitySafely(context, intent)
                },
                onContactClick = {
                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:techfernandesltda@gmail.com")
                        putExtra(Intent.EXTRA_SUBJECT, feedbackSubject)
                    }
                    ExternalIntentHelper.startActivitySafely(context, intent)
                },
                onPrivacyClick = {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        data = Uri.parse("https://futebadosparcas.com.br/privacy_policy.html")
                    }
                    ExternalIntentHelper.startActivitySafely(context, intent)
                },
                onTermsClick = {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        data = Uri.parse("https://futebadosparcas.com.br/terms_of_service.html")
                    }
                    ExternalIntentHelper.startActivitySafely(context, intent)
                },
                isExporting = isExporting,
                onExportMyDataClick = {
                    try {
                        exportLauncher.launch(exportSuggestedFileName())
                    } catch (e: ActivityNotFoundException) {
                        onExportPickerUnavailable()
                    }
                },
                onDeleteAccountClick = {
                    showFirstStepDialog = true
                },
                onChildSafetyClick = {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        data = Uri.parse("https://futebadosparcas.com.br/child_safety.html")
                    }
                    ExternalIntentHelper.startActivitySafely(context, intent)
                }
            )
        }

        item {
            CreditsCard()
        }

        item {
            Text(
                text = stringResource(R.string.about_footer_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Header com logo e nome do app
 */
@Composable
private fun AboutHeader() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Logo do app — componente padronizado AppLogo
            AppLogo(
                size = AppLogoSize.Large,
                shape = AppLogoShape.Circle
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Nome do app
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Slogan
            Text(
                text = stringResource(R.string.about_slogan),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
            )
        }
    }
}

/**
 * Card com informações de versão
 */
@Composable
private fun VersionCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.about_app_info),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.about_version_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.about_build_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = BuildConfig.VERSION_CODE.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Card com descrição do app
 */
@Composable
private fun DescriptionCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.about_section_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.about_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Justify
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Features principais
            FeatureItem(icon = Icons.Default.Groups, text = stringResource(R.string.about_feature_groups))
            FeatureItem(icon = Icons.Default.Balance, text = stringResource(R.string.about_feature_teams))
            FeatureItem(icon = Icons.Default.EmojiEvents, text = stringResource(R.string.about_feature_xp))
            FeatureItem(icon = Icons.Default.Leaderboard, text = stringResource(R.string.about_feature_ranking))
            FeatureItem(icon = Icons.Default.AttachMoney, text = stringResource(R.string.about_feature_cashbox))
        }
    }
}

/**
 * Item de feature
 */
@Composable
private fun FeatureItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Card com links úteis
 */
@Composable
private fun LinksCard(
    onWhatsNewClick: () -> Unit,
    onRateClick: () -> Unit,
    onContactClick: () -> Unit,
    onPrivacyClick: () -> Unit,
    onTermsClick: () -> Unit,
    isExporting: Boolean,
    onExportMyDataClick: () -> Unit,
    onDeleteAccountClick: () -> Unit,
    onChildSafetyClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.about_links_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            LinkMenuItem(
                icon = Icons.Default.NewReleases,
                title = stringResource(R.string.whats_new_settings_title),
                subtitle = stringResource(R.string.whats_new_settings_desc),
                onClick = onWhatsNewClick
            )
            HorizontalDivider()
            LinkMenuItem(
                icon = Icons.Default.Star,
                title = stringResource(R.string.about_rate_app),
                subtitle = stringResource(R.string.about_rate_app_desc),
                onClick = onRateClick
            )
            HorizontalDivider()
            LinkMenuItem(
                icon = Icons.Default.Email,
                title = stringResource(R.string.about_contact_us),
                subtitle = stringResource(R.string.about_contact_us_desc),
                onClick = onContactClick
            )
            HorizontalDivider()
            LinkMenuItem(
                icon = Icons.Default.Security,
                title = stringResource(R.string.about_privacy_policy),
                subtitle = stringResource(R.string.about_privacy_policy_desc),
                onClick = onPrivacyClick
            )
            HorizontalDivider()
            LinkMenuItem(
                icon = Icons.Default.Description,
                title = stringResource(R.string.about_terms_of_service),
                subtitle = stringResource(R.string.about_terms_of_service_desc),
                onClick = onTermsClick
            )
            HorizontalDivider()
            ExportMyDataMenuItem(
                isExporting = isExporting,
                onClick = onExportMyDataClick
            )
            HorizontalDivider()
            LinkMenuItem(
                icon = Icons.Default.DeleteForever,
                title = stringResource(R.string.about_delete_account),
                subtitle = stringResource(R.string.about_delete_account_desc),
                onClick = onDeleteAccountClick
            )
            HorizontalDivider()
            LinkMenuItem(
                icon = Icons.Default.Shield,
                title = stringResource(R.string.about_child_safety),
                subtitle = stringResource(R.string.about_child_safety_desc),
                onClick = onChildSafetyClick
            )
        }
    }
}

/**
 * Item de menu de link
 */
@Composable
private fun LinkMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = {
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            trailing()
        }
    }
}

/** MIME do arquivo de exportação (#4483). */
private const val EXPORT_MIME_TYPE = "application/json"

/**
 * Item "Baixar meus dados" (#4483). Enquanto gera, troca o chevron por um
 * spinner pequeno e fica desabilitado (sem segundo disparo).
 */
@Composable
private fun ExportMyDataMenuItem(
    isExporting: Boolean,
    onClick: () -> Unit
) {
    val loadingText = stringResource(R.string.about_export_my_data_loading)
    LinkMenuItem(
        icon = Icons.Default.FileDownload,
        title = stringResource(R.string.about_export_my_data),
        subtitle = if (isExporting) loadingText else stringResource(R.string.about_export_my_data_desc),
        onClick = onClick,
        enabled = !isExporting,
        trailing = {
            if (isExporting) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .semantics { contentDescription = loadingText },
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

/** Resultado da exportação (#4483): sucesso, parcial ou erro. Idle/Loading não mostram nada. */
@Composable
fun ExportMyDataResultDialog(
    state: ExportMyDataUiState,
    onDismiss: () -> Unit
) {
    val (titleRes, messageRes, isError) = when (state) {
        is ExportMyDataUiState.Success -> if (state.partial) {
            Triple(R.string.about_export_my_data_partial_title, R.string.about_export_my_data_partial, false)
        } else {
            Triple(R.string.about_export_my_data_success_title, R.string.about_export_my_data_success, false)
        }
        is ExportMyDataUiState.Error ->
            Triple(R.string.about_export_my_data_error_title, state.messageRes, true)
        ExportMyDataUiState.Idle, ExportMyDataUiState.Loading -> return
    }
    val isPartial = state is ExportMyDataUiState.Success && state.partial
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = when {
                    isError -> Icons.Default.ErrorOutline
                    isPartial -> Icons.Default.Warning
                    else -> Icons.Default.CheckCircle
                },
                contentDescription = null,
                tint = when {
                    isError -> MaterialTheme.colorScheme.error
                    isPartial -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                }
            )
        },
        title = { Text(stringResource(titleRes)) },
        text = { Text(stringResource(messageRes)) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

/**
 * Card de créditos
 */
@Composable
private fun CreditsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.about_credits_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.about_credits_tech),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.about_credits_icons),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.about_copyright),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

package com.futebadosparcas.ui.preferences

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.domain.model.ContrastLevel
import com.futebadosparcas.domain.model.ThemeMode
import com.futebadosparcas.ui.about.ExportMyDataResultDialog
import com.futebadosparcas.ui.about.ExportMyDataUiState
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.ui.theme.ThemeViewModel
import com.futebadosparcas.util.PreferencesManager
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource

/**
 * PreferencesScreen - Tela de Preferências
 *
 * Permite:
 * - Selecionar tema (Light, Dark, System)
 * - Customizar cores do tema
 * - Configurar visibilidade do perfil
 * - Acessar ferramentas de desenvolvedor (se dev mode ativo)
 *
 * Features:
 * - Toggle de tema com Material Design 3
 * - Switch para visibilidade do perfil
 * - Navegação para customização de cores
 * - Navegação para ferramentas de desenvolvedor (condicional)
 */
@Composable
fun PreferencesScreen(
    preferencesViewModel: PreferencesViewModel,
    themeViewModel: ThemeViewModel,
    preferencesManager: PreferencesManager,
    onNavigateToThemeSettings: () -> Unit = {},
    onNavigateToDeveloper: () -> Unit = {},
    onNavigateToRemoveAds: () -> Unit = {},
    onNavigateToSecurityCenter: (() -> Unit)? = null,
    showRemoveAds: Boolean = false,
    adsFree: Boolean = false,
    exportState: ExportMyDataUiState = ExportMyDataUiState.Idle,
    exportSuggestedFileName: () -> String = { "" },
    onExportFileChosen: (Uri?) -> Unit = {},
    onExportPickerUnavailable: () -> Unit = {},
    onDismissExportResult: () -> Unit = {}
) {
    val isSearchable by preferencesViewModel.isSearchable.collectAsStateWithLifecycle()
    val themeConfig by themeViewModel.themeConfig.collectAsStateWithLifecycle()

    val isDevModeEnabled = preferencesManager.isDevModeEnabled()
    val isExporting = exportState is ExportMyDataUiState.Loading
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> onExportFileChosen(uri) }

    ExportMyDataResultDialog(
        state = exportState,
        onDismiss = onDismissExportResult
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .adaptiveContentWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(AppDimensions.spacing_medium),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
    ) {
            // ========== SEM ANÚNCIOS (assinatura) ==========
            // Só com anúncio configurado no build (ou para quem já assina): não vende o que não existe.
            if (showRemoveAds) {
                Card(
                    onClick = onNavigateToRemoveAds,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (adsFree) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (adsFree) Icons.Default.Verified else Icons.Default.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.remove_ads_entry_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (adsFree) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Text(
                                text = stringResource(
                                    if (adsFree) R.string.remove_ads_entry_subtitle_active
                                    else R.string.remove_ads_entry_subtitle
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (adsFree) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = if (adsFree) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            // ========== TEMA ==========
            Text(
                text = stringResource(R.string.preferences_appearance),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(bottom = AppDimensions.spacing_small)
                    .semantics { heading() }
            )

            // Theme Mode Selection
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppDimensions.radius_large),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(AppDimensions.spacing_medium)
                ) {
                    Text(
                        text = stringResource(R.string.preferences_theme),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    // Theme Toggle Buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
                    ) {
                        ThemeButton(
                            text = stringResource(R.string.preferences_theme_light),
                            icon = Icons.Default.LightMode,
                            isSelected = themeConfig.mode == ThemeMode.LIGHT,
                            onClick = { themeViewModel.setThemeMode(ThemeMode.LIGHT) },
                            modifier = Modifier.weight(1f)
                        )

                        ThemeButton(
                            text = stringResource(R.string.preferences_theme_dark),
                            icon = Icons.Default.DarkMode,
                            isSelected = themeConfig.mode == ThemeMode.DARK,
                            onClick = { themeViewModel.setThemeMode(ThemeMode.DARK) },
                            modifier = Modifier.weight(1f)
                        )

                        ThemeButton(
                            text = stringResource(R.string.preferences_theme_system),
                            icon = Icons.Default.SettingsBrightness,
                            isSelected = themeConfig.mode == ThemeMode.SYSTEM,
                            onClick = { themeViewModel.setThemeMode(ThemeMode.SYSTEM) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Alto Contraste (WCAG AAA) direto nas Preferências (2027)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppDimensions.radius_large),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(AppDimensions.spacing_medium),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = AppDimensions.spacing_small)) {
                        Text(
                            text = stringResource(R.string.theme_high_contrast),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.theme_high_contrast_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = AppDimensions.spacing_extraSmall)
                        )
                    }
                    Switch(
                        checked = themeConfig.contrastLevel == ContrastLevel.HIGH,
                        onCheckedChange = { enabled ->
                            themeViewModel.setContrastLevel(
                                if (enabled) ContrastLevel.HIGH else ContrastLevel.NORMAL
                            )
                        }
                    )
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppDimensions.radius_large),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AppDimensions.spacing_medium),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = AppDimensions.spacing_small)) {
                            Text(
                                text = stringResource(R.string.theme_dynamic_color),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.theme_dynamic_color_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = AppDimensions.spacing_extraSmall)
                            )
                        }
                        Switch(
                            checked = themeConfig.useDynamicColor,
                            onCheckedChange = { enabled -> themeViewModel.setUseDynamicColor(enabled) }
                        )
                    }
                }
            }

            // Customize Colors Button
            Card(
                onClick = onNavigateToThemeSettings,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppDimensions.radius_large),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppDimensions.height_button_large)
                        .padding(AppDimensions.spacing_medium),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.preferences_customize_colors),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ========== PRIVACIDADE ==========
            Text(
                text = stringResource(R.string.preferences_privacy),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = AppDimensions.spacing_small, bottom = AppDimensions.spacing_small)
                    .semantics { heading() }
            )

            // Profile Visibility Switch
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.preferences_profile_visible),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.preferences_profile_visible_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Switch(
                        checked = isSearchable,
                        onCheckedChange = { preferencesViewModel.setProfileVisibility(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.primary,
                            checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }

            // Central de Segurança (Passkeys, 2FA, sessões, biometria, PQC)
            if (onNavigateToSecurityCenter != null) {
                Card(
                    onClick = onNavigateToSecurityCenter,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppDimensions.radius_large),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = AppDimensions.height_button_large)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.security_center_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.security_center_entry_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Export My Data Card (LGPD art. 18, V - #4483)
            val loadingText = stringResource(R.string.about_export_my_data_loading)
            Card(
                onClick = {
                    if (!isExporting) {
                        try {
                            exportLauncher.launch(exportSuggestedFileName())
                        } catch (e: ActivityNotFoundException) {
                            onExportPickerUnavailable()
                        }
                    }
                },
                enabled = !isExporting,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppDimensions.radius_large),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileDownload,
                            contentDescription = stringResource(R.string.about_export_my_data),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.about_export_my_data),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isExporting) loadingText else stringResource(R.string.about_export_my_data_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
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
            }

            // ========== DESENVOLVEDOR ==========
            if (isDevModeEnabled) {
                Text(
                    text = stringResource(R.string.preferences_developer),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = AppDimensions.spacing_small, bottom = AppDimensions.spacing_small)
                        .semantics { heading() }
                )

                Card(
                    onClick = onNavigateToDeveloper,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppDimensions.radius_large),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeveloperMode,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.preferences_developer_tools),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = stringResource(R.string.preferences_dev_mode_active),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f)
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

        // Bottom spacing
        Spacer(modifier = Modifier.height(32.dp))
    }
}

/**
 * Botão de seleção de tema customizado
 */
@Composable
private fun ThemeButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 72.dp)
            .semantics {
                stateDescription = if (isSelected) text else ""
            },
        shape = RoundedCornerShape(AppDimensions.radius_medium),
        contentPadding = PaddingValues(horizontal = AppDimensions.spacing_small, vertical = AppDimensions.spacing_small),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            contentColor = if (isSelected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline
            }
        )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(AppDimensions.icon_medium)
            )
            Spacer(modifier = Modifier.height(AppDimensions.spacing_extraSmall))
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

package com.futebadosparcas.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.koin.compose.viewmodel.koinViewModel
import com.futebadosparcas.domain.model.ThemeMode
import com.futebadosparcas.domain.model.ContrastLevel
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.util.ContrastHelper
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThemeSettingsScreen(
    viewModel: ThemeViewModel = koinViewModel(),
    onBackClick: () -> Unit = {}
) {
    val config by viewModel.themeConfig.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .adaptiveContentWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(AppDimensions.spacing_medium),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
    ) {
        // Theme Mode
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(AppDimensions.spacing_medium)) {
                Text(
                    text = stringResource(R.string.theme_mode),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Spacer(modifier = Modifier.height(AppDimensions.spacing_small))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small),
                    verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val modeLabel = when (mode) {
                            ThemeMode.LIGHT -> stringResource(R.string.theme_mode_light)
                            ThemeMode.DARK -> stringResource(R.string.theme_mode_dark)
                            ThemeMode.SYSTEM -> stringResource(R.string.theme_mode_system)
                        }
                        FilterChip(
                            selected = config.mode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = {
                                Text(
                                    text = modeLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        }

        // High Contrast Toggle
        Card {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.theme_high_contrast), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.theme_high_contrast_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.contrastLevel == ContrastLevel.HIGH,
                    onCheckedChange = { enabled ->
                        viewModel.setContrastLevel(if (enabled) ContrastLevel.HIGH else ContrastLevel.NORMAL)
                    }
                )
            }
        }

        // Dynamic Color Toggle (Material You) — #2684
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Card {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.theme_dynamic_color), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.theme_dynamic_color_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.useDynamicColor,
                        onCheckedChange = { enabled ->
                            viewModel.setUseDynamicColor(enabled)
                        }
                    )
                }
            }
        }

        // Primary Color
        ColorPickerSection(
            title = stringResource(R.string.theme_settings_primary_color),
            selectedColor = config.seedColors.primary,
            onColorSelected = { viewModel.setPrimaryColor(it) }
        )

        // Secondary Color
        ColorPickerSection(
            title = stringResource(R.string.theme_settings_accent_color),
            selectedColor = config.seedColors.secondary,
            onColorSelected = { viewModel.setSecondaryColor(it) }
        )
        
        // Preview Box (Demonstrates dynamic theming immediately)
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(AppDimensions.spacing_large)
            ) {
                Text(
                    text = stringResource(R.string.theme_settings_preview_label),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        Text(
            text = stringResource(R.string.theme_settings_preview_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = { viewModel.resetTheme() },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = AppDimensions.height_button_large),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
        ) {
            Text(
                text = stringResource(R.string.theme_settings_action_reset),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ColorPickerSection(
    title: String,
    selectedColor: Int,
    onColorSelected: (Int) -> Unit
) {
    val presets = com.futebadosparcas.ui.theme.ThemePresets.All

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(AppDimensions.spacing_medium)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.height(AppDimensions.spacing_medium))
            LazyRow(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(presets, key = { _, it -> it.toArgb() }) { index, color ->
                    val isSelected = selectedColor == color.toArgb()
                    val checkTint = ContrastHelper.getContrastingTextColor(color)
                    val swatchDesc = "$title ${index + 1}"
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(AppDimensions.height_button_large)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onColorSelected(color.toArgb()) }
                            )
                            .semantics {
                                contentDescription = swatchDesc
                            }
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = checkTint,
                                modifier = Modifier.size(AppDimensions.icon_medium)
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.futebadosparcas.ui.adaptive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.a11y_state_not_selected
import com.futebadosparcas.compose.resources.a11y_state_selected
import com.futebadosparcas.ui.theme.rememberIncreaseContrast
import com.futebadosparcas.ui.theme.rememberReduceTransparency
import org.jetbrains.compose.resources.stringResource

enum class PlatformChromeKind {
    Material,
    Cupertino
}

internal expect val platformChromeKind: PlatformChromeKind

enum class AdaptiveNavMode {
    BottomBar,
    SideRail
}

/**
 * Resolve o modo de navegação primária com base nas dimensões disponíveis e na plataforma:
 * - Telas médias/grandes (`maxWidthDp >= 600`): `SideRail`.
 * - iPhone em paisagem baixa (`isCupertino`, paisagem e `maxHeightDp <= 430`): `SideRail`.
 * - Demais casos (retrato compacto): `BottomBar`.
 */
internal fun resolveAdaptiveNavMode(
    maxWidthDp: Int,
    maxHeightDp: Int,
    isCupertino: Boolean
): AdaptiveNavMode {
    if (maxWidthDp >= 600) return AdaptiveNavMode.SideRail
    if (isCupertino && maxWidthDp > maxHeightDp && maxHeightDp <= 430) {
        return AdaptiveNavMode.SideRail
    }
    return AdaptiveNavMode.BottomBar
}

/**
 * Resolve o alpha de superfícies translúcidas (Liquid Glass) no Cupertino,
 * garantindo opacidade total (`1f`) quando Reduzir Transparência ou Aumentar Contraste
 * estão ativos.
 */
internal fun resolveCupertinoSurfaceAlpha(
    baseAlpha: Float,
    reduceTransparency: Boolean,
    increaseContrast: Boolean
): Float = if (reduceTransparency || increaseContrast) 1f else baseAlpha

internal fun resolveCupertinoDividerAlpha(increaseContrast: Boolean): Float =
    if (increaseContrast) 0.6f else 0.28f

data class AdaptiveNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val contentDescription: String,
    val selected: Boolean,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = EmptyNavigationIcon,
    actions: @Composable RowScope.() -> Unit = {},
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val reduceTransparency = rememberReduceTransparency()
    val increaseContrast = rememberIncreaseContrast()
    val effectiveContainerColor = when (platformChromeKind) {
        PlatformChromeKind.Material -> containerColor
        PlatformChromeKind.Cupertino -> MaterialTheme.colorScheme.surface.copy(
            alpha = resolveCupertinoSurfaceAlpha(
                baseAlpha = CupertinoChromeAlpha.TopBar,
                reduceTransparency = reduceTransparency,
                increaseContrast = increaseContrast
            )
        )
    }
    val effectiveContentColor = when (platformChromeKind) {
        PlatformChromeKind.Material -> contentColor
        PlatformChromeKind.Cupertino -> MaterialTheme.colorScheme.onSurface
    }
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = effectiveContainerColor,
        scrolledContainerColor = effectiveContainerColor,
        titleContentColor = effectiveContentColor,
        actionIconContentColor = effectiveContentColor,
        navigationIconContentColor = effectiveContentColor
    )

    when (platformChromeKind) {
        PlatformChromeKind.Material -> TopAppBar(
            title = {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
            },
            modifier = modifier,
            navigationIcon = navigationIcon,
            actions = actions,
            colors = colors
        )
        PlatformChromeKind.Cupertino -> {
            Column(modifier = modifier) {
                if (navigationIcon === EmptyNavigationIcon) {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = title,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                        },
                        actions = actions,
                        colors = colors
                    )
                } else {
                    LargeTopAppBar(
                        title = {
                            Text(
                                text = title,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                        },
                        navigationIcon = navigationIcon,
                        actions = actions,
                        colors = colors
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(
                        alpha = resolveCupertinoDividerAlpha(increaseContrast)
                    )
                )
            }
        }
    }
}

@Composable
fun AdaptiveTabBar(
    items: List<AdaptiveNavItem>,
    modifier: Modifier = Modifier
) {
    val reduceTransparency = rememberReduceTransparency()
    val increaseContrast = rememberIncreaseContrast()

    when (platformChromeKind) {
        PlatformChromeKind.Material -> {
            NavigationBar(modifier = modifier) {
                items.forEach { item ->
                    NavigationBarItem(
                        icon = {
                            // contentDescription null: o label visível já é lido — evita anúncio duplo
                            Icon(
                                imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = null
                            )
                        },
                        label = {
                            Text(
                                text = item.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        selected = item.selected,
                        onClick = item.onClick
                    )
                }
            }
        }
        PlatformChromeKind.Cupertino -> {
            val containerAlpha = resolveCupertinoSurfaceAlpha(
                baseAlpha = CupertinoChromeAlpha.TabBar,
                reduceTransparency = reduceTransparency,
                increaseContrast = increaseContrast
            )
            val dividerAlpha = resolveCupertinoDividerAlpha(increaseContrast)

            Surface(
                modifier = modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface.copy(alpha = containerAlpha),
                tonalElevation = 6.dp,
                shadowElevation = 0.dp
            ) {
                Column {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items.forEach { item ->
                            CupertinoTabItem(
                                item = item,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdaptiveNavigationRail(
    items: List<AdaptiveNavItem>,
    modifier: Modifier = Modifier
) {
    val reduceTransparency = rememberReduceTransparency()
    val increaseContrast = rememberIncreaseContrast()

    when (platformChromeKind) {
        PlatformChromeKind.Material -> {
            NavigationRail(modifier = modifier) {
                items.forEach { item ->
                    NavigationRailItem(
                        selected = item.selected,
                        onClick = item.onClick,
                        icon = {
                            // contentDescription null: o label visível já é lido — evita anúncio duplo
                            Icon(
                                imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = null
                            )
                        },
                        label = {
                            Text(
                                text = item.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
        PlatformChromeKind.Cupertino -> {
            val containerAlpha = resolveCupertinoSurfaceAlpha(
                baseAlpha = CupertinoChromeAlpha.TabBar,
                reduceTransparency = reduceTransparency,
                increaseContrast = increaseContrast
            )
            val dividerAlpha = resolveCupertinoDividerAlpha(increaseContrast)

            Surface(
                modifier = modifier
                    .width(84.dp)
                    .fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface.copy(alpha = containerAlpha),
                tonalElevation = 6.dp,
                shadowElevation = 0.dp
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items.forEach { item ->
                            CupertinoTabItem(
                                item = item,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    VerticalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha)
                    )
                }
            }
        }
    }
}

@Composable
fun AdaptivePrimaryContainer(
    items: List<AdaptiveNavItem>,
    showNavigation: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // Mantém `content()` (NavHost) sempre no mesmo slot da árvore para preservar
    // estado de navegação e transições ao alternar entre rotas primárias e secundárias.
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val navMode = if (showNavigation) {
            resolveAdaptiveNavMode(
                maxWidthDp = maxWidth.value.toInt(),
                maxHeightDp = maxHeight.value.toInt(),
                isCupertino = platformChromeKind == PlatformChromeKind.Cupertino
            )
        } else {
            null
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (navMode == AdaptiveNavMode.SideRail) {
                    AdaptiveNavigationRail(items = items)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    content()
                }
            }
            if (navMode == AdaptiveNavMode.BottomBar) {
                AdaptiveTabBar(items = items)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdaptiveModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val isCupertino = platformChromeKind == PlatformChromeKind.Cupertino
    val reduceTransparency = rememberReduceTransparency()
    val increaseContrast = rememberIncreaseContrast()

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = if (isCupertino) {
            MaterialTheme.colorScheme.surface.copy(
                alpha = resolveCupertinoSurfaceAlpha(
                    baseAlpha = CupertinoChromeAlpha.Sheet,
                    reduceTransparency = reduceTransparency,
                    increaseContrast = increaseContrast
                )
            )
        } else {
            MaterialTheme.colorScheme.surface
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isCupertino) 6.dp else 1.dp,
        shape = if (isCupertino) {
            RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        } else {
            BottomSheetDefaults.ExpandedShape
        },
        dragHandle = {
            when (platformChromeKind) {
                PlatformChromeKind.Material -> BottomSheetDefaults.DragHandle()
                PlatformChromeKind.Cupertino -> CupertinoSheetGrabber(increaseContrast = increaseContrast)
            }
        },
        content = content
    )
}

@Composable
private fun CupertinoTabItem(
    item: AdaptiveNavItem,
    modifier: Modifier = Modifier
) {
    val tint = if (item.selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val selectedStateDescription = if (item.selected) {
        stringResource(Res.string.a11y_state_selected)
    } else {
        stringResource(Res.string.a11y_state_not_selected)
    }

    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .selectable(
                selected = item.selected,
                role = Role.Tab,
                onClick = item.onClick
            )
            .semantics(mergeDescendants = true) {
                if (item.contentDescription.isNotBlank() && item.contentDescription != item.label) {
                    contentDescription = item.contentDescription
                }
                stateDescription = selectedStateDescription
            }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
            contentDescription = null,
            tint = tint
        )
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CupertinoSheetGrabber(increaseContrast: Boolean) {
    val grabberAlpha = if (increaseContrast) 0.78f else 0.42f
    Box(
        modifier = Modifier
            .padding(top = 8.dp, bottom = 8.dp)
            .width(44.dp)
            .height(5.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = grabberAlpha))
    )
}

private val EmptyNavigationIcon: @Composable () -> Unit = {}

private object CupertinoChromeAlpha {
    const val TopBar = 0.86f
    const val TabBar = 0.88f
    const val Sheet = 0.94f
}

/**
 * Modifier adaptativo canônico (padrão 2027) para listas e colunas CMP/iOS:
 * centraliza o conteúdo com largura máxima legível (45–75ch / 840dp) em iPads,
 * dobráveis e paisagem, mantendo 100% de largura em celulares retrato.
 */
fun Modifier.adaptiveContentWidth(maxWidth: Dp = 840.dp): Modifier = this
    .fillMaxWidth()
    .wrapContentWidth(Alignment.CenterHorizontally)
    .widthIn(max = maxWidth)
    .fillMaxWidth()

/**
 * Container adaptativo canônico (padrão 2027) para telas CMP/iOS:
 * centraliza o conteúdo com largura máxima legível (45–75ch / 840dp) em iPads,
 * dobráveis e paisagem, mantendo 100% de largura em celulares retrato.
 */
@Composable
fun AdaptiveContentContainer(
    modifier: Modifier = Modifier,
    maxWidth: Dp = 840.dp,
    contentAlignment: Alignment = Alignment.TopCenter,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = contentAlignment
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = maxWidth)
                .fillMaxWidth(),
            content = content
        )
    }
}

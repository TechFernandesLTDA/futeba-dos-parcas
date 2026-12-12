package com.futebadosparcas.ui.components.modern

/**
 * CANONICAL component. Use this instead of legacy versions in ui/components/.
 */

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.navigationsuite.ExperimentalMaterial3AdaptiveNavigationSuiteApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource

/**
 * Destino de navegação com suporte a par de ícones (outline/filled).
 *
 * @param route Rota de navegação
 * @param label Rótulo visível ao usuário
 * @param icon Ícone padrão (outline, para estado não-selecionado)
 * @param selectedIcon Ícone para estado selecionado (filled). Se null, usa [icon].
 * @param contentDescription Descrição de acessibilidade para o ícone. Deve ser null
 *   quando há um [label] visível — o leitor de tela anuncia o label sem repetição.
 */
data class NavDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector? = null,
    val contentDescription: String? = null
)

/**
 * Resolve o tipo de suíte de navegação conforme Material 3 Expressive:
 * - `< 600dp`: [NavigationSuiteType.NavigationBar] (barra inferior)
 * - `>= 600dp`: [NavigationSuiteType.NavigationRail] (barra lateral; Drawer primário é depreciado)
 */
fun resolveAdaptiveNavigationSuiteType(widthDp: Int): NavigationSuiteType =
    if (widthDp >= 600) {
        NavigationSuiteType.NavigationRail
    } else {
        NavigationSuiteType.NavigationBar
    }

/**
 * Navegação adaptativa Material 3 Expressive
 *
 * Escolhe o tipo de navegação baseado na largura da tela ([LocalConfiguration.current]):
 * - `< 600dp` (Compacto / celular): [NavigationSuiteType.NavigationBar] (barra inferior)
 * - `>= 600dp` (Médio/Expandido / tablet/desktop): [NavigationSuiteType.NavigationRail] (barra lateral; Drawer primário depreciado no M3 Expressive)
 *
 * Segue Material 3 Expressive Adaptive Navigation guidelines
 *
 * @param selectedDestination Rota atual selecionada
 * @param onNavigate Callback ao navegar
 * @param destinations Lista de destinos de navegação
 * @param visible Quando false, a suíte de navegação é escondida e o conteúdo
 *   ocupa a tela inteira (telas secundárias). Não esvazie [destinations]: uma
 *   lista vazia mantém a barra montada e reserva ~80dp no rodapé.
 * @param content Conteúdo principal da tela
 */
@OptIn(ExperimentalMaterial3AdaptiveNavigationSuiteApi::class)
@Composable
fun AdaptiveNavigationScaffold(
    selectedDestination: String,
    onNavigate: (String) -> Unit,
    destinations: List<NavDestination>,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    content: @Composable () -> Unit
) {
    // #nav: esconder a suíte via state em vez de passar lista vazia. Com a lista
    // vazia o NavigationSuiteScaffold continuava medindo/posicionando a barra e
    // reservava sua altura no conteúdo — faixa em branco de ~80dp na base de
    // TODAS as telas secundárias, cortando o último item das listas.
    val navigationState = rememberNavigationSuiteScaffoldState(
        initialValue = if (visible) {
            NavigationSuiteScaffoldValue.Visible
        } else {
            NavigationSuiteScaffoldValue.Hidden
        }
    )
    LaunchedEffect(visible) {
        if (visible) navigationState.show() else navigationState.hide()
    }

    val layoutType = resolveAdaptiveNavigationSuiteType(LocalConfiguration.current.screenWidthDp)

    NavigationSuiteScaffold(
        state = navigationState,
        layoutType = layoutType,
        navigationSuiteItems = {
            destinations.forEach { destination ->
                val isSelected = selectedDestination == destination.route
                item(
                    selected = isSelected,
                    onClick = { onNavigate(destination.route) },
                    icon = {
                        // Alterna entre ícone filled (selecionado) e outline (não-selecionado)
                        // conforme recomendação Material 3. contentDescription é null pois
                        // o label visível já é lido pelo TalkBack — evita anúncio duplo (#2736).
                        Icon(
                            imageVector = if (isSelected) {
                                destination.selectedIcon ?: destination.icon
                            } else {
                                destination.icon
                            },
                            contentDescription = null
                        )
                    },
                    label = {
                        Text(
                            text = destination.label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        },
        modifier = modifier
    ) {
        content()
    }
}

/**
 * Exemplo de uso com destinos padrão do app
 */
@Composable
fun appDestinations() = listOf(
    NavDestination(
        route = "home",
        label = stringResource(R.string.adaptive_nav_home),
        icon = Icons.Default.Home,
        contentDescription = stringResource(R.string.cd_home_screen)
    ),
    NavDestination(
        route = "games",
        label = stringResource(R.string.adaptive_nav_games),
        icon = Icons.Default.SportsFootball,
        contentDescription = stringResource(R.string.cd_games_list)
    ),
    NavDestination(
        route = "league",
        label = stringResource(R.string.adaptive_nav_league),
        icon = Icons.Default.EmojiEvents,
        contentDescription = stringResource(R.string.cd_rankings)
    ),
    NavDestination(
        route = "profile",
        label = stringResource(R.string.adaptive_nav_profile),
        icon = Icons.Default.Person,
        contentDescription = stringResource(R.string.cd_user_profile)
    )
)

/**
 * Navegação manual (para customização completa)
 */
@Composable
fun ManualAdaptiveNavigation(
    selectedDestination: String,
    onNavigate: (String) -> Unit,
    destinations: List<NavDestination>,
    layoutType: NavigationSuiteType,
    modifier: Modifier = Modifier
) {
    when (layoutType) {
        NavigationSuiteType.NavigationBar -> {
            NavigationBar(modifier = modifier) {
                destinations.forEach { destination ->
                    val isSelected = selectedDestination == destination.route
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { onNavigate(destination.route) },
                        icon = {
                            // contentDescription null: label visível evita anúncio duplo (#2736)
                            Icon(
                                imageVector = if (isSelected) {
                                    destination.selectedIcon ?: destination.icon
                                } else {
                                    destination.icon
                                },
                                contentDescription = null
                            )
                        },
                        label = {
                        Text(
                            text = destination.label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    )
                }
            }
        }

        NavigationSuiteType.NavigationRail -> {
            NavigationRail(modifier = modifier) {
                destinations.forEach { destination ->
                    val isSelected = selectedDestination == destination.route
                    NavigationRailItem(
                        selected = isSelected,
                        onClick = { onNavigate(destination.route) },
                        icon = {
                            // contentDescription null: label visível evita anúncio duplo (#2736)
                            Icon(
                                imageVector = if (isSelected) {
                                    destination.selectedIcon ?: destination.icon
                                } else {
                                    destination.icon
                                },
                                contentDescription = null
                            )
                        },
                        label = {
                        Text(
                            text = destination.label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    )
                }
            }
        }

        NavigationSuiteType.NavigationDrawer -> {
            PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet(modifier = modifier) {
                        Spacer(modifier = Modifier.height(12.dp))
                        destinations.forEach { destination ->
                            val isSelected = selectedDestination == destination.route
                            NavigationDrawerItem(
                                selected = isSelected,
                                onClick = { onNavigate(destination.route) },
                                icon = {
                                    // contentDescription null: label visível evita anúncio duplo (#2736)
                                    Icon(
                                        imageVector = if (isSelected) {
                                            destination.selectedIcon ?: destination.icon
                                        } else {
                                            destination.icon
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = {
                        Text(
                            text = destination.label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                            )
                        }
                    }
                },
                content = {}
            )
        }

        else -> {
            // Fallback para bottom navigation
            NavigationBar(modifier = modifier) {
                destinations.forEach { destination ->
                    val isSelected = selectedDestination == destination.route
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { onNavigate(destination.route) },
                        icon = {
                            // contentDescription null: label visível evita anúncio duplo (#2736)
                            Icon(
                                imageVector = if (isSelected) {
                                    destination.selectedIcon ?: destination.icon
                                } else {
                                    destination.icon
                                },
                                contentDescription = null
                            )
                        },
                        label = {
                        Text(
                            text = destination.label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    )
                }
            }
        }
    }
}

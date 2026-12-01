package com.futebadosparcas.ui.home.components

import coil3.compose.AsyncImage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.util.LevelBadgeHelper
import com.futebadosparcas.R
import com.futebadosparcas.ui.theme.AppDimensions
import androidx.compose.ui.res.stringResource

/**
 * Estado vazio amigavel para usuarios novos
 *
 * Mostra:
 * - Boas-vindas personalizadas
 * - Brasao do nivel inicial
 * - Dicas de primeiros passos
 * - Botoes de acao (Criar Jogo, Entrar em Grupo)
 *
 * OTIMIZADO: Removidas animacoes para scroll suave
 */
@Composable
fun WelcomeEmptyState(
    modifier: Modifier = Modifier,
    userName: String = stringResource(R.string.stats_player_fallback),
    userLevel: Int = 0,
    onCreateGame: (() -> Unit)? = null,
    onJoinGroup: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AppDimensions.spacing_extraLarge),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Brasao do Nivel (sem animacao)
        Box(
            modifier = Modifier.size(120.dp),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = LevelBadgeHelper.getBadgeForLevel(userLevel),
                contentDescription = stringResource(R.string.welcome_level_badge_cd, userLevel),
                modifier = Modifier.size(120.dp)
            )
        }

        Spacer(modifier = Modifier.height(AppDimensions.spacing_extraLarge))

        // Mensagem de Boas-vindas
        Text(
            text = stringResource(R.string.welcome_greeting, userName),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(AppDimensions.spacing_small))

        Text(
            text = stringResource(R.string.welcome_no_games),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(AppDimensions.spacing_extraLarge))

        // Card de Dicas
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ),
            shape = RoundedCornerShape(AppDimensions.radius_large)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Text(
                    text = stringResource(R.string.welcome_first_steps),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(AppDimensions.spacing_large))

                TipItem(
                    icon = Icons.Default.SportsSoccer,
                    text = stringResource(R.string.welcome_step_create_game)
                )

                Spacer(modifier = Modifier.height(AppDimensions.spacing_medium))

                TipItem(
                    icon = Icons.Default.Group,
                    text = stringResource(R.string.welcome_step_invite_friends)
                )

                Spacer(modifier = Modifier.height(AppDimensions.spacing_medium))

                TipItem(
                    icon = Icons.Default.EmojiEvents,
                    text = stringResource(R.string.welcome_step_earn_xp)
                )
            }
        }

        Spacer(modifier = Modifier.height(AppDimensions.spacing_large))

        // Informação sobre XP
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            GamificationColors.XpGreen.copy(alpha = 0.1f),
                            GamificationColors.XpLightGreen.copy(alpha = 0.1f)
                        )
                    ),
                    shape = RoundedCornerShape(AppDimensions.radius_medium)
                )
                .padding(AppDimensions.spacing_large),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(AppDimensions.icon_medium)
            )

            Spacer(modifier = Modifier.width(AppDimensions.spacing_medium))

            Text(
                text = stringResource(R.string.welcome_xp_tip),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }

        // Botoes de acao principais
        if (onCreateGame != null || onJoinGroup != null) {
            Spacer(modifier = Modifier.height(AppDimensions.spacing_extraLarge))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
            ) {
                // Botao Criar Jogo (primario)
                if (onCreateGame != null) {
                    Button(
                        onClick = onCreateGame,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(AppDimensions.spacing_small))
                        Text(
                            text = stringResource(R.string.welcome_action_create_game),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                // Botao Entrar em Grupo (secundario)
                if (onJoinGroup != null) {
                    OutlinedButton(
                        onClick = onJoinGroup,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.GroupAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(AppDimensions.spacing_small))
                        Text(
                            text = stringResource(R.string.welcome_action_join_group),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TipItem(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )

        Spacer(modifier = Modifier.width(AppDimensions.spacing_medium))

        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

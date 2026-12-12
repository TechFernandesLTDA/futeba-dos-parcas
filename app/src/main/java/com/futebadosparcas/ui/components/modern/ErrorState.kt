package com.futebadosparcas.ui.components.modern

/**
 * CANONICAL component. Use this instead of legacy versions in ui/components/.
 */

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.R
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.theme.AppDimensions
import androidx.compose.ui.res.stringResource
/**
 * Tipos de erro com ícones e mensagens apropriadas
 */
enum class ErrorType {
    NETWORK,        // Sem conexão
    TIMEOUT,        // Timeout
    SERVER,         // Erro do servidor
    PERMISSION,     // Sem permissão
    GENERIC         // Erro genérico
}

/**
 * Estado de erro moderno com ilustração, mensagem e ação de retry
 *
 * Segue Material 3 Design System para feedback de erros
 *
 * @param errorType Tipo do erro para selecionar ícone e mensagem
 * @param message Mensagem customizada (opcional)
 * @param onRetry Ação ao clicar em "Tentar Novamente"
 * @param actionText Texto do botão de ação (padrão: "Tentar Novamente")
 */
@Composable
fun ErrorState(
    modifier: Modifier = Modifier,
    errorType: ErrorType = ErrorType.GENERIC,
    message: String? = null,
    onRetry: (() -> Unit)? = null,
    actionText: String = stringResource(R.string.retry)
) {
    val (icon, defaultMessage) = when (errorType) {
        ErrorType.NETWORK -> Icons.Default.WifiOff to
            stringResource(R.string.error_network_full)
        ErrorType.TIMEOUT -> Icons.Default.CloudOff to
            stringResource(R.string.error_timeout)
        ErrorType.SERVER -> Icons.Default.Error to
            stringResource(R.string.error_server)
        ErrorType.PERMISSION -> Icons.Default.Warning to
            stringResource(R.string.error_permission)
        ErrorType.GENERIC -> Icons.Default.Error to
            stringResource(R.string.error_generic_full)
    }

    val errorMessage = message ?: defaultMessage

    Column(
        modifier = modifier
            .fillMaxSize()
            .adaptiveContentWidth()
            .verticalScroll(rememberScrollState())
            .padding(AppDimensions.spacing_large)
            // Live region Assertive: TalkBack anuncia erros imediatamente (#2736)
            // error() seta o flag de erro semântico para tecnologias assistivas
            .semantics {
                liveRegion = LiveRegionMode.Assertive
                error(errorMessage)
                contentDescription = errorMessage
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Ícone ilustrativo
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(120.dp),
            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Título
        Text(
            text = stringResource(R.string.error_oops),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Mensagem
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(0.8f)
        )

        // Botão de ação (se fornecido)
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(24.dp))

            FilledTonalButton(
                onClick = onRetry,
                modifier = Modifier
                    .widthIn(min = 160.dp, max = 320.dp)
                    .heightIn(min = AppDimensions.height_button_large)
            ) {
                Text(
                    text = actionText,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * Variante compacta para erro em cards/seções
 */
@Composable
fun CompactErrorState(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(32.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center
            )

            if (onRetry != null) {
                Spacer(modifier = Modifier.height(12.dp))

                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(R.string.retry),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

/**
 * Snackbar com erro (para feedback contextual)
 */
@Composable
fun ErrorSnackbar(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null
) {
    Snackbar(
        modifier = modifier,
        action = {
            if (onRetry != null) {
                TextButton(onClick = {
                    onRetry()
                    onDismiss()
                }) {
                    Text(stringResource(R.string.retry))
                }
            }
        },
        dismissAction = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Text(text = message)
    }
}

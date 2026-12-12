package com.futebadosparcas.ui.components.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth

/**
 * Coluna rolável que mantém o conteúdo verticalmente centralizado quando ele
 * cabe na tela.
 *
 * Em telas de autenticação e onboarding o conteúdo é curto e fica centralizado.
 * Sem rolagem, porém, qualquer crescimento (teclado aberto, fontScale grande,
 * mensagem de erro, tela em landscape) empurra o CTA para fora da área visível
 * sem que o usuário consiga alcançá-lo.
 *
 * A altura mínima é igual à viewport, então:
 * - conteúdo menor que a tela → continua centralizado (`Arrangement.Center`);
 * - conteúdo maior que a tela → rola normalmente.
 *
 * Equivale ao padrão já aplicado no `LoginScreen` (`heightIn(min = maxHeight)`
 * dentro de `BoxWithConstraints`), agora reutilizável.
 *
 * Use `modifier` para aplicar os insets necessários, por exemplo
 * `Modifier.systemBarsPadding().imePadding()`.
 *
 * @param modifier Modificador aplicado ao container externo (insets/padding).
 * @param horizontalAlignment Alinhamento horizontal dos itens.
 * @param verticalArrangement Distribuição vertical (centralizada por padrão).
 * @param content Conteúdo da coluna.
 */
@Composable
fun CenteredScrollColumn(
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    verticalArrangement: Arrangement.Vertical = Arrangement.Center,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        // Altura da viewport disponível após insets/paddings do modifier.
        val viewportHeight = maxHeight

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .adaptiveContentWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight),
            horizontalAlignment = horizontalAlignment,
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

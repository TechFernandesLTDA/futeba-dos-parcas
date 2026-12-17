package com.futebadosparcas.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Resultado da callable `requestAccountMerge` para unificação segura de contas
 * quando o usuário comprova posse de duas sessões autenticadas.
 *
 * @property requestId Identificador opaco (SHA-256 hex) do pedido de unificação.
 * @property status Estado do pedido (`"pending_cpf"` ou `"ready"`).
 * @property cpfRelation Relação entre os CPFs privados (`"matched"`, `"missing_source"`,
 *                       `"missing_target"`, `"missing_both"` ou vazio quando omitido).
 */
@Serializable
data class AccountMergeRequestResult(
    val requestId: String = "",
    val status: String = "pending_cpf",
    @SerialName("cpfRelation") val cpfRelation: String = ""
) {
    val isReady: Boolean
        get() = status == "ready"

    val requiresCpfVerification: Boolean
        get() = status == "pending_cpf"
}

/**
 * Resultado da callable `completeAccountMerge` após consolidação da conta de origem
 * na identidade canônica (`targetUid`).
 *
 * @property merged `true` quando a unificação foi concluída (inclusive em replay idempotente).
 * @property targetUid UID da conta canônica que recebeu o histórico consolidado.
 * @property providersToRelink Provedores OAuth (`"google.com"`, `"apple.com"`) que podem ser
 *                             revinculados pelo usuário na sessão canônica.
 */
@Serializable
data class AccountMergeCompleteResult(
    val merged: Boolean = true,
    val targetUid: String = "",
    val providersToRelink: List<String> = emptyList()
)

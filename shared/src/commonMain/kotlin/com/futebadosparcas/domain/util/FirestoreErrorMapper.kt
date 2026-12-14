package com.futebadosparcas.domain.util

/**
 * Tradutor canônico (Android + iOS/KMP) de mensagens brutas do Firestore/Firebase
 * para mensagens acionáveis em português do Brasil.
 */
object FirestoreErrorMapper {

    fun toUserMessage(rawMessage: String?, actionContext: String? = null): String {
        val msg = rawMessage?.trim().orEmpty()
        val upper = msg.uppercase()
        val ctx = actionContext?.trim()?.takeIf { it.isNotEmpty() }

        return when {
            upper.contains("PERMISSION_DENIED") ||
                upper.contains("PERMISSION-DENIED") ||
                upper.contains("INSUFFICIENT PERMISSIONS") -> {
                if (ctx != null) {
                    "Sem permissão para $ctx. Verifique se o seu perfil está completo (telefone e CPF), se você é dono ou administrador do grupo ativo e se a quadra está disponível."
                } else {
                    "Você não tem permissão para realizar esta ação. Confira seu perfil, grupo e disponibilidade do local."
                }
            }

            upper.contains("UNAUTHENTICATED") -> {
                "Sua sessão expirou. Faça login novamente e tente de novo."
            }

            upper.contains("UNAVAILABLE") ||
                upper.contains("DEADLINE_EXCEEDED") ||
                upper.contains("NETWORK") ||
                upper.contains("TIMEOUT") -> {
                "Sem conexão estável com o servidor no momento. Verifique sua internet e tente novamente."
            }

            upper.contains("NOT_FOUND") || upper.contains("NOT-FOUND") -> {
                if (ctx != null) {
                    "Não foi possível encontrar os dados necessários para $ctx."
                } else {
                    "Registro não encontrado ou já removido."
                }
            }

            upper.contains("FAILED_PRECONDITION") || upper.contains("FAILED-PRECONDITION") -> {
                if (ctx != null) {
                    "Não foi possível $ctx no estado atual. Atualize a tela e tente novamente."
                } else {
                    "Esta operação não pode ser concluída no estado atual."
                }
            }

            upper.contains("ALREADY_EXISTS") || upper.contains("ALREADY-EXISTS") -> {
                "Este registro já foi criado anteriormente."
            }

            upper.contains("RESOURCE_EXHAUSTED") || upper.contains("RESOURCE-EXHAUSTED") -> {
                "Muitas tentativas em sequência. Aguarde alguns instantes e tente novamente."
            }

            msg.isNotEmpty() && !looksTechnical(upper) -> msg

            ctx != null -> "Não foi possível $ctx. Tente novamente em instantes."
            else -> "Não foi possível concluir a operação. Tente novamente em instantes."
        }
    }

    private fun looksTechnical(upperMessage: String): Boolean {
        val technicalMarkers = listOf(
            "FIREBASE",
            "FIRESTORE",
            "EXCEPTION",
            "GRPC",
            "STATUS{",
            "CODE="
        )
        return technicalMarkers.any { upperMessage.contains(it) }
    }
}

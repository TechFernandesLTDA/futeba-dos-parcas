package com.futebadosparcas.domain.policy

/**
 * Política canônica e híbrida (Android + iOS/KMP) de elegibilidade de grupos para criação de jogos.
 * Espelha `firestore.rules` (`isQualifiedOwnedGroup`) e `web/src/utils/groupGamePolicy.ts`.
 */
object GroupGameCreationPolicy {
    private const val ACTIVE_STATUS = "ACTIVE"
    private const val ROLE_OWNER = "OWNER"
    private const val ROLE_ADMIN = "ADMIN"
    private const val ROLE_MEMBER = "MEMBER"

    /** Verifica se o grupo está ativo e não foi marcado como excluído. */
    fun isGroupActive(status: String?, hasDeletedAt: Boolean = false): Boolean {
        if (hasDeletedAt) return false
        val normalized = status?.trim()?.uppercase()
        return normalized.isNullOrEmpty() || normalized == ACTIVE_STATUS
    }

    /** Reconcilia o papel do usuário usando o `owner_id` autoritativo do documento do grupo. */
    fun resolveEffectiveRole(
        mirrorRole: String?,
        liveOwnerId: String?,
        currentUserId: String
    ): String {
        if (!liveOwnerId.isNullOrBlank() && liveOwnerId == currentUserId) {
            return ROLE_OWNER
        }
        val normalized = mirrorRole?.trim()?.uppercase()
        return normalized?.takeIf { it.isNotEmpty() } ?: ROLE_MEMBER
    }

    /** Verifica se o papel/status permitem agendar jogos (`SCHEDULED`) neste grupo. */
    fun canScheduleGameInGroup(
        role: String?,
        status: String? = ACTIVE_STATUS,
        hasDeletedAt: Boolean = false
    ): Boolean {
        if (!isGroupActive(status, hasDeletedAt)) return false
        val normalizedRole = role?.trim()?.uppercase()
        return normalizedRole == ROLE_OWNER || normalizedRole == ROLE_ADMIN
    }
}

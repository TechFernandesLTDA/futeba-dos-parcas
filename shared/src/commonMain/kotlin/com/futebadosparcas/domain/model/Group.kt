package com.futebadosparcas.domain.model

import com.futebadosparcas.domain.policy.GroupGameCreationPolicy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Role de membro em um grupo.
 */
@Serializable
enum class GroupMemberRole(val displayName: String) {
    @SerialName("OWNER")
    OWNER("Dono"),

    @SerialName("ADMIN")
    ADMIN("Administrador"),

    @SerialName("MEMBER")
    MEMBER("Membro")
}

/**
 * Grupo de jogadores.
 */
@Serializable
data class Group(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("owner_id") val ownerId: String = "",
    @SerialName("owner_name") val ownerName: String = "",
    @SerialName("members_count") val membersCount: Int = 0,
    @SerialName("games_count") val gamesCount: Int = 0,
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("invite_code") val inviteCode: String? = null,
    @SerialName("pix_key") val pixKey: String? = null,
    @SerialName("default_location_id") val defaultLocationId: String? = null,
    @SerialName("default_location_name") val defaultLocationName: String? = null,
    @SerialName("default_day_of_week") val defaultDayOfWeek: Int? = null,
    @SerialName("default_time") val defaultTime: String? = null,
    @SerialName("default_max_players") val defaultMaxPlayers: Int = DEFAULT_MAX_PLAYERS,
    @SerialName("default_price") val defaultPrice: Double = 0.0,
    // Genero padrao dos jogos do grupo (MALE/FEMALE/MIXED). Null = sem default; jogo escolhe.
    @SerialName("default_gender") val defaultGender: String? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long? = null,

    // Configuracoes de waitlist e auto-close
    @SerialName("waitlist_auto_promote_minutes") val waitlistAutoPromoteMinutes: Int? = null,
    @SerialName("auto_close_hours") val autoCloseHours: Int? = null
) {
    /**
     * Verifica se o grupo tem configuracoes padrao de jogo preenchidas.
     * Util para habilitar "criacao rapida" de jogos.
     */
    fun hasDefaultGameConfig(): Boolean =
        defaultLocationId != null && defaultTime != null && defaultDayOfWeek != null

    /**
     * Verifica se o grupo tem foto.
     */
    fun hasPhoto(): Boolean = !photoUrl.isNullOrBlank()

    /**
     * Verifica se o grupo tem chave Pix configurada.
     */
    fun hasPixKey(): Boolean = !pixKey.isNullOrBlank()

    /**
     * Verifica se o usuario e o dono do grupo.
     */
    fun isOwner(userId: String): Boolean = ownerId == userId

    /**
     * Verifica se o grupo tem codigo de convite ativo.
     */
    fun hasInviteCode(): Boolean = !inviteCode.isNullOrBlank()

    companion object {
        /** Colecao Firestore */
        const val COLLECTION = "groups"

        /** Subcolecao de membros */
        const val MEMBERS_SUBCOLLECTION = "members"

        // Limites de validacao
        const val MIN_NAME_LENGTH = 3
        const val MAX_NAME_LENGTH = 50
        const val MAX_DESCRIPTION_LENGTH = 200
        const val DEFAULT_MAX_PLAYERS = 14
        const val MIN_MAX_PLAYERS = 2
        const val MAX_MAX_PLAYERS = 50
        const val MAX_PRICE = 500.0
    }
}

/**
 * Membro de um grupo.
 */
@Serializable
data class GroupMember(
    val id: String = "",
    @SerialName("group_id") val groupId: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("user_name") val userName: String = "",
    @SerialName("user_photo") val userPhoto: String? = null,
    val role: String = GroupMemberRole.MEMBER.name,
    val nickname: String? = null,
    @SerialName("joined_at") val joinedAt: Long? = null,
    @SerialName("games_played") val gamesPlayed: Int = 0,
    val goals: Int = 0,
    val assists: Int = 0
) {
    fun getRoleEnum(): GroupMemberRole = try {
        GroupMemberRole.valueOf(role)
    } catch (e: Exception) {
        GroupMemberRole.MEMBER
    }

    fun getDisplayName(): String = nickname?.takeIf { it.isNotBlank() } ?: userName

    fun isOwner(): Boolean = getRoleEnum() == GroupMemberRole.OWNER
    fun isAdmin(): Boolean = getRoleEnum() == GroupMemberRole.ADMIN || isOwner()
}

/**
 * Relacao usuario-grupo (para queries rapidas).
 */
@Serializable
data class UserGroup(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("group_id") val groupId: String = "",
    @SerialName("group_name") val groupName: String = "",
    @SerialName("group_photo") val groupPhoto: String? = null,
    val role: String = GroupMemberRole.MEMBER.name,
    @SerialName("joined_at") val joinedAt: Long? = null,
    @SerialName("member_count") val memberCount: Int = 0,
    @SerialName("group_status") val groupStatus: String = "ACTIVE"
) {
    fun isOwner(): Boolean = role == GroupMemberRole.OWNER.name
    fun isAdmin(): Boolean = GroupGameCreationPolicy.canScheduleGameInGroup(role)
    fun isValidForGame(): Boolean = GroupGameCreationPolicy.canScheduleGameInGroup(role, groupStatus)
}

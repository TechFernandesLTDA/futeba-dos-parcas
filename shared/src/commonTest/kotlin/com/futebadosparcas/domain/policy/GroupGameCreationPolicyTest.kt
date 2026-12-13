package com.futebadosparcas.domain.policy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroupGameCreationPolicyTest {

    @Test
    fun `isGroupActive permite ACTIVE, nulo ou vazio quando nao deletado`() {
        assertTrue(GroupGameCreationPolicy.isGroupActive("ACTIVE"))
        assertTrue(GroupGameCreationPolicy.isGroupActive(" active "))
        assertTrue(GroupGameCreationPolicy.isGroupActive(null))
        assertTrue(GroupGameCreationPolicy.isGroupActive(""))
        assertTrue(GroupGameCreationPolicy.isGroupActive("   "))
    }

    @Test
    fun `isGroupActive bloqueia grupo inativo ou soft deleted`() {
        assertFalse(GroupGameCreationPolicy.isGroupActive("INACTIVE"))
        assertFalse(GroupGameCreationPolicy.isGroupActive("ARCHIVED"))
        assertFalse(GroupGameCreationPolicy.isGroupActive("ACTIVE", hasDeletedAt = true))
        assertFalse(GroupGameCreationPolicy.isGroupActive(null, hasDeletedAt = true))
    }

    @Test
    fun `resolveEffectiveRole promove para OWNER quando liveOwnerId bate com currentUserId`() {
        // Caso real reportado: documento espelho ficou com MEMBER, mas grupo tem owner_id == uid
        val resolved = GroupGameCreationPolicy.resolveEffectiveRole(
            mirrorRole = "MEMBER",
            liveOwnerId = "user-123",
            currentUserId = "user-123"
        )
        assertEquals("OWNER", resolved)
    }

    @Test
    fun `resolveEffectiveRole preserva role normalizado ou faz fallback para MEMBER`() {
        assertEquals(
            "ADMIN",
            GroupGameCreationPolicy.resolveEffectiveRole(
                mirrorRole = " admin ",
                liveOwnerId = "other-owner",
                currentUserId = "user-123"
            )
        )
        assertEquals(
            "MEMBER",
            GroupGameCreationPolicy.resolveEffectiveRole(
                mirrorRole = " ",
                liveOwnerId = null,
                currentUserId = "user-123"
            )
        )
        assertEquals(
            "MEMBER",
            GroupGameCreationPolicy.resolveEffectiveRole(
                mirrorRole = null,
                liveOwnerId = "",
                currentUserId = "user-123"
            )
        )
    }

    @Test
    fun `canScheduleGameInGroup exige OWNER ou ADMIN em grupo ativo e nao deletado`() {
        assertTrue(GroupGameCreationPolicy.canScheduleGameInGroup("OWNER"))
        assertTrue(GroupGameCreationPolicy.canScheduleGameInGroup(" owner ", " active "))
        assertTrue(GroupGameCreationPolicy.canScheduleGameInGroup("ADMIN", null))

        assertFalse(GroupGameCreationPolicy.canScheduleGameInGroup("MEMBER"))
        assertFalse(GroupGameCreationPolicy.canScheduleGameInGroup(null))
        assertFalse(GroupGameCreationPolicy.canScheduleGameInGroup("OWNER", "INACTIVE"))
        assertFalse(GroupGameCreationPolicy.canScheduleGameInGroup("ADMIN", "ACTIVE", hasDeletedAt = true))
    }
}

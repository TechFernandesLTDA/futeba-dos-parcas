package com.futebadosparcas.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Testes para helpers de parsing seguro de enums (R2) e rotas DeepLinkRoute com Regex pré-compilado.
 */
class EnumAndDeepLinkFallbackTest {

    @Test
    fun `getters de enum em modelos retornam fallback seguro sem lançar excecao`() {
        val game = Game(status = "LEGACY_STATUS", visibility = "UNKNOWN_VIS")
        assertEquals(GameStatus.SCHEDULED, game.getStatusEnum())
        assertEquals(GameVisibility.GROUP_ONLY, game.getVisibilityEnum())

        val confirmation = GameConfirmation(status = "INVALID", paymentStatus = "INVALID")
        assertEquals(ConfirmationStatus.CONFIRMED, confirmation.getStatusEnum())
        assertEquals(PaymentStatus.PENDING, confirmation.getPaymentStatusEnum())

        val member = GroupMember(role = "SUPER_ADMIN")
        assertEquals(GroupMemberRole.MEMBER, member.getRoleEnum())

        val cashbox = CashboxEntry(type = "UNKNOWN", category = "UNKNOWN", status = "UNKNOWN")
        assertEquals(CashboxEntryType.INCOME, cashbox.getTypeEnum())
        assertEquals(CashboxCategory.OTHER, cashbox.getCategoryEnum())
        assertFalse(cashbox.isVoided())
        assertTrue(cashbox.copy(status = CashboxAppStatus.VOIDED.name).isVoided())

        val event = GameEvent(eventType = "UNKNOWN_EVENT")
        assertEquals(GameEventType.GOAL, event.getEventTypeEnum())

        val field = Field(type = "futsal")
        assertEquals(FieldType.FUTSAL, field.getTypeEnum())
        assertEquals(FieldType.SOCIETY, Field(type = "UNKNOWN_FIELD").getTypeEnum())
    }

    @Test
    fun `DeepLinkRoute parse resolve todas as rotas parametrizadas e estaticas`() {
        val invite = DeepLinkRoute.parse("https://futeba.app/game/g1/join?token=abc")
        assertIs<DeepLinkRoute.GameInvite>(invite)
        assertEquals("g1", invite.gameId)
        assertEquals("abc", invite.inviteToken)

        val live = DeepLinkRoute.parse("futeba://game/g2/live")
        assertIs<DeepLinkRoute.LiveGame>(live)
        assertEquals("g2", live.gameId)

        val detail = DeepLinkRoute.parse("https://futebadosparcas.com.br/game/g3/")
        assertIs<DeepLinkRoute.GameDetail>(detail)
        assertEquals("g3", detail.gameId)

        val mvp = DeepLinkRoute.parse("https://futeba.app/share/mvp/g4/p9")
        assertIs<DeepLinkRoute.ShareMvpCard>(mvp)
        assertEquals("g4", mvp.gameId)
        assertEquals("p9", mvp.playerId)

        val groupInvite = DeepLinkRoute.parse("https://futeba.app/group/grp1/join?code=XYZ")
        assertIs<DeepLinkRoute.GroupInvite>(groupInvite)
        assertEquals("grp1", groupInvite.groupId)
        assertEquals("XYZ", groupInvite.inviteCode)

        val codeInvite = DeepLinkRoute.parse("https://futebadosparcas.com.br/invite/CODE123")
        assertIs<DeepLinkRoute.InviteByCode>(codeInvite)
        assertEquals("CODE123", codeInvite.inviteCode)

        val groupRanking = DeepLinkRoute.parse("https://futeba.app/group/grp2/ranking")
        assertIs<DeepLinkRoute.GroupRanking>(groupRanking)
        assertEquals("grp2", groupRanking.groupId)

        assertEquals(DeepLinkRoute.Ranking, DeepLinkRoute.parse("https://futeba.app/ranking"))
        assertEquals(DeepLinkRoute.MyProfile, DeepLinkRoute.parse("futeba://profile"))
        assertNull(DeepLinkRoute.parse("https://futeba.app/unknown/path"))
    }
}

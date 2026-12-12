package com.futebadosparcas.domain.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GroupWhatsAppBuilderTest {

    @Test
    fun formatBrlFormatsBrazilianCurrencyCorrectly() {
        assertEquals("R$ 0,00", GroupWhatsAppBuilder.formatBrl(0.0))
        assertEquals("R$ 65,50", GroupWhatsAppBuilder.formatBrl(65.5))
        assertEquals("R$ 1.250,00", GroupWhatsAppBuilder.formatBrl(1250.0))
        assertEquals("-R$ 42,10", GroupWhatsAppBuilder.formatBrl(-42.1))
    }

    @Test
    fun buildWhatsAppShareUrlSupportsPhoneAndPicker() {
        val withPhone = GroupWhatsAppBuilder.buildWhatsAppShareUrl("Bora!", "(41) 99988-7766")
        assertEquals("https://wa.me/5541999887766?text=Bora%21", withPhone)

        val picker = GroupWhatsAppBuilder.buildWhatsAppShareUrl("Bora jogar")
        assertEquals("https://wa.me/?text=Bora%20jogar", picker)
    }

    @Test
    fun buildsGameSummonInviteCashboxAndDebtMessages() {
        val summon = GroupWhatsAppBuilder.buildGameSummonMessage(
            groupName = "Pelada de Quarta",
            gameId = "g-1",
            dateLabel = "16/12",
            timeLabel = "20:00",
            locationName = "Arena Central",
            confirmedCount = 11,
            maxPlayers = 14,
            dailyPrice = 25.0
        )
        assertTrue(summon.contains("CHAMADO DA PELADA — Pelada de Quarta"))
        assertTrue(summon.contains("Restam 3 vagas"))
        assertTrue(summon.contains("https://futebadosparcas.com.br/game/g-1"))

        val invite = GroupWhatsAppBuilder.buildGroupInviteMessage(
            groupId = "grp-9",
            groupName = "Os Parças",
            description = "Futebol toda quinta",
            memberCount = 20
        )
        assertTrue(invite.contains("CONVITE PARA A PELADA — Os Parças"))
        assertTrue(invite.contains("20 parças"))
        assertTrue(invite.contains("https://futebadosparcas.com.br/group/grp-9"))

        val cashbox = GroupWhatsAppBuilder.buildCashboxStatementMessage(
            groupId = "grp-9",
            groupName = "Os Parças",
            balance = 320.0,
            totalIncome = 1000.0,
            totalExpense = 680.0
        )
        assertTrue(cashbox.contains("PRESTAÇÃO DE CONTAS — Os Parças"))
        assertTrue(cashbox.contains("+R$ 320,00"))
        assertTrue(cashbox.contains("R$ 1.000,00"))

        val debt = GroupWhatsAppBuilder.buildDebtReminderMessage(
            groupId = "grp-9",
            groupName = "Os Parças",
            memberName = "Lucas Pereira",
            amount = 70.0,
            periodLabel = "dezembro de 2026",
            pixKey = "pix@parcas.com"
        )
        assertTrue(debt.contains("Salve, Lucas!"))
        assertTrue(debt.contains("R$ 70,00"))
        assertTrue(debt.contains("pix@parcas.com"))
    }
}

package com.futebadosparcas.domain.util

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Gerador compartilhado (Android + iOS) de mensagens formatadas e links
 * diretos de WhatsApp para grupos de pelada: chamado do jogo, convite,
 * prestação de contas do caixa, lembrete amigável e última chamada.
 */
object GroupWhatsAppBuilder {

    private const val DEFAULT_APP_ORIGIN = "https://futebadosparcas.com.br"

    fun formatBrl(amount: Double): String {
        val totalCents = (abs(amount) * 100.0).roundToLong()
        val reais = totalCents / 100L
        val cents = (totalCents % 100L).toInt()
        val reaisDigits = reais.toString()
        val grouped = buildString {
            for (i in reaisDigits.indices) {
                if (i > 0 && (reaisDigits.length - i) % 3 == 0) append('.')
                append(reaisDigits[i])
            }
        }
        val centsStr = cents.toString().padStart(2, '0')
        val sign = if (amount < 0.0) "-" else ""
        return "${sign}R$ $grouped,$centsStr"
    }

    fun percentEncodeUtf8(input: String): String {
        val bytes = input.encodeToByteArray()
        val hex = "0123456789ABCDEF"
        return buildString(bytes.size * 2) {
            for (b in bytes) {
                val value = b.toInt() and 0xFF
                val isUnreserved = (value in 'A'.code..'Z'.code) ||
                    (value in 'a'.code..'z'.code) ||
                    (value in '0'.code..'9'.code) ||
                    value == '-'.code ||
                    value == '_'.code ||
                    value == '.'.code ||
                    value == '~'.code
                if (isUnreserved) {
                    append(value.toChar())
                } else {
                    append('%')
                    append(hex[(value ushr 4) and 0x0F])
                    append(hex[value and 0x0F])
                }
            }
        }
    }

    fun buildWhatsAppShareUrl(message: String, rawPhone: String? = null): String {
        val digits = LocationCompletenessCalculator.formatBrazilianWhatsAppDigits(rawPhone)
        val encoded = percentEncodeUtf8(message.trim())
        return if (digits != null) {
            "https://wa.me/$digits?text=$encoded"
        } else {
            "https://wa.me/?text=$encoded"
        }
    }

    fun buildGameSummonMessage(
        groupName: String,
        gameId: String? = null,
        dateLabel: String? = null,
        timeLabel: String? = null,
        locationName: String? = null,
        confirmedCount: Int = 0,
        maxPlayers: Int = 0,
        dailyPrice: Double? = null,
        appOrigin: String = DEFAULT_APP_ORIGIN
    ): String {
        val origin = appOrigin.trimEnd('/')
        val lines = mutableListOf(
            "⚽ *CHAMADO DA PELADA — $groupName*",
            ""
        )
        val whenParts = listOfNotNull(
            dateLabel?.trim()?.takeIf { it.isNotEmpty() },
            timeLabel?.trim()?.takeIf { it.isNotEmpty() }
        )
        if (whenParts.isNotEmpty()) {
            lines += "📅 *Quando:* ${whenParts.joinToString(" às ")}"
        }
        locationName?.trim()?.takeIf { it.isNotEmpty() }?.let {
            lines += "📍 *Quadra:* $it"
        }
        if (dailyPrice != null && dailyPrice > 0.0) {
            lines += "💵 *Valor:* ${formatBrl(dailyPrice)} por jogador"
        }
        if (maxPlayers > 0) {
            val safeConfirmed = confirmedCount.coerceAtLeast(0)
            val spotsLeft = (maxPlayers - safeConfirmed).coerceAtLeast(0)
            lines += "👥 *Confirmados:* $safeConfirmed/$maxPlayers"
            lines += if (spotsLeft > 0) {
                val unit = if (spotsLeft == 1) "vaga" else "vagas"
                "🔥 *Restam $spotsLeft $unit!*"
            } else {
                "✅ *Lista principal completa — lista de espera aberta!*"
            }
        } else if (confirmedCount > 0) {
            lines += "👥 *Confirmados:* $confirmedCount"
        }
        lines += ""
        lines += if (!gameId.isNullOrBlank()) {
            "👉 Confirme sua presença aqui: $origin/game/$gameId"
        } else {
            "👉 Confirme sua presença no Futeba dos Parças!"
        }
        return lines.joinToString("\n")
    }

    fun buildGroupInviteMessage(
        groupId: String,
        groupName: String,
        description: String? = null,
        memberCount: Int = 0,
        appOrigin: String = DEFAULT_APP_ORIGIN
    ): String {
        val origin = appOrigin.trimEnd('/')
        val lines = mutableListOf(
            "🏟️ *CONVITE PARA A PELADA — $groupName*",
            "",
            "Bora jogar bola com a gente no *Futeba dos Parças*!"
        )
        description?.trim()?.takeIf { it.isNotEmpty() }?.let {
            lines += "📝 $it"
        }
        if (memberCount > 0) {
            lines += "👥 Já somos $memberCount parças no grupo."
        }
        lines += ""
        lines += "👉 Entre no grupo: $origin/group/$groupId"
        return lines.joinToString("\n")
    }

    fun buildCashboxStatementMessage(
        groupId: String,
        groupName: String,
        balance: Double,
        totalIncome: Double,
        totalExpense: Double,
        appOrigin: String = DEFAULT_APP_ORIGIN
    ): String {
        val origin = appOrigin.trimEnd('/')
        val prefix = if (balance >= 0.0) "+" else ""
        return listOf(
            "💰 *PRESTAÇÃO DE CONTAS — $groupName*",
            "",
            "🏦 *Saldo atual:* $prefix${formatBrl(balance)}",
            "📈 *Entradas:* ${formatBrl(totalIncome)}",
            "📉 *Saídas:* ${formatBrl(totalExpense)}",
            "",
            "📊 Extrato transparente no app: $origin/group/$groupId/cashbox"
        ).joinToString("\n")
    }

    fun buildDebtReminderMessage(
        groupId: String,
        groupName: String,
        memberName: String,
        amount: Double,
        periodLabel: String,
        pixKey: String? = null,
        appOrigin: String = DEFAULT_APP_ORIGIN
    ): String {
        val origin = appOrigin.trimEnd('/')
        val firstName = memberName.trim().split(Regex("\\s+")).firstOrNull().orEmpty().ifEmpty { memberName }
        val lines = mutableListOf(
            "Salve, $firstName! ⚽",
            "",
            "Lembrete amigável da mensalidade de *$periodLabel* do grupo *$groupName*:",
            "💰 *Valor em aberto:* ${formatBrl(amount)}"
        )
        pixKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
            lines += "📲 *Chave Pix:* $it"
        }
        lines += ""
        lines += "Assim que fizer o Pix, manda o comprovante que já damos baixa no caixa! Valeu demais 🤝"
        lines += "📊 Acompanhe o caixa: $origin/group/$groupId/cashbox"
        return lines.joinToString("\n")
    }
}

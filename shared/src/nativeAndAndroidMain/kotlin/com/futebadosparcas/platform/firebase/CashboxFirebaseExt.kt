package com.futebadosparcas.platform.firebase

import com.futebadosparcas.domain.model.*
import com.futebadosparcas.platform.logging.PlatformLogger
import dev.gitlive.firebase.firestore.DocumentSnapshot

/**
 * Extensão para converter DocumentSnapshot para CashboxEntry.
 *
 * NOTA: Os campos de data no Firestore podem ser Timestamp ou Long (millis),
 * dependendo de como foram salvos. Esta função trata ambos os casos.
 *
 * BUGFIX_CASHBOX_SERIALIZABLE (#1615): campos Instant migrados para Long (epoch ms)
 * para compatibilidade com kotlinx.serialization sem dependências extras.
 */
internal fun DocumentSnapshot.toCashboxEntryOrNull(): CashboxEntry? {
    if (!exists) return null

    return try {
        // Fase 1 (compat read) BUGFIX_CASHBOX_DOUBLE_AND_TIMESTAMP:
        // Aceita amount_cents (Long, novo) OU amount (Double, legacy).
        // Quando ambos presentes, prefere amount_cents (autoritativo).
        val amountCents = safeLong("amount_cents")
        val amount = amountCents?.let { it / 100.0 }
            ?: safeDouble("amount")
            ?: 0.0
        CashboxEntry(
            id = id,
            type = tryGet<String>("type") ?: CashboxEntryType.INCOME.name,
            category = tryGet<String>("category") ?: CashboxCategory.OTHER.name,
            customCategory = tryGet<String>("custom_category"),
            amount = amount,
            description = tryGet<String>("description") ?: "",
            createdById = tryGet<String>("created_by_id") ?: "",
            createdByName = tryGet<String>("created_by_name") ?: "",
            referenceDate = safeEpochMillis("reference_date")
                ?: kotlinx.datetime.Clock.System.now().toEpochMilliseconds(),
            createdAt = safeEpochMillis("created_at"),
            playerId = tryGet<String>("player_id"),
            playerName = tryGet<String>("player_name"),
            gameId = tryGet<String>("game_id"),
            receiptUrl = tryGet<String>("receipt_url"),
            status = tryGet<String>("status") ?: CashboxAppStatus.ACTIVE.name,
            voidedAt = safeEpochMillis("voided_at"),
            voidedBy = tryGet<String>("voided_by")
        )
    } catch (e: Exception) {
        PlatformLogger.e("CashboxFirebaseExt", "Erro ao converter documento de caixa", e)
        null
    }
}

/**
 * Extensão para converter DocumentSnapshot para CashboxSummary.
 */
internal fun DocumentSnapshot.toCashboxSummaryOrNull(): CashboxSummary? {
    if (!exists) return null

    return try {
        CashboxSummary(
            balance = safeDouble("balance") ?: 0.0,
            totalIncome = safeDouble("total_income") ?: 0.0,
            totalExpense = safeDouble("total_expense") ?: 0.0,
            lastEntryAt = safeEpochMillis("last_entry_at"),
            entryCount = safeInt("entry_count") ?: 0
        )
    } catch (e: Exception) {
        PlatformLogger.e("CashboxFirebaseExt", "Erro ao converter summary do caixa", e)
        null
    }
}

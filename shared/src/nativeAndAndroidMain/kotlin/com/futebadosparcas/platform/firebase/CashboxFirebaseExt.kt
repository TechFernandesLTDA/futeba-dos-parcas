package com.futebadosparcas.platform.firebase

import com.futebadosparcas.domain.model.*
import com.futebadosparcas.platform.logging.PlatformLogger
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.Timestamp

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
        val amountCents = tryGet<Long>("amount_cents")
        val amount = amountCents?.let { it / 100.0 }
            ?: tryGet<Double>("amount")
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
            referenceDate = getDateFieldAsEpochMs("reference_date")
                ?: kotlinx.datetime.Clock.System.now().toEpochMilliseconds(),
            createdAt = getDateFieldAsEpochMs("created_at"),
            playerId = tryGet<String>("player_id"),
            playerName = tryGet<String>("player_name"),
            gameId = tryGet<String>("game_id"),
            receiptUrl = tryGet<String>("receipt_url"),
            status = tryGet<String>("status") ?: CashboxAppStatus.ACTIVE.name,
            voidedAt = getDateFieldAsEpochMs("voided_at"),
            voidedBy = tryGet<String>("voided_by")
        )
    } catch (e: Exception) {
        PlatformLogger.e("CashboxFirebaseExt", "Erro ao converter documento de caixa", e)
        null
    }
}

/**
 * Converte campo de data do Firestore para Long (epoch ms).
 * Suporta Timestamp (preferido), Long (millis), String ISO-8601 ou String numérica legacy.
 *
 * Fase 1 BUGFIX_CASHBOX_DOUBLE_AND_TIMESTAMP: aceita Instant.toString() legacy.
 */
private fun DocumentSnapshot.getDateFieldAsEpochMs(field: String): Long? {
    return try {
        val value = getScalar(field)
        when (value) {
            is Timestamp -> value.seconds * 1000L + value.nanoseconds / 1_000_000L
            is Number -> value.toLong()
            is String -> {
                // String pode ser: 1) millis numérico, 2) ISO-8601 (Instant.toString())
                value.toLongOrNull()
                    ?: runCatching {
                        kotlinx.datetime.Instant.parse(value).toEpochMilliseconds()
                    }.getOrNull()
            }
            else -> null
        }
    } catch (e: Exception) {
        // Log silencioso, retorna null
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
            balance = tryGet<Double>("balance") ?: 0.0,
            totalIncome = tryGet<Double>("total_income") ?: 0.0,
            totalExpense = tryGet<Double>("total_expense") ?: 0.0,
            lastEntryAt = getDateFieldAsEpochMs("last_entry_at"),
            entryCount = tryGet<Long>("entry_count")?.toInt() ?: 0
        )
    } catch (e: Exception) {
        PlatformLogger.e("CashboxFirebaseExt", "Erro ao converter summary do caixa", e)
        null
    }
}

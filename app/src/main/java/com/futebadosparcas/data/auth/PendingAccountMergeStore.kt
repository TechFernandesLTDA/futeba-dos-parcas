package com.futebadosparcas.data.auth

import android.content.SharedPreferences

/**
 * Representa uma solicitação pendente de unificação de contas (`requestAccountMerge`)
 * aguardando conclusão no passo de CPF (`completeAccountMerge`).
 */
data class PendingAccountMerge(
    val requestId: String,
    val status: String,
    val cpfRelation: String = "",
    val createdAtMs: Long
) {
    val isReady: Boolean
        get() = status.equals(STATUS_READY, ignoreCase = true)

    val isPendingCpf: Boolean
        get() = status.equals(STATUS_PENDING_CPF, ignoreCase = true)

    companion object {
        const val STATUS_READY = "ready"
        const val STATUS_PENDING_CPF = "pending_cpf"
    }
}

/**
 * Armazenamento leve com TTL de 15 minutos para estado pendente de mesclagem de contas.
 * Mantém estado em memória e opcionalmente espelha em [SharedPreferences] para sobreviver
 * à recriação de processo durante o onboarding.
 */
class PendingAccountMergeStore(
    private val sharedPreferences: SharedPreferences? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = DEFAULT_TTL_MS
) {

    @Volatile
    private var inMemoryEntry: PendingAccountMerge? = null

    private val lock = Any()

    fun save(
        requestId: String,
        status: String,
        cpfRelation: String = ""
    ) {
        val trimmedId = requestId.trim()
        if (trimmedId.isEmpty()) return
        val normalizedStatus = status.trim().ifEmpty { PendingAccountMerge.STATUS_PENDING_CPF }
        val now = clockMs()
        val entry = PendingAccountMerge(
            requestId = trimmedId,
            status = normalizedStatus,
            cpfRelation = cpfRelation.trim(),
            createdAtMs = now
        )
        synchronized(lock) {
            inMemoryEntry = entry
            sharedPreferences?.edit()
                ?.putString(KEY_REQUEST_ID, entry.requestId)
                ?.putString(KEY_STATUS, entry.status)
                ?.putString(KEY_CPF_RELATION, entry.cpfRelation)
                ?.putLong(KEY_CREATED_AT_MS, entry.createdAtMs)
                ?.apply()
        }
    }

    fun getActive(): PendingAccountMerge? {
        synchronized(lock) {
            val candidate = inMemoryEntry ?: loadFromPrefsLocked()
            if (candidate == null) return null
            val ageMs = clockMs() - candidate.createdAtMs
            if (ageMs < 0L || ageMs > ttlMs) {
                clearLocked()
                return null
            }
            inMemoryEntry = candidate
            return candidate
        }
    }

    fun clear() {
        synchronized(lock) {
            clearLocked()
        }
    }

    private fun loadFromPrefsLocked(): PendingAccountMerge? {
        val prefs = sharedPreferences ?: return null
        val requestId = prefs.getString(KEY_REQUEST_ID, null)?.trim().orEmpty()
        if (requestId.isEmpty()) return null
        val status = prefs.getString(KEY_STATUS, PendingAccountMerge.STATUS_PENDING_CPF)
            ?.trim()
            .orEmpty()
            .ifEmpty { PendingAccountMerge.STATUS_PENDING_CPF }
        val cpfRelation = prefs.getString(KEY_CPF_RELATION, "")?.trim().orEmpty()
        val createdAtMs = prefs.getLong(KEY_CREATED_AT_MS, 0L)
        if (createdAtMs <= 0L) return null
        return PendingAccountMerge(
            requestId = requestId,
            status = status,
            cpfRelation = cpfRelation,
            createdAtMs = createdAtMs
        )
    }

    private fun clearLocked() {
        inMemoryEntry = null
        sharedPreferences?.edit()
            ?.remove(KEY_REQUEST_ID)
            ?.remove(KEY_STATUS)
            ?.remove(KEY_CPF_RELATION)
            ?.remove(KEY_CREATED_AT_MS)
            ?.apply()
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 15L * 60L * 1_000L
        const val PREFS_NAME: String = "pending_account_merge_prefs"
        private const val KEY_REQUEST_ID = "request_id"
        private const val KEY_STATUS = "status"
        private const val KEY_CPF_RELATION = "cpf_relation"
        private const val KEY_CREATED_AT_MS = "created_at_ms"

        val Default: PendingAccountMergeStore = PendingAccountMergeStore()
    }
}

package com.futebadosparcas.domain.util

import kotlinx.coroutines.CancellationException

/**
 * Executa [block] e encapsula falhas em [Result], propagando [CancellationException]
 * para preservar o cancelamento estruturado de corrotinas.
 */
inline fun <T> suspendRunCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

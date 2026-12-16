package com.futebadosparcas.domain.util

/** Limite máximo de itens suportado pelo operador `whereIn` / `inArray` no Firestore. */
const val FIRESTORE_WHERE_IN_LIMIT = 10

/** Limite seguro de operações por `WriteBatch` no Firestore (abaixo do teto de 500). */
const val FIRESTORE_BATCH_SAFE_LIMIT = 450

/** Fatia uma lista de operações em lotes seguros (< 500) para `WriteBatch`. */
fun <T> chunkBatchOperations(
    operations: List<T>,
    chunkSize: Int = FIRESTORE_BATCH_SAFE_LIMIT
): List<List<T>> {
    require(chunkSize in 1..499) {
        "chunkSize deve estar entre 1 e 499, recebido: $chunkSize"
    }
    return if (operations.isEmpty()) emptyList() else operations.chunked(chunkSize)
}

/** Deduplica, remove strings em branco e fatia IDs em lotes seguros para queries `whereIn`. */
fun chunkDistinctIds(
    ids: Iterable<String>,
    chunkSize: Int = FIRESTORE_WHERE_IN_LIMIT
): List<List<String>> {
    require(chunkSize in 1..FIRESTORE_WHERE_IN_LIMIT) {
        "chunkSize deve estar entre 1 e $FIRESTORE_WHERE_IN_LIMIT, recebido: $chunkSize"
    }
    return ids.asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()
        .chunked(chunkSize)
}

package com.futebadosparcas.domain.util

/** Limite máximo de itens suportado pelo operador `whereIn` / `inArray` no Firestore. */
const val FIRESTORE_WHERE_IN_LIMIT = 10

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

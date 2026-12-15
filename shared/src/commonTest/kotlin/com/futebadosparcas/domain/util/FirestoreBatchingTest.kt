package com.futebadosparcas.domain.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FirestoreBatchingTest {

    @Test
    fun `chunkDistinctIds remove duplicados, vazios e limita blocos a 10 itens`() {
        assertTrue(chunkDistinctIds(emptyList()).isEmpty())
        assertTrue(chunkDistinctIds(listOf("", "   ", "\t")).isEmpty())

        val input = (1..25).flatMap { listOf("  id-$it ", "id-$it") }
        val chunks = chunkDistinctIds(input)

        assertEquals(3, chunks.size)
        assertEquals(10, chunks[0].size)
        assertEquals(10, chunks[1].size)
        assertEquals(5, chunks[2].size)
        assertEquals("id-1", chunks[0].first())
        assertEquals("id-25", chunks[2].last())
        assertTrue(chunks.all { it.size <= FIRESTORE_WHERE_IN_LIMIT })
    }
}

package com.futebadosparcas.domain.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    @Test
    fun `chunkBatchOperations respeita limite seguro abaixo de 500 ops`() {
        assertEquals(450, FIRESTORE_BATCH_SAFE_LIMIT)
        assertTrue(chunkBatchOperations(emptyList<String>()).isEmpty())

        val ops = (1..950).toList()
        val batches = chunkBatchOperations(ops)

        assertEquals(3, batches.size)
        assertEquals(450, batches[0].size)
        assertEquals(450, batches[1].size)
        assertEquals(50, batches[2].size)
        assertTrue(batches.all { it.size < 500 })

        assertFailsWith<IllegalArgumentException> {
            chunkBatchOperations(ops, chunkSize = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            chunkBatchOperations(ops, chunkSize = 500)
        }
    }
}

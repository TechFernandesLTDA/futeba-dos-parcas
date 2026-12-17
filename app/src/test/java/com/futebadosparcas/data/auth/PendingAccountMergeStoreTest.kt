package com.futebadosparcas.data.auth

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PendingAccountMergeStoreTest {

    private fun createInMemorySharedPreferences(): SharedPreferences {
        val backing = mutableMapOf<String, Any?>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        val prefs = mockk<SharedPreferences>(relaxed = true)

        every { prefs.edit() } returns editor
        every { editor.putString(any(), any()) } answers {
            backing[firstArg()] = secondArg<String?>()
            editor
        }
        every { editor.putLong(any(), any()) } answers {
            backing[firstArg()] = secondArg<Long>()
            editor
        }
        every { editor.remove(any()) } answers {
            backing.remove(firstArg())
            editor
        }
        every { editor.apply() } returns Unit

        every { prefs.getString(any(), any()) } answers {
            (backing[firstArg()] as? String) ?: secondArg()
        }
        every { prefs.getLong(any(), any()) } answers {
            (backing[firstArg()] as? Long) ?: secondArg()
        }
        return prefs
    }

    @Test
    fun `save e getActive retornam merge ativo dentro do TTL de 15 minutos`() {
        var nowMs = 1_000_000L
        val prefs = createInMemorySharedPreferences()
        val store = PendingAccountMergeStore(
            sharedPreferences = prefs,
            clockMs = { nowMs }
        )

        store.save(
            requestId = "req-abc-123",
            status = "ready",
            cpfRelation = "matched"
        )

        nowMs += 14 * 60 * 1_000L
        val active = store.getActive()
        assertNotNull(active)
        assertEquals("req-abc-123", active?.requestId)
        assertEquals("ready", active?.status)
        assertEquals("matched", active?.cpfRelation)
        assertTrue(active?.isReady == true)
    }

    @Test
    fun `getActive expira e limpa estado apos 15 minutos`() {
        var nowMs = 1_000_000L
        val prefs = createInMemorySharedPreferences()
        val store = PendingAccountMergeStore(
            sharedPreferences = prefs,
            clockMs = { nowMs }
        )

        store.save(requestId = "req-exp", status = "pending_cpf", cpfRelation = "missing_target")
        nowMs += PendingAccountMergeStore.DEFAULT_TTL_MS + 1L

        assertNull(store.getActive())
        // Mesmo recriando outra instância sobre o mesmo SharedPreferences, deve estar limpo
        val reloaded = PendingAccountMergeStore(sharedPreferences = prefs, clockMs = { nowMs })
        assertNull(reloaded.getActive())
    }

    @Test
    fun `nova instancia recupera merge persistido no SharedPreferences`() {
        val nowMs = 2_000_000L
        val prefs = createInMemorySharedPreferences()
        val writer = PendingAccountMergeStore(sharedPreferences = prefs, clockMs = { nowMs })
        writer.save(requestId = "req-persisted", status = "pending_cpf", cpfRelation = "missing_both")

        val reader = PendingAccountMergeStore(sharedPreferences = prefs, clockMs = { nowMs + 5_000L })
        val active = reader.getActive()
        assertNotNull(active)
        assertEquals("req-persisted", active?.requestId)
        assertTrue(active?.isPendingCpf == true)

        reader.clear()
        assertNull(reader.getActive())
    }
}

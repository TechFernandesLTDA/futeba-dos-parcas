package com.futebadosparcas.domain.util

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FirestoreErrorMapperTest {

    @Test
    fun `traduz PERMISSION_DENIED com e sem contexto`() {
        val withContext = FirestoreErrorMapper.toUserMessage(
            "PERMISSION_DENIED: Missing or insufficient permissions.",
            "criar o jogo"
        )
        assertTrue(withContext.contains("Sem permissão para criar o jogo"))
        assertTrue(withContext.contains("telefone e CPF"))
        assertFalse(withContext.contains("PERMISSION_DENIED"))

        val withoutContext = FirestoreErrorMapper.toUserMessage("Missing or insufficient permissions")
        assertTrue(withoutContext.contains("Você não tem permissão"))
    }

    @Test
    fun `traduz UNAVAILABLE, UNAUTHENTICATED, NOT_FOUND e RESOURCE_EXHAUSTED`() {
        assertTrue(
            FirestoreErrorMapper.toUserMessage("UNAVAILABLE: Unable to resolve host")
                .contains("Sem conexão estável")
        )
        assertTrue(
            FirestoreErrorMapper.toUserMessage("UNAUTHENTICATED")
                .contains("sessão expirou")
        )
        assertTrue(
            FirestoreErrorMapper.toUserMessage("NOT_FOUND", "carregar grupo")
                .contains("carregar grupo")
        )
        assertTrue(
            FirestoreErrorMapper.toUserMessage("RESOURCE_EXHAUSTED")
                .contains("Muitas tentativas")
        )
    }

    @Test
    fun `preserva mensagens amigaveis ja tratadas e esconde jargao tecnico desconhecido`() {
        val friendly = FirestoreErrorMapper.toUserMessage("Selecione um local")
        assertTrue(friendly == "Selecione um local")

        val sanitized = FirestoreErrorMapper.toUserMessage(
            "com.google.firebase.firestore.FirebaseFirestoreException: INTERNAL",
            "salvar alterações"
        )
        assertTrue(sanitized.contains("Não foi possível salvar alterações"))
        assertFalse(sanitized.contains("FirebaseFirestoreException"))
    }
}

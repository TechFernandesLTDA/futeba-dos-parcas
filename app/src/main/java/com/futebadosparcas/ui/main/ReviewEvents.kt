package com.futebadosparcas.ui.main

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Eventos de momentos de sucesso pós-jogo no Android para disparar a avaliação nativa da loja
 * ([com.futebadosparcas.domain.review.ReviewPromptCoordinator]), sem acoplar telas à Activity.
 */
object ReviewEvents {
    data class SuccessMoment(val eventId: String, val positiveMoment: Boolean = true)

    private val _events = MutableSharedFlow<SuccessMoment>(extraBufferCapacity = 8)
    val events: SharedFlow<SuccessMoment> = _events.asSharedFlow()

    fun emitSuccessMoment(eventId: String, positiveMoment: Boolean = true) {
        val cleanId = eventId.trim()
        if (cleanId.isNotEmpty()) {
            _events.tryEmit(SuccessMoment(eventId = cleanId, positiveMoment = positiveMoment))
        }
    }
}

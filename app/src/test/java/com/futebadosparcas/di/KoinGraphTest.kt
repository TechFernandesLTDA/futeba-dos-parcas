package com.futebadosparcas.di

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.di.koin.allKoinModules
import com.futebadosparcas.domain.gamification.BadgeAwarder
import com.futebadosparcas.domain.ranking.PostGameEventEmitter
import com.futebadosparcas.domain.usecase.user.UpdateProfileUseCase
import com.futebadosparcas.ui.games.GameDetailViewModel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.annotation.KoinInternalApi
import org.koin.core.context.stopKoin
import org.koin.dsl.koinApplication

/**
 * Garante que tudo que o app Android injeta logo depois do login (MainActivityCompose)
 * tem definicao em algum modulo carregado por [allKoinModules]. Sem isso o app fecha com
 * NoDefinitionFoundException na primeira tela.
 */
class KoinGraphTest {

    @AfterEach
    fun tearDown() {
        stopKoin()
    }

    @OptIn(KoinInternalApi::class)
    @Test
    fun `tipos injetados na MainActivityCompose tem definicao nos modulos carregados`() {
        val app = koinApplication { modules(allKoinModules) }
        val definidos = app.koin.instanceRegistry.instances.values
            .map { it.beanDefinition.primaryType }
            .toSet()

        val exigidos = listOf(
            PostGameEventEmitter::class,
            UpdateProfileUseCase::class,
            BadgeAwarder::class,
            GameRepository::class,
        )
        val faltando = exigidos.filter { it !in definidos }.map { it.simpleName }
        assertTrue(faltando.isEmpty(), "Sem definicao no Koin: $faltando")
    }

    /** Abrir o detalhe do jogo resolve [GameDetailViewModel] por koinViewModel(): todo parametro precisa de definicao. */
    @OptIn(KoinInternalApi::class)
    @Test
    fun `GameDetailViewModel tem todos os parametros do construtor definidos no Koin`() {
        val app = koinApplication { modules(allKoinModules) }
        val definidos = app.koin.instanceRegistry.instances.values
            .flatMap { listOf(it.beanDefinition.primaryType) + it.beanDefinition.secondaryTypes }
            .toSet()

        val faltando = GameDetailViewModel::class.constructors.first().parameters
            .map { it.type.classifier }
            .filter { it !in definidos }
        assertTrue(faltando.isEmpty(), "Sem definicao no Koin para: $faltando")
    }

    /**
     * Garante que TODOS os ViewModels registrados em [allKoinModules] tem seus parametros
     * obrigatorios de construtor cobertos por alguma definicao no Koin (evita regressao
     * como o crash fatal de LocationDetailViewModel por ausencia de FieldPhotoDataSource).
     */
    @OptIn(KoinInternalApi::class)
    @Test
    fun `todos os ViewModels registrados no Koin tem dependencias definidas`() {
        val app = koinApplication { modules(allKoinModules) }
        val instancias = app.koin.instanceRegistry.instances.values
        val definidos = instancias
            .flatMap { listOf(it.beanDefinition.primaryType) + it.beanDefinition.secondaryTypes }
            .toSet()

        val ignorados = setOf(
            Application::class,
            Context::class,
            SavedStateHandle::class,
            String::class,
            Boolean::class,
            Int::class,
            Long::class
        )

        val viewModels = instancias
            .map { it.beanDefinition.primaryType }
            .filter { ViewModel::class.java.isAssignableFrom(it.java) }
            .distinct()

        val problemas = mutableListOf<String>()
        for (vmClass in viewModels) {
            val constructor = vmClass.constructors.firstOrNull() ?: continue
            val faltando = constructor.parameters
                .filter { !it.isOptional }
                .mapNotNull { it.type.classifier }
                .filter { it !in ignorados && it !in definidos }
            if (faltando.isNotEmpty()) {
                problemas += "${vmClass.simpleName}: $faltando"
            }
        }

        assertTrue(
            problemas.isEmpty(),
            "ViewModels com dependencias sem definicao no Koin:\n${problemas.joinToString("\n")}"
        )
    }
}

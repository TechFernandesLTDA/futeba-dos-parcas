package com.futebadosparcas.domain.ranking

import com.futebadosparcas.domain.gamification.MilestoneChecker
import com.futebadosparcas.domain.model.LeagueDivision
import com.futebadosparcas.domain.model.LevelTable
import com.futebadosparcas.domain.model.PlayerRankingItem
import com.futebadosparcas.domain.model.RankingCategory
import com.futebadosparcas.domain.model.RankingPeriod
import com.futebadosparcas.domain.model.Statistics
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Testes de contrato para endurecimento do motor de XP e rankings em shared/.
 */
class XpHardeningContractTest {

    private fun <T> runImmediate(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { outcome ->
            result = outcome
        })
        return result!!.getOrThrow()
    }

    @Test
    fun levelTable_binarySearchAndMaxLevelProgressStayBounded() {
        assertEquals(0, LevelTable.getLevelForXp(-100L))
        assertEquals(0, LevelTable.getLevelForXp(0L))
        assertEquals(0, LevelTable.getLevelForXp(99L))
        assertEquals(1, LevelTable.getLevelForXp(100L))
        assertEquals(20, LevelTable.getLevelForXp(528500L))
        assertEquals(20, LevelTable.getLevelForXp(1_500_000L))

        val (progress, needed) = LevelTable.getXpProgress(528500L)
        assertEquals(1L, progress)
        assertEquals(1L, needed)
        assertEquals(100, LevelTable.getProgressPercent(528500L))
    }

    @Test
    fun leagueDivision_thresholdsMatchBackendContract() {
        assertEquals(0.0, LeagueDivision.getPreviousDivisionThreshold(LeagueDivision.BRONZE))
        assertEquals(30.0, LeagueDivision.getPreviousDivisionThreshold(LeagueDivision.PRATA))
        assertEquals(50.0, LeagueDivision.getPreviousDivisionThreshold(LeagueDivision.OURO))
        assertEquals(70.0, LeagueDivision.getPreviousDivisionThreshold(LeagueDivision.DIAMANTE))

        assertEquals(LeagueDivision.BRONZE, LeagueDivision.fromRating(29.99))
        assertEquals(LeagueDivision.PRATA, LeagueDivision.fromRating(30.0))
        assertEquals(LeagueDivision.OURO, LeagueDivision.fromRating(50.0))
        assertEquals(LeagueDivision.DIAMANTE, LeagueDivision.fromRating(70.0))
    }

    @Test
    fun milestoneChecker_lookupAndNewUnlocksAreConsistent() {
        val firstGoal = MilestoneChecker.getMilestoneById("first_goal")
        assertNotNull(firstGoal)
        assertEquals("first_goal", firstGoal.id)
        assertNull(MilestoneChecker.getMilestoneById("non_existent_milestone"))

        val stats = Statistics(totalGoals = 12, totalGames = 5)
        val newUnlocks = MilestoneChecker.getNewUnlocks(
            statistics = stats,
            achievedMilestones = listOf("first_goal")
        )
        assertTrue(newUnlocks.none { it.id == "first_goal" })
        assertTrue(newUnlocks.any { it.id == "goals_10" })
    }

    @Test
    fun rankingPagingManager_allTimeKeyInvalidationAndItemLruEviction() = runImmediate {
        val manager = RankingPagingManager(pageSize = 80)
        var fetchCount = 0

        val makePage: (Int, Int) -> List<PlayerRankingItem> = { offset, limit ->
            (0 until limit).map { idx ->
                PlayerRankingItem(
                    rank = offset + idx + 1,
                    userId = "user_${offset + idx}",
                    playerName = "Player ${offset + idx}",
                    value = (1000 - offset - idx).toLong()
                )
            }
        }

        // 1. Carregar 4 paginas x 80 itens = 320 > MAX_CACHE_SIZE (200) -> deve evictar LRU
        for (page in 0..3) {
            val res = manager.loadPage(RankingCategory.XP, RankingPeriod.ALL_TIME, page) { offset, limit ->
                fetchCount++
                Result.success(makePage(offset, limit))
            }
            assertTrue(res is RankingPagingManager.PageResult.Success)
        }
        assertEquals(4, fetchCount)

        val statsAfterEviction = manager.getCacheStats()
        assertTrue(
            statsAfterEviction.totalEntries <= 2,
            "Esperava <= 2 paginas em cache (160 itens <= 200), mas encontrou ${statsAfterEviction.totalEntries}"
        )

        // 2. Refresh de ALL_TIME deve invalidar chave com delimitador ':' antes de buscar pagina 0
        val refreshState = manager.refresh(RankingCategory.XP, RankingPeriod.ALL_TIME) { offset, limit ->
            fetchCount++
            Result.success(makePage(offset, limit))
        }
        assertEquals(80, refreshState.items.size)
        assertEquals(5, fetchCount)

        // 3. Invalidacao especifica para ALL_TIME limpa completamente a entrada
        manager.invalidate(RankingCategory.XP, RankingPeriod.ALL_TIME)
        assertEquals(0, manager.getCacheStats().totalEntries)
    }
}

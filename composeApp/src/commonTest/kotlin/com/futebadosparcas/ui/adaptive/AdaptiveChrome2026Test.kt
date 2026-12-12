package com.futebadosparcas.ui.adaptive

import com.futebadosparcas.compose.navigation.AppRoutes
import com.futebadosparcas.ui.theme.DynamicThemeEngine
import com.futebadosparcas.ui.theme.PodiumMedalColors
import com.futebadosparcas.ui.theme.TeamVestPalette
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdaptiveChrome2026Test {

    @Test
    fun resolveAdaptiveNavMode_returnsSideRailForMediumAndExpandedWidths() {
        assertEquals(
            AdaptiveNavMode.SideRail,
            resolveAdaptiveNavMode(maxWidthDp = 600, maxHeightDp = 900, isCupertino = false)
        )
        assertEquals(
            AdaptiveNavMode.SideRail,
            resolveAdaptiveNavMode(maxWidthDp = 840, maxHeightDp = 1100, isCupertino = true)
        )
        assertEquals(
            AdaptiveNavMode.SideRail,
            resolveAdaptiveNavMode(maxWidthDp = 768, maxHeightDp = 1024, isCupertino = true)
        )
    }

    @Test
    fun resolveAdaptiveNavMode_returnsSideRailForCupertinoLowLandscape() {
        // iPhone SE / compacto em paisagem com recorte de safe-area (< 600dp de largura, <= 430dp altura)
        assertEquals(
            AdaptiveNavMode.SideRail,
            resolveAdaptiveNavMode(maxWidthDp = 568, maxHeightDp = 320, isCupertino = true)
        )
        assertEquals(
            AdaptiveNavMode.SideRail,
            resolveAdaptiveNavMode(maxWidthDp = 599, maxHeightDp = 430, isCupertino = true)
        )
        // Android compacto com as mesmas dimensões (< 600dp) mantém BottomBar
        assertEquals(
            AdaptiveNavMode.BottomBar,
            resolveAdaptiveNavMode(maxWidthDp = 568, maxHeightDp = 320, isCupertino = false)
        )
    }

    @Test
    fun resolveAdaptiveNavMode_returnsBottomBarForCompactPortraitAndTallCupertinoLandscape() {
        // iPhone retrato (390x844, 430x932)
        assertEquals(
            AdaptiveNavMode.BottomBar,
            resolveAdaptiveNavMode(maxWidthDp = 390, maxHeightDp = 844, isCupertino = true)
        )
        assertEquals(
            AdaptiveNavMode.BottomBar,
            resolveAdaptiveNavMode(maxWidthDp = 430, maxHeightDp = 932, isCupertino = true)
        )
        // Cupertino largura < 600 e altura > 430 (não é paisagem baixa)
        assertEquals(
            AdaptiveNavMode.BottomBar,
            resolveAdaptiveNavMode(maxWidthDp = 500, maxHeightDp = 431, isCupertino = true)
        )
        // Android retrato compacto
        assertEquals(
            AdaptiveNavMode.BottomBar,
            resolveAdaptiveNavMode(maxWidthDp = 412, maxHeightDp = 915, isCupertino = false)
        )
    }

    @Test
    fun resolveCupertinoSurfaceAlpha_returnsOpaqueWhenReduceTransparencyOrIncreaseContrast() {
        val base = 0.86f
        assertEquals(
            base,
            resolveCupertinoSurfaceAlpha(
                baseAlpha = base,
                reduceTransparency = false,
                increaseContrast = false
            )
        )
        assertEquals(
            1f,
            resolveCupertinoSurfaceAlpha(
                baseAlpha = base,
                reduceTransparency = true,
                increaseContrast = false
            )
        )
        assertEquals(
            1f,
            resolveCupertinoSurfaceAlpha(
                baseAlpha = base,
                reduceTransparency = false,
                increaseContrast = true
            )
        )
        assertEquals(
            1f,
            resolveCupertinoSurfaceAlpha(
                baseAlpha = base,
                reduceTransparency = true,
                increaseContrast = true
            )
        )
    }

    @Test
    fun resolveCupertinoDividerAlpha_increasesOpacityWhenIncreaseContrastIsActive() {
        assertEquals(0.28f, resolveCupertinoDividerAlpha(increaseContrast = false))
        assertEquals(0.6f, resolveCupertinoDividerAlpha(increaseContrast = true))
    }

    @Test
    fun appRoutes_topLevelRoutesContainsOnlyPrimaryDestinations() {
        assertEquals(
            setOf(
                AppRoutes.HOME,
                AppRoutes.GAMES,
                AppRoutes.GROUPS,
                AppRoutes.PROFILE
            ),
            AppRoutes.TOP_LEVEL_ROUTES
        )
        assertTrue(AppRoutes.HOME in AppRoutes.TOP_LEVEL_ROUTES)
        assertTrue(AppRoutes.GAMES in AppRoutes.TOP_LEVEL_ROUTES)
        assertTrue(AppRoutes.GROUPS in AppRoutes.TOP_LEVEL_ROUTES)
        assertTrue(AppRoutes.PROFILE in AppRoutes.TOP_LEVEL_ROUTES)

        assertFalse(AppRoutes.WELCOME in AppRoutes.TOP_LEVEL_ROUTES)
        assertFalse(AppRoutes.LOGIN in AppRoutes.TOP_LEVEL_ROUTES)
        assertFalse(AppRoutes.GAME_DETAIL in AppRoutes.TOP_LEVEL_ROUTES)
        assertFalse(AppRoutes.GROUP_DETAIL in AppRoutes.TOP_LEVEL_ROUTES)
        assertFalse(AppRoutes.DELETE_ACCOUNT in AppRoutes.TOP_LEVEL_ROUTES)
        assertFalse(AppRoutes.THEME_SETTINGS in AppRoutes.TOP_LEVEL_ROUTES)
    }

    @Test
    fun teamVestPalette_parsesNamedAndHexColorsCleanly() {
        assertEquals(TeamVestPalette.Blue, TeamVestPalette.parseOrNull("azul"))
        assertEquals(TeamVestPalette.Blue, TeamVestPalette.parseOrNull(" BLUE "))
        assertEquals(TeamVestPalette.Red, TeamVestPalette.parseOrNull("vermelho"))
        assertEquals(TeamVestPalette.Green, TeamVestPalette.parseOrNull("verde"))
        assertNotNull(TeamVestPalette.parseOrNull("#1CB0F6"))
        assertNotNull(TeamVestPalette.parseOrNull("#FF1CB0F6"))
        assertNull(TeamVestPalette.parseOrNull(""))
        assertNull(TeamVestPalette.parseOrNull("#ZZZZZZ"))
        assertNull(TeamVestPalette.parseOrNull("cor-inexistente"))
    }

    @Test
    fun podiumMedalColors_areOpaqueAndResolveContrastingForegrounds() {
        val medals = listOf(PodiumMedalColors.Gold, PodiumMedalColors.Silver, PodiumMedalColors.Bronze)
        medals.forEach { medal ->
            assertEquals(1f, medal.alpha)
            val fg = DynamicThemeEngine.onColorFor(medal)
            assertEquals(1f, fg.alpha)
        }
    }
}

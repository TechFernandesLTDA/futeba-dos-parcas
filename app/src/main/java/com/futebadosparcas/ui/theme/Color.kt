package com.futebadosparcas.ui.theme

import androidx.compose.ui.graphics.Color
import com.futebadosparcas.domain.model.ContrastLevel

/**
 * Paleta semantica Compose (gamificacao, campos, status, marcas).
 *
 * O ColorScheme Material 3 NAO vive mais aqui: ele e gerado em runtime pelo
 * [DynamicThemeEngine] a partir das seeds canonicas em `ThemeConfig.kt`
 * (issues #2683, #3933, #3934). O scheme estatico `FutebaLight/DarkColorScheme`
 * e os `md3_*` privados foram removidos — eram codigo morto que divergia do que
 * renderiza, e o gate de paridade agora valida as SEEDS, nao este arquivo.
 */

// ==========================================
// SEMANTIC COLORS COMPOSE (Gamificação)
// Para uso em Compose com cores especiais
// ==========================================

object ThemePresets {
    val Green = Color(0xFF00852A)
    val Blue = Color(0xFF1CB0F6)
    val Orange = Color(0xFFFF9600)
    val Purple = Color(0xFFCE82FF)
    val Red = Color(0xFFFF4B4B)
    val Navy = Color(0xFF2B70C9)

    val All = listOf(Green, Blue, Orange, Purple, Red, Navy)
}

/**
 * Cores especiais para gamificação
 */
object GamificationColors {
    val Gold = Color(0xFFFFD700)
    val Silver = Color(0xFFE0E0E0)
    val Bronze = Color(0xFFCD7F32)
    val Diamond = Color(0xFFB9F2FF)
    val Platinum = Color(0xFF00E676)   // Divisão Platina (paridade tokens #2752)
    val Champion = Color(0xFFE91E63)   // Divisão Campeão (paridade tokens #2752)

    // Cor semântica do cartão amarelo de futebol (fixa, independente do tema).
    val CardYellow = Color(0xFFFDD835)

    // Cor da chama "sem streak" (estado inativo do StreakFlame).
    val FlameNone = Color(0xFF9E9E9E) // Grey 500

    val Purple = Color(0xFF6200EA)
    val PurpleLight = Color(0xFFB388FF)

    val XpGreen = Color(0xFF00852A)
    val XpLightGreen = Color(0xFF64DD17)
    val LevelUpGold = Color(0xFFFFAB00)
    
    // Contraste para texto/ícones
    val DiamondDark = Color(0xFF008394) // Cyan 700
    val SilverDark = Color(0xFF616161) // Grey 700

    val FireStart = Color(0xFFFF9800) // Orange
    val FireEnd = Color(0xFFF44336) // Red

    // Gradient Variants
    val GoldLight = Color(0xFFFFE082)
    val BronzeLight = Color(0xFFE6A370)

    val Streak = Color(0xFFFF5722)
    val Xp = Color(0xFF9C27B0)
    val Level = Color(0xFF00BCD4)
    val Mvp = Color(0xFFFFD700)

    val FireOrange = Color(0xFFFF6B35)
    val FireYellow = Color(0xFFFFD93D)
    val FireRed = Color(0xFFFF3131)
    val FireCore = Color(0xFFFFFFFF)

    val Level1 = listOf(Color(0xFFFF9500), Color(0xFFFF6B00))
    val Level2 = listOf(Color(0xFFFF6B35), Color(0xFFFF3D00))
    val Level3 = listOf(Color(0xFFFF3131), Color(0xFFCC0000))
    val Level4 = listOf(Color(0xFF9400D3), Color(0xFF4B0082))
    val Level5 = listOf(Color(0xFF00BFFF), Color(0xFF1E90FF))

    val ConnectionExcellent = Color(0xFF4CAF50)
    val ConnectionGood = Color(0xFF8BC34A)
    val ConnectionFair = Color(0xFFFFC107)
    val ConnectionPoor = Color(0xFFFF9800)

    val AccentBlue = Color(0xFF2196F3)
    val AccentPurple = Color(0xFFAB47BC)
}

/**
 * Variantes de foreground (texto) da paleta de gamificação, theme-aware.
 * O tema light usa tons escuros (contraste AA sobre a surface clara tone 99);
 * o tema dark usa os tons claros. Os hex originais de [GamificationColors]
 * seguem como fundo de medalha (identidade visual).
 */
object GamificationTextColors {
    val Gold = Color(0xFF7A6000)
    val Silver = Color(0xFF616161)
    val Bronze = Color(0xFF7A4A1F)
    val Diamond = Color(0xFF00636F)
}

object GamificationTextColorsDark {
    val Gold = Color(0xFFFFE45A)
    val Silver = Color(0xFFE0E0E0)
    val Bronze = Color(0xFFEBC98F)
    val Diamond = Color(0xFFB9F2FF)
}

/**
 * Foreground de gamificação para o scheme de ALTO CONTRASTE em tema light (#4099).
 *
 * O scheme HIGH ([HighContrastLightColors]) troca o `primaryContainer` por #1565C0,
 * e o véu da legenda da Liga (0.3 sobre surface branca) vira #B9D1EC — os tokens
 * light padrão caem para 3,8-4,4:1 ali. Estes tons foram escolhidos para
 * >= 7:1 (AAA, a promessa do [HighContrastTheme]) nos 4 call sites reais
 * (badge, chip, header e legenda) — validado em `DivisionColorsTest`.
 *
 * No tema dark HIGH (surface #000000, primaryContainer #448AFF) os tokens de
 * [GamificationTextColorsDark] já atingem >= 8:1 em todos os call sites, por isso
 * são reutilizados sem variante própria.
 */
object GamificationTextColorsHighContrast {
    val Gold = Color(0xFF4A3A00)
    val Silver = Color(0xFF333333)
    val Bronze = Color(0xFF4A2C12)
    val Diamond = Color(0xFF00404A)
}

/**
 * Versão pura (testável) de [gamificationTextColor]: resolve o foreground pela
 * combinação {light, dark} x {NORMAL, HIGH}. Devolve o próprio [medal] para
 * tokens fora da tabela.
 */
fun gamificationTextColor(
    medal: Color,
    isDarkTheme: Boolean,
    contrastLevel: ContrastLevel = ContrastLevel.NORMAL
): Color {
    // Dark: tons claros já passam AAA nos dois schemes; light HIGH precisa da tabela escura.
    val highContrastLight = contrastLevel == ContrastLevel.HIGH && !isDarkTheme
    return when (medal) {
        GamificationColors.Gold -> when {
            isDarkTheme -> GamificationTextColorsDark.Gold
            highContrastLight -> GamificationTextColorsHighContrast.Gold
            else -> GamificationTextColors.Gold
        }
        GamificationColors.Silver -> when {
            isDarkTheme -> GamificationTextColorsDark.Silver
            highContrastLight -> GamificationTextColorsHighContrast.Silver
            else -> GamificationTextColors.Silver
        }
        GamificationColors.Bronze -> when {
            isDarkTheme -> GamificationTextColorsDark.Bronze
            highContrastLight -> GamificationTextColorsHighContrast.Bronze
            else -> GamificationTextColors.Bronze
        }
        GamificationColors.Diamond -> when {
            isDarkTheme -> GamificationTextColorsDark.Diamond
            highContrastLight -> GamificationTextColorsHighContrast.Diamond
            else -> GamificationTextColors.Diamond
        }
        else -> medal
    }
}

/**
 * Devolve a cor de texto theme-aware para um token de medalha de gamificação.
 * Mantém o hex do token como fundo de medalha; escolhe o tom de foreground
 * legível (>= 4.5:1) contra a surface do tema ativo, levando em conta o nível
 * de contraste efetivo ([LocalContrastLevel]) — #4099.
 */
@androidx.compose.runtime.Composable
fun gamificationTextColor(medal: Color): Color =
    gamificationTextColor(medal, LocalIsDarkTheme.current, LocalContrastLevel.current)

/**
 * Cores de identidade das reações do soundboard (design tokens fixos).
 * Centralizadas aqui para evitar valores hardcoded espalhados na UI.
 */
object ReactionColors {
    val Cheer = Color(0xFF4CAF50)
    val Clap = Color(0xFF2196F3)
    val Goal = Color(0xFFFF9800)
    val Fire = Color(0xFFFF5722)
    val Star = Color(0xFFFFD700)
    val Laugh = Color(0xFFFFC107)
    val Shock = Color(0xFF9C27B0)
    val Thinking = Color(0xFF607D8B)
    val Boo = Color(0xFFE91E63)
    val Facepalm = Color(0xFF795548)
    val Whistle = Color(0xFF03A9F4)
    val Horn = Color(0xFFCDDC39)
}

/**
 * Cores para tipos de campo
 */
object FieldTypeColors {
    val Society = Color(0xFF2E7D32) // Verde escuro
    val Futsal = Color(0xFF1565C0) // Azul profundo
    val Campo = Color(0xFF558B2F) // Verde campo
    val Areia = Color(0xFFF9A825) // Amarelo areia
    val Outros = Color(0xFF757575) // Cinza neutro

    // Legacy aliases
    val Grass = Color(0xFF388E3C)
    val Synthetic = Color(0xFF4CAF50)
    val Sand = Color(0xFFFBC02D)
}

/**
 * Cores para status de jogos
 */
object GameStatusColors {
    val Scheduled = Color(0xFF388E3C) // Verde
    val InProgress = Color(0xFF1976D2) // Azul
    val Finished = Color(0xFF616161) // Cinza
    val Cancelled = Color(0xFFD32F2F) // Vermelho
    val Full = Color(0xFFFF6F00) // Laranja
    val Warning = Color(0xFFE6A300) // Amarelo/Laranja aviso
}

/**
 * Cores para eventos de partida ao vivo
 */
object MatchEventColors {
    // Backgrounds claros para eventos (legacy — use MatchEventTheme para dark mode)
    val GoalBackground = Color(0xFFE8F5E9)
    val SubstitutionBackground = Color(0xFFFFF3E0)
    val YellowCardBackground = Color(0xFFFFFDE7)
    val RedCardBackground = Color(0xFFFFEBEE)
    val FoulBackground = Color(0xFFF3E5F5)

    val YellowCard = Color(0xFFFDD835)
    val RedCard = Color(0xFFC62828)
}

/**
 * Cores de eventos de partida adaptáveis ao tema (light/dark/OLED).
 * Usa MaterialTheme.colorScheme.*Container para semântica cromática consistente.
 */
object MatchEventTheme {
    @androidx.compose.runtime.Composable
    fun backgroundFor(eventType: String): Color {
        val cs = androidx.compose.material3.MaterialTheme.colorScheme
        return when (eventType.lowercase()) {
            "goal", "gol" -> cs.primaryContainer.copy(alpha = 0.55f)
            "own_goal", "owngoal", "gol_contra" -> cs.errorContainer.copy(alpha = 0.40f)
            "yellowcard", "yellow_card", "cartao_amarelo" -> cs.tertiaryContainer.copy(alpha = 0.55f)
            "redcard", "red_card", "cartao_vermelho" -> cs.errorContainer.copy(alpha = 0.55f)
            "substitution", "substituicao" -> cs.secondaryContainer.copy(alpha = 0.55f)
            "foul", "falta" -> cs.surfaceVariant
            "assist", "assistencia" -> cs.secondaryContainer.copy(alpha = 0.55f)
            "save", "defesa" -> cs.secondaryContainer.copy(alpha = 0.55f)
            else -> cs.surfaceContainerHigh
        }
    }
}

/**
 * Cores de marcas/brands
 */
object BrandColors {
    val WhatsApp = Color(0xFF25D366) // Verde oficial WhatsApp
    val Pix = Color(0xFF00C9A7) // Verde-água Pix
}

/**
 * Cores para raridades de badges — variantes light (texto sobre fundo tingido alpha 0.15)
 * Paleta theme-aware: light usa tons escuros para contraste AA sobre surface clara;
 * dark usa tons claros para contraste AA sobre surface escura.
 */
object BadgeRarityColors {
    val Common = Color(0xFF616161)
    val Rare = Color(0xFF0D47A1)
    val Epic = Color(0xFF9C27B0)
    val Legendary = Color(0xFF8A4B00)
}

object BadgeRarityColorsDark {
    val Common = Color(0xFFBDBDBD)
    val Rare = Color(0xFF90CAF9)
    val Epic = Color(0xFFCE93D8)
    val Legendary = Color(0xFFFFB74D)
}

/**
 * Paletas centralizadas para animações de celebração (confete), evitando hex
 * espalhados fora da camada de tema.
 */
object ConfettiPalette {
    val Default = listOf(
        Color(0xFFFFD700),
        Color(0xFFFF6B6B),
        Color(0xFF4ECDC4),
        Color(0xFFFFE66D),
        Color(0xFF95E1D3),
        Color(0xFFF38181),
        Color(0xFFAA96DA),
        Color(0xFFFCBAD3)
    )

    val Gold = listOf(
        Color(0xFFFFD700),
        Color(0xFFFFC107),
        Color(0xFFFFB300),
        Color(0xFFFF8F00),
        Color(0xFFFFE082)
    )

    val Success = listOf(
        Color(0xFF4CAF50),
        Color(0xFF8BC34A),
        Color(0xFFCDDC39),
        Color(0xFF00BCD4),
        Color(0xFF03A9F4)
    )

    val Mvp = listOf(
        Color(0xFFFFD700),
        Color(0xFFE0E0E0),
        Color(0xFFFF9800),
        Color(0xFFFFC107),
        Color(0xFFFFEB3B)
    )
}

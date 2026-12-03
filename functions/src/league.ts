/**
 * League Promotion/Relegation Logic
 * Ported from Kotlin LeagueService.kt
 *
 * Regras:
 * - Bronze: LR 0-29
 * - Prata: LR 30-49
 * - Ouro: LR 50-69
 * - Diamante: LR 70-100
 *
 * Promocao: LR >= limite superior por 3 jogos
 * consecutivos.
 * Rebaixamento: LR < limite inferior por 3 jogos
 * consecutivos.
 * Protecao: 5 jogos de imunidade apos
 * promocao/rebaixamento.
 */

import {logger} from "firebase-functions/v2";
import {
  LEAGUE_THRESHOLDS,
  LEAGUE_RATING_WEIGHTS,
  LEAGUE_MAX_AVG_XP,
  LEAGUE_MVP_RATE_CAP,
  LEAGUE_PROMOTION_GAMES_REQUIRED,
  LEAGUE_RELEGATION_GAMES_REQUIRED,
  LEAGUE_PROTECTION_GAMES,
} from "./constants";

export const PROMOTION_GAMES_REQUIRED = LEAGUE_PROMOTION_GAMES_REQUIRED;
export const RELEGATION_GAMES_REQUIRED = LEAGUE_RELEGATION_GAMES_REQUIRED;
export const PROTECTION_GAMES = LEAGUE_PROTECTION_GAMES;

export interface LeagueState {
  division: string;
  promotionProgress: number;
  relegationProgress: number;
  protectionGames: number;
}

/**
 * Retorna o threshold da proxima divisao.
 *
 * @param {string} division - Divisao atual.
 * @return {number} Threshold para promocao.
 */
export function getNextDivisionThreshold(
  division: string
): number {
  switch (division) {
  case "BRONZE": return LEAGUE_THRESHOLDS.BRONZE_MAX;
  case "PRATA": return LEAGUE_THRESHOLDS.PRATA_MAX;
  case "OURO": return LEAGUE_THRESHOLDS.OURO_MAX;
  case "DIAMANTE": return LEAGUE_THRESHOLDS.DIAMANTE_MAX;
  default: return LEAGUE_THRESHOLDS.DIAMANTE_MAX;
  }
}

/**
 * Retorna o threshold da divisao anterior.
 *
 * @param {string} division - Divisao atual.
 * @return {number} Threshold para rebaixamento.
 */
export function getPreviousDivisionThreshold(
  division: string
): number {
  switch (division) {
  case "BRONZE": return 0;
  case "PRATA": return LEAGUE_THRESHOLDS.BRONZE_MAX;
  case "OURO": return LEAGUE_THRESHOLDS.PRATA_MAX;
  case "DIAMANTE": return LEAGUE_THRESHOLDS.OURO_MAX;
  default: return 0;
  }
}

/**
 * Retorna a proxima divisao acima da atual.
 *
 * @param {string} current - Divisao atual.
 * @return {string} Proxima divisao.
 */
export function getNextDivision(
  current: string
): string {
  switch (current) {
  case "BRONZE": return "PRATA";
  case "PRATA": return "OURO";
  case "OURO": return "DIAMANTE";
  case "DIAMANTE": return "DIAMANTE";
  default: return current;
  }
}

/**
 * Retorna a divisao abaixo da atual.
 *
 * @param {string} current - Divisao atual.
 * @return {string} Divisao anterior.
 */
export function getPreviousDivision(
  current: string
): string {
  switch (current) {
  case "BRONZE": return "BRONZE";
  case "PRATA": return "BRONZE";
  case "OURO": return "PRATA";
  case "DIAMANTE": return "OURO";
  default: return current;
  }
}

/**
 * Calcula o novo estado da liga baseado no
 * rating atual. Implementa a logica de
 * promocao/rebaixamento com:
 * - 3 jogos consecutivos acima do threshold
 *   para promocao
 * - 3 jogos consecutivos abaixo do threshold
 *   para rebaixamento
 * - 5 jogos de protecao apos mudanca de divisao
 *
 * @param {LeagueState} currentState - Estado atual.
 * @param {number} newRating - Novo rating.
 * @return {LeagueState} Novo estado da liga.
 */
export function calculateLeaguePromotion(
  currentState: LeagueState,
  newRating: number
): LeagueState {
  let {
    division,
    promotionProgress,
    relegationProgress,
    protectionGames,
  } = currentState;

  const nextThreshold =
    getNextDivisionThreshold(division);
  const prevThreshold =
    getPreviousDivisionThreshold(division);

  // Early-return de PROTEÇÃO: enquanto houver jogos de proteção, só
  // decrementa o contador e zera os progressos — sem avaliar
  // promoção/rebaixamento (nenhum outro campo muda).
  if (protectionGames > 0) {
    logger.info(
      `[LEAGUE] Protecao ativa: ${protectionGames}` +
      " jogos restantes"
    );
    return {
      division,
      promotionProgress: 0,
      relegationProgress: 0,
      protectionGames: protectionGames - 1,
    };
  }

  // Verificar Promocao
  if (
    newRating >= nextThreshold &&
    division !== "DIAMANTE"
  ) {
    promotionProgress++;
    relegationProgress = 0;

    if (
      promotionProgress >= PROMOTION_GAMES_REQUIRED
    ) {
      const newDivision =
        getNextDivision(division);
      const ratingStr = newRating.toFixed(1);
      logger.info(
        "[LEAGUE] PROMOCAO: " +
        `${division} -> ${newDivision}` +
        ` (Rating: ${ratingStr})`
      );
      return {
        division: newDivision,
        promotionProgress: 0,
        relegationProgress: 0,
        protectionGames: PROTECTION_GAMES,
      };
    }
    const required = PROMOTION_GAMES_REQUIRED;
    const ratingStr = newRating.toFixed(1);
    logger.info(
      "[LEAGUE] Progresso promocao: " +
      `${promotionProgress}/${required}` +
      ` (Rating: ${ratingStr}` +
      ` >= ${nextThreshold})`
    );
  } else if (
    // Verificar Rebaixamento
    newRating < prevThreshold &&
    division !== "BRONZE"
  ) {
    relegationProgress++;
    promotionProgress = 0;

    if (
      relegationProgress >= RELEGATION_GAMES_REQUIRED
    ) {
      const newDivision =
        getPreviousDivision(division);
      const ratingStr = newRating.toFixed(1);
      logger.info(
        "[LEAGUE] REBAIXAMENTO: " +
        `${division} -> ${newDivision}` +
        ` (Rating: ${ratingStr})`
      );
      return {
        division: newDivision,
        promotionProgress: 0,
        relegationProgress: 0,
        protectionGames: PROTECTION_GAMES,
      };
    }
    const required = RELEGATION_GAMES_REQUIRED;
    const ratingStr = newRating.toFixed(1);
    logger.info(
      "[LEAGUE] Progresso rebaixamento: " +
      `${relegationProgress}/${required}` +
      ` (Rating: ${ratingStr}` +
      ` < ${prevThreshold})`
    );
  } else {
    // Status quo - resetar progressos
    // se saiu da zona
    if (newRating < nextThreshold) {
      promotionProgress = 0;
    }
    if (newRating >= prevThreshold) {
      relegationProgress = 0;
    }
  }

  return {
    division,
    promotionProgress,
    relegationProgress,
    protectionGames,
  };
}

/** Dados de um jogo recente para calculo. */
interface RecentGame {
  xp_earned?: number;
  won?: boolean;
  goal_diff?: number;
  was_mvp?: boolean;
}

/**
 * Calcula o League Rating baseado nos ultimos
 * jogos.
 * Formula: 40% PPJ + 30% WR + 20% GD + 10% MVP
 *
 * O resultado e sempre bound entre 0.0 e 100.0
 * para garantir integridade.
 *
 * @param {RecentGame[]} recentGames - Jogos recentes.
 * @return {number} Rating calculado (0-100).
 */
export function calculateLeagueRating(
  recentGames: RecentGame[]
): number {
  if (!recentGames || recentGames.length === 0) {
    return 0;
  }

  const gamesCount = recentGames.length;

  // 1 única passada (antes: 2x reduce + 2x filter().length). Valores não
  // finitos (NaN/Infinity/string) contam como 0 para não envenenar o rating.
  let totalXp = 0;
  let totalGD = 0;
  let wins = 0;
  let mvpCount = 0;
  for (let i = 0; i < gamesCount; i++) {
    const g = recentGames[i];
    if (!g) continue;
    const xp = g.xp_earned;
    if (typeof xp === "number" && Number.isFinite(xp)) totalXp += xp;
    const gd = g.goal_diff;
    if (typeof gd === "number" && Number.isFinite(gd)) totalGD += gd;
    if (g.won) wins++;
    if (g.was_mvp) mvpCount++;
  }

  // PPJ Score (avgXp / LEAGUE_MAX_AVG_XP, max 100 pontos)
  const avgXp = totalXp / gamesCount;
  const ppjScore =
    Math.min(avgXp / LEAGUE_MAX_AVG_XP, 1.0) * 100;

  // WR - Win Rate (100% = 100 pontos)
  const winRate = (wins / gamesCount) * 100;

  // GD - Goal Difference medio
  // (+3 = 100, -3 = 0)
  const avgGD = totalGD / gamesCount;
  const gdNorm = (avgGD + 3) / 6.0;
  const gdScore =
    Math.max(0, Math.min(1, gdNorm)) * 100;

  // MVP Rate (LEAGUE_MVP_RATE_CAP = 100 pontos, cap)
  const mvpRate = mvpCount / gamesCount;
  const mvpScore =
    Math.min(mvpRate / LEAGUE_MVP_RATE_CAP, 1.0) * 100;

  // Calcular e garantir bounds (0.0 - 100.0)
  const rating =
    (ppjScore * LEAGUE_RATING_WEIGHTS.PPJ) +
    (winRate * LEAGUE_RATING_WEIGHTS.WIN_RATE) +
    (gdScore * LEAGUE_RATING_WEIGHTS.GOAL_DIFF) +
    (mvpScore * LEAGUE_RATING_WEIGHTS.MVP_RATE);
  return Math.max(0, Math.min(100, rating));
}

/**
 * Retorna a divisao baseada apenas no rating
 * (sem logica de promocao/rebaixamento).
 * Usado como fallback ou para sugestao visual.
 *
 * @param {number} rating - Rating do jogador.
 * @return {string} Nome da divisao.
 */
export function getDivisionForRating(
  rating: number
): string {
  if (rating >= LEAGUE_THRESHOLDS.OURO_MAX) return "DIAMANTE";
  if (rating >= LEAGUE_THRESHOLDS.PRATA_MAX) return "OURO";
  if (rating >= LEAGUE_THRESHOLDS.BRONZE_MAX) return "PRATA";
  return "BRONZE";
}

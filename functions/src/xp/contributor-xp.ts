import {FieldValue} from "firebase-admin/firestore";
import {logger} from "firebase-functions/v2";
import {db} from "../_db";
import {buildUserBadgeAggregateDoc} from "../badges/user-badge-docs";
import {
  CONTRIBUTOR_TIER_THRESHOLDS,
  CONTRIBUTOR_XP_ACTIONS,
} from "../constants";
import type {XpLog} from "../models";
import {getLevelForXp} from "./pipeline";
import {brtDateKey} from "./streaks";

export type ContributorTierKey =
  | "OLHEIRO"
  | "BOLEIRO_VERIFICADO"
  | "CURADOR"
  | "EMBAIXADOR";

export type ContributorXpActionKey =
  | "VENUE_CREATE"
  | "PRICE_REPORT"
  | "CROSS_VALIDATION_VOTE"
  | "PHOTO_SUBMIT"
  | "PHOTO_APPROVED_BONUS"
  | "PHOTO_VOTE"
  | "COMMUNITY_POST"
  | "CORRECTION_ACCEPTED"
  | "POST_GAME_MISSION";

export interface ContributorBadgeMilestone {
  badgeId: string;
  name: string;
  icon: string;
  description: string;
  minContributorXp: number;
  xpReward: number;
}

export const CONTRIBUTOR_BADGE_MILESTONES: ContributorBadgeMilestone[] = [
  {
    badgeId: "contrib_primeiro_passo",
    name: "Primeiro Passo",
    icon: "compass",
    description: "Contribuiu com a comunidade de quadras pela primeira vez.",
    minContributorXp: 15,
    xpReward: 0,
  },
  {
    badgeId: "contrib_olheiro_ativo",
    name: "Olheiro Ativo",
    icon: "search",
    description: "Alcançou 50 XP ajudando a manter as quadras atualizadas.",
    minContributorXp: 50,
    xpReward: 0,
  },
  {
    badgeId: "contrib_fiscal_de_quadra",
    name: "Fiscal de Quadra",
    icon: "shield",
    description: "Alcançou 150 XP e desbloqueou peso 2x na curadoria comunitária.",
    minContributorXp: 150,
    xpReward: 0,
  },
  {
    badgeId: "contrib_embaixador_das_quadras",
    name: "Embaixador das Quadras",
    icon: "award",
    description: "Alcançou 400 XP como referência de confiança na comunidade.",
    minContributorXp: 400,
    xpReward: 0,
  },
  {
    badgeId: "contrib_guardiao_da_varzea",
    name: "Guardião da Várzea",
    icon: "crown",
    description: "Alcançou 1.000 XP construindo o maior guia comunitário de quadras.",
    minContributorXp: 1000,
    xpReward: 0,
  },
];

export interface AwardContributorXpParams {
  uid: string;
  action: ContributorXpActionKey;
  eventId: string;
  locationId: string;
  rawXp: number;
  reason: string;
}

export interface AwardContributorXpResult {
  xpAwarded: number;
  alreadyProcessed: boolean;
  dailyCapReached: boolean;
  contributorXp: number;
  totalXp: number;
  levelAfter: number;
  tier: ContributorTierKey;
  unlockedBadges: string[];
  weeklyStreak: number;
  weeklyStreakBonus: number;
}

/**
 * Calcula a chave ISO de semana (`YYYY-Www`) em America/Sao_Paulo a partir de uma data.
 *
 * @param {Date} date Data de referencia.
 * @return {string} Chave ISO da semana BRT (ex: `2026-W52`).
 */
export function brtIsoWeekKey(date: Date): string {
  const key = brtDateKey(date);
  const [y, m, d] = key.split("-").map((n) => Number(n));
  const utc = new Date(Date.UTC(y, (m || 1) - 1, d || 1));
  const dayNum = utc.getUTCDay() || 7;
  utc.setUTCDate(utc.getUTCDate() + 4 - dayNum);
  const yearStart = new Date(Date.UTC(utc.getUTCFullYear(), 0, 1));
  const weekNo = Math.ceil((((utc.getTime() - yearStart.getTime()) / 86400000) + 1) / 7);
  return `${utc.getUTCFullYear()}-W${String(weekNo).padStart(2, "0")}`;
}

/**
 * Retorna o bonus de sequencia semanal de colaborador ao cruzar um marco exato (2, 4, 8 semanas).
 *
 * @param {number} streak Nova contagem de semanas consecutivas.
 * @return {number} Bonus de XP (0 se nao cruzar marco).
 */
export function resolveWeeklyStreakBonus(streak: number): number {
  if (streak === 8) return CONTRIBUTOR_XP_ACTIONS.WEEKLY_STREAK_8 ?? 120;
  if (streak === 4) return CONTRIBUTOR_XP_ACTIONS.WEEKLY_STREAK_4 ?? 60;
  if (streak === 2) return CONTRIBUTOR_XP_ACTIONS.WEEKLY_STREAK_2 ?? 25;
  return 0;
}

/**
 * Normaliza um valor numerico vindo do Firestore para inteiro nao-negativo finito.
 *
 * @param {unknown} value Valor bruto do documento.
 * @return {number} Numero finito >= 0.
 */
function finiteNonNegative(value: unknown): number {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ?
    value :
    0;
}

/**
 * Resolve o tier comunitario a partir do XP de colaborador acumulado.
 *
 * @param {number} contributorXp XP total de colaborador do usuario.
 * @return {ContributorTierKey} Tier correspondente.
 */
export function resolveContributorTierFromXp(
  contributorXp: number
): ContributorTierKey {
  const safeXp = finiteNonNegative(contributorXp);
  if (safeXp >= CONTRIBUTOR_TIER_THRESHOLDS.EMBAIXADOR) return "EMBAIXADOR";
  if (safeXp >= CONTRIBUTOR_TIER_THRESHOLDS.CURADOR) return "CURADOR";
  if (safeXp >= CONTRIBUTOR_TIER_THRESHOLDS.BOLEIRO_VERIFICADO) {
    return "BOLEIRO_VERIFICADO";
  }
  return "OLHEIRO";
}

/**
 * Sanitiza segmentos de ID usados em documentos deterministicos do Firestore.
 *
 * @param {string} value Texto bruto.
 * @return {string} Segmento seguro para ID.
 */
function safeIdSegment(value: string): string {
  return value.replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 80);
}

/**
 * Concede XP de colaborador e soma ao XP total (trilha dupla), com idempotencia,
 * teto diario BRT, atualizacao automatica de nivel/tier e badges de colaborador.
 *
 * @param {AwardContributorXpParams} params Dados da contribuicao comunitaria.
 * @return {Promise<AwardContributorXpResult>} Resultado consolidado do credito.
 */
export async function awardContributorXp(
  params: AwardContributorXpParams
): Promise<AwardContributorXpResult> {
  const {uid, action, eventId, locationId, rawXp} = params;
  const sanitizedRawXp =
    typeof rawXp === "number" && Number.isFinite(rawXp) ?
      Math.max(0, Math.floor(rawXp)) :
      0;

  if (!uid || sanitizedRawXp <= 0) {
    return {
      xpAwarded: 0,
      alreadyProcessed: false,
      dailyCapReached: false,
      contributorXp: 0,
      totalXp: 0,
      levelAfter: 0,
      tier: "OLHEIRO",
      unlockedBadges: [],
      weeklyStreak: 0,
      weeklyStreakBonus: 0,
    };
  }

  const nowDate = new Date();
  const todayBrt = brtDateKey(nowDate);
  const currentWeekKey = brtIsoWeekKey(nowDate);
  const prevWeekKey = brtIsoWeekKey(new Date(nowDate.getTime() - 7 * 86400000));
  const dailyCap = CONTRIBUTOR_XP_ACTIONS.DAILY_CAP_XP;
  const txId =
    `contrib_${action}_${safeIdSegment(eventId)}_user_${safeIdSegment(uid)}`;

  const userRef = db().collection("users").doc(uid);
  const logRef = db().collection("xp_logs").doc(txId);

  return db().runTransaction(async (tx) => {
    const [userSnap, logSnap] = await Promise.all([
      tx.get(userRef),
      tx.get(logRef),
    ]);

    if (logSnap.exists) {
      const existingData = userSnap.exists ? (userSnap.data() || {}) : {};
      const contributorXp = finiteNonNegative(existingData.contributor_xp);
      const totalXp = finiteNonNegative(existingData.experience_points);
      return {
        xpAwarded: 0,
        alreadyProcessed: true,
        dailyCapReached: false,
        contributorXp,
        totalXp,
        levelAfter: getLevelForXp(totalXp),
        tier: resolveContributorTierFromXp(contributorXp),
        unlockedBadges: [],
        weeklyStreak: finiteNonNegative(existingData.contributor_weekly_streak),
        weeklyStreakBonus: 0,
      };
    }

    if (!userSnap.exists) {
      return {
        xpAwarded: 0,
        alreadyProcessed: false,
        dailyCapReached: false,
        contributorXp: 0,
        totalXp: 0,
        levelAfter: 0,
        tier: "OLHEIRO",
        unlockedBadges: [],
        weeklyStreak: 0,
        weeklyStreakBonus: 0,
      };
    }

    const userData = userSnap.data() || {};
    const currentTotalXp = finiteNonNegative(userData.experience_points);
    const currentContributorXp = finiteNonNegative(userData.contributor_xp);
    const storedDailyKey =
      typeof userData.contributor_xp_daily_key === "string" ?
        userData.contributor_xp_daily_key :
        "";
    const dailyUsed =
      storedDailyKey === todayBrt ?
        finiteNonNegative(userData.contributor_xp_daily_total) :
        0;

    const remaining = Math.max(0, dailyCap - dailyUsed);
    const actionXpAwarded = Math.min(sanitizedRawXp, remaining);

    if (actionXpAwarded <= 0) {
      return {
        xpAwarded: 0,
        alreadyProcessed: false,
        dailyCapReached: true,
        contributorXp: currentContributorXp,
        totalXp: currentTotalXp,
        levelAfter: getLevelForXp(currentTotalXp),
        tier: resolveContributorTierFromXp(currentContributorXp),
        unlockedBadges: [],
        weeklyStreak: finiteNonNegative(userData.contributor_weekly_streak),
        weeklyStreakBonus: 0,
      };
    }

    const storedWeekKey =
      typeof userData.contributor_last_week_key === "string" ?
        userData.contributor_last_week_key :
        "";
    const storedWeeklyStreak = finiteNonNegative(userData.contributor_weekly_streak);
    const storedBestWeeklyStreak = finiteNonNegative(userData.contributor_best_weekly_streak);
    const advancedWeek = storedWeekKey !== currentWeekKey;
    const nextWeeklyStreak = advancedWeek ?
      (storedWeekKey === prevWeekKey ? storedWeeklyStreak + 1 : 1) :
      storedWeeklyStreak;
    const weeklyStreakBonus = advancedWeek ? resolveWeeklyStreakBonus(nextWeeklyStreak) : 0;
    const xpAwarded = actionXpAwarded + weeklyStreakBonus;

    const nextTotalXp = currentTotalXp + xpAwarded;
    const nextContributorXp = currentContributorXp + xpAwarded;
    const levelBefore = getLevelForXp(currentTotalXp);
    const levelAfter = getLevelForXp(nextTotalXp);
    const nextTier = resolveContributorTierFromXp(nextContributorXp);

    const eligibleBadges = CONTRIBUTOR_BADGE_MILESTONES.filter(
      (b) => nextContributorXp >= b.minContributorXp
    );

    const badgeSnaps = eligibleBadges.length > 0 ?
      await Promise.all(
        eligibleBadges.map((b) => tx.get(userRef.collection("badges").doc(b.badgeId)))
      ) :
      [];

    const unlockedBadges: string[] = [];
    const now = FieldValue.serverTimestamp();

    for (let i = 0; i < eligibleBadges.length; i++) {
      const badge = eligibleBadges[i];
      if (badgeSnaps[i]?.exists) continue;

      unlockedBadges.push(badge.badgeId);
      const badgeRef = userRef.collection("badges").doc(badge.badgeId);
      const aggregateBadgeRef = db()
        .collection("user_badges")
        .doc(`${uid}_${badge.badgeId}`);

      tx.set(badgeRef, {
        badge_id: badge.badgeId,
        name: badge.name,
        icon: badge.icon,
        description: badge.description,
        type: "CONTRIBUTOR",
        xp_reward: badge.xpReward,
        earned_at: now,
        earned: true,
      });

      tx.set(aggregateBadgeRef, {
        ...buildUserBadgeAggregateDoc(uid, {
          badgeId: badge.badgeId,
          name: badge.name,
          icon: badge.icon,
          description: badge.description,
          type: "CONTRIBUTOR",
          xpReward: badge.xpReward,
          earnedAt: now,
          lastEarnedAt: now,
          earned: true,
          count: 1,
        }),
        suppress_push: false,
      }, {merge: true});
    }

    const xpLog: XpLog = {
      user_id: uid,
      game_id: `venue:${locationId}`,
      transaction_id: txId,
      source: "venue_contribution",
      source_collection: "locations",
      source_event_id: eventId,
      xp_earned: xpAwarded,
      xp_before: currentTotalXp,
      xp_after: nextTotalXp,
      level_before: levelBefore,
      level_after: levelAfter,
      xp_participation: 0,
      xp_goals: 0,
      xp_assists: 0,
      xp_saves: 0,
      xp_result: 0,
      xp_mvp: 0,
      xp_clean_sheet: 0,
      xp_milestones: actionXpAwarded,
      xp_streak: weeklyStreakBonus,
      xp_penalty: 0,
      goals: 0,
      assists: 0,
      saves: 0,
      was_mvp: false,
      was_clean_sheet: false,
      was_worst_player: false,
      game_result: "COMMUNITY_CONTRIBUTION",
      game_status: "CONTRIBUTED",
      my_team_score: 0,
      opponent_score: 0,
      milestones_unlocked: unlockedBadges,
      created_at: now,
    };

    tx.update(userRef, {
      experience_points: FieldValue.increment(xpAwarded),
      contributor_xp: FieldValue.increment(xpAwarded),
      level: levelAfter,
      contributor_tier: nextTier,
      contributor_xp_daily_key: todayBrt,
      contributor_xp_daily_total: dailyUsed + actionXpAwarded,
      contributor_last_week_key: currentWeekKey,
      contributor_weekly_streak: nextWeeklyStreak,
      contributor_best_weekly_streak: Math.max(storedBestWeeklyStreak, nextWeeklyStreak),
      updated_at: now,
    });
    tx.set(logRef, xpLog);

    return {
      xpAwarded,
      alreadyProcessed: false,
      dailyCapReached: actionXpAwarded < sanitizedRawXp,
      contributorXp: nextContributorXp,
      totalXp: nextTotalXp,
      levelAfter,
      tier: nextTier,
      unlockedBadges,
      weeklyStreak: nextWeeklyStreak,
      weeklyStreakBonus,
    };
  });
}

/**
 * Helper seguro para disparar awardContributorXp sem quebrar operacoes de quadra
 * caso ocorra contencao ou erro transitorio no Firestore.
 *
 * @param {AwardContributorXpParams} params Dados da contribuicao comunitaria.
 * @return {Promise<object>} Resumo seguro de xp_awarded, streak e daily_cap_reached.
 */
export async function safeAwardContributorXp(
  params: AwardContributorXpParams
): Promise<{
  xp_awarded: number;
  daily_cap_reached: boolean;
  unlocked_badges: string[];
  weekly_streak: number;
  weekly_streak_bonus: number;
}> {
  try {
    const result = await awardContributorXp(params);
    return {
      xp_awarded: result.xpAwarded,
      daily_cap_reached: result.dailyCapReached,
      unlocked_badges: result.unlockedBadges,
      weekly_streak: result.weeklyStreak,
      weekly_streak_bonus: result.weeklyStreakBonus,
    };
  } catch (err) {
    logger.warn("[CONTRIBUTOR_XP] Failed to award contributor XP", {
      uid: params.uid,
      action: params.action,
      locationId: params.locationId,
      error: err instanceof Error ? err.message : String(err),
    });
    return {
      xp_awarded: 0,
      daily_cap_reached: false,
      unlocked_badges: [],
      weekly_streak: 0,
      weekly_streak_bonus: 0,
    };
  }
}

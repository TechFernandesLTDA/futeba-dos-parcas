/**
 * TESTES DE FUNÇÕES AUXILIARES DO INDEX.TS
 *
 * Testa funções puras exportadas de index.ts:
 * - getLevelForXp: Determina nível baseado em XP acumulado
 * - checkMilestones: Verifica milestones desbloqueados
 * - getWeekKey: Gera chave de semana (YYYY-W##)
 * - toGameConfirmation: Converte dados brutos para GameConfirmation
 * - toTeam: Converte dados brutos para Team
 * - toLiveScore: Converte dados brutos para LiveGameScore
 * - getGameDate: Extrai data do jogo
 */

// Mock firebase-admin
jest.mock("firebase-admin", () => {
  const mockFieldValue = {
    serverTimestamp: jest.fn(() => ({ _type: "ServerTimestamp" })),
    arrayUnion: jest.fn((...args: any[]) => ({ _type: "ArrayUnion", elements: args })),
    increment: jest.fn((n: number) => ({ _type: "Increment", value: n })),
  };

  const mockTimestamp = {
    fromDate: jest.fn((date: Date) => ({
      toDate: () => date,
      _type: "Timestamp",
    })),
    now: jest.fn(() => ({
      toDate: () => new Date(),
      _type: "Timestamp",
    })),
  };

  const mockFieldPath = {
    documentId: jest.fn(() => "__name__"),
  };

  const mockAdmin: any = {
    apps: [{ name: "test" }],
    firestore: jest.fn(() => ({
      collection: jest.fn().mockReturnValue({
        doc: jest.fn().mockReturnValue({
          get: jest.fn(),
        }),
        where: jest.fn().mockReturnThis(),
        orderBy: jest.fn().mockReturnThis(),
        limit: jest.fn().mockReturnThis(),
        get: jest.fn(),
      }),
      batch: jest.fn(() => ({
        set: jest.fn(),
        update: jest.fn(),
        commit: jest.fn().mockResolvedValue(undefined),
      })),
      runTransaction: jest.fn(),
    })),
    initializeApp: jest.fn(),
    auth: jest.fn(() => ({
      setCustomUserClaims: jest.fn(),
    })),
  };

  mockAdmin.firestore.FieldValue = mockFieldValue;
  mockAdmin.firestore.Timestamp = mockTimestamp;
  mockAdmin.firestore.FieldPath = mockFieldPath;

  return mockAdmin;
});

// Mock firebase-functions v2
jest.mock("firebase-functions/v2/firestore", () => ({
  onDocumentUpdated: jest.fn((path: string, handler: any) => handler),
  onDocumentDeleted: jest.fn((path: string, handler: any) => handler),
  onDocumentCreated: jest.fn((path: string, handler: any) => handler),
  onDocumentWritten: jest.fn((path: string, handler: any) => handler),
}));

jest.mock("firebase-functions/v2/https", () => ({
  onCall: jest.fn((config: any, handler: any) => handler || config),
  onRequest: jest.fn((config: any, handler: any) => handler || config),
  HttpsError: class HttpsError extends Error {
    code: string;
    constructor(code: string, message: string) {
      super(message);
      this.code = code;
    }
  },
}));

// Mock notifications
jest.mock("../src/notifications", () => ({
  sendStreakNotificationIfMilestone: jest.fn().mockResolvedValue(undefined),
  sendNotificationToUser: jest.fn(),
  saveNotificationToFirestore: jest.fn(),
  NotificationType: { GAME_REMINDER: "GAME_REMINDER" },
}));

// Mock league
jest.mock("../src/league", () => ({
  calculateLeaguePromotion: jest.fn(),
  calculateLeagueRating: jest.fn(),
  PROMOTION_GAMES_REQUIRED: 5,
  RELEGATION_GAMES_REQUIRED: 3,
}));

// Mock firebase-functions v2 (scheduler, storage, setGlobalOptions)
jest.mock("firebase-functions/v2", () => ({
  setGlobalOptions: jest.fn(),
  scheduler: {
    onSchedule: jest.fn(() => jest.fn()),
  },
  https: {
    onCall: jest.fn((config: any, handler: any) => handler || config),
    HttpsError: class HttpsError extends Error {
      code: string;
      constructor(code: string, message: string) {
        super(message);
        this.code = code;
      }
    },
    onRequest: jest.fn((config: any, handler: any) => handler || config),
  },
  storage: {
    onObjectFinalized: jest.fn(() => jest.fn()),
  },
}));

// Mock firebase-functions/v2/scheduler
jest.mock("firebase-functions/v2/scheduler", () => ({
  onSchedule: jest.fn(() => jest.fn()),
}));

// Mock módulos re-exportados por index.ts
jest.mock("../src/activities", () => ({}));
jest.mock("../src/reminders", () => ({}));
jest.mock("../src/season", () => ({}));
jest.mock("../src/user-management", () => ({}));
jest.mock("../src/maintenance/cleanup-old-logs", () => ({}));
jest.mock("../src/maintenance/soft-delete", () => ({}));
jest.mock("../src/monitoring/collect-metrics", () => ({}));
jest.mock("../src/storage/generate-thumbnails", () => ({}));
jest.mock("../src/auth/custom-claims", () => ({}));
jest.mock("../src/middleware/rate-limiter", () => ({
  RATE_LIMITS: {
    FINANCE_MANAGE: {maxRequests: 120, windowMs: 60_000},
    FINANCE_REBUILD: {maxRequests: 10, windowMs: 60_000},
    FINANCE_SETTLE: {maxRequests: 60, windowMs: 60_000},
  },
}));
jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    serverTimestamp: jest.fn(() => ({ _type: "ServerTimestamp" })),
  },
}));

import {
  getLevelForXp,
  checkMilestones,
  fitMilestonesWithinGameXpCap,
  getWeekKey,
  toGameConfirmation,
  toTeam,
  toLiveScore,
  getGameDate,
  brtDateKey,
  parseDateKeyAsUtc,
  getFiniteNumber,
  calculateNextParticipationStreak,
  calculateStreakXp,
  hasNewerParticipationStreakMarker,
  LEVELS,
  MILESTONES,
  UserStatistics,
} from "../src/index";
import {
  isParticipationEligible,
  isRawParticipationEligible,
} from "../src/game/helpers";

// ==========================================
// getLevelForXp
// ==========================================

describe("Index - getLevelForXp", () => {
  test("deve retornar nível 0 para XP 0", () => {
    expect(getLevelForXp(0)).toBe(0);
  });

  test("deve retornar nível 0 para XP abaixo de 100", () => {
    expect(getLevelForXp(50)).toBe(0);
    expect(getLevelForXp(99)).toBe(0);
  });

  test("deve retornar nível 1 para XP = 100", () => {
    expect(getLevelForXp(100)).toBe(1);
  });

  test("deve retornar nível 1 para XP entre 100 e 349", () => {
    expect(getLevelForXp(200)).toBe(1);
    expect(getLevelForXp(349)).toBe(1);
  });

  test("deve retornar nível 2 para XP = 350", () => {
    expect(getLevelForXp(350)).toBe(2);
  });

  test("deve retornar nível 5 para XP = 3850", () => {
    expect(getLevelForXp(3850)).toBe(5);
  });

  test("deve retornar nível 10 para XP = 52850", () => {
    expect(getLevelForXp(52850)).toBe(10);
  });

  test("deve retornar nível 12 para XP=100000 (FIX #584/H14: 21 níveis)", () => {
    // ANTES (bug): retornava 10 porque LEVELS array era hardcoded com 11 entradas.
    // AGORA: 21 níveis (0-20) de shared/xp-constants.json.
    // Level 12 (Zico) = 100000 XP, level 13 (Cruyff) = 128000.
    expect(getLevelForXp(100000)).toBe(12);
  });

  test("deve retornar nível 20 para XP máximo (Pelé)", () => {
    expect(getLevelForXp(528500)).toBe(20);
    expect(getLevelForXp(1000000)).toBe(20);
  });

  test("deve retornar nível 0 para XP negativo", () => {
    expect(getLevelForXp(-10)).toBe(0);
  });

  test("deve cobrir todos os limites de nível", () => {
    const expectedLevels = [
      { xp: 0, level: 0 },
      { xp: 100, level: 1 },
      { xp: 350, level: 2 },
      { xp: 850, level: 3 },
      { xp: 1850, level: 4 },
      { xp: 3850, level: 5 },
      { xp: 7350, level: 6 },
      { xp: 12850, level: 7 },
      { xp: 20850, level: 8 },
      { xp: 32850, level: 9 },
      { xp: 52850, level: 10 },
    ];

    for (const { xp, level } of expectedLevels) {
      expect(getLevelForXp(xp)).toBe(level);
    }
  });
});

// ==========================================
// XP streak helpers
// ==========================================

describe("Index - XP streak helpers", () => {
  const settings = {
    xp_participation: 10,
    xp_win: 20,
    xp_draw: 10,
    xp_goal: 5,
    xp_assist: 5,
    xp_save: 2,
    xp_mvp: 30,
    xp_streak_3: 15,
    xp_streak_5: 30,
    xp_streak_7: 50,
    xp_streak_10: 80,
  };

  test("brtDateKey formata data no fuso America/Sao_Paulo", () => {
    expect(brtDateKey(new Date("2026-07-08T02:30:00.000Z")))
      .toBe("2026-07-07");
  });

  test("parseDateKeyAsUtc aceita somente yyyy-MM-dd válido", () => {
    expect(parseDateKeyAsUtc("2026-07-08")?.toISOString())
      .toBe("2026-07-08T00:00:00.000Z");
    expect(parseDateKeyAsUtc("08/07/2026")).toBeNull();
    expect(parseDateKeyAsUtc(undefined)).toBeNull();
  });

  test("getFiniteNumber usa aliases e fallback para valores inválidos", () => {
    expect(getFiniteNumber(
      { currentStreak: 4 },
      ["current_streak", "currentStreak"]
    )).toBe(4);
    expect(getFiniteNumber(
      { current_streak: Number.NaN },
      ["current_streak"],
      2
    )).toBe(2);
  });

  test("calculateNextParticipationStreak preserva sequência diária", () => {
    expect(calculateNextParticipationStreak(
      {
        current_streak: 2,
        longest_streak: 4,
        last_game_date: "2026-07-07",
        streak_started_at: "2026-07-06",
      },
      "2026-07-08"
    )).toEqual({
      previousStreak: 2,
      currentStreak: 3,
      longestStreak: 4,
      streakStartedAt: "2026-07-06",
    });
  });

  test("calculateNextParticipationStreak usa data atual quando início falta", () => {
    expect(calculateNextParticipationStreak(
      {
        current_streak: 1,
        longest_streak: 1,
        last_game_date: "2026-07-07",
      },
      "2026-07-08"
    )).toEqual({
      previousStreak: 1,
      currentStreak: 2,
      longestStreak: 2,
      streakStartedAt: "2026-07-08",
    });
  });

  test("calculateNextParticipationStreak MANTÉM sequência semanal (FIX #4150)", () => {
    // Lacuna de 7 dias (pelada semanal) mantém a sequência com a janela de 8.
    expect(calculateNextParticipationStreak(
      {
        currentStreak: 5,
        longestStreak: 5,
        lastGameDate: "2026-07-01",
        streakStartedAt: "2026-06-27",
      },
      "2026-07-08"
    )).toEqual({
      previousStreak: 5,
      currentStreak: 6,
      longestStreak: 6,
      streakStartedAt: "2026-06-27",
    });
  });

  test("calculateNextParticipationStreak reinicia quando a lacuna passa da janela (#4150)", () => {
    // Lacuna de 9 dias (> janela de 8) zera.
    expect(calculateNextParticipationStreak(
      {
        currentStreak: 5,
        longestStreak: 5,
        lastGameDate: "2026-07-01",
        streakStartedAt: "2026-06-27",
      },
      "2026-07-10"
    )).toEqual({
      previousStreak: 5,
      currentStreak: 1,
      longestStreak: 5,
      streakStartedAt: "2026-07-10",
    });
  });

  test("calculateNextParticipationStreak: mesmo dia não incrementa (#4150)", () => {
    // Duas peladas no mesmo dia contam como 1 da sequência (paridade KMP).
    expect(calculateNextParticipationStreak(
      {
        current_streak: 3,
        longest_streak: 3,
        last_game_date: "2026-07-08",
        streak_started_at: "2026-07-06",
      },
      "2026-07-08"
    )).toEqual({
      previousStreak: 3,
      currentStreak: 3,
      longestStreak: 3,
      streakStartedAt: "2026-07-06",
    });
  });

  test("calculateNextParticipationStreak inicia quando datas legadas faltam", () => {
    expect(calculateNextParticipationStreak(undefined, "2026-07-08"))
      .toEqual({
        previousStreak: 0,
        currentStreak: 1,
        longestStreak: 1,
        streakStartedAt: "2026-07-08",
      });
  });

  test("calculateNextParticipationStreak preserva estado quando jogo antigo finaliza depois", () => {
    expect(calculateNextParticipationStreak(
      {
        current_streak: 6,
        longest_streak: 9,
        last_game_date: "2026-07-19",
        streak_started_at: "2026-07-14",
      },
      "2026-07-08"
    )).toEqual({
      previousStreak: 6,
      currentStreak: 6,
      longestStreak: 9,
      streakStartedAt: "2026-07-14",
    });
  });

  test("calculateNextParticipationStreak clampa valores negativos legados quando jogo antigo finaliza depois", () => {
    expect(calculateNextParticipationStreak(
      {
        current_streak: -3,
        longest_streak: -1,
        last_game_date: "2026-07-19",
      },
      "2026-07-08"
    )).toEqual({
      previousStreak: 0,
      currentStreak: 0,
      longestStreak: 0,
      streakStartedAt: "2026-07-19",
    });
  });

  test("hasNewerParticipationStreakMarker detecta marcador mais recente", () => {
    expect(hasNewerParticipationStreakMarker({
      last_game_date: "2026-07-19",
    }, "2026-07-08")).toBe(true);
    expect(hasNewerParticipationStreakMarker({
      last_game_date: "2026-07-08",
    }, "2026-07-08")).toBe(false);
  });

  test("calculateStreakXp aplica marcos progressivos", () => {
    expect(calculateStreakXp(2, settings)).toBe(0);
    expect(calculateStreakXp(3, settings)).toBe(15);
    expect(calculateStreakXp(5, settings)).toBe(30);
    expect(calculateStreakXp(7, settings)).toBe(50);
    expect(calculateStreakXp(10, settings)).toBe(80);
    expect(calculateStreakXp(Number.NaN, settings)).toBe(0);
    expect(calculateStreakXp(Number.POSITIVE_INFINITY, settings)).toBe(0);
  });
});

// ==========================================
// checkMilestones
// ==========================================

describe("Index - checkMilestones", () => {
  const baseStats: UserStatistics = {
    totalGames: 0,
    totalGoals: 0,
    totalAssists: 0,
    totalSaves: 0,
    totalYellowCards: 0,
    totalRedCards: 0,
    gamesWon: 0,
    gamesLost: 0,
    gamesDraw: 0,
    bestPlayerCount: 0,
    worstPlayerCount: 0,
    currentMvpStreak: 0,
  };

  test("deve retornar vazio quando nenhum milestone atingido", () => {
    const result = checkMilestones(baseStats, []);
    expect(result.newMilestones).toEqual([]);
    expect(result.xp).toBe(0);
  });

  test("deve desbloquear GAMES_10 com 10 jogos", () => {
    const stats = { ...baseStats, totalGames: 10 };
    const result = checkMilestones(stats, []);
    expect(result.newMilestones).toContain("GAMES_10");
    expect(result.xp).toBeGreaterThan(0);
  });

  test("deve desbloquear múltiplos milestones simultaneamente", () => {
    const stats = { ...baseStats, totalGames: 50, totalGoals: 25 };
    const result = checkMilestones(stats, []);

    expect(result.newMilestones).toContain("GAMES_10");
    expect(result.newMilestones).toContain("GAMES_25");
    expect(result.newMilestones).toContain("GAMES_50");
    expect(result.newMilestones).toContain("GOALS_10");
    expect(result.newMilestones).toContain("GOALS_25");
  });

  test("não deve desbloquear milestones já alcançados", () => {
    const stats = { ...baseStats, totalGames: 50 };
    const result = checkMilestones(stats, ["GAMES_10", "GAMES_25"]);

    expect(result.newMilestones).not.toContain("GAMES_10");
    expect(result.newMilestones).not.toContain("GAMES_25");
    expect(result.newMilestones).toContain("GAMES_50");
  });

  test("deve calcular XP correto para milestone GAMES_100", () => {
    const stats = { ...baseStats, totalGames: 100 };
    const achieved = ["GAMES_10", "GAMES_25", "GAMES_50"];
    const result = checkMilestones(stats, achieved);

    expect(result.newMilestones).toContain("GAMES_100");
    // GAMES_100 = 500 XP
    const games100Milestone = MILESTONES.find(m => m.name === "GAMES_100");
    expect(games100Milestone?.xpReward).toBe(500);
  });

  test("deve desbloquear milestones de MVP", () => {
    const stats = { ...baseStats, bestPlayerCount: 10 };
    const result = checkMilestones(stats, ["MVP_5"]);

    expect(result.newMilestones).toContain("MVP_10");
    expect(result.newMilestones).not.toContain("MVP_5");
  });

  test("deve desbloquear milestones de vitórias", () => {
    const stats = { ...baseStats, gamesWon: 25 };
    const result = checkMilestones(stats, []);

    expect(result.newMilestones).toContain("WINS_10");
    expect(result.newMilestones).toContain("WINS_25");
  });

  test("deve desbloquear milestones de defesas", () => {
    const stats = { ...baseStats, totalSaves: 100 };
    const result = checkMilestones(stats, []);

    expect(result.newMilestones).toContain("SAVES_25");
    expect(result.newMilestones).toContain("SAVES_50");
    expect(result.newMilestones).toContain("SAVES_100");
  });

  test("preserva milestones menores quando um milestone maior estoura o teto", () => {
    const result = fitMilestonesWithinGameXpCap(450, [
      "GAMES_100",
      "GOALS_10",
    ]);

    expect(result.appliedMilestones).toEqual([
      "GOALS_10",
    ]);
    expect(result.appliedXp).toBe(50);
    expect(result.overflowMilestones).toEqual([
      "GAMES_100",
    ]);
  });

  test("não aplica milestone quando o teto já foi alcançado sem ele", () => {
    const result = fitMilestonesWithinGameXpCap(500, [
      "GOALS_10",
    ]);

    expect(result.appliedMilestones).toEqual([]);
    expect(result.appliedXp).toBe(0);
    expect(result.overflowMilestones).toEqual([
      "GOALS_10",
    ]);
  });

  test("fitMilestonesWithinGameXpCap trata baseXp NaN com segurança e deduplica milestones", () => {
    const nanBase = fitMilestonesWithinGameXpCap(Number.NaN, [
      "GAMES_100",
      "GOALS_10",
      "GOALS_10",
    ]);
    expect(nanBase.appliedXp).toBeLessThanOrEqual(500);
    expect(nanBase.appliedMilestones).toEqual(["GOALS_10"]);
    expect(nanBase.overflowMilestones).toEqual(["GAMES_100"]);
  });
});

// ==========================================
// getWeekKey
// ==========================================

describe("Index - getWeekKey", () => {
  test("deve retornar formato YYYY-W## correto", () => {
    const date = new Date("2026-01-15");
    const result = getWeekKey(date);

    expect(result).toMatch(/^\d{4}-W\d{2}$/);
    expect(result.startsWith("2026-W")).toBe(true);
  });

  test("deve retornar semana diferente para datas em semanas diferentes", () => {
    const week1 = getWeekKey(new Date("2026-01-05"));
    const week2 = getWeekKey(new Date("2026-01-12"));

    expect(week1).not.toBe(week2);
  });

  test("deve retornar mesma semana para datas na mesma semana", () => {
    const monday = getWeekKey(new Date("2026-01-05"));
    const tuesday = getWeekKey(new Date("2026-01-06"));

    expect(monday).toBe(tuesday);
  });

  test("deve lidar com virada de ano", () => {
    const result = getWeekKey(new Date("2026-12-31"));
    expect(result).toMatch(/^\d{4}-W\d{2}$/);
  });

  test("deve pad com zero para semanas < 10", () => {
    const result = getWeekKey(new Date("2026-01-05"));
    // Deve ter W seguido de 2 dígitos
    const weekPart = result.split("-W")[1];
    expect(weekPart.length).toBe(2);
  });
});

// ==========================================
// toGameConfirmation
// ==========================================

describe("Index - toGameConfirmation", () => {
  test("deve converter dados com formato snake_case", () => {
    const raw = {
      user_id: "user1",
      status: "CONFIRMED",
      position: "STRIKER",
      goals: 3,
      assists: 1,
      saves: 0,
      yellow_cards: 1,
      red_cards: 0,
      game_id: "game1",
      is_worst_player: false,
    };

    const result = toGameConfirmation(raw);
    expect(result.userId).toBe("user1");
    expect(result.status).toBe("CONFIRMED");
    expect(result.position).toBe("STRIKER");
    expect(result.goals).toBe(3);
    expect(result.assists).toBe(1);
    expect(result.saves).toBe(0);
    expect(result.yellowCards).toBe(1);
    expect(result.redCards).toBe(0);
    expect(result.game_id).toBe("game1");
    expect(result.is_worst_player).toBe(false);
  });

  test("deve converter dados com formato camelCase", () => {
    const confirmedAt = {toDate: () => new Date("2026-07-19T12:00:00.000Z")};
    const checkedInAt = {toDate: () => new Date("2026-07-19T12:10:00.000Z")};
    const raw = {
      userId: "user2",
      status: "CONFIRMED",
      position: "GOALKEEPER",
      goals: 0,
      assists: 0,
      saves: 5,
      yellowCards: 0,
      redCards: 0,
      gameId: "game2",
      isWorstPlayer: true,
      confirmedAt,
      checkedInAt,
      lastMinuteSaverEligible: true,
      wasWaitlistPromoted: true,
      waitlistPromotedAt: confirmedAt,
    };

    const result = toGameConfirmation(raw);
    expect(result.userId).toBe("user2");
    expect(result.saves).toBe(5);
    expect(result.game_id).toBe("game2");
    expect(result.is_worst_player).toBe(true);
    expect(result.confirmedAt).toBe(confirmedAt);
    expect(result.checkedInAt).toBe(checkedInAt);
    expect(result.lastMinuteSaverEligible).toBe(true);
    expect(result.wasWaitlistPromoted).toBe(true);
    expect(result.waitlistPromotedAt).toBe(confirmedAt);
  });

  test("deve preservar timestamps snake_case de confirmação, check-in e waitlist", () => {
    const confirmedAt = {seconds: 1};
    const checkedInAt = {seconds: 2};
    const waitlistPromotedAt = {seconds: 3};
    const raw = {
      user_id: "user-snake",
      confirmed_at: confirmedAt,
      checked_in_at: checkedInAt,
      waitlist_promoted_at: waitlistPromotedAt,
    };

    const result = toGameConfirmation(raw);
    expect(result.confirmedAt).toBe(confirmedAt);
    expect(result.checkedInAt).toBe(checkedInAt);
    expect(result.waitlistPromotedAt).toBe(waitlistPromotedAt);
  });

  test("deve usar valores padrão para campos ausentes", () => {
    const raw = {};
    const result = toGameConfirmation(raw);

    expect(result.userId).toBe("");
    expect(result.status).toBe("CONFIRMED");
    expect(result.position).toBe("");
    expect(result.goals).toBe(0);
    expect(result.assists).toBe(0);
    expect(result.saves).toBe(0);
    expect(result.yellowCards).toBe(0);
    expect(result.redCards).toBe(0);
    expect(result.hasExplicitYellowCards).toBe(false);
    expect(result.hasExplicitRedCards).toBe(false);
    expect(result.game_id).toBe("");
    expect(result.is_worst_player).toBe(false);
  });

  test("preserva evidência explícita de cartões zerados para Fair Play", () => {
    const result = toGameConfirmation({
      user_id: "user-cards",
      yellow_cards: 0,
      red_cards: 0,
    });

    expect(result.yellowCards).toBe(0);
    expect(result.redCards).toBe(0);
    expect(result.hasExplicitYellowCards).toBe(true);
    expect(result.hasExplicitRedCards).toBe(true);
  });

  test("deve converter strings numéricas para Number", () => {
    const raw = {
      user_id: "user3",
      goals: "2",
      assists: "1",
      saves: "0",
    };

    const result = toGameConfirmation(raw);
    expect(result.goals).toBe(2);
    expect(result.assists).toBe(1);
    expect(result.saves).toBe(0);
  });

  test("marca sinal de presença e bloqueia ausente moderno", () => {
    const result = toGameConfirmation({
      user_id: "user4",
      status: "CONFIRMED",
      checked_in: false,
      was_present: false,
    });

    expect(result.hasPresenceSignal).toBe(true);
    expect(isParticipationEligible(result)).toBe(false);
  });

  test("mantém compatibilidade para confirmação legada sem presença", () => {
    const result = toGameConfirmation({
      user_id: "legacy",
      status: "CONFIRMED",
    });

    expect(result.hasPresenceSignal).toBe(false);
    expect(isParticipationEligible(result)).toBe(true);
  });

  test("valida docs brutos de votação com presença real", () => {
    expect(isRawParticipationEligible({
      user_id: "checked",
      status: "CONFIRMED",
      checked_in: true,
    })).toBe(true);
    expect(isRawParticipationEligible({
      user_id: "absent",
      status: "CONFIRMED",
      was_present: false,
    })).toBe(false);
  });
});

// ==========================================
// toTeam
// ==========================================

describe("Index - toTeam", () => {
  test("deve converter dados com formato snake_case", () => {
    const raw = {
      player_ids: ["user1", "user2", "user3"],
      score: 3,
    };

    const result = toTeam("team1", raw);
    expect(result.id).toBe("team1");
    expect(result.playerIds).toEqual(["user1", "user2", "user3"]);
    expect(result.score).toBe(3);
  });

  test("deve converter dados com formato camelCase", () => {
    const raw = {
      playerIds: ["user4", "user5"],
      score: 1,
    };

    const result = toTeam("team2", raw);
    expect(result.playerIds).toEqual(["user4", "user5"]);
    expect(result.score).toBe(1);
  });

  test("deve usar id do documento se raw.id não existir", () => {
    const raw = { player_ids: [], score: 0 };
    const result = toTeam("doc_id", raw);
    expect(result.id).toBe("doc_id");
  });

  test("deve usar raw.id se existir", () => {
    const raw = { id: "custom_id", player_ids: [], score: 0 };
    const result = toTeam("doc_id", raw);
    expect(result.id).toBe("custom_id");
  });

  test("deve usar valores padrão para campos ausentes", () => {
    const raw = {};
    const result = toTeam("team3", raw);

    expect(result.id).toBe("team3");
    expect(result.playerIds).toEqual([]);
    expect(result.score).toBe(0);
  });
});

// ==========================================
// toLiveScore
// ==========================================

describe("Index - toLiveScore", () => {
  test("deve retornar null para undefined", () => {
    expect(toLiveScore(undefined)).toBeNull();
  });

  test("deve retornar null para null", () => {
    expect(toLiveScore(null)).toBeNull();
  });

  test("deve converter dados com formato snake_case", () => {
    const raw = {
      game_id: "game1",
      team1_id: "team1",
      team2_id: "team2",
      team1_score: 3,
      team2_score: 1,
    };

    const result = toLiveScore(raw);
    expect(result).not.toBeNull();
    expect(result!.gameId).toBe("game1");
    expect(result!.team1Id).toBe("team1");
    expect(result!.team2Id).toBe("team2");
    expect(result!.team1Score).toBe(3);
    expect(result!.team2Score).toBe(1);
  });

  test("deve converter dados com formato camelCase", () => {
    const raw = {
      gameId: "game2",
      team1Id: "teamA",
      team2Id: "teamB",
      team1Score: 2,
      team2Score: 2,
    };

    const result = toLiveScore(raw);
    expect(result!.gameId).toBe("game2");
    expect(result!.team1Score).toBe(2);
    expect(result!.team2Score).toBe(2);
  });

  test("deve usar valores padrão para campos ausentes", () => {
    const raw = {};
    const result = toLiveScore(raw);

    expect(result!.gameId).toBe("");
    expect(result!.team1Id).toBe("");
    expect(result!.team2Id).toBe("");
    expect(result!.team1Score).toBe(0);
    expect(result!.team2Score).toBe(0);
  });
});

// ==========================================
// getGameDate
// ==========================================

describe("Index - getGameDate", () => {
  test("deve retornar data atual quando game é undefined", () => {
    const before = Date.now();
    const result = getGameDate(undefined);
    const after = Date.now();

    expect(result.getTime()).toBeGreaterThanOrEqual(before);
    expect(result.getTime()).toBeLessThanOrEqual(after);
  });

  test("deve usar dateTime (Timestamp) quando disponível", () => {
    const fixedDate = new Date("2026-06-15T20:00:00Z");
    const game: any = {
      dateTime: { toDate: () => fixedDate },
      date: "2026-01-01",
      owner_id: "owner1",
      status: "FINISHED",
    };

    const result = getGameDate(game);
    expect(result).toEqual(fixedDate);
  });

  test("deve usar campo date quando dateTime não disponível", () => {
    const game: any = {
      dateTime: undefined,
      date: "2026-03-20",
      owner_id: "owner1",
      status: "FINISHED",
    };

    const result = getGameDate(game);
    expect(result.getUTCFullYear()).toBe(2026);
    expect(result.getUTCMonth()).toBe(2); // Março = 2 (0-indexed)
    expect(result.getUTCDate()).toBe(20);
  });

  test("deve retornar data atual para data inválida", () => {
    const game: any = {
      dateTime: undefined,
      date: "invalid",
      owner_id: "owner1",
      status: "FINISHED",
    };

    const before = Date.now();
    const result = getGameDate(game);
    const after = Date.now();

    expect(result.getTime()).toBeGreaterThanOrEqual(before);
    expect(result.getTime()).toBeLessThanOrEqual(after);
  });

  test("deve priorizar dateTime sobre date", () => {
    const timestampDate = new Date("2026-05-01T15:00:00Z");
    const game: any = {
      dateTime: { toDate: () => timestampDate },
      date: "2026-12-31",
      owner_id: "owner1",
      status: "FINISHED",
    };

    const result = getGameDate(game);
    expect(result).toEqual(timestampDate);
  });
});

// ==========================================
// LEVELS & MILESTONES Constants
// ==========================================

describe("Index - Constants", () => {
  test("LEVELS deve ter 21 níveis (0-20) — FIX #584/H14", () => {
    // ANTES (bug): hardcoded 11 entries (cap level 10).
    // AGORA: 21 níveis derivados de shared/xp-constants.json.
    expect(LEVELS).toHaveLength(21);
    expect(LEVELS[0].level).toBe(0);
    expect(LEVELS[10].level).toBe(10);
    expect(LEVELS[20].level).toBe(20);
    expect(LEVELS[20].name).toBe("Pelé");
  });

  test("LEVELS deve estar ordenado por xpRequired", () => {
    for (let i = 1; i < LEVELS.length; i++) {
      expect(LEVELS[i].xpRequired).toBeGreaterThan(LEVELS[i - 1].xpRequired);
    }
  });

  test("LEVELS deve ter nomes únicos", () => {
    const names = LEVELS.map(l => l.name);
    const uniqueNames = new Set(names);
    expect(uniqueNames.size).toBe(names.length);
  });

  test("MILESTONES deve ter xpReward positivo", () => {
    for (const m of MILESTONES) {
      expect(m.xpReward).toBeGreaterThan(0);
    }
  });

  test("MILESTONES deve ter thresholds positivos", () => {
    for (const m of MILESTONES) {
      expect(m.threshold).toBeGreaterThan(0);
    }
  });

  test("MILESTONES deve ter nomes únicos", () => {
    const names = MILESTONES.map(m => m.name);
    const uniqueNames = new Set(names);
    expect(uniqueNames.size).toBe(names.length);
  });
});

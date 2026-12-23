/**
 * Testes unitários do motor duplo de XP de Colaborador (`functions/src/xp/contributor-xp.ts`).
 */

const mockDocs = new Map<string, Record<string, unknown>>();

function makeSnap(path: string) {
  const data = mockDocs.get(path);
  return {
    exists: data !== undefined,
    id: path.split("/").pop() || "",
    data: () => (data ? {...data} : undefined),
  };
}

function applyUpdate(path: string, patch: Record<string, unknown>) {
  const current = {...(mockDocs.get(path) || {})};
  for (const [k, v] of Object.entries(patch)) {
    if (v && typeof v === "object" && "__increment" in v) {
      const inc = (v as {__increment: number}).__increment;
      current[k] = (typeof current[k] === "number" ? (current[k] as number) : 0) + inc;
    } else if (v && typeof v === "object" && "__serverTimestamp" in v) {
      current[k] = new Date("2026-12-23T12:00:00Z");
    } else {
      current[k] = v;
    }
  }
  mockDocs.set(path, current);
}

function makeDocRef(path: string) {
  return {
    path,
    id: path.split("/").pop() || "",
    collection: (sub: string) => makeCollectionRef(`${path}/${sub}`),
    get: async () => makeSnap(path),
    set: async (data: Record<string, unknown>) => applyUpdate(path, data),
    update: async (data: Record<string, unknown>) => applyUpdate(path, data),
  };
}

function makeCollectionRef(path: string) {
  return {
    doc: (id: string) => makeDocRef(`${path}/${id}`),
  };
}

const mockDb = {
  collection: (name: string) => makeCollectionRef(name),
  runTransaction: async <T>(
    fn: (tx: {
      get: (ref: ReturnType<typeof makeDocRef>) => Promise<ReturnType<typeof makeSnap>>;
      set: (ref: ReturnType<typeof makeDocRef>, data: Record<string, unknown>) => void;
      update: (ref: ReturnType<typeof makeDocRef>, data: Record<string, unknown>) => void;
    }) => Promise<T>
  ): Promise<T> => {
    const writes: Array<() => void> = [];
    const tx = {
      get: async (ref: ReturnType<typeof makeDocRef>) => makeSnap(ref.path),
      set: (ref: ReturnType<typeof makeDocRef>, data: Record<string, unknown>) => {
        writes.push(() => applyUpdate(ref.path, data));
      },
      update: (ref: ReturnType<typeof makeDocRef>, data: Record<string, unknown>) => {
        writes.push(() => applyUpdate(ref.path, data));
      },
    };
    const result = await fn(tx);
    for (const w of writes) w();
    return result;
  },
};

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    increment: (n: number) => ({__increment: n}),
    serverTimestamp: () => ({__serverTimestamp: true}),
  },
}));

jest.mock("../src/_db", () => ({
  db: () => mockDb,
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
  },
}));

import {
  awardContributorXp,
  brtIsoWeekKey,
  resolveContributorTierFromXp,
} from "../src/xp/contributor-xp";
import {brtDateKey} from "../src/xp/streaks";

describe("Contributor Dual-XP Engine", () => {
  beforeEach(() => {
    mockDocs.clear();
    mockDocs.set("users/u1", {
      experience_points: 90,
      contributor_xp: 0,
      level: 0,
    });
  });

  it("resolveContributorTierFromXp classifica corretamente os 4 tiers", () => {
    expect(resolveContributorTierFromXp(0)).toBe("OLHEIRO");
    expect(resolveContributorTierFromXp(49)).toBe("OLHEIRO");
    expect(resolveContributorTierFromXp(50)).toBe("BOLEIRO_VERIFICADO");
    expect(resolveContributorTierFromXp(149)).toBe("BOLEIRO_VERIFICADO");
    expect(resolveContributorTierFromXp(150)).toBe("CURADOR");
    expect(resolveContributorTierFromXp(399)).toBe("CURADOR");
    expect(resolveContributorTierFromXp(400)).toBe("EMBAIXADOR");
    expect(resolveContributorTierFromXp(1200)).toBe("EMBAIXADOR");
  });

  it("soma em experience_points e contributor_xp, sobe de nível, grava xp_log e libera badge", async () => {
    const res = await awardContributorXp({
      uid: "u1",
      action: "VENUE_CREATE",
      eventId: "loc-1",
      locationId: "loc-1",
      rawXp: 30,
      reason: "Criação de quadra",
    });

    expect(res.xpAwarded).toBe(30);
    expect(res.alreadyProcessed).toBe(false);
    expect(res.dailyCapReached).toBe(false);
    expect(res.totalXp).toBe(120);
    expect(res.contributorXp).toBe(30);
    expect(res.levelAfter).toBe(1);
    expect(res.tier).toBe("OLHEIRO");
    expect(res.unlockedBadges).toEqual(["contrib_primeiro_passo"]);

    const user = mockDocs.get("users/u1");
    expect(user?.experience_points).toBe(120);
    expect(user?.contributor_xp).toBe(30);
    expect(user?.level).toBe(1);
    expect(user?.contributor_tier).toBe("OLHEIRO");

    const log = mockDocs.get("xp_logs/contrib_VENUE_CREATE_loc-1_user_u1");
    expect(log).toBeDefined();
    expect(log?.source).toBe("venue_contribution");
    expect(log?.xp_earned).toBe(30);
    expect(log?.game_result).toBe("COMMUNITY_CONTRIBUTION");

    expect(mockDocs.get("users/u1/badges/contrib_primeiro_passo")).toBeDefined();
    expect(mockDocs.get("user_badges/u1_contrib_primeiro_passo")).toBeDefined();
  });

  it("é idempotente para o mesmo action + eventId + uid", async () => {
    await awardContributorXp({
      uid: "u1",
      action: "PHOTO_SUBMIT",
      eventId: "photo-1",
      locationId: "loc-1",
      rawXp: 15,
      reason: "Foto enviada",
    });
    const second = await awardContributorXp({
      uid: "u1",
      action: "PHOTO_SUBMIT",
      eventId: "photo-1",
      locationId: "loc-1",
      rawXp: 15,
      reason: "Foto enviada",
    });

    expect(second.alreadyProcessed).toBe(true);
    expect(second.xpAwarded).toBe(0);
    expect(mockDocs.get("users/u1")?.contributor_xp).toBe(15);
    expect(mockDocs.get("users/u1")?.experience_points).toBe(105);
  });

  it("respeita o teto diário BRT de 150 XP (crédito parcial e bloqueio)", async () => {
    const today = brtDateKey(new Date());
    mockDocs.set("users/u1", {
      experience_points: 100,
      contributor_xp: 140,
      level: 1,
      contributor_xp_daily_key: today,
      contributor_xp_daily_total: 140,
    });

    const partial = await awardContributorXp({
      uid: "u1",
      action: "PRICE_REPORT",
      eventId: "p-1",
      locationId: "loc-1",
      rawXp: 25,
      reason: "Preço com check-in",
    });
    expect(partial.xpAwarded).toBe(10);
    expect(partial.dailyCapReached).toBe(true);
    expect(partial.contributorXp).toBe(150);
    expect(partial.tier).toBe("CURADOR");
    expect(partial.unlockedBadges).toEqual(
      expect.arrayContaining([
        "contrib_primeiro_passo",
        "contrib_olheiro_ativo",
        "contrib_fiscal_de_quadra",
      ])
    );

    const blocked = await awardContributorXp({
      uid: "u1",
      action: "COMMUNITY_POST",
      eventId: "post-1",
      locationId: "loc-1",
      rawXp: 5,
      reason: "Resenha",
    });
    expect(blocked.xpAwarded).toBe(0);
    expect(blocked.dailyCapReached).toBe(true);
    expect(mockDocs.get("users/u1")?.contributor_xp).toBe(150);
  });

  it("reseta o contador diário na virada de dia BRT", async () => {
    mockDocs.set("users/u1", {
      experience_points: 500,
      contributor_xp: 390,
      level: 2,
      contributor_xp_daily_key: "2020-01-01",
      contributor_xp_daily_total: 150,
    });

    const res = await awardContributorXp({
      uid: "u1",
      action: "CROSS_VALIDATION_VOTE",
      eventId: "val-1",
      locationId: "loc-1",
      rawXp: 15,
      reason: "Validação cruzada",
    });
    expect(res.xpAwarded).toBe(15);
    expect(res.dailyCapReached).toBe(false);
    expect(res.contributorXp).toBe(405);
    expect(res.tier).toBe("EMBAIXADOR");
    expect(res.unlockedBadges).toContain("contrib_embaixador_das_quadras");
  });

  it("calcula streak semanal BRT e paga bônus ao atingir 2, 4 e 8 semanas", async () => {
    const now = new Date();
    const currentWeek = brtIsoWeekKey(now);
    const prevWeek = brtIsoWeekKey(new Date(now.getTime() - 7 * 86400000));

    mockDocs.set("users/u1", {
      experience_points: 100,
      contributor_xp: 50,
      level: 1,
      contributor_last_week_key: prevWeek,
      contributor_weekly_streak: 1,
      contributor_best_weekly_streak: 1,
    });

    const week2 = await awardContributorXp({
      uid: "u1",
      action: "POST_GAME_MISSION",
      eventId: "g-w2",
      locationId: "loc-1",
      rawXp: 25,
      reason: "Missão pós-jogo",
    });
    expect(week2.weeklyStreak).toBe(2);
    expect(week2.weeklyStreakBonus).toBe(25);
    expect(week2.xpAwarded).toBe(50);

    // Mesma semana não paga bônus duplicado
    const sameWeek = await awardContributorXp({
      uid: "u1",
      action: "COMMUNITY_POST",
      eventId: "p-w2",
      locationId: "loc-1",
      rawXp: 5,
      reason: "Resenha",
    });
    expect(sameWeek.weeklyStreak).toBe(2);
    expect(sameWeek.weeklyStreakBonus).toBe(0);
    expect(mockDocs.get("users/u1")?.contributor_last_week_key).toBe(currentWeek);

    // Marco de 4 semanas
    mockDocs.set("users/u1", {
      experience_points: 200,
      contributor_xp: 100,
      level: 1,
      contributor_last_week_key: prevWeek,
      contributor_weekly_streak: 3,
      contributor_best_weekly_streak: 3,
    });
    const week4 = await awardContributorXp({
      uid: "u1",
      action: "POST_GAME_MISSION",
      eventId: "g-w4",
      locationId: "loc-1",
      rawXp: 25,
      reason: "Missão pós-jogo",
    });
    expect(week4.weeklyStreak).toBe(4);
    expect(week4.weeklyStreakBonus).toBe(60);

    // Marco de 8 semanas
    mockDocs.set("users/u1", {
      experience_points: 300,
      contributor_xp: 200,
      level: 1,
      contributor_last_week_key: prevWeek,
      contributor_weekly_streak: 7,
      contributor_best_weekly_streak: 7,
    });
    const week8 = await awardContributorXp({
      uid: "u1",
      action: "POST_GAME_MISSION",
      eventId: "g-w8",
      locationId: "loc-1",
      rawXp: 25,
      reason: "Missão pós-jogo",
    });
    expect(week8.weeklyStreak).toBe(8);
    expect(week8.weeklyStreakBonus).toBe(120);

    // Reset após semana perdida
    mockDocs.set("users/u1", {
      experience_points: 400,
      contributor_xp: 300,
      level: 2,
      contributor_last_week_key: "2020-W01",
      contributor_weekly_streak: 9,
      contributor_best_weekly_streak: 9,
    });
    const reset = await awardContributorXp({
      uid: "u1",
      action: "COMMUNITY_POST",
      eventId: "p-reset",
      locationId: "loc-1",
      rawXp: 5,
      reason: "Resenha",
    });
    expect(reset.weeklyStreak).toBe(1);
    expect(reset.weeklyStreakBonus).toBe(0);
    expect(mockDocs.get("users/u1")?.contributor_best_weekly_streak).toBe(9);
  });
});

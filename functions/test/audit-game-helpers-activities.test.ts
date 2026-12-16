const store = new Map<string, Record<string, unknown>>();
const whereInCalls: Array<{collection: string; ids: unknown[]}> = [];

function normalizePath(path: string): string {
  return path.replace(/\/+/g, "/");
}

function makeSnapshot(path: string, data?: Record<string, unknown>) {
  const normalized = normalizePath(path);
  return {
    id: normalized.split("/").pop() ?? "",
    path: normalized,
    exists: data !== undefined,
    ref: makeDocRef(normalized),
    data: () => data,
  };
}

function makeDocRef(path: string): any {
  const normalized = normalizePath(path);
  return {
    id: normalized.split("/").pop() ?? "",
    path: normalized,
    get: jest.fn(async () => makeSnapshot(normalized, store.get(normalized))),
    collection: jest.fn((sub: string) => makeCollectionRef(`${normalized}/${sub}`)),
  };
}

function makeQueryRef(
  collectionName: string,
  filters: Array<{field: string; op: string; value: unknown}> = [],
): any {
  return {
    _isQuery: true,
    collectionName,
    filters,
    where(field: string, op: string, value: unknown) {
      if (op === "in" && Array.isArray(value)) {
        whereInCalls.push({collection: collectionName, ids: value});
      }
      return makeQueryRef(collectionName, [...filters, {field, op, value}]);
    },
    limit() {
      return this;
    },
    get: jest.fn(async () => {
      const prefix = `${normalizePath(collectionName)}/`;
      const docs: Array<ReturnType<typeof makeSnapshot>> = [];
      for (const [docPath, data] of store.entries()) {
        if (!docPath.startsWith(prefix)) continue;
        const rest = docPath.slice(prefix.length);
        if (rest.includes("/")) continue;
        const matches = filters.every((f) => {
          if (f.op === "in" && Array.isArray(f.value)) {
            const fieldVal = f.field === "__name__" ? rest : data[f.field];
            return f.value.includes(fieldVal);
          }
          if (f.op === "==") {
            return data[f.field] === f.value;
          }
          return true;
        });
        if (matches) {
          docs.push(makeSnapshot(docPath, data));
        }
      }
      return {empty: docs.length === 0, size: docs.length, docs};
    }),
  };
}

function makeCollectionRef(name: string) {
  return {
    doc: jest.fn((id?: string) => makeDocRef(`${name}/${id ?? "auto"}`)),
    where: jest.fn((field: string, op: string, value: unknown) => {
      if (op === "in" && Array.isArray(value)) {
        whereInCalls.push({collection: name, ids: value});
      }
      return makeQueryRef(name, [{field, op, value}]);
    }),
  };
}

const mockFieldValue = {
  serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
  increment: jest.fn((value: number) => ({_increment: value})),
  arrayUnion: jest.fn((...items: unknown[]) => ({_arrayUnion: items})),
};

const mockTimestamp = {
  now: jest.fn(() => ({toDate: () => new Date(), toMillis: () => Date.now()})),
  fromDate: jest.fn((date: Date) => ({
    toDate: () => date,
    toMillis: () => date.getTime(),
  })),
};

function mergeWithSentinels(
  base: Record<string, unknown>,
  data: Record<string, unknown>,
): Record<string, unknown> {
  const result = {...base};
  for (const [key, val] of Object.entries(data)) {
    if (val && typeof val === "object" && "_increment" in val) {
      const prev =
        typeof result[key] === "number" && Number.isFinite(result[key]) ?
          (result[key] as number) :
          0;
      result[key] = prev + (val as {_increment: number})._increment;
    } else {
      result[key] = val;
    }
  }
  return result;
}

function applySet(
  path: string,
  data: Record<string, unknown>,
  options?: {merge?: boolean},
) {
  const normalized = normalizePath(path);
  const base = options?.merge ? (store.get(normalized) ?? {}) : {};
  store.set(normalized, mergeWithSentinels(base, data));
}

function applyUpdate(path: string, data: Record<string, unknown>) {
  const normalized = normalizePath(path);
  store.set(normalized, mergeWithSentinels(store.get(normalized) ?? {}, data));
}

const mockFirestoreInstance = {
  collection: jest.fn((name: string) => makeCollectionRef(name)),
  runTransaction: jest.fn(async (callback: (tx: any) => Promise<any>) => {
    const tx = {
      get: jest.fn(async (target: any) => {
        if (target && target._isQuery) {
          return target.get();
        }
        return makeSnapshot(target.path, store.get(normalizePath(target.path)));
      }),
      set: jest.fn((ref: {path: string}, data: Record<string, unknown>, opt?: {merge?: boolean}) => {
        applySet(ref.path, data, opt);
      }),
      update: jest.fn((ref: {path: string}, data: Record<string, unknown>) => {
        applyUpdate(ref.path, data);
      }),
    };
    return callback(tx);
  }),
};

const mockAdminFirestore = Object.assign(jest.fn(() => mockFirestoreInstance), {
  FieldValue: mockFieldValue,
  FieldPath: {documentId: jest.fn(() => "__name__")},
  Timestamp: mockTimestamp,
});

jest.mock("firebase-admin", () => ({
  apps: [{name: "test"}],
  initializeApp: jest.fn(),
  firestore: mockAdminFirestore,
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: mockFieldValue,
  FieldPath: {documentId: jest.fn(() => "__name__")},
  Timestamp: mockTimestamp,
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
    debug: jest.fn(),
  },
}));

jest.mock("firebase-functions/v2/firestore", () => ({
  onDocumentUpdated: jest.fn((_config: unknown, handler: unknown) => handler),
}));

jest.mock("../src/_db", () => ({
  db: jest.fn(() => mockFirestoreInstance),
}));

import {generateGameFinishedActivityDirect} from "../src/activities";
import {
  fetchAllStats,
  fetchAllStreaks,
  fetchAllUsers,
  toGameConfirmation,
  toTeam,
} from "../src/game/helpers";
import {normalizeGamificationSettings} from "../src/xp/bonus-rules";
import {processSinglePlayerXp} from "../src/xp/player-xp-transaction";

describe("Front 4 audit fixes — activities, helpers, and XP transaction", () => {
  beforeEach(() => {
    store.clear();
    whereInCalls.length = 0;
    jest.clearAllMocks();
  });

  test("generateGameFinishedActivityDirect evita user_name undefined quando usuario nao tem nome", async () => {
    store.set("games/game-1", {
      status: "FINISHED",
      owner_id: "owner-1",
      name: "Pelada da Quinta",
    });
    store.set("users/owner-1", {id: "owner-1"});

    await generateGameFinishedActivityDirect(
      "game-1",
      {owner_id: "owner-1"},
      mockFirestoreInstance as any,
    );

    const activity = store.get("activities/game-1");
    expect(activity).toBeDefined();
    expect(activity?.user_name).toBe("Alguem");
    expect(activity?.user_photo).toBeNull();
  });

  test("generateGameFinishedActivityDirect usa display_name quando name e vazio", async () => {
    store.set("games/game-2", {
      status: "FINISHED",
      owner_id: "owner-2",
    });
    store.set("users/owner-2", {name: "   ", display_name: "Carlos"});

    await generateGameFinishedActivityDirect(
      "game-2",
      {owner_id: "owner-2"},
      mockFirestoreInstance as any,
    );

    expect(store.get("activities/game-2")?.user_name).toBe("Carlos");
  });

  test("toTeam trata score NaN como 0 e player_ids nao-array como []", () => {
    const team = toTeam("team-1", {
      score: "not-a-number",
      player_ids: "corrupted",
    });

    expect(team.score).toBe(0);
    expect(team.playerIds).toEqual([]);
  });

  test("toGameConfirmation converte NaN/Infinity em stats para 0", () => {
    const conf = toGameConfirmation({
      user_id: "u1",
      goals: "abc",
      assists: Number.NaN,
      saves: Infinity,
      yellow_cards: "invalid",
      red_cards: -Infinity,
    });

    expect(conf.goals).toBe(0);
    expect(conf.assists).toBe(0);
    expect(conf.saves).toBe(0);
    expect(conf.yellowCards).toBe(0);
    expect(conf.redCards).toBe(0);
  });

  test("fetchAllUsers, fetchAllStats e fetchAllStreaks filtram IDs vazios, duplicados e path-traversal", async () => {
    store.set("users/u1", {name: "Jogador 1"});
    store.set("statistics/u1", {totalGames: 4});
    store.set("user_streaks/u1", {user_id: "u1", current_streak: 3});

    const dirtyIds = ["", "   ", "../bad", "users/u2", "u1", "u1"];
    const [users, stats, streaks] = await Promise.all([
      fetchAllUsers(dirtyIds),
      fetchAllStats(dirtyIds),
      fetchAllStreaks(["", "   ", "u1", "u1"]),
    ]);

    expect(users.get("u1")).toEqual({name: "Jogador 1"});
    expect(stats.get("u1")?.totalGames).toBe(4);
    expect(streaks.get("u1")).toBe(3);

    for (const call of whereInCalls) {
      expect(call.ids).toEqual(["u1"]);
    }
  });

  test("processSinglePlayerXp sanitiza experience_points string, stats NaN e clampa cartoes", async () => {
    store.set("users/u1", {
      experience_points: "100",
      level: 1,
      milestones_achieved: [],
    });
    store.set("statistics/u1", {
      totalGames: "5",
      totalGoals: Number.NaN,
      totalYellowCards: Number.NaN,
      totalRedCards: "1",
    });

    const res = await processSinglePlayerXp({
      gameId: "g-xp-1",
      conf: {
        userId: "u1",
        status: "CONFIRMED",
        position: "FIELD",
        goals: 1,
        assists: 0,
        saves: 0,
        yellowCards: -5,
        redCards: 99,
        game_id: "g-xp-1",
      },
      validConfirmations: [{
        userId: "u1",
        status: "CONFIRMED",
        position: "FIELD",
        goals: 1,
        assists: 0,
        saves: 0,
        yellowCards: -5,
        redCards: 99,
        game_id: "g-xp-1",
      }],
      teams: [{id: "t1", playerIds: ["u1"], score: 2}],
      teamResults: {t1: "WIN"},
      liveScore: null,
      after: {id: "g-xp-1", status: "FINISHED", owner_id: "u1"},
      gameData: {id: "g-xp-1", status: "FINISHED", owner_id: "u1"},
      settings: normalizeGamificationSettings(undefined),
      eventStats: {
        topScorers: new Set(),
        firstGoalScorerId: null,
        hatTrickScorers: new Set(),
        goalkeeperGoalScorers: new Set(),
        fairPlayEligible: new Set(),
        recorderEventCounts: new Map(),
      },
      waitlistEntriesByUser: new Map(),
      manualRewardApproval: false,
      mvpVotingAlreadyPaid: false,
      worstVotingAlreadyPaid: false,
      activeSeason: null,
      gameDate: new Date("2026-10-10T18:00:00.000Z"),
      gameDateKey: "2026-10-10",
      monthKey: "2026-10",
      weekKey: "2026-W41",
      now: mockFieldValue.serverTimestamp() as any,
    });

    expect(res.alreadyProcessed).toBe(false);
    expect(Number.isFinite(res.xp)).toBe(true);
    expect(res.xp).toBeGreaterThan(0);

    const xpLog = store.get("xp_logs/game_g-xp-1_user_u1");
    expect(xpLog?.xp_before).toBe(0);
    expect(xpLog?.xp_after).toBe(res.xp);
    expect(typeof xpLog?.xp_after).toBe("number");

    const updatedStats = store.get("statistics/u1");
    expect(updatedStats?.totalYellowCards).toBe(0);
    expect(updatedStats?.totalRedCards).toBe(1);
  });

  test("processSinglePlayerXp evita query legada de user_streaks quando xp_log ja existe", async () => {
    store.set("xp_logs/game_g-xp-dup_user_u1", {user_id: "u1"});
    store.set("users/u1", {experience_points: 100, level: 1});
    const collectionSpy = mockFirestoreInstance.collection;
    collectionSpy.mockClear();

    const res = await processSinglePlayerXp({
      gameId: "g-xp-dup",
      conf: {
        userId: "u1",
        status: "CONFIRMED",
        position: "FIELD",
        goals: 0,
        assists: 0,
        saves: 0,
        yellowCards: 0,
        redCards: 0,
        game_id: "g-xp-dup",
      },
      validConfirmations: [{
        userId: "u1",
        status: "CONFIRMED",
        position: "FIELD",
        goals: 0,
        assists: 0,
        saves: 0,
        yellowCards: 0,
        redCards: 0,
        game_id: "g-xp-dup",
      }],
      teams: [{id: "t1", playerIds: ["u1"], score: 1}],
      teamResults: {t1: "WIN"},
      liveScore: null,
      after: {id: "g-xp-dup", status: "FINISHED", owner_id: "u1"},
      gameData: {id: "g-xp-dup", status: "FINISHED", owner_id: "u1"},
      settings: normalizeGamificationSettings(undefined),
      eventStats: {
        topScorers: new Set(),
        firstGoalScorerId: null,
        hatTrickScorers: new Set(),
        goalkeeperGoalScorers: new Set(),
        fairPlayEligible: new Set(),
        recorderEventCounts: new Map(),
      },
      waitlistEntriesByUser: new Map(),
      manualRewardApproval: false,
      mvpVotingAlreadyPaid: false,
      worstVotingAlreadyPaid: false,
      activeSeason: null,
      gameDate: new Date("2026-10-10T18:00:00.000Z"),
      gameDateKey: "2026-10-10",
      monthKey: "2026-10",
      weekKey: "2026-W41",
      now: mockFieldValue.serverTimestamp() as any,
    });

    expect(res.alreadyProcessed).toBe(true);
    // Apenas a chamada inicial para canonicalStreakRef.doc(uid) — sem query where("user_id")
    const streakCalls = collectionSpy.mock.calls.filter(([name]) => name === "user_streaks");
    expect(streakCalls).toHaveLength(1);
  });
});

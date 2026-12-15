const store = new Map<string, Record<string, unknown>>();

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
          if (f.op === "==") {
            return data[f.field] === f.value;
          }
          if (f.op === "in" && Array.isArray(f.value)) {
            return f.value.includes(data[f.field]);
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
    where: jest.fn((field: string, op: string, value: unknown) =>
      makeQueryRef(name, [{field, op, value}])
    ),
  };
}

const mockFieldValue = {
  serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
  increment: jest.fn((value: number) => ({_increment: value})),
  delete: jest.fn(() => ({_type: "FieldDelete"})),
};

const mockTimestamp = {
  now: jest.fn(() => ({toDate: () => new Date(), toMillis: () => Date.now()})),
  fromDate: jest.fn((date: Date) => ({
    toDate: () => date,
    toMillis: () => date.getTime(),
  })),
};

function mergeSentinels(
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
    } else if (val && typeof val === "object" && "_type" in val &&
      (val as {_type: string})._type === "FieldDelete") {
      delete result[key];
    } else {
      result[key] = val;
    }
  }
  return result;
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
      set: jest.fn((
        ref: {path: string},
        data: Record<string, unknown>,
        opt?: {merge?: boolean},
      ) => {
        const normalized = normalizePath(ref.path);
        const base = opt?.merge ? (store.get(normalized) ?? {}) : {};
        store.set(normalized, mergeSentinels(base, data));
      }),
      update: jest.fn((ref: {path: string}, data: Record<string, unknown>) => {
        const normalized = normalizePath(ref.path);
        store.set(normalized, mergeSentinels(store.get(normalized) ?? {}, data));
      }),
      delete: jest.fn((ref: {path: string}) => {
        store.delete(normalizePath(ref.path));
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

class MockHttpsError extends Error {
  code: string;
  details?: unknown;
  constructor(code: string, message: string, details?: unknown) {
    super(message);
    this.name = "HttpsError";
    this.code = code;
    this.details = details;
  }
}

jest.mock("firebase-functions/v2/https", () => ({
  onCall: jest.fn((_config: unknown, handler: unknown) => handler),
  HttpsError: MockHttpsError,
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
    debug: jest.fn(),
  },
}));

jest.mock("../src/_db", () => ({
  db: jest.fn(() => mockFirestoreInstance),
}));

jest.mock("../src/middleware/rate-limiter", () => ({
  checkRateLimit: jest.fn().mockResolvedValue({
    allowed: true,
    remaining: 19,
    resetAt: new Date(Date.now() + 60000),
  }),
}));

jest.mock("../src/middleware/require-profile-complete", () => ({
  requireProfileComplete: jest.fn(),
}));

import {
  concludeMvpVoting,
  submitMvpVote,
  submitMvpVotes,
} from "../src/voting/mvp-voting";
import {
  deleteLiveGameEvent,
  submitLiveGameEvent,
} from "../src/games/live-events";
import {startGameLifecycle} from "../src/games/lifecycle";

type CallableFn = (req: unknown) => Promise<any>;

const callSubmitVote = submitMvpVote as unknown as CallableFn;
const callSubmitVotes = submitMvpVotes as unknown as CallableFn;
const callConcludeVoting = concludeMvpVoting as unknown as CallableFn;
const callSubmitEvent = submitLiveGameEvent as unknown as CallableFn;
const callDeleteEvent = deleteLiveGameEvent as unknown as CallableFn;
const callStartLifecycle = startGameLifecycle as unknown as CallableFn;

describe("Front 4 audit fixes — callables guards, voting, live events, lifecycle", () => {
  beforeEach(() => {
    store.clear();
    jest.clearAllMocks();
  });

  test("submitMvpVote rejeita IDs com espacos ou path traversal e impede self-vote com espacos", async () => {
    for (const badId of ["   ", "..", ".", "games/1", "a\\b"]) {
      await expect(callSubmitVote({
        auth: {uid: "voter1", token: {profileComplete: true}},
        data: {gameId: badId, votedPlayerId: "p2", category: "MVP"},
      })).rejects.toMatchObject({code: "invalid-argument"});
    }

    await expect(callSubmitVote({
      auth: {uid: "voter1", token: {profileComplete: true}},
      data: {gameId: "g1", votedPlayerId: " voter1 ", category: "MVP"},
    })).rejects.toMatchObject({code: "invalid-argument"});

    await expect(callSubmitVotes({
      auth: {uid: "voter1", token: {profileComplete: true}},
      data: {
        gameId: "g1",
        votes: [{votedPlayerId: " voter1 ", category: "MVP"}],
      },
    })).rejects.toMatchObject({code: "invalid-argument"});

    await expect(callConcludeVoting({
      auth: {uid: "owner1", token: {profileComplete: true}},
      data: {gameId: " .. "},
    })).rejects.toMatchObject({code: "invalid-argument"});
  });

  test("submitMvpVote e submitMvpVotes nao burlam prazo quando duration_minutes e NaN ou <= 0", async () => {
    const expiredStart = new Date(Date.now() - 27 * 60 * 60 * 1000);
    store.set("games/g-nan-dur", {
      status: "FINISHED",
      voting_status: "OPEN",
      owner_id: "owner1",
      duration_minutes: Number.NaN,
      dateTime: {toDate: () => expiredStart},
    });

    await expect(callSubmitVote({
      auth: {uid: "voter1", token: {profileComplete: true}},
      data: {gameId: "g-nan-dur", votedPlayerId: "p2", category: "MVP"},
    })).rejects.toMatchObject({code: "failed-precondition"});

    store.set("games/g-zero-dur", {
      status: "FINISHED",
      voting_status: "OPEN",
      owner_id: "owner1",
      duration_minutes: -30,
      dateTime: {toDate: () => expiredStart},
    });

    await expect(callSubmitVotes({
      auth: {uid: "voter1", token: {profileComplete: true}},
      data: {
        gameId: "g-zero-dur",
        votes: [{votedPlayerId: "p2", category: "MVP"}],
      },
    })).rejects.toMatchObject({code: "failed-precondition"});
  });

  test("concludeMvpVoting sanitiza placares nao-finitos, currentMvpStreak e experience_points string", async () => {
    store.set("games/g-mvp", {
      status: "FINISHED",
      voting_status: "OPEN",
      owner_id: "owner1",
      team1_score: "abc",
      team2_score: 2,
    });
    store.set("confirmations/g-mvp_p1", {
      game_id: "g-mvp",
      user_id: "p1",
      status: "CONFIRMED",
      checked_in: true,
    });
    store.set("confirmations/g-mvp_p2", {
      game_id: "g-mvp",
      user_id: "p2",
      status: "CONFIRMED",
      checked_in: true,
    });
    store.set("mvp_votes/g-mvp_p1_MVP", {
      game_id: "g-mvp",
      voter_id: "p1",
      voted_player_id: "p2",
      category: "MVP",
    });
    store.set("statistics/p2", {
      currentMvpStreak: "2",
      bestMvpStreak: Number.NaN,
    });
    store.set("users/p2", {
      experience_points: "100",
      level: "bad",
      milestones_achieved: [],
    });

    const result = await callConcludeVoting({
      auth: {uid: "owner1", token: {profileComplete: true}},
      data: {gameId: "g-mvp"},
    });

    expect(result.success).toBe(true);
    expect(store.get("games/g-mvp")?.winner_team).toBe("B");
    expect(store.get("statistics/p2")?.currentMvpStreak).toBe(1);
    expect(store.get("statistics/p2")?.bestMvpStreak).toBe(1);
    const voteLog = store.get("xp_logs/mvp_g-mvp_p2");
    expect(voteLog?.xp_before).toBe(0);
    expect(typeof voteLog?.xp_after).toBe("number");
  });

  test("deleteLiveGameEvent aceita fallback camelCase e evita owner_id undefined em live_scores", async () => {
    store.set("games/g-live", {
      status: "LIVE",
      co_organizers: [],
    });
    store.set("confirmations/g-live_u1", {status: "CONFIRMED"});
    store.set("confirmations/g-live_p1", {status: "CONFIRMED", goals: 1});
    store.set("live_player_stats/g-live_p1", {goals: 1});
    store.set("live_scores/g-live", {
      team1_id: "t1",
      team2_id: "t2",
      team1_score: 1,
      team2_score: 0,
      scores: {t1: 1, t2: 0},
    });
    store.set("game_events/ev1", {
      game_id: "g-live",
      event_type: "GOAL",
      playerId: "p1",
      teamId: "t1",
      created_by: "u1",
    });

    const res = await callDeleteEvent({
      auth: {uid: "u1", token: {profileComplete: true}},
      data: {gameId: "g-live", eventId: "ev1"},
    });

    expect(res.success).toBe(true);
    expect(store.get("live_scores/g-live")?.owner_id).toBeNull();
    expect(store.get("game_events/ev1")).toBeUndefined();
  });

  test("submitLiveGameEvent e startGameLifecycle rejeitam .. e \\ e lifecycle evita owner_id undefined", async () => {
    await expect(callSubmitEvent({
      auth: {uid: "owner1", token: {profileComplete: true}},
      data: {
        gameId: "..",
        eventType: "GOAL",
        playerId: "p1",
        playerName: "Player 1",
        teamId: "t1",
      },
    })).rejects.toMatchObject({code: "invalid-argument"});

    await expect(callStartLifecycle({
      auth: {uid: "owner1", token: {profileComplete: true}},
      data: {gameId: "a\\b"},
    })).rejects.toMatchObject({code: "invalid-argument"});

    store.set("teams/teamA", {game_id: "g-life", name: "Time A"});
    store.set("teams/teamB", {game_id: "g-life", name: "Time B"});
    store.set("games/g-life", {
      status: "CONFIRMED",
      ownerId: "owner1",
    });

    const started = await callStartLifecycle({
      auth: {uid: "admin1", token: {role: "ADMIN", profileComplete: true}},
      data: {gameId: "g-life"},
    });

    expect(started.status).toBe("LIVE");
    expect(store.get("live_scores/g-life")?.owner_id).toBe("owner1");
  });
});

type StoredDoc = Record<string, unknown>;

class FakeDocRef {
  constructor(
    readonly path: string,
    readonly id: string,
    private readonly store: Map<string, StoredDoc>
  ) {}

  async get() {
    const data = this.store.get(this.path);
    return {
      id: this.id,
      ref: this,
      exists: Boolean(data),
      data: () => data,
    };
  }

  async update(data: StoredDoc) {
    const current = this.store.get(this.path) || {};
    const next: StoredDoc = {...current};
    for (const [key, value] of Object.entries(data)) {
      if (
        value &&
        typeof value === "object" &&
        "_op" in value &&
        (value as {_op: string})._op === "arrayUnion"
      ) {
        const incoming = (value as {values: unknown[]}).values;
        const existing = Array.isArray(next[key]) ?
          (next[key] as unknown[]) :
          [];
        next[key] = Array.from(new Set([...existing, ...incoming]));
      } else {
        next[key] = value;
      }
    }
    this.store.set(this.path, next);
  }

  async set(data: StoredDoc) {
    this.store.set(this.path, data);
  }

  collection(name: string): FakeCollectionRef {
    return new FakeCollectionRef(`${this.path}/${name}`, this.store);
  }
}

class FakeCollectionRef {
  constructor(
    readonly path: string,
    private readonly store: Map<string, StoredDoc>
  ) {}

  doc(id = `auto-${autoId++}`): FakeDocRef {
    return new FakeDocRef(`${this.path}/${id}`, id, this.store);
  }
}

class FakeBatch {
  private readonly operations: Array<() => Promise<void>> = [];
  readonly set = jest.fn((ref: FakeDocRef, data: StoredDoc) => {
    this.operations.push(() => ref.set(data));
  });
  readonly commit = jest.fn(async () => {
    for (const op of this.operations) {
      await op();
    }
  });
}

const firestoreStore = new Map<string, StoredDoc>();
const batchInstances: FakeBatch[] = [];
const mockSecureCallableOptions: Array<Record<string, unknown>> = [];
let autoId = 1;

const fakeDb = {
  collection: jest.fn(
    (name: string) => new FakeCollectionRef(name, firestoreStore)
  ),
  batch: jest.fn(() => {
    const batch = new FakeBatch();
    batchInstances.push(batch);
    return batch;
  }),
};

jest.mock("../src/_db", () => ({
  db: () => fakeDb,
}));

jest.mock("../src/middleware/rate-limiter", () => ({
  checkRateLimit: jest.fn(),
  RATE_LIMITS: {},
}));

jest.mock("../src/middleware/secure-callable-wrapper", () => ({
  secureCallable: jest.fn((options, handler) => {
    mockSecureCallableOptions.push(options);
    return handler;
  }),
}));

const mockArrayUnion = jest.fn((...values: unknown[]) => ({
  _op: "arrayUnion",
  values,
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
    arrayUnion: mockArrayUnion,
  },
}));

const mockLogger = {
  info: jest.fn(),
  warn: jest.fn(),
  error: jest.fn(),
};

jest.mock("firebase-functions/v2", () => ({
  logger: mockLogger,
}));

jest.mock("firebase-functions/v2/https", () => ({
  HttpsError: class HttpsError extends Error {
    code: string;

    constructor(code: string, message: string) {
      super(message);
      this.code = code;
    }
  },
}));

import {calculateAutoRatings} from "../src/locations/location-auto-ratings";

type CallableHandler = (request: {
  auth?: {uid: string};
  data?: unknown;
}) => Promise<unknown>;

const callCalculateAutoRatings =
  calculateAutoRatings as unknown as CallableHandler;

describe("calculateAutoRatings", () => {
  beforeEach(() => {
    firestoreStore.clear();
    batchInstances.length = 0;
    autoId = 1;
    jest.clearAllMocks();
  });

  it("registra callable restrito a ADMIN com audit log e rate limit", () => {
    expect(mockSecureCallableOptions[0]).toMatchObject({
      requireAuth: true,
      requiredRole: "ADMIN",
      enableAuditLog: true,
      rateLimit: {maxRequests: 10, windowMs: 60000, keyPrefix: "autoRate"},
    });
  });

  it.each([null, undefined, "user-1", [], 42])(
    "rejeita payload inválido (%p) com invalid-argument",
    async (data) => {
      await expect(
        callCalculateAutoRatings({auth: {uid: "admin-1"}, data})
      ).rejects.toMatchObject({code: "invalid-argument"});
    }
  );

  it.each(["", "   ", 123, "users/u1", "u1..u2", "a.b"])(
    "rejeita userId inválido (%p) com invalid-argument",
    async (userId) => {
      await expect(
        callCalculateAutoRatings({auth: {uid: "admin-1"}, data: {userId}})
      ).rejects.toMatchObject({code: "invalid-argument"});
    }
  );

  it("rejeita com not-found quando usuário não existe", async () => {
    await expect(
      callCalculateAutoRatings({
        auth: {uid: "admin-1"},
        data: {userId: "missing-user"},
      })
    ).rejects.toMatchObject({code: "not-found"});
  });

  it("retorna success sem gravar quando documento statistics não existe", async () => {
    firestoreStore.set("users/u1", {name: "Jogador"});

    const res = await callCalculateAutoRatings({
      auth: {uid: "admin-1"},
      data: {userId: "u1"},
    });

    expect(res).toEqual({success: true});
    expect(firestoreStore.get("users/u1")).toEqual({name: "Jogador"});
    expect(batchInstances).toHaveLength(0);
  });

  it.each([
    {total_games: 0, total_goals: 10},
    {totalGames: 0, totalGoals: 10},
    {},
  ])(
    "retorna success sem gravar quando total de jogos < 1 (%p)",
    async (stats) => {
      firestoreStore.set("users/u1", {name: "Jogador"});
      firestoreStore.set("statistics/u1", stats);

      const res = await callCalculateAutoRatings({
        auth: {uid: "admin-1"},
        data: {userId: "u1"},
      });

      expect(res).toEqual({success: true});
      expect(batchInstances).toHaveLength(0);
    }
  );

  it("calcula ratings, cria rating_history apenas para ratings > 0 e concede badges ELITE/FIVE_STAR", async () => {
    // 10 jogos, 15 gols (striker=5.0), 12 assists (mid=5.0), 0 defesas (gk=0),
    // 10 vitórias + 0 cartões (defender=5.0)
    firestoreStore.set("users/u1", {
      name: "Craque",
      badges: ["ELITE_STRIKER"],
    });
    firestoreStore.set("statistics/u1", {
      total_games: 10,
      total_goals: 15,
      total_assists: 12,
      total_saves: 0,
      total_wins: 10,
      yellow_cards: 0,
      red_cards: 0,
    });

    const res = await callCalculateAutoRatings({
      auth: {uid: "admin-1"},
      data: {userId: " u1 "},
    });

    expect(res).toEqual({success: true});
    const updatedUser = firestoreStore.get("users/u1");
    expect(updatedUser).toMatchObject({
      auto_striker_rating: 5.0,
      auto_mid_rating: 5.0,
      auto_defender_rating: 5.0,
      auto_gk_rating: 0,
      auto_rating_samples: 10,
      auto_rating_updated_at: {_type: "ServerTimestamp"},
    });

    // ELITE_STRIKER já existia e não deve ser reenviado
    expect(mockArrayUnion).toHaveBeenCalledWith(
      "ELITE_MID",
      "ELITE_DEFENDER",
      "FIVE_STAR_STRIKER",
      "FIVE_STAR_MID",
      "FIVE_STAR_DEFENDER"
    );
    expect(updatedUser?.badges).toEqual(
      expect.arrayContaining([
        "ELITE_STRIKER",
        "ELITE_MID",
        "ELITE_DEFENDER",
        "FIVE_STAR_STRIKER",
        "FIVE_STAR_MID",
        "FIVE_STAR_DEFENDER",
      ])
    );

    // Somente 3 entradas no rating_history (GOALKEEPER tinha rating 0)
    expect(batchInstances).toHaveLength(1);
    expect(batchInstances[0].commit).toHaveBeenCalledTimes(1);
    const historyKeys = Array.from(firestoreStore.keys()).filter((key) =>
      key.startsWith("users/u1/rating_history/")
    );
    expect(historyKeys).toHaveLength(3);
    const positions = historyKeys.map((k) => firestoreStore.get(k)?.position);
    expect(positions.sort()).toEqual(["DEFENDER", "MID", "STRIKER"]);
  });

  it("omite batch de rating_history e badges quando todos os ratings ficam em 0", async () => {
    // 1 jogo, 0 gols/assists/saves/vitórias e 1 cartão vermelho (weighted=3 -> discipline=0)
    firestoreStore.set("users/u2", {name: "Zagueiro Expulso"});
    firestoreStore.set("statistics/u2", {
      totalGames: 1,
      totalGoals: 0,
      totalAssists: 0,
      totalSaves: 0,
      gamesWon: 0,
      totalRedCards: 1,
    });

    const res = await callCalculateAutoRatings({
      auth: {uid: "admin-1"},
      data: {userId: "u2"},
    });

    expect(res).toEqual({success: true});
    expect(batchInstances).toHaveLength(0);
    expect(mockArrayUnion).not.toHaveBeenCalled();
    expect(firestoreStore.get("users/u2")).toMatchObject({
      auto_striker_rating: 0,
      auto_mid_rating: 0,
      auto_defender_rating: 0,
      auto_gk_rating: 0,
      auto_rating_samples: 1,
    });
  });
});

type StoredDoc = Record<string, unknown>;

type WhereFilter = {
  field: string;
  op: "==";
  value: unknown;
};

class FakeDocRef {
  constructor(
    readonly path: string,
    readonly id: string,
    private readonly store: Map<string, StoredDoc>
  ) {}
}

class FakeCollectionRef {
  constructor(
    readonly path: string,
    private readonly store: Map<string, StoredDoc>,
    private readonly whereFilters: WhereFilter[] = [],
    private readonly limitSize?: number,
    private readonly startAfterId?: string
  ) {}

  doc(id = `auto-${autoId++}`): FakeDocRef {
    return new FakeDocRef(`${this.path}/${id}`, id, this.store);
  }

  where(field: string, op: "==", value: unknown): FakeCollectionRef {
    return new FakeCollectionRef(
      this.path,
      this.store,
      [...this.whereFilters, {field, op, value}],
      this.limitSize,
      this.startAfterId
    );
  }

  orderBy(): FakeCollectionRef {
    return new FakeCollectionRef(
      this.path,
      this.store,
      this.whereFilters,
      this.limitSize,
      this.startAfterId
    );
  }

  limit(size: number): FakeCollectionRef {
    return new FakeCollectionRef(
      this.path,
      this.store,
      this.whereFilters,
      size,
      this.startAfterId
    );
  }

  startAfter(doc: {id: string}): FakeCollectionRef {
    return new FakeCollectionRef(
      this.path,
      this.store,
      this.whereFilters,
      this.limitSize,
      doc.id
    );
  }

  async add(data: StoredDoc) {
    if (failInviteAddForGroupIds.has(data.group_id as string)) {
      throw new Error(`INVITE_ADD_FAILED:${String(data.group_id)}`);
    }
    const ref = this.doc();
    this.store.set(ref.path, data);
    return ref;
  }

  async get() {
    if (failCollectionGetFor === this.path) {
      throw new Error(`COLLECTION_GET_FAILED:${this.path}`);
    }
    const prefix = `${this.path}/`;
    const matchingPaths = Array.from(this.store.keys())
      .filter((path) => path.startsWith(prefix))
      .filter((path) => !path.slice(prefix.length).includes("/"))
      .filter((path) => {
        const data = this.store.get(path) || {};
        return this.whereFilters.every(
          (f) => f.op === "==" && data[f.field] === f.value
        );
      })
      .sort()
      .filter((path) => {
        if (!this.startAfterId) return true;
        const id = path.split("/").pop() || "";
        return id > this.startAfterId;
      });

    const sliced = this.limitSize !== undefined ?
      matchingPaths.slice(0, this.limitSize) :
      matchingPaths;

    const docs = sliced.map((path) => {
      const id = path.split("/").pop() || "";
      return {
        id,
        ref: new FakeDocRef(path, id, this.store),
        data: () => this.store.get(path),
      };
    });

    return {
      docs,
      size: docs.length,
      empty: docs.length === 0,
    };
  }
}

const firestoreStore = new Map<string, StoredDoc>();
const failInviteAddForGroupIds = new Set<string>();
let failCollectionGetFor: string | null = null;
let autoId = 1;
const mockSecureCallableOptions: Array<{
  auditLogContext?: (request: {auth?: {uid?: string}}) => Promise<unknown>;
  [key: string]: unknown;
}> = [];

const fakeDb = {
  collection: jest.fn(
    (name: string) => new FakeCollectionRef(name, firestoreStore)
  ),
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

const mockLease = {ref: {path: "system_locks/invites_migration"}, ownerId: "lease-1"};
const mockAcquireOperationLease = jest.fn(async () => mockLease);
const mockCompleteOperationLease = jest.fn(async () => undefined);
const mockFailOperationLease = jest.fn(async () => undefined);

jest.mock("../src/middleware/operation-lock", () => ({
  acquireOperationLease: mockAcquireOperationLease,
  completeOperationLease: mockCompleteOperationLease,
  failOperationLease: mockFailOperationLease,
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
  },
  FieldPath: {
    documentId: jest.fn(() => "__name__"),
  },
  Timestamp: {
    fromMillis: jest.fn((ms: number) => ({_millis: ms, toMillis: () => ms})),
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

import {migrateGroupsInviteCodeToInvites} from "../src/migration/invites-migration";

type CallableHandler = (request: {
  auth?: {uid: string};
  data?: unknown;
}) => Promise<{
  scanned: number;
  migrated: number;
  skipped: number;
  errors: number;
  durationMs: number;
}>;

const callMigrate = migrateGroupsInviteCodeToInvites as unknown as CallableHandler;

describe("migrateGroupsInviteCodeToInvites", () => {
  beforeEach(() => {
    firestoreStore.clear();
    failInviteAddForGroupIds.clear();
    failCollectionGetFor = null;
    autoId = 1;
    jest.clearAllMocks();
    mockAcquireOperationLease.mockResolvedValue(mockLease);
    mockCompleteOperationLease.mockResolvedValue(undefined);
    mockFailOperationLease.mockResolvedValue(undefined);
  });

  it("configura secureCallable como ADMIN com auditLogContext", async () => {
    expect(mockSecureCallableOptions[0]).toMatchObject({
      requireAuth: true,
      requiredRole: "ADMIN",
      enableAuditLog: true,
      rateLimit: {
        maxRequests: 3,
        windowMs: 60 * 1000,
        keyPrefix: "migrate_invites",
      },
    });
    const ctx = await mockSecureCallableOptions[0].auditLogContext?.({
      auth: {uid: "admin-1"},
    });
    expect(ctx).toEqual({
      function: "migrateGroupsInviteCodeToInvites",
      callerUid: "admin-1",
    });
  });

  it("rejeita chamada sem auth sem adquirir lease", async () => {
    await expect(callMigrate({})).rejects.toMatchObject({
      code: "unauthenticated",
    });
    expect(mockAcquireOperationLease).not.toHaveBeenCalled();
  });

  it("retorna zerado e conclui lease quando não há grupos", async () => {
    const res = await callMigrate({auth: {uid: "admin-1"}});

    expect(res).toMatchObject({
      scanned: 0,
      migrated: 0,
      skipped: 0,
      errors: 0,
    });
    expect(mockAcquireOperationLease).toHaveBeenCalledWith(
      fakeDb,
      "invites_migration",
      "admin-1",
      {cooldownMs: 60 * 60 * 1000, leaseMs: 10 * 60 * 1000}
    );
    expect(mockCompleteOperationLease).toHaveBeenCalledWith(
      fakeDb,
      mockLease,
      {result: res}
    );
  });

  it("migra códigos válidos em uppercase, pula sem código, já migrados e colisões", async () => {
    firestoreStore.set("groups/g-valid", {
      invite_code: "abc123",
      name: "Pelada Centro",
      owner_id: "owner-1",
      owner_name: "Carlos",
    });
    firestoreStore.set("groups/g-defaults", {
      invite_code: "def456",
    });
    firestoreStore.set("groups/g-no-code", {
      name: "Sem Código",
    });
    firestoreStore.set("groups/g-empty-code", {
      invite_code: "",
    });
    firestoreStore.set("groups/g-already", {
      invite_code: "old777",
      name: "Já Migrado",
    });
    firestoreStore.set("invites/existing-migrated", {
      migratedFromGroupId: "g-already",
      code: "OLD777",
      group_id: "g-already",
    });
    firestoreStore.set("groups/g-collision", {
      invite_code: "dup999",
      name: "Colisão",
    });
    firestoreStore.set("invites/existing-code", {
      code: "DUP999",
      group_id: "g-other",
    });

    const beforeMs = Date.now();
    const res = await callMigrate({auth: {uid: "admin-9"}});
    const afterMs = Date.now();

    expect(res).toMatchObject({
      scanned: 6,
      migrated: 2,
      skipped: 4,
      errors: 0,
    });
    expect(mockLogger.warn).toHaveBeenCalledWith(
      expect.stringContaining("Code collision")
    );

    const createdInvites = Array.from(firestoreStore.entries())
      .filter(([path]) => path.startsWith("invites/auto-"))
      .map(([, doc]) => doc);
    expect(createdInvites).toHaveLength(2);

    const validInvite = createdInvites.find((d) => d.group_id === "g-valid");
    expect(validInvite).toMatchObject({
      code: "ABC123",
      group_id: "g-valid",
      group_name: "Pelada Centro",
      inviter_id: "owner-1",
      inviter_name: "Carlos",
      used: false,
      migratedFromGroupId: "g-valid",
      created_at: {_type: "ServerTimestamp"},
      migratedAt: {_type: "ServerTimestamp"},
    });
    const expiresMillis = (
      validInvite?.expires_at as {_millis: number}
    )._millis;
    const expectedMin = beforeMs + 365 * 24 * 60 * 60 * 1000;
    const expectedMax = afterMs + 365 * 24 * 60 * 60 * 1000;
    expect(expiresMillis).toBeGreaterThanOrEqual(expectedMin);
    expect(expiresMillis).toBeLessThanOrEqual(expectedMax);

    const defaultsInvite = createdInvites.find(
      (d) => d.group_id === "g-defaults"
    );
    expect(defaultsInvite).toMatchObject({
      code: "DEF456",
      group_name: "Grupo",
      inviter_id: "admin-9",
      inviter_name: "Sistema",
    });
  });

  it("pagina em lotes de 200 grupos quando há mais de 200 documentos", async () => {
    for (let i = 0; i < 205; i++) {
      const id = `g-${String(i).padStart(4, "0")}`;
      firestoreStore.set(`groups/${id}`, {
        invite_code: `code${i}`,
        name: `Grupo ${i}`,
      });
    }

    const res = await callMigrate({auth: {uid: "admin-1"}});

    expect(res).toMatchObject({
      scanned: 205,
      migrated: 205,
      skipped: 0,
      errors: 0,
    });
  });

  it("contabiliza erro isolado por grupo e segue migrando os demais", async () => {
    firestoreStore.set("groups/g-fail", {invite_code: "fail1"});
    firestoreStore.set("groups/g-ok", {invite_code: "ok2"});
    failInviteAddForGroupIds.add("g-fail");

    const res = await callMigrate({auth: {uid: "admin-1"}});

    expect(res).toMatchObject({
      scanned: 2,
      migrated: 1,
      skipped: 0,
      errors: 1,
    });
    expect(mockLogger.error).toHaveBeenCalledWith(
      "[INVITES_MIGRATION] Error migrating group g-fail",
      expect.any(Error)
    );
    expect(mockCompleteOperationLease).toHaveBeenCalledTimes(1);
  });

  it("marca lease como falho e propaga erro quando ocorre falha fatal", async () => {
    failCollectionGetFor = "groups";

    await expect(callMigrate({auth: {uid: "admin-1"}})).rejects.toThrow(
      "COLLECTION_GET_FAILED:groups"
    );

    expect(mockFailOperationLease).toHaveBeenCalledWith(
      fakeDb,
      mockLease,
      expect.any(Error)
    );
    expect(mockCompleteOperationLease).not.toHaveBeenCalled();
  });

  it("loga warning e ainda propaga erro original se failOperationLease também falhar", async () => {
    failCollectionGetFor = "groups";
    mockFailOperationLease.mockRejectedValueOnce(new Error("LEASE_FAIL"));

    await expect(callMigrate({auth: {uid: "admin-1"}})).rejects.toThrow(
      "COLLECTION_GET_FAILED:groups"
    );

    expect(mockLogger.warn).toHaveBeenCalledWith(
      "[INVITES_MIGRATION] Failed to mark lease failed",
      {callerUid: "admin-1", error: "LEASE_FAIL"}
    );
  });
});

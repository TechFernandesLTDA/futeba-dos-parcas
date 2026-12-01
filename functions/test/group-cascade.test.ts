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

  collection(name: string): FakeCollectionRef {
    return new FakeCollectionRef(`${this.path}/${name}`, this.store);
  }
}

class FakeCollectionRef {
  constructor(
    readonly path: string,
    private readonly store: Map<string, StoredDoc>,
    private readonly whereFilters: WhereFilter[] = [],
    private readonly limitSize?: number,
    private readonly startAfterId?: string
  ) {}

  doc(id: string): FakeDocRef {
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

  async get() {
    queryGetCalls.push({
      path: this.path,
      limit: this.limitSize,
      startAfterId: this.startAfterId,
    });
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
      const ref = new FakeDocRef(path, id, this.store);
      return {
        id,
        ref,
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

class FakeBatch {
  readonly opsLog: Array<{kind: "delete" | "update"; path: string}> = [];
  private readonly operations: Array<() => void> = [];

  delete = jest.fn((ref: FakeDocRef) => {
    this.opsLog.push({kind: "delete", path: ref.path});
    this.operations.push(() => {
      firestoreStore.delete(ref.path);
    });
  });

  update = jest.fn((ref: FakeDocRef, data: StoredDoc) => {
    this.opsLog.push({kind: "update", path: ref.path});
    this.operations.push(() => {
      const current = firestoreStore.get(ref.path) || {};
      firestoreStore.set(ref.path, {...current, ...data});
    });
  });

  commit = jest.fn(async () => {
    if (commitErrorAfterBatches !== null &&
        committedBatchCount >= commitErrorAfterBatches) {
      throw new Error("FIRESTORE_BATCH_COMMIT_FAILED");
    }
    committedBatchCount += 1;
    for (const op of this.operations) {
      op();
    }
  });
}

const firestoreStore = new Map<string, StoredDoc>();
const batchInstances: FakeBatch[] = [];
const queryGetCalls: Array<{
  path: string;
  limit?: number;
  startAfterId?: string;
}> = [];
let commitErrorAfterBatches: number | null = null;
let committedBatchCount = 0;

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

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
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

import {
  forEachQueryPage,
  GROUP_CASCADE_PAGE_SIZE,
  GROUP_CASCADE_ROOT_COLLECTIONS,
  GROUP_CASCADE_SUBCOLLECTIONS,
  hardDeleteGroupCascade,
} from "../src/groups/group-cascade";

describe("group-cascade", () => {
  beforeEach(() => {
    firestoreStore.clear();
    batchInstances.length = 0;
    queryGetCalls.length = 0;
    commitErrorAfterBatches = null;
    committedBatchCount = 0;
    jest.clearAllMocks();
  });

  describe("forEachQueryPage", () => {
    it("retorna 0 sem chamar onPage quando a consulta está vazia", async () => {
      const onPage = jest.fn(async () => undefined);
      const query = fakeDb.collection("empty_col") as unknown as
        FirebaseFirestore.Query;

      const total = await forEachQueryPage(query, "empty_col", onPage);

      expect(total).toBe(0);
      expect(onPage).not.toHaveBeenCalled();
      expect(queryGetCalls).toEqual([
        {path: "empty_col", limit: GROUP_CASCADE_PAGE_SIZE, startAfterId: undefined},
      ]);
      expect(mockLogger.info).toHaveBeenCalledWith(
        "[CASCADE DELETE] Found 0 empty_col to process"
      );
    });

    it("pagina via cursor startAfter quando excede GROUP_CASCADE_PAGE_SIZE", async () => {
      const totalDocs = GROUP_CASCADE_PAGE_SIZE + 5;
      for (let i = 0; i < totalDocs; i++) {
        const id = `doc-${String(i).padStart(4, "0")}`;
        firestoreStore.set(`items/${id}`, {index: i});
      }

      const visitedIds: string[] = [];
      const pageSizes: number[] = [];
      const query = fakeDb.collection("items") as unknown as
        FirebaseFirestore.Query;

      const total = await forEachQueryPage(query, "items", async (docs) => {
        pageSizes.push(docs.length);
        docs.forEach((doc) => visitedIds.push(doc.id));
      });

      expect(total).toBe(totalDocs);
      expect(pageSizes).toEqual([GROUP_CASCADE_PAGE_SIZE, 5]);
      expect(visitedIds).toHaveLength(totalDocs);
      expect(new Set(visitedIds).size).toBe(totalDocs);
      expect(queryGetCalls).toHaveLength(2);
      expect(queryGetCalls[1].startAfterId).toBe(
        `doc-${String(GROUP_CASCADE_PAGE_SIZE - 1).padStart(4, "0")}`
      );
    });

    it("para limpo quando o total é múltiplo exato do tamanho de página", async () => {
      const totalDocs = GROUP_CASCADE_PAGE_SIZE * 2;
      for (let i = 0; i < totalDocs; i++) {
        const id = `exact-${String(i).padStart(4, "0")}`;
        firestoreStore.set(`exact/${id}`, {index: i});
      }

      const pageSizes: number[] = [];
      const query = fakeDb.collection("exact") as unknown as
        FirebaseFirestore.Query;

      const total = await forEachQueryPage(query, "exact", async (docs) => {
        pageSizes.push(docs.length);
      });

      expect(total).toBe(totalDocs);
      expect(pageSizes).toEqual([
        GROUP_CASCADE_PAGE_SIZE,
        GROUP_CASCADE_PAGE_SIZE,
      ]);
      // 3ª leitura retorna 0 docs e encerra o laço
      expect(queryGetCalls).toHaveLength(3);
    });
  });

  describe("hardDeleteGroupCascade", () => {
    it("retorna contadores zerados quando não há docs relacionados", async () => {
      const result = await hardDeleteGroupCascade("group-empty");

      expect(result).toEqual({
        totalOps: 0,
        batches: 0,
        found: {
          members: 0,
          user_group_refs: 0,
          cashbox: 0,
          cashbox_summary: 0,
          join_requests: 0,
          wall_posts: 0,
          group_invites: 0,
          group_polls: 0,
          group_poll_votes: 0,
          schedules: 0,
          games: 0,
        },
      });
      expect(batchInstances).toHaveLength(1);
      expect(batchInstances[0].commit).not.toHaveBeenCalled();
    });

    it("remove membros (com users/{uid}/groups primeiro), subcoleções, roots e marca jogos como órfãos", async () => {
      const groupId = "group-1";

      // Membros: u1 válido, m2 sem user_id
      firestoreStore.set(`groups/${groupId}/members/m1`, {user_id: "u1"});
      firestoreStore.set(`users/u1/groups/${groupId}`, {role: "ADMIN"});
      firestoreStore.set(`groups/${groupId}/members/m2`, {user_id: ""});

      // Subcoleções
      for (const sub of GROUP_CASCADE_SUBCOLLECTIONS) {
        firestoreStore.set(`groups/${groupId}/${sub}/item-1`, {data: 1});
      }

      // Root collections (incluindo de outro grupo que deve permanecer intacto)
      for (const rootCol of GROUP_CASCADE_ROOT_COLLECTIONS) {
        firestoreStore.set(`${rootCol}/doc-${groupId}`, {group_id: groupId});
        firestoreStore.set(`${rootCol}/doc-other`, {group_id: "group-other"});
      }

      // Jogos do grupo e de outro grupo
      firestoreStore.set("games/game-1", {
        group_id: groupId,
        status: "FINISHED",
        title: "Pelada",
      });
      firestoreStore.set("games/game-other", {
        group_id: "group-other",
        status: "SCHEDULED",
      });

      const result = await hardDeleteGroupCascade(groupId);

      expect(result.batches).toBe(1);
      expect(result.found).toEqual({
        members: 2,
        user_group_refs: 1,
        cashbox: 1,
        cashbox_summary: 1,
        join_requests: 1,
        wall_posts: 1,
        group_invites: 1,
        group_polls: 1,
        group_poll_votes: 1,
        schedules: 1,
        games: 1,
      });
      // 2 members + 1 user_group_ref + 4 sub + 4 root + 1 game update = 12
      expect(result.totalOps).toBe(12);

      // Ordem: users/{uid}/groups/{groupId} deve vir antes de groups/{groupId}/members/m1
      const deletePaths = batchInstances[0].opsLog
        .filter((op) => op.kind === "delete")
        .map((op) => op.path);
      expect(deletePaths.indexOf(`users/u1/groups/${groupId}`)).toBeLessThan(
        deletePaths.indexOf(`groups/${groupId}/members/m1`)
      );

      // Docs removidos
      expect(firestoreStore.has(`users/u1/groups/${groupId}`)).toBe(false);
      expect(firestoreStore.has(`groups/${groupId}/members/m1`)).toBe(false);
      expect(firestoreStore.has(`groups/${groupId}/members/m2`)).toBe(false);
      for (const sub of GROUP_CASCADE_SUBCOLLECTIONS) {
        expect(firestoreStore.has(`groups/${groupId}/${sub}/item-1`)).toBe(false);
      }
      for (const rootCol of GROUP_CASCADE_ROOT_COLLECTIONS) {
        expect(firestoreStore.has(`${rootCol}/doc-${groupId}`)).toBe(false);
        expect(firestoreStore.has(`${rootCol}/doc-other`)).toBe(true);
      }

      // Jogo preservado e marcado como órfão; jogo de outro grupo intocado
      expect(firestoreStore.get("games/game-1")).toEqual({
        group_id: null,
        group_deleted: true,
        group_deleted_at: {_type: "ServerTimestamp"},
        status: "FINISHED",
        title: "Pelada",
      });
      expect(firestoreStore.get("games/game-other")).toEqual({
        group_id: "group-other",
        status: "SCHEDULED",
      });
    });

    it("faz flush em múltiplos batches ao ultrapassar FIRESTORE_BATCH_SAFE_LIMIT", async () => {
      const groupId = "group-big";
      // 250 membros com user_id = 500 ops (+ 5 games = 505 ops -> 2 batches)
      for (let i = 0; i < 250; i++) {
        const idx = String(i).padStart(4, "0");
        firestoreStore.set(`groups/${groupId}/members/m-${idx}`, {
          user_id: `u-${idx}`,
        });
        firestoreStore.set(`users/u-${idx}/groups/${groupId}`, {role: "MEMBER"});
      }
      for (let g = 0; g < 5; g++) {
        firestoreStore.set(`games/g-${g}`, {group_id: groupId});
      }

      const result = await hardDeleteGroupCascade(groupId);

      expect(result.totalOps).toBe(505);
      expect(result.batches).toBe(2);
      expect(batchInstances[0].opsLog).toHaveLength(450);
      expect(batchInstances[1].opsLog).toHaveLength(55);
      expect(batchInstances[0].commit).toHaveBeenCalledTimes(1);
      expect(batchInstances[1].commit).toHaveBeenCalledTimes(1);
    });

    it("propaga erro se commit de batch falhar para permitir retry", async () => {
      const groupId = "group-err";
      firestoreStore.set(`groups/${groupId}/wall_posts/p1`, {text: "oi"});
      commitErrorAfterBatches = 0;

      await expect(hardDeleteGroupCascade(groupId)).rejects.toThrow(
        "FIRESTORE_BATCH_COMMIT_FAILED"
      );
    });
  });
});

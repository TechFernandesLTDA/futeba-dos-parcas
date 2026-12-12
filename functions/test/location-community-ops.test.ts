import {Timestamp} from "firebase-admin/firestore";

type StoredDoc = Record<string, unknown>;

const firestoreStore = new Map<string, StoredDoc>();
let autoId = 1;

function applyDotUpdates(base: StoredDoc, patch: StoredDoc): StoredDoc {
  const next: StoredDoc = {...base};
  for (const [key, value] of Object.entries(patch)) {
    const incrementOperand =
      value && typeof value === "object" && "operand" in value ?
        (value as {operand: number}).operand :
        null;
    if (key.includes(".")) {
      const parts = key.split(".");
      let cursor: StoredDoc = next;
      for (let i = 0; i < parts.length - 1; i++) {
        const p = parts[i];
        const existing = cursor[p];
        cursor[p] =
          existing && typeof existing === "object" && !Array.isArray(existing) ?
            {...(existing as StoredDoc)} :
            {};
        cursor = cursor[p] as StoredDoc;
      }
      cursor[parts[parts.length - 1]] = value;
    } else if (
      typeof incrementOperand === "number" &&
      value &&
      value.constructor?.name === "NumericIncrementTransform"
    ) {
      const prev = typeof next[key] === "number" ? (next[key] as number) : 0;
      next[key] = prev + incrementOperand;
    } else {
      next[key] = value;
    }
  }
  return next;
}

class FakeDocRef {
  constructor(
    readonly path: string,
    readonly id: string
  ) {}

  async get() {
    const data = firestoreStore.get(this.path);
    return {
      id: this.id,
      exists: Boolean(data),
      data: () => data,
      ref: this,
    };
  }

  async set(data: StoredDoc, options?: {merge?: boolean}) {
    if (options?.merge) {
      const current = firestoreStore.get(this.path) || {};
      firestoreStore.set(this.path, applyDotUpdates(current, data));
    } else {
      firestoreStore.set(this.path, data);
    }
  }

  async update(data: StoredDoc) {
    const current = firestoreStore.get(this.path);
    if (!current) {
      throw new Error(`Document not found at ${this.path}`);
    }
    firestoreStore.set(this.path, applyDotUpdates(current, data));
  }

  async delete() {
    firestoreStore.delete(this.path);
  }

  collection(name: string) {
    return new FakeCollectionRef(`${this.path}/${name}`);
  }
}

class FakeCollectionRef {
  private readonly filters: Array<{field: string; op: string; value: unknown}> = [];
  private limitCount: number | null = null;

  constructor(readonly path: string) {}

  doc(id?: string) {
    const docId = id || `auto_${autoId++}`;
    return new FakeDocRef(`${this.path}/${docId}`, docId);
  }

  where(field: string, op: string, value: unknown) {
    const next = new FakeCollectionRef(this.path);
    next.filters.push(...this.filters, {field, op, value});
    next.limitCount = this.limitCount;
    return next;
  }

  limit(n: number) {
    const next = new FakeCollectionRef(this.path);
    next.filters.push(...this.filters);
    next.limitCount = n;
    return next;
  }

  async get() {
    const prefix = `${this.path}/`;
    let entries: Array<{id: string; data: StoredDoc; ref: FakeDocRef}> = [];
    for (const [fullPath, data] of firestoreStore.entries()) {
      if (!fullPath.startsWith(prefix)) continue;
      const rest = fullPath.slice(prefix.length);
      if (rest.includes("/")) continue;
      entries.push({
        id: rest,
        data,
        ref: new FakeDocRef(fullPath, rest),
      });
    }

    for (const filter of this.filters) {
      entries = entries.filter((entry) => {
        const val = entry.data[filter.field];
        if (filter.op === "==") return val === filter.value;
        return true;
      });
    }

    if (this.limitCount !== null) {
      entries = entries.slice(0, this.limitCount);
    }

    const docs = entries.map((e) => ({
      id: e.id,
      exists: true,
      data: () => e.data,
      ref: e.ref,
    }));

    return {
      docs,
      empty: docs.length === 0,
      size: docs.length,
    };
  }
}

const fakeDb = {
  collection: jest.fn((name: string) => new FakeCollectionRef(name)),
  runTransaction: jest.fn(async <T>(fn: (tx: unknown) => Promise<T>): Promise<T> => {
    const pendingWrites: Array<() => Promise<void>> = [];
    const tx = {
      get: (ref: FakeDocRef) => ref.get(),
      update: (ref: FakeDocRef, data: StoredDoc) => {
        pendingWrites.push(() => ref.update(data));
      },
      set: (ref: FakeDocRef, data: StoredDoc, options?: {merge?: boolean}) => {
        pendingWrites.push(() => ref.set(data, options));
      },
    };
    const result = await fn(tx);
    for (const write of pendingWrites) {
      await write();
    }
    return result;
  }),
};

jest.mock("../src/_db", () => ({
  db: () => fakeDb,
}));

jest.mock("../src/middleware/secure-callable-wrapper", () => ({
  secureCallable: jest.fn((_options, handler) => handler),
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
  },
}));

import {
  computeConsensusDecision,
  computeFreshnessStatus,
  isLocationFieldEmpty,
  parseAndValidateLocationFieldValue,
  reviewLocationCorrection,
  submitLocationQuickContribution,
  verifyLocationFreshness,
  voteLocationCorrection,
} from "../src/locations/location-community-ops";

type CallableFn = (req: {
  auth?: {uid: string; token?: Record<string, unknown>};
  data?: unknown;
}) => Promise<Record<string, unknown>>;

describe("Location Community Ops (Wiki de Quadras)", () => {
  beforeEach(() => {
    firestoreStore.clear();
    autoId = 1;
    jest.clearAllMocks();
  });

  describe("pure helpers", () => {
    it("computes freshness status across thresholds", () => {
      const now = new Date("2026-12-12T12:00:00Z");
      expect(computeFreshnessStatus(null, now)).toBe("STALE");
      expect(
        computeFreshnessStatus(new Date("2026-11-15T12:00:00Z"), now)
      ).toBe("FRESH");
      expect(
        computeFreshnessStatus(new Date("2026-08-01T12:00:00Z"), now)
      ).toBe("AGING");
      expect(
        computeFreshnessStatus(new Date("2026-01-01T12:00:00Z"), now)
      ).toBe("STALE");
    });

    it("parses and validates community-editable fields safely", () => {
      expect(parseAndValidateLocationFieldValue("rain_policy", "covered")).toBe(
        "COVERED"
      );
      expect(
        parseAndValidateLocationFieldValue("allowed_footwear", "society, futsal, society")
      ).toEqual(["SOCIETY", "FUTSAL"]);
      expect(parseAndValidateLocationFieldValue("ball_provided", "sim")).toBe(true);
      expect(parseAndValidateLocationFieldValue("bibs_provided", "nao")).toBe(false);
      expect(parseAndValidateLocationFieldValue("cep", "80010000")).toBe("80010-000");
      expect(parseAndValidateLocationFieldValue("instagram", "arenacuritiba")).toBe(
        "@arenacuritiba"
      );
      expect(parseAndValidateLocationFieldValue("website", "arenacuritiba.com.br")).toBe(
        "https://arenacuritiba.com.br/"
      );
      expect(() =>
        parseAndValidateLocationFieldValue("website", "javascript:alert(1)")
      ).toThrow();
      expect(() =>
        parseAndValidateLocationFieldValue("owner_id", "hacker")
      ).toThrow();
    });

    it("evaluates consensus decisions only on safe allowlisted fields", () => {
      expect(
        computeConsensusDecision({
          confirmWeight: 3,
          rejectWeight: 0,
          fieldKey: "whatsapp",
        })
      ).toBe("AUTO_APPROVED");
      expect(
        computeConsensusDecision({
          confirmWeight: 4,
          rejectWeight: 1,
          fieldKey: "whatsapp",
        })
      ).toBe("PENDING");
      expect(
        computeConsensusDecision({
          confirmWeight: 5,
          rejectWeight: 0,
          fieldKey: "is_active",
        })
      ).toBe("PENDING");
      expect(
        computeConsensusDecision({
          confirmWeight: 0,
          rejectWeight: 3,
          fieldKey: "whatsapp",
        })
      ).toBe("REJECTED");
    });

    it("detects empty fields accurately", () => {
      expect(isLocationFieldEmpty({}, "whatsapp")).toBe(true);
      expect(isLocationFieldEmpty({whatsapp: "   "}, "whatsapp")).toBe(true);
      expect(isLocationFieldEmpty({amenities: []}, "amenities")).toBe(true);
      expect(isLocationFieldEmpty({ball_provided: false}, "ball_provided")).toBe(false);
    });
  });

  describe("verifyLocationFreshness", () => {
    it("records first verification and enforces 30-day per-user cooldown", async () => {
      firestoreStore.set("locations/loc1", {
        name: "Arena Parcas",
        owner_id: "owner1",
        community_verified_count: 2,
      });
      firestoreStore.set("confirmations/c1", {
        user_id: "player1",
        location_id: "loc1",
        was_present: true,
      });

      const fn = verifyLocationFreshness as unknown as CallableFn;
      const first = await fn({
        auth: {uid: "player1"},
        data: {locationId: "loc1", stillActive: true, notes: "Tudo certo ontem"},
      });

      expect(first.alreadyVerifiedRecently).toBe(false);
      expect(first.hasCheckinEvidence).toBe(true);
      expect(first.communityVerifiedCount).toBe(3);
      expect(first.freshnessStatus).toBe("FRESH");

      // Simulate serverTimestamp resolved to now for cooldown check
      const verDoc = firestoreStore.get("locations/loc1/verifications/player1");
      expect(verDoc).toBeDefined();
      if (verDoc) {
        verDoc.verified_at = Timestamp.fromDate(new Date());
      }

      const second = await fn({
        auth: {uid: "player1"},
        data: {locationId: "loc1"},
      });
      expect(second.alreadyVerifiedRecently).toBe(true);
      expect(second.nextEligibleAtIso).toBeTruthy();
    });
  });

  describe("voteLocationCorrection", () => {
    it("auto-approves safe field when weighted consensus reaches 3 with 0 rejections", async () => {
      firestoreStore.set("locations/loc1", {
        name: "Arena Centro",
        address: "Rua A, 10",
        city: "Curitiba",
        state: "PR",
        owner_id: "owner1",
      });
      firestoreStore.set("fields/f1", {
        location_id: "loc1",
        is_active: true,
        hourly_price: 200,
      });
      firestoreStore.set("locations/loc1/correction_reports/rep1", {
        location_id: "loc1",
        reporter_user_id: "reporter1",
        field_key: "whatsapp",
        suggested_value: "(41) 99988-7766",
        status: "PENDING",
        voters: {},
      });
      // Voter 1 has check-in evidence (weight 2)
      firestoreStore.set("confirmations/conf1", {
        user_id: "voter1",
        location_id: "loc1",
        checked_in: true,
      });

      const fn = voteLocationCorrection as unknown as CallableFn;

      // Reporter cannot vote on own suggestion
      await expect(
        fn({
          auth: {uid: "reporter1"},
          data: {locationId: "loc1", reportId: "rep1", vote: "CONFIRM"},
        })
      ).rejects.toThrow();

      // First vote (weight 2) -> still PENDING
      const v1 = await fn({
        auth: {uid: "voter1"},
        data: {locationId: "loc1", reportId: "rep1", vote: "CONFIRM"},
      });
      expect(v1.weight).toBe(2);
      expect(v1.confirmWeight).toBe(2);
      expect(v1.status).toBe("PENDING");
      expect(v1.applied).toBe(false);

      // Second vote (weight 1) -> total 3 -> AUTO_APPROVED & applied
      const v2 = await fn({
        auth: {uid: "voter2"},
        data: {locationId: "loc1", reportId: "rep1", vote: "CONFIRM"},
      });
      expect(v2.weight).toBe(1);
      expect(v2.confirmWeight).toBe(3);
      expect(v2.status).toBe("AUTO_APPROVED");
      expect(v2.applied).toBe(true);

      const updatedLoc = firestoreStore.get("locations/loc1");
      expect(updatedLoc?.whatsapp).toBe("(41) 99988-7766");
      expect(updatedLoc?.freshness_status).toBe("FRESH");
      expect(typeof updatedLoc?.profile_completeness_score).toBe("number");
    });
  });

  describe("reviewLocationCorrection", () => {
    it("allows owner/admin to approve and blocks regular users", async () => {
      firestoreStore.set("locations/loc1", {
        name: "Arena Sul",
        owner_id: "owner1",
        managers: ["mgr1"],
      });
      firestoreStore.set("locations/loc1/correction_reports/rep2", {
        location_id: "loc1",
        reporter_user_id: "player1",
        field_key: "rain_policy",
        suggested_value: "FREE_RESCHEDULE",
        status: "PENDING",
      });

      const fn = reviewLocationCorrection as unknown as CallableFn;

      await expect(
        fn({
          auth: {uid: "randomUser"},
          data: {locationId: "loc1", reportId: "rep2", decision: "APPROVE"},
        })
      ).rejects.toThrow();

      const res = await fn({
        auth: {uid: "mgr1"},
        data: {
          locationId: "loc1",
          reportId: "rep2",
          decision: "APPROVE",
          reviewNotes: "Confirmado com a recepção",
        },
      });

      expect(res.status).toBe("APPROVED");
      expect(res.applied).toBe(true);
      expect(firestoreStore.get("locations/loc1")?.rain_policy).toBe(
        "FREE_RESCHEDULE"
      );
      expect(
        firestoreStore.get("locations/loc1/correction_reports/rep2")?.status
      ).toBe("APPROVED");
    });
  });

  describe("submitLocationQuickContribution", () => {
    it("applies empty fields directly for verified check-in players and queues non-empty ones", async () => {
      firestoreStore.set("locations/loc1", {
        name: "Arena Norte",
        owner_id: "owner1",
        whatsapp: "(41) 98888-1111", // already populated -> must queue, NOT overwrite
      });
      firestoreStore.set("confirmations/conf1", {
        user_id: "player1",
        location_id: "loc1",
        was_present: true,
      });

      const fn = submitLocationQuickContribution as unknown as CallableFn;
      const res = await fn({
        auth: {uid: "player1"},
        data: {
          locationId: "loc1",
          contributions: [
            {fieldKey: "rain_policy", value: "COVERED"},
            {fieldKey: "ball_provided", value: true},
            {fieldKey: "whatsapp", value: "(41) 97777-2222"},
          ],
        },
      });

      expect(res.appliedFields).toEqual(["rain_policy", "ball_provided"]);
      expect(Array.isArray(res.queuedReports)).toBe(true);
      expect((res.queuedReports as Array<unknown>).length).toBe(1);

      const loc = firestoreStore.get("locations/loc1");
      expect(loc?.rain_policy).toBe("COVERED");
      expect(loc?.ball_provided).toBe(true);
      // Original whatsapp MUST remain untouched!
      expect(loc?.whatsapp).toBe("(41) 98888-1111");
    });

    it("queues empty fields when caller has no check-in evidence and is not operator", async () => {
      firestoreStore.set("locations/loc2", {
        name: "Arena Leste",
        owner_id: "owner1",
      });

      const fn = submitLocationQuickContribution as unknown as CallableFn;
      const res = await fn({
        auth: {uid: "stranger"},
        data: {
          locationId: "loc2",
          contributions: [{fieldKey: "rain_policy", value: "CREDIT"}],
        },
      });

      expect(res.appliedFields).toEqual([]);
      expect((res.queuedReports as Array<unknown>).length).toBe(1);
      expect(firestoreStore.get("locations/loc2")?.rain_policy).toBeUndefined();
    });
  });
});

type StoredDoc = Record<string, unknown>;

const firestoreStore = new Map<string, StoredDoc>();
let autoId = 1;

function applyPatch(base: StoredDoc, patch: StoredDoc): StoredDoc {
  const next: StoredDoc = {...base};
  for (const [key, value] of Object.entries(patch)) {
    const asRecord = value as {constructor?: {name?: string}; operand?: number} | null;
    if (
      asRecord &&
      typeof asRecord === "object" &&
      typeof asRecord.operand === "number" &&
      asRecord.constructor?.name === "NumericIncrementTransform"
    ) {
      const prev = typeof next[key] === "number" ? (next[key] as number) : 0;
      next[key] = prev + asRecord.operand;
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
      firestoreStore.set(this.path, applyPatch(current, data));
    } else {
      firestoreStore.set(this.path, {...data});
    }
  }

  async update(data: StoredDoc) {
    const current = firestoreStore.get(this.path);
    if (!current) {
      throw new Error(`Not found: ${this.path}`);
    }
    firestoreStore.set(this.path, applyPatch(current, data));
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
    const clone = new FakeCollectionRef(this.path);
    clone.filters.push(...this.filters, {field, op, value});
    clone.limitCount = this.limitCount;
    return clone;
  }

  limit(n: number) {
    const clone = new FakeCollectionRef(this.path);
    clone.filters.push(...this.filters);
    clone.limitCount = n;
    return clone;
  }

  async get() {
    const prefix = `${this.path}/`;
    const docs = [];
    for (const [docPath, data] of firestoreStore.entries()) {
      if (!docPath.startsWith(prefix)) continue;
      const remainder = docPath.slice(prefix.length);
      if (remainder.includes("/")) continue;

      const matches = this.filters.every((f) => {
        const val = data[f.field];
        if (f.op === "==") return val === f.value;
        if (f.op === ">=") {
          const toMs = (x: unknown): number => {
            if (x && typeof x === "object" && "toMillis" in x) {
              return (x as {toMillis: () => number}).toMillis();
            }
            if (x instanceof Date) return x.getTime();
            return typeof x === "number" ? x : 0;
          };
          return toMs(val) >= toMs(f.value);
        }
        return false;
      });
      if (!matches) continue;

      docs.push({
        id: remainder,
        exists: true,
        data: () => data,
        ref: new FakeDocRef(docPath, remainder),
      });
    }
    const sliced = this.limitCount !== null ? docs.slice(0, this.limitCount) : docs;
    return {docs: sliced, size: sliced.length, empty: sliced.length === 0};
  }
}

const fakeDb = {
  collection: (name: string) => new FakeCollectionRef(name),
  runTransaction: async <T>(fn: (tx: unknown) => Promise<T>): Promise<T> => {
    const tx = {
      get: (ref: FakeDocRef) => ref.get(),
      set: (ref: FakeDocRef, data: StoredDoc, opts?: {merge?: boolean}) => ref.set(data, opts),
      update: (ref: FakeDocRef, data: StoredDoc) => ref.update(data),
    };
    return fn(tx);
  },
};

jest.mock("../../src/_db", () => ({
  db: () => fakeDb,
}));

jest.mock("../../src/middleware/secure-callable-wrapper", () => ({
  secureCallable: (_opts: unknown, handler: (req: unknown) => Promise<unknown>) => handler,
}));

import {
  aggregatePhotoVotes,
  computeSelfServiceVoteWeight,
  isElevatedContributorTier,
  postVenueCommunityMessage,
  reactVenueCommunityMessage,
  resolveTierFromPoints,
  submitCommunityVenuePhoto,
  validateCommunityPhotoUrl,
  voteCommunityVenuePhoto,
} from "../../src/locations/location-community-self-service";

const LOC_ID = "loc_self_1";
const makeStorageUrl = (locationId: string, uid: string, file: string) =>
  `https://firebasestorage.googleapis.com/v0/b/futebadosparcas.appspot.com/o/${encodeURIComponent(`locations/${locationId}/community_photos/${uid}/${file}`)}?alt=media&token=abc`;

const invoke = (fn: unknown, request: unknown) =>
  (fn as (req: unknown) => Promise<Record<string, unknown>>)(request);

beforeEach(() => {
  firestoreStore.clear();
  autoId = 1;
  firestoreStore.set(`locations/${LOC_ID}`, {
    name: "Arena Teste",
    is_active: true,
    photos: [],
    photo_url: null,
  });
});

describe("location-community-self-service pure helpers", () => {
  it("validates photoUrl belonging strictly to caller directory", () => {
    const validUrl = makeStorageUrl(LOC_ID, "user_1", "12345.jpg");
    expect(validateCommunityPhotoUrl(validUrl, LOC_ID, "user_1")).toBe(validUrl);

    const otherUserUrl = makeStorageUrl(LOC_ID, "user_2", "12345.jpg");
    expect(() => validateCommunityPhotoUrl(otherUserUrl, LOC_ID, "user_1")).toThrow();

    expect(() =>
      validateCommunityPhotoUrl("https://evil.example.com/x.jpg", LOC_ID, "user_1")
    ).toThrow();

    expect(() =>
      validateCommunityPhotoUrl(
        validUrl,
        LOC_ID,
        "user_1",
        `locations/${LOC_ID}/community_photos/user_1/../user_2/x.jpg`
      )
    ).toThrow();
  });

  it("computes tier elevation and vote weights correctly", () => {
    expect(isElevatedContributorTier("OLHEIRO")).toBe(false);
    expect(isElevatedContributorTier("BOLEIRO_VERIFICADO")).toBe(false);
    expect(isElevatedContributorTier("CURADOR")).toBe(true);
    expect(isElevatedContributorTier("EMBAIXADOR")).toBe(true);

    expect(computeSelfServiceVoteWeight(false, "OLHEIRO")).toBe(1);
    expect(computeSelfServiceVoteWeight(true, "OLHEIRO")).toBe(2);
    expect(computeSelfServiceVoteWeight(false, "CURADOR")).toBe(2);
  });

  it("aggregates weighted photo votes accurately", () => {
    const totals = aggregatePhotoVotes({
      u1: {vote: "CONFIRM", weight: 2, has_checkin_evidence: true},
      u2: {vote: "CONFIRM", weight: 1, has_checkin_evidence: false},
      u3: {vote: "REJECT", weight: 1, has_checkin_evidence: false},
    });
    expect(totals).toEqual({
      confirmWeight: 3,
      rejectWeight: 1,
      confirmCount: 2,
      rejectCount: 1,
    });
  });
});

describe("community photo submit & voting", () => {
  it("keeps photo PENDING without check-in/elevated tier and promotes at confirm_weight >= 3", async () => {
    const url = makeStorageUrl(LOC_ID, "u_olheiro", "pitch.jpg");
    const submitted = await invoke(submitCommunityVenuePhoto, {
      auth: {uid: "u_olheiro"},
      data: {
        locationId: LOC_ID,
        photoUrl: url,
        category: "PITCH",
        caption: "Gramado novo!",
        isCoverCandidate: true,
      },
    });

    expect(submitted.status).toBe("PENDING");
    expect(submitted.promotedToGallery).toBe(false);
    expect(submitted.pointsAwarded).toBe(15);

    const photoId = String(submitted.photoId);

    // Self-vote blocked
    await expect(
      invoke(voteCommunityVenuePhoto, {
        auth: {uid: "u_olheiro"},
        data: {locationId: LOC_ID, photoId, vote: "CONFIRM"},
      })
    ).rejects.toThrow();

    // First voter (no check-in, weight 1)
    const v1 = await invoke(voteCommunityVenuePhoto, {
      auth: {uid: "u_voter1"},
      data: {locationId: LOC_ID, photoId, vote: "CONFIRM"},
    });
    expect(v1.status).toBe("PENDING");
    expect(v1.confirmWeight).toBe(1);

    // Second voter has check-in evidence (weight 2) -> total 3 -> APPROVED
    firestoreStore.set("confirmations/c1", {
      user_id: "u_voter2",
      location_id: LOC_ID,
      was_present: true,
    });
    const v2 = await invoke(voteCommunityVenuePhoto, {
      auth: {uid: "u_voter2"},
      data: {locationId: LOC_ID, photoId, vote: "CONFIRM"},
    });
    expect(v2.status).toBe("APPROVED");
    expect(v2.confirmWeight).toBe(3);

    const loc = firestoreStore.get(`locations/${LOC_ID}`);
    expect(loc?.photos).toEqual([url]);
    expect(loc?.photo_url).toBe(url);
  });

  it("auto-approves photo when uploader has check-in evidence", async () => {
    firestoreStore.set("confirmations/c_auto", {
      user_id: "u_checkin",
      location_id: LOC_ID,
      checked_in: true,
    });
    const url = makeStorageUrl(LOC_ID, "u_checkin", "lights.webp");
    const res = await invoke(submitCommunityVenuePhoto, {
      auth: {uid: "u_checkin"},
      data: {
        locationId: LOC_ID,
        photoUrl: url,
        category: "LIGHTING",
      },
    });
    expect(res.status).toBe("APPROVED");
    expect(res.promotedToGallery).toBe(true);
    expect(firestoreStore.get(`locations/${LOC_ID}`)?.photos).toEqual([url]);
  });

  it("rejects photo and removes from gallery at reject_weight >= 3", async () => {
    const url = makeStorageUrl(LOC_ID, "u_curador", "bad.jpg");
    firestoreStore.set("venue_contributor_stats/u_curador", {tier: "CURADOR"});
    const sub = await invoke(submitCommunityVenuePhoto, {
      auth: {uid: "u_curador"},
      data: {locationId: LOC_ID, photoUrl: url, category: "OTHER"},
    });
    expect(sub.status).toBe("APPROVED");
    const photoId = String(sub.photoId);

    firestoreStore.set("venue_contributor_stats/u_r1", {tier: "EMBAIXADOR"});
    await invoke(voteCommunityVenuePhoto, {
      auth: {uid: "u_r1"},
      data: {locationId: LOC_ID, photoId, vote: "REJECT"},
    });
    const r2 = await invoke(voteCommunityVenuePhoto, {
      auth: {uid: "u_r2"},
      data: {locationId: LOC_ID, photoId, vote: "REJECT"},
    });
    expect(r2.status).toBe("REJECTED");
    expect(firestoreStore.get(`locations/${LOC_ID}`)?.photos).toEqual([]);
  });
});

describe("community venue posts & self-moderation", () => {
  it("posts message, toggles like, prevents self-flag, and hides at 3 flags", async () => {
    const posted = await invoke(postVenueCommunityMessage, {
      auth: {uid: "u_author"},
      data: {
        locationId: LOC_ID,
        type: "VAGA_ABERTA",
        message: "Precisamos de 2 goleiros para quinta às 20h!",
      },
    });
    expect(posted.status).toBe("ACTIVE");
    const postId = String(posted.postId);

    // Like on
    const likeOn = await invoke(reactVenueCommunityMessage, {
      auth: {uid: "u_fan"},
      data: {locationId: LOC_ID, postId, action: "LIKE"},
    });
    expect(likeOn.likesCount).toBe(1);
    expect(likeOn.likedByMe).toBe(true);

    // Like off
    const likeOff = await invoke(reactVenueCommunityMessage, {
      auth: {uid: "u_fan"},
      data: {locationId: LOC_ID, postId, action: "LIKE"},
    });
    expect(likeOff.likesCount).toBe(0);
    expect(likeOff.likedByMe).toBe(false);

    // Self-flag blocked
    await expect(
      invoke(reactVenueCommunityMessage, {
        auth: {uid: "u_author"},
        data: {locationId: LOC_ID, postId, action: "FLAG"},
      })
    ).rejects.toThrow();

    // 3 distinct flags hide the post automatically
    const f1 = await invoke(reactVenueCommunityMessage, {
      auth: {uid: "u_f1"},
      data: {locationId: LOC_ID, postId, action: "FLAG"},
    });
    expect(f1.status).toBe("ACTIVE");
    const f2 = await invoke(reactVenueCommunityMessage, {
      auth: {uid: "u_f2"},
      data: {locationId: LOC_ID, postId, action: "FLAG"},
    });
    expect(f2.status).toBe("ACTIVE");
    const f3 = await invoke(reactVenueCommunityMessage, {
      auth: {uid: "u_f3"},
      data: {locationId: LOC_ID, postId, action: "FLAG"},
    });
    expect(f3.status).toBe("HIDDEN_BY_COMMUNITY");
    expect(f3.flagsCount).toBe(3);
  });

  it("rejects message shorter than 5 chars", async () => {
    await expect(
      invoke(postVenueCommunityMessage, {
        auth: {uid: "u_author"},
        data: {locationId: LOC_ID, type: "RESENHA", message: "Oi"},
      })
    ).rejects.toThrow();
  });

  it("rejects duplicate photo contentHash on the same location", async () => {
    const hash = "a".repeat(64);
    const url1 = makeStorageUrl(LOC_ID, "u_hash1", "first.jpg");
    await invoke(submitCommunityVenuePhoto, {
      auth: {uid: "u_hash1"},
      data: {locationId: LOC_ID, photoUrl: url1, contentHash: hash, category: "PITCH"},
    });

    const url2 = makeStorageUrl(LOC_ID, "u_hash2", "dup.jpg");
    await expect(
      invoke(submitCommunityVenuePhoto, {
        auth: {uid: "u_hash2"},
        data: {locationId: LOC_ID, photoUrl: url2, contentHash: hash, category: "PITCH"},
      })
    ).rejects.toThrow(/já foi enviada/);
  });

  it("auto-upgrades contributor tier when crossing reputation thresholds", async () => {
    expect(resolveTierFromPoints(0)).toBe("OLHEIRO");
    expect(resolveTierFromPoints(50)).toBe("BOLEIRO_VERIFICADO");
    expect(resolveTierFromPoints(150)).toBe("CURADOR");
    expect(resolveTierFromPoints(400)).toBe("EMBAIXADOR");

    firestoreStore.set("venue_contributor_stats/u_level", {
      uid: "u_level",
      points: 40,
      tier: "OLHEIRO",
      photos_submitted: 0,
    });
    const url = makeStorageUrl(LOC_ID, "u_level", "upgrade.jpg");
    await invoke(submitCommunityVenuePhoto, {
      auth: {uid: "u_level"},
      data: {locationId: LOC_ID, photoUrl: url, category: "EXTERIOR"},
    });
    const updated = firestoreStore.get("venue_contributor_stats/u_level");
    expect(updated?.points).toBe(55);
    expect(updated?.tier).toBe("BOLEIRO_VERIFICADO");
  });

  it("sets hidden_reason when post reaches 3 distinct flags", async () => {
    const posted = await invoke(postVenueCommunityMessage, {
      auth: {uid: "u_spammer"},
      data: {locationId: LOC_ID, type: "RESENHA", message: "Mensagem suspeita de spam"},
    });
    const postId = String(posted.postId);
    for (const flagger of ["u_s1", "u_s2", "u_s3"]) {
      await invoke(reactVenueCommunityMessage, {
        auth: {uid: flagger},
        data: {locationId: LOC_ID, postId, action: "FLAG"},
      });
    }
    const stored = firestoreStore.get(`locations/${LOC_ID}/community_posts/${postId}`);
    expect(stored?.status).toBe("HIDDEN_BY_COMMUNITY");
    expect(stored?.hidden_reason).toBe("COMMUNITY_CONSENSUS");
    expect(stored?.hidden_at).toBeDefined();
  });
});

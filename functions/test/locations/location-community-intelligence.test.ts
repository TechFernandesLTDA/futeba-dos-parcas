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
  private orderField: string | null = null;
  private orderDir: "asc" | "desc" = "asc";
  private limitCount: number | null = null;

  constructor(readonly path: string) {}

  doc(id?: string) {
    const docId = id || `auto_${autoId++}`;
    return new FakeDocRef(`${this.path}/${docId}`, docId);
  }

  async add(data: StoredDoc) {
    const ref = this.doc();
    await ref.set(data);
    return ref;
  }

  where(field: string, op: string, value: unknown) {
    const next = new FakeCollectionRef(this.path);
    next.filters.push(...this.filters, {field, op, value});
    next.orderField = this.orderField;
    next.orderDir = this.orderDir;
    next.limitCount = this.limitCount;
    return next;
  }

  orderBy(field: string, dir: "asc" | "desc" = "asc") {
    const next = new FakeCollectionRef(this.path);
    next.filters.push(...this.filters);
    next.orderField = field;
    next.orderDir = dir;
    next.limitCount = this.limitCount;
    return next;
  }

  limit(n: number) {
    const next = new FakeCollectionRef(this.path);
    next.filters.push(...this.filters);
    next.orderField = this.orderField;
    next.orderDir = this.orderDir;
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

    if (this.orderField) {
      const field = this.orderField;
      const dir = this.orderDir === "desc" ? -1 : 1;
      entries.sort((a, b) => {
        const av = typeof a.data[field] === "number" ? (a.data[field] as number) : 0;
        const bv = typeof b.data[field] === "number" ? (b.data[field] as number) : 0;
        return (av - bv) * dir;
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

jest.mock("../../src/_db", () => ({
  db: () => fakeDb,
}));

jest.mock("../../src/middleware/secure-callable-wrapper", () => ({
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
  SUPPORT_EMAIL,
  aggregateCommunityPricing,
  buildNextContributorStats,
  buildOwnershipClaimContactInfo,
  computeCommunityIntelligenceScore,
  computeContributorTier,
  computeContributorTrustScore,
  computeCrossValidationWeight,
  computeFreshnessScore,
  computeMissingInfoImpact,
  computeNameSimilarity,
  computeRecencyDecayWeight,
  computeSampleWeight,
  computeWeightedMedian,
  createCommunityLocation,
  evaluateAttributeConsensus,
  filterOutliersIqrMad,
  findDuplicateCandidates,
  getVenueIntelligenceRankings,
  normalizeCrossValidationSuggestedValue,
  shouldPromoteCommunityDraftToVerified,
  submitLocationCrossValidation,
  submitLocationOwnershipClaim,
  submitLocationPriceReport,
} from "../../src/locations/location-community-intelligence";

type CallableFn = (req: {
  auth?: {uid: string; token?: Record<string, unknown>};
  data?: unknown;
}) => Promise<Record<string, unknown>>;

describe("Location Community Intelligence", () => {
  beforeEach(() => {
    firestoreStore.clear();
    autoId = 1;
    jest.clearAllMocks();
    delete process.env.SUPPORT_WHATSAPP_NUMBER;
  });

  describe("deduplication helpers", () => {
    it("computes normalized name similarity accurately", () => {
      expect(computeNameSimilarity("Arena Batel", "aréna batel")).toBe(1);
      expect(computeNameSimilarity("Arena Batel", "Arena Batel Society")).toBeGreaterThanOrEqual(0.8);
      expect(computeNameSimilarity("Arena Batel", "Quadra da Praia")).toBeLessThan(0.35);
    });

    it("detects duplicates by Haversine distance, normalized name/city, and phone", () => {
      const existing = [
        {
          id: "loc_1",
          name: "Arena Água Verde",
          city: "Curitiba",
          state: "PR",
          address: "Rua Brasil 100",
          latitude: -25.451,
          longitude: -49.281,
          whatsapp: "(41) 99999-1234",
        },
        {
          id: "loc_2",
          name: "Quadra do Parque",
          city: "São Paulo",
          state: "SP",
          latitude: -23.5505,
          longitude: -46.6333,
        },
      ];

      // Nearby + similar name
      const byDistance = findDuplicateCandidates(
        {
          name: "Arena Agua Verde Society",
          city: "Curitiba",
          latitude: -25.4513,
          longitude: -49.2812,
        },
        existing
      );
      expect(byDistance).toHaveLength(1);
      expect(byDistance[0].locationId).toBe("loc_1");
      expect(byDistance[0].distanceMeters).toBeLessThan(100);
      expect(byDistance[0].nameSimilarity).toBeGreaterThanOrEqual(0.8);

      // Same phone even without coords
      const byPhone = findDuplicateCandidates(
        {
          name: "Novo Nome Totalmente Diferente",
          city: "Pinhais",
          whatsapp: "+55 41 99999-1234",
        },
        existing
      );
      expect(byPhone).toHaveLength(1);
      expect(byPhone[0].locationId).toBe("loc_1");
      expect(byPhone[0].reason).toContain("matching_phone");

      // Distinct venue in another city
      const distinct = findDuplicateCandidates(
        {
          name: "Estádio das Palmeiras",
          city: "Londrina",
          latitude: -23.31,
          longitude: -51.16,
        },
        existing
      );
      expect(distinct).toHaveLength(0);
    });
  });

  describe("pricing statistics (decay, weights, IQR/MAD, weighted median)", () => {
    const now = new Date("2026-12-22T12:00:00Z");

    it("applies exponential recency decay with floor", () => {
      expect(computeRecencyDecayWeight(now, now, 90)).toBe(1);
      const ninetyDaysAgo = new Date(now.getTime() - 90 * 86400000);
      expect(computeRecencyDecayWeight(ninetyDaysAgo, now, 90)).toBeCloseTo(0.5, 1);
      const veryOld = new Date(now.getTime() - 1000 * 86400000);
      expect(computeRecencyDecayWeight(veryOld, now, 90)).toBe(0.1);
    });

    it("doubles weight for GPS check-in evidence and scales by trust score", () => {
      const noCheckin = computeSampleWeight({
        reportedAt: now,
        hasCheckinEvidence: false,
        contributorTrustScore: 50,
        now,
      });
      const withCheckin = computeSampleWeight({
        reportedAt: now,
        hasCheckinEvidence: true,
        contributorTrustScore: 50,
        now,
      });
      expect(withCheckin).toBeCloseTo(noCheckin * 2, 2);

      const highTrust = computeSampleWeight({
        reportedAt: now,
        hasCheckinEvidence: false,
        contributorTrustScore: 100,
        now,
      });
      expect(highTrust).toBeGreaterThan(noCheckin);
    });

    it("rejects extreme outliers via IQR/MAD including zero-MAD datasets", () => {
      const result = filterOutliersIqrMad([
        {value: 180},
        {value: 190},
        {value: 185},
        {value: 195},
        {value: 188},
        {value: 1500},
        {value: 25},
      ]);
      expect(result.outliers.map((o) => o.value).sort((a, b) => a - b)).toEqual([25, 1500]);
      expect(result.inliers).toHaveLength(5);

      const zeroMad = filterOutliersIqrMad([
        {value: 200},
        {value: 200},
        {value: 200},
        {value: 200},
        {value: 999},
      ]);
      expect(zeroMad.outliers.map((o) => o.value)).toEqual([999]);
      expect(zeroMad.inliers).toHaveLength(4);
    });

    it("keeps small samples (< 4) untouched", () => {
      const small = [{value: 100}, {value: 250}, {value: 900}];
      const res = filterOutliersIqrMad(small);
      expect(res.inliers).toHaveLength(3);
      expect(res.outliers).toHaveLength(0);
    });

    it("computes weighted median favoring higher-weight samples", () => {
      expect(
        computeWeightedMedian([
          {value: 150, weight: 1},
          {value: 160, weight: 1},
          {value: 220, weight: 5},
        ])
      ).toBe(220);

      expect(
        computeWeightedMedian([
          {value: 100, weight: 2},
          {value: 200, weight: 2},
        ])
      ).toBe(150);
    });

    it("aggregates community pricing with modality and timeSlot breakdown", () => {
      const recent = new Date(now.getTime() - 5 * 86400000);
      const old = new Date(now.getTime() - 180 * 86400000);
      const agg = aggregateCommunityPricing(
        [
          {
            userId: "u1",
            modality: "SOCIETY",
            timeSlot: "WEEKDAY_NIGHT",
            hourlyPrice: 200,
            perPlayerPrice: 15,
            hasCheckinEvidence: true,
            contributorTrustScore: 80,
            reportedAt: recent,
          },
          {
            userId: "u2",
            modality: "SOCIETY",
            timeSlot: "WEEKDAY_NIGHT",
            hourlyPrice: 210,
            perPlayerPrice: 16,
            hasCheckinEvidence: false,
            contributorTrustScore: 60,
            reportedAt: recent,
          },
          {
            userId: "u3",
            modality: "SOCIETY",
            timeSlot: "WEEKEND",
            hourlyPrice: 220,
            perPlayerPrice: 17,
            hasCheckinEvidence: true,
            contributorTrustScore: 90,
            reportedAt: recent,
          },
          {
            userId: "u4",
            modality: "FUTSAL",
            timeSlot: "WEEKDAY_DAY",
            hourlyPrice: 195,
            perPlayerPrice: 20,
            hasCheckinEvidence: false,
            contributorTrustScore: 50,
            reportedAt: old,
          },
          {
            userId: "u5",
            modality: "SOCIETY",
            timeSlot: "WEEKDAY_NIGHT",
            hourlyPrice: 2500,
            perPlayerPrice: 180,
            hasCheckinEvidence: false,
            contributorTrustScore: 20,
            reportedAt: recent,
          },
        ],
        now
      );

      expect(agg).not.toBeNull();
      expect(agg?.outlier_count).toBe(1);
      expect(agg?.sample_count).toBe(4);
      expect(agg?.min_hourly).toBe(195);
      expect(agg?.max_hourly).toBe(220);
      expect(agg?.median_hourly).toBeGreaterThanOrEqual(200);
      expect(agg?.median_hourly).toBeLessThanOrEqual(220);
      expect(agg?.by_modality.SOCIETY?.by_time_slot.WEEKDAY_NIGHT?.sample_count).toBe(2);
      expect(agg?.by_modality.FUTSAL?.by_time_slot.WEEKDAY_DAY?.median_hourly).toBe(195);
      expect(["LOW", "MEDIUM", "HIGH"]).toContain(agg?.confidence_level);
    });
  });

  describe("trust tiers, consensus, and intelligence/freshness scores", () => {
    it("maps contributor tiers strictly by points, trust score, and validationsCount", () => {
      expect(computeContributorTier(10, 50, 0)).toBe("OLHEIRO");
      expect(computeContributorTier(50, 52, 0)).toBe("BOLEIRO_VERIFICADO");
      expect(computeContributorTier(200, 68, 9)).toBe("BOLEIRO_VERIFICADO");
      expect(computeContributorTier(200, 68, 10)).toBe("CURADOR");
      expect(computeContributorTier(500, 80, 24)).toBe("CURADOR");
      expect(computeContributorTier(500, 80, 25)).toBe("EMBAIXADOR");
      expect(computeContributorTier(600, 60, 30)).toBe("BOLEIRO_VERIFICADO");
    });

    it("updates contributor trust score and stats reducer properly", () => {
      const trustHigh = computeContributorTrustScore({
        venuesCreated: 3,
        pricesReported: 10,
        validationsCount: 15,
        accurateValidations: 14,
        rejectedValidations: 1,
        checkinBackedCount: 25,
      });
      const trustLow = computeContributorTrustScore({
        venuesCreated: 0,
        pricesReported: 1,
        validationsCount: 10,
        accurateValidations: 1,
        rejectedValidations: 9,
        checkinBackedCount: 0,
      });
      expect(trustHigh).toBeGreaterThan(80);
      expect(trustLow).toBeLessThan(50);

      const next = buildNextContributorStats(null, {
        uid: "u1",
        displayName: "Zé Boleiro",
        pointsDelta: 80,
        pricesReportedDelta: 4,
        validationsCountDelta: 4,
        accurateValidationsDelta: 4,
        checkinBackedDelta: 6,
      });
      expect(next.points).toBe(80);
      expect(next.accuracy_rate).toBe(1);
      expect(next.tier).toBe("BOLEIRO_VERIFICADO");
    });

    it("evaluates cross-validation weight, consensus, and promotion rules", () => {
      const wBase = computeCrossValidationWeight({
        hasCheckinEvidence: false,
        hasScheduledGameSignal: false,
        contributorTrustScore: 50,
      });
      const wBoosted = computeCrossValidationWeight({
        hasCheckinEvidence: true,
        hasScheduledGameSignal: true,
        contributorTrustScore: 80,
      });
      expect(wBoosted).toBeGreaterThan(wBase * 2);

      expect(evaluateAttributeConsensus(4.5, 0)).toBe("AUTO_APPROVED");
      expect(evaluateAttributeConsensus(2.5, 0)).toBe("PENDING");
      expect(evaluateAttributeConsensus(1, 5)).toBe("REJECTED");
      expect(evaluateAttributeConsensus(4, 3)).toBe("PENDING");

      expect(
        shouldPromoteCommunityDraftToVerified({
          currentStatus: "COMMUNITY_DRAFT",
          validationCount: 3,
          distinctValidators: 2,
          confirmedAttributesCount: 2,
          hasScheduledGameSignal: false,
          intelligenceScore: 48,
        })
      ).toBe(true);
      expect(
        shouldPromoteCommunityDraftToVerified({
          currentStatus: "COMMUNITY_DRAFT",
          validationCount: 1,
          distinctValidators: 1,
          confirmedAttributesCount: 0,
          hasScheduledGameSignal: false,
          intelligenceScore: 30,
        })
      ).toBe(false);
    });

    it("computes freshness, intelligence, and missing-info impact scores", () => {
      const now = new Date("2026-12-22T12:00:00Z");
      expect(computeFreshnessScore({lastActivityAt: now, now})).toBe(100);
      expect(
        computeFreshnessScore({
          lastActivityAt: new Date(now.getTime() - 120 * 86400000),
          now,
        })
      ).toBeLessThan(60);
      expect(computeFreshnessScore({lastActivityAt: null, now})).toBe(0);

      const lowScore = computeCommunityIntelligenceScore({
        completenessScore: 20,
        freshnessScore: 10,
        pricingSampleCount: 0,
        pricingConfidenceScore: 0,
        validationsCount: 0,
        distinctContributors: 0,
        scheduledGamesCount: 0,
        reviewsCount: 0,
        communityStatus: "COMMUNITY_DRAFT",
      });
      const highScore = computeCommunityIntelligenceScore({
        completenessScore: 95,
        freshnessScore: 98,
        pricingSampleCount: 6,
        pricingConfidenceScore: 90,
        validationsCount: 8,
        distinctContributors: 5,
        scheduledGamesCount: 10,
        reviewsCount: 12,
        communityStatus: "COMMUNITY_VERIFIED",
      });
      expect(highScore).toBeGreaterThan(lowScore);
      expect(highScore).toBeLessThanOrEqual(100);

      const missing = computeMissingInfoImpact({games_count: 10, reviews_count: 5});
      expect(missing.missingFields).toContain("price");
      expect(missing.missingFields).toContain("whatsapp");
      expect(missing.impactScore).toBe(100);
    });

    it("validates cross-validation suggested values safely", () => {
      expect(normalizeCrossValidationSuggestedValue("lighting", "sim")).toBe(true);
      expect(normalizeCrossValidationSuggestedValue("price", 180)).toBe(180);
      expect(normalizeCrossValidationSuggestedValue("operational_status", "active")).toBe("ACTIVE");
      expect(() =>
        normalizeCrossValidationSuggestedValue("price", 99999)
      ).toThrow();
      expect(() =>
        normalizeCrossValidationSuggestedValue("operational_status", "INVALID")
      ).toThrow();
    });
  });

  describe("ownership claim contact builder", () => {
    it("formats summary, mailtoUrl, and whatsappUrl without leaking raw CNPJ", () => {
      const info = buildOwnershipClaimContactInfo({
        locationId: "loc_99",
        venueName: "Arena Parças",
        ownerName: "Carlos Silva",
        role: "OWNER",
        phone: "(41) 99999-8888",
        email: "carlos@arenaparcas.com.br",
        cnpjMasked: "**.***.***/0001-**",
        tractionSnapshot: {
          gamesCount: 42,
          reviewsCount: 19,
          contributorsCount: 7,
          intelligenceScore: 84,
        },
        supportWhatsappNumber: "5541988887777",
      });

      expect(info.supportEmail).toBe(SUPPORT_EMAIL);
      expect(info.contactSummary).toContain("42 jogos");
      expect(info.contactSummary).toContain("84/100");
      expect(info.contactSummary).toContain("**.***.***/0001-**");
      expect(info.mailtoUrl).toContain(`mailto:${SUPPORT_EMAIL}`);
      expect(info.whatsappUrl).toContain("https://wa.me/5541988887777?text=");
    });
  });

  describe("callable integration flows", () => {
    it("requires auth on createCommunityLocation", async () => {
      await expect(
        (createCommunityLocation as unknown as CallableFn)({data: {name: "X", city: "SP", state: "SP"}})
      ).rejects.toThrow();
    });

    it("detects duplicate on createCommunityLocation and allows explicit override", async () => {
      firestoreStore.set("locations/loc_existing", {
        name: "Arena Água Verde",
        city: "Curitiba",
        city_normalized: "arena agua verde",
        state: "PR",
        latitude: -25.451,
        longitude: -49.281,
      });

      const dupRes = await (createCommunityLocation as unknown as CallableFn)({
        auth: {uid: "u1"},
        data: {
          name: "Arena Agua Verde",
          city: "Curitiba",
          state: "PR",
          latitude: -25.4511,
          longitude: -49.2811,
        },
      });
      expect(dupRes.created).toBe(false);
      expect(dupRes.duplicateFound).toBe(true);
      expect((dupRes.duplicateCandidates as Array<{locationId: string}>)[0].locationId).toBe(
        "loc_existing"
      );

      const createdRes = await (createCommunityLocation as unknown as CallableFn)({
        auth: {uid: "u1"},
        data: {
          name: "Arena Agua Verde",
          city: "Curitiba",
          state: "PR",
          latitude: -25.4511,
          longitude: -49.2811,
          initialHourlyPrice: 220,
          confirmNotDuplicate: true,
        },
      });
      expect(createdRes.created).toBe(true);
      expect(createdRes.communityStatus).toBe("COMMUNITY_DRAFT");
      const newLocId = createdRes.locationId as string;
      const saved = firestoreStore.get(`locations/${newLocId}`);
      expect(saved?.community_status).toBe("COMMUNITY_DRAFT");
      expect(firestoreStore.get("venue_contributor_stats/u1")?.venues_created).toBe(1);
    });

    it("submits price reports, updates community_pricing, and awards contributor points", async () => {
      firestoreStore.set("locations/loc_1", {
        name: "Arena Teste",
        city: "Curitiba",
        state: "PR",
        community_status: "COMMUNITY_DRAFT",
      });
      firestoreStore.set("confirmations/c1", {
        user_id: "u1",
        location_id: "loc_1",
        checked_in: true,
      });

      const res = await (submitLocationPriceReport as unknown as CallableFn)({
        auth: {uid: "u1"},
        data: {
          locationId: "loc_1",
          modality: "SOCIETY",
          timeSlot: "WEEKDAY_NIGHT",
          hourlyPrice: 240,
        },
      });
      expect(res.hasCheckinEvidence).toBe(true);
      expect(res.pointsAwarded).toBe(15);
      const pricing = res.communityPricing as {median_hourly: number; sample_count: number};
      expect(pricing.median_hourly).toBe(240);
      expect(pricing.sample_count).toBe(1);
      const reportDoc = firestoreStore.get(`locations/loc_1/price_reports/${res.reportId as string}`);
      expect(reportDoc?.reporter_uid).toBe("u1");
      expect(reportDoc?.contributor_tier).toBe("OLHEIRO");
    });

    it("cross-validates attributes, promotes COMMUNITY_DRAFT -> COMMUNITY_VERIFIED, and updates rankings", async () => {
      firestoreStore.set("locations/loc_draft", {
        name: "Arena Nova",
        city: "Curitiba",
        state: "PR",
        address: "Rua X 10",
        latitude: -25.45,
        longitude: -49.28,
        community_status: "COMMUNITY_DRAFT",
        community_pricing: {sample_count: 3, confidence_score: 75, median_hourly: 200},
        games_count: 4,
        reviews_count: 2,
      });
      firestoreStore.set("games/g1", {location_id: "loc_draft", status: "SCHEDULED"});
      firestoreStore.set("confirmations/c_u1", {
        user_id: "u1",
        location_id: "loc_draft",
        was_present: true,
      });
      firestoreStore.set("confirmations/c_u2", {
        user_id: "u2",
        location_id: "loc_draft",
        checked_in: true,
      });

      // u1 confirms lighting
      await (submitLocationCrossValidation as unknown as CallableFn)({
        auth: {uid: "u1"},
        data: {
          locationId: "loc_draft",
          attribute: "lighting",
          vote: "CONFIRM",
          suggestedValue: true,
        },
      });
      // u2 confirms lighting -> reaches consensus
      const resLighting = await (submitLocationCrossValidation as unknown as CallableFn)({
        auth: {uid: "u2"},
        data: {
          locationId: "loc_draft",
          attribute: "lighting",
          vote: "CONFIRM",
          suggestedValue: true,
        },
      });
      expect(resLighting.consensusStatus).toBe("AUTO_APPROVED");
      expect(resLighting.appliedFieldUpdate).toBe(true);
      expect(firestoreStore.get("locations/loc_draft")?.has_lighting).toBe(true);

      // u1 confirms cover (3rd validation, 2 distinct validators, score >= 40) -> promotes to COMMUNITY_VERIFIED!
      const resCoverU1 = await (submitLocationCrossValidation as unknown as CallableFn)({
        auth: {uid: "u1"},
        data: {
          locationId: "loc_draft",
          attribute: "cover",
          vote: "CONFIRM",
          suggestedValue: true,
        },
      });
      expect(resCoverU1.promotedToVerified).toBe(true);
      expect(resCoverU1.communityStatus).toBe("COMMUNITY_VERIFIED");

      // u2 confirms cover -> reaches consensus and auto-applies is_covered
      const resCover = await (submitLocationCrossValidation as unknown as CallableFn)({
        auth: {uid: "u2"},
        data: {
          locationId: "loc_draft",
          attribute: "cover",
          vote: "CONFIRM",
          suggestedValue: true,
        },
      });
      expect(resCover.consensusStatus).toBe("AUTO_APPROVED");
      expect(resCover.appliedFieldUpdate).toBe(true);
      expect(firestoreStore.get("locations/loc_draft")?.is_covered).toBe(true);
      expect(resCover.promotedToVerified).toBe(false);
      expect(resCover.communityStatus).toBe("COMMUNITY_VERIFIED");
      const savedValidation = firestoreStore.get("locations/loc_draft/cross_validations/u2_cover");
      expect(savedValidation?.validator_uid).toBe("u2");
      expect(savedValidation?.contributor_tier).toBe("OLHEIRO");
      expect(savedValidation?.consensus_status).toBe("AUTO_APPROVED");
      expect(savedValidation?.created_at).toBeDefined();

      const rankings = await (getVenueIntelligenceRankings as unknown as CallableFn)({
        auth: {uid: "u1"},
        data: {city: "Curitiba", limit: 5},
      });
      expect((rankings.topContributors as unknown[]).length).toBeGreaterThanOrEqual(2);
      const topVenue = (rankings.topVenues as Array<Record<string, unknown>>)[0];
      expect(topVenue.locationId).toBe("loc_draft");
      expect(typeof topVenue.communityIntelligenceScore).toBe("number");
      expect(typeof topVenue.profileCompletenessScore).toBe("number");
      expect(topVenue.sampleCount).toBe(3);
      expect((rankings.venuesNeedingHelp as unknown[]).length).toBeGreaterThanOrEqual(1);
    });

    it("submits ownership claim with traction snapshot, masks CNPJ, and returns contact URLs", async () => {
      firestoreStore.set("locations/loc_claim", {
        name: "Quadra Central",
        city: "Curitiba",
        state: "PR",
        games_count: 15,
        reviews_count: 8,
        community_contributors_count: 4,
        community_intelligence_score: 72,
      });

      const res = await (submitLocationOwnershipClaim as unknown as CallableFn)({
        auth: {uid: "owner_1"},
        data: {
          locationId: "loc_claim",
          ownerName: "Maria Souza",
          role: "OWNER",
          phone: "(41) 99999-1234",
          email: "maria@quadracentral.com.br",
          cnpj: "11.222.333/0001-81",
          proofNote: "Sou a sócia-administradora.",
        },
      });

      expect(res.status).toBe("PENDING_REVIEW");
      expect(res.supportEmail).toBe(SUPPORT_EMAIL);
      expect(res.tractionSnapshot).toEqual({
        gamesCount: 15,
        reviewsCount: 8,
        contributorsCount: 4,
        intelligenceScore: 72,
      });

      const savedClaim = firestoreStore.get(`location_ownership_claims/${res.claimId as string}`);
      expect(savedClaim?.location_name).toBe("Quadra Central");
      expect(savedClaim?.cnpj_masked).toBe("**.***.***/0001-**");
      expect(JSON.stringify(savedClaim)).not.toContain("11222333000181");
      expect(JSON.stringify(savedClaim)).not.toContain("11.222.333/0001-81");
      expect(firestoreStore.get("locations/loc_claim")?.has_active_ownership_claim).toBe(true);
    });
  });
});

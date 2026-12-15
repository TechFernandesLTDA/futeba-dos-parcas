import {FieldValue, Timestamp} from "firebase-admin/firestore";

type StoredDoc = Record<string, unknown>;

const firestoreStore = new Map<string, StoredDoc>();
let autoId = 1;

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

  async set(data: StoredDoc) {
    firestoreStore.set(this.path, data);
  }

  async update(data: StoredDoc) {
    const existing = firestoreStore.get(this.path) || {};
    firestoreStore.set(this.path, {...existing, ...data});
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

  select(..._fields: string[]) {
    return this;
  }

  orderBy(_field: string, _direction?: string) {
    return this;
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
        if (filter.op === ">=") return String(val ?? "") >= String(filter.value);
        if (filter.op === "<=") return String(val ?? "") <= String(filter.value);
        if (filter.op === "in" && Array.isArray(filter.value)) {
          return filter.value.includes(val);
        }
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
};

jest.mock("../src/_db", () => ({
  db: () => fakeDb,
}));

jest.mock("../src/middleware/secure-callable-wrapper", () => ({
  secureCallable: jest.fn((_options, handler) => handler),
}));

jest.mock("../src/middleware/rate-limiter", () => ({
  checkRateLimit: jest.fn().mockResolvedValue({
    allowed: true,
    remaining: 59,
    resetAt: new Date(Date.now() + 60000),
  }),
  RATE_LIMITS: {},
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
  },
}));

import {
  computeLocationCompletenessScore,
  isLocationOpenNow,
  normalizeSurface,
} from "../src/locations/location-types-helpers";
import {
  buildLocationFieldAggregates,
  buildLocationGpsReliabilityAggregate,
  buildLocationReviewDimensionAggregates,
} from "../src/locations/location-aggregates";
import {
  extractGameDateHour,
  findDuplicateLocations,
  getLocationCheckinQrPayload,
  getLocationLocalDemand,
  haversineMeters,
  manageLocationBlackout,
  normalizeBrPhoneDigits,
  scoreLocationDuplicate,
  submitLocationCorrection,
} from "../src/locations/location-enrichment-ops";
import {
  getFieldAvailability,
  projectBlackoutToBusySlot,
} from "../src/games/field-availability";

type CallableHandler<TReq, TRes> = (req: {
  auth?: {uid: string; token?: Record<string, unknown>};
  data: TReq;
}) => Promise<TRes>;

describe("Location 20 improvements & enrichment ops", () => {
  beforeEach(() => {
    firestoreStore.clear();
    autoId = 1;
    jest.clearAllMocks();
  });

  test("computeLocationCompletenessScore scores rich vs minimal profile", () => {
    const emptyRes = computeLocationCompletenessScore(
      {name: "Quadra X", opening_time: "08:00", closing_time: "23:59"},
      []
    );
    expect(emptyRes.score).toBe(8);
    expect(emptyRes.missingKeys).toEqual(
      expect.arrayContaining(["description", "address", "geolocation", "contact", "fields"])
    );

    const richRes = computeLocationCompletenessScore(
      {
        name: "Arena Pantanal Curitibana",
        description: "Complexo completo com 4 quadras de grama sintetica.",
        address: "Rua das Flores, 100",
        city: "Curitiba",
        state: "PR",
        cep: "80000-000",
        latitude: -25.4284,
        longitude: -49.2733,
        whatsapp: "41999998888",
        opening_hours_by_day: {mon: {open: "07:00", close: "23:00"}},
        photo_url: "https://example.com/arena.jpg",
        amenities: ["parking", "shower"],
      },
      [{is_active: true, hourly_price: 180}]
    );
    expect(richRes.score).toBe(100);
    expect(richRes.missingKeys).toEqual([]);
  });

  test("isLocationOpenNow respects timezone, weekday schedule, and closed days", () => {
    const mondayMorningUtc = new Date("2026-12-07T14:00:00Z"); // 11:00 BRT (Monday)
    const sundayUtc = new Date("2026-12-06T14:00:00Z"); // 11:00 BRT (Sunday)
    const loc = {
      time_zone: "America/Sao_Paulo",
      opening_hours_by_day: {
        mon: {open: "08:00", close: "22:00", closed: false},
        sun: {open: "09:00", close: "18:00", closed: true},
      },
    };
    expect(isLocationOpenNow(loc, mondayMorningUtc)).toBe(true);
    expect(isLocationOpenNow(loc, sundayUtc)).toBe(false);
  });

  test("buildLocationFieldAggregates computes surfaces, covered flag, and min pricing", () => {
    expect(normalizeSurface("Grama Sintética Premium")).toBe("synthetic_grass");
    const agg = buildLocationFieldAggregates([
      {
        is_active: true,
        type: "SOCIETY",
        hourly_price: 200,
        surface: "Grama Sintetica",
        is_covered: false,
      },
      {
        is_active: true,
        type: "FUTSAL",
        hourly_price: 150,
        surface: "Madeira",
        is_covered: true,
        pricing_rules: [{label: "Hora feliz", hourlyPriceCents: 11000, appliesTo: "AVULSO"}],
      },
    ]);
    expect(agg.field_count).toBe(2);
    expect(agg.active_field_surfaces).toEqual(["synthetic_grass", "wood"]);
    expect(agg.has_covered_field).toBe(true);
    expect(agg.min_hourly_price_cents).toBe(150);
    expect(agg.min_pricing_rule_cents).toBe(11000);
  });

  test("buildLocationReviewDimensionAggregates and GPS reliability aggregates", () => {
    const revAgg = buildLocationReviewDimensionAggregates([
      {rating_pitch: 5, rating_lighting: 4, rating_facilities: 4, rating_service: 5},
      {rating_pitch: 4, rating_lighting: 4, rating_facilities: 5},
    ]);
    expect(revAgg.rating_pitch).toBe(4.5);
    expect(revAgg.rating_lighting).toBe(4);
    expect(revAgg.rating_facilities).toBe(4.5);
    expect(revAgg.rating_service).toBe(5);

    const gpsLow = buildLocationGpsReliabilityAggregate([
      {
        validation_signals_summary: {
          gps_checkin_count: 1,
          qr_checkin_count: 3,
          manual_presence_count: 1,
        },
      },
    ]);
    expect(gpsLow.gps_checkin_reliability).toBe(0.2);
    expect(gpsLow.recommended_checkin_method).toBe("QR");

    const gpsHigh = buildLocationGpsReliabilityAggregate([
      {
        validation_signals_summary: {
          gps_checkin_count: 9,
          qr_checkin_count: 1,
          manual_presence_count: 0,
        },
      },
    ]);
    expect(gpsHigh.gps_checkin_reliability).toBe(0.9);
    expect(gpsHigh.recommended_checkin_method).toBe("GPS");
  });

  test("getFieldAvailability includes owner blackouts alongside games", async () => {
    firestoreStore.set("locations/loc_1", {name: "Arena Centro"});
    firestoreStore.set("fields/field_1", {location_id: "loc_1", name: "Quadra 1"});
    firestoreStore.set("locations/loc_1/blackouts/blk_1", {
      field_id: "field_1",
      date: "2026-12-10",
      start_time: "14:00",
      end_time: "16:00",
      reason: "Troca de iluminacao",
    });

    const slot = projectBlackoutToBusySlot({
      field_id: "field_1",
      date: "2026-12-10",
      start_time: "14:00",
      end_time: "16:00",
      reason: "Troca de iluminacao",
    });
    expect(slot).toMatchObject({
      date: "2026-12-10",
      startMinutes: 840,
      endMinutes: 960,
      source: "BLACKOUT",
    });

    const fn = (getFieldAvailability as unknown as {
      run: CallableHandler<
        {fieldId: string; startDate: string; endDate: string},
        {slots: Array<{date: string; startMinutes: number; endMinutes: number; source?: string}>}
      >;
    }).run;
    const res = await fn({
      auth: {uid: "user_1"},
      data: {fieldId: "field_1", startDate: "2026-12-10", endDate: "2026-12-10"},
    });
    expect(res.slots).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          date: "2026-12-10",
          startMinutes: 840,
          endMinutes: 960,
          source: "BLACKOUT",
        }),
      ])
    );
  });

  test("haversineMeters and findDuplicateLocations detect nearby matching venues", async () => {
    expect(haversineMeters(-25.4284, -49.2733, -25.4284, -49.2733)).toBe(0);

    const scored = scoreLocationDuplicate(
      {
        name: "Arena Gol de Placa",
        latitude: -25.4284,
        longitude: -49.2733,
        phone: "(41) 99999-1234",
      },
      {
        id: "loc_dup",
        name: "Arena Gol de Placa Curitiba",
        latitude: -25.4285,
        longitude: -49.2734,
        phone: "41999991234",
      }
    );
    expect(scored.score).toBeGreaterThanOrEqual(0.75);
    expect(scored.reasons).toEqual(
      expect.arrayContaining(["matching_phone", "nearby_coordinates"])
    );

    firestoreStore.set("locations/loc_dup", {
      name: "Arena Gol de Placa",
      city: "Curitiba",
      state: "PR",
      latitude: -25.4284,
      longitude: -49.2733,
      phone: "41999991234",
    });

    const fn = findDuplicateLocations as unknown as CallableHandler<
      {name: string; city: string; latitude: number; longitude: number},
      {duplicates: Array<{id: string; score: number}>}
    >;
    const result = await fn({
      auth: {uid: "user_1"},
      data: {
        name: "Arena Gol de Placa",
        city: "Curitiba",
        latitude: -25.42845,
        longitude: -49.27335,
      },
    });
    expect(result.duplicates).toHaveLength(1);
    expect(result.duplicates[0].id).toBe("loc_dup");
  });

  test("submitLocationCorrection records has_checkin_evidence and rejects disallowed fieldKey", async () => {
    firestoreStore.set("locations/loc_1", {name: "Arena Teste"});
    firestoreStore.set("confirmations/conf_1", {
      user_id: "player_1",
      location_id: "loc_1",
      was_present: true,
    });

    const fn = submitLocationCorrection as unknown as CallableHandler<
      {locationId: string; fieldKey: string; suggestedValue: string; notes?: string},
      {reportId: string; hasCheckinEvidence: boolean; status: string}
    >;

    const res = await fn({
      auth: {uid: "player_1"},
      data: {
        locationId: "loc_1",
        fieldKey: "whatsapp",
        suggestedValue: "41988887777",
        notes: "Placa nova na recepcao",
      },
    });

    expect(res.hasCheckinEvidence).toBe(true);
    expect(res.status).toBe("PENDING");
    expect(firestoreStore.get(`locations/loc_1/correction_reports/${res.reportId}`)).toMatchObject({
      field_key: "whatsapp",
      has_checkin_evidence: true,
    });

    await expect(
      fn({
        auth: {uid: "player_1"},
        data: {locationId: "loc_1", fieldKey: "owner_id", suggestedValue: "hacker"},
      })
    ).rejects.toThrow();
  });

  test("manageLocationBlackout creates and deletes blackouts only for owner/manager/admin", async () => {
    firestoreStore.set("locations/loc_1", {name: "Arena Owner", owner_id: "owner_1"});
    firestoreStore.set("fields/field_1", {location_id: "loc_1", name: "Quadra 1"});

    const fn = manageLocationBlackout as unknown as CallableHandler<
      Record<string, unknown>,
      Record<string, unknown>
    >;

    await expect(
      fn({
        auth: {uid: "stranger_1"},
        data: {
          action: "CREATE",
          locationId: "loc_1",
          fieldId: "field_1",
          date: "2026-12-20",
          startTime: "10:00",
          endTime: "12:00",
        },
      })
    ).rejects.toThrow();

    const created = await fn({
      auth: {uid: "owner_1"},
      data: {
        action: "CREATE",
        locationId: "loc_1",
        fieldId: "field_1",
        date: "2026-12-20",
        startTime: "10:00",
        endTime: "12:00",
        reason: "Feriado",
      },
    });
    expect(created.created).toBe(true);
    const blackoutId = String(created.blackoutId);
    expect(firestoreStore.has(`locations/loc_1/blackouts/${blackoutId}`)).toBe(true);

    const deleted = await fn({
      auth: {uid: "owner_1"},
      data: {action: "DELETE", locationId: "loc_1", blackoutId},
    });
    expect(deleted.deleted).toBe(true);
    expect(firestoreStore.has(`locations/loc_1/blackouts/${blackoutId}`)).toBe(false);
  });

  test("getLocationLocalDemand and getLocationCheckinQrPayload return owner insights & QR", async () => {
    const todayIso = new Date().toISOString().slice(0, 10);
    firestoreStore.set("locations/loc_1", {
      name: "Arena Pro",
      city: "Curitiba",
      owner_id: "owner_1",
    });
    firestoreStore.set("locations/loc_2", {
      name: "Arena Vizinha",
      city: "Curitiba",
      owner_id: "owner_2",
    });
    firestoreStore.set("games/g1", {
      location_id: "loc_1",
      date: todayIso,
      time: "19:00",
      group_id: "grp_a",
    });
    firestoreStore.set("games/g2", {
      location_id: "loc_2",
      date: todayIso,
      time: "19:30",
      group_id: "grp_a",
    });
    firestoreStore.set("games/g3", {
      location_id: "loc_2",
      date: todayIso,
      time: "21:00",
      group_id: "grp_b",
    });

    const demandFn = getLocationLocalDemand as unknown as CallableHandler<
      {locationId: string},
      {
        gamesAtLocation: number;
        totalGamesInCity: number;
        repeatGroupsRate: number;
        peakHours: Record<string, number>;
      }
    >;
    const demand = await demandFn({
      auth: {uid: "owner_1"},
      data: {locationId: "loc_1"},
    });
    expect(demand.gamesAtLocation).toBe(1);
    expect(demand.totalGamesInCity).toBe(3);
    expect(demand.repeatGroupsRate).toBe(0.5);
    expect(demand.peakHours["19:00"]).toBe(2);

    const qrFn = getLocationCheckinQrPayload as unknown as CallableHandler<
      {locationId: string},
      {qrPayload: string; webUrl: string; locationName: string}
    >;
    const qr = await qrFn({
      auth: {uid: "owner_1"},
      data: {locationId: "loc_1"},
    });
    expect(qr.locationName).toBe("Arena Pro");
    expect(qr.qrPayload).toBe("futeba://checkin?locationId=loc_1");
    expect(qr.webUrl).toContain("/locations/loc_1?action=checkin");
  });

  test("FieldValue sentinel smoke", () => {
    expect(FieldValue.serverTimestamp()).toBeDefined();
  });

  test("normalizeBrPhoneDigits strips +55 and trunk 0 cleanly", () => {
    expect(normalizeBrPhoneDigits("+55 (41) 99999-1234")).toBe("41999991234");
    expect(normalizeBrPhoneDigits("041 99999-1234")).toBe("41999991234");
    expect(normalizeBrPhoneDigits("41999991234")).toBe("41999991234");
  });

  test("extractGameDateHour converts Firestore Timestamp using venue timezone", () => {
    // 2026-12-12T22:30:00Z is 19:30 in America/Sao_Paulo (-03:00)
    const ts = Timestamp.fromDate(new Date("2026-12-12T22:30:00Z"));
    const parsed = extractGameDateHour({dateTime: ts}, "America/Sao_Paulo");
    expect(parsed).toEqual({dateIso: "2026-12-12", hour: 19});
  });

  test("getLocationLocalDemand excludes cancelled and soft-deleted games", async () => {
    const todayIso = new Date().toISOString().slice(0, 10);
    firestoreStore.set("locations/loc_1", {
      name: "Arena Pro",
      city: "Curitiba",
      owner_id: "owner_1",
    });
    firestoreStore.set("games/g_active", {
      location_id: "loc_1",
      date: todayIso,
      time: "20:00",
      status: "CONFIRMED",
    });
    firestoreStore.set("games/g_cancelled", {
      location_id: "loc_1",
      date: todayIso,
      time: "20:00",
      status: "CANCELLED",
    });
    firestoreStore.set("games/g_deleted", {
      location_id: "loc_1",
      date: todayIso,
      time: "20:00",
      status: "FINISHED",
      deleted_at: todayIso,
    });

    const demandFn = getLocationLocalDemand as unknown as CallableHandler<
      {locationId: string},
      {gamesAtLocation: number; totalGamesInCity: number}
    >;
    const res = await demandFn({
      auth: {uid: "owner_1"},
      data: {locationId: "loc_1"},
    });
    expect(res.gamesAtLocation).toBe(1);
    expect(res.totalGamesInCity).toBe(1);
  });

  test("buildLocationGpsReliabilityAggregate ignora contagens NaN ou negativas", () => {
    const agg = buildLocationGpsReliabilityAggregate([
      {
        validation_signals_summary: {
          gps_checkin_count: Number.NaN,
          qr_checkin_count: "invalid",
          manual_presence_count: -5,
        },
      },
      {
        validation_signals_summary: {
          gps_checkin_count: 3,
          qr_checkin_count: 1,
          manual_presence_count: 0,
        },
      },
    ]);

    expect(agg.gps_checkin_reliability).toBe(0.75);
    expect(agg.recommended_checkin_method).toBe("GPS");
  });
});

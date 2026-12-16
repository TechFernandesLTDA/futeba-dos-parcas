import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {HttpsError} from "firebase-functions/v2/https";
import {db} from "../_db";
import {ERROR_MSGS} from "../error-messages";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {isRecord, requireSafeDocId} from "../validation/guards";
import {
  chunkArray,
  getExistingLocation,
  optionalTrimmed,
  requireNonEmptyString,
} from "./location-types-helpers";

const DUPLICATE_RADIUS_METERS_DEFAULT = 250;
const EARTH_RADIUS_METERS = 6371000;
const DAY_MS = 86400000;

const ALLOWED_CORRECTION_FIELDS = new Set([
  "name",
  "address",
  "neighborhood",
  "district",
  "city",
  "state",
  "cep",
  "phone",
  "whatsapp",
  "website",
  "instagram",
  "opening_time",
  "closing_time",
  "opening_hours_by_day",
  "rain_policy",
  "allowed_footwear",
  "ball_provided",
  "bibs_provided",
  "is_active",
  "amenities",
  "description",
]);

export interface DuplicateCandidateResult {
  id: string;
  name: string;
  city: string;
  state: string;
  distanceMeters: number | null;
  score: number;
  reasons: string[];
}

/**
 * Checks whether caller is admin, location owner, or listed location manager.
 *
 * @param {object} request Authenticated callable request.
 * @param {FirebaseFirestore.DocumentData} locData Location document data.
 * @param {string} actionLabel Contextual label for permission denied error.
 */
function assertLocationOperator(
  request: {auth?: {uid: string; token?: Record<string, unknown>}},
  locData: FirebaseFirestore.DocumentData,
  actionLabel: string
): void {
  const uid = request.auth?.uid;
  const isAdmin = request.auth?.token?.role === "ADMIN";
  const managers = Array.isArray(locData.managers) ? locData.managers : [];
  if (!uid || (!isAdmin && locData.owner_id !== uid && !managers.includes(uid))) {
    throw new HttpsError(
      "permission-denied",
      `Only the location owner, manager, or admin can ${actionLabel}`
    );
  }
}

/**
 * Normalizes text for accent-insensitive location name comparison.
 *
 * @param {unknown} value Raw value.
 * @return {string} Normalized lowercase ASCII string.
 */
export function normalizeLocationCompareText(value: unknown): string {
  if (typeof value !== "string") return "";
  return value
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

/**
 * Extracts ASCII digits from phone/whatsapp/cep strings.
 *
 * @param {unknown} value Raw input string.
 * @return {string} Digits only.
 */
export function digitsOnly(value: unknown): string {
  if (typeof value !== "string") return "";
  return value.replace(/\D/g, "");
}

/**
 * Normalizes Brazilian phone digits by stripping +55 country code and trunk 0.
 *
 * @param {unknown} value Raw phone string.
 * @return {string} Canonical national digits (10-11 digits when BR).
 */
export function normalizeBrPhoneDigits(value: unknown): string {
  let digits = digitsOnly(value);
  if (digits.startsWith("55") && digits.length >= 12) {
    digits = digits.slice(2);
  }
  if (digits.startsWith("0") && (digits.length === 11 || digits.length === 12)) {
    digits = digits.slice(1);
  }
  return digits;
}

/**
 * Computes Haversine great-circle distance in meters between two coordinates.
 *
 * @param {number} lat1 Origin latitude.
 * @param {number} lng1 Origin longitude.
 * @param {number} lat2 Target latitude.
 * @param {number} lng2 Target longitude.
 * @return {number} Rounded distance in meters.
 */
export function haversineMeters(
  lat1: number,
  lng1: number,
  lat2: number,
  lng2: number
): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) *
      Math.cos(toRad(lat2)) *
      Math.sin(dLng / 2) *
      Math.sin(dLng / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return Math.round(EARTH_RADIUS_METERS * c);
}

/**
 * Scores similarity between a new candidate location and an existing location doc.
 *
 * @param {object} candidate Candidate attributes.
 * @param {object} existing Existing location record with id.
 * @param {number} radiusMeters Proximity threshold in meters.
 * @return {DuplicateCandidateResult} Weighted duplicate score (0..1) and reasons.
 */
export function scoreLocationDuplicate(
  candidate: {
    name?: unknown;
    latitude?: unknown;
    longitude?: unknown;
    phone?: unknown;
    placeId?: unknown;
  },
  existing: {id: string} & FirebaseFirestore.DocumentData,
  radiusMeters: number = DUPLICATE_RADIUS_METERS_DEFAULT
): DuplicateCandidateResult {
  const reasons: string[] = [];
  let score = 0;

  const candPlaceId = optionalTrimmed(candidate.placeId, 160);
  const existingPlaceId = optionalTrimmed(existing.place_id ?? existing.placeId, 160);
  if (candPlaceId && existingPlaceId && candPlaceId === existingPlaceId) {
    score = 1;
    reasons.push("exact_place_id");
  }

  const candPhone = normalizeBrPhoneDigits(candidate.phone);
  const existingPhone =
    normalizeBrPhoneDigits(existing.phone) ||
    normalizeBrPhoneDigits(existing.whatsapp);
  if (candPhone.length >= 8 && existingPhone.length >= 8) {
    const tail = Math.min(8, candPhone.length, existingPhone.length);
    if (candPhone.slice(-tail) === existingPhone.slice(-tail)) {
      score += 0.45;
      reasons.push("matching_phone");
    }
  }

  const candName = normalizeLocationCompareText(candidate.name);
  const existingName = normalizeLocationCompareText(existing.name);
  if (candName && existingName) {
    if (candName === existingName) {
      score += 0.45;
      reasons.push("exact_name");
    } else {
      const candTokens = new Set(candName.split(" ").filter((t) => t.length > 2));
      const existingTokens = new Set(existingName.split(" ").filter((t) => t.length > 2));
      if (candTokens.size > 0 && existingTokens.size > 0) {
        let overlap = 0;
        for (const token of candTokens) {
          if (existingTokens.has(token)) overlap++;
        }
        const jaccard = overlap / (candTokens.size + existingTokens.size - overlap);
        if (jaccard >= 0.5) {
          score += Number((0.4 * jaccard).toFixed(2));
          reasons.push("similar_name");
        }
      }
    }
  }

  let distanceMeters: number | null = null;
  if (
    typeof candidate.latitude === "number" &&
    Number.isFinite(candidate.latitude) &&
    typeof candidate.longitude === "number" &&
    Number.isFinite(candidate.longitude) &&
    typeof existing.latitude === "number" &&
    Number.isFinite(existing.latitude) &&
    typeof existing.longitude === "number" &&
    Number.isFinite(existing.longitude)
  ) {
    distanceMeters = haversineMeters(
      candidate.latitude,
      candidate.longitude,
      existing.latitude,
      existing.longitude
    );
    if (distanceMeters <= radiusMeters) {
      score += distanceMeters <= 80 ? 0.45 : 0.3;
      reasons.push("nearby_coordinates");
    }
  }

  return {
    id: existing.id,
    name: typeof existing.name === "string" ? existing.name : existing.id,
    city: typeof existing.city === "string" ? existing.city : "",
    state: typeof existing.state === "string" ? existing.state : "",
    distanceMeters,
    score: Math.min(1, Number(score.toFixed(2))),
    reasons,
  };
}

export const findDuplicateLocations = secureCallable<{
  name: string;
  city?: string;
  latitude?: number;
  longitude?: number;
  phone?: string;
  placeId?: string;
  radiusMeters?: number;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "findDupLoc"},
    enableAuditLog: false,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }
    const name = requireNonEmptyString(request.data.name, "name");
    const city = optionalTrimmed(request.data.city, 120);
    const placeId = optionalTrimmed(request.data.placeId, 160);
    const rawRadius = request.data.radiusMeters;
    const radiusMeters =
      typeof rawRadius === "number" && Number.isFinite(rawRadius) ?
        Math.min(Math.max(Math.round(rawRadius), 50), 2000) :
        DUPLICATE_RADIUS_METERS_DEFAULT;

    const docsById = new Map<string, FirebaseFirestore.DocumentData>();
    const baseQuery = city ?
      db().collection("locations").where("city", "==", city).limit(200) :
      db().collection("locations").limit(200);
    const [byPlaceId, snap] = await Promise.all([
      placeId ?
        db()
          .collection("locations")
          .where("place_id", "==", placeId)
          .limit(5)
          .get() :
        Promise.resolve(null),
      baseQuery.get(),
    ]);
    byPlaceId?.docs.forEach((doc) => docsById.set(doc.id, doc.data()));
    snap.docs.forEach((doc) => {
      if (!docsById.has(doc.id)) {
        docsById.set(doc.id, doc.data());
      }
    });

    const matches: DuplicateCandidateResult[] = [];
    for (const [id, data] of docsById.entries()) {
      const scored = scoreLocationDuplicate(
        {
          name,
          latitude: request.data.latitude,
          longitude: request.data.longitude,
          phone: request.data.phone,
          placeId,
        },
        {id, ...data},
        radiusMeters
      );
      if (scored.score >= 0.45) {
        matches.push(scored);
      }
    }

    matches.sort((a, b) => b.score - a.score);
    return {duplicates: matches.slice(0, 5)};
  }
);

export const submitLocationCorrection = secureCallable<{
  locationId: string;
  fieldKey: string;
  suggestedValue: string;
  notes?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 15, windowMs: 60000, keyPrefix: "locCorrection"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "submitLocationCorrection",
      locationId: req.data?.locationId,
      fieldKey: req.data?.fieldKey,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const fieldKey = requireNonEmptyString(request.data.fieldKey, "fieldKey");
    if (!ALLOWED_CORRECTION_FIELDS.has(fieldKey)) {
      throw new HttpsError("invalid-argument", `fieldKey '${fieldKey}' não permitido.`);
    }
    const suggestedValue = requireNonEmptyString(
      request.data.suggestedValue,
      "suggestedValue"
    ).slice(0, 500);
    const notes = optionalTrimmed(request.data.notes, 500);

    // Verifica existencia do local e evidencia de check-in em paralelo.
    const [{locRef}, confirmationsSnap] = await Promise.all([
      getExistingLocation(locationId),
      db()
        .collection("confirmations")
        .where("user_id", "==", request.auth.uid)
        .where("location_id", "==", locationId)
        .limit(5)
        .get(),
    ]);
    const hasCheckinEvidence = confirmationsSnap.docs.some((doc) => {
      const data = doc.data();
      return data.was_present === true || data.checked_in === true || data.checkedIn === true;
    });

    const reportRef = locRef
      .collection("correction_reports")
      .doc();

    await reportRef.set({
      location_id: locationId,
      reporter_user_id: request.auth.uid,
      field_key: fieldKey,
      suggested_value: suggestedValue,
      notes,
      has_checkin_evidence: hasCheckinEvidence,
      confirm_weight: 0,
      reject_weight: 0,
      confirm_count: 0,
      reject_count: 0,
      voters: {},
      status: "PENDING",
      created_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    });

    await locRef.update({
      pending_corrections_count: FieldValue.increment(1),
      updated_at: FieldValue.serverTimestamp(),
    });

    return {
      reportId: reportRef.id,
      locationId,
      hasCheckinEvidence,
      status: "PENDING",
    };
  }
);

export const manageLocationBlackout = secureCallable<{
  action: "CREATE" | "DELETE";
  locationId: string;
  blackoutId?: string;
  fieldId?: string;
  date?: string;
  startTime?: string;
  endTime?: string;
  reason?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "locBlackout"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "manageLocationBlackout",
      action: req.data?.action,
      locationId: req.data?.locationId,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const action = requireNonEmptyString(request.data.action, "action").toUpperCase();
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const {locRef, locData} = await getExistingLocation(locationId);
    assertLocationOperator(request, locData, "manage blackouts");

    const blackoutsCol = locRef.collection("blackouts");

    if (action === "DELETE") {
      const blackoutId = requireSafeDocId(request.data.blackoutId, "blackoutId");
      const docRef = blackoutsCol.doc(blackoutId);
      const snap = await docRef.get();
      if (!snap.exists) {
        throw new HttpsError("not-found", "Bloqueio não encontrado.");
      }
      await docRef.delete();
      return {deleted: true, blackoutId};
    }

    if (action !== "CREATE") {
      throw new HttpsError("invalid-argument", "action must be CREATE or DELETE");
    }

    const fieldId = requireSafeDocId(request.data.fieldId, "fieldId");
    const fieldDoc = await db().collection("fields").doc(fieldId).get();
    if (!fieldDoc.exists) {
      throw new HttpsError("not-found", "Quadra informada não encontrada.");
    }
    const fieldLocId = fieldDoc.data()?.location_id ?? fieldDoc.data()?.locationId;
    if (fieldLocId !== locationId) {
      throw new HttpsError("invalid-argument", "Quadra não pertence a este local.");
    }

    const date = requireNonEmptyString(request.data.date, "date");
    const startTime = requireNonEmptyString(request.data.startTime, "startTime");
    const endTime = requireNonEmptyString(request.data.endTime, "endTime");
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
      throw new HttpsError("invalid-argument", "date must use YYYY-MM-DD");
    }
    if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(startTime) ||
        !/^([01]\d|2[0-3]):[0-5]\d$/.test(endTime)) {
      throw new HttpsError("invalid-argument", "startTime/endTime must use HH:mm");
    }
    if (startTime >= endTime) {
      throw new HttpsError("invalid-argument", "startTime must be before endTime");
    }

    const reason = optionalTrimmed(request.data.reason, 200) || "Manutenção / Bloqueio manual";
    const blackoutRef = blackoutsCol.doc();
    await blackoutRef.set({
      location_id: locationId,
      field_id: fieldId,
      date,
      start_time: startTime,
      end_time: endTime,
      reason,
      created_by: request.auth.uid,
      created_at: FieldValue.serverTimestamp(),
    });

    return {
      created: true,
      blackoutId: blackoutRef.id,
      locationId,
      fieldId,
      date,
      startTime,
      endTime,
    };
  }
);

const demandFormatters = new Map<string, Intl.DateTimeFormat>();

/**
 * Returns a cached Intl.DateTimeFormat for local YYYY-MM-DD and 24h hour extraction.
 *
 * @param {string} timeZone IANA timezone string.
 * @return {Intl.DateTimeFormat} Cached formatter.
 */
function getDemandFormatter(timeZone: string): Intl.DateTimeFormat {
  const cached = demandFormatters.get(timeZone);
  if (cached) return cached;
  let fmt: Intl.DateTimeFormat;
  try {
    fmt = new Intl.DateTimeFormat("en-CA", {
      timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      hourCycle: "h23",
    });
  } catch {
    fmt = new Intl.DateTimeFormat("en-CA", {
      timeZone: "America/Sao_Paulo",
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      hourCycle: "h23",
    });
  }
  demandFormatters.set(timeZone, fmt);
  return fmt;
}

/**
 * Extracts YYYY-MM-DD date and hour (0..23) from a Firestore game document
 * using the venue's civil timezone when falling back to a Timestamp.
 *
 * @param {FirebaseFirestore.DocumentData} game Game document data.
 * @param {string} timeZone Venue IANA timezone.
 * @return {object | null} Normalized date and hour if parseable.
 */
export function extractGameDateHour(
  game: FirebaseFirestore.DocumentData,
  timeZone: string = "America/Sao_Paulo"
): {dateIso: string; hour: number} | null {
  if (typeof game.date === "string" && /^\d{4}-\d{2}-\d{2}$/.test(game.date)) {
    const timeStr = typeof game.time === "string" ? game.time.trim() : "19:00";
    const hourMatch = /^([01]?\d|2[0-3]):/.exec(timeStr);
    const hour = hourMatch ? Number(hourMatch[1]) : 19;
    return {dateIso: game.date, hour};
  }
  if (game.dateTime instanceof Timestamp) {
    const dt = game.dateTime.toDate();
    const parts = getDemandFormatter(timeZone).formatToParts(dt);
    const year = parts.find((p) => p.type === "year")?.value;
    const month = parts.find((p) => p.type === "month")?.value;
    const day = parts.find((p) => p.type === "day")?.value;
    const hour = Number(parts.find((p) => p.type === "hour")?.value ?? 0) % 24;
    if (year && month && day) {
      return {dateIso: `${year}-${month}-${day}`, hour};
    }
    return {
      dateIso: dt.toISOString().slice(0, 10),
      hour: dt.getUTCHours(),
    };
  }
  return null;
}

export const getLocationLocalDemand = secureCallable<{
  locationId: string;
  windowDays?: number;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 20, windowMs: 60000, keyPrefix: "locDemand"},
    enableAuditLog: false,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const rawWindow = request.data.windowDays;
    const windowDays =
      typeof rawWindow === "number" && Number.isFinite(rawWindow) ?
        Math.min(Math.max(Math.round(rawWindow), 7), 90) :
        30;

    const {locData} = await getExistingLocation(locationId);
    assertLocationOperator(request, locData, "view local demand analytics");

    const city = typeof locData.city === "string" ? locData.city.trim() : "";
    const timeZone =
      typeof locData.time_zone === "string" && locData.time_zone.trim() ?
        locData.time_zone.trim() :
        "America/Sao_Paulo";
    const cutoffIso = new Date(Date.now() - windowDays * DAY_MS).toISOString().slice(0, 10);

    const peerLocationIds = new Set<string>([locationId]);
    if (city) {
      const cityLocsSnap = await db()
        .collection("locations")
        .where("city", "==", city)
        .limit(40)
        .get();
      cityLocsSnap.docs.forEach((doc) => peerLocationIds.add(doc.id));
    }

    const peakHours: Record<string, number> = {};
    const groupCounts = new Map<string, number>();
    let totalGamesInCity = 0;
    let gamesAtLocation = 0;

    const chunkSnapshots = await Promise.all(
      chunkArray(Array.from(peerLocationIds), 10).map((chunk) =>
        db()
          .collection("games")
          .where("location_id", "in", chunk)
          .select(
            "location_id",
            "locationId",
            "date",
            "time",
            "dateTime",
            "group_id",
            "status",
            "deleted_at",
            "deletedAt"
          )
          .limit(200)
          .get()
      )
    );

    for (const gamesSnap of chunkSnapshots) {
      for (const doc of gamesSnap.docs) {
        const game = doc.data();
        if (game.deleted_at || game.deletedAt || game.status === "CANCELLED") {
          continue;
        }
        const parsed = extractGameDateHour(game, timeZone);
        if (!parsed || parsed.dateIso < cutoffIso) continue;

        totalGamesInCity++;
        if ((game.location_id ?? game.locationId) === locationId) {
          gamesAtLocation++;
        }
        const hourKey = `${String(parsed.hour).padStart(2, "0")}:00`;
        peakHours[hourKey] = (peakHours[hourKey] || 0) + 1;

        const groupId = typeof game.group_id === "string" ? game.group_id.trim() : "";
        if (groupId) {
          groupCounts.set(groupId, (groupCounts.get(groupId) || 0) + 1);
        }
      }
    }

    let repeatGroupsCount = 0;
    for (const count of groupCounts.values()) {
      if (count >= 2) repeatGroupsCount++;
    }
    const repeatGroupsRate =
      groupCounts.size > 0 ?
        Number((repeatGroupsCount / groupCounts.size).toFixed(2)) :
        0;

    return {
      locationId,
      city,
      windowDays,
      gamesAtLocation,
      totalGamesInCity,
      distinctGroupsCount: groupCounts.size,
      repeatGroupsCount,
      repeatGroupsRate,
      peakHours,
    };
  }
);

export const getLocationCheckinQrPayload = secureCallable<{
  locationId: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "locQr"},
    enableAuditLog: false,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const {locData} = await getExistingLocation(locationId);
    assertLocationOperator(request, locData, "generate location check-in QR");

    const locationName = typeof locData.name === "string" && locData.name.trim() ?
      locData.name.trim() :
      locationId;

    return {
      locationId,
      locationName,
      qrPayload: `futeba://checkin?locationId=${encodeURIComponent(locationId)}`,
      webUrl: `https://futebadosparcas.com.br/locations/${encodeURIComponent(locationId)}?action=checkin`,
      generatedAtIso: new Date().toISOString(),
    };
  }
);

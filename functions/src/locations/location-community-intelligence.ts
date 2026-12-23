import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {HttpsError} from "firebase-functions/v2/https";
import {db} from "../_db";
import {ERROR_MSGS} from "../error-messages";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {isValidCnpj, maskCnpj} from "../validation/cnpj";
import {isRecord, requireSafeDocId} from "../validation/guards";
import {isValidPhoneBR} from "../validation/phone-br";
import {CONTRIBUTOR_XP_ACTIONS} from "../constants";
import {safeAwardContributorXp} from "../xp/contributor-xp";
import {
  haversineMeters,
  normalizeBrPhoneDigits,
  normalizeLocationCompareText,
} from "./location-enrichment-ops";
import {
  boundedInteger,
  computeLocationCompletenessScore,
  getExistingLocation,
  getLocationFields,
  optionalTrimmed,
  requireEnum,
  requireNonEmptyString,
} from "./location-types-helpers";

const DAY_MS = 86400000;
const MAX_DUPLICATE_SCAN_DOCS = 200;
const MAX_DUPLICATE_CANDIDATES = 5;
const DUPLICATE_RADIUS_METERS = 300;
const DUPLICATE_NEARBY_RADIUS_METERS = 120;
const DUPLICATE_NAME_SIMILARITY_SAME_CITY = 0.72;
const DUPLICATE_NAME_SIMILARITY_RADIUS = 0.5;
const DUPLICATE_NAME_SIMILARITY_NEARBY = 0.35;

const MIN_HOURLY_PRICE = 20;
const MAX_HOURLY_PRICE = 5000;
const MIN_PER_PLAYER_PRICE = 5;
const MAX_PER_PLAYER_PRICE = 500;
const MIN_PLAYERS_ESTIMATE = 4;
const MAX_PLAYERS_ESTIMATE = 30;
const PRICE_DECAY_HALF_LIFE_DAYS = 90;
const MAX_PRICE_REPORTS_FOR_AGGREGATION = 100;
const MAX_CROSS_VALIDATIONS_FOR_SCORING = 120;

const CROSS_VALIDATION_CONSENSUS_WEIGHT = 4.0;
const PROMOTION_MIN_VALIDATIONS = 3;
const PROMOTION_MIN_DISTINCT_VALIDATORS = 2;
const PROMOTION_MIN_CONFIRMED_ATTRIBUTES = 2;
const PROMOTION_MIN_INTELLIGENCE_SCORE = 40;

const POINTS_CREATE_VENUE = 25;
const POINTS_PRICE_REPORT = 10;
const POINTS_CROSS_VALIDATION = 8;
const POINTS_CHECKIN_BONUS = 5;
const POINTS_VALIDATION_CHECKIN_BONUS = 4;
const POINTS_CONSENSUS_BONUS = 5;

export const SUPPORT_EMAIL = "contato@techfernandes.com.br";
export const PRICE_REPORTS_SUBCOLLECTION = "price_reports";
export const CROSS_VALIDATIONS_SUBCOLLECTION = "cross_validations";
export const CONTRIBUTOR_STATS_COLLECTION = "venue_contributor_stats";
export const OWNERSHIP_CLAIMS_COLLECTION = "location_ownership_claims";
export const ADMIN_NOTIFICATIONS_COLLECTION = "admin_notifications";

export const COMMUNITY_VENUE_STATUSES = [
  "COMMUNITY_DRAFT",
  "COMMUNITY_VERIFIED",
  "OFFICIAL",
] as const;

export const VENUE_MODALITIES = [
  "SOCIETY",
  "FUTSAL",
  "CAMPO",
  "AREIA",
  "OUTROS",
] as const;

export const PRICE_TIME_SLOTS = [
  "WEEKDAY_DAY",
  "WEEKDAY_NIGHT",
  "WEEKEND",
] as const;

export const CONTRIBUTOR_TIERS = [
  "OLHEIRO",
  "BOLEIRO_VERIFICADO",
  "CURADOR",
  "EMBAIXADOR",
] as const;

export const CROSS_VALIDATION_ATTRIBUTES = [
  "price",
  "surface",
  "lighting",
  "cover",
  "parking",
  "showers",
  "hours",
  "whatsapp",
  "operational_status",
] as const;

export const OWNERSHIP_CLAIM_ROLES = [
  "OWNER",
  "MANAGER",
  "PARTNER",
  "AUTHORIZED_REPRESENTATIVE",
] as const;

export const OWNERSHIP_CLAIM_STATUSES = [
  "PENDING_REVIEW",
  "CONTACTED",
  "APPROVED",
  "REJECTED",
] as const;

export const OPERATIONAL_STATUS_VALUES = [
  "ACTIVE",
  "TEMPORARILY_CLOSED",
  "PERMANENTLY_CLOSED",
] as const;

export type CommunityVenueStatus = (typeof COMMUNITY_VENUE_STATUSES)[number];
export type VenueModality = (typeof VENUE_MODALITIES)[number];
export type PriceTimeSlot = (typeof PRICE_TIME_SLOTS)[number];
export type ContributorTier = (typeof CONTRIBUTOR_TIERS)[number];
export type CrossValidationAttribute = (typeof CROSS_VALIDATION_ATTRIBUTES)[number];
export type OwnershipClaimRole = (typeof OWNERSHIP_CLAIM_ROLES)[number];
export type OwnershipClaimStatus = (typeof OWNERSHIP_CLAIM_STATUSES)[number];
export type ConfidenceLevel = "LOW" | "MEDIUM" | "HIGH";
export type CrossValidationVote = "CONFIRM" | "REJECT";
export type ConsensusStatus = "PENDING" | "AUTO_APPROVED" | "REJECTED";

const DEFAULT_PLAYERS_BY_MODALITY: Record<VenueModality, number> = {
  SOCIETY: 14,
  FUTSAL: 10,
  CAMPO: 22,
  AREIA: 8,
  OUTROS: 12,
};

const VALID_GAME_SIGNAL_STATUSES = new Set([
  "SCHEDULED",
  "CONFIRMED",
  "LIVE",
  "FINISHED",
]);

const ATTRIBUTE_TO_LOCATION_FIELD: Partial<Record<CrossValidationAttribute, string>> = {
  price: "community_reference_price",
  surface: "surface_type",
  lighting: "has_lighting",
  cover: "is_covered",
  parking: "has_parking",
  showers: "has_showers",
  hours: "opening_hours_summary",
  whatsapp: "whatsapp",
  operational_status: "operational_status",
};

const ROLE_LABELS_PT_BR: Record<OwnershipClaimRole, string> = {
  OWNER: "Proprietário(a)",
  MANAGER: "Gerente",
  PARTNER: "Sócio(a)",
  AUTHORIZED_REPRESENTATIVE: "Representante autorizado(a)",
};

export interface DuplicateCandidate {
  locationId: string;
  name: string;
  city: string;
  state: string;
  address?: string;
  distanceMeters?: number;
  nameSimilarity: number;
  reason: string;
}

export interface PriceReportSample {
  id?: string;
  userId: string;
  modality: VenueModality;
  timeSlot: PriceTimeSlot;
  hourlyPrice: number;
  perPlayerPrice: number | null;
  hasCheckinEvidence: boolean;
  contributorTrustScore: number;
  reportedAt: Date;
}

export interface TimeSlotPricingSummary {
  median_hourly: number;
  min_hourly: number;
  max_hourly: number;
  median_per_player: number | null;
  sample_count: number;
}

export interface ModalityPricingSummary {
  median_hourly: number;
  min_hourly: number;
  max_hourly: number;
  median_per_player: number | null;
  sample_count: number;
  by_time_slot: Partial<Record<PriceTimeSlot, TimeSlotPricingSummary>>;
}

export interface CommunityPricingAggregate {
  median_hourly: number;
  min_hourly: number;
  max_hourly: number;
  median_per_player: number | null;
  confidence_score: number;
  confidence_level: ConfidenceLevel;
  sample_count: number;
  outlier_count: number;
  by_modality: Partial<Record<VenueModality, ModalityPricingSummary>>;
  updated_at: string;
}

export interface ContributorStatsRecord {
  uid: string;
  display_name: string | null;
  photo_url: string | null;
  trust_score: number;
  tier: ContributorTier;
  points: number;
  accuracy_rate: number;
  venues_created: number;
  prices_reported: number;
  validations_count: number;
  accurate_validations: number;
  rejected_validations: number;
  checkin_backed_count: number;
}

export interface TractionSnapshot {
  gamesCount: number;
  reviewsCount: number;
  contributorsCount: number;
  intelligenceScore: number;
}

/**
 * Clamps a numeric value to [min, max].
 *
 * @param {number} value Raw value.
 * @param {number} min Minimum bound.
 * @param {number} max Maximum bound.
 * @return {number} Clamped value.
 */
function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

/**
 * Rounds a number to 2 decimal places.
 *
 * @param {number} value Raw number.
 * @return {number} Rounded number.
 */
function round2(value: number): number {
  return Math.round(value * 100) / 100;
}

/**
 * Converts a Firestore Timestamp or Date-like value into a valid Date or null.
 *
 * @param {unknown} raw Raw timestamp/date.
 * @return {Date | null} Parsed Date or null.
 */
function toDateOrNull(raw: unknown): Date | null {
  if (!raw) return null;
  if (raw instanceof Date) return Number.isNaN(raw.getTime()) ? null : raw;
  if (raw instanceof Timestamp) return raw.toDate();
  if (
    typeof raw === "object" &&
    "toDate" in raw &&
    typeof (raw as {toDate?: unknown}).toDate === "function"
  ) {
    const parsed = (raw as {toDate: () => Date}).toDate();
    return parsed instanceof Date && !Number.isNaN(parsed.getTime()) ? parsed : null;
  }
  if (typeof raw === "string") {
    const parsed = new Date(raw);
    return Number.isNaN(parsed.getTime()) ? null : parsed;
  }
  return null;
}

/**
 * Parses a finite optional number within bounds, throwing HttpsError when invalid.
 *
 * @param {unknown} value Raw input value.
 * @param {string} field Field name for error messages.
 * @param {number} min Minimum allowed value.
 * @param {number} max Maximum allowed value.
 * @return {number | null} Parsed number or null when absent.
 */
function parseOptionalBoundedNumber(
  value: unknown,
  field: string,
  min: number,
  max: number
): number | null {
  if (value === undefined || value === null || value === "") return null;
  if (typeof value !== "number" || !Number.isFinite(value)) {
    throw new HttpsError("invalid-argument", `${field} deve ser um número válido.`);
  }
  if (value < min || value > max) {
    throw new HttpsError(
      "invalid-argument",
      `${field} deve estar entre ${min} e ${max}.`
    );
  }
  return round2(value);
}

/**
 * Parses an optional latitude/longitude pair strictly.
 *
 * @param {unknown} rawLat Raw latitude.
 * @param {unknown} rawLng Raw longitude.
 * @return {object} Validated lat/lng pair (both null if omitted).
 */
function parseOptionalLatLng(
  rawLat: unknown,
  rawLng: unknown
): {latitude: number | null; longitude: number | null} {
  const hasLat = rawLat !== undefined && rawLat !== null && rawLat !== "";
  const hasLng = rawLng !== undefined && rawLng !== null && rawLng !== "";
  if (!hasLat && !hasLng) {
    return {latitude: null, longitude: null};
  }
  if (hasLat !== hasLng) {
    throw new HttpsError(
      "invalid-argument",
      "Informe latitude e longitude juntas."
    );
  }
  if (
    typeof rawLat !== "number" || !Number.isFinite(rawLat) ||
    typeof rawLng !== "number" || !Number.isFinite(rawLng)
  ) {
    throw new HttpsError("invalid-argument", "Coordenadas GPS inválidas.");
  }
  if (rawLat < -90 || rawLat > 90 || rawLng < -180 || rawLng > 180) {
    throw new HttpsError("invalid-argument", ERROR_MSGS.GPS_INVALID_RANGE);
  }
  return {latitude: rawLat, longitude: rawLng};
}

/**
 * Parses a required Brazilian phone/WhatsApp string.
 *
 * @param {unknown} raw Raw phone input.
 * @param {string} field Field label.
 * @return {string} Trimmed phone string.
 */
function requireValidPhoneBr(raw: unknown, field: string): string {
  const str = requireNonEmptyString(raw, field).slice(0, 32);
  if (!isValidPhoneBR(str)) {
    throw new HttpsError(
      "invalid-argument",
      `${field} inválido. Informe um telefone brasileiro com DDD.`
    );
  }
  return str;
}

/**
 * Parses a required email address.
 *
 * @param {unknown} raw Raw email input.
 * @return {string} Lowercase validated email.
 */
function requireValidEmail(raw: unknown): string {
  const email = requireNonEmptyString(raw, "email").toLowerCase().slice(0, 254);
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    throw new HttpsError("invalid-argument", "email inválido.");
  }
  return email;
}

/**
 * Builds character bigrams for Dice similarity calculation.
 *
 * @param {string} text Normalized text.
 * @return {Map<string, number>} Multiset of bigrams.
 */
function buildBigrams(text: string): Map<string, number> {
  const compact = text.replace(/\s+/g, "");
  const grams = new Map<string, number>();
  if (compact.length < 2) return grams;
  for (let i = 0; i < compact.length - 1; i++) {
    const gram = compact.slice(i, i + 2);
    grams.set(gram, (grams.get(gram) ?? 0) + 1);
  }
  return grams;
}

/**
 * Computes normalized similarity between two venue names in [0, 1].
 * Combines exact match, token Jaccard overlap, and Dice bigram similarity.
 *
 * @param {string} nameA First venue name.
 * @param {string} nameB Second venue name.
 * @return {number} Similarity score between 0 and 1.
 */
export function computeNameSimilarity(nameA: string, nameB: string): number {
  const normA = normalizeLocationCompareText(nameA);
  const normB = normalizeLocationCompareText(nameB);
  if (!normA || !normB) return 0;
  if (normA === normB) return 1;

  const tokensA = new Set(normA.split(" ").filter((t) => t.length > 1));
  const tokensB = new Set(normB.split(" ").filter((t) => t.length > 1));
  let tokenJaccard = 0;
  if (tokensA.size > 0 && tokensB.size > 0) {
    let overlap = 0;
    for (const token of tokensA) {
      if (tokensB.has(token)) overlap += 1;
    }
    tokenJaccard = overlap / (tokensA.size + tokensB.size - overlap);
  }

  const bigramsA = buildBigrams(normA);
  const bigramsB = buildBigrams(normB);
  let totalA = 0;
  let totalB = 0;
  let intersection = 0;
  for (const count of bigramsA.values()) totalA += count;
  for (const count of bigramsB.values()) totalB += count;
  for (const [gram, countA] of bigramsA.entries()) {
    const countB = bigramsB.get(gram) ?? 0;
    intersection += Math.min(countA, countB);
  }
  const dice = totalA + totalB > 0 ? (2 * intersection) / (totalA + totalB) : 0;

  let score = Math.max(dice, tokenJaccard * 0.95, 0.55 * dice + 0.45 * tokenJaccard);
  if (normA.includes(normB) || normB.includes(normA)) {
    score = Math.max(score, 0.8);
  }
  return round2(clamp(score, 0, 1));
}

/**
 * Finds likely duplicate venue candidates using Haversine proximity,
 * normalized name similarity, city match, and phone match.
 *
 * @param {object} candidate Candidate location being created.
 * @param {Array<object>} existingLocations Existing locations to compare against.
 * @param {number} radiusMeters Proximity threshold in meters.
 * @return {DuplicateCandidate[]} Ranked duplicate candidates (max 5).
 */
export function findDuplicateCandidates(
  candidate: {
    name: string;
    city: string;
    state?: string | null;
    latitude?: number | null;
    longitude?: number | null;
    phone?: string | null;
    whatsapp?: string | null;
  },
  existingLocations: Array<{id: string} & Record<string, unknown>>,
  radiusMeters: number = DUPLICATE_RADIUS_METERS
): DuplicateCandidate[] {
  const candCity = normalizeLocationCompareText(candidate.city);
  const candPhone =
    normalizeBrPhoneDigits(candidate.whatsapp) ||
    normalizeBrPhoneDigits(candidate.phone);
  const hasCandCoords =
    typeof candidate.latitude === "number" &&
    Number.isFinite(candidate.latitude) &&
    typeof candidate.longitude === "number" &&
    Number.isFinite(candidate.longitude);

  const scored: Array<{candidate: DuplicateCandidate; rank: number}> = [];

  for (const existing of existingLocations) {
    const existingName = typeof existing.name === "string" ? existing.name : "";
    const existingCity = typeof existing.city === "string" ? existing.city : "";
    const existingState = typeof existing.state === "string" ? existing.state : "";
    const existingAddress =
      typeof existing.address === "string" && existing.address.trim() ?
        existing.address.trim() :
        undefined;
    const sameCity =
      Boolean(candCity) &&
      normalizeLocationCompareText(existingCity) === candCity;
    const nameSimilarity = computeNameSimilarity(candidate.name, existingName);

    let distanceMeters: number | undefined;
    if (
      hasCandCoords &&
      typeof existing.latitude === "number" &&
      Number.isFinite(existing.latitude) &&
      typeof existing.longitude === "number" &&
      Number.isFinite(existing.longitude)
    ) {
      distanceMeters = haversineMeters(
        candidate.latitude as number,
        candidate.longitude as number,
        existing.latitude,
        existing.longitude
      );
    }

    const existingPhone =
      normalizeBrPhoneDigits(existing.whatsapp) ||
      normalizeBrPhoneDigits(existing.phone);
    let phoneMatch = false;
    if (candPhone.length >= 8 && existingPhone.length >= 8) {
      const tail = Math.min(8, candPhone.length, existingPhone.length);
      phoneMatch = candPhone.slice(-tail) === existingPhone.slice(-tail);
    }

    const reasons: string[] = [];
    let rank = 0;

    if (phoneMatch) {
      reasons.push("matching_phone");
      rank += 0.5;
    }
    if (distanceMeters !== undefined && distanceMeters <= radiusMeters) {
      reasons.push(
        distanceMeters <= DUPLICATE_NEARBY_RADIUS_METERS ?
          "very_close_coordinates" :
          "nearby_coordinates"
      );
      rank += distanceMeters <= DUPLICATE_NEARBY_RADIUS_METERS ? 0.55 : 0.35;
    }
    if (nameSimilarity >= 0.99 && (sameCity || distanceMeters !== undefined && distanceMeters <= radiusMeters)) {
      reasons.push("exact_name_same_city");
      rank += 0.65;
    } else if (sameCity && nameSimilarity >= DUPLICATE_NAME_SIMILARITY_SAME_CITY) {
      reasons.push("similar_name_same_city");
      rank += 0.5 * nameSimilarity;
    } else if (
      distanceMeters !== undefined &&
      distanceMeters <= DUPLICATE_NEARBY_RADIUS_METERS &&
      nameSimilarity >= DUPLICATE_NAME_SIMILARITY_NEARBY
    ) {
      reasons.push("nearby_similar_name");
      rank += 0.4 * nameSimilarity;
    } else if (
      distanceMeters !== undefined &&
      distanceMeters <= radiusMeters &&
      nameSimilarity >= DUPLICATE_NAME_SIMILARITY_RADIUS
    ) {
      reasons.push("radius_similar_name");
      rank += 0.45 * nameSimilarity;
    }

    const isLikelyDuplicate =
      phoneMatch ||
      (distanceMeters !== undefined &&
        distanceMeters <= DUPLICATE_NEARBY_RADIUS_METERS &&
        nameSimilarity >= DUPLICATE_NAME_SIMILARITY_NEARBY) ||
      (distanceMeters !== undefined &&
        distanceMeters <= radiusMeters &&
        nameSimilarity >= DUPLICATE_NAME_SIMILARITY_RADIUS) ||
      (sameCity && nameSimilarity >= DUPLICATE_NAME_SIMILARITY_SAME_CITY);

    if (!isLikelyDuplicate) continue;

    const result: DuplicateCandidate = {
      locationId: existing.id,
      name: existingName || existing.id,
      city: existingCity,
      state: existingState,
      ...(existingAddress ? {address: existingAddress} : {}),
      ...(distanceMeters !== undefined ? {distanceMeters} : {}),
      nameSimilarity,
      reason: reasons.join(","),
    };
    scored.push({candidate: result, rank});
  }

  scored.sort((a, b) => b.rank - a.rank);
  return scored.slice(0, MAX_DUPLICATE_CANDIDATES).map((item) => item.candidate);
}

/**
 * Computes exponential recency decay weight in [0.1, 1.0].
 *
 * @param {Date} reportedAt Sample timestamp.
 * @param {Date} now Reference time.
 * @param {number} halfLifeDays Half-life in days (default 90).
 * @return {number} Decay factor in [0.1, 1.0].
 */
export function computeRecencyDecayWeight(
  reportedAt: Date,
  now: Date = new Date(),
  halfLifeDays: number = PRICE_DECAY_HALF_LIFE_DAYS
): number {
  const ageDays = Math.max(0, (now.getTime() - reportedAt.getTime()) / DAY_MS);
  const decay = Math.exp((-Math.LN2 * ageDays) / Math.max(1, halfLifeDays));
  return round2(clamp(decay, 0.1, 1));
}

/**
 * Computes composite sample weight combining recency decay,
 * 2x GPS check-in evidence bonus, and contributor trust score.
 *
 * @param {object} params Weight parameters.
 * @return {number} Positive sample weight.
 */
export function computeSampleWeight(params: {
  reportedAt: Date;
  hasCheckinEvidence: boolean;
  contributorTrustScore: number;
  now?: Date;
}): number {
  const recency = computeRecencyDecayWeight(params.reportedAt, params.now);
  const checkinFactor = params.hasCheckinEvidence ? 2.0 : 1.0;
  const clampedTrust = clamp(
    Number.isFinite(params.contributorTrustScore) ? params.contributorTrustScore : 50,
    0,
    100
  );
  const trustFactor = 0.75 + (clampedTrust / 100) * 0.75;
  return Math.round(recency * checkinFactor * trustFactor * 1000) / 1000;
}

/**
 * Computes linear-interpolated percentile from a sorted non-empty numeric array.
 *
 * @param {number[]} sortedValues Ascending sorted numbers.
 * @param {number} p Percentile in [0, 1].
 * @return {number} Percentile value.
 */
export function computePercentile(sortedValues: number[], p: number): number {
  if (sortedValues.length === 0) return 0;
  if (sortedValues.length === 1) return sortedValues[0];
  const clampedP = clamp(p, 0, 1);
  const index = clampedP * (sortedValues.length - 1);
  const lower = Math.floor(index);
  const upper = Math.ceil(index);
  if (lower === upper) return sortedValues[lower];
  const fraction = index - lower;
  return sortedValues[lower] + (sortedValues[upper] - sortedValues[lower]) * fraction;
}

/**
 * Computes arithmetic median of a numeric array.
 *
 * @param {number[]} values Input values.
 * @return {number} Median value (0 when empty).
 */
export function computeMedian(values: number[]): number {
  if (values.length === 0) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  return round2(computePercentile(sorted, 0.5));
}

/**
 * Filters outliers using combined IQR fences and MAD modified Z-score.
 * Keeps all samples when fewer than 4 points exist.
 *
 * @param {Array} samples Items containing a finite numeric `value`.
 * @return {object} Inliers and outliers arrays.
 */
export function filterOutliersIqrMad<T extends {value: number}>(
  samples: T[]
): {inliers: T[]; outliers: T[]} {
  if (samples.length < 4) {
    return {inliers: [...samples], outliers: []};
  }

  const values = samples.map((s) => s.value).sort((a, b) => a - b);
  const q1 = computePercentile(values, 0.25);
  const q3 = computePercentile(values, 0.75);
  const iqr = q3 - q1;
  const med = computePercentile(values, 0.5);

  const absDevs = values.map((v) => Math.abs(v - med)).sort((a, b) => a - b);
  const mad = computePercentile(absDevs, 0.5);

  const iqrLower = q1 - 1.5 * iqr;
  const iqrUpper = q3 + 1.5 * iqr;

  const inliers: T[] = [];
  const outliers: T[] = [];

  for (const sample of samples) {
    const v = sample.value;
    let isOutlier = false;

    if (iqr > 0) {
      if (v < iqrLower || v > iqrUpper) {
        isOutlier = true;
      }
    }

    if (mad > 0) {
      const modifiedZ = Math.abs((0.6745 * (v - med)) / mad);
      if (modifiedZ > 3.5) {
        isOutlier = true;
      }
    } else if (med > 0 && v !== med) {
      // Zero MAD (majority identical): reject extreme ratios (e.g. R$ 9999 vs R$ 150)
      const ratio = v / med;
      if (ratio > 2.5 || ratio < 0.4) {
        isOutlier = true;
      }
    }

    if (isOutlier) {
      outliers.push(sample);
    } else {
      inliers.push(sample);
    }
  }

  if (inliers.length === 0) {
    return {inliers: [...samples], outliers: []};
  }
  return {inliers, outliers};
}

/**
 * Computes weighted median from value/weight pairs.
 *
 * @param {Array} items Pairs of `{value, weight}`.
 * @return {number} Weighted median value.
 */
export function computeWeightedMedian(
  items: Array<{value: number; weight: number}>
): number {
  const valid = items.filter(
    (item) =>
      Number.isFinite(item.value) &&
      Number.isFinite(item.weight) &&
      item.weight > 0
  );
  if (valid.length === 0) return 0;
  if (valid.length === 1) return round2(valid[0].value);

  const sorted = [...valid].sort((a, b) => a.value - b.value);
  const totalWeight = sorted.reduce((acc, item) => acc + item.weight, 0);
  const halfWeight = totalWeight / 2;

  let cumulative = 0;
  for (let i = 0; i < sorted.length; i++) {
    cumulative += sorted[i].weight;
    if (cumulative === halfWeight && i + 1 < sorted.length) {
      return round2((sorted[i].value + sorted[i + 1].value) / 2);
    }
    if (cumulative > halfWeight) {
      return round2(sorted[i].value);
    }
  }
  return round2(sorted[sorted.length - 1].value);
}

/**
 * Computes confidence score (0..100) and level for community pricing data.
 *
 * @param {object} params Pricing distribution stats.
 * @return {object} Score and level bucket.
 */
export function computePriceConfidence(params: {
  inlierCount: number;
  outlierCount: number;
  latestSampleAgeDays: number;
  spreadRatio: number;
}): {confidenceScore: number; confidenceLevel: ConfidenceLevel} {
  if (params.inlierCount <= 0) {
    return {confidenceScore: 0, confidenceLevel: "LOW"};
  }
  const volumeScore = Math.min(45, params.inlierCount * 9);
  const recencyScore =
    params.latestSampleAgeDays <= 30 ? 25 :
    params.latestSampleAgeDays <= 90 ? 18 :
    params.latestSampleAgeDays <= 180 ? 10 :
    4;
  const consistencyScore =
    params.spreadRatio <= 0.2 ? 25 :
    params.spreadRatio <= 0.4 ? 18 :
    params.spreadRatio <= 0.7 ? 10 :
    4;
  const total = params.inlierCount + params.outlierCount;
  const outlierRate = total > 0 ? params.outlierCount / total : 0;
  const outlierPenalty = Math.round(outlierRate * 15);
  const baseBonus = params.inlierCount >= 2 ? 5 : 0;

  const confidenceScore = Math.round(
    clamp(volumeScore + recencyScore + consistencyScore + baseBonus - outlierPenalty, 0, 100)
  );
  const confidenceLevel: ConfidenceLevel =
    confidenceScore >= 75 ? "HIGH" :
    confidenceScore >= 45 ? "MEDIUM" :
    "LOW";
  return {confidenceScore, confidenceLevel};
}

/**
 * Computes aggregate community pricing with IQR/MAD outlier rejection,
 * recency decay, GPS check-in 2x weight, and contributor trust weighting.
 *
 * @param {PriceReportSample[]} reports Raw price reports.
 * @param {Date} now Reference instant.
 * @return {CommunityPricingAggregate | null} Aggregated pricing or null when empty.
 */
export function aggregateCommunityPricing(
  reports: PriceReportSample[],
  now: Date = new Date()
): CommunityPricingAggregate | null {
  const validReports = reports.filter(
    (r) => Number.isFinite(r.hourlyPrice) && r.hourlyPrice > 0
  );
  if (validReports.length === 0) return null;

  const weighted = validReports.map((report) => ({
    report,
    value: report.hourlyPrice,
    weight: computeSampleWeight({
      reportedAt: report.reportedAt,
      hasCheckinEvidence: report.hasCheckinEvidence,
      contributorTrustScore: report.contributorTrustScore,
      now,
    }),
  }));

  const {inliers, outliers} = filterOutliersIqrMad(weighted);
  const inlierValues = inliers.map((x) => x.value);
  const medianHourly = computeWeightedMedian(
    inliers.map((x) => ({value: x.value, weight: x.weight}))
  );
  const minHourly = round2(Math.min(...inlierValues));
  const maxHourly = round2(Math.max(...inlierValues));

  const perPlayerItems = inliers
    .filter((x) => typeof x.report.perPlayerPrice === "number" && x.report.perPlayerPrice > 0)
    .map((x) => ({value: x.report.perPlayerPrice as number, weight: x.weight}));
  const medianPerPlayer =
    perPlayerItems.length > 0 ? computeWeightedMedian(perPlayerItems) : null;

  const latestMs = Math.max(...inliers.map((x) => x.report.reportedAt.getTime()));
  const latestSampleAgeDays = Math.max(0, (now.getTime() - latestMs) / DAY_MS);
  const spreadRatio = medianHourly > 0 ? (maxHourly - minHourly) / medianHourly : 0;

  const {confidenceScore, confidenceLevel} = computePriceConfidence({
    inlierCount: inliers.length,
    outlierCount: outliers.length,
    latestSampleAgeDays,
    spreadRatio,
  });

  const byModality: Partial<Record<VenueModality, ModalityPricingSummary>> = {};
  for (const modality of VENUE_MODALITIES) {
    const modItems = inliers.filter((x) => x.report.modality === modality);
    if (modItems.length === 0) continue;

    const modValues = modItems.map((x) => x.value);
    const modPerPlayer = modItems
      .filter((x) => typeof x.report.perPlayerPrice === "number" && x.report.perPlayerPrice > 0)
      .map((x) => ({value: x.report.perPlayerPrice as number, weight: x.weight}));

    const byTimeSlot: Partial<Record<PriceTimeSlot, TimeSlotPricingSummary>> = {};
    for (const slot of PRICE_TIME_SLOTS) {
      const slotItems = modItems.filter((x) => x.report.timeSlot === slot);
      if (slotItems.length === 0) continue;
      const slotValues = slotItems.map((x) => x.value);
      const slotPerPlayer = slotItems
        .filter((x) => typeof x.report.perPlayerPrice === "number" && x.report.perPlayerPrice > 0)
        .map((x) => ({value: x.report.perPlayerPrice as number, weight: x.weight}));

      byTimeSlot[slot] = {
        median_hourly: computeWeightedMedian(
          slotItems.map((x) => ({value: x.value, weight: x.weight}))
        ),
        min_hourly: round2(Math.min(...slotValues)),
        max_hourly: round2(Math.max(...slotValues)),
        median_per_player:
          slotPerPlayer.length > 0 ? computeWeightedMedian(slotPerPlayer) : null,
        sample_count: slotItems.length,
      };
    }

    byModality[modality] = {
      median_hourly: computeWeightedMedian(
        modItems.map((x) => ({value: x.value, weight: x.weight}))
      ),
      min_hourly: round2(Math.min(...modValues)),
      max_hourly: round2(Math.max(...modValues)),
      median_per_player:
        modPerPlayer.length > 0 ? computeWeightedMedian(modPerPlayer) : null,
      sample_count: modItems.length,
      by_time_slot: byTimeSlot,
    };
  }

  return {
    median_hourly: medianHourly,
    min_hourly: minHourly,
    max_hourly: maxHourly,
    median_per_player: medianPerPlayer,
    confidence_score: confidenceScore,
    confidence_level: confidenceLevel,
    sample_count: inliers.length,
    outlier_count: outliers.length,
    by_modality: byModality,
    updated_at: now.toISOString(),
  };
}

/**
 * Resolves contributor tier from total points, trust score, and validation count.
 *
 * @param {number} points Accumulated contributor points.
 * @param {number} trustScore Trust score in [0, 100].
 * @param {number} validationsCount Total cross-validations submitted.
 * @return {ContributorTier} Contributor tier badge.
 */
export function computeContributorTier(
  points: number,
  trustScore: number,
  validationsCount: number = 0
): ContributorTier {
  if (points >= 500 && trustScore >= 80 && validationsCount >= 25) return "EMBAIXADOR";
  if (points >= 200 && trustScore >= 68 && validationsCount >= 10) return "CURADOR";
  if (points >= 50 && trustScore >= 52) return "BOLEIRO_VERIFICADO";
  return "OLHEIRO";
}

/**
 * Computes contributor trust score (0..100) using Laplace-smoothed accuracy,
 * check-in backed contribution ratio, and contribution volume.
 *
 * @param {object} params Contributor history counters.
 * @return {number} Trust score integer in [0, 100].
 */
export function computeContributorTrustScore(params: {
  venuesCreated: number;
  pricesReported: number;
  validationsCount: number;
  accurateValidations: number;
  rejectedValidations: number;
  checkinBackedCount: number;
}): number {
  const totalContribs =
    params.venuesCreated + params.pricesReported + params.validationsCount;
  if (totalContribs <= 0) return 50;

  // Laplace-smoothed accuracy around neutral 0.65 prior
  const resolved = params.accurateValidations + params.rejectedValidations;
  const accuracyRate = (params.accurateValidations + 2) / (resolved + 3);
  const accuracyAdjustment = (accuracyRate - 0.65) * 40;

  const checkinRatio = clamp(params.checkinBackedCount / totalContribs, 0, 1);
  const checkinBonus = checkinRatio * 18;
  const volumeBonus = Math.min(20, Math.log2(totalContribs + 1) * 4);

  return Math.round(clamp(50 + accuracyAdjustment + checkinBonus + volumeBonus, 0, 100));
}

/**
 * Pure reducer building updated contributor statistics.
 *
 * @param {Partial<ContributorStatsRecord> | null} current Existing stats doc.
 * @param {object} delta Update increments and user metadata.
 * @return {ContributorStatsRecord} Next stats record.
 */
export function buildNextContributorStats(
  current: Partial<ContributorStatsRecord> | null,
  delta: {
    uid: string;
    displayName?: string | null;
    photoUrl?: string | null;
    pointsDelta?: number;
    venuesCreatedDelta?: number;
    pricesReportedDelta?: number;
    validationsCountDelta?: number;
    accurateValidationsDelta?: number;
    rejectedValidationsDelta?: number;
    checkinBackedDelta?: number;
  }
): ContributorStatsRecord {
  const venuesCreated = Math.max(0, (current?.venues_created ?? 0) + (delta.venuesCreatedDelta ?? 0));
  const pricesReported = Math.max(0, (current?.prices_reported ?? 0) + (delta.pricesReportedDelta ?? 0));
  const validationsCount = Math.max(0, (current?.validations_count ?? 0) + (delta.validationsCountDelta ?? 0));
  const accurateValidations = Math.max(
    0,
    (current?.accurate_validations ?? 0) + (delta.accurateValidationsDelta ?? 0)
  );
  const rejectedValidations = Math.max(
    0,
    (current?.rejected_validations ?? 0) + (delta.rejectedValidationsDelta ?? 0)
  );
  const checkinBackedCount = Math.max(
    0,
    (current?.checkin_backed_count ?? 0) + (delta.checkinBackedDelta ?? 0)
  );
  const points = Math.max(0, (current?.points ?? 0) + (delta.pointsDelta ?? 0));

  const resolved = accurateValidations + rejectedValidations;
  const accuracyRate = resolved > 0 ? round2(accurateValidations / resolved) : 1;
  const trustScore = computeContributorTrustScore({
    venuesCreated,
    pricesReported,
    validationsCount,
    accurateValidations,
    rejectedValidations,
    checkinBackedCount,
  });
  const tier = computeContributorTier(points, trustScore, validationsCount);

  return {
    uid: delta.uid,
    display_name: delta.displayName ?? current?.display_name ?? null,
    photo_url: delta.photoUrl ?? current?.photo_url ?? null,
    trust_score: trustScore,
    tier,
    points,
    accuracy_rate: accuracyRate,
    venues_created: venuesCreated,
    prices_reported: pricesReported,
    validations_count: validationsCount,
    accurate_validations: accurateValidations,
    rejected_validations: rejectedValidations,
    checkin_backed_count: checkinBackedCount,
  };
}

/**
 * Computes weight of a cross-validation vote combining GPS check-in 2x weight,
 * scheduled game corroboration bonus, and contributor trust score multiplier.
 *
 * @param {object} params Validation weight inputs.
 * @return {number} Positive vote weight.
 */
export function computeCrossValidationWeight(params: {
  hasCheckinEvidence: boolean;
  hasScheduledGameSignal: boolean;
  contributorTrustScore: number;
}): number {
  const checkinFactor = params.hasCheckinEvidence ? 2.0 : 1.0;
  const gameBonus = params.hasScheduledGameSignal ? 0.5 : 0;
  const clampedTrust = clamp(
    Number.isFinite(params.contributorTrustScore) ? params.contributorTrustScore : 50,
    0,
    100
  );
  const trustMultiplier = 0.75 + (clampedTrust / 100) * 0.75;
  return round2((checkinFactor + gameBonus) * trustMultiplier);
}

/**
 * Evaluates attribute consensus state from weighted confirm/reject sums.
 *
 * @param {number} confirmWeight Sum of confirm vote weights.
 * @param {number} rejectWeight Sum of reject vote weights.
 * @return {ConsensusStatus} Consensus outcome.
 */
export function evaluateAttributeConsensus(
  confirmWeight: number,
  rejectWeight: number
): ConsensusStatus {
  if (
    confirmWeight >= CROSS_VALIDATION_CONSENSUS_WEIGHT &&
    confirmWeight >= rejectWeight * 2
  ) {
    return "AUTO_APPROVED";
  }
  if (
    rejectWeight >= CROSS_VALIDATION_CONSENSUS_WEIGHT &&
    rejectWeight >= confirmWeight * 2
  ) {
    return "REJECTED";
  }
  return "PENDING";
}

/**
 * Determines whether a COMMUNITY_DRAFT venue should auto-promote to COMMUNITY_VERIFIED.
 *
 * @param {object} params Promotion criteria inputs.
 * @return {boolean} True when promotion threshold is satisfied.
 */
export function shouldPromoteCommunityDraftToVerified(params: {
  currentStatus: CommunityVenueStatus;
  validationCount: number;
  distinctValidators: number;
  confirmedAttributesCount: number;
  hasScheduledGameSignal: boolean;
  intelligenceScore: number;
}): boolean {
  if (params.currentStatus !== "COMMUNITY_DRAFT") return false;
  const hasValidatorQuorum =
    params.distinctValidators >= PROMOTION_MIN_DISTINCT_VALIDATORS ||
    (params.distinctValidators >= 1 && params.hasScheduledGameSignal);
  const hasAttributeDepth =
    params.confirmedAttributesCount >= PROMOTION_MIN_CONFIRMED_ATTRIBUTES ||
    params.validationCount >= PROMOTION_MIN_VALIDATIONS;
  return (
    hasValidatorQuorum &&
    hasAttributeDepth &&
    params.intelligenceScore >= PROMOTION_MIN_INTELLIGENCE_SCORE
  );
}

/**
 * Computes numeric freshness score (0..100) from the most recent verification or report.
 *
 * @param {object} params Last activity timestamp and reference date.
 * @return {number} Freshness score integer in [0, 100].
 */
export function computeFreshnessScore(params: {
  lastActivityAt: Date | null;
  now?: Date;
}): number {
  if (!params.lastActivityAt) return 0;
  const now = params.now ?? new Date();
  const ageDays = Math.max(0, (now.getTime() - params.lastActivityAt.getTime()) / DAY_MS);
  if (ageDays <= 7) return 100;
  if (ageDays <= 30) return Math.round(100 - ((ageDays - 7) / 23) * 15);
  if (ageDays <= 90) return Math.round(85 - ((ageDays - 30) / 60) * 25);
  if (ageDays <= 180) return Math.round(60 - ((ageDays - 90) / 90) * 30);
  if (ageDays <= 365) return Math.round(30 - ((ageDays - 180) / 185) * 30);
  return 0;
}

/**
 * Computes overall community venue intelligence score (0..100).
 *
 * @param {object} params Multi-signal venue quality metrics.
 * @return {number} Intelligence score integer in [0, 100].
 */
export function computeCommunityIntelligenceScore(params: {
  completenessScore: number;
  freshnessScore: number;
  pricingSampleCount: number;
  pricingConfidenceScore: number;
  validationsCount: number;
  distinctContributors: number;
  scheduledGamesCount: number;
  reviewsCount: number;
  communityStatus: CommunityVenueStatus;
}): number {
  const completenessPart = clamp(params.completenessScore, 0, 100) * 0.3;
  const freshnessPart = clamp(params.freshnessScore, 0, 100) * 0.2;

  const pricingDepth = Math.min(100, params.pricingSampleCount * 20);
  const pricingScore = pricingDepth * 0.4 + clamp(params.pricingConfidenceScore, 0, 100) * 0.6;
  const pricingPart = pricingScore * 0.2;

  const validationDepth = Math.min(100, params.validationsCount * 15);
  const contributorDepth = Math.min(100, params.distinctContributors * 25);
  const validationPart = (validationDepth * 0.5 + contributorDepth * 0.5) * 0.2;

  const activityBase = Math.min(
    100,
    params.scheduledGamesCount * 12 + params.reviewsCount * 10
  );
  const statusBonus =
    params.communityStatus === "OFFICIAL" ? 100 :
    params.communityStatus === "COMMUNITY_VERIFIED" ? 65 :
    20;
  const activityPart = (activityBase * 0.6 + statusBonus * 0.4) * 0.1;

  return Math.round(
    clamp(completenessPart + freshnessPart + pricingPart + validationPart + activityPart, 0, 100)
  );
}

/**
 * Identifies missing high-impact fields on a venue and calculates help-needed priority.
 *
 * @param {FirebaseFirestore.DocumentData} locData Location document data.
 * @return {object} Missing fields list and impact score.
 */
export function computeMissingInfoImpact(
  locData: FirebaseFirestore.DocumentData
): {missingFields: string[]; impactScore: number} {
  const missingFields: string[] = [];
  let gapWeight = 0;

  const hasPricing =
    isRecord(locData.community_pricing) &&
    typeof locData.community_pricing.sample_count === "number" &&
    locData.community_pricing.sample_count > 0;
  if (!hasPricing) {
    missingFields.push("price");
    gapWeight += 30;
  }

  const hasContact =
    (typeof locData.whatsapp === "string" && locData.whatsapp.trim().length > 0) ||
    (typeof locData.phone === "string" && locData.phone.trim().length > 0);
  if (!hasContact) {
    missingFields.push("whatsapp");
    gapWeight += 20;
  }

  const hasHours =
    (typeof locData.opening_hours_summary === "string" && locData.opening_hours_summary.trim().length > 0) ||
    (typeof locData.opening_time === "string" && locData.opening_time.trim().length > 0);
  if (!hasHours) {
    missingFields.push("hours");
    gapWeight += 15;
  }

  const hasCoords =
    typeof locData.latitude === "number" &&
    Number.isFinite(locData.latitude) &&
    typeof locData.longitude === "number" &&
    Number.isFinite(locData.longitude);
  if (!hasCoords) {
    missingFields.push("geolocation");
    gapWeight += 15;
  }

  if (locData.has_lighting === undefined || locData.has_lighting === null) {
    missingFields.push("lighting");
    gapWeight += 10;
  }
  if (locData.is_covered === undefined || locData.is_covered === null) {
    missingFields.push("cover");
    gapWeight += 10;
  }

  const gamesCount = typeof locData.games_count === "number" ? Math.max(0, locData.games_count) : 0;
  const reviewsCount = typeof locData.reviews_count === "number" ? Math.max(0, locData.reviews_count) : 0;
  const tractionMultiplier = 1 + Math.min(1.0, (gamesCount * 0.08 + reviewsCount * 0.05));
  const impactScore = Math.round(clamp(gapWeight * tractionMultiplier, 0, 100));

  return {missingFields, impactScore};
}

/**
 * Validates and normalizes a suggested value for a cross-validation attribute.
 *
 * @param {CrossValidationAttribute} attribute Target attribute.
 * @param {unknown} rawValue Raw user-supplied suggested value.
 * @return {unknown} Normalized safe value or null when omitted.
 */
export function normalizeCrossValidationSuggestedValue(
  attribute: CrossValidationAttribute,
  rawValue: unknown
): unknown {
  if (rawValue === undefined || rawValue === null || rawValue === "") {
    return null;
  }

  if (
    attribute === "lighting" ||
    attribute === "cover" ||
    attribute === "parking" ||
    attribute === "showers"
  ) {
    if (typeof rawValue === "boolean") return rawValue;
    if (typeof rawValue === "string") {
      const lower = rawValue.trim().toLowerCase();
      if (["true", "sim", "yes", "1"].includes(lower)) return true;
      if (["false", "nao", "não", "no", "0"].includes(lower)) return false;
    }
    throw new HttpsError(
      "invalid-argument",
      `suggestedValue para '${attribute}' deve ser booleano.`
    );
  }

  if (attribute === "price") {
    const parsed = typeof rawValue === "number" ? rawValue : Number(String(rawValue).replace(",", "."));
    if (!Number.isFinite(parsed) || parsed < MIN_HOURLY_PRICE || parsed > MAX_HOURLY_PRICE) {
      throw new HttpsError(
        "invalid-argument",
        `suggestedValue para 'price' deve estar entre ${MIN_HOURLY_PRICE} e ${MAX_HOURLY_PRICE}.`
      );
    }
    return round2(parsed);
  }

  if (attribute === "whatsapp") {
    return requireValidPhoneBr(rawValue, "whatsapp");
  }

  if (attribute === "operational_status") {
    const status = requireNonEmptyString(rawValue, "suggestedValue").toUpperCase();
    if (!(OPERATIONAL_STATUS_VALUES as readonly string[]).includes(status)) {
      throw new HttpsError(
        "invalid-argument",
        `operational_status inválido. Use: ${OPERATIONAL_STATUS_VALUES.join(", ")}.`
      );
    }
    return status;
  }

  if (attribute === "surface" || attribute === "hours") {
    return requireNonEmptyString(rawValue, "suggestedValue").slice(0, 120);
  }

  return requireNonEmptyString(rawValue, "suggestedValue").slice(0, 120);
}

/**
 * Formats pre-filled contact summary, mailto URL, and WhatsApp URL for ownership claims.
 * Never includes unmasked CNPJ values.
 *
 * @param {object} params Claim metadata and venue traction snapshot.
 * @return {object} Support email, contact summary, mailtoUrl, and whatsappUrl.
 */
export function buildOwnershipClaimContactInfo(params: {
  locationId: string;
  venueName: string;
  ownerName: string;
  role: OwnershipClaimRole;
  phone: string;
  email: string;
  cnpjMasked: string | null;
  tractionSnapshot: TractionSnapshot;
  supportWhatsappNumber?: string;
}): {
  supportEmail: string;
  contactSummary: string;
  mailtoUrl: string;
  whatsappUrl: string;
} {
  const roleLabel = ROLE_LABELS_PT_BR[params.role];
  const lines = [
    `Reivindicação de propriedade - ${params.venueName} (ID: ${params.locationId})`,
    `Responsável: ${params.ownerName} (${roleLabel})`,
    `Telefone/WhatsApp: ${params.phone}`,
    `E-mail: ${params.email}`,
    ...(params.cnpjMasked ? [`CNPJ (mascarado): ${params.cnpjMasked}`] : []),
    `Tração atual no Futeba dos Parças: ${params.tractionSnapshot.gamesCount} jogos, ` +
      `${params.tractionSnapshot.reviewsCount} avaliações, ` +
      `${params.tractionSnapshot.contributorsCount} contribuidores, ` +
      `score ${params.tractionSnapshot.intelligenceScore}/100.`,
  ];
  const contactSummary = lines.join("\n");
  const subject = `[Futeba dos Parças] Reivindicar quadra: ${params.venueName}`;
  const mailtoUrl =
    `mailto:${SUPPORT_EMAIL}?subject=${encodeURIComponent(subject)}` +
    `&body=${encodeURIComponent(contactSummary)}`;

  const cleanSupportPhone = (params.supportWhatsappNumber ?? "").replace(/\D/g, "");
  const waBase = cleanSupportPhone ? `https://wa.me/${cleanSupportPhone}` : "https://wa.me/";
  const whatsappUrl = `${waBase}?text=${encodeURIComponent(contactSummary)}`;

  return {
    supportEmail: SUPPORT_EMAIL,
    contactSummary,
    mailtoUrl,
    whatsappUrl,
  };
}

/**
 * Checks whether caller has GPS check-in or confirmed attendance evidence at this venue.
 *
 * @param {string} uid User ID.
 * @param {string} locationId Location ID.
 * @return {Promise<boolean>} True if user has check-in evidence.
 */
async function hasUserCheckinEvidence(uid: string, locationId: string): Promise<boolean> {
  const snap = await db()
    .collection("confirmations")
    .where("user_id", "==", uid)
    .where("location_id", "==", locationId)
    .limit(5)
    .get();
  return snap.docs.some((doc) => {
    const data = doc.data();
    return (
      data.was_present === true ||
      data.checked_in === true ||
      data.checkedIn === true
    );
  });
}

/**
 * Counts real active/finished games scheduled at a venue (capped at 20 for signal checks).
 *
 * @param {string} locationId Location ID.
 * @return {Promise<number>} Count of valid games at this venue.
 */
async function countScheduledGamesSignal(locationId: string): Promise<number> {
  const snap = await db()
    .collection("games")
    .where("location_id", "==", locationId)
    .limit(20)
    .get();
  return snap.docs.filter((doc) => {
    const status = doc.data().status;
    return typeof status === "string" && VALID_GAME_SIGNAL_STATUSES.has(status);
  }).length;
}

/**
 * Fetches basic public user profile fields for contributor leaderboards.
 *
 * @param {string} uid User ID.
 * @return {Promise<object>} Display name and photo URL or nulls.
 */
async function fetchContributorProfile(
  uid: string
): Promise<{displayName: string | null; photoUrl: string | null}> {
  try {
    const snap = await db().collection("users").doc(uid).get();
    if (!snap.exists) return {displayName: null, photoUrl: null};
    const data = snap.data() || {};
    const displayName =
      typeof data.name === "string" && data.name.trim() ?
        data.name.trim().slice(0, 80) :
        typeof data.display_name === "string" && data.display_name.trim() ?
          data.display_name.trim().slice(0, 80) :
          null;
    const photoUrl =
      typeof data.photo_url === "string" && data.photo_url.trim() ?
        data.photo_url.trim() :
        null;
    return {displayName, photoUrl};
  } catch {
    return {displayName: null, photoUrl: null};
  }
}

/**
 * Loads and atomically updates venue_contributor_stats/{uid}.
 *
 * @param {string} uid Contributor UID.
 * @param {object} delta Counter/point deltas.
 * @return {Promise<ContributorStatsRecord>} Persisted contributor stats.
 */
async function updateContributorStats(
  uid: string,
  delta: {
    pointsDelta?: number;
    venuesCreatedDelta?: number;
    pricesReportedDelta?: number;
    validationsCountDelta?: number;
    accurateValidationsDelta?: number;
    rejectedValidationsDelta?: number;
    checkinBackedDelta?: number;
  }
): Promise<ContributorStatsRecord> {
  const profile = await fetchContributorProfile(uid);
  const statsRef = db().collection(CONTRIBUTOR_STATS_COLLECTION).doc(uid);

  const next = await db().runTransaction(async (tx) => {
    const snap = await tx.get(statsRef);
    const current = snap.exists ? (snap.data() as Partial<ContributorStatsRecord>) : null;
    const computed = buildNextContributorStats(current, {
      uid,
      displayName: profile.displayName,
      photoUrl: profile.photoUrl,
      ...delta,
    });
    tx.set(
      statsRef,
      {
        ...computed,
        updated_at: FieldValue.serverTimestamp(),
        ...(snap.exists ? {} : {created_at: FieldValue.serverTimestamp()}),
      },
      {merge: true}
    );
    return computed;
  });

  return next;
}

/**
 * Reads current trust score and tier for a user (defaults: 50 / OLHEIRO).
 *
 * @param {string} uid User ID.
 * @return {Promise<object>} Current trustScore and tier.
 */
async function getContributorSnapshot(
  uid: string
): Promise<{trustScore: number; tier: ContributorTier}> {
  const snap = await db().collection(CONTRIBUTOR_STATS_COLLECTION).doc(uid).get();
  if (!snap.exists) return {trustScore: 50, tier: "OLHEIRO"};
  const d = snap.data() || {};
  const score = d.trust_score;
  const trustScore = typeof score === "number" && Number.isFinite(score) ? clamp(score, 0, 100) : 50;
  const tier: ContributorTier = (CONTRIBUTOR_TIERS as readonly string[]).includes(String(d.tier)) ?
    (d.tier as ContributorTier) :
    "OLHEIRO";
  return {trustScore, tier};
}

/**
 * Reads current trust score for a user (default neutral 50).
 *
 * @param {string} uid User ID.
 * @return {Promise<number>} Trust score in [0, 100].
 */
async function getContributorTrustScore(uid: string): Promise<number> {
  const snapshot = await getContributorSnapshot(uid);
  return snapshot.trustScore;
}

/**
 * Normalizes a community status string with safe fallback.
 *
 * @param {unknown} raw Raw status from Firestore.
 * @return {CommunityVenueStatus} Validated community status.
 */
function resolveCommunityStatus(raw: unknown): CommunityVenueStatus {
  if (typeof raw === "string" && (COMMUNITY_VENUE_STATUSES as readonly string[]).includes(raw)) {
    return raw as CommunityVenueStatus;
  }
  return "OFFICIAL";
}

/**
 * Refreshes community intelligence score, freshness score, and contributor count.
 *
 * @param {string} locationId Location ID.
 * @param {FirebaseFirestore.DocumentData} locData Latest location doc snapshot data.
 * @param {object} context Pre-fetched counts and activity date.
 * @return {Promise<object>} Updated metrics.
 */
async function computeLocationIntelligenceMetrics(
  locationId: string,
  locData: FirebaseFirestore.DocumentData,
  context: {
    pricingSampleCount: number;
    pricingConfidenceScore: number;
    validationsCount: number;
    distinctContributors: number;
    scheduledGamesCount: number;
    lastActivityAt: Date;
    communityStatus: CommunityVenueStatus;
  }
): Promise<{
  completenessScore: number;
  freshnessScore: number;
  intelligenceScore: number;
}> {
  const fields = await getLocationFields(locationId);
  const completeness = computeLocationCompletenessScore(locData, fields);
  const freshnessScore = computeFreshnessScore({
    lastActivityAt: context.lastActivityAt,
  });
  const reviewsCount =
    typeof locData.reviews_count === "number" && Number.isFinite(locData.reviews_count) ?
      Math.max(0, locData.reviews_count) :
      0;
  const intelligenceScore = computeCommunityIntelligenceScore({
    completenessScore: completeness.score,
    freshnessScore,
    pricingSampleCount: context.pricingSampleCount,
    pricingConfidenceScore: context.pricingConfidenceScore,
    validationsCount: context.validationsCount,
    distinctContributors: context.distinctContributors,
    scheduledGamesCount: context.scheduledGamesCount,
    reviewsCount,
    communityStatus: context.communityStatus,
  });
  return {
    completenessScore: completeness.score,
    freshnessScore,
    intelligenceScore,
  };
}

/**
 * Loads existing locations near a city or general pool for duplicate detection.
 *
 * @param {string} city Venue city name.
 * @return {Promise<Array<object>>} Deduplicated list of existing location docs.
 */
async function loadDuplicateScanCandidates(
  city: string
): Promise<Array<{id: string} & Record<string, unknown>>> {
  const normalizedCity = normalizeLocationCompareText(city);
  const [byExactCity, byNormalizedCity, fallbackPool] = await Promise.all([
    db().collection("locations").where("city", "==", city).limit(MAX_DUPLICATE_SCAN_DOCS).get(),
    normalizedCity ?
      db()
        .collection("locations")
        .where("city_normalized", "==", normalizedCity)
        .limit(MAX_DUPLICATE_SCAN_DOCS)
        .get() :
      Promise.resolve(null),
    db().collection("locations").limit(MAX_DUPLICATE_SCAN_DOCS).get(),
  ]);

  const byId = new Map<string, {id: string} & Record<string, unknown>>();
  for (const snap of [byExactCity, byNormalizedCity, fallbackPool]) {
    if (!snap) continue;
    for (const doc of snap.docs) {
      if (!byId.has(doc.id)) {
        byId.set(doc.id, {id: doc.id, ...(doc.data() || {})});
      }
    }
  }
  return Array.from(byId.values());
}

/**
 * Parses and validates an array of venue modalities.
 *
 * @param {unknown} raw Raw input.
 * @return {VenueModality[]} Deduplicated validated modalities.
 */
function parseModalities(raw: unknown): VenueModality[] {
  if (!Array.isArray(raw) || raw.length === 0) {
    return ["SOCIETY"];
  }
  const seen = new Set<VenueModality>();
  for (const item of raw) {
    if (typeof item !== "string") continue;
    const upper = item.trim().toUpperCase();
    if ((VENUE_MODALITIES as readonly string[]).includes(upper)) {
      seen.add(upper as VenueModality);
    }
  }
  return seen.size > 0 ? Array.from(seen) : ["SOCIETY"];
}

/**
 * Callable 1: Allows any authenticated user to create a community venue draft
 * with Haversine + normalized name/city duplicate detection.
 */
export const createCommunityLocation = secureCallable<{
  name: string;
  city: string;
  state: string;
  address?: string;
  neighborhood?: string;
  latitude?: number;
  longitude?: number;
  modalities?: VenueModality[];
  initialHourlyPrice?: number;
  hasLighting?: boolean;
  isCovered?: boolean;
  hasParking?: boolean;
  hasShowers?: boolean;
  whatsapp?: string;
  phone?: string;
  openingHoursSummary?: string;
  surfaceType?: string;
  confirmNotDuplicate?: boolean;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 10, windowMs: 60000, keyPrefix: "createCommLoc"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "createCommunityLocation",
      city: req.data?.city,
      state: req.data?.state,
      confirmNotDuplicate: req.data?.confirmNotDuplicate === true,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", ERROR_MSGS.BODY_INVALID);
    }

    const uid = request.auth.uid;
    const name = requireNonEmptyString(request.data.name, "name").slice(0, 120);
    if (name.length < 3) {
      throw new HttpsError("invalid-argument", "name deve ter ao menos 3 caracteres.");
    }
    const city = requireNonEmptyString(request.data.city, "city").slice(0, 100);
    const state = requireNonEmptyString(request.data.state, "state").toUpperCase().slice(0, 40);
    const address = optionalTrimmed(request.data.address, 200);
    const neighborhood = optionalTrimmed(request.data.neighborhood, 100);
    const openingHoursSummary = optionalTrimmed(request.data.openingHoursSummary, 120);
    const surfaceType = optionalTrimmed(request.data.surfaceType, 80);
    const {latitude, longitude} = parseOptionalLatLng(
      request.data.latitude,
      request.data.longitude
    );
    const modalities = parseModalities(request.data.modalities);
    const initialHourlyPrice = parseOptionalBoundedNumber(
      request.data.initialHourlyPrice,
      "initialHourlyPrice",
      MIN_HOURLY_PRICE,
      MAX_HOURLY_PRICE
    );
    const whatsapp = request.data.whatsapp ?
      requireValidPhoneBr(request.data.whatsapp, "whatsapp") :
      null;
    const phone = request.data.phone ?
      requireValidPhoneBr(request.data.phone, "phone") :
      null;
    const confirmNotDuplicate = request.data.confirmNotDuplicate === true;

    const existingCandidates = await loadDuplicateScanCandidates(city);
    const duplicateCandidates = findDuplicateCandidates(
      {
        name,
        city,
        state,
        latitude,
        longitude,
        phone,
        whatsapp,
      },
      existingCandidates
    );

    if (duplicateCandidates.length > 0 && !confirmNotDuplicate) {
      return {
        created: false,
        duplicateFound: true,
        locationId: null,
        communityStatus: null,
        duplicateCandidates,
      };
    }

    const locRef = db().collection("locations").doc();
    const now = new Date();
    const nowIso = now.toISOString();
    const initialPricing =
      initialHourlyPrice !== null ?
        aggregateCommunityPricing(
          [
            {
              userId: uid,
              modality: modalities[0],
              timeSlot: "WEEKDAY_NIGHT",
              hourlyPrice: initialHourlyPrice,
              perPlayerPrice: null,
              hasCheckinEvidence: false,
              contributorTrustScore: await getContributorTrustScore(uid),
              reportedAt: now,
            },
          ],
          now
        ) :
        null;

    const locDoc: Record<string, unknown> = {
      name,
      city,
      city_normalized: normalizeLocationCompareText(city),
      state,
      ...(address ? {address} : {}),
      ...(neighborhood ? {neighborhood} : {}),
      ...(latitude !== null && longitude !== null ? {latitude, longitude} : {}),
      modalities,
      ...(typeof request.data.hasLighting === "boolean" ?
        {has_lighting: request.data.hasLighting} :
        {}),
      ...(typeof request.data.isCovered === "boolean" ?
        {is_covered: request.data.isCovered} :
        {}),
      ...(typeof request.data.hasParking === "boolean" ?
        {has_parking: request.data.hasParking} :
        {}),
      ...(typeof request.data.hasShowers === "boolean" ?
        {has_showers: request.data.hasShowers} :
        {}),
      ...(whatsapp ? {whatsapp} : {}),
      ...(phone ? {phone} : {}),
      ...(openingHoursSummary ? {opening_hours_summary: openingHoursSummary} : {}),
      ...(surfaceType ? {surface_type: surfaceType} : {}),
      is_active: true,
      owner_id: null,
      created_by: uid,
      publication_status: "PUBLISHED",
      community_status: "COMMUNITY_DRAFT" as CommunityVenueStatus,
      community_contributors_count: 1,
      community_validations_count: 0,
      community_verified_count: 0,
      games_count: 0,
      reviews_count: 0,
      has_active_ownership_claim: false,
      freshness_status: "FRESH",
      freshness_score: 100,
      last_community_verified_at: FieldValue.serverTimestamp(),
      external_data: {
        source: "community_created",
        created_by: uid,
        created_at: nowIso,
      },
      created_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    };

    const completeness = computeLocationCompletenessScore(locDoc, []);
    const intelligenceScore = computeCommunityIntelligenceScore({
      completenessScore: completeness.score,
      freshnessScore: 100,
      pricingSampleCount: initialPricing ? initialPricing.sample_count : 0,
      pricingConfidenceScore: initialPricing ? initialPricing.confidence_score : 0,
      validationsCount: 0,
      distinctContributors: 1,
      scheduledGamesCount: 0,
      reviewsCount: 0,
      communityStatus: "COMMUNITY_DRAFT",
    });

    locDoc.profile_completeness_score = completeness.score;
    locDoc.profile_completeness_missing = completeness.missingKeys;
    locDoc.community_intelligence_score = intelligenceScore;
    if (initialPricing) {
      locDoc.community_pricing = {
        ...initialPricing,
        updated_at: FieldValue.serverTimestamp(),
      };
    }

    await locRef.set(locDoc);

    if (initialHourlyPrice !== null) {
      const contributorSnapshot = await getContributorSnapshot(uid);
      await locRef.collection(PRICE_REPORTS_SUBCOLLECTION).doc().set({
        location_id: locRef.id,
        reporter_uid: uid,
        user_id: uid,
        contributor_tier: contributorSnapshot.tier,
        modality: modalities[0],
        time_slot: "WEEKDAY_NIGHT",
        hourly_price: initialHourlyPrice,
        per_player_price: null,
        players_estimate: DEFAULT_PLAYERS_BY_MODALITY[modalities[0]],
        has_checkin_evidence: false,
        contributor_trust_score: contributorSnapshot.trustScore,
        notes: "Preço inicial informado na criação comunitária.",
        reported_at: FieldValue.serverTimestamp(),
        created_at: FieldValue.serverTimestamp(),
      });
    }

    const contributorStats = await updateContributorStats(uid, {
      pointsDelta: POINTS_CREATE_VENUE + (initialHourlyPrice !== null ? POINTS_PRICE_REPORT : 0),
      venuesCreatedDelta: 1,
      pricesReportedDelta: initialHourlyPrice !== null ? 1 : 0,
    });

    const xpSummary = await safeAwardContributorXp({
      uid,
      action: "VENUE_CREATE",
      eventId: locRef.id,
      locationId: locRef.id,
      rawXp:
        CONTRIBUTOR_XP_ACTIONS.VENUE_CREATE +
        (initialHourlyPrice !== null ? CONTRIBUTOR_XP_ACTIONS.PRICE_REPORT : 0),
      reason: "Criação de quadra comunitária",
    });

    return {
      created: true,
      duplicateFound: duplicateCandidates.length > 0,
      locationId: locRef.id,
      communityStatus: "COMMUNITY_DRAFT" as CommunityVenueStatus,
      duplicateCandidates,
      contributorStats,
      ...xpSummary,
    };
  }
);

/**
 * Callable 2: Submits a price report (hourly and/or per-player) by modality & time slot,
 * recomputes community_pricing using IQR/MAD outlier rejection + recency decay +
 * 2x GPS check-in weight + contributor trust weight, and updates contributor stats.
 */
export const submitLocationPriceReport = secureCallable<{
  locationId: string;
  modality: VenueModality;
  timeSlot: PriceTimeSlot;
  hourlyPrice?: number;
  perPlayerPrice?: number;
  playersEstimate?: number;
  notes?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 20, windowMs: 60000, keyPrefix: "locPriceReport"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "submitLocationPriceReport",
      locationId: req.data?.locationId,
      modality: req.data?.modality,
      timeSlot: req.data?.timeSlot,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", ERROR_MSGS.BODY_INVALID);
    }

    const uid = request.auth.uid;
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const modality = requireEnum(request.data.modality, VENUE_MODALITIES, "modality");
    const timeSlot = requireEnum(request.data.timeSlot, PRICE_TIME_SLOTS, "timeSlot");
    const hourlyInput = parseOptionalBoundedNumber(
      request.data.hourlyPrice,
      "hourlyPrice",
      MIN_HOURLY_PRICE,
      MAX_HOURLY_PRICE
    );
    const perPlayerInput = parseOptionalBoundedNumber(
      request.data.perPlayerPrice,
      "perPlayerPrice",
      MIN_PER_PLAYER_PRICE,
      MAX_PER_PLAYER_PRICE
    );
    if (hourlyInput === null && perPlayerInput === null) {
      throw new HttpsError(
        "invalid-argument",
        "Informe hourlyPrice ou perPlayerPrice."
      );
    }

    const playersEstimateRaw = parseOptionalBoundedNumber(
      request.data.playersEstimate,
      "playersEstimate",
      MIN_PLAYERS_ESTIMATE,
      MAX_PLAYERS_ESTIMATE
    );
    const playersEstimate = Math.round(
      playersEstimateRaw ?? DEFAULT_PLAYERS_BY_MODALITY[modality]
    );
    const notes = optionalTrimmed(request.data.notes, 300);

    const derivedHourly =
      hourlyInput !== null ?
        hourlyInput :
        round2(clamp((perPlayerInput as number) * playersEstimate, MIN_HOURLY_PRICE, MAX_HOURLY_PRICE));
    const derivedPerPlayer =
      perPlayerInput !== null ?
        perPlayerInput :
        round2(derivedHourly / playersEstimate);

    const {locRef, locData} = await getExistingLocation(locationId);
    const [hasCheckinEvidence, contributorSnapshot, scheduledGamesCount] =
      await Promise.all([
        hasUserCheckinEvidence(uid, locationId),
        getContributorSnapshot(uid),
        countScheduledGamesSignal(locationId),
      ]);
    const contributorTrustScore = contributorSnapshot.trustScore;

    const now = new Date();
    const weight = computeSampleWeight({
      reportedAt: now,
      hasCheckinEvidence,
      contributorTrustScore,
      now,
    });

    const reportRef = locRef.collection(PRICE_REPORTS_SUBCOLLECTION).doc();
    await reportRef.set({
      location_id: locationId,
      reporter_uid: uid,
      user_id: uid,
      contributor_tier: contributorSnapshot.tier,
      modality,
      time_slot: timeSlot,
      hourly_price: derivedHourly,
      per_player_price: derivedPerPlayer,
      players_estimate: playersEstimate,
      has_checkin_evidence: hasCheckinEvidence,
      contributor_trust_score: contributorTrustScore,
      weight,
      notes,
      reported_at: FieldValue.serverTimestamp(),
      created_at: FieldValue.serverTimestamp(),
    });

    const reportsSnap = await locRef
      .collection(PRICE_REPORTS_SUBCOLLECTION)
      .limit(MAX_PRICE_REPORTS_FOR_AGGREGATION)
      .get();

    const samples: PriceReportSample[] = [];
    const distinctUsers = new Set<string>([uid]);
    for (const doc of reportsSnap.docs) {
      const data = doc.data();
      const userId =
        typeof data.reporter_uid === "string" ?
          data.reporter_uid :
          typeof data.user_id === "string" ?
            data.user_id :
            "";
      if (userId) distinctUsers.add(userId);
      const hp = typeof data.hourly_price === "number" ? data.hourly_price : NaN;
      if (!Number.isFinite(hp) || hp <= 0) continue;
      const mod = (VENUE_MODALITIES as readonly string[]).includes(String(data.modality)) ?
        (data.modality as VenueModality) :
        "SOCIETY";
      const slot = (PRICE_TIME_SLOTS as readonly string[]).includes(String(data.time_slot)) ?
        (data.time_slot as PriceTimeSlot) :
        "WEEKDAY_NIGHT";
      samples.push({
        id: doc.id,
        userId,
        modality: mod,
        timeSlot: slot,
        hourlyPrice: hp,
        perPlayerPrice: typeof data.per_player_price === "number" ? data.per_player_price : null,
        hasCheckinEvidence: data.has_checkin_evidence === true,
        contributorTrustScore:
          typeof data.contributor_trust_score === "number" ? data.contributor_trust_score : 50,
        reportedAt: toDateOrNull(data.reported_at) ?? toDateOrNull(data.created_at) ?? now,
      });
    }

    const communityPricing = aggregateCommunityPricing(samples, now);
    const validationsCount =
      typeof locData.community_validations_count === "number" ?
        locData.community_validations_count :
        0;
    const prevContributors =
      typeof locData.community_contributors_count === "number" ?
        locData.community_contributors_count :
        0;
    const contributorsCount = Math.max(prevContributors, distinctUsers.size);
    const communityStatus = resolveCommunityStatus(locData.community_status);

    const metrics = await computeLocationIntelligenceMetrics(locationId, locData, {
      pricingSampleCount: communityPricing?.sample_count ?? 0,
      pricingConfidenceScore: communityPricing?.confidence_score ?? 0,
      validationsCount,
      distinctContributors: contributorsCount,
      scheduledGamesCount,
      lastActivityAt: now,
      communityStatus,
    });

    await locRef.update({
      ...(communityPricing ?
        {
          community_pricing: {
            ...communityPricing,
            updated_at: FieldValue.serverTimestamp(),
          },
        } :
        {}),
      community_intelligence_score: metrics.intelligenceScore,
      freshness_score: metrics.freshnessScore,
      freshness_status: "FRESH",
      community_contributors_count: contributorsCount,
      last_community_verified_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    });

    const pointsAwarded = POINTS_PRICE_REPORT + (hasCheckinEvidence ? POINTS_CHECKIN_BONUS : 0);
    const contributorStats = await updateContributorStats(uid, {
      pointsDelta: pointsAwarded,
      pricesReportedDelta: 1,
      checkinBackedDelta: hasCheckinEvidence ? 1 : 0,
    });

    const xpSummary = await safeAwardContributorXp({
      uid,
      action: "PRICE_REPORT",
      eventId: reportRef.id,
      locationId,
      rawXp:
        CONTRIBUTOR_XP_ACTIONS.PRICE_REPORT +
        (hasCheckinEvidence ? CONTRIBUTOR_XP_ACTIONS.PRICE_REPORT_CHECKIN_BONUS : 0),
      reason: hasCheckinEvidence ?
        "Relato de preço com check-in validado" :
        "Relato de preço comunitário",
    });

    return {
      reportId: reportRef.id,
      locationId,
      hasCheckinEvidence,
      weight,
      communityPricing,
      communityIntelligenceScore: metrics.intelligenceScore,
      freshnessScore: metrics.freshnessScore,
      pointsAwarded,
      contributorStats,
      ...xpSummary,
    };
  }
);

/**
 * Callable 3: Multi-signal cross-validation for venue attributes.
 * Combines contributor trust, GPS check-in 2x weight, and real scheduled game signals.
 * Auto-applies consensus updates, recalculates intelligence/freshness scores,
 * and auto-promotes COMMUNITY_DRAFT -> COMMUNITY_VERIFIED when threshold is met.
 */
export const submitLocationCrossValidation = secureCallable<{
  locationId: string;
  attribute: CrossValidationAttribute;
  vote: CrossValidationVote;
  suggestedValue?: unknown;
  notes?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "locCrossVal"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "submitLocationCrossValidation",
      locationId: req.data?.locationId,
      attribute: req.data?.attribute,
      vote: req.data?.vote,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", ERROR_MSGS.BODY_INVALID);
    }

    const uid = request.auth.uid;
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const attribute = requireEnum(
      request.data.attribute,
      CROSS_VALIDATION_ATTRIBUTES,
      "attribute"
    );
    const voteRaw = requireNonEmptyString(request.data.vote, "vote").toUpperCase();
    if (voteRaw !== "CONFIRM" && voteRaw !== "REJECT") {
      throw new HttpsError("invalid-argument", "vote deve ser CONFIRM ou REJECT.");
    }
    const vote = voteRaw as CrossValidationVote;
    const suggestedValue = normalizeCrossValidationSuggestedValue(
      attribute,
      request.data.suggestedValue
    );
    const notes = optionalTrimmed(request.data.notes, 300);

    const {locRef, locData} = await getExistingLocation(locationId);
    const [hasCheckinEvidence, contributorSnapshot, scheduledGamesCount] =
      await Promise.all([
        hasUserCheckinEvidence(uid, locationId),
        getContributorSnapshot(uid),
        countScheduledGamesSignal(locationId),
      ]);
    const contributorTrustScore = contributorSnapshot.trustScore;

    const hasScheduledGameSignal = scheduledGamesCount > 0;
    const weight = computeCrossValidationWeight({
      hasCheckinEvidence,
      hasScheduledGameSignal,
      contributorTrustScore,
    });

    const now = new Date();
    const nowIso = now.toISOString();
    const validationId = `${uid}_${attribute}`;
    const validationRef = locRef.collection(CROSS_VALIDATIONS_SUBCOLLECTION).doc(validationId);
    const existingValidationSnap = await validationRef.get();

    await validationRef.set(
      {
        location_id: locationId,
        validator_uid: uid,
        user_id: uid,
        contributor_tier: contributorSnapshot.tier,
        attribute,
        vote,
        suggested_value: suggestedValue,
        has_checkin_evidence: hasCheckinEvidence,
        has_scheduled_game_signal: hasScheduledGameSignal,
        contributor_trust_score: contributorTrustScore,
        weight,
        consensus_status: "PENDING" as ConsensusStatus,
        notes,
        ...(existingValidationSnap.exists ? {} : {created_at: FieldValue.serverTimestamp()}),
        validated_at: FieldValue.serverTimestamp(),
        updated_at: FieldValue.serverTimestamp(),
      },
      {merge: true}
    );

    const allValidationsSnap = await locRef
      .collection(CROSS_VALIDATIONS_SUBCOLLECTION)
      .limit(MAX_CROSS_VALIDATIONS_FOR_SCORING)
      .get();

    let confirmWeight = 0;
    let rejectWeight = 0;
    const distinctValidators = new Set<string>();
    const attrWeights = new Map<string, {confirm: number; reject: number}>();
    let winningSuggestedValue: unknown = null;
    let winningSuggestedWeight = -1;

    for (const doc of allValidationsSnap.docs) {
      const data = doc.data();
      const vUser =
        typeof data.validator_uid === "string" ?
          data.validator_uid :
          typeof data.user_id === "string" ?
            data.user_id :
            "";
      const vAttr = typeof data.attribute === "string" ? data.attribute : "";
      const vVote = data.vote;
      const vWeight = typeof data.weight === "number" && Number.isFinite(data.weight) ? data.weight : 1;

      if (vUser) distinctValidators.add(vUser);
      const bucket = attrWeights.get(vAttr) ?? {confirm: 0, reject: 0};
      if (vVote === "CONFIRM") bucket.confirm += vWeight;
      if (vVote === "REJECT") bucket.reject += vWeight;
      attrWeights.set(vAttr, bucket);

      if (vAttr === attribute) {
        if (vVote === "CONFIRM") {
          confirmWeight += vWeight;
          if (data.suggested_value !== undefined && data.suggested_value !== null && vWeight > winningSuggestedWeight) {
            winningSuggestedValue = data.suggested_value;
            winningSuggestedWeight = vWeight;
          }
        } else if (vVote === "REJECT") {
          rejectWeight += vWeight;
        }
      }
    }

    confirmWeight = round2(confirmWeight);
    rejectWeight = round2(rejectWeight);
    const consensusStatus = evaluateAttributeConsensus(confirmWeight, rejectWeight);

    await validationRef.update({
      consensus_status: consensusStatus,
      updated_at: FieldValue.serverTimestamp(),
    });

    let confirmedAttributesCount = 0;
    for (const bucket of attrWeights.values()) {
      if (evaluateAttributeConsensus(bucket.confirm, bucket.reject) === "AUTO_APPROVED") {
        confirmedAttributesCount += 1;
      }
    }

    const updatePayload: Record<string, unknown> = {
      community_validations_count: allValidationsSnap.size,
      community_contributors_count: Math.max(
        typeof locData.community_contributors_count === "number" ? locData.community_contributors_count : 0,
        distinctValidators.size
      ),
      last_community_verified_at: FieldValue.serverTimestamp(),
      freshness_status: "FRESH",
      updated_at: FieldValue.serverTimestamp(),
    };

    let appliedFieldUpdate = false;
    let mergedLocData: FirebaseFirestore.DocumentData = {...locData};
    const targetField = ATTRIBUTE_TO_LOCATION_FIELD[attribute];

    if (
      consensusStatus === "AUTO_APPROVED" &&
      targetField &&
      winningSuggestedValue !== null &&
      winningSuggestedValue !== undefined
    ) {
      updatePayload[targetField] = winningSuggestedValue;
      updatePayload[`external_data.field_provenance.${targetField}`] = {
        source: "community_consensus",
        attribute,
        confirm_weight: confirmWeight,
        reject_weight: rejectWeight,
        updated_at: nowIso,
      };
      mergedLocData = {...mergedLocData, [targetField]: winningSuggestedValue};
      appliedFieldUpdate = true;
    }

    const currentStatus = resolveCommunityStatus(locData.community_status);
    const pricingObj = isRecord(locData.community_pricing) ? locData.community_pricing : null;
    const pricingSampleCount =
      pricingObj && typeof pricingObj.sample_count === "number" ? pricingObj.sample_count : 0;
    const pricingConfidenceScore =
      pricingObj && typeof pricingObj.confidence_score === "number" ? pricingObj.confidence_score : 0;

    const initialMetrics = await computeLocationIntelligenceMetrics(locationId, mergedLocData, {
      pricingSampleCount,
      pricingConfidenceScore,
      validationsCount: allValidationsSnap.size,
      distinctContributors: distinctValidators.size,
      scheduledGamesCount,
      lastActivityAt: now,
      communityStatus: currentStatus,
    });

    const promotedToVerified = shouldPromoteCommunityDraftToVerified({
      currentStatus,
      validationCount: allValidationsSnap.size,
      distinctValidators: distinctValidators.size,
      confirmedAttributesCount,
      hasScheduledGameSignal,
      intelligenceScore: initialMetrics.intelligenceScore,
    });

    const nextStatus: CommunityVenueStatus = promotedToVerified ?
      "COMMUNITY_VERIFIED" :
      currentStatus;
    let finalIntelligenceScore = initialMetrics.intelligenceScore;

    if (promotedToVerified) {
      updatePayload.community_status = "COMMUNITY_VERIFIED";
      updatePayload.community_verified_at = FieldValue.serverTimestamp();
      finalIntelligenceScore = computeCommunityIntelligenceScore({
        completenessScore: initialMetrics.completenessScore,
        freshnessScore: initialMetrics.freshnessScore,
        pricingSampleCount,
        pricingConfidenceScore,
        validationsCount: allValidationsSnap.size,
        distinctContributors: distinctValidators.size,
        scheduledGamesCount,
        reviewsCount:
          typeof locData.reviews_count === "number" ? Math.max(0, locData.reviews_count) : 0,
        communityStatus: "COMMUNITY_VERIFIED",
      });
    }

    updatePayload.community_intelligence_score = finalIntelligenceScore;
    updatePayload.freshness_score = initialMetrics.freshnessScore;
    updatePayload.profile_completeness_score = initialMetrics.completenessScore;

    await locRef.update(updatePayload);

    const pointsAwarded =
      POINTS_CROSS_VALIDATION +
      (hasCheckinEvidence ? POINTS_VALIDATION_CHECKIN_BONUS : 0) +
      (consensusStatus === "AUTO_APPROVED" ? POINTS_CONSENSUS_BONUS : 0);

    const contributorStats = await updateContributorStats(uid, {
      pointsDelta: pointsAwarded,
      validationsCountDelta: 1,
      accurateValidationsDelta: consensusStatus === "AUTO_APPROVED" ? 1 : 0,
      rejectedValidationsDelta: consensusStatus === "REJECTED" ? 1 : 0,
      checkinBackedDelta: hasCheckinEvidence ? 1 : 0,
    });

    const xpSummary = await safeAwardContributorXp({
      uid,
      action: "CROSS_VALIDATION_VOTE",
      eventId: validationId,
      locationId,
      rawXp:
        CONTRIBUTOR_XP_ACTIONS.CROSS_VALIDATION_VOTE +
        (hasCheckinEvidence ? CONTRIBUTOR_XP_ACTIONS.CROSS_VALIDATION_CHECKIN_BONUS : 0) +
        (consensusStatus === "AUTO_APPROVED" ?
          CONTRIBUTOR_XP_ACTIONS.CROSS_VALIDATION_CONSENSUS_BONUS :
          0),
      reason: `Validação cruzada (${attribute})`,
    });

    return {
      validationId,
      locationId,
      attribute,
      vote,
      hasCheckinEvidence,
      hasScheduledGameSignal,
      weight,
      confirmWeight,
      rejectWeight,
      consensusStatus,
      appliedFieldUpdate,
      promotedToVerified,
      communityStatus: nextStatus,
      communityIntelligenceScore: finalIntelligenceScore,
      freshnessScore: initialMetrics.freshnessScore,
      pointsAwarded,
      contributorStats,
      ...xpSummary,
    };
  }
);

/**
 * Callable 4: Returns Top Contributors leaderboard, Top Reliable/Complete Venues,
 * and Venues Needing Community Help (highest impact missing info).
 */
export const getVenueIntelligenceRankings = secureCallable<{
  city?: string;
  state?: string;
  limit?: number;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "venueIntelRank"},
    enableAuditLog: false,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const data = isRecord(request.data) ? request.data : {};
    const cityFilter = optionalTrimmed(data.city, 100);
    const stateFilter = optionalTrimmed(data.state, 40)?.toUpperCase() ?? null;
    const limit = boundedInteger(data.limit, 10, 1, 50);

    const contributorsSnap = await db()
      .collection(CONTRIBUTOR_STATS_COLLECTION)
      .orderBy("points", "desc")
      .limit(limit)
      .get();

    const topContributors = contributorsSnap.docs.map((doc) => {
      const d = doc.data();
      return {
        uid: doc.id,
        displayName: typeof d.display_name === "string" ? d.display_name : null,
        photoUrl: typeof d.photo_url === "string" ? d.photo_url : null,
        trustScore: typeof d.trust_score === "number" ? d.trust_score : 50,
        tier: (CONTRIBUTOR_TIERS as readonly string[]).includes(String(d.tier)) ?
          (d.tier as ContributorTier) :
          "OLHEIRO",
        points: typeof d.points === "number" ? d.points : 0,
        accuracyRate: typeof d.accuracy_rate === "number" ? d.accuracy_rate : 1,
        venuesCreated: typeof d.venues_created === "number" ? d.venues_created : 0,
        pricesReported: typeof d.prices_reported === "number" ? d.prices_reported : 0,
        validationsCount: typeof d.validations_count === "number" ? d.validations_count : 0,
      };
    });

    let locationsQuery: FirebaseFirestore.Query = db().collection("locations");
    if (cityFilter) {
      locationsQuery = locationsQuery.where("city", "==", cityFilter);
    } else if (stateFilter) {
      locationsQuery = locationsQuery.where("state", "==", stateFilter);
    }
    const locationsSnap = await locationsQuery.limit(MAX_DUPLICATE_SCAN_DOCS).get();

    const normalizedCityFilter = cityFilter ? normalizeLocationCompareText(cityFilter) : null;
    const filteredDocs = locationsSnap.docs.filter((doc) => {
      const d = doc.data();
      if (d.is_active === false) return false;
      if (normalizedCityFilter && normalizeLocationCompareText(d.city) !== normalizedCityFilter) {
        return false;
      }
      if (stateFilter && typeof d.state === "string" && d.state.toUpperCase() !== stateFilter) {
        return false;
      }
      return true;
    });

    const mappedVenues = filteredDocs.map((doc) => {
      const d = doc.data();
      const missing = computeMissingInfoImpact(d);
      const pricing = isRecord(d.community_pricing) ? d.community_pricing : null;
      const intelligenceScore =
        typeof d.community_intelligence_score === "number" ?
          d.community_intelligence_score :
          0;
      const profileCompletenessScore =
        typeof d.profile_completeness_score === "number" ?
          d.profile_completeness_score :
          0;
      const sampleCount =
        pricing && typeof pricing.sample_count === "number" ?
          pricing.sample_count :
          0;
      return {
        locationId: doc.id,
        name: typeof d.name === "string" ? d.name : doc.id,
        city: typeof d.city === "string" ? d.city : "",
        state: typeof d.state === "string" ? d.state : "",
        communityStatus: resolveCommunityStatus(d.community_status),
        communityIntelligenceScore: intelligenceScore,
        intelligenceScore,
        profileCompletenessScore,
        sampleCount,
        freshnessScore: typeof d.freshness_score === "number" ? d.freshness_score : 0,
        medianHourlyPrice:
          pricing && typeof pricing.median_hourly === "number" ?
            pricing.median_hourly :
            null,
        contributorsCount:
          typeof d.community_contributors_count === "number" ?
            d.community_contributors_count :
            0,
        gamesCount: typeof d.games_count === "number" ? d.games_count : 0,
        reviewsCount: typeof d.reviews_count === "number" ? d.reviews_count : 0,
        missingFields: missing.missingFields,
        impactScore: missing.impactScore,
      };
    });

    const topVenues = [...mappedVenues]
      .sort((a, b) => b.intelligenceScore - a.intelligenceScore || b.freshnessScore - a.freshnessScore)
      .slice(0, limit);

    const venuesNeedingHelp = mappedVenues
      .filter((venue) => venue.missingFields.length > 0)
      .sort((a, b) => b.impactScore - a.impactScore || b.gamesCount - a.gamesCount)
      .slice(0, limit);

    return {
      topContributors,
      topVenues,
      venuesNeedingHelp,
      generatedAtIso: new Date().toISOString(),
    };
  }
);

/**
 * Callable 5: Submits a structured venue ownership claim with traction snapshot,
 * masked CNPJ handling (never stores plaintext CNPJ), audit log, admin notification,
 * and pre-formatted email/WhatsApp contact URLs.
 */
export const submitLocationOwnershipClaim = secureCallable<{
  locationId: string;
  ownerName: string;
  role: OwnershipClaimRole;
  phone: string;
  email: string;
  cnpj?: string;
  proofNote?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 5, windowMs: 60000, keyPrefix: "locOwnerClaim"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "submitLocationOwnershipClaim",
      locationId: req.data?.locationId,
      role: req.data?.role,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", ERROR_MSGS.BODY_INVALID);
    }

    const uid = request.auth.uid;
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const ownerName = requireNonEmptyString(request.data.ownerName, "ownerName").slice(0, 120);
    const role = requireEnum(request.data.role, OWNERSHIP_CLAIM_ROLES, "role");
    const phone = requireValidPhoneBr(request.data.phone, "phone");
    const email = requireValidEmail(request.data.email);
    const proofNote = optionalTrimmed(request.data.proofNote, 1000);

    let cnpjMasked: string | null = null;
    const rawCnpj = optionalTrimmed(request.data.cnpj, 32);
    if (rawCnpj) {
      if (!isValidCnpj(rawCnpj)) {
        throw new HttpsError("invalid-argument", "CNPJ inválido.");
      }
      // Never persist or log plaintext CNPJ in Firestore.
      cnpjMasked = maskCnpj(rawCnpj);
    }

    const {locRef, locData} = await getExistingLocation(locationId);
    const scheduledGamesCount =
      typeof locData.games_count === "number" && Number.isFinite(locData.games_count) ?
        Math.max(0, locData.games_count) :
        await countScheduledGamesSignal(locationId);

    const tractionSnapshot: TractionSnapshot = {
      gamesCount: scheduledGamesCount,
      reviewsCount:
        typeof locData.reviews_count === "number" && Number.isFinite(locData.reviews_count) ?
          Math.max(0, locData.reviews_count) :
          0,
      contributorsCount:
        typeof locData.community_contributors_count === "number" &&
        Number.isFinite(locData.community_contributors_count) ?
          Math.max(0, locData.community_contributors_count) :
          0,
      intelligenceScore:
        typeof locData.community_intelligence_score === "number" &&
        Number.isFinite(locData.community_intelligence_score) ?
          Math.max(0, locData.community_intelligence_score) :
          0,
    };

    const venueName =
      typeof locData.name === "string" && locData.name.trim() ?
        locData.name.trim() :
        locationId;

    const claimRef = db().collection(OWNERSHIP_CLAIMS_COLLECTION).doc();
    await claimRef.set({
      location_id: locationId,
      location_name: venueName,
      claimant_uid: uid,
      owner_name: ownerName,
      role,
      phone,
      email,
      cnpj_masked: cnpjMasked,
      proof_note: proofNote,
      status: "PENDING_REVIEW" as OwnershipClaimStatus,
      traction_snapshot: {
        games_count: tractionSnapshot.gamesCount,
        reviews_count: tractionSnapshot.reviewsCount,
        contributors_count: tractionSnapshot.contributorsCount,
        intelligence_score: tractionSnapshot.intelligenceScore,
      },
      support_email: SUPPORT_EMAIL,
      created_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    });

    await locRef.update({
      has_active_ownership_claim: true,
      updated_at: FieldValue.serverTimestamp(),
    });

    await Promise.all([
      locRef.collection("audit_logs").doc().set({
        action: "LOCATION_OWNERSHIP_CLAIM_SUBMITTED",
        claim_id: claimRef.id,
        actor_user_id: uid,
        role,
        created_at: FieldValue.serverTimestamp(),
      }),
      db().collection("audit_logs").add({
        action: "LOCATION_OWNERSHIP_CLAIM_SUBMITTED",
        target_location_id: locationId,
        claim_id: claimRef.id,
        actor_user_id: uid,
        role,
        created_at: FieldValue.serverTimestamp(),
      }),
      db().collection(ADMIN_NOTIFICATIONS_COLLECTION).add({
        type: "LOCATION_OWNERSHIP_CLAIM",
        location_id: locationId,
        location_name: venueName,
        claim_id: claimRef.id,
        claimant_uid: uid,
        owner_name: ownerName,
        role,
        status: "UNREAD",
        created_at: FieldValue.serverTimestamp(),
      }).catch(() => undefined),
    ]);

    const contactInfo = buildOwnershipClaimContactInfo({
      locationId,
      venueName,
      ownerName,
      role,
      phone,
      email,
      cnpjMasked,
      tractionSnapshot,
      supportWhatsappNumber: process.env.SUPPORT_WHATSAPP_NUMBER,
    });

    return {
      claimId: claimRef.id,
      locationId,
      status: "PENDING_REVIEW" as OwnershipClaimStatus,
      tractionSnapshot,
      ...contactInfo,
    };
  }
);

/**
 * Callable 6: Post-game 10-second venue mission (Phase 2).
 * Allows confirmed players / game owner of a FINISHED match to validate
 * lighting, price accuracy, and pitch quality with 2x physical check-in weight.
 */
export const submitPostGameVenueMission = secureCallable<{
  gameId: string;
  locationId: string;
  lightingGood?: boolean;
  priceStillAccurate?: boolean;
  hourlyPrice?: number;
  surfaceQuality?: number;
  notes?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 10, windowMs: 60000, keyPrefix: "postGameMission"},
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const {data} = request;
    if (!isRecord(data)) {
      throw new HttpsError("invalid-argument", ERROR_MSGS.BODY_INVALID);
    }
    const uid = request.auth.uid;

    const gameId = requireSafeDocId(data.gameId, "gameId");
    const locationId = requireSafeDocId(data.locationId, "locationId");
    const lightingGood =
      typeof data.lightingGood === "boolean" ? data.lightingGood : null;
    const priceStillAccurate =
      typeof data.priceStillAccurate === "boolean" ? data.priceStillAccurate : null;
    const hourlyPrice = parseOptionalBoundedNumber(
      data.hourlyPrice,
      "hourlyPrice",
      MIN_HOURLY_PRICE,
      MAX_HOURLY_PRICE
    );
    const surfaceQuality = parseOptionalBoundedNumber(
      data.surfaceQuality,
      "surfaceQuality",
      1,
      5
    );
    const notes = optionalTrimmed(data.notes, 240);

    if (
      lightingGood === null &&
      priceStillAccurate === null &&
      surfaceQuality === null &&
      hourlyPrice === null
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Responda pelo menos uma pergunta da missão pós-jogo."
      );
    }

    const gameSnap = await db().collection("games").doc(gameId).get();
    if (!gameSnap.exists) {
      throw new HttpsError("not-found", "Jogo não encontrado.");
    }
    const gameData = gameSnap.data() || {};
    if (String(gameData.status || "") !== "FINISHED") {
      throw new HttpsError(
        "failed-precondition",
        "A missão pós-jogo só fica disponível após o fim da partida."
      );
    }

    const isOwner = gameData.owner_id === uid || gameData.ownerId === uid;
    if (!isOwner) {
      const confSnap = await db()
        .collection("confirmations")
        .where("game_id", "==", gameId)
        .where("user_id", "==", uid)
        .limit(1)
        .get();
      if (confSnap.empty) {
        throw new HttpsError(
          "permission-denied",
          "Apenas jogadores confirmados ou o organizador podem enviar a missão desta partida."
        );
      }
    }

    const {locRef} = await getExistingLocation(locationId);
    const missionId = `mission_${gameId}_${uid}`;
    const validationRef = locRef.collection(CROSS_VALIDATIONS_SUBCOLLECTION).doc(missionId);
    const existingMission = await validationRef.get();
    if (existingMission.exists) {
      return {
        alreadySubmitted: true,
        missionId,
        locationId,
        xp_awarded: 0,
        daily_cap_reached: false,
        unlocked_badges: [] as string[],
        weekly_streak: 0,
        weekly_streak_bonus: 0,
      };
    }

    const now = FieldValue.serverTimestamp();
    await validationRef.set({
      id: missionId,
      location_id: locationId,
      game_id: gameId,
      user_id: uid,
      source: "POST_GAME_MISSION",
      attribute: "lighting",
      vote: lightingGood === false ? "REJECT" : "CONFIRM",
      lighting_good: lightingGood,
      price_still_accurate: priceStillAccurate,
      suggested_hourly_price: hourlyPrice,
      surface_quality: surfaceQuality,
      notes,
      has_checkin_evidence: true,
      weight: 2,
      created_at: now,
    });

    await locRef.update({
      freshness_status: "FRESH",
      last_community_verified_at: now,
      updated_at: now,
    });

    await updateContributorStats(uid, {
      pointsDelta: CONTRIBUTOR_XP_ACTIONS.POST_GAME_MISSION ?? 25,
      validationsCountDelta: 1,
      checkinBackedDelta: 1,
    });

    const xpSummary = await safeAwardContributorXp({
      uid,
      action: "POST_GAME_MISSION",
      eventId: gameId,
      locationId,
      rawXp: CONTRIBUTOR_XP_ACTIONS.POST_GAME_MISSION ?? 25,
      reason: "Missão pós-jogo de validação da quadra (10s)",
    });

    return {
      alreadySubmitted: false,
      missionId,
      locationId,
      ...xpSummary,
    };
  }
);

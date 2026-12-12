import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {HttpsError} from "firebase-functions/v2/https";
import {db} from "../_db";
import {ERROR_MSGS} from "../error-messages";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {isRecord, requireSafeDocId} from "../validation/guards";
import {
  ALLOWED_FOOTWEAR_TYPES,
  AllowedFootwear,
  computeLocationCompletenessScore,
  getExistingLocation,
  getLocationFields,
  optionalTrimmed,
  RAIN_POLICIES,
  RainPolicy,
  requireNonEmptyString,
} from "./location-types-helpers";

const DAY_MS = 86400000;
const VERIFICATION_COOLDOWN_DAYS = 30;
const FRESH_DAYS_THRESHOLD = 90;
const AGING_DAYS_THRESHOLD = 180;
const CONSENSUS_AUTO_APPROVE_WEIGHT = 3;
const CONSENSUS_AUTO_REJECT_WEIGHT = 3;
const MAX_QUICK_CONTRIBUTIONS_PER_CALL = 5;

export type LocationFreshnessStatus = "FRESH" | "AGING" | "STALE";

export interface CorrectionVoteRecord {
  vote: "CONFIRM" | "REJECT";
  weight: number;
  has_checkin_evidence?: boolean;
}

export const SAFE_COMMUNITY_AUTO_APPLY_FIELDS = new Set<string>([
  "whatsapp",
  "phone",
  "opening_time",
  "closing_time",
  "rain_policy",
  "allowed_footwear",
  "ball_provided",
  "bibs_provided",
  "instagram",
  "website",
  "amenities",
  "cep",
  "neighborhood",
  "district",
  "description",
]);

export const COMMUNITY_REVIEWABLE_FIELDS = new Set<string>([
  ...SAFE_COMMUNITY_AUTO_APPLY_FIELDS,
  "name",
  "address",
  "city",
  "state",
  "is_active",
]);

const RAIN_POLICY_SET = new Set<string>(RAIN_POLICIES);
const FOOTWEAR_SET = new Set<string>(ALLOWED_FOOTWEAR_TYPES);

/**
 * Checks whether caller is admin, location owner, or listed manager.
 *
 * @param {object} request Authenticated callable request.
 * @param {FirebaseFirestore.DocumentData} locData Location document data.
 * @return {boolean} True when caller can manage the location.
 */
export function isLocationOperator(
  request: {auth?: {uid: string; token?: Record<string, unknown>}},
  locData: FirebaseFirestore.DocumentData
): boolean {
  const uid = request.auth?.uid;
  if (!uid) return false;
  const isAdmin = request.auth?.token?.role === "ADMIN";
  const managers = Array.isArray(locData.managers) ? locData.managers : [];
  return isAdmin || locData.owner_id === uid || managers.includes(uid);
}

/**
 * Computes freshness status from the last verified timestamp.
 *
 * @param {Date | null} lastVerifiedAt Date of last verification.
 * @param {Date} now Reference instant.
 * @return {LocationFreshnessStatus} FRESH, AGING, or STALE.
 */
export function computeFreshnessStatus(
  lastVerifiedAt: Date | null,
  now: Date = new Date()
): LocationFreshnessStatus {
  if (!lastVerifiedAt) return "STALE";
  const ageDays = (now.getTime() - lastVerifiedAt.getTime()) / DAY_MS;
  if (ageDays <= FRESH_DAYS_THRESHOLD) return "FRESH";
  if (ageDays <= AGING_DAYS_THRESHOLD) return "AGING";
  return "STALE";
}

/**
 * Determines whether a location field is currently empty/missing.
 *
 * @param {FirebaseFirestore.DocumentData} locData Location document data.
 * @param {string} fieldKey Target field name.
 * @return {boolean} True when field is missing or empty.
 */
export function isLocationFieldEmpty(
  locData: FirebaseFirestore.DocumentData,
  fieldKey: string
): boolean {
  const val = locData[fieldKey];
  if (val === undefined || val === null) return true;
  if (typeof val === "string") return val.trim().length === 0;
  if (Array.isArray(val)) return val.length === 0;
  return false;
}

/**
 * Parses and validates a community-supplied value for a target location field.
 *
 * @param {string} fieldKey Target Firestore field name.
 * @param {unknown} rawValue Raw user-supplied value.
 * @return {unknown} Normalized value safe to persist in Firestore.
 */
export function parseAndValidateLocationFieldValue(
  fieldKey: string,
  rawValue: unknown
): unknown {
  if (!COMMUNITY_REVIEWABLE_FIELDS.has(fieldKey)) {
    throw new HttpsError(
      "invalid-argument",
      `Campo '${fieldKey}' não permitido para atualização comunitária.`
    );
  }

  if (fieldKey === "rain_policy") {
    const normalized = requireNonEmptyString(rawValue, fieldKey).toUpperCase();
    if (!RAIN_POLICY_SET.has(normalized)) {
      throw new HttpsError(
        "invalid-argument",
        `rain_policy inválido. Use: ${RAIN_POLICIES.join(", ")}.`
      );
    }
    return normalized as RainPolicy;
  }

  if (fieldKey === "allowed_footwear") {
    const rawItems = Array.isArray(rawValue) ?
      rawValue :
      typeof rawValue === "string" ?
        rawValue.split(",") :
        [];
    const normalized = Array.from(
      new Set(
        rawItems
          .map((item) => (typeof item === "string" ? item.trim().toUpperCase() : ""))
          .filter((item) => FOOTWEAR_SET.has(item))
      )
    ) as AllowedFootwear[];
    if (normalized.length === 0) {
      throw new HttpsError(
        "invalid-argument",
        `allowed_footwear inválido. Use: ${ALLOWED_FOOTWEAR_TYPES.join(", ")}.`
      );
    }
    return normalized;
  }

  if (
    fieldKey === "ball_provided" ||
    fieldKey === "bibs_provided" ||
    fieldKey === "is_active"
  ) {
    if (typeof rawValue === "boolean") return rawValue;
    if (typeof rawValue === "string") {
      const lower = rawValue.trim().toLowerCase();
      if (["true", "sim", "yes", "1"].includes(lower)) return true;
      if (["false", "nao", "não", "no", "0"].includes(lower)) return false;
    }
    throw new HttpsError("invalid-argument", `${fieldKey} deve ser booleano (true/false).`);
  }

  if (fieldKey === "opening_time" || fieldKey === "closing_time") {
    const str = requireNonEmptyString(rawValue, fieldKey);
    if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(str)) {
      throw new HttpsError("invalid-argument", `${fieldKey} deve usar o formato HH:mm.`);
    }
    return str;
  }

  if (fieldKey === "cep") {
    const str = requireNonEmptyString(rawValue, fieldKey);
    const digits = str.replace(/\D/g, "");
    if (digits.length !== 8) {
      throw new HttpsError("invalid-argument", "CEP deve conter 8 dígitos.");
    }
    return `${digits.slice(0, 5)}-${digits.slice(5)}`;
  }

  if (fieldKey === "phone" || fieldKey === "whatsapp") {
    const str = requireNonEmptyString(rawValue, fieldKey);
    const digits = str.replace(/\D/g, "");
    if (digits.length < 10 || digits.length > 15) {
      throw new HttpsError(
        "invalid-argument",
        `${fieldKey} deve conter entre 10 e 15 dígitos.`
      );
    }
    return str.slice(0, 32);
  }

  if (fieldKey === "website") {
    const raw = requireNonEmptyString(rawValue, fieldKey).slice(0, 250);
    const normalized = /^https?:\/\//i.test(raw) ? raw : `https://${raw}`;
    let parsedUrl: URL;
    try {
      parsedUrl = new URL(normalized);
    } catch {
      throw new HttpsError("invalid-argument", "Website inválido.");
    }
    if (parsedUrl.protocol !== "http:" && parsedUrl.protocol !== "https:") {
      throw new HttpsError("invalid-argument", "Website deve usar http ou https.");
    }
    return parsedUrl.toString();
  }

  if (fieldKey === "instagram") {
    const raw = requireNonEmptyString(rawValue, fieldKey).slice(0, 120);
    if (/^https?:\/\//i.test(raw)) {
      return raw;
    }
    const cleanHandle = raw.replace(/^@+/, "").trim();
    if (!/^[a-zA-Z0-9._]{2,60}$/.test(cleanHandle)) {
      throw new HttpsError("invalid-argument", "Instagram inválido.");
    }
    return `@${cleanHandle}`;
  }

  if (fieldKey === "amenities") {
    const rawItems = Array.isArray(rawValue) ?
      rawValue :
      typeof rawValue === "string" ?
        rawValue.split(",") :
        [];
    const cleaned = Array.from(
      new Set(
        rawItems
          .map((item) => (typeof item === "string" ? item.trim().slice(0, 60) : ""))
          .filter((item) => item.length > 0)
      )
    ).slice(0, 20);
    if (cleaned.length === 0) {
      throw new HttpsError(
        "invalid-argument",
        "Informe ao menos uma comodidade válida."
      );
    }
    return cleaned;
  }

  if (fieldKey === "state") {
    const raw = requireNonEmptyString(rawValue, fieldKey).toUpperCase().slice(0, 40);
    return raw;
  }

  if (fieldKey === "description") {
    return requireNonEmptyString(rawValue, fieldKey).slice(0, 1000);
  }

  return requireNonEmptyString(rawValue, fieldKey).slice(0, 200);
}

/**
 * Evaluates community consensus state from weighted votes.
 *
 * @param {object} params Consensus vote weights and field key.
 * @return {"AUTO_APPROVED" | "REJECTED" | "PENDING"} Next report status.
 */
export function computeConsensusDecision(params: {
  confirmWeight: number;
  rejectWeight: number;
  fieldKey: string;
}): "AUTO_APPROVED" | "REJECTED" | "PENDING" {
  if (
    params.confirmWeight >= CONSENSUS_AUTO_APPROVE_WEIGHT &&
    params.rejectWeight === 0 &&
    SAFE_COMMUNITY_AUTO_APPLY_FIELDS.has(params.fieldKey)
  ) {
    return "AUTO_APPROVED";
  }
  if (
    params.rejectWeight >= CONSENSUS_AUTO_REJECT_WEIGHT &&
    params.confirmWeight === 0
  ) {
    return "REJECTED";
  }
  return "PENDING";
}

/**
 * Checks whether the user has real check-in or presence evidence at this venue.
 *
 * @param {string} uid User ID.
 * @param {string} locationId Location ID.
 * @return {Promise<boolean>} True if user checked in or attended a game here.
 */
async function hasUserLocationCheckinEvidence(
  uid: string,
  locationId: string
): Promise<boolean> {
  const confirmationsSnap = await db()
    .collection("confirmations")
    .where("user_id", "==", uid)
    .where("location_id", "==", locationId)
    .limit(5)
    .get();
  return confirmationsSnap.docs.some((doc) => {
    const data = doc.data();
    return (
      data.was_present === true ||
      data.checked_in === true ||
      data.checkedIn === true
    );
  });
}

/**
 * Best-effort increment of a user's community contribution counter.
 *
 * @param {string} uid Contributor user ID.
 * @param {number} delta Increment delta.
 */
async function incrementUserContributionCounter(
  uid: string,
  delta: number = 1
): Promise<void> {
  try {
    await db()
      .collection("users")
      .doc(uid)
      .set(
        {
          venue_contributions_count: FieldValue.increment(delta),
          updated_at: FieldValue.serverTimestamp(),
        },
        {merge: true}
      );
  } catch {
    // Best-effort counter update; never fail the primary contribution write.
  }
}

/**
 * Recomputes pending_corrections_count on a location document (bounded to 50).
 *
 * @param {FirebaseFirestore.DocumentReference} locRef Location reference.
 * @return {Promise<number>} Count of pending reports.
 */
async function refreshPendingCorrectionsCount(
  locRef: FirebaseFirestore.DocumentReference
): Promise<number> {
  const pendingSnap = await locRef
    .collection("correction_reports")
    .where("status", "==", "PENDING")
    .limit(50)
    .get();
  const count = pendingSnap.size;
  await locRef.update({
    pending_corrections_count: count,
    updated_at: FieldValue.serverTimestamp(),
  });
  return count;
}

/**
 * Converts Firestore Timestamp or Date-like values into a Date instance.
 *
 * @param {unknown} raw Timestamp or Date value.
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
  return null;
}

/**
 * Recalculates profile completeness after a community or operator update.
 *
 * @param {string} locationId Location ID.
 * @param {FirebaseFirestore.DocumentData} mergedLocData Updated location fields.
 * @return {Promise<{score: number; missingKeys: string[]}>} Updated completeness.
 */
async function recomputeAndPersistCompleteness(
  locationId: string,
  mergedLocData: FirebaseFirestore.DocumentData
): Promise<{score: number; missingKeys: string[]}> {
  const fields = await getLocationFields(locationId);
  const completeness = computeLocationCompletenessScore(mergedLocData, fields);
  await db()
    .collection("locations")
    .doc(locationId)
    .update({
      profile_completeness_score: completeness.score,
      profile_completeness_missing: completeness.missingKeys,
      updated_at: FieldValue.serverTimestamp(),
    });
  return completeness;
}

export const verifyLocationFreshness = secureCallable<{
  locationId: string;
  stillActive?: boolean;
  notes?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 20, windowMs: 60000, keyPrefix: "verifyLocFresh"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "verifyLocationFreshness",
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

    const uid = request.auth.uid;
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const stillActive = request.data.stillActive !== false;
    const notes = optionalTrimmed(request.data.notes, 300);

    const {locRef, locData} = await getExistingLocation(locationId);
    const verRef = locRef.collection("verifications").doc(uid);
    const existingVer = await verRef.get();
    const now = new Date();
    const prevCount =
      typeof locData.community_verified_count === "number" &&
      Number.isFinite(locData.community_verified_count) ?
        locData.community_verified_count :
        0;

    if (existingVer.exists) {
      const prevDate = toDateOrNull(existingVer.data()?.verified_at);
      if (
        prevDate &&
        now.getTime() - prevDate.getTime() < VERIFICATION_COOLDOWN_DAYS * DAY_MS
      ) {
        const nextEligibleAt = new Date(
          prevDate.getTime() + VERIFICATION_COOLDOWN_DAYS * DAY_MS
        );
        return {
          alreadyVerifiedRecently: true,
          locationId,
          nextEligibleAtIso: nextEligibleAt.toISOString(),
          communityVerifiedCount: prevCount,
          freshnessStatus: computeFreshnessStatus(
            toDateOrNull(locData.last_community_verified_at) || prevDate,
            now
          ),
        };
      }
    }

    const hasCheckinEvidence = await hasUserLocationCheckinEvidence(uid, locationId);

    await verRef.set({
      location_id: locationId,
      user_id: uid,
      still_active: stillActive,
      has_checkin_evidence: hasCheckinEvidence,
      notes,
      verified_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    });

    await locRef.update({
      community_verified_count: FieldValue.increment(1),
      last_community_verified_at: FieldValue.serverTimestamp(),
      freshness_status: "FRESH",
      updated_at: FieldValue.serverTimestamp(),
    });

    await incrementUserContributionCounter(uid, 1);

    return {
      alreadyVerifiedRecently: false,
      locationId,
      hasCheckinEvidence,
      communityVerifiedCount: prevCount + 1,
      freshnessStatus: "FRESH" as LocationFreshnessStatus,
    };
  }
);

export const voteLocationCorrection = secureCallable<{
  locationId: string;
  reportId: string;
  vote: "CONFIRM" | "REJECT";
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "voteLocCorr"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "voteLocationCorrection",
      locationId: req.data?.locationId,
      reportId: req.data?.reportId,
      vote: req.data?.vote,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const uid = request.auth.uid;
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const reportId = requireSafeDocId(request.data.reportId, "reportId");
    const voteRaw = requireNonEmptyString(request.data.vote, "vote").toUpperCase();
    if (voteRaw !== "CONFIRM" && voteRaw !== "REJECT") {
      throw new HttpsError("invalid-argument", "vote deve ser CONFIRM ou REJECT.");
    }
    const vote = voteRaw as "CONFIRM" | "REJECT";

    const locRef = db().collection("locations").doc(locationId);
    const reportRef = locRef.collection("correction_reports").doc(reportId);
    const hasCheckinEvidence = await hasUserLocationCheckinEvidence(uid, locationId);
    const voteWeight = hasCheckinEvidence ? 2 : 1;
    const nowIso = new Date().toISOString();

    const txResult = await db().runTransaction(async (tx) => {
      const [locSnap, reportSnap] = await Promise.all([
        tx.get(locRef),
        tx.get(reportRef),
      ]);
      if (!locSnap.exists) {
        throw new HttpsError("not-found", "Local não encontrado.");
      }
      if (!reportSnap.exists) {
        throw new HttpsError("not-found", "Sugestão de correção não encontrada.");
      }

      const locData = locSnap.data() || {};
      const reportData = reportSnap.data() || {};

      if (reportData.status !== "PENDING") {
        throw new HttpsError(
          "failed-precondition",
          "Esta sugestão já foi resolvida e não aceita novos votos."
        );
      }
      if (reportData.reporter_user_id === uid) {
        throw new HttpsError(
          "failed-precondition",
          "Você enviou esta sugestão; aguarde a validação de outros jogadores."
        );
      }

      const existingVoters: Record<string, CorrectionVoteRecord> =
        isRecord(reportData.voters) ?
          {...(reportData.voters as Record<string, CorrectionVoteRecord>)} :
          {};

      existingVoters[uid] = {
        vote,
        weight: voteWeight,
        has_checkin_evidence: hasCheckinEvidence,
      };

      let confirmWeight = 0;
      let rejectWeight = 0;
      let confirmCount = 0;
      let rejectCount = 0;

      for (const entry of Object.values(existingVoters)) {
        if (!entry || typeof entry.weight !== "number") continue;
        if (entry.vote === "CONFIRM") {
          confirmWeight += entry.weight;
          confirmCount += 1;
        } else if (entry.vote === "REJECT") {
          rejectWeight += entry.weight;
          rejectCount += 1;
        }
      }

      const fieldKey = String(reportData.field_key || "");
      const nextStatus = computeConsensusDecision({
        confirmWeight,
        rejectWeight,
        fieldKey,
      });

      const reportUpdate: Record<string, unknown> = {
        voters: existingVoters,
        confirm_weight: confirmWeight,
        reject_weight: rejectWeight,
        confirm_count: confirmCount,
        reject_count: rejectCount,
        updated_at: FieldValue.serverTimestamp(),
      };

      let mergedLocData: FirebaseFirestore.DocumentData | null = null;
      if (nextStatus === "AUTO_APPROVED") {
        const parsedValue = parseAndValidateLocationFieldValue(
          fieldKey,
          reportData.suggested_value
        );
        reportUpdate.status = "AUTO_APPROVED";
        reportUpdate.resolved_at = FieldValue.serverTimestamp();
        reportUpdate.resolution_source = "community_consensus";

        tx.update(locRef, {
          [fieldKey]: parsedValue,
          [`external_data.field_provenance.${fieldKey}`]: {
            source: "community_consensus",
            updated_at: nowIso,
            report_id: reportId,
            confirm_weight: confirmWeight,
          },
          last_community_verified_at: FieldValue.serverTimestamp(),
          freshness_status: "FRESH",
          updated_at: FieldValue.serverTimestamp(),
        });
        mergedLocData = {...locData, [fieldKey]: parsedValue};
      } else if (nextStatus === "REJECTED") {
        reportUpdate.status = "REJECTED";
        reportUpdate.resolved_at = FieldValue.serverTimestamp();
        reportUpdate.resolution_source = "community_consensus";
      }

      tx.update(reportRef, reportUpdate);

      return {
        status: nextStatus,
        confirmWeight,
        rejectWeight,
        confirmCount,
        rejectCount,
        mergedLocData,
      };
    });

    await incrementUserContributionCounter(uid, 1);

    let completenessScore: number | null = null;
    if (txResult.status === "AUTO_APPROVED" && txResult.mergedLocData) {
      const comp = await recomputeAndPersistCompleteness(
        locationId,
        txResult.mergedLocData
      );
      completenessScore = comp.score;
      await refreshPendingCorrectionsCount(locRef);
    } else if (txResult.status === "REJECTED") {
      await refreshPendingCorrectionsCount(locRef);
    }

    return {
      locationId,
      reportId,
      vote,
      weight: voteWeight,
      hasCheckinEvidence,
      status: txResult.status,
      confirmWeight: txResult.confirmWeight,
      rejectWeight: txResult.rejectWeight,
      confirmCount: txResult.confirmCount,
      rejectCount: txResult.rejectCount,
      applied: txResult.status === "AUTO_APPROVED",
      completenessScore,
    };
  }
);

export const reviewLocationCorrection = secureCallable<{
  locationId: string;
  reportId: string;
  decision: "APPROVE" | "REJECT";
  reviewNotes?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "reviewLocCorr"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "reviewLocationCorrection",
      locationId: req.data?.locationId,
      reportId: req.data?.reportId,
      decision: req.data?.decision,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const uid = request.auth.uid;
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const reportId = requireSafeDocId(request.data.reportId, "reportId");
    const decisionRaw = requireNonEmptyString(
      request.data.decision,
      "decision"
    ).toUpperCase();
    if (decisionRaw !== "APPROVE" && decisionRaw !== "REJECT") {
      throw new HttpsError("invalid-argument", "decision deve ser APPROVE ou REJECT.");
    }
    const decision = decisionRaw as "APPROVE" | "REJECT";
    const reviewNotes = optionalTrimmed(request.data.reviewNotes, 400);

    const {locRef, locData} = await getExistingLocation(locationId);
    if (!isLocationOperator(request, locData)) {
      throw new HttpsError(
        "permission-denied",
        "Apenas o dono, gerente ou administrador pode revisar correções desta quadra."
      );
    }

    const reportRef = locRef.collection("correction_reports").doc(reportId);
    const reportSnap = await reportRef.get();
    if (!reportSnap.exists) {
      throw new HttpsError("not-found", "Sugestão de correção não encontrada.");
    }
    const reportData = reportSnap.data() || {};
    if (reportData.status !== "PENDING") {
      throw new HttpsError(
        "failed-precondition",
        "Esta sugestão de correção já foi revisada."
      );
    }

    const fieldKey = String(reportData.field_key || "");
    const nextStatus = decision === "APPROVE" ? "APPROVED" : "REJECTED";
    const nowIso = new Date().toISOString();
    let completenessScore: number | null = null;

    if (decision === "APPROVE") {
      const parsedValue = parseAndValidateLocationFieldValue(
        fieldKey,
        reportData.suggested_value
      );
      await locRef.update({
        [fieldKey]: parsedValue,
        [`external_data.field_provenance.${fieldKey}`]: {
          source: "owner_or_admin_approved",
          actor_user_id: uid,
          report_id: reportId,
          updated_at: nowIso,
        },
        last_community_verified_at: FieldValue.serverTimestamp(),
        freshness_status: "FRESH",
        updated_at: FieldValue.serverTimestamp(),
      });
      const comp = await recomputeAndPersistCompleteness(locationId, {
        ...locData,
        [fieldKey]: parsedValue,
      });
      completenessScore = comp.score;
    }

    await reportRef.update({
      status: nextStatus,
      reviewed_by: uid,
      review_notes: reviewNotes,
      resolution_source: "owner_or_admin",
      resolved_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    });

    await locRef.collection("audit_logs").doc().set({
      action: `LOCATION_CORRECTION_${nextStatus}`,
      report_id: reportId,
      field_key: fieldKey,
      actor_user_id: uid,
      review_notes: reviewNotes,
      created_at: FieldValue.serverTimestamp(),
    });

    const pendingCorrectionsCount = await refreshPendingCorrectionsCount(locRef);

    return {
      locationId,
      reportId,
      status: nextStatus,
      applied: decision === "APPROVE",
      completenessScore,
      pendingCorrectionsCount,
    };
  }
);

export const submitLocationQuickContribution = secureCallable<{
  locationId: string;
  contributions: Array<{fieldKey: string; value: unknown}>;
  notes?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 15, windowMs: 60000, keyPrefix: "locQuickContrib"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "submitLocationQuickContribution",
      locationId: req.data?.locationId,
      count: Array.isArray(req.data?.contributions) ?
        req.data.contributions.length :
        0,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const uid = request.auth.uid;
    const locationId = requireSafeDocId(request.data.locationId, "locationId");
    const rawContribs = request.data.contributions;
    if (!Array.isArray(rawContribs) || rawContribs.length === 0) {
      throw new HttpsError(
        "invalid-argument",
        "Informe ao menos uma contribuição válida."
      );
    }
    if (rawContribs.length > MAX_QUICK_CONTRIBUTIONS_PER_CALL) {
      throw new HttpsError(
        "invalid-argument",
        `Máximo de ${MAX_QUICK_CONTRIBUTIONS_PER_CALL} campos por envio.`
      );
    }

    const notes = optionalTrimmed(request.data.notes, 300);
    const {locRef, locData} = await getExistingLocation(locationId);
    const isOperator = isLocationOperator(request, locData);
    const hasCheckinEvidence = await hasUserLocationCheckinEvidence(uid, locationId);

    const seenKeys = new Set<string>();
    const validated: Array<{fieldKey: string; value: unknown}> = [];
    for (const item of rawContribs) {
      if (!isRecord(item)) {
        throw new HttpsError("invalid-argument", "Item de contribuição inválido.");
      }
      const fieldKey = requireNonEmptyString(item.fieldKey, "fieldKey");
      if (!SAFE_COMMUNITY_AUTO_APPLY_FIELDS.has(fieldKey)) {
        throw new HttpsError(
          "invalid-argument",
          `Campo '${fieldKey}' não permitido em contribuição rápida.`
        );
      }
      if (seenKeys.has(fieldKey)) continue;
      seenKeys.add(fieldKey);
      const parsedValue = parseAndValidateLocationFieldValue(fieldKey, item.value);
      validated.push({fieldKey, value: parsedValue});
    }

    const nowIso = new Date().toISOString();
    const directUpdates: Record<string, unknown> = {};
    const mergedLocData: FirebaseFirestore.DocumentData = {...locData};
    const appliedFields: string[] = [];
    const queuedReports: Array<{fieldKey: string; reportId: string}> = [];

    for (const entry of validated) {
      const isEmptyNow = isLocationFieldEmpty(locData, entry.fieldKey);
      if (isEmptyNow && (isOperator || hasCheckinEvidence)) {
        directUpdates[entry.fieldKey] = entry.value;
        directUpdates[`external_data.field_provenance.${entry.fieldKey}`] = {
          source: isOperator ?
            "owner_or_admin_quick_fill" :
            "community_verified_contribution",
          actor_user_id: uid,
          updated_at: nowIso,
        };
        mergedLocData[entry.fieldKey] = entry.value;
        appliedFields.push(entry.fieldKey);
      } else {
        const reportRef = locRef.collection("correction_reports").doc();
        const serializedValue = Array.isArray(entry.value) ?
          entry.value.join(", ") :
          String(entry.value);
        await reportRef.set({
          location_id: locationId,
          reporter_user_id: uid,
          field_key: entry.fieldKey,
          suggested_value: serializedValue,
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
        queuedReports.push({fieldKey: entry.fieldKey, reportId: reportRef.id});
      }
    }

    let completenessScore: number | null = null;
    if (appliedFields.length > 0) {
      await locRef.update({
        ...directUpdates,
        community_verified_count: FieldValue.increment(1),
        last_community_verified_at: FieldValue.serverTimestamp(),
        freshness_status: "FRESH",
        updated_at: FieldValue.serverTimestamp(),
      });
      const comp = await recomputeAndPersistCompleteness(locationId, mergedLocData);
      completenessScore = comp.score;
    }

    if (queuedReports.length > 0) {
      await refreshPendingCorrectionsCount(locRef);
    }

    await incrementUserContributionCounter(uid, validated.length);

    return {
      locationId,
      appliedFields,
      queuedReports,
      hasCheckinEvidence,
      completenessScore,
    };
  }
);

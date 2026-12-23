import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {HttpsError} from "firebase-functions/v2/https";
import {db} from "../_db";
import {ERROR_MSGS} from "../error-messages";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {isRecord, requireSafeDocId} from "../validation/guards";
import {CONTRIBUTOR_XP_ACTIONS} from "../constants";
import {safeAwardContributorXp} from "../xp/contributor-xp";
import {
  CONTRIBUTOR_STATS_COLLECTION,
  CONTRIBUTOR_TIERS,
  ContributorTier,
} from "./location-community-intelligence";
import {
  getExistingLocation,
  optionalTrimmed,
  requireEnum,
  requireNonEmptyString,
} from "./location-types-helpers";

const DAY_MS = 86400000;
const MAX_PHOTOS_PER_USER_DAY = 5;
const MAX_POSTS_PER_USER_DAY = 10;
const MAX_LOCATION_GALLERY_PHOTOS = 20;
const PHOTO_CONSENSUS_THRESHOLD = 3;
const POST_FLAG_HIDE_THRESHOLD = 3;

const POINTS_SUBMIT_PHOTO = 15;
const POINTS_PHOTO_APPROVED_BONUS = 10;
const POINTS_VOTE_PHOTO = 5;
const POINTS_POST_MESSAGE = 5;

export const COMMUNITY_PHOTOS_SUBCOLLECTION = "community_photos";
export const COMMUNITY_POSTS_SUBCOLLECTION = "community_posts";

export const COMMUNITY_PHOTO_CATEGORIES = [
  "EXTERIOR",
  "PITCH",
  "LIGHTING",
  "LOCKER_ROOM",
  "PARKING",
  "PRICE_BOARD",
  "OTHER",
] as const;

export const COMMUNITY_PHOTO_STATUSES = [
  "PENDING",
  "APPROVED",
  "REJECTED",
] as const;

export const VENUE_COMMUNITY_POST_TYPES = [
  "RESENHA",
  "VAGA_ABERTA",
  "ALERTA_QUADRA",
  "CONVITE_GRUPO",
] as const;

export const VENUE_COMMUNITY_POST_STATUSES = [
  "ACTIVE",
  "HIDDEN_BY_COMMUNITY",
] as const;

export const VENUE_COMMUNITY_POST_ACTIONS = [
  "LIKE",
  "FLAG",
] as const;

export type CommunityPhotoCategory = (typeof COMMUNITY_PHOTO_CATEGORIES)[number];
export type CommunityPhotoStatus = (typeof COMMUNITY_PHOTO_STATUSES)[number];
export type VenueCommunityPostType = (typeof VENUE_COMMUNITY_POST_TYPES)[number];
export type VenueCommunityPostStatus = (typeof VENUE_COMMUNITY_POST_STATUSES)[number];
export type VenueCommunityPostAction = (typeof VENUE_COMMUNITY_POST_ACTIONS)[number];

export interface PhotoVoteEntry {
  vote: "CONFIRM" | "REJECT";
  weight: number;
  has_checkin_evidence: boolean;
}

/**
 * Validates that a community photo URL points strictly to the caller's own
 * Storage prefix inside this location.
 *
 * @param {string} photoUrl HTTPS download URL returned by Firebase Storage.
 * @param {string} locationId Target location ID.
 * @param {string} uid Uploader user ID.
 * @param {string | null} storagePath Optional explicit storage path to verify.
 * @return {string} Validated trimmed HTTPS photo URL.
 */
export function validateCommunityPhotoUrl(
  photoUrl: string,
  locationId: string,
  uid: string,
  storagePath: string | null = null
): string {
  const trimmed = photoUrl.trim();
  const expectedPathPrefix = `locations/${locationId}/community_photos/${uid}/`;

  if (storagePath !== null) {
    const cleanPath = storagePath.trim();
    if (!cleanPath.startsWith(expectedPathPrefix) || cleanPath.includes("..")) {
      throw new HttpsError(
        "invalid-argument",
        "storagePath deve pertencer ao diretório do próprio usuário nesta quadra."
      );
    }
  }

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    throw new HttpsError("invalid-argument", "photoUrl inválida.");
  }

  const allowedHost =
    parsed.hostname === "firebasestorage.googleapis.com" ||
    parsed.hostname.endsWith(".firebasestorage.app") ||
    parsed.hostname === "storage.googleapis.com";

  if (parsed.protocol !== "https:" || !allowedHost) {
    throw new HttpsError(
      "invalid-argument",
      "photoUrl deve ser uma URL HTTPS válida do Firebase Storage."
    );
  }

  const decodedHref = decodeURIComponent(parsed.pathname);
  if (!decodedHref.includes(expectedPathPrefix)) {
    throw new HttpsError(
      "invalid-argument",
      "photoUrl deve apontar para o diretório de fotos comunitárias do usuário nesta quadra."
    );
  }

  return trimmed;
}

/**
 * Checks whether a contributor tier has elevated moderation weight (2x).
 *
 * @param {ContributorTier} tier Current contributor tier.
 * @return {boolean} True for CURADOR or EMBAIXADOR.
 */
export function isElevatedContributorTier(tier: ContributorTier): boolean {
  return tier === "CURADOR" || tier === "EMBAIXADOR";
}

/**
 * Computes vote weight from check-in evidence and contributor tier.
 *
 * @param {boolean} hasCheckinEvidence True when user checked in at location.
 * @param {ContributorTier} tier Current contributor tier.
 * @return {number} Weight (2 for check-in/elevated tier, 1 otherwise).
 */
export function computeSelfServiceVoteWeight(
  hasCheckinEvidence: boolean,
  tier: ContributorTier
): number {
  return hasCheckinEvidence || isElevatedContributorTier(tier) ? 2 : 1;
}

/**
 * Sums confirm and reject weights across a voter map.
 *
 * @param {Record<string, PhotoVoteEntry>} voters Voter map keyed by UID.
 * @return {object} Aggregated confirmWeight, rejectWeight, and counts.
 */
export function aggregatePhotoVotes(
  voters: Record<string, PhotoVoteEntry>
): {
  confirmWeight: number;
  rejectWeight: number;
  confirmCount: number;
  rejectCount: number;
} {
  let confirmWeight = 0;
  let rejectWeight = 0;
  let confirmCount = 0;
  let rejectCount = 0;

  for (const entry of Object.values(voters)) {
    if (!entry) continue;
    const w = typeof entry.weight === "number" && entry.weight > 0 ? entry.weight : 1;
    if (entry.vote === "CONFIRM") {
      confirmWeight += w;
      confirmCount += 1;
    } else if (entry.vote === "REJECT") {
      rejectWeight += w;
      rejectCount += 1;
    }
  }

  return {confirmWeight, rejectWeight, confirmCount, rejectCount};
}

/**
 * Checks whether a user has real check-in evidence at a location.
 *
 * @param {string} uid User ID.
 * @param {string} locationId Location ID.
 * @return {Promise<boolean>} True if at least one confirmation has check-in.
 */
async function hasUserCheckinEvidence(
  uid: string,
  locationId: string
): Promise<boolean> {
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
 * Reads user display name, photo URL, and contributor tier safely.
 *
 * @param {string} uid User ID.
 * @return {Promise<object>} Public profile and tier snapshot.
 */
async function getContributorContext(uid: string): Promise<{
  displayName: string;
  photoUrl: string | null;
  tier: ContributorTier;
}> {
  const [userSnap, statsSnap] = await Promise.all([
    db().collection("users").doc(uid).get().catch(() => null),
    db().collection(CONTRIBUTOR_STATS_COLLECTION).doc(uid).get().catch(() => null),
  ]);

  const userData = userSnap?.exists ? userSnap.data() || {} : {};
  const rawName =
    typeof userData.name === "string" && userData.name.trim() ?
      userData.name.trim() :
      typeof userData.display_name === "string" && userData.display_name.trim() ?
        userData.display_name.trim() :
        "Boleiro";
  const photoUrl =
    typeof userData.photo_url === "string" && userData.photo_url.trim() ?
      userData.photo_url.trim() :
      null;

  const statsData = statsSnap?.exists ? statsSnap.data() || {} : {};
  const rawTier = String(statsData.tier || "OLHEIRO");
  const tier: ContributorTier = (CONTRIBUTOR_TIERS as readonly string[]).includes(rawTier) ?
    (rawTier as ContributorTier) :
    "OLHEIRO";

  return {
    displayName: rawName.slice(0, 80),
    photoUrl,
    tier,
  };
}

/**
 * Maps cumulative contributor points to reputation tier.
 *
 * @param {number} points Total contributor points.
 * @return {ContributorTier} Derived contributor tier.
 */
export function resolveTierFromPoints(points: number): ContributorTier {
  if (points >= 400) return "EMBAIXADOR";
  if (points >= 150) return "CURADOR";
  if (points >= 50) return "BOLEIRO_VERIFICADO";
  return "OLHEIRO";
}

/**
 * Increments contributor reputation points, recalculates tier, and updates counters.
 *
 * @param {string} uid Contributor UID.
 * @param {object} delta Points and counter deltas.
 * @return {Promise<void>} Completes when stats doc is updated.
 */
async function awardSelfServicePoints(
  uid: string,
  delta: {
    pointsDelta: number;
    photosSubmittedDelta?: number;
    validationsCountDelta?: number;
    displayName?: string;
    photoUrl?: string | null;
  }
): Promise<void> {
  const ref = db().collection(CONTRIBUTOR_STATS_COLLECTION).doc(uid);
  await db().runTransaction(async (tx) => {
    const snap = await tx.get(ref);
    const data = snap.exists ? snap.data() || {} : {};
    const prevPoints = typeof data.points === "number" ? data.points : 0;
    const prevPhotos = typeof data.photos_submitted === "number" ? data.photos_submitted : 0;
    const prevValidations = typeof data.validations_count === "number" ? data.validations_count : 0;
    const nextPoints = Math.max(0, prevPoints + delta.pointsDelta);
    const nextTier = resolveTierFromPoints(nextPoints);

    const updates: Record<string, unknown> = {
      uid,
      points: nextPoints,
      tier: nextTier,
      updated_at: FieldValue.serverTimestamp(),
    };
    if (delta.photosSubmittedDelta) {
      updates.photos_submitted = prevPhotos + delta.photosSubmittedDelta;
    }
    if (delta.validationsCountDelta) {
      updates.validations_count = prevValidations + delta.validationsCountDelta;
    }
    if (delta.displayName) {
      updates.display_name = delta.displayName;
    }
    if (delta.photoUrl !== undefined) {
      updates.photo_url = delta.photoUrl;
    }
    tx.set(ref, updates, {merge: true});
  });
}

/**
 * Refreshes freshness metadata on a location document.
 *
 * @param {FirebaseFirestore.DocumentReference} locationRef Location document ref.
 * @param {object} extra Additional fields to merge into the update.
 * @return {Promise<void>} Completes when location doc is updated.
 */
async function touchLocationFreshness(
  locationRef: FirebaseFirestore.DocumentReference,
  extra: Record<string, unknown> = {}
): Promise<void> {
  await locationRef.set(
    {
      freshness_status: "FRESH",
      last_verified_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
      ...extra,
    },
    {merge: true}
  );
}

/**
 * Promotes an approved community photo URL into the location gallery (max 20)
 * and sets cover photo_url if missing.
 *
 * @param {FirebaseFirestore.DocumentReference} locationRef Location ref.
 * @param {string} photoUrl Approved HTTPS photo URL.
 * @param {boolean} isCoverCandidate True when uploader suggested cover photo.
 * @return {Promise<boolean>} True if photo was newly promoted to gallery.
 */
async function promotePhotoToLocationGallery(
  locationRef: FirebaseFirestore.DocumentReference,
  photoUrl: string,
  isCoverCandidate: boolean
): Promise<boolean> {
  const snap = await locationRef.get();
  if (!snap.exists) return false;
  const data = snap.data() || {};
  const existingPhotos = Array.isArray(data.photos) ?
    data.photos.filter((p): p is string => typeof p === "string" && p.trim().length > 0) :
    [];

  const alreadyIncluded = existingPhotos.includes(photoUrl);
  const nextPhotos = alreadyIncluded ?
    existingPhotos :
    [photoUrl, ...existingPhotos].slice(0, MAX_LOCATION_GALLERY_PHOTOS);

  const currentCover =
    typeof data.photo_url === "string" && data.photo_url.trim().length > 0 ?
      data.photo_url.trim() :
      null;

  const updates: Record<string, unknown> = {
    photos: nextPhotos,
    freshness_status: "FRESH",
    last_verified_at: FieldValue.serverTimestamp(),
    updated_at: FieldValue.serverTimestamp(),
  };

  if (!currentCover || (isCoverCandidate && nextPhotos.length === 1)) {
    updates.photo_url = photoUrl;
  }

  await locationRef.set(updates, {merge: true});
  return !alreadyIncluded;
}

/**
 * Removes a rejected photo URL from the location gallery if present.
 *
 * @param {FirebaseFirestore.DocumentReference} locationRef Location ref.
 * @param {string} photoUrl Rejected photo URL.
 * @return {Promise<void>} Completes when location doc is updated.
 */
async function removePhotoFromLocationGallery(
  locationRef: FirebaseFirestore.DocumentReference,
  photoUrl: string
): Promise<void> {
  const snap = await locationRef.get();
  if (!snap.exists) return;
  const data = snap.data() || {};
  const existingPhotos = Array.isArray(data.photos) ?
    data.photos.filter((p): p is string => typeof p === "string") :
    [];
  if (!existingPhotos.includes(photoUrl)) return;

  const nextPhotos = existingPhotos.filter((p) => p !== photoUrl);
  const updates: Record<string, unknown> = {
    photos: nextPhotos,
    updated_at: FieldValue.serverTimestamp(),
  };
  if (data.photo_url === photoUrl) {
    updates.photo_url = nextPhotos[0] || null;
  }
  await locationRef.set(updates, {merge: true});
}

/**
 * Submits a community venue photo after client upload to Storage.
 * Users with check-in evidence or CURADOR/EMBAIXADOR tier are auto-approved.
 */
export const submitCommunityVenuePhoto = secureCallable<{
  locationId: string;
  photoUrl: string;
  storagePath?: string;
  contentHash?: string;
  category: CommunityPhotoCategory;
  caption?: string;
  isCoverCandidate?: boolean;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 15, windowMs: 60000, keyPrefix: "venuePhotoSubmit"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "submitCommunityVenuePhoto",
      locationId: req.data?.locationId,
      category: req.data?.category,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const uid = request.auth.uid;
    const raw = request.data;
    if (!isRecord(raw)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const locationId = requireSafeDocId(raw.locationId, "locationId");
    const category = requireEnum(
      raw.category,
      COMMUNITY_PHOTO_CATEGORIES,
      "category"
    );
    const caption = optionalTrimmed(raw.caption, 200);
    const storagePath = optionalTrimmed(raw.storagePath, 400);
    const rawContentHash = optionalTrimmed(raw.contentHash, 64)?.toLowerCase() ?? null;
    if (rawContentHash !== null && !/^[a-f0-9]{64}$/.test(rawContentHash)) {
      throw new HttpsError("invalid-argument", "contentHash inválido (esperado SHA-256 hex).");
    }
    const isCoverCandidate = raw.isCoverCandidate === true;
    const rawPhotoUrl = requireNonEmptyString(raw.photoUrl, "photoUrl");
    const photoUrl = validateCommunityPhotoUrl(rawPhotoUrl, locationId, uid, storagePath);

    const {locRef: locationRef} = await getExistingLocation(locationId);

    // Deduplicação por SHA-256 para evitar spam de fotos idênticas na mesma quadra
    if (rawContentHash) {
      const dupSnap = await locationRef
        .collection(COMMUNITY_PHOTOS_SUBCOLLECTION)
        .where("content_hash", "==", rawContentHash)
        .limit(1)
        .get();
      if (!dupSnap.empty) {
        throw new HttpsError(
          "already-exists",
          "Essa foto já foi enviada anteriormente para esta quadra."
        );
      }
    }

    // Rate limit: max 5 photos/user/day per location
    const dayAgo = Timestamp.fromMillis(Date.now() - DAY_MS);
    const recentSnap = await locationRef
      .collection(COMMUNITY_PHOTOS_SUBCOLLECTION)
      .where("uploader_uid", "==", uid)
      .where("created_at", ">=", dayAgo)
      .limit(MAX_PHOTOS_PER_USER_DAY + 1)
      .get();

    if (recentSnap.size >= MAX_PHOTOS_PER_USER_DAY) {
      throw new HttpsError(
        "resource-exhausted",
        "Limite diário de 5 fotos nesta quadra atingido. Tente novamente amanhã."
      );
    }

    const [hasCheckin, contributor] = await Promise.all([
      hasUserCheckinEvidence(uid, locationId),
      getContributorContext(uid),
    ]);

    const autoApproved = hasCheckin || isElevatedContributorTier(contributor.tier);
    const initialWeight = computeSelfServiceVoteWeight(hasCheckin, contributor.tier);
    const status: CommunityPhotoStatus = autoApproved ? "APPROVED" : "PENDING";

    const photoRef = locationRef.collection(COMMUNITY_PHOTOS_SUBCOLLECTION).doc();
    await photoRef.set({
      location_id: locationId,
      uploader_uid: uid,
      uploader_name: contributor.displayName,
      uploader_photo_url: contributor.photoUrl,
      uploader_tier: contributor.tier,
      photo_url: photoUrl,
      storage_path: storagePath,
      content_hash: rawContentHash,
      category,
      caption,
      is_cover_candidate: isCoverCandidate,
      has_checkin_evidence: hasCheckin,
      status,
      confirm_weight: autoApproved ? initialWeight : 0,
      reject_weight: 0,
      confirm_count: autoApproved ? 1 : 0,
      reject_count: 0,
      voters: {},
      created_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    });

    let promotedToGallery = false;
    if (autoApproved) {
      promotedToGallery = await promotePhotoToLocationGallery(
        locationRef,
        photoUrl,
        isCoverCandidate
      );
    } else {
      await touchLocationFreshness(locationRef);
    }

    await awardSelfServicePoints(uid, {
      pointsDelta: POINTS_SUBMIT_PHOTO,
      photosSubmittedDelta: 1,
      displayName: contributor.displayName,
      photoUrl: contributor.photoUrl,
    });

    const xpSummary = await safeAwardContributorXp({
      uid,
      action: "PHOTO_SUBMIT",
      eventId: photoRef.id,
      locationId,
      rawXp: CONTRIBUTOR_XP_ACTIONS.PHOTO_SUBMIT,
      reason: "Envio de foto comunitária de quadra",
    });

    return {
      photoId: photoRef.id,
      locationId,
      status,
      promotedToGallery,
      hasCheckinEvidence: hasCheckin,
      pointsAwarded: POINTS_SUBMIT_PHOTO,
      ...xpSummary,
    };
  }
);

/**
 * Votes on a community venue photo with weighted consensus.
 * Auto-promotes at confirm_weight >= 3 and rejects/removes at reject_weight >= 3.
 */
export const voteCommunityVenuePhoto = secureCallable<{
  locationId: string;
  photoId: string;
  vote: "CONFIRM" | "REJECT";
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 30, windowMs: 60000, keyPrefix: "venuePhotoVote"},
    enableAuditLog: true,
    auditLogContext: async (req) => ({
      function: "voteCommunityVenuePhoto",
      locationId: req.data?.locationId,
      photoId: req.data?.photoId,
      vote: req.data?.vote,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const uid = request.auth.uid;
    const raw = request.data;
    if (!isRecord(raw)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const locationId = requireSafeDocId(raw.locationId, "locationId");
    const photoId = requireSafeDocId(raw.photoId, "photoId");
    const vote = requireEnum(raw.vote, ["CONFIRM", "REJECT"] as const, "vote");

    const {locRef: locationRef} = await getExistingLocation(locationId);
    const photoRef = locationRef.collection(COMMUNITY_PHOTOS_SUBCOLLECTION).doc(photoId);

    const [hasCheckin, contributor] = await Promise.all([
      hasUserCheckinEvidence(uid, locationId),
      getContributorContext(uid),
    ]);
    const weight = computeSelfServiceVoteWeight(hasCheckin, contributor.tier);

    const result = await db().runTransaction(async (tx) => {
      const snap = await tx.get(photoRef);
      if (!snap.exists) {
        throw new HttpsError("not-found", "Foto comunitária não encontrada.");
      }
      const data = snap.data() || {};
      const uploaderUid = String(data.uploader_uid || "");
      if (uploaderUid === uid) {
        throw new HttpsError(
          "failed-precondition",
          "Você não pode votar na própria foto."
        );
      }

      const prevStatus = String(data.status || "PENDING") as CommunityPhotoStatus;
      const existingVoters = isRecord(data.voters) ?
        (data.voters as Record<string, PhotoVoteEntry>) :
        {};
      const isNewVoter = !(uid in existingVoters);

      const nextVoters: Record<string, PhotoVoteEntry> = {
        ...existingVoters,
        [uid]: {
          vote,
          weight,
          has_checkin_evidence: hasCheckin,
        },
      };

      const totals = aggregatePhotoVotes(nextVoters);
      let nextStatus: CommunityPhotoStatus = prevStatus;
      if (totals.confirmWeight >= PHOTO_CONSENSUS_THRESHOLD) {
        nextStatus = "APPROVED";
      } else if (totals.rejectWeight >= PHOTO_CONSENSUS_THRESHOLD) {
        nextStatus = "REJECTED";
      }

      tx.update(photoRef, {
        voters: nextVoters,
        confirm_weight: totals.confirmWeight,
        reject_weight: totals.rejectWeight,
        confirm_count: totals.confirmCount,
        reject_count: totals.rejectCount,
        status: nextStatus,
        updated_at: FieldValue.serverTimestamp(),
      });

      return {
        uploaderUid,
        photoUrl: String(data.photo_url || ""),
        isCoverCandidate: data.is_cover_candidate === true,
        prevStatus,
        nextStatus,
        isNewVoter,
        ...totals,
      };
    });

    if (result.prevStatus !== "APPROVED" && result.nextStatus === "APPROVED") {
      if (result.photoUrl) {
        await promotePhotoToLocationGallery(
          locationRef,
          result.photoUrl,
          result.isCoverCandidate
        );
      }
      if (result.uploaderUid) {
        await awardSelfServicePoints(result.uploaderUid, {
          pointsDelta: POINTS_PHOTO_APPROVED_BONUS,
        });
        if (result.uploaderUid !== uid) {
          await safeAwardContributorXp({
            uid: result.uploaderUid,
            action: "PHOTO_APPROVED_BONUS",
            eventId: photoId,
            locationId,
            rawXp: CONTRIBUTOR_XP_ACTIONS.PHOTO_APPROVED_BONUS,
            reason: "Foto comunitária aprovada por consenso",
          });
        }
      }
    } else if (result.prevStatus !== "REJECTED" && result.nextStatus === "REJECTED") {
      if (result.photoUrl) {
        await removePhotoFromLocationGallery(locationRef, result.photoUrl);
      }
    }

    let xpSummary = {
      xp_awarded: 0,
      daily_cap_reached: false,
      unlocked_badges: [] as string[],
    };
    if (result.isNewVoter) {
      await awardSelfServicePoints(uid, {
        pointsDelta: POINTS_VOTE_PHOTO,
        validationsCountDelta: 1,
        displayName: contributor.displayName,
        photoUrl: contributor.photoUrl,
      });
      xpSummary = await safeAwardContributorXp({
        uid,
        action: "PHOTO_VOTE",
        eventId: photoId,
        locationId,
        rawXp: CONTRIBUTOR_XP_ACTIONS.PHOTO_VOTE,
        reason: "Voto de validação de foto comunitária",
      });
    }

    return {
      photoId,
      locationId,
      status: result.nextStatus,
      confirmWeight: result.confirmWeight,
      rejectWeight: result.rejectWeight,
      confirmCount: result.confirmCount,
      rejectCount: result.rejectCount,
      weight,
      ...xpSummary,
    };
  }
);

/**
 * Posts a community message on a venue's live self-service board
 * (resenha, vaga aberta, alerta de quadra, convite de grupo).
 */
export const postVenueCommunityMessage = secureCallable<{
  locationId: string;
  type: VenueCommunityPostType;
  message: string;
  linkedGroupId?: string;
  linkedGroupName?: string;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 15, windowMs: 60000, keyPrefix: "venuePostMsg"},
    enableAuditLog: false,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const uid = request.auth.uid;
    const raw = request.data;
    if (!isRecord(raw)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const locationId = requireSafeDocId(raw.locationId, "locationId");
    const type = requireEnum(raw.type, VENUE_COMMUNITY_POST_TYPES, "type");
    const message = requireNonEmptyString(raw.message, "message");
    if (message.length < 5 || message.length > 600) {
      throw new HttpsError(
        "invalid-argument",
        "A mensagem deve ter entre 5 e 600 caracteres."
      );
    }

    const linkedGroupId = raw.linkedGroupId ?
      requireSafeDocId(raw.linkedGroupId, "linkedGroupId") :
      null;
    const linkedGroupName = optionalTrimmed(raw.linkedGroupName, 80);

    const {locRef: locationRef} = await getExistingLocation(locationId);

    const dayAgo = Timestamp.fromMillis(Date.now() - DAY_MS);
    const recentSnap = await locationRef
      .collection(COMMUNITY_POSTS_SUBCOLLECTION)
      .where("author_uid", "==", uid)
      .where("created_at", ">=", dayAgo)
      .limit(MAX_POSTS_PER_USER_DAY + 1)
      .get();

    if (recentSnap.size >= MAX_POSTS_PER_USER_DAY) {
      throw new HttpsError(
        "resource-exhausted",
        "Limite diário de 10 mensagens nesta quadra atingido."
      );
    }

    const contributor = await getContributorContext(uid);
    const postRef = locationRef.collection(COMMUNITY_POSTS_SUBCOLLECTION).doc();

    await postRef.set({
      location_id: locationId,
      author_uid: uid,
      author_name: contributor.displayName,
      author_photo_url: contributor.photoUrl,
      author_tier: contributor.tier,
      type,
      message,
      linked_group_id: linkedGroupId,
      linked_group_name: linkedGroupName,
      status: "ACTIVE" as VenueCommunityPostStatus,
      liked_by: [],
      likes_count: 0,
      flagged_by: [],
      flags_count: 0,
      created_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp(),
    });

    await Promise.all([
      touchLocationFreshness(locationRef),
      awardSelfServicePoints(uid, {
        pointsDelta: POINTS_POST_MESSAGE,
        displayName: contributor.displayName,
        photoUrl: contributor.photoUrl,
      }),
    ]);

    const xpSummary = await safeAwardContributorXp({
      uid,
      action: "COMMUNITY_POST",
      eventId: postRef.id,
      locationId,
      rawXp: CONTRIBUTOR_XP_ACTIONS.COMMUNITY_POST,
      reason: "Publicação no mural comunitário da quadra",
    });

    return {
      postId: postRef.id,
      locationId,
      status: "ACTIVE" as VenueCommunityPostStatus,
      pointsAwarded: POINTS_POST_MESSAGE,
      ...xpSummary,
    };
  }
);

/**
 * Toggles LIKE or submits a FLAG for community self-moderation.
 * Posts reaching 3 distinct flags are automatically hidden.
 */
export const reactVenueCommunityMessage = secureCallable<{
  locationId: string;
  postId: string;
  action: VenueCommunityPostAction;
}>(
  {
    appCheck: !process.env.FUNCTIONS_EMULATOR,
    requireAuth: true,
    rateLimit: {maxRequests: 40, windowMs: 60000, keyPrefix: "venueReactMsg"},
    enableAuditLog: false,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const uid = request.auth.uid;
    const raw = request.data;
    if (!isRecord(raw)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const locationId = requireSafeDocId(raw.locationId, "locationId");
    const postId = requireSafeDocId(raw.postId, "postId");
    const action = requireEnum(raw.action, VENUE_COMMUNITY_POST_ACTIONS, "action");

    const {locRef: locationRef} = await getExistingLocation(locationId);
    const postRef = locationRef.collection(COMMUNITY_POSTS_SUBCOLLECTION).doc(postId);

    const outcome = await db().runTransaction(async (tx) => {
      const snap = await tx.get(postRef);
      if (!snap.exists) {
        throw new HttpsError("not-found", "Mensagem não encontrada.");
      }
      const data = snap.data() || {};
      const authorUid = String(data.author_uid || "");
      const currentStatus = String(data.status || "ACTIVE") as VenueCommunityPostStatus;
      const likedBy = Array.isArray(data.liked_by) ?
        data.liked_by.filter((id): id is string => typeof id === "string") :
        [];
      const flaggedBy = Array.isArray(data.flagged_by) ?
        data.flagged_by.filter((id): id is string => typeof id === "string") :
        [];

      if (action === "LIKE") {
        const alreadyLiked = likedBy.includes(uid);
        const nextLikedBy = alreadyLiked ?
          likedBy.filter((id) => id !== uid) :
          [...likedBy, uid];
        tx.update(postRef, {
          liked_by: nextLikedBy,
          likes_count: nextLikedBy.length,
          updated_at: FieldValue.serverTimestamp(),
        });
        return {
          status: currentStatus,
          likesCount: nextLikedBy.length,
          flagsCount: flaggedBy.length,
          likedByMe: !alreadyLiked,
        };
      }

      if (authorUid === uid) {
        throw new HttpsError(
          "failed-precondition",
          "Você não pode sinalizar a própria mensagem."
        );
      }

      const nextFlaggedBy = flaggedBy.includes(uid) ?
        flaggedBy :
        [...flaggedBy, uid];
      const shouldHide =
        currentStatus !== "HIDDEN_BY_COMMUNITY" &&
        nextFlaggedBy.length >= POST_FLAG_HIDE_THRESHOLD;
      const nextStatus: VenueCommunityPostStatus = shouldHide ?
        "HIDDEN_BY_COMMUNITY" :
        currentStatus;

      const patch: Record<string, unknown> = {
        flagged_by: nextFlaggedBy,
        flags_count: nextFlaggedBy.length,
        status: nextStatus,
        updated_at: FieldValue.serverTimestamp(),
      };
      if (shouldHide) {
        patch.hidden_at = FieldValue.serverTimestamp();
        patch.hidden_reason = "COMMUNITY_CONSENSUS";
      }
      tx.update(postRef, patch);

      return {
        status: nextStatus,
        likesCount: likedBy.length,
        flagsCount: nextFlaggedBy.length,
        likedByMe: likedBy.includes(uid),
      };
    });

    return {
      postId,
      locationId,
      action,
      ...outcome,
    };
  }
);

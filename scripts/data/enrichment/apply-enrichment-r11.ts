#!/usr/bin/env node
/**
 * Non-destructive Firestore applier for R11 multi-source venue enrichment.
 * Usage:
 *   VENUES_PROJECT_ID=futebadosparcas NODE_PATH=functions/node_modules node --experimental-strip-types scripts/data/enrichment/apply-enrichment-r11.ts [--execute] [--apply-dedup] [plan.json]
 */

import * as fs from "fs";
import * as path from "path";
import { getApps, initializeApp } from "firebase-admin/app";
import { FieldValue, getFirestore } from "firebase-admin/firestore";

interface FieldPatchItem {
  fieldId: string;
  fieldName?: string;
  patch: Record<string, unknown>;
}

interface EnrichmentPlanItem {
  locationId: string;
  name?: string;
  city?: string;
  state?: string;
  isCuratedPreImport?: boolean;
  coordUpgraded?: boolean;
  patch: Record<string, unknown>;
  fieldPatches?: FieldPatchItem[];
  fieldsToCreate: Array<{
    name: string;
    type: string;
    surface?: string | null;
    is_covered?: boolean;
  }>;
  completenessBefore?: number;
  completenessAfter?: number;
}

interface DedupProposal {
  duplicateLocationId: string;
  duplicateName?: string;
  canonicalLocationId: string;
  canonicalName?: string;
  city?: string;
  state?: string;
  gamesCountOnDuplicate: number;
  reasons: string[];
  proposedPatch: Record<string, unknown>;
}

interface EnrichmentPayload {
  generatedAt: string;
  round?: string;
  totalLocations: number;
  locationsUpdated: number;
  fieldsToCreateTotal: number;
  dedupProposals?: DedupProposal[];
  plans: EnrichmentPlanItem[];
}

const AGGREGATE_OVERRIDE_ALLOWED = new Set([
  "profile_completeness_score",
  "profile_completeness_missing",
  "is_partner_verified",
  "active_field_surfaces",
  "has_covered_field",
  "field_count",
  "has_active_fields",
  "primary_field_type",
  "active_field_types",
  "amenities_normalized",
  "external_data",
]);

const MAX_BATCH_OPS = 400;

function normalizeCompareText(value: unknown): string {
  if (typeof value !== "string") return "";
  return value
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function isEmptyLiveValue(val: unknown): boolean {
  if (val === undefined || val === null) return true;
  if (typeof val === "string") return val.trim().length === 0;
  if (Array.isArray(val)) {
    return val.every((x) => typeof x !== "string" || x.trim().length === 0);
  }
  if (typeof val === "object") return Object.keys(val as Record<string, unknown>).length === 0;
  return false;
}

function isLegacyPhotoObjectValue(key: string, val: unknown): boolean {
  if (key === "photo_url") {
    return Boolean(val && typeof val === "object" && !Array.isArray(val));
  }
  if (key === "photos" && Array.isArray(val)) {
    return val.some((x) => Boolean(x && typeof x === "object"));
  }
  return false;
}

function isLiveFieldLocked(liveData: Record<string, unknown>, key: string): boolean {
  if (liveData.locked === true) return true;
  if (Array.isArray(liveData.locked_fields) && liveData.locked_fields.includes(key)) {
    return true;
  }
  if (
    liveData.field_locks &&
    typeof liveData.field_locks === "object" &&
    (liveData.field_locks as Record<string, unknown>)[key] === true
  ) {
    return true;
  }
  return false;
}

function isLowPrecisionCentroidLiveCoord(liveData: Record<string, unknown>): boolean {
  const ext = liveData.external_data as Record<string, unknown> | undefined;
  const prov = ext?.field_provenance as Record<string, unknown> | undefined;
  const latProv = prov?.latitude as Record<string, unknown> | undefined;
  const src = latProv?.source;
  const precision = latProv?.precision;
  return src === "brasilapi_cep_v2" || (src === "osm_nominatim" && precision !== "exact");
}

async function main() {
  const args = process.argv.slice(2);
  const execute = args.includes("--execute");
  const applyDedup = args.includes("--apply-dedup");
  const planPathArg = args.find((a) => !a.startsWith("--"));
  const planPath = planPathArg || path.resolve("scripts/data/enrichment/enrichment-r11-multi-source.json");

  if (!fs.existsSync(planPath)) {
    console.error(`Plan file not found: ${planPath}`);
    process.exit(1);
  }

  const payload = JSON.parse(fs.readFileSync(planPath, "utf-8")) as EnrichmentPayload;
  const projectId = process.env.VENUES_PROJECT_ID || "futebadosparcas";
  if (getApps().length === 0) {
    initializeApp({ projectId });
  }
  const db = getFirestore();

  let batch = db.batch();
  let ops = 0;
  let locationsPatched = 0;
  let fieldsCreated = 0;
  let fieldsPatched = 0;
  let coordsUpgraded = 0;
  let skippedExistingKeys = 0;
  let skippedLockedKeys = 0;
  let skippedNonEmptyFieldsSubcol = 0;
  let skippedUnimportedCurated = 0;
  let dedupsApplied = 0;
  let dedupsSkippedWithGames = 0;
  const overwrittenOwnerWarnings: Array<{ locationId: string; key: string }> = [];

  const commitIfNeeded = async (force = false) => {
    if (ops === 0) return;
    if (force || ops >= MAX_BATCH_OPS) {
      if (execute) {
        await batch.commit();
      }
      batch = db.batch();
      ops = 0;
    }
  };

  // Pre-index city docs for any curated pre-import plans (`curated:...`)
  const curatedCities = Array.from(
    new Set(
      payload.plans
        .filter((p) => p.locationId.startsWith("curated:") && p.city)
        .map((p) => String(p.city)),
    ),
  );
  const cityLookup = new Map<string, FirebaseFirestore.QueryDocumentSnapshot>();
  for (const city of curatedCities) {
    const snap = await db.collection("locations").where("city", "==", city).get();
    for (const d of snap.docs) {
      const k = `${normalizeCompareText(city)}::${normalizeCompareText(d.get("name"))}`;
      cityLookup.set(k, d);
    }
  }

  for (const item of payload.plans) {
    let locRef = db.collection("locations").doc(item.locationId);
    let snap: FirebaseFirestore.DocumentSnapshot | null = null;

    if (item.locationId.startsWith("curated:")) {
      const k = `${normalizeCompareText(item.city)}::${normalizeCompareText(item.name)}`;
      const matched = cityLookup.get(k);
      if (!matched) {
        skippedUnimportedCurated += 1;
        continue;
      }
      locRef = matched.ref;
      snap = matched;
    } else {
      snap = await locRef.get();
      if (!snap.exists) {
        continue;
      }
    }

    const liveData = (snap.data() || {}) as Record<string, unknown>;
    const safePatch: Record<string, unknown> = {};
    let locCoordUpgraded = false;

    for (const [key, val] of Object.entries(item.patch || {})) {
      if (AGGREGATE_OVERRIDE_ALLOWED.has(key)) {
        if (key === "external_data" && liveData.external_data && typeof liveData.external_data === "object") {
          const prevExt = liveData.external_data as Record<string, unknown>;
          const nextExt = val as Record<string, unknown>;
          safePatch[key] = {
            ...prevExt,
            ...nextExt,
            field_provenance: {
              ...((prevExt.field_provenance as Record<string, unknown>) || {}),
              ...((nextExt.field_provenance as Record<string, unknown>) || {}),
            },
          };
        } else {
          safePatch[key] = val;
        }
        continue;
      }

      if (isLiveFieldLocked(liveData, key)) {
        skippedLockedKeys += 1;
        continue;
      }

      if (key === "opening_time" || key === "closing_time") {
        const isDefaultHours =
          liveData.opening_time === "08:00" && liveData.closing_time === "23:59";
        if (isEmptyLiveValue(liveData[key]) || isDefaultHours) {
          safePatch[key] = val;
        } else {
          skippedExistingKeys += 1;
        }
        continue;
      }

      if ((key === "latitude" || key === "longitude") && item.coordUpgraded === true) {
        if (isEmptyLiveValue(liveData[key]) || isLowPrecisionCentroidLiveCoord(liveData)) {
          safePatch[key] = val;
          locCoordUpgraded = true;
          continue;
        }
      }

      if (key === "time_zone") {
        const isUnverifiedDefaultTz =
          liveData.time_zone === "America/Sao_Paulo" &&
          liveData.owner_id === "system-venue-import" &&
          liveData.is_verified !== true;
        if (isEmptyLiveValue(liveData[key]) || isUnverifiedDefaultTz) {
          safePatch[key] = val;
        } else {
          skippedExistingKeys += 1;
        }
        continue;
      }

      if (key === "description") {
        const liveDesc = typeof liveData.description === "string" ? liveData.description.trim() : "";
        const isImporterStub =
          liveData.owner_id === "system-venue-import" &&
          /^.+ — quadras? de futebol em .+\.$/.test(liveDesc);
        if (isEmptyLiveValue(liveData[key]) || isImporterStub) {
          safePatch[key] = val;
          continue;
        }
      }

      if (isEmptyLiveValue(liveData[key]) || isLegacyPhotoObjectValue(key, liveData[key])) {
        safePatch[key] = val;
      } else {
        skippedExistingKeys += 1;
        overwrittenOwnerWarnings.push({ locationId: locRef.id, key });
      }
    }

    if (locCoordUpgraded) {
      coordsUpgraded += 1;
    }

    let createdForLoc = 0;
    if (item.fieldsToCreate && item.fieldsToCreate.length > 0) {
      const existingFieldsSnap = await locRef.collection("fields").limit(1).get();
      if (existingFieldsSnap.empty) {
        for (const f of item.fieldsToCreate) {
          const fieldDocRef = locRef.collection("fields").doc();
          if (execute) {
            batch.set(fieldDocRef, {
              location_id: locRef.id,
              name: f.name,
              type: f.type,
              description: null,
              photo_url: null,
              is_active: true,
              hourly_price: 0,
              photos: [],
              managers: [],
              surface: f.surface ?? null,
              is_covered: Boolean(f.is_covered),
              players_per_team: null,
              min_booking_minutes: 60,
              created_at: FieldValue.serverTimestamp(),
              updated_at: FieldValue.serverTimestamp(),
            });
          }
          ops += 1;
          createdForLoc += 1;
          fieldsCreated += 1;
          await commitIfNeeded(false);
        }
      } else {
        skippedNonEmptyFieldsSubcol += 1;
        delete safePatch.field_count;
        delete safePatch.has_active_fields;
        delete safePatch.primary_field_type;
        delete safePatch.active_field_types;
      }
    }

    if (item.fieldPatches && item.fieldPatches.length > 0 && liveData.locked !== true) {
      let fieldsSnapCache: FirebaseFirestore.QuerySnapshot | null = null;
      for (const fp of item.fieldPatches) {
        let fRef: FirebaseFirestore.DocumentReference | null = null;
        let fSnap: FirebaseFirestore.DocumentSnapshot | null = null;
        if (!fp.fieldId.startsWith("pre_field_")) {
          fRef = locRef.collection("fields").doc(fp.fieldId);
          fSnap = await fRef.get();
        } else if (fp.fieldName) {
          if (!fieldsSnapCache) {
            fieldsSnapCache = await locRef.collection("fields").get();
          }
          const matchedField = fieldsSnapCache.docs.find((d) => d.get("name") === fp.fieldName);
          if (matchedField) {
            fRef = matchedField.ref;
            fSnap = matchedField;
          }
        }
        if (!fRef || !fSnap || !fSnap.exists) continue;
        const fLive = (fSnap.data() || {}) as Record<string, unknown>;
        if (fLive.locked === true) continue;
        const fSafe: Record<string, unknown> = {};
        if (fp.patch.surface && isEmptyLiveValue(fLive.surface)) {
          fSafe.surface = fp.patch.surface;
        }
        if (fp.patch.is_covered === true && fLive.is_covered !== true) {
          fSafe.is_covered = true;
        }
        if (Object.keys(fSafe).length > 0) {
          if (execute) {
            batch.update(fRef, {
              ...fSafe,
              updated_at: FieldValue.serverTimestamp(),
            });
          }
          ops += 1;
          fieldsPatched += 1;
          await commitIfNeeded(false);
        }
      }
    }

    if (Object.keys(safePatch).length > 0) {
      if (execute) {
        batch.update(locRef, {
          ...safePatch,
          updated_at: FieldValue.serverTimestamp(),
          updated_by: "system-enrichment-r11",
        });
      }
      ops += 1;
      locationsPatched += 1;
      await commitIfNeeded(false);
    }

    if (createdForLoc > 0 && !safePatch.field_count && execute) {
      batch.update(locRef, {
        field_count: createdForLoc,
        has_active_fields: true,
        updated_at: FieldValue.serverTimestamp(),
      });
      ops += 1;
      await commitIfNeeded(false);
    }
  }

  if (applyDedup && Array.isArray(payload.dedupProposals)) {
    for (const dp of payload.dedupProposals) {
      if (dp.duplicateLocationId.startsWith("curated:")) continue;
      const dupRef = db.collection("locations").doc(dp.duplicateLocationId);
      const dupSnap = await dupRef.get();
      if (!dupSnap.exists) continue;
      const dupData = (dupSnap.data() || {}) as Record<string, unknown>;
      if (dupData.is_verified === true || dupData.locked === true || dupData.is_active === false) {
        continue;
      }
      const gamesSnap = await db
        .collection("games")
        .where("location_id", "==", dp.duplicateLocationId)
        .limit(1)
        .get();
      if (!gamesSnap.empty) {
        dedupsSkippedWithGames += 1;
        continue;
      }
      if (execute) {
        const prevExt = (dupData.external_data as Record<string, unknown>) || {};
        batch.update(dupRef, {
          is_active: false,
          publication_status: "SUSPENDED",
          operational_status: "DUPLICATE",
          external_data: {
            ...prevExt,
            duplicate_of: dp.canonicalLocationId,
            dedup_reasons: dp.reasons,
          },
          updated_at: FieldValue.serverTimestamp(),
          updated_by: "system-enrichment-r11",
        });
      }
      ops += 1;
      dedupsApplied += 1;
      await commitIfNeeded(false);
    }
  }

  await commitIfNeeded(true);

  console.log(
    JSON.stringify(
      {
        mode: execute ? "EXECUTE" : "DRY_RUN",
        applyDedup,
        projectId,
        plansScanned: payload.plans.length,
        locationsPatched,
        fieldsCreated,
        fieldsPatched,
        coordsUpgraded,
        skippedExistingKeys,
        skippedLockedKeys,
        skippedNonEmptyFieldsSubcol,
        skippedUnimportedCurated,
        dedupsApplied,
        dedupsSkippedWithGames,
        destructiveOverwritesBlocked: overwrittenOwnerWarnings.length,
      },
      null,
      2,
    ),
  );
}

main().catch((err) => {
  console.error("[apply-enrichment-r11] FAILED:", err);
  process.exit(1);
});

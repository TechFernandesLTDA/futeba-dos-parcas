#!/usr/bin/env node
/**
 * Non-destructive Firestore applier for R10 multi-source venue enrichment.
 * Usage:
 *   VENUES_PROJECT_ID=futebadosparcas NODE_PATH=functions/node_modules node --experimental-strip-types scripts/data/enrichment/apply-enrichment-r10.ts [--execute]
 */

import * as fs from "fs";
import * as path from "path";
import { getApps, initializeApp } from "firebase-admin/app";
import { FieldValue, getFirestore } from "firebase-admin/firestore";

interface EnrichmentPlanItem {
  locationId: string;
  name?: string;
  city?: string;
  state?: string;
  patch: Record<string, unknown>;
  fieldsToCreate: Array<{
    name: string;
    type: string;
    surface?: string | null;
    is_covered?: boolean;
  }>;
  completenessBefore?: number;
  completenessAfter?: number;
}

interface EnrichmentPayload {
  generatedAt: string;
  totalLocations: number;
  locationsUpdated: number;
  fieldsToCreateTotal: number;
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
  "external_data",
]);

const MAX_BATCH_OPS = 400;

function isEmptyLiveValue(val: unknown): boolean {
  if (val === undefined || val === null) return true;
  if (typeof val === "string") return val.trim().length === 0;
  if (Array.isArray(val)) return val.length === 0;
  if (typeof val === "object") return Object.keys(val as Record<string, unknown>).length === 0;
  return false;
}

async function main() {
  const args = process.argv.slice(2);
  const execute = args.includes("--execute");
  const planPathArg = args.find((a) => !a.startsWith("--"));
  const planPath = planPathArg || path.resolve("scripts/data/enrichment/enrichment-r10-multi-source.json");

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
  let skippedExistingKeys = 0;
  let skippedNonEmptyFieldsSubcol = 0;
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

  for (const item of payload.plans) {
    const locRef = db.collection("locations").doc(item.locationId);
    const snap = await locRef.get();
    if (!snap.exists) {
      continue;
    }
    const liveData = snap.data() || {};
    const safePatch: Record<string, unknown> = {};

    for (const [key, val] of Object.entries(item.patch || {})) {
      if (AGGREGATE_OVERRIDE_ALLOWED.has(key)) {
        safePatch[key] = val;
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
      if (isEmptyLiveValue(liveData[key])) {
        safePatch[key] = val;
      } else {
        skippedExistingKeys += 1;
        overwrittenOwnerWarnings.push({ locationId: item.locationId, key });
      }
    }

    let createdForLoc = 0;
    if (item.fieldsToCreate && item.fieldsToCreate.length > 0) {
      const existingFieldsSnap = await locRef.collection("fields").limit(1).get();
      if (existingFieldsSnap.empty) {
        for (const f of item.fieldsToCreate) {
          const fieldDocRef = locRef.collection("fields").doc();
          if (execute) {
            batch.set(fieldDocRef, {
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

    if (Object.keys(safePatch).length > 0) {
      if (execute) {
        batch.update(locRef, {
          ...safePatch,
          updated_at: FieldValue.serverTimestamp(),
          updated_by: "system-enrichment-r10",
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

  await commitIfNeeded(true);

  console.log(
    JSON.stringify(
      {
        mode: execute ? "EXECUTE" : "DRY_RUN",
        projectId,
        plansScanned: payload.plans.length,
        locationsPatched,
        fieldsCreated,
        skippedExistingKeys,
        skippedNonEmptyFieldsSubcol,
        destructiveOverwritesBlocked: overwrittenOwnerWarnings.length,
      },
      null,
      2,
    ),
  );
}

main().catch((err) => {
  console.error("[apply-enrichment-r10] FAILED:", err);
  process.exit(1);
});

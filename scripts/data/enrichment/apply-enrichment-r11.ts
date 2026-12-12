#!/usr/bin/env node
/**
 * Non-destructive Firestore applier for R11 deep venue enrichment & corrections.
 * Usage:
 *   VENUES_PROJECT_ID=futebadosparcas NODE_PATH=functions/node_modules node --experimental-strip-types scripts/data/enrichment/apply-enrichment-r11.ts [--execute]
 */

import * as fs from "fs";
import * as path from "path";
import { getApps, initializeApp } from "firebase-admin/app";
import { FieldValue, getFirestore } from "firebase-admin/firestore";

interface R11PlanItem {
  locationId: string;
  name?: string;
  patch: Record<string, unknown>;
  fieldPatches?: Array<{ fieldId: string; patch: Record<string, unknown> }>;
}

interface R11Payload {
  plans: R11PlanItem[];
}

const AGGREGATE_OVERRIDE_ALLOWED = new Set([
  "profile_completeness_score",
  "profile_completeness_missing",
  "is_partner_verified",
  "active_field_surfaces",
  "has_covered_field",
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
  const planPath = planPathArg || path.resolve("scripts/data/enrichment/enrichment-r11-multi-source.json");

  const payload = JSON.parse(fs.readFileSync(planPath, "utf-8")) as R11Payload;
  const projectId = process.env.VENUES_PROJECT_ID || "futebadosparcas";
  if (getApps().length === 0) {
    initializeApp({ projectId });
  }
  const db = getFirestore();

  let batch = db.batch();
  let ops = 0;
  let locationsPatched = 0;
  let fieldSubdocsPatched = 0;
  let totalKeysWritten = 0;
  let skippedExistingKeys = 0;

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
    if (!snap.exists) continue;
    const liveData = snap.data() || {};
    const safePatch: Record<string, unknown> = {};

    for (const [key, val] of Object.entries(item.patch || {})) {
      if (AGGREGATE_OVERRIDE_ALLOWED.has(key)) {
        safePatch[key] = val;
        continue;
      }
      if (isEmptyLiveValue(liveData[key])) {
        safePatch[key] = val;
        totalKeysWritten += 1;
      } else {
        skippedExistingKeys += 1;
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

    for (const fp of item.fieldPatches || []) {
      const fRef = locRef.collection("fields").doc(fp.fieldId);
      const fSnap = await fRef.get();
      if (!fSnap.exists) continue;
      const fLive = fSnap.data() || {};
      const safeFPatch: Record<string, unknown> = {};
      for (const [fk, fv] of Object.entries(fp.patch)) {
        if (isEmptyLiveValue(fLive[fk])) {
          safeFPatch[fk] = fv;
        }
      }
      if (Object.keys(safeFPatch).length > 0) {
        if (execute) {
          batch.update(fRef, {
            ...safeFPatch,
            updated_at: FieldValue.serverTimestamp(),
          });
        }
        ops += 1;
        fieldSubdocsPatched += 1;
        totalKeysWritten += Object.keys(safeFPatch).length;
        await commitIfNeeded(false);
      }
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
        fieldSubdocsPatched,
        totalKeysWritten,
        skippedExistingKeys,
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

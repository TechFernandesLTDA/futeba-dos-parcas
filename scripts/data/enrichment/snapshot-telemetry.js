#!/usr/bin/env node
/**
 * Read-only telemetry aggregator for existing Futeba locations:
 * collects per-location game activity, GPS/QR check-in reliability signals,
 * observed operating hours, and multidimensional reviews + keyword hints.
 */
const fs = require('fs');
const admin = require('firebase-admin');

const projectId = process.env.VENUES_PROJECT_ID || 'futebadosparcas';
if (!admin.apps.length) {
  admin.initializeApp({ projectId });
}
const db = admin.firestore();

function parseHour(timeStr) {
  if (typeof timeStr !== 'string') return null;
  const m = /^([01]?\d|2[0-3]):([0-5]\d)/.exec(timeStr.trim());
  return m ? Number(m[1]) : null;
}

async function main() {
  const outPath = process.argv[2] || '/tmp/futeba-telemetry-snapshot.json';
  const byLocation = {};
  const ensure = (locId) => {
    if (!byLocation[locId]) {
      byLocation[locId] = {
        gamesCount: 0,
        finishedGamesCount: 0,
        lastGameDate: null,
        observedHours: [],
        observedIsoDays: [],
        gpsCheckinCount: 0,
        qrCheckinCount: 0,
        manualPresenceCount: 0,
        ratingsPitch: [],
        ratingsLighting: [],
        ratingsFacilities: [],
        ratingsService: [],
        reviewComments: [],
      };
    }
    return byLocation[locId];
  };

  console.error(`[snapshot-telemetry] Scanning games in ${projectId}...`);
  const gamesSnap = await db.collection('games').get();
  for (const doc of gamesSnap.docs) {
    const g = doc.data();
    const locId = g.location_id || g.locationId;
    if (typeof locId !== 'string' || !locId.trim()) continue;
    if (g.deleted_at || g.deletedAt || g.status === 'CANCELLED') continue;

    const bucket = ensure(locId.trim());
    bucket.gamesCount += 1;
    if (g.status === 'FINISHED') bucket.finishedGamesCount += 1;

    if (typeof g.date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(g.date)) {
      if (!bucket.lastGameDate || g.date > bucket.lastGameDate) {
        bucket.lastGameDate = g.date;
      }
      const dt = new Date(`${g.date}T12:00:00Z`);
      if (!Number.isNaN(dt.getTime())) {
        const jsDay = dt.getUTCDay();
        const isoDay = jsDay === 0 ? 7 : jsDay;
        if (!bucket.observedIsoDays.includes(isoDay)) {
          bucket.observedIsoDays.push(isoDay);
        }
      }
    }

    const hr = parseHour(g.time);
    if (hr !== null) {
      bucket.observedHours.push(hr);
    }

    const sig = g.validation_signals_summary;
    if (sig && typeof sig === 'object') {
      bucket.gpsCheckinCount += Number(sig.gps_checkin_count || 0);
      bucket.qrCheckinCount += Number(sig.qr_checkin_count || 0);
      bucket.manualPresenceCount += Number(sig.manual_presence_count || 0);
    }
  }

  console.error('[snapshot-telemetry] Scanning locations reviews subcollections...');
  const reviewsSnap = await db.collectionGroup('reviews').get();
  for (const doc of reviewsSnap.docs) {
    const parentLoc = doc.ref.parent?.parent;
    if (!parentLoc || parentLoc.parent?.id !== 'locations') continue;
    const locId = parentLoc.id;
    const r = doc.data();
    const bucket = ensure(locId);

    const pushNum = (arr, v) => {
      if (typeof v === 'number' && Number.isFinite(v) && v >= 1 && v <= 5) arr.push(v);
    };
    pushNum(bucket.ratingsPitch, r.rating_pitch ?? r.ratingPitch ?? r.pitch_rating);
    pushNum(bucket.ratingsLighting, r.rating_lighting ?? r.ratingLighting ?? r.lighting_rating);
    pushNum(bucket.ratingsFacilities, r.rating_facilities ?? r.ratingFacilities ?? r.facilities_rating);
    pushNum(bucket.ratingsService, r.rating_service ?? r.ratingService ?? r.service_rating);
    if (typeof r.comment === 'string' && r.comment.trim()) {
      bucket.reviewComments.push(r.comment.trim().slice(0, 240));
    }
  }

  const avg = (arr) =>
    arr.length ? Number((arr.reduce((s, x) => s + x, 0) / arr.length).toFixed(2)) : null;

  const summary = {};
  for (const [locId, b] of Object.entries(byLocation)) {
    const totalSignals = b.gpsCheckinCount + b.qrCheckinCount + b.manualPresenceCount;
    const gpsReliability = totalSignals >= 3 ? Number((b.gpsCheckinCount / totalSignals).toFixed(2)) : null;
    summary[locId] = {
      gamesCount: b.gamesCount,
      finishedGamesCount: b.finishedGamesCount,
      lastGameDate: b.lastGameDate,
      minObservedHour: b.observedHours.length ? Math.min(...b.observedHours) : null,
      maxObservedHour: b.observedHours.length ? Math.max(...b.observedHours) : null,
      observedIsoDays: b.observedIsoDays.sort((a, c) => a - c),
      gpsCheckinReliability: gpsReliability,
      recommendedCheckinMethod:
        gpsReliability !== null && gpsReliability < 0.6 ? 'QR' : 'GPS',
      ratingPitch: avg(b.ratingsPitch),
      ratingLighting: avg(b.ratingsLighting),
      ratingFacilities: avg(b.ratingsFacilities),
      ratingService: avg(b.ratingsService),
      reviewComments: b.reviewComments.slice(0, 25),
    };
  }

  const payload = {
    projectId,
    capturedAt: new Date().toISOString(),
    locationsWithTelemetry: Object.keys(summary).length,
    gamesScanned: gamesSnap.size,
    reviewsScanned: reviewsSnap.size,
    byLocation: summary,
  };
  fs.writeFileSync(outPath, JSON.stringify(payload, null, 2));
  console.log(
    JSON.stringify({
      ok: true,
      outPath,
      gamesScanned: gamesSnap.size,
      reviewsScanned: reviewsSnap.size,
      locationsWithTelemetry: Object.keys(summary).length,
    }),
  );
  process.exit(0);
}

main().catch((err) => {
  console.error('[snapshot-telemetry] FAILED:', err);
  process.exit(1);
});

/**
 * SECFIX #442: Denormalização de location_lat/lng pra reduzir
 * precisão em reads públicos (LGPD).
 *
 * STAGE 1 (este PR):
 * - Trigger onGameWritten denormaliza location_lat/lng →
 *   location_lat_approx/lng_approx (3 decimais ~111m) automaticamente
 * - Callable denormalizeGameLocations (ADMIN one-shot) backfill games
 *   existentes
 * - Reads continuam expondo lat/lng exato (backward compat)
 *
 * STAGE 2 (PR futuro):
 * - Repos clientes lêem location_*_approx pra reads públicos
 * - Rules: bloquear leitura de location_lat/lng exato pra
 *   non-confirmed/non-owner
 *
 * Trade-off: 3 decimais = ~111m precisão (suficiente pra "está em SP
 * zona oeste" mas não pra inferir endereço residencial exato).
 */
import {onCall, HttpsError} from "firebase-functions/v2/https";
import {onDocumentWritten} from "firebase-functions/v2/firestore";
import * as admin from "firebase-admin";
import {FieldPath} from "firebase-admin/firestore";
import {logger} from "firebase-functions/v2";
import {FUNCTION_REGION} from "../constants";

/**
 * Arredonda número pra N casas decimais.
 * 3 decimais = ~111m precisão geográfica
 * (suficiente pra "região do bairro", insuficiente pra endereço).
 *
 * @param {number} value - Valor a arredondar
 * @param {number} decimals - Casas decimais (default 3)
 * @return {number} Valor arredondado
 */
function roundCoord(value: number, decimals = 3): number {
  const factor = 10 ** decimals;
  return Math.round(value * factor) / factor;
}

/**
 * Detecta se coords mudaram comparando before/after.
 *
 * @param {admin.firestore.DocumentData|undefined} before - Estado antes
 * @param {admin.firestore.DocumentData|undefined} after - Estado depois
 * @return {boolean} true se mudaram
 */
function coordsChanged(
  before: admin.firestore.DocumentData | undefined,
  after: admin.firestore.DocumentData | undefined
): boolean {
  if (!before && !after) return false;
  if (!before || !after) return true;
  return (
    before.location_lat !== after.location_lat ||
    before.location_lng !== after.location_lng
  );
}

/**
 * Verifica se coordenadas geográficas são números finitos dentro dos limites válidos.
 *
 * @param {unknown} lat - Latitude
 * @param {unknown} lng - Longitude
 * @return {boolean} true se ambas forem finitas e válidas
 */
function hasValidCoordinates(lat: unknown, lng: unknown): boolean {
  return (
    typeof lat === "number" &&
    typeof lng === "number" &&
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    lat >= -90 &&
    lat <= 90 &&
    lng >= -180 &&
    lng <= 180
  );
}

/**
 * Detecta se approx fields já estão calculados corretamente.
 * Evita writes recursivos (trigger -> write -> trigger -> ...).
 *
 * @param {admin.firestore.DocumentData} data - Doc data
 * @return {boolean} true se approx já reflete coords reais
 */
function approxAlreadyCorrect(
  data: admin.firestore.DocumentData
): boolean {
  if (!hasValidCoordinates(data.location_lat, data.location_lng)) {
    return true; // sem coords válidas, nada a fazer (previne loop em NaN)
  }
  const expectedLat = roundCoord(data.location_lat as number);
  const expectedLng = roundCoord(data.location_lng as number);
  return (
    data.location_lat_approx === expectedLat &&
    data.location_lng_approx === expectedLng
  );
}

/**
 * Trigger: calcula location_*_approx automaticamente quando
 * coords mudarem. Idempotente, pula se já correto.
 */
export const onGameWrittenDenormalizeLocation =
  onDocumentWritten(
    {
      region: FUNCTION_REGION,
      document: "games/{gameId}",
    },
    async (event) => {
      const gameId = event.params.gameId;
      const before = event.data?.before.data();
      const after = event.data?.after.data();

      // Doc deletado — nada a fazer
      if (!after) return;

      // Coords não mudaram E approx já correto — skip
      if (
        !coordsChanged(before, after) &&
        approxAlreadyCorrect(after)
      ) {
        return;
      }

      // Sem coords válidas — skip (previne loop infinito em NaN/out-of-bounds)
      if (!hasValidCoordinates(after.location_lat, after.location_lng)) {
        return;
      }

      const latApprox = roundCoord(after.location_lat as number);
      const lngApprox = roundCoord(after.location_lng as number);

      // Já correto (proteção extra contra loop)
      if (
        after.location_lat_approx === latApprox &&
        after.location_lng_approx === lngApprox
      ) {
        return;
      }

      try {
        await admin.firestore()
          .doc(`games/${gameId}`)
          .update({
            location_lat_approx: latApprox,
            location_lng_approx: lngApprox,
          });
        logger.info(
          `[GAME_LOC] Denormalized ${gameId}: ` +
            `(${latApprox}, ${lngApprox})`
        );
      } catch (err) {
        logger.error(
          `[GAME_LOC] Failed to denormalize ${gameId}:`,
          err
        );
      }
    }
  );

/**
 * Callable one-shot: backfill location_*_approx em games
 * existentes. Apenas ADMIN. Deve rodar 1x após deploy.
 */
export const denormalizeGameLocations = onCall(
  {
    region: FUNCTION_REGION,
    // FIX SEC-2026-05-08: enforce App Check em prod. Callable ADMIN manipula
    // games em batch — não deve aceitar chamada não-verificada.
    enforceAppCheck: !process.env.FUNCTIONS_EMULATOR,
    consumeAppCheckToken: true,
    timeoutSeconds: 540,
    memory: "512MiB",
  },
  async (request) => {
    try {
      const {auth} = request;
      if (!auth) {
        throw new HttpsError(
          "unauthenticated",
          "Login obrigatório"
        );
      }

      if (auth.token?.role !== "ADMIN") {
        throw new HttpsError(
          "permission-denied",
          "Apenas ADMIN pode rodar denormalização"
        );
      }

      const db = admin.firestore();

      let updated = 0;
      let skipped = 0;
      const errors: Array<{gameId: string; error: string}> = [];

      // FIX #758: cursor-based pagination para evitar OOM em coleções grandes.
      // Antes: db.collection("games").get() materializava TODOS os docs em memória.
      const PAGE_SIZE = 500;
      let lastDoc:
      admin.firestore.QueryDocumentSnapshot | undefined;
      let pageIndex = 0;

      while (true) {
        let q = db
          .collection("games")
          .orderBy(FieldPath.documentId())
          .limit(PAGE_SIZE);
        if (lastDoc) q = q.startAfter(lastDoc);

        const page = await q.get();
        if (page.empty) break;

        const batch = db.batch();
        let chunkUpdates = 0;

        for (const doc of page.docs) {
          const data = doc.data();

          if (!hasValidCoordinates(data.location_lat, data.location_lng)) {
            skipped++;
            continue;
          }

          const latApprox = roundCoord(data.location_lat as number);
          const lngApprox = roundCoord(data.location_lng as number);

          if (
            data.location_lat_approx === latApprox &&
          data.location_lng_approx === lngApprox
          ) {
            skipped++;
            continue;
          }

          batch.update(doc.ref, {
            location_lat_approx: latApprox,
            location_lng_approx: lngApprox,
          });
          chunkUpdates++;
        }

        if (chunkUpdates > 0) {
          try {
            await batch.commit();
            updated += chunkUpdates;
          } catch (err) {
            logger.error(
              `[GAME_LOC_BACKFILL] Página ${pageIndex} failed:`,
              err
            );
            for (const doc of page.docs) {
              errors.push({
                gameId: doc.id,
                error: err instanceof Error ? err.message : String(err),
              });
            }
          }
        }

        lastDoc = page.docs[page.docs.length - 1];
        pageIndex++;
        if (page.size < PAGE_SIZE) break;
      }

      logger.info(
        `[GAME_LOC_BACKFILL] Done: ${updated} updated, ` +
        `${skipped} skipped, ${errors.length} errors`
      );

      return {
        success: true,
        updated,
        skipped,
        errors,
        total: updated + skipped + errors.length,
      };
    } catch (error) {
      if (error instanceof HttpsError) throw error;
      logger.error("denormalizeGameLocations failed", {error, uid: request.auth?.uid});
      throw new HttpsError("internal", "An unexpected error occurred");
    }
  }
);

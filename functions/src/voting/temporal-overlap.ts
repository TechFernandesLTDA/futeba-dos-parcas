/**
 * SECFIX #430 / FIX #2797: Detector de overlap temporal de confirmacoes.
 *
 * Trigger onDocumentCreated em confirmations/{confId} que valida
 * se o usuario tem confirmacao em outro jogo no mesmo horario.
 *
 * Strategy:
 * - Detecta overlap (game start/end +/- 30min buffer)
 * - Marca confirmation como suspicious_overlap=true
 * - Loga audit_logs OVERLAP_DETECTED
 * - NAO deleta automaticamente (evita break de edge cases)
 * - onGameFinished (index.ts) lê a flag e NEGA XP, estatísticas e
 *   participação na season ao jogador flagado. O jogador não conta
 *   para MIN_PLAYERS. Veja FIX #2797 em index.ts.
 */
import {onDocumentWritten} from "firebase-functions/v2/firestore";
import {logger} from "firebase-functions/v2";
import {FieldValue} from "firebase-admin/firestore";
import {db} from "../_db";
import {batchGetDocs} from "../utils/firestore-batch";
import {FUNCTION_REGION} from "../constants";

interface GameTimeWindow {
  start: number;
  end: number;
}

/**
 * Computa janela [start, end] em ms epoch para um jogo.
 * Considera duration default 90min, buffer 30min cada lado.
 *
 * @param {Record<string, unknown>} gameData Dados do jogo do Firestore.
 * @return {GameTimeWindow | null} Janela em ms epoch, null se data invalida.
 */
function getGameWindow(
  gameData: Record<string, unknown>,
): GameTimeWindow | null {
  const dateRaw = gameData.date_time ??
    gameData.dateTime ??
    gameData.date;
  if (!dateRaw) return null;

  let startMs: number;
  if (
    typeof dateRaw === "object" &&
    dateRaw !== null &&
    "toDate" in dateRaw
  ) {
    startMs = (dateRaw as {toDate: () => Date})
      .toDate()
      .getTime();
  } else if (typeof dateRaw === "string") {
    startMs = new Date(dateRaw).getTime();
  } else {
    return null;
  }

  if (isNaN(startMs)) return null;

  const durationMin = (gameData.duration_minutes as number) ?? 90;
  const bufferMs = 30 * 60 * 1000;
  return {
    start: startMs - bufferMs,
    end: startMs + durationMin * 60 * 1000 + bufferMs,
  };
}

export const onConfirmationCreated = onDocumentWritten(
  {
    document: "confirmations/{confId}",
    // FIX #752: region deve coincidir com database southamerica-east1
    // (era us-central1 — trigger nunca disparava em prod)
    region: FUNCTION_REGION,
  },
  async (event) => {
    const rawData = event.data as unknown as {
      before?: {data?: () => Record<string, unknown> | undefined};
      after?: {
        data?: () => Record<string, unknown> | undefined;
        ref?: FirebaseFirestore.DocumentReference;
      };
      data?: () => Record<string, unknown> | undefined;
      ref?: FirebaseFirestore.DocumentReference;
    } | undefined;
    const isWrittenChange =
      rawData !== undefined &&
      ("after" in rawData || "before" in rawData);
    const before = isWrittenChange ? rawData?.before?.data?.() : undefined;
    const conf = isWrittenChange ?
      rawData?.after?.data?.() :
      rawData?.data?.();
    const confRef = isWrittenChange ? rawData?.after?.ref : rawData?.ref;

    if (!conf) return;
    // União de contas recria a confirmação sob o UID canônico e remove a
    // antiga. Isso não representa uma nova reserva e não deve gerar overlap.
    if (conf.merged_from_alias === true) return;

    const userId = conf.user_id as string | undefined;
    const gameId = conf.game_id as string | undefined;
    if (!userId || !gameId) return;

    const status = conf.status as string | undefined;
    const beforeStatus = before?.status as string | undefined;

    if (beforeStatus === "CONFIRMED" && status !== "CONFIRMED") {
      if (conf.suspicious_overlap === true && confRef) {
        const gameSnap = await db().doc(`games/${gameId}`).get();
        const gameStatus = gameSnap.exists ?
          String(gameSnap.data()?.status ?? "") :
          "";
        if (gameStatus !== "LIVE" && gameStatus !== "FINISHED") {
          await confRef.set(
            {
              suspicious_overlap: false,
              suspicious_overlap_cleared_at: FieldValue.serverTimestamp(),
            },
            {merge: true}
          );
        }
      }
      return;
    }

    const becameConfirmed =
      status === "CONFIRMED" && beforeStatus !== "CONFIRMED";
    const createdPending = !before && status === "PENDING";
    if (!becameConfirmed && !createdPending) return;

    // Carrega game pra obter time window
    const gameSnap = await db().doc(`games/${gameId}`).get();
    if (!gameSnap.exists) return;
    const gameData = gameSnap.data() as Record<string, unknown>;
    const window = getGameWindow(gameData);
    if (!window) {
      logger.warn(
        "[OVERLAP_CHECK] Game sem date valida",
        {gameId, userId},
      );
      return;
    }

    // FIX #1593: game_date_time não existe em confirmations — filtro temporal
    // removido. Overlap real é checado via game doc abaixo.
    // Limit 50 pra evitar leitura excessiva em users com muito histórico.
    const userConfsSnap = await db()
      .collection("confirmations")
      .where("user_id", "==", userId)
      .where("status", "in", ["CONFIRMED", "PENDING"])
      .orderBy("created_at", "desc")
      .limit(50)
      .get();

    // FIX #2198: filtra as confirmações candidatas e carrega os games em
    // paralelo (Promise.all) em vez de uma leitura sequencial por confirmação.
    const candidates = userConfsSnap.docs.filter((doc) => {
      if (doc.id === event.params.confId) return false;
      const other = doc.data();
      const otherGameId = other.game_id as string;
      if (!otherGameId || otherGameId === gameId) return false;
      const otherStatus = other.status as string;
      if (otherStatus === "CANCELLED") return false;
      return true;
    });

    // Deduplica game_id antes de buscar em lote via batchGetDocs.
    const uniqueOtherGameIds = Array.from(
      new Set(candidates.map((doc) => doc.data().game_id as string))
    );
    const candidateGameSnaps = await batchGetDocs(
      db(),
      uniqueOtherGameIds.map((gid) => db().doc(`games/${gid}`))
    );
    const windowByGameId = new Map<
      string,
      NonNullable<ReturnType<typeof getGameWindow>>
    >();
    candidateGameSnaps.forEach((otherGameSnap, idx) => {
      if (!otherGameSnap.exists) return;
      const otherWindow = getGameWindow(
        otherGameSnap.data() as Record<string, unknown>,
      );
      if (otherWindow) {
        windowByGameId.set(uniqueOtherGameIds[idx], otherWindow);
      }
    });

    const overlaps: string[] = [];
    for (const doc of candidates) {
      const otherGameId = doc.data().game_id as string;
      const otherWindow = windowByGameId.get(otherGameId);
      if (!otherWindow) continue;
      if (
        window.start <= otherWindow.end &&
        otherWindow.start <= window.end
      ) {
        overlaps.push(doc.id);
      }
    }

    if (overlaps.length === 0) return;

    logger.warn(
      "[OVERLAP_DETECTED] Confirmacao com overlap temporal",
      {
        confId: event.params.confId,
        userId,
        gameId,
        overlaps,
      },
    );

    // Marca confirmation suspeita + audit log (atómicas via batch)
    if (!confRef) return;

    const batch = db().batch();
    batch.set(confRef, {suspicious_overlap: true}, {merge: true});
    batch.set(
      db().doc(`audit_logs/overlap_${event.params.confId}`),
      {
        type: "CONFIRMATION_OVERLAP",
        target_user_id: userId,
        target_game_id: gameId,
        conflict_conf_ids: overlaps,
        timestamp: FieldValue.serverTimestamp(),
      },
    );
    await batch.commit();
  },
);

import {onCall, HttpsError} from "firebase-functions/v2/https";
import {logger} from "firebase-functions/v2";
import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {FUNCTION_REGION} from "../constants";
import {db} from "../_db";
import {isRecord, isSafeDocId} from "../validation/guards";
import {checkRateLimit} from "../middleware/rate-limiter";
import {
  DEFAULT_GAME_TIME_ZONE,
  isValidTimeZone,
  zonedDateTime,
} from "./game-datetime";
import {isAuthorizedGameOrGroupManager} from "./manual-presence";

export interface RescheduleGameRequest {
  gameId: string;
  date: string;
  time: string;
  endTime?: string | null;
  durationMinutes?: number | null;
}

export interface RescheduleGameResult {
  success: true;
  gameId: string;
  date: string;
  time: string;
  endTime: string | null;
  durationMinutes: number;
}

const DATE_REGEX = /^\d{4}-\d{2}-\d{2}$/;
const TIME_REGEX = /^([01]\d|2[0-3]):([0-5]\d)$/;
const DEFAULT_DURATION_MINUTES = 60;
const MIN_DURATION_MINUTES = 30;
const MAX_DURATION_MINUTES = 240;
const PAST_TOLERANCE_MS = 5 * 60_000;
const MAX_FUTURE_WINDOW_MS = 365 * 86_400_000;

export const RESCHEDULE_GAME_RATE_LIMIT = {
  maxRequests: 20,
  windowMs: 60 * 1000,
  keyPrefix: "reschedule_game",
};

interface NormalizedReschedulePayload {
  gameId: string;
  date: string;
  time: string;
  endTime: string | null;
  durationMinutes: number;
}

/**
 * Valida e normaliza o payload da callable rescheduleGame.
 *
 * @param {unknown} data Payload bruto recebido.
 * @return {NormalizedReschedulePayload} Payload normalizado.
 */
function parseRescheduleRequest(data: unknown): NormalizedReschedulePayload {
  if (!isRecord(data) || !isSafeDocId(data.gameId)) {
    throw new HttpsError("invalid-argument", "gameId obrigatório.");
  }
  if (typeof data.date !== "string" || !DATE_REGEX.test(data.date.trim())) {
    throw new HttpsError(
      "invalid-argument",
      "date deve estar no formato YYYY-MM-DD."
    );
  }
  if (typeof data.time !== "string" || !TIME_REGEX.test(data.time.trim())) {
    throw new HttpsError(
      "invalid-argument",
      "time deve estar no formato HH:mm."
    );
  }

  let endTime: string | null = null;
  if (data.endTime !== undefined && data.endTime !== null) {
    if (
      typeof data.endTime !== "string" ||
      !TIME_REGEX.test(data.endTime.trim())
    ) {
      throw new HttpsError(
        "invalid-argument",
        "endTime deve estar no formato HH:mm."
      );
    }
    endTime = data.endTime.trim();
  }

  let durationMinutes = DEFAULT_DURATION_MINUTES;
  if (data.durationMinutes !== undefined && data.durationMinutes !== null) {
    if (
      typeof data.durationMinutes !== "number" ||
      !Number.isFinite(data.durationMinutes) ||
      !Number.isInteger(data.durationMinutes) ||
      data.durationMinutes < MIN_DURATION_MINUTES ||
      data.durationMinutes > MAX_DURATION_MINUTES
    ) {
      throw new HttpsError(
        "invalid-argument",
        "durationMinutes deve ser um inteiro entre 30 e 240."
      );
    }
    durationMinutes = data.durationMinutes;
  }

  return {
    gameId: data.gameId.trim(),
    date: data.date.trim(),
    time: data.time.trim(),
    endTime,
    durationMinutes,
  };
}

/**
 * Reagenda uma partida SCHEDULED ou CONFIRMED atualizando date, time,
 * end_time, duration_minutes e dateTime atomicamente sem permitir backdating.
 */
export const rescheduleGame = onCall<RescheduleGameRequest>(
  {
    region: FUNCTION_REGION,
    enforceAppCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    consumeAppCheckToken: true,
  },
  async (request): Promise<RescheduleGameResult> => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Login obrigatório.");
    }

    const callerUid = request.auth.uid;
    const isAdmin = request.auth.token?.role === "ADMIN";
    const payload = parseRescheduleRequest(request.data);

    const rateLimit = await checkRateLimit(
      callerUid,
      RESCHEDULE_GAME_RATE_LIMIT
    );
    if (!rateLimit.allowed) {
      const retryAfter = Math.max(
        1,
        Math.ceil((rateLimit.resetAt.getTime() - Date.now()) / 1000)
      );
      throw new HttpsError(
        "resource-exhausted",
        `Muitas tentativas. Tente novamente em ${retryAfter} segundos.`,
        {retryAfter}
      );
    }

    const gameRef = db().doc(`games/${payload.gameId}`);

    try {
      await db().runTransaction(async (tx) => {
        const gameSnap = await tx.get(gameRef);
        if (!gameSnap.exists) {
          throw new HttpsError("not-found", "Jogo não encontrado.");
        }

        const game = gameSnap.data() ?? {};
        const isManager = await isAuthorizedGameOrGroupManager(
          tx,
          game,
          callerUid,
          isAdmin
        );
        if (!isManager) {
          throw new HttpsError(
            "permission-denied",
            "Apenas gestores do jogo ou do grupo podem reagendar a partida."
          );
        }

        const status = String(game.status ?? "");
        if (status !== "SCHEDULED" && status !== "CONFIRMED") {
          throw new HttpsError(
            "failed-precondition",
            "Apenas jogos SCHEDULED ou CONFIRMED podem ser reagendados."
          );
        }

        let timeZone = DEFAULT_GAME_TIME_ZONE;
        const locationId = game.location_id;
        if (isSafeDocId(locationId)) {
          const locSnap = await tx.get(db().doc(`locations/${locationId}`));
          const rawTz = locSnap.exists ? locSnap.data()?.time_zone : null;
          if (isValidTimeZone(rawTz)) {
            timeZone = rawTz;
          }
        }

        const computed = zonedDateTime(payload.date, payload.time, timeZone);
        if (!computed) {
          throw new HttpsError(
            "invalid-argument",
            "Data ou horário inválidos."
          );
        }

        const nowMs = Date.now();
        const computedMs = computed.getTime();
        if (computedMs < nowMs - PAST_TOLERANCE_MS) {
          throw new HttpsError(
            "failed-precondition",
            "Não é permitido reagendar um jogo para o passado."
          );
        }
        if (computedMs > nowMs + MAX_FUTURE_WINDOW_MS) {
          throw new HttpsError(
            "invalid-argument",
            "A nova data não pode ultrapassar 365 dias no futuro."
          );
        }

        const serverTs = FieldValue.serverTimestamp();
        tx.update(gameRef, {
          date: payload.date,
          time: payload.time,
          end_time: payload.endTime,
          duration_minutes: payload.durationMinutes,
          dateTime: Timestamp.fromDate(computed),
          rescheduled_at: serverTs,
          updated_at: serverTs,
        });
      });

      return {
        success: true,
        gameId: payload.gameId,
        date: payload.date,
        time: payload.time,
        endTime: payload.endTime,
        durationMinutes: payload.durationMinutes,
      };
    } catch (error) {
      if (error instanceof HttpsError) throw error;
      logger.error("rescheduleGame failed", {
        error,
        gameId: payload.gameId,
        callerUid,
      });
      throw new HttpsError(
        "internal",
        "Não foi possível reagendar o jogo."
      );
    }
  }
);

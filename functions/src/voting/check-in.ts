/**
 * SECFIX #426: server-side check-in validation.
 *
 * Cliente NAO escreve checked_in/was_present direto.
 * Em vez disso chama checkInToGame({gameId, lat, lng}) que:
 * 1. Valida user confirmed em jogo
 * 2. Valida lat/lng dentro de range valido
 * 3. Calcula distancia ao game.location_lat/lng
 * 4. Bloqueia se distancia > game.checkin_radius_meters
 * 5. Bloqueia se game.status nao for CONFIRMED ou LIVE
 * 6. Escreve checked_in=true via Admin SDK
 *
 * Combina com client-side mock GPS detection (PR #461)
 * para defesa em profundidade.
 */
import {onCall, HttpsError} from "firebase-functions/v2/https";
import {logger} from "firebase-functions/v2";
import {FieldValue, Timestamp} from "firebase-admin/firestore";
// FIX #2199: crypto.randomUUID() era usado sem import (undefined em runtime).
import crypto from "crypto";
import {db} from "../_db";
import {checkRateLimit} from "../middleware/rate-limiter";
import {requireProfileComplete} from "../middleware/require-profile-complete";
import {FUNCTION_REGION} from "../constants";
import {ERROR_MSGS} from "../error-messages";
import {
  NotificationType,
  saveNotificationToFirestore,
} from "../notifications/helpers";
import {
  calculatePresenceEvidence,
} from "../game-validation/presence";
import {isSafeDocId, requireSafeDocId} from "../validation/guards";

const DEFAULT_RADIUS_METERS = 200;
export const MAX_RADIUS_METERS = 300;
const MAX_GPS_ACCURACY_METERS = 100;
const QR_RADIUS_METERS = 500;
const CHECKIN_SIGNAL_RECENT_LIMIT = 50;
const GENERATE_CHECKIN_TOKEN_RATE_LIMIT = {
  maxRequests: 5,
  windowMs: 60 * 1000,
  keyPrefix: "checkin_qr_generate",
};

interface CheckInRequest {
  gameId: string;
  lat?: number;
  lng?: number;
  latitude?: number;
  longitude?: number;
  accuracy?: number;
  qrToken?: string;
  qr_token?: string;
}

interface CheckInTransactionResult {
  already: boolean;
  playerName: string;
}

interface RecentCheckInCandidate {
  confId: string;
  gameId: string;
  checkedInAtMs: number | null;
  gameDateTimeMs: number | null;
  lat: number | null;
  lng: number | null;
}

export interface CheckInTravelSignal {
  suspiciousImpossibleTravel: boolean;
  suspiciousLateCheckIn: boolean;
  distanceMeters: number | null;
  minutesGap: number | null;
  distanceBucket: string | null;
  timeBucket: string | null;
  lateCheckInMinutes: number | null;
  conflictConfirmationIds: string[];
}

/**
 * Distancia haversine entre 2 coords em metros.
 *
 * @param {number} lat1 lat ponto A
 * @param {number} lng1 lng ponto A
 * @param {number} lat2 lat ponto B
 * @param {number} lng2 lng ponto B
 * @return {number} distancia em metros
 */
function haversineMeters(
  lat1: number, lng1: number,
  lat2: number, lng2: number,
): number {
  const R = 6371000;
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) *
    Math.sin(dLng / 2) ** 2;
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return R * c;
}

/**
 * Converte timestamps heterogêneos do Firestore para epoch ms.
 *
 * @param {unknown} value Valor bruto.
 * @return {number | null} Epoch ms ou null quando indisponível.
 */
function toTimestampMs(value: unknown): number | null {
  if (
    typeof value === "object" &&
    value !== null &&
    "toDate" in value &&
    typeof (value as {toDate?: unknown}).toDate === "function"
  ) {
    return (value as {toDate: () => Date}).toDate().getTime();
  }
  if (value instanceof Date) {
    return value.getTime();
  }
  if (typeof value === "number" && Number.isFinite(value)) {
    return value;
  }
  if (typeof value === "string") {
    const parsed = Date.parse(value);
    return Number.isNaN(parsed) ? null : parsed;
  }
  return null;
}

/**
 * Timestamp de referência usado para ordenar histórico de check-ins.
 *
 * @param {RecentCheckInCandidate} candidate Item do histórico.
 * @return {number | null} Epoch ms do check-in ou do horário do jogo.
 */
function getCheckInReferenceMs(
  candidate: RecentCheckInCandidate
): number | null {
  return candidate.checkedInAtMs ?? candidate.gameDateTimeMs;
}

/**
 * Carrega somente os check-ins mais recentes relevantes para o anti-cheat.
 *
 * @param {string} uid Usuário do check-in atual.
 * @param {string} currentGameId Jogo atual para evitar auto-conflito.
 * @return {Promise<RecentCheckInCandidate[]>} Janela recente ordenada.
 */
async function loadRecentCheckInCandidates(
  uid: string,
  currentGameId: string
): Promise<RecentCheckInCandidate[]> {
  const recentSnap = await db()
    .collection("confirmations")
    .where("user_id", "==", uid)
    .where("checked_in", "==", true)
    .orderBy("checked_in_at", "desc")
    .limit(CHECKIN_SIGNAL_RECENT_LIMIT)
    // PERF: projection — só os campos usados pelo anti-cheat de viagem.
    .select(
      "game_id",
      "checked_in_at",
      "game_date_time",
      "check_in_lat_approx",
      "check_in_lng_approx"
    )
    .get();

  return recentSnap.docs
    .map((doc) => {
      const data = doc.data();
      const gameId = String(data.game_id ?? "");
      return {
        confId: doc.id,
        gameId,
        checkedInAtMs: toTimestampMs(data.checked_in_at),
        gameDateTimeMs: toTimestampMs(data.game_date_time),
        lat:
          typeof data.check_in_lat_approx === "number" ?
            data.check_in_lat_approx :
            null,
        lng:
          typeof data.check_in_lng_approx === "number" ?
            data.check_in_lng_approx :
            null,
      };
    })
    .filter((candidate) =>
      candidate.gameId.length > 0 &&
      candidate.gameId !== currentGameId &&
      getCheckInReferenceMs(candidate) !== null
    )
    .sort(
      (a, b) => (getCheckInReferenceMs(b) ?? 0) - (getCheckInReferenceMs(a) ?? 0)
    );
}

/**
 * Agrupa distância para auditoria legível e agregações simples.
 *
 * @param {number} distanceMeters Distância em metros.
 * @return {string} Bucket textual.
 */
function getDistanceBucket(distanceMeters: number): string {
  if (distanceMeters >= 50000) return "50KM_PLUS";
  if (distanceMeters >= 20000) return "20KM_50KM";
  if (distanceMeters >= 5000) return "5KM_20KM";
  return "UNDER_5KM";
}

/**
 * Agrupa intervalo temporal entre check-ins para auditoria.
 *
 * @param {number} minutesGap Intervalo em minutos.
 * @return {string} Bucket textual.
 */
function getTimeBucket(minutesGap: number): string {
  if (minutesGap < 15) return "UNDER_15_MIN";
  if (minutesGap < 60) return "15_TO_59_MIN";
  if (minutesGap < 180) return "60_TO_179_MIN";
  return "180_MIN_PLUS";
}

/**
 * Classifica sinais complementares de check-in suspeito.
 *
 * @param {object} input Contexto do check-in atual e histórico recente.
 * @return {CheckInTravelSignal} Sinais derivados para score/auditoria.
 */
export function classifyCheckInTravelSignal(input: {
  gameStatus: string;
  gameDateTimeMs: number | null;
  checkedInAtMs: number;
  lat: number;
  lng: number;
  recentCheckIns: RecentCheckInCandidate[];
}): CheckInTravelSignal {
  const nearestPrevious = input.recentCheckIns
    .filter((item) => item.lat != null && item.lng != null)
    .map((item) => ({
      ...item,
      referenceMs: item.checkedInAtMs ?? item.gameDateTimeMs,
    }))
    .filter((item) =>
      item.referenceMs != null &&
      item.referenceMs < input.checkedInAtMs,
    )
    .sort((a, b) => (b.referenceMs ?? 0) - (a.referenceMs ?? 0))[0];

  const lateCheckInMinutes =
    input.gameStatus !== "LIVE" &&
      input.gameDateTimeMs != null ?
      Math.max(
        0,
        Math.round(
          (input.checkedInAtMs - input.gameDateTimeMs) / 60000,
        ),
      ) :
      null;
  const suspiciousLateCheckIn =
    lateCheckInMinutes != null && lateCheckInMinutes > 180;

  if (!nearestPrevious) {
    return {
      suspiciousImpossibleTravel: false,
      suspiciousLateCheckIn,
      distanceMeters: null,
      minutesGap: null,
      distanceBucket: null,
      timeBucket: null,
      lateCheckInMinutes,
      conflictConfirmationIds: [],
    };
  }

  const distanceMeters = haversineMeters(
    input.lat,
    input.lng,
    nearestPrevious.lat!,
    nearestPrevious.lng!,
  );
  const minutesGap = Math.max(
    0,
    Math.round(
      (input.checkedInAtMs - (nearestPrevious.referenceMs ?? 0)) / 60000,
    ),
  );
  const distanceKm = distanceMeters / 1000;
  const suspiciousImpossibleTravel =
    distanceMeters >= 20000 &&
    minutesGap + 15 < distanceKm * 0.6;

  return {
    suspiciousImpossibleTravel,
    suspiciousLateCheckIn,
    distanceMeters: Math.round(distanceMeters),
    minutesGap,
    distanceBucket: getDistanceBucket(distanceMeters),
    timeBucket: getTimeBucket(minutesGap),
    lateCheckInMinutes,
    conflictConfirmationIds:
      suspiciousImpossibleTravel ? [nearestPrevious.confId] : [],
  };
}

/**
 * Persiste sinais suspeitos de check-in em confirmation e coleção de auditoria.
 *
 * @param {object} input Dados normalizados do check-in.
 * @return {Promise<void>} Promise concluída após persistência.
 */
async function recordCheckInSignals(input: {
  uid: string;
  gameId: string;
  gameStatus: string;
  gameDateTime: Timestamp | undefined;
  lat: number;
  lng: number;
  checkedInAtMs: number;
  confId: string;
}): Promise<void> {
  const recentCheckIns = await loadRecentCheckInCandidates(
    input.uid,
    input.gameId,
  );

  const signal = classifyCheckInTravelSignal({
    gameStatus: input.gameStatus,
    gameDateTimeMs: toTimestampMs(input.gameDateTime),
    checkedInAtMs: input.checkedInAtMs,
    lat: input.lat,
    lng: input.lng,
    recentCheckIns,
  });

  if (
    !signal.suspiciousImpossibleTravel &&
    !signal.suspiciousLateCheckIn
  ) {
    return;
  }

  const batch = db().batch();
  batch.set(
    db().doc(`confirmations/${input.confId}`),
    {
      suspicious_impossible_travel:
        signal.suspiciousImpossibleTravel,
      suspicious_impossible_travel_distance_m:
        signal.distanceMeters,
      suspicious_impossible_travel_minutes_gap:
        signal.minutesGap,
      suspicious_impossible_travel_distance_bucket:
        signal.distanceBucket,
      suspicious_impossible_travel_time_bucket:
        signal.timeBucket,
      suspicious_late_checkin:
        signal.suspiciousLateCheckIn,
      suspicious_late_checkin_minutes:
        signal.lateCheckInMinutes,
    },
    {merge: true},
  );
  batch.set(
    db().doc(`game_validation_signals/checkin_${input.gameId}_${input.uid}`),
    {
      type: "CHECKIN_SIGNAL",
      target_user_id: input.uid,
      target_game_id: input.gameId,
      source_confirmation_id: input.confId,
      suspicious_impossible_travel:
        signal.suspiciousImpossibleTravel,
      suspicious_late_checkin:
        signal.suspiciousLateCheckIn,
      distance_m: signal.distanceMeters,
      minutes_gap: signal.minutesGap,
      distance_bucket: signal.distanceBucket,
      time_bucket: signal.timeBucket,
      late_checkin_minutes: signal.lateCheckInMinutes,
      conflict_conf_ids: signal.conflictConfirmationIds,
      timestamp: FieldValue.serverTimestamp(),
    },
    {merge: true},
  );
  await batch.commit();
}

export const checkInToGame = onCall(
  {
    region: FUNCTION_REGION,
    // FIX #1577: FUNCTIONS_EMULATOR em vez de NODE_ENV
    enforceAppCheck: !process.env.FUNCTIONS_EMULATOR,
    consumeAppCheckToken: true,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    requireProfileComplete(request);
    const {auth, data} = request;
    const uid = auth.uid;

    // FIX #584/H12: rate limit pra prevenir GPS coordinate enumeration.
    // Antes: sem rate limit, atacante binary-searchearia coordenadas
    // via mensagens de erro de distancia.
    // Agora: 10 calls/min por user (suficiente pra tentativa legítima
    // + retry com GPS lock fresh).
    const {allowed, resetAt} = await checkRateLimit(uid, {
      maxRequests: 10,
      windowMs: 60 * 1000,
      keyPrefix: "checkin",
    });
    if (!allowed) {
      const resetInSec = Math.ceil(
        (resetAt.getTime() - Date.now()) / 1000
      );
      throw new HttpsError(
        "resource-exhausted",
        `Muitas tentativas. Tente novamente em ${resetInSec} segundos.`,
        {retryAfter: resetInSec}
      );
    }

    const requestData = (data ?? {}) as CheckInRequest;
    const {gameId: rawGameId, accuracy} = requestData;
    const lat = typeof requestData.lat === "number" ?
      requestData.lat :
      requestData.latitude;
    const lng = typeof requestData.lng === "number" ?
      requestData.lng :
      requestData.longitude;
    const qrToken = typeof requestData.qrToken === "string" ?
      requestData.qrToken :
      requestData.qr_token;
    const gameId = requireSafeDocId(rawGameId, "gameId");

    const hasQrToken = typeof qrToken === "string" && qrToken.length > 0;
    const hasGps =
      typeof lat === "number" &&
      Number.isFinite(lat) &&
      typeof lng === "number" &&
      Number.isFinite(lng);

    // FIX #2478: GPS é SEMPRE obrigatório, inclusive com QR. O QR apenas
    // relaxa o raio (QR_RADIUS_METERS) — NÃO substitui a prova de localização.
    // Antes, `{ gameId, qrToken }` sem lat/lng passava por aqui e pulava todo o
    // bloco `if (hasGps)` de validação de distância, permitindo check-in remoto
    // com um token (válido 24h) repassado por mensagem. Contradizia o próprio
    // comentário "Always validate GPS when coordinates provided".
    if (!hasGps) {
      throw new HttpsError(
        "invalid-argument",
        "Localização (lat/lng) obrigatória para check-in",
      );
    }
    if (accuracy !== undefined && accuracy !== null) {
      if (
        typeof accuracy !== "number" ||
        !Number.isFinite(accuracy) ||
        accuracy < 0
      ) {
        throw new HttpsError(
          "invalid-argument",
          "Precisão GPS inválida",
        );
      }
      if (accuracy > MAX_GPS_ACCURACY_METERS) {
        throw new HttpsError(
          "failed-precondition",
          `Precisao GPS insuficiente (${Math.round(accuracy)}m). ` +
            `Maximo ${MAX_GPS_ACCURACY_METERS}m.`,
        );
      }
    }
    if (hasGps) {
      if (lat! < -90 || lat! > 90 || lng! < -180 || lng! > 180) {
        throw new HttpsError(
          "invalid-argument",
          "Coordenadas fora de range",
        );
      }
      if (Math.abs(lat!) < 0.01 && Math.abs(lng!) < 0.01) {
        throw new HttpsError(
          "invalid-argument",
          "Localização inválida",
        );
      }
    }

    const gameSnap = await db().doc(`games/${gameId}`).get();
    if (!gameSnap.exists) {
      throw new HttpsError("not-found", "Jogo não encontrado");
    }
    const game = gameSnap.data() as Record<string, unknown>;

    const status = game.status as string;
    if (status !== "CONFIRMED" && status !== "LIVE") {
      throw new HttpsError(
        "failed-precondition",
        "Check-in apenas em jogos CONFIRMED ou LIVE",
      );
    }

    // FIX #647: Time window — check-in apenas dentro da janela do jogo.
    // FIX #784: janela assimétrica — 30min ANTES do início (não atrasar
    // muito), mas SEM limite depois (jogo LIVE = qualquer horário válido).
    // Status CONFIRMED ou LIVE já é validado acima — gate semântico real.
    const gameDateTime = game.dateTime as
      | Timestamp
      | undefined;
    if (
      gameDateTime &&
      typeof gameDateTime.toDate === "function"
    ) {
      const gameTime = gameDateTime.toDate();
      const now = new Date();
      const diffMs = now.getTime() - gameTime.getTime();
      // Apenas bloquear check-in MUITO ANTES do início (>30 min antes)
      // diffMs negativo = agora está antes do jogo
      if (diffMs < -30 * 60 * 1000) {
        throw new HttpsError(
          "failed-precondition",
          "Fora da janela de check-in " +
            "(mais de 30 min antes do início do jogo)",
        );
      }
      // Sem limite superior: jogo LIVE permite check-in a qualquer hora
    }

    let qrValid = false;
    if (hasQrToken) {
      const secretSnap = await db()
        .doc(`game_checkin_secrets/${gameId}`)
        .get();
      const secretData = secretSnap?.exists ?
        (secretSnap.data() as Record<string, unknown> | undefined) :
        undefined;
      const hasSecretToken =
        typeof secretData?.checkin_qr_token === "string" &&
        secretData.checkin_qr_token.length > 0;
      const storedToken = hasSecretToken ?
        (secretData?.checkin_qr_token as string) :
        (game.checkin_qr_token as string | undefined);
      const expiresAt = (
        hasSecretToken ?
          secretData?.checkin_qr_token_expires_at :
          game.checkin_qr_token_expires_at
      ) as Timestamp | undefined;

      if (typeof storedToken === "string" && storedToken === qrToken) {
        // FIX #2051: QR token expiration check (24h)
        if (
          expiresAt &&
          typeof expiresAt.toDate === "function" &&
          expiresAt.toDate().getTime() < Date.now()
        ) {
          throw new HttpsError(
            "permission-denied",
            "QR token expirado",
          );
        }
        qrValid = true;
      } else {
        throw new HttpsError(
          "permission-denied",
          "QR token inválido ou expirado",
        );
      }
    }

    let dist = 0;
    let radius = DEFAULT_RADIUS_METERS;

    // FIX #2051: Always validate GPS when coordinates provided.
    // QR uses lenient 500m radius instead of skipping GPS entirely.
    if (hasGps) {
      let gameLat = game.location_lat as number | undefined;
      let gameLng = game.location_lng as number | undefined;
      const rawLocationId = game.location_id;
      if (isSafeDocId(rawLocationId)) {
        const locSnap = await db()
          .doc(`locations/${rawLocationId.trim()}`)
          .get();
        if (locSnap?.exists) {
          const locData = (locSnap.data() ?? {}) as Record<string, unknown>;
          const authLat = typeof locData.latitude === "number" ?
            locData.latitude :
            locData.lat;
          const authLng = typeof locData.longitude === "number" ?
            locData.longitude :
            locData.lng;
          if (
            typeof authLat === "number" &&
            typeof authLng === "number" &&
            Number.isFinite(authLat) &&
            Number.isFinite(authLng) &&
            authLat >= -90 &&
            authLat <= 90 &&
            authLng >= -180 &&
            authLng <= 180 &&
            !(Math.abs(authLat) < 0.01 && Math.abs(authLng) < 0.01)
          ) {
            gameLat = authLat;
            gameLng = authLng;
          }
        }
      }

      if (
        typeof gameLat !== "number" ||
        typeof gameLng !== "number" ||
        !Number.isFinite(gameLat) ||
        !Number.isFinite(gameLng)
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Jogo sem coordenadas",
        );
      }

      dist = haversineMeters(lat!, lng!, gameLat, gameLng);
      if (!Number.isFinite(dist)) {
        throw new HttpsError(
          "failed-precondition",
          "Jogo sem coordenadas",
        );
      }

      if (qrValid) {
        radius = QR_RADIUS_METERS;
      } else {
        const rawRadius = game.checkin_radius_meters;
        const radiusRaw =
          typeof rawRadius === "number" &&
          Number.isFinite(rawRadius) ?
            rawRadius :
            DEFAULT_RADIUS_METERS;
        radius = Math.min(
          Math.max(radiusRaw, DEFAULT_RADIUS_METERS),
          MAX_RADIUS_METERS,
        );
        if (radiusRaw !== radius) {
          logger.warn(
            "[CHECKIN_RADIUS_CLAMP]",
            {
              gameId,
              configured: radiusRaw,
              used: radius,
            },
          );
        }
      }

      if (dist > radius) {
        logger.warn(
          "[CHECKIN_OUT_OF_RANGE]",
          {uid, gameId, dist: Math.round(dist), radius, qrValid},
        );
        throw new HttpsError(
          "permission-denied",
          `Você está a ${Math.round(dist)}m do campo ` +
            `(limite ${radius}m)`,
        );
      }
    }

    // FIX #647: TOCTOU — leitura e escrita do doc de
    // confirmacao dentro de transaction para evitar
    // race entre checar checked_in e escrever.
    const confId = `${gameId}_${uid}`;
    const checkedInAtMs = Date.now();
    const confRef = db().doc(`confirmations/${confId}`);
    const presenceEvidence = calculatePresenceEvidence({
      distanceMeters: hasGps ? dist : radius,
      radiusMeters: radius,
      accuracyMeters: typeof accuracy === "number" ?
        Math.round(accuracy) :
        null,
      method: qrValid ? "qr" : "gps",
    });

    const checkInResult = await db().runTransaction(
      async (tx): Promise<CheckInTransactionResult> => {
        const confSnap = await tx.get(confRef);
        if (!confSnap.exists) {
          throw new HttpsError(
            "permission-denied",
            "Você não está confirmado neste jogo",
          );
        }
        const conf = confSnap.data() as Record<string, unknown>;
        if (conf.status !== "CONFIRMED") {
          throw new HttpsError(
            "failed-precondition",
            "Confirmacao precisa estar em status CONFIRMED",
          );
        }

        // Anti-replay: idempotencia
        if (conf.checked_in === true) {
          return {
            already: true,
            playerName: String(conf.user_name || "Jogador"),
          };
        }

        // FIX #2498: NÃO invalidar o token de QR após o check-in. O token é
        // único por jogo e projetado para reuso por 24h (FIX #2051) —
        // vários jogadores escaneiam o MESMO QR exibido no campo. Deletá-lo no
        // 1º uso travava todos os demais com "QR token inválido ou expirado".
        // O anti-replay por jogador já é garantido por `conf.checked_in === true`
        // acima; o GPS é sempre validado (FIX #2478).

        tx.set(
          confRef,
          {
            checked_in: true,
            checked_in_at: FieldValue.serverTimestamp(),
            check_in_lat_approx:
            typeof lat === "number" ?
              Math.round(lat * 1000) / 1000 :
              null,
            check_in_lng_approx:
            typeof lng === "number" ?
              Math.round(lng * 1000) / 1000 :
              null,
            check_in_accuracy_m:
            typeof accuracy === "number" ?
              Math.round(accuracy) :
              null,
            check_in_distance_m: hasGps ? Math.round(dist) : null,
            check_in_method: qrValid ? "qr" : "gps",
            check_in_radius_m: radius,
            ...presenceEvidence,
            was_present: true,
          },
          {merge: true},
        );

        return {
          already: false,
          playerName: String(conf.user_name || "Jogador"),
        };
      });

    if (!checkInResult.already) {
      try {
        await recordCheckInSignals({
          uid,
          gameId,
          gameStatus: status,
          gameDateTime,
          lat: lat!,
          lng: lng!,
          checkedInAtMs,
          confId,
        });
      } catch (error) {
        logger.warn("[CHECKIN_TRAVEL_SIGNAL_FAILED]", {
          uid,
          gameId,
          error: error instanceof Error ?
            error.message :
            String(error),
        });
      }

      await notifyConfirmedPlayersAboutCheckIn(
        gameId,
        uid,
        checkInResult.playerName,
        game.location_name as string | undefined,
      );
    }

    return {
      success: true,
      distance_m: hasGps ? Math.round(dist) : null,
      distanceMeters: hasGps ? Math.round(dist) : null,
      method: qrValid ? "qr" : "gps",
    };
  },
);

/**
 * Salva notificações internas para os outros jogadores confirmados.
 *
 * @param {string} gameId ID do jogo
 * @param {string} checkedInUserId UID do jogador que chegou
 * @param {string} checkedInPlayerName Nome exibido do jogador
 * @param {string} locationName Nome opcional do local
 */
async function notifyConfirmedPlayersAboutCheckIn(
  gameId: string,
  checkedInUserId: string,
  checkedInPlayerName: string,
  locationName?: string,
): Promise<void> {
  try {
    const confirmationsSnap = await db()
      .collection("confirmations")
      .where("game_id", "==", gameId)
      .where("status", "==", "CONFIRMED")
      .limit(50)
      // PERF: só precisa de user_id para montar a lista de destinatários.
      .select("user_id")
      .get();

    const recipients = confirmationsSnap.docs
      .map((doc) => doc.data())
      .map((confirmation) => String(confirmation.user_id || ""))
      .filter((userId) => userId && userId !== checkedInUserId);

    await Promise.all(recipients.map((userId) =>
      saveNotificationToFirestore(
        userId,
        {
          userId,
          title: `${checkedInPlayerName} chegou no jogo`,
          body: locationName ?
            `Check-in confirmado em ${locationName}.` :
            "Check-in confirmado no local do jogo.",
          type: NotificationType.CHECKIN,
          gameId,
          senderId: checkedInUserId,
          senderName: checkedInPlayerName,
          action: `/game/${gameId}`,
        },
        `checkin_${gameId}_${checkedInUserId}_${userId}`,
      )
    ));
  } catch (err) {
    logger.warn("check-in social notification failed", {
      gameId,
      checkedInUserId,
      err,
    });
  }
}

export const generateCheckinToken = onCall(
  {
    region: FUNCTION_REGION,
    enforceAppCheck: !process.env.FUNCTIONS_EMULATOR,
    consumeAppCheckToken: true,
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    requireProfileComplete(request);
    const {auth, data} = request;
    const uid = auth.uid;
    const rateLimit = await checkRateLimit(uid, GENERATE_CHECKIN_TOKEN_RATE_LIMIT);
    if (!rateLimit.allowed) {
      const resetInSec = Math.max(
        1,
        Math.ceil((rateLimit.resetAt.getTime() - Date.now()) / 1000)
      );
      throw new HttpsError(
        "resource-exhausted",
        `Muitas gerações de QR. Tente novamente em ${resetInSec} segundos.`,
        {retryAfter: resetInSec}
      );
    }

    const {gameId: rawGameId} = (data ?? {}) as {gameId?: unknown};
    const gameId = requireSafeDocId(rawGameId, "gameId");

    const gameRef = db().doc(`games/${gameId}`);
    const secretRef = db().doc(`game_checkin_secrets/${gameId}`);
    const tokenResult = await db().runTransaction(async (tx) => {
      const [gameSnap, secretSnap] = await Promise.all([
        tx.get(gameRef),
        tx.get(secretRef),
      ]);
      if (!gameSnap.exists) {
        throw new HttpsError("not-found", "Jogo não encontrado");
      }
      const game = gameSnap.data() as Record<string, unknown>;
      const secretData = secretSnap?.exists ?
        (secretSnap.data() as Record<string, unknown> | undefined) :
        undefined;

      const ownerId = game.owner_id as string;
      const coOrganizers = Array.isArray(game.co_organizers) ?
        game.co_organizers.filter(
          (item): item is string => typeof item === "string"
        ) :
        [];
      const isAdmin = request.auth?.token?.role === "ADMIN";

      if (ownerId !== uid && !coOrganizers.includes(uid) && !isAdmin) {
        throw new HttpsError(
          "permission-denied",
          "Apenas o dono ou admin pode gerar QR code",
        );
      }

      const status = game.status as string;
      if (status !== "CONFIRMED" && status !== "LIVE") {
        throw new HttpsError(
          "failed-precondition",
          "QR code apenas em jogos CONFIRMED ou LIVE",
        );
      }

      const secretToken = secretData?.checkin_qr_token as string | undefined;
      const secretExpiresAt = secretData?.checkin_qr_token_expires_at as
        Timestamp | undefined;
      const hasLegacyPublicToken =
        typeof game.checkin_qr_token === "string" &&
        game.checkin_qr_token.length > 0;

      if (
        typeof secretToken === "string" &&
        secretToken.length > 0 &&
        secretExpiresAt &&
        typeof secretExpiresAt.toDate === "function" &&
        secretExpiresAt.toDate().getTime() > Date.now()
      ) {
        if (hasLegacyPublicToken) {
          tx.update(gameRef, {
            checkin_qr_token: FieldValue.delete(),
          });
        }
        return {token: secretToken, reused: true};
      }

      const legacyToken = game.checkin_qr_token as string | undefined;
      const legacyExpiresAt = game.checkin_qr_token_expires_at as
        Timestamp | undefined;
      if (
        typeof legacyToken === "string" &&
        legacyToken.length > 0 &&
        legacyExpiresAt &&
        typeof legacyExpiresAt.toDate === "function" &&
        legacyExpiresAt.toDate().getTime() > Date.now()
      ) {
        tx.set(
          secretRef,
          {
            game_id: gameId,
            checkin_qr_token: legacyToken,
            checkin_qr_token_expires_at: legacyExpiresAt,
            checkin_qr_token_created_at: FieldValue.serverTimestamp(),
            created_by: uid,
          },
          {merge: true}
        );
        tx.update(gameRef, {
          checkin_qr_token: FieldValue.delete(),
        });
        return {token: legacyToken, reused: true};
      }

      const token = crypto.randomUUID().replace(/-/g, "").slice(0, 24);
      const expiresAt = Timestamp.fromMillis(
        Date.now() + 24 * 60 * 60 * 1000
      );
      const createdAt = FieldValue.serverTimestamp();

      tx.set(
        secretRef,
        {
          game_id: gameId,
          checkin_qr_token: token,
          checkin_qr_token_expires_at: expiresAt,
          checkin_qr_token_created_at: createdAt,
          created_by: uid,
        },
        {merge: true}
      );
      tx.update(gameRef, {
        checkin_qr_token: FieldValue.delete(),
        checkin_qr_token_expires_at: expiresAt,
        checkin_qr_token_created_at: createdAt,
      });

      return {token, reused: false};
    });

    logger.info(
      tokenResult.reused ?
        "[CHECKIN_QR_TOKEN_REUSE]" :
        "[CHECKIN_QR_TOKEN_GENERATED]",
      {gameId, uid},
    );

    return {success: true, token: tokenResult.token};
  },
);

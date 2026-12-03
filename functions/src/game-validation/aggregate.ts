import {
  GameValidationMode,
  GameValidationScoreResult,
  calculateGameValidationScore,
} from "./score";
import {toMillis} from "../utils/timestamp";
import {brtDateKey} from "../xp/streaks";

type FirestoreData = Record<string, unknown>;

export interface BuildGameValidationFromFirestoreInput {
  game?: object;
  confirmations: FirestoreData[];
  eventCount?: number;
  scoreEventConsistent?: boolean;
  mode?: GameValidationMode;
}

const DEFAULT_GAME_DURATION_MINUTES = 90;
const FINISH_TOO_EARLY_RATIO = 0.5;

/**
 * Resolve duracao agendada do jogo em minutos.
 *
 * @param {FirestoreData} game Dados do jogo.
 * @return {number} Duracao em minutos.
 */
function getScheduledDurationMinutes(game: object): number {
  const gameData = game as FirestoreData;
  const explicitDuration = gameData.duration_minutes;
  if (
    typeof explicitDuration === "number" &&
    Number.isFinite(explicitDuration) &&
    explicitDuration > 0
  ) {
    return explicitDuration;
  }

  const start = toMillis(gameData.dateTime ?? gameData.date_time);
  const endTime = gameData.end_time ?? gameData.endTime;
  if (start && typeof endTime === "string") {
    const [hoursRaw, minutesRaw] = endTime.split(":");
    const hours = Number(hoursRaw);
    const minutes = Number(minutesRaw);
    if (
      Number.isInteger(hours) &&
      Number.isInteger(minutes) &&
      hours >= 0 &&
      hours <= 23 &&
      minutes >= 0 &&
      minutes <= 59
    ) {
      // end_time é um relógio de parede BRT ("HH:mm"). Antes usava
      // setHours (fuso do processo = UTC no Cloud Functions), errando a
      // duração em 3h. O Brasil não tem horário de verão desde 2019, então
      // o offset fixo -03:00 é exato para datas atuais.
      const startDateKey = brtDateKey(new Date(start));
      const hh = String(hours).padStart(2, "0");
      const mm = String(minutes).padStart(2, "0");
      let endMs = Date.parse(`${startDateKey}T${hh}:${mm}:00.000-03:00`);
      if (Number.isNaN(endMs)) return DEFAULT_GAME_DURATION_MINUTES;
      if (endMs <= start) endMs += 24 * 60 * 60 * 1000;
      return Math.max(1, Math.round((endMs - start) / 60000));
    }
  }

  return DEFAULT_GAME_DURATION_MINUTES;
}

/**
 * Detecta encerramento muito antes da duracao agendada.
 *
 * @param {FirestoreData | undefined} game Dados do jogo.
 * @return {boolean} true quando o jogo terminou antes de metade da duracao.
 */
export function didFinishTooEarly(
  game: object | undefined,
): boolean {
  if (!game) return false;

  const gameData = game as FirestoreData;
  const start = toMillis(gameData.dateTime ?? gameData.date_time);
  const finishedAt = toMillis(gameData.finished_at ?? gameData.finishedAt);
  if (!start || !finishedAt || finishedAt <= start) return false;

  const scheduledDurationMs =
    getScheduledDurationMinutes(game) * 60 * 1000;
  const elapsedMs = finishedAt - start;

  return elapsedMs < scheduledDurationMs * FINISH_TOO_EARLY_RATIO;
}

/**
 * Monta o score de validacao a partir de dados ja carregados do Firestore.
 *
 * A funcao nao faz leitura nem escrita. Isso mantem o agregador testavel e
 * permite reuso em triggers, callables e scripts de backfill.
 *
 * @param {BuildGameValidationFromFirestoreInput} input Dados agregados.
 * @return {GameValidationScoreResult} Score e resumo auditavel.
 */
export function buildGameValidationFromFirestore(
  input: BuildGameValidationFromFirestoreInput,
): GameValidationScoreResult {
  const confirmations = input.confirmations;
  let checkedInCount = 0;
  let qrCheckinCount = 0;
  let gpsCheckinCount = 0;
  let manualPresenceCount = 0;
  let suspiciousOverlapCount = 0;
  let impossibleTravelCount = 0;
  let lateCheckinCount = 0;
  let lowConfidencePresenceCount = 0;
  for (const confirmation of confirmations) {
    if (confirmation.checked_in === true) {
      checkedInCount += 1;
      if (confirmation.check_in_method === "qr") qrCheckinCount += 1;
      if (confirmation.check_in_method === "gps") gpsCheckinCount += 1;
    } else if (confirmation.was_present === true) {
      manualPresenceCount += 1;
    }
    if (
      confirmation.suspicious_overlap === true ||
      confirmation.suspiciousOverlap === true
    ) suspiciousOverlapCount += 1;
    if (
      confirmation.suspicious_impossible_travel === true ||
      confirmation.suspiciousImpossibleTravel === true
    ) impossibleTravelCount += 1;
    if (
      confirmation.suspicious_late_checkin === true ||
      confirmation.suspiciousLateCheckin === true
    ) lateCheckinCount += 1;
    if (
      confirmation.presence_status === "LOW_CONFIDENCE" ||
      confirmation.presence_status === "REVIEW_REQUIRED"
    ) lowConfidencePresenceCount += 1;
  }

  return calculateGameValidationScore(
    {
      confirmedCount: confirmations.length,
      checkedInCount,
      qrCheckinCount,
      gpsCheckinCount,
      eventCount: input.eventCount ?? 0,
      scoreEventConsistent: input.scoreEventConsistent,
      suspiciousOverlapCount,
      impossibleTravelCount,
      lateCheckinCount,
      manualPresenceCount,
      lowConfidencePresenceCount,
      finishedTooEarly: didFinishTooEarly(input.game),
    },
    input.mode ?? "AUDIT_ONLY",
  );
}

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
  events?: FirestoreData[];
  eventCount?: number;
  scoreEventConsistent?: boolean;
  mode?: GameValidationMode;
}

const DEFAULT_GAME_DURATION_MINUTES = 90;
const FINISH_TOO_EARLY_RATIO = 0.5;
export const MIN_REAL_LIVE_DURATION_SECONDS = 10 * 60;
const MAX_GOALS_PER_MINUTE_THRESHOLD = 1.5;
const MIN_GOALS_FOR_VELOCITY_CHECK = 10;
const MIN_NON_MANAGER_EVENTS_FOR_SELF_RATIO = 3;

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
      return Math.max(30, Math.round((endMs - start) / 60000));
    }
  }

  return DEFAULT_GAME_DURATION_MINUTES;
}

/**
 * Detecta quando a partida foi encerrada ANTES do horário agendado de início.
 *
 * @param {FirestoreData | undefined} game Dados do jogo.
 * @return {boolean} true quando finished_at <= dateTime.
 */
export function didFinishBeforeScheduledStart(
  game: object | undefined,
): boolean {
  if (!game) return false;
  const gameData = game as FirestoreData;
  const start = toMillis(gameData.dateTime ?? gameData.date_time);
  const finishedAt = toMillis(gameData.finished_at ?? gameData.finishedAt);
  if (!start || !finishedAt) return false;
  return finishedAt <= start;
}

/**
 * Resolve a duração real ao vivo (em segundos) a partir de `live_duration_seconds`
 * ou da diferença `finished_at - live_started_at`.
 *
 * @param {FirestoreData | undefined} game Dados do jogo.
 * @return {number | undefined} Duração em segundos quando disponível.
 */
export function resolveLiveDurationSeconds(
  game: object | undefined,
): number | undefined {
  if (!game) return undefined;
  const gameData = game as FirestoreData;
  const explicitSeconds = gameData.live_duration_seconds;
  if (
    typeof explicitSeconds === "number" &&
    Number.isFinite(explicitSeconds) &&
    explicitSeconds >= 0
  ) {
    return Math.floor(explicitSeconds);
  }
  const liveStartedAt = toMillis(
    gameData.live_started_at ?? gameData.liveStartedAt,
  );
  const finishedAt = toMillis(gameData.finished_at ?? gameData.finishedAt);
  if (!liveStartedAt || !finishedAt) return undefined;
  return Math.max(0, Math.floor((finishedAt - liveStartedAt) / 1000));
}

/**
 * Detecta jogos iniciados e encerrados em menos de 10 minutos reais ao vivo
 * (forte indício de partida falsa / speedrun de XP).
 *
 * @param {FirestoreData | undefined} game Dados do jogo.
 * @return {boolean} true quando a duração real ao vivo é menor que o mínimo.
 */
export function hasImpossibleLiveDuration(
  game: object | undefined,
): boolean {
  const durationSeconds = resolveLiveDurationSeconds(game);
  if (durationSeconds === undefined) return false;
  return durationSeconds < MIN_REAL_LIVE_DURATION_SECONDS;
}

/**
 * Detecta encerramento muito antes da duracao agendada (inclusive antes
 * mesmo do horário agendado iniciar).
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
  if (!start || !finishedAt) return false;
  if (finishedAt <= start) return true;

  const scheduledDurationMs =
    getScheduledDurationMinutes(game) * 60 * 1000;
  const elapsedMs = finishedAt - start;

  return elapsedMs < scheduledDurationMs * FINISH_TOO_EARLY_RATIO;
}

function analyzeEventAntiFraudSignals(
  game: object | undefined,
  events: FirestoreData[] | undefined,
  liveDurationSeconds: number | undefined,
): {
  impossibleGoalVelocity: boolean;
  selfRecordedEventsRatio?: number;
} {
  if (!events || events.length === 0) {
    return {impossibleGoalVelocity: false};
  }

  const gameData = (game ?? {}) as FirestoreData;
  const managerIds = new Set<string>();
  if (typeof gameData.owner_id === "string" && gameData.owner_id) {
    managerIds.add(gameData.owner_id);
  }
  if (Array.isArray(gameData.co_organizers)) {
    for (const coOrg of gameData.co_organizers) {
      if (typeof coOrg === "string" && coOrg) managerIds.add(coOrg);
    }
  }

  let goalCount = 0;
  let nonManagerStatEvents = 0;
  let nonManagerSelfStatEvents = 0;

  for (const event of events) {
    const type = event.event_type ?? event.type;
    if (type === "GOAL") {
      goalCount += 1;
    }
    if (type === "GOAL" || type === "SAVE") {
      const createdBy =
        typeof event.created_by === "string" ? event.created_by : "";
      const playerId =
        typeof event.player_id === "string" ? event.player_id : "";
      const assistedById =
        typeof event.assisted_by_id === "string" ? event.assisted_by_id : "";
      if (createdBy && !managerIds.has(createdBy)) {
        nonManagerStatEvents += 1;
        if (createdBy === playerId || createdBy === assistedById) {
          nonManagerSelfStatEvents += 1;
        }
      }
    }
  }

  let impossibleGoalVelocity = false;
  if (liveDurationSeconds !== undefined) {
    if (liveDurationSeconds === 0 && goalCount >= 3) {
      impossibleGoalVelocity = true;
    } else if (
      goalCount >= MIN_GOALS_FOR_VELOCITY_CHECK &&
      liveDurationSeconds > 0
    ) {
      const goalsPerMinute = goalCount / (liveDurationSeconds / 60);
      if (goalsPerMinute > MAX_GOALS_PER_MINUTE_THRESHOLD) {
        impossibleGoalVelocity = true;
      }
    }
  }

  const selfRecordedEventsRatio =
    nonManagerStatEvents >= MIN_NON_MANAGER_EVENTS_FOR_SELF_RATIO ?
      nonManagerSelfStatEvents / nonManagerStatEvents :
      undefined;

  return {
    impossibleGoalVelocity,
    selfRecordedEventsRatio,
  };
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

  const liveDurationSeconds = resolveLiveDurationSeconds(input.game);
  const finishedBeforeScheduledStart = didFinishBeforeScheduledStart(input.game);
  const impossibleLiveDuration = hasImpossibleLiveDuration(input.game);
  const eventSignals = analyzeEventAntiFraudSignals(
    input.game,
    input.events,
    liveDurationSeconds,
  );

  return calculateGameValidationScore(
    {
      confirmedCount: confirmations.length,
      checkedInCount,
      qrCheckinCount,
      gpsCheckinCount,
      eventCount: input.eventCount ?? input.events?.length ?? 0,
      scoreEventConsistent: input.scoreEventConsistent,
      suspiciousOverlapCount,
      impossibleTravelCount,
      lateCheckinCount,
      manualPresenceCount,
      lowConfidencePresenceCount,
      finishedTooEarly: didFinishTooEarly(input.game),
      finishedBeforeScheduledStart,
      impossibleLiveDuration,
      liveDurationSeconds,
      impossibleGoalVelocity: eventSignals.impossibleGoalVelocity,
      selfRecordedEventsRatio: eventSignals.selfRecordedEventsRatio,
    },
    input.mode ?? "AUDIT_ONLY",
  );
}

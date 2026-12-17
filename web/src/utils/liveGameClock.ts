import type { GameEvent, LiveClockPeriod, LiveClockStatus } from '../types/game';

export const LIVE_CLOCK_PERIODS: readonly LiveClockPeriod[] = [
  '1ST_HALF',
  'HALFTIME',
  '2ND_HALF',
  'EXTRA',
] as const;

export type LiveTimelineBadgeType = 'BRACE' | 'HAT_TRICK' | 'WALL';

export interface LiveClockSnapshotInput {
  clockStatus?: unknown;
  period?: unknown;
  accumulatedSeconds?: unknown;
  periodStartedAt?: unknown;
  startedAt?: unknown;
  stoppageMinutes?: unknown;
  roundNumber?: unknown;
  isGameLive: boolean;
}

export interface MonotonicClockAnchor {
  clockStatus: LiveClockStatus;
  period: LiveClockPeriod;
  /** Segundos totais decorridos no instante `anchorPerfMs`. */
  baseElapsedSeconds: number;
  /** Referência monotônica (`performance.now()`) no recebimento do snapshot/callable. */
  anchorPerfMs: number;
  stoppageMinutes: number;
  roundNumber: number;
  hasTimestampSource: boolean;
}

export function parseFirestoreTimestampMs(value: unknown): number | null {
  if (value === null || value === undefined) return null;
  if (value instanceof Date) {
    const ms = value.getTime();
    return Number.isFinite(ms) ? ms : null;
  }
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value;
  }
  if (typeof value === 'object') {
    const maybeMillis = (value as { toMillis?: () => number }).toMillis;
    if (typeof maybeMillis === 'function') {
      const ms = maybeMillis.call(value);
      return Number.isFinite(ms) ? ms : null;
    }
    const maybeDate = (value as { toDate?: () => Date }).toDate;
    if (typeof maybeDate === 'function') {
      const d = maybeDate.call(value);
      const ms = d instanceof Date ? d.getTime() : NaN;
      return Number.isFinite(ms) ? ms : null;
    }
    const seconds = (value as { seconds?: unknown }).seconds;
    if (typeof seconds === 'number' && Number.isFinite(seconds)) {
      return seconds * 1000;
    }
  }
  return null;
}

function isLiveClockPeriod(value: unknown): value is LiveClockPeriod {
  return typeof value === 'string' && (LIVE_CLOCK_PERIODS as readonly string[]).includes(value);
}

function readPerfNow(fallbackMs: number): number {
  if (typeof performance !== 'undefined' && typeof performance.now === 'function') {
    return performance.now();
  }
  return fallbackMs;
}

/**
 * Constrói uma âncora monotônica sem clock drift a partir de um snapshot de `live_scores`
 * (ou resposta de `controlLiveGameClock`), preservando compatibilidade total com jogos
 * legados que possuem apenas `started_at` e evitando reset para `00:00` quando
 * `started_at`/`period_started_at` vier pendente num snapshot local intermediário.
 */
export function buildMonotonicClockAnchor(
  input: LiveClockSnapshotInput,
  options: {
    nowWallMs?: number;
    nowPerfMs?: number;
    serverOffsetMs?: number;
    previousAnchor?: MonotonicClockAnchor | null;
  } = {},
): MonotonicClockAnchor {
  const nowWallMs = options.nowWallMs ?? Date.now();
  const nowPerfMs = options.nowPerfMs ?? readPerfNow(nowWallMs);
  const serverOffsetMs = options.serverOffsetMs ?? 0;
  const estimatedServerNowMs = nowWallMs + serverOffsetMs;

  const hasModernClockFields =
    input.clockStatus !== undefined ||
    input.period !== undefined ||
    input.accumulatedSeconds !== undefined ||
    input.periodStartedAt !== undefined;

  const clockStatus: LiveClockStatus = !input.isGameLive
    ? 'PAUSED'
    : input.clockStatus === 'PAUSED'
      ? 'PAUSED'
      : 'RUNNING';

  const period: LiveClockPeriod = isLiveClockPeriod(input.period) ? input.period : '1ST_HALF';

  const accumulatedSeconds =
    typeof input.accumulatedSeconds === 'number' &&
    Number.isFinite(input.accumulatedSeconds) &&
    input.accumulatedSeconds >= 0
      ? Math.floor(input.accumulatedSeconds)
      : 0;

  const stoppageMinutes =
    typeof input.stoppageMinutes === 'number' && Number.isFinite(input.stoppageMinutes)
      ? Math.max(0, Math.min(30, Math.trunc(input.stoppageMinutes)))
      : 0;

  const roundNumber =
    typeof input.roundNumber === 'number' &&
    Number.isFinite(input.roundNumber) &&
    input.roundNumber >= 1
      ? Math.floor(input.roundNumber)
      : 1;

  const periodStartedAtMs = parseFirestoreTimestampMs(input.periodStartedAt);
  const legacyStartedAtMs = parseFirestoreTimestampMs(input.startedAt);
  const activeStartMs = hasModernClockFields
    ? periodStartedAtMs ?? (accumulatedSeconds === 0 ? legacyStartedAtMs : null)
    : legacyStartedAtMs;

  let baseElapsedSeconds = accumulatedSeconds;
  let hasTimestampSource = activeStartMs !== null || accumulatedSeconds > 0;

  if (clockStatus === 'RUNNING') {
    if (activeStartMs !== null) {
      const deltaSeconds = Math.max(0, Math.floor((estimatedServerNowMs - activeStartMs) / 1000));
      baseElapsedSeconds = accumulatedSeconds + deltaSeconds;
      hasTimestampSource = true;
    } else if (
      options.previousAnchor &&
      options.previousAnchor.roundNumber === roundNumber &&
      (options.previousAnchor.hasTimestampSource || options.previousAnchor.baseElapsedSeconds > 0)
    ) {
      // Preserva o tempo acumulado se `period_started_at`/`started_at` vier pendente (null)
      // num snapshot local intermediário, evitando regressão visual para 00:00.
      baseElapsedSeconds = computeElapsedSeconds(options.previousAnchor, nowPerfMs);
      hasTimestampSource = true;
    }
  }

  return {
    clockStatus,
    period,
    baseElapsedSeconds: Math.max(0, baseElapsedSeconds),
    anchorPerfMs: nowPerfMs,
    stoppageMinutes,
    roundNumber,
    hasTimestampSource,
  };
}

/**
 * Calcula o tempo decorrido atual (em segundos, nunca negativo) usando apenas
 * o deslocamento monotônico (`performance.now()`) desde a última âncora.
 */
export function computeElapsedSeconds(
  anchor: MonotonicClockAnchor | null | undefined,
  nowPerfMs?: number,
): number {
  if (!anchor) return 0;
  if (anchor.clockStatus !== 'RUNNING') {
    return Math.max(0, anchor.baseElapsedSeconds);
  }
  if (!anchor.hasTimestampSource && anchor.baseElapsedSeconds === 0) {
    return 0;
  }
  const currentPerfMs = nowPerfMs ?? readPerfNow(anchor.anchorPerfMs);
  const deltaSeconds = Math.max(0, Math.floor((currentPerfMs - anchor.anchorPerfMs) / 1000));
  return Math.max(0, anchor.baseElapsedSeconds + deltaSeconds);
}

export function formatLiveClock(seconds: number): string {
  const safeSeconds = Math.max(0, Math.floor(seconds));
  const mins = Math.floor(safeSeconds / 60);
  const secs = safeSeconds % 60;
  return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
}

/**
 * Calcula badges automáticos de destaque na timeline em ordem cronológica:
 *  - `BRACE` (Dobradinha): 2º gol a favor do jogador (`GOAL`, exclui `OWN_GOAL`)
 *  - `HAT_TRICK` (Hat-trick): 3º+ gol a favor do jogador (`GOAL`, exclui `OWN_GOAL`)
 *  - `WALL` (Paredão): 3ª+ defesa do jogador (`SAVE`)
 */
export function computeLiveTimelineBadges(
  events: readonly GameEvent[],
): Record<string, LiveTimelineBadgeType[]> {
  const chronological = [...events].sort((a, b) => {
    const minDiff = (a.minute ?? 0) - (b.minute ?? 0);
    if (minDiff !== 0) return minDiff;
    const timeDiff = (a.createdAt?.getTime?.() ?? 0) - (b.createdAt?.getTime?.() ?? 0);
    if (timeDiff !== 0) return timeDiff;
    return a.id.localeCompare(b.id);
  });

  const goalsByPlayer = new Map<string, number>();
  const savesByPlayer = new Map<string, number>();
  const badgesByEventId: Record<string, LiveTimelineBadgeType[]> = {};

  for (const ev of chronological) {
    if (!ev.playerId) continue;
    if (ev.eventType === 'GOAL') {
      const nextGoals = (goalsByPlayer.get(ev.playerId) ?? 0) + 1;
      goalsByPlayer.set(ev.playerId, nextGoals);
      if (nextGoals === 2) {
        badgesByEventId[ev.id] = ['BRACE'];
      } else if (nextGoals >= 3) {
        badgesByEventId[ev.id] = ['HAT_TRICK'];
      }
    } else if (ev.eventType === 'SAVE') {
      const nextSaves = (savesByPlayer.get(ev.playerId) ?? 0) + 1;
      savesByPlayer.set(ev.playerId, nextSaves);
      if (nextSaves >= 3) {
        badgesByEventId[ev.id] = ['WALL'];
      }
    }
  }

  return badgesByEventId;
}

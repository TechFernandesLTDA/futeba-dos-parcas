import { describe, expect, it } from 'vitest';
import {
  buildMonotonicClockAnchor,
  computeElapsedSeconds,
  computeLiveTimelineBadges,
  formatLiveClock,
} from './liveGameClock';
import type { GameEvent } from '../types/game';

describe('liveGameClock', () => {
  it('calcula tempo decorrido monotônico sem clock drift usando performance.now()', () => {
    const anchor = buildMonotonicClockAnchor(
      {
        clockStatus: 'RUNNING',
        period: '2ND_HALF',
        accumulatedSeconds: 1200,
        periodStartedAt: 1_700_000_000_000,
        stoppageMinutes: 3,
        roundNumber: 1,
        isGameLive: true,
      },
      {
        nowWallMs: 1_700_000_030_000, // +30s desde periodStartedAt
        nowPerfMs: 5_000,
      },
    );

    expect(anchor.baseElapsedSeconds).toBe(1230);
    expect(anchor.stoppageMinutes).toBe(3);
    // +15s monotônicos depois
    expect(computeElapsedSeconds(anchor, 20_000)).toBe(1245);
    expect(formatLiveClock(1245)).toBe('20:45');
  });

  it('nunca retorna tempo negativo mesmo quando o relógio local está atrasado em relação ao servidor', () => {
    const anchor = buildMonotonicClockAnchor(
      {
        clockStatus: 'RUNNING',
        period: '1ST_HALF',
        accumulatedSeconds: 0,
        periodStartedAt: 1_700_000_120_000, // 2 min à frente do relógio local!
        isGameLive: true,
      },
      {
        nowWallMs: 1_700_000_000_000,
        nowPerfMs: 1_000,
      },
    );

    expect(anchor.baseElapsedSeconds).toBe(0);
    expect(computeElapsedSeconds(anchor, 1_000)).toBe(0);
    // Ainda assim avança monotonicamente a cada segundo sem ficar congelado em 00:00!
    expect(computeElapsedSeconds(anchor, 8_000)).toBe(7);
  });

  it('não reinicia para 00:00 quando started_at/period_started_at vier pendente num snapshot intermediário', () => {
    const firstAnchor = buildMonotonicClockAnchor(
      {
        clockStatus: 'RUNNING',
        period: '1ST_HALF',
        accumulatedSeconds: 0,
        periodStartedAt: 1_700_000_000_000,
        roundNumber: 1,
        isGameLive: true,
      },
      {
        nowWallMs: 1_700_000_300_000, // 5 min decorridos
        nowPerfMs: 10_000,
      },
    );

    expect(computeElapsedSeconds(firstAnchor, 20_000)).toBe(310);

    // Snapshot intermediário com timestamp pendente (null)
    const pendingAnchor = buildMonotonicClockAnchor(
      {
        clockStatus: 'RUNNING',
        period: '1ST_HALF',
        accumulatedSeconds: 0,
        periodStartedAt: null,
        startedAt: null,
        roundNumber: 1,
        isGameLive: true,
      },
      {
        nowWallMs: 1_700_000_310_000,
        nowPerfMs: 20_000,
        previousAnchor: firstAnchor,
      },
    );

    expect(pendingAnchor.baseElapsedSeconds).toBe(310);
    expect(computeElapsedSeconds(pendingAnchor, 25_000)).toBe(315);
  });

  it('congela o tempo exatamente em accumulated_seconds quando PAUSED e mantém fallback legado started_at', () => {
    const pausedAnchor = buildMonotonicClockAnchor(
      {
        clockStatus: 'PAUSED',
        period: 'HALFTIME',
        accumulatedSeconds: 905,
        periodStartedAt: null,
        isGameLive: true,
      },
      { nowPerfMs: 1_000 },
    );

    expect(computeElapsedSeconds(pausedAnchor, 60_000)).toBe(905);

    const legacyAnchor = buildMonotonicClockAnchor(
      {
        startedAt: new Date(1_700_000_000_000),
        isGameLive: true,
      },
      {
        nowWallMs: 1_700_000_090_000,
        nowPerfMs: 2_000,
      },
    );
    expect(computeElapsedSeconds(legacyAnchor, 7_000)).toBe(95);
  });

  it('atribui badges Dobradinha (2º gol), Hat-trick (3º+ gol) e Paredão (3ª+ defesa) sem contar OWN_GOAL', () => {
    const makeEvent = (
      id: string,
      eventType: GameEvent['eventType'],
      playerId: string,
      minute: number,
    ): GameEvent => ({
      id,
      gameId: 'g1',
      eventType,
      playerId,
      playerName: playerId,
      teamId: 't1',
      minute,
      createdBy: 'u1',
      createdAt: new Date(minute * 60_000),
    });

    const events: GameEvent[] = [
      makeEvent('e1', 'GOAL', 'p1', 3),
      makeEvent('e2', 'OWN_GOAL', 'p1', 5), // Gol contra NÃO conta para Dobradinha!
      makeEvent('e3', 'GOAL', 'p1', 10), // 2º gol a favor -> BRACE
      makeEvent('e4', 'GOAL', 'p1', 18), // 3º gol a favor -> HAT_TRICK
      makeEvent('s1', 'SAVE', 'gk1', 4),
      makeEvent('s2', 'SAVE', 'gk1', 9),
      makeEvent('s3', 'SAVE', 'gk1', 14), // 3ª defesa -> WALL
    ];

    const badges = computeLiveTimelineBadges(events);
    expect(badges.e1).toBeUndefined();
    expect(badges.e2).toBeUndefined();
    expect(badges.e3).toEqual(['BRACE']);
    expect(badges.e4).toEqual(['HAT_TRICK']);
    expect(badges.s2).toBeUndefined();
    expect(badges.s3).toEqual(['WALL']);
  });
});

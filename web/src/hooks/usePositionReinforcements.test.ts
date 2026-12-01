// @vitest-environment jsdom
import React from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Game, GameConfirmation } from '../types/game';
import type { LeaguePlayerSummary } from '../services/cloudFunctions';

const mockGetLeaguePlayers = vi.fn();
const mockGetDoc = vi.fn();
const mockBatchSet = vi.fn();
const mockBatchCommit = vi.fn();
const mockCollection = vi.fn((_db: unknown, name: string) => ({ type: 'collection', name }));
const mockDoc = vi.fn((...args: unknown[]) => {
  if (args.length === 1) {
    const col = args[0] as { name: string };
    return { path: `${col.name}/auto-id` };
  }
  return { path: args.slice(1).join('/') };
});
const mockUseAuth = vi.fn();

vi.mock('firebase/firestore', () => ({
  collection: (db: unknown, name: string) => mockCollection(db, name),
  doc: (...args: unknown[]) => mockDoc(...args),
  getDoc: (...args: unknown[]) => mockGetDoc(...args),
  serverTimestamp: vi.fn(() => 'server-timestamp'),
  writeBatch: vi.fn(() => ({
    set: mockBatchSet,
    commit: mockBatchCommit,
  })),
}));

vi.mock('../services/firebase', () => ({ db: { name: 'mock-db' }, auth: { currentUser: null } }));
vi.mock('../utils/errorLogger', () => ({
  logError: vi.fn(async () => 'err-id'),
}));
vi.mock('../services/cloudFunctions', () => ({
  getLeaguePlayers: (...args: unknown[]) => mockGetLeaguePlayers(...args),
}));
vi.mock('../contexts/AuthContext', () => ({
  useAuth: () => mockUseAuth(),
}));
vi.mock('../utils/logger', () => ({
  createLogger: () => ({
    debug: vi.fn(),
    info: vi.fn(),
    warn: vi.fn(),
    error: vi.fn(),
  }),
}));

import { usePositionReinforcements } from './usePositionReinforcements';

function createGame(overrides: Partial<Game> = {}): Game {
  return {
    id: 'game-1',
    date: '2026-12-10',
    time: '20:00',
    status: 'SCHEDULED',
    visibility: 'GROUP_ONLY',
    isPublic: false,
    maxPlayers: 14,
    maxGoalkeepers: 2,
    playersCount: 10,
    goalkeepersCount: 1,
    gameType: 'SOCIETY',
    fieldType: 'SOCIETY',
    recurrence: 'none',
    locationId: 'loc-1',
    locationName: 'Arena Central',
    locationAddress: 'Rua 1',
    dailyPrice: 25,
    totalCost: 250,
    pixKey: '',
    pixKeyType: 'CPF',
    pixBeneficiaryName: '',
    pixPaymentEnabled: false,
    numberOfTeams: 2,
    team1Name: 'Time A',
    team2Name: 'Time B',
    team1Score: 0,
    team2Score: 0,
    groupId: 'group-1',
    ownerId: 'owner-1',
    ownerName: 'Organizador',
    coOrganizers: [],
    confirmationDeadlineHours: 2,
    autoClosed: false,
    rules: '',
    requireCheckin: false,
    checkinRadiusMeters: 100,
    waitlistAutoPromoteMinutes: 15,
    votingConcluded: false,
    isLive: false,
    xpProcessed: false,
    ...overrides,
  } as Game;
}

function createConfirmation(userId: string, status: GameConfirmation['status'] = 'CONFIRMED'): GameConfirmation {
  return {
    id: `game-1_${userId}`,
    gameId: 'game-1',
    userId,
    userName: `User ${userId}`,
    position: 'FIELD',
    status,
    paymentStatus: 'PENDING',
    isCasualPlayer: false,
    goals: 0,
    assists: 0,
    saves: 0,
    yellowCards: 0,
    redCards: 0,
    xpEarned: 0,
    isMvp: false,
    isBestGk: false,
    isWorstPlayer: false,
    partialPayment: 0,
    wasPresent: false,
    isOnTheWay: false,
    checkedIn: false,
    isGuest: false,
    confirmationOrder: 1,
  };
}

function createLeaguePlayer(overrides: Partial<LeaguePlayerSummary> = {}): LeaguePlayerSummary {
  return {
    id: 'p-1',
    userId: 'player-1',
    userName: 'Carlos Goleiro',
    level: 5,
    points: 120,
    gamesPlayed: 10,
    wins: 6,
    goals: 0,
    assists: 1,
    mvpCount: 2,
    division: 'OURO',
    experiencePoints: 500,
    canReceiveInvites: true,
    preferredPosition: 'GOLEIRO',
    gkRating: 4.5,
    gkRatingSet: true,
    lookingForGameToday: true,
    hasRecentPresence: true,
    ...overrides,
  };
}

function createTestEnv() {
  const client = new QueryClient({
    defaultOptions: {
      queries: { retry: false, staleTime: 0, gcTime: 0 },
    },
  });
  const invalidateSpy = vi.spyOn(client, 'invalidateQueries');
  const wrapper = ({ children }: { children: React.ReactNode }) =>
    React.createElement(QueryClientProvider, { client }, children);
  return { client, invalidateSpy, wrapper };
}

describe('usePositionReinforcements', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockUseAuth.mockReturnValue({
      firebaseUser: { uid: 'sender-1', displayName: 'Renan' },
      user: { id: 'sender-1', name: 'Renan' },
    });
    mockGetDoc.mockResolvedValue({ exists: () => false });
    mockBatchCommit.mockResolvedValue(undefined);
  });

  it('não carrega candidatos quando game é null', () => {
    const { wrapper } = createTestEnv();
    const { result } = renderHook(
      () => usePositionReinforcements(null, [], 'GOALKEEPER'),
      { wrapper },
    );

    expect(result.current.candidates).toEqual([]);
    expect(result.current.loading).toBe(false);
    expect(result.current.error).toBeNull();
    expect(mockGetLeaguePlayers).not.toHaveBeenCalled();
  });

  it('carrega e filtra candidatos excluindo confirmações ativas e respeitando recentPresenceOnly', async () => {
    mockGetLeaguePlayers.mockResolvedValue({
      data: {
        players: [
          createLeaguePlayer({
            userId: 'confirmed-1',
            userName: 'Já Confirmado',
            preferredPosition: 'GOLEIRO',
          }),
          createLeaguePlayer({
            userId: 'cancelled-gk',
            userName: 'Goleiro Cancelado',
            preferredPosition: 'GOLEIRO',
            hasRecentPresence: true,
            lookingForGameToday: true,
          }),
          createLeaguePlayer({
            userId: 'inactive-gk',
            userName: 'Goleiro Sem Presença',
            preferredPosition: 'GOLEIRO',
            hasRecentPresence: false,
            lookingForGameToday: false,
          }),
        ],
      },
    });

    const { wrapper } = createTestEnv();
    const confirmations = [
      createConfirmation('confirmed-1', 'CONFIRMED'),
      createConfirmation('cancelled-gk', 'CANCELLED'),
    ];

    const { result } = renderHook(
      () => usePositionReinforcements(createGame(), confirmations, 'GOALKEEPER', true),
      { wrapper },
    );

    await waitFor(() => expect(result.current.loading).toBe(false));

    expect(mockGetLeaguePlayers).toHaveBeenCalledWith({
      limit: 80,
      sortField: 'experiencePoints',
      sortDirection: 'desc',
    });
    expect(result.current.candidates.map((c) => c.user.id)).toEqual(['cancelled-gk']);
    expect(result.current.error).toBeNull();
  });

  it('trata falha ao carregar reforços e permite recarregar via refetch', async () => {
    mockGetLeaguePlayers
      .mockRejectedValueOnce(new Error('Falha na Cloud Function'))
      .mockResolvedValueOnce({
        data: {
          players: [
            createLeaguePlayer({ userId: 'gk-2', userName: 'Novo Goleiro', preferredPosition: 'GOLEIRO' }),
          ],
        },
      });

    const { wrapper } = createTestEnv();
    const { result } = renderHook(
      () => usePositionReinforcements(createGame(), [], 'GOALKEEPER'),
      { wrapper },
    );

    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.error).toBeTruthy();
    expect(result.current.candidates).toEqual([]);

    act(() => {
      result.current.refetch();
    });

    await waitFor(() => expect(result.current.candidates).toHaveLength(1));
    expect(result.current.error).toBeNull();
    expect(result.current.candidates[0].user.id).toBe('gk-2');
  });

  it('envia convocação em batch, invalida queries e remove candidato da lista', async () => {
    mockGetLeaguePlayers.mockResolvedValue({
      data: {
        players: [
          createLeaguePlayer({ userId: 'sender-1', userName: 'Próprio Usuário' }),
          createLeaguePlayer({ userId: 'gk-1', userName: 'Muralha', preferredPosition: 'GOLEIRO' }),
        ],
      },
    });

    const { wrapper, invalidateSpy } = createTestEnv();
    const { result } = renderHook(
      () => usePositionReinforcements(createGame(), [], 'GOALKEEPER'),
      { wrapper },
    );

    await waitFor(() => expect(result.current.candidates).toHaveLength(2));

    const selfCandidate = result.current.candidates.find((c) => c.user.id === 'sender-1')!;
    const targetCandidate = result.current.candidates.find((c) => c.user.id === 'gk-1')!;

    await expect(result.current.sendReinforcement(selfCandidate)).resolves.toBe(false);
    expect(mockBatchCommit).not.toHaveBeenCalled();

    let sent = false;
    await act(async () => {
      sent = await result.current.sendReinforcement(targetCandidate);
    });

    expect(sent).toBe(true);
    expect(mockBatchSet).toHaveBeenCalledTimes(3);
    expect(mockBatchSet).toHaveBeenNthCalledWith(
      1,
      { path: 'confirmations/game-1_gk-1' },
      expect.objectContaining({
        id: 'game-1_gk-1',
        game_id: 'game-1',
        user_id: 'gk-1',
        position: 'GOALKEEPER',
        status: 'PENDING',
      }),
    );
    expect(mockBatchSet).toHaveBeenNthCalledWith(
      2,
      { path: 'game_summons/auto-id' },
      expect.objectContaining({
        game_id: 'game-1',
        user_id: 'gk-1',
        summoned_by: 'sender-1',
        position: 'GOALKEEPER',
        confirmation_position: 'GOALKEEPER',
      }),
    );
    expect(mockBatchSet).toHaveBeenNthCalledWith(
      3,
      { path: 'notifications/auto-id' },
      expect.objectContaining({
        user_id: 'gk-1',
        type: 'GAME_SUMMON',
        reference_id: 'game-1',
        read: false,
      }),
    );
    expect(mockBatchCommit).toHaveBeenCalledTimes(1);
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['game', 'game-1'] });
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['games'], exact: false });
    expect(result.current.candidates.some((c) => c.user.id === 'gk-1')).toBe(false);
    expect(result.current.sendingUserId).toBeNull();
  });

  it('rejeita envio quando jogador já possui confirmação existente', async () => {
    mockGetLeaguePlayers.mockResolvedValue({
      data: {
        players: [
          createLeaguePlayer({ userId: 'gk-1', userName: 'Muralha', preferredPosition: 'GOLEIRO' }),
        ],
      },
    });
    mockGetDoc.mockResolvedValueOnce({ exists: () => true });

    const { wrapper } = createTestEnv();
    const { result } = renderHook(
      () => usePositionReinforcements(createGame(), [], 'GOALKEEPER'),
      { wrapper },
    );

    await waitFor(() => expect(result.current.candidates).toHaveLength(1));

    await act(async () => {
      await expect(result.current.sendReinforcement(result.current.candidates[0])).rejects.toThrow(
        'Este jogador ja tem uma confirmacao ou convite para este jogo.',
      );
    });

    expect(mockBatchCommit).not.toHaveBeenCalled();
    expect(result.current.error).toBe('Erro ao acessar dados. Tente novamente');
    expect(result.current.sendingUserId).toBeNull();
  });

  it('mapeia erro Firestore quando batch.commit falha e limpa sendingUserId', async () => {
    mockGetLeaguePlayers.mockResolvedValue({
      data: {
        players: [
          createLeaguePlayer({ userId: 'gk-1', userName: 'Muralha', preferredPosition: 'GOLEIRO' }),
        ],
      },
    });
    const firestoreError = Object.assign(new Error('unavailable'), { code: 'unavailable' });
    mockBatchCommit.mockRejectedValueOnce(firestoreError);

    const { wrapper } = createTestEnv();
    const { result } = renderHook(
      () => usePositionReinforcements(createGame(), [], 'GOALKEEPER'),
      { wrapper },
    );

    await waitFor(() => expect(result.current.candidates).toHaveLength(1));

    await act(async () => {
      await expect(result.current.sendReinforcement(result.current.candidates[0])).rejects.toThrow('unavailable');
    });

    expect(result.current.error).toBe('Serviço temporariamente indisponível. Tente novamente');
    expect(result.current.sendingUserId).toBeNull();
  });
});

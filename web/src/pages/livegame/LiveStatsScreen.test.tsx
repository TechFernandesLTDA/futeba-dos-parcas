// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest';
import userEvent from '@testing-library/user-event';
import { renderWithProviders, screen } from '../../test/renderWithProviders';

const mocks = vi.hoisted(() => ({
  navigate: vi.fn(),
  navigateBack: vi.fn(),
  showError: vi.fn(),
  snapshot: {
    game: { exists: true, data: {} as Record<string, unknown> },
    liveScores: { exists: false, data: {} as Record<string, unknown> },
    teams: [] as Array<{ id: string; data: Record<string, unknown> }>,
    gameEvents: [] as Array<{ id: string; data: Record<string, unknown> }>,
  },
}));

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return {
    ...actual,
    useParams: () => ({ gameId: 'game-1' }),
    useNavigate: () => mocks.navigate,
  };
});

vi.mock('../../hooks/useNavigateBack', () => ({
  useNavigateBack: () => mocks.navigateBack,
}));
vi.mock('../../hooks/useDocumentTitle', () => ({ useDocumentTitle: vi.fn() }));
vi.mock('../../hooks/useMobileTopBarVisibility', () => ({ useHideMobileTopBar: vi.fn() }));
vi.mock('../../services/firebase', () => ({ db: {} }));
vi.mock('../../contexts/ToastContext', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../contexts/ToastContext')>();
  return {
    ...actual,
    useToast: () => ({ showSuccess: vi.fn(), showError: mocks.showError }),
  };
});

vi.mock('firebase/firestore', () => ({
  doc: vi.fn((_db: unknown, name: string, id: string) => ({ kind: 'doc', name, id })),
  collection: vi.fn((_db: unknown, name: string) => ({ kind: 'collection', name })),
  where: vi.fn(() => ({ kind: 'where' })),
  limit: vi.fn(() => ({ kind: 'limit' })),
  query: vi.fn((ref: unknown) => ref),
  onSnapshot: vi.fn((ref: { name: string }, next: (snap: unknown) => void) => {
    const s = mocks.snapshot;
    if (ref.name === 'games') {
      next({ exists: () => s.game.exists, id: 'game-1', data: () => s.game.data });
    } else if (ref.name === 'live_scores') {
      next({ exists: () => s.liveScores.exists, id: 'game-1', data: () => s.liveScores.data });
    } else if (ref.name === 'teams') {
      next({
        docs: s.teams.map((item) => ({ id: item.id, data: () => item.data })),
      });
    } else if (ref.name === 'game_events') {
      next({
        docs: s.gameEvents.map((item) => ({ id: item.id, data: () => item.data })),
      });
    }
    return vi.fn();
  }),
}));

import { LiveStatsScreen } from './LiveStatsScreen';

describe('LiveStatsScreen', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.snapshot.game = {
      exists: true,
      data: { status: 'LIVE', team1_name: 'Time A', team2_name: 'Time B' },
    };
    mocks.snapshot.teams = [
      { id: 't1', data: { name: 'Leões', score: 3 } },
      { id: 't2', data: { name: 'Tigres', score: 1 } },
      { id: 't3', data: { name: 'Águias', score: 2 } },
      { id: 't4', data: { name: 'Lobos', score: 0 } },
    ];
    mocks.snapshot.liveScores = {
      exists: true,
      data: {
        scores: { t1: 3, t2: 1, t3: 2, t4: 0 },
      },
    };
    mocks.snapshot.gameEvents = [
      {
        id: 'ev1',
        data: {
          event_type: 'GOAL',
          player_id: 'p1',
          player_name: 'Artilheiro Leão',
          team_id: 't1',
          minute: 5,
        },
      },
      {
        id: 'ev2',
        data: {
          event_type: 'OWN_GOAL',
          player_id: 'p2',
          player_name: 'Zagueiro Tigre',
          team_id: 't2',
          beneficiary_team_id: 't3',
          minute: 8,
        },
      },
    ];
  });

  it('renderiza placar para 4 times a partir de live_scores.scores, não soma OWN_GOAL como gol a favor e navega para placar/eventos', async () => {
    const user = userEvent.setup();
    renderWithProviders(<LiveStatsScreen />);

    expect(screen.getByText('Leões')).toBeInTheDocument();
    expect(screen.getByText('Tigres')).toBeInTheDocument();
    expect(screen.getByText('Águias')).toBeInTheDocument();
    expect(screen.getByText('Lobos')).toBeInTheDocument();
    expect(screen.getByText('Artilheiro Leão')).toBeInTheDocument();
    // Zagueiro Tigre fez OWN_GOAL, logo NÃO aparece como artilheiro dos Tigres
    expect(screen.queryByText('Zagueiro Tigre')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Placar ao Vivo' }));
    expect(mocks.navigate).toHaveBeenCalledWith('/game/game-1/live');

    await user.click(screen.getByRole('button', { name: 'Eventos' }));
    expect(mocks.navigate).toHaveBeenCalledWith('/game/game-1/events');
  });
});

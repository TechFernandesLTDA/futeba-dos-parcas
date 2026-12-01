import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeProvider, createTheme } from '@mui/material';
import { MemoryRouter } from 'react-router-dom';
import i18n from 'i18next';

const mockNavigate = vi.fn();
let mockUserRole: 'PLAYER' | 'FIELD_OWNER' | 'ADMIN' | undefined;
let mockExperiencePoints = 850;
let mockPersistedLevel = 5;
let mockDerivedLevel = 5;
let mockXpProgress = 0.65;
let mockTotalGoals = 15;
vi.mock('../../services/firebase', () => ({
  db: {}, auth: { currentUser: null }, storage: {}, functions: {}, app: {}, appCheck: null,
  messagingPromise: Promise.resolve(null),
}));

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return {
    ...actual,
    useNavigate: () => mockNavigate,
  };
});

vi.mock('../../../contexts/AuthContext', () => ({
  useAuth: () => ({
    user: {
      id: 'user-1',
      name: 'Carlos Teste',
      nickname: 'Carlão',
      email: 'carlos@test.com',
      role: mockUserRole,
      level: mockPersistedLevel,
      experiencePoints: mockExperiencePoints,
      totalGames: 42,
      totalGoals: mockTotalGoals,
      mvpCount: 3,
      currentStreak: 5,
      bestStreak: 10,
      strikerRating: 3.5,
      midRating: 4.0,
      defenderRating: 2.0,
      gkRating: 1.0,
      autoStrikerRating: 1.6,
    },
    firebaseUser: {
      uid: 'user-1',
      email: 'carlos@test.com',
    },
    logout: vi.fn().mockResolvedValue(undefined),
    loading: false,
    refreshUser: vi.fn(),
  }),
}));

vi.mock('../../../types/user', () => ({
  getLevelColor: () => '#00C853',
}));

// handleBadgeImageError foi adicionado ao levelBadge em refactor recente. #2330
vi.mock('../../../utils/levelBadge', () => ({
  getLevelBadgeImage: () => '/images/badge-5.png',
  getLevelBadgeDescription: (level: number, name: string) => `Nível ${level} - ${name}`,
  handleBadgeImageError: vi.fn(),
}));

vi.mock('../../../types/gamification', () => ({
  BADGE_DEFINITIONS: [
    {
      id: 'goals_10',
      name: 'Goleador',
      description: 'Marque 10 gols',
      icon: '🥅',
      category: 'goals',
      rarity: 'COMUM',
      requirement: '10 gols',
      xpReward: 50,
      progressStat: 'totalGoals',
      progressThreshold: 10,
    },
  ],
  LEVEL_TABLE: [
    { level: 5, name: 'Craque', xpRequired: 500 },
    { level: 6, name: 'Mestre', xpRequired: 1000 },
  ],
  getLevelForXp: () => mockDerivedLevel,
  getXpProgress: () => mockXpProgress,
  getXpRemaining: () => 150,
  getLevelEntry: (level: number) => ({
    level,
    name: 'Craque',
    xpRequired: level === 5 ? 500 : 1000,
  }),
}));

vi.mock('../../../hooks/useGamificationColors', () => ({
  useGamificationColors: () => ({
    gold: '#FFD700',
    silver: '#C0C0C0',
    bronze: '#CD7F32',
    xp: '#9C27B0',
    level: '#00BCD4',
    mvp: '#FFD700',
    streak: '#FF5722',
  }),
  useGamificationTextColors: () => ({
    gold: '#A16207',
    silver: '#616161',
    bronze: '#8A4B00',
    xp: '#9C27B0',
    level: '#00707F',
    mvp: '#A16207',
    streak: '#C2410C',
  }),
}));

vi.mock('../../../hooks/useLookingForGameToday', () => ({
  useLookingForGameToday: () => ({
    setLookingForGameToday: vi.fn().mockResolvedValue(undefined),
    loading: false,
    error: null,
  }),
}));

vi.mock('../../../hooks/useBadges', () => ({
  useBadges: () => ({
    badges: [],
    unlockedIds: new Set<string>(),
    loading: false,
    error: null,
  }),
}));

vi.mock('../../../utils/logger', () => ({
  createLogger: () => ({
    debug: vi.fn(),
    info: vi.fn(),
    warn: vi.fn(),
    error: vi.fn(),
  }),
}));

vi.mock('../../../contexts/ToastContext', () => ({
  useToast: () => ({
    showError: vi.fn(),
    showSuccess: vi.fn(),
    showInfo: vi.fn(),
  }),
}));

// TeamBadge (usado em ProfileTab para exibir time favorito) chama useTeams. #2330
vi.mock('../../../contexts/TeamsContext', () => ({
  useTeams: () => ({ teams: [], teamsById: new Map(), loading: false, error: null }),
  TeamsProvider: ({ children }: { children: React.ReactNode }) => children,
}));

import { ProfileTab } from './ProfileTab';

const theme = createTheme();

function renderProfileTab() {
  return render(
    <ThemeProvider theme={theme}>
      <MemoryRouter>
        <ProfileTab />
      </MemoryRouter>
    </ThemeProvider>
  );
}

describe('ProfileTab', () => {
  beforeEach(async () => {
    vi.clearAllMocks();
    await i18n.changeLanguage('pt-BR');
    mockUserRole = undefined;
    mockExperiencePoints = 850;
    mockPersistedLevel = 5;
    mockDerivedLevel = 5;
    mockXpProgress = 0.65;
    mockTotalGoals = 15;
  });

  it('renderiza o nome do usuário', () => {
    renderProfileTab();
    expect(screen.getByText('Carlos Teste')).toBeInTheDocument();
  });

  it('explica a nota calculada pelos jogos em vez de "Auto:"', () => {
    renderProfileTab();
    expect(screen.getByText('Pelos jogos: 1,6')).toBeInTheDocument();
    expect(screen.getByText('3,5')).toBeInTheDocument();
    expect(screen.getByText(/"Pelos jogos" é calculado pelo seu desempenho/)).toBeInTheDocument();
    expect(screen.queryByText(/Auto:/)).not.toBeInTheDocument();
  });

  it('renderiza as iniciais no avatar', () => {
    renderProfileTab();
    expect(screen.getByText('CT')).toBeInTheDocument();
  });

  it('renderiza badge de nível com imagem', () => {
    renderProfileTab();
    const badgeImg = screen.getByAltText(/nível 5/i);
    expect(badgeImg).toBeInTheDocument();
  });

  it('renderiza barra de progresso XP', () => {
    renderProfileTab();
    // LinearProgress renderiza com role="progressbar"
    const progressBars = screen.getAllByRole('progressbar');
    expect(progressBars.length).toBeGreaterThan(0);
  });

  it('deriva o nível exibido do XP em vez do nível persistido', () => {
    mockPersistedLevel = 2;
    mockDerivedLevel = 3;

    renderProfileTab();

    expect(screen.getByAltText(/nível 3/i)).toBeInTheDocument();
    expect(screen.getByText('Nível 3')).toBeInTheDocument();
  });

  it('exibe estado terminal sem denominador zero no nível máximo', () => {
    mockExperiencePoints = 100_000;
    mockPersistedLevel = 19;
    mockDerivedLevel = 20;
    mockXpProgress = 1;

    renderProfileTab();

    expect(screen.getByText('Nível máximo!')).toBeInTheDocument();
    expect(screen.queryByText(/\/\s*0 XP/)).not.toBeInTheDocument();
  });

  it('renderiza resumo de estatísticas (jogos, gols, MVPs)', () => {
    renderProfileTab();
    expect(screen.getByText('42')).toBeInTheDocument(); // totalGames
    expect(screen.getByText('15')).toBeInTheDocument(); // totalGoals
    expect(screen.getByText('3')).toBeInTheDocument();  // mvpCount
    expect(screen.getByText('Jogos')).toBeInTheDocument();
    expect(screen.getByText('Gols')).toBeInTheDocument();
    expect(screen.getByText('MVPs')).toBeInTheDocument();
  });

  it('exibe hint de near-badge quando os totais já chegam perto da meta no carregamento inicial', () => {
    mockTotalGoals = 8;

    renderProfileTab();

    expect(screen.getByText('Foco da semana')).toBeInTheDocument();
    expect(screen.getByText('Faltam 2 para desbloquear a conquista Goleador (8/10).')).toBeInTheDocument();
  });

  it('exibe botão Editar Perfil', () => {
    renderProfileTab();
    const editButton = screen.getByRole('button', { name: 'Editar Perfil' });
    const levelAction = screen.getByRole('button', {
      name: 'Ver jornada de nível - Nível 5',
    });

    expect(editButton).toBeInTheDocument();
    expect(editButton.compareDocumentPosition(levelAction) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('navega para editar perfil ao clicar no botão', async () => {
    const user = userEvent.setup();
    renderProfileTab();

    await user.click(screen.getByText('Editar Perfil'));
    expect(mockNavigate).toHaveBeenCalledWith('/profile/edit');
  });

  it('abre a jornada de nível por Enter e Espaço com nome acessível', async () => {
    const user = userEvent.setup();
    renderProfileTab();
    const levelAction = screen.getByRole('button', {
      name: 'Ver jornada de nível - Nível 5',
    });

    levelAction.focus();
    await user.keyboard('{Enter}');
    expect(mockNavigate).toHaveBeenLastCalledWith('/level-journey');

    mockNavigate.mockClear();
    levelAction.focus();
    await user.keyboard(' ');
    expect(mockNavigate).toHaveBeenLastCalledWith('/level-journey');
  });

  it('traduz o nome acessível da jornada de nível para inglês', async () => {
    await i18n.changeLanguage('en');
    renderProfileTab();

    expect(screen.getByRole('button', {
      name: 'View level journey - Level 5',
    })).toBeInTheDocument();
  });

  it('possui menu com aria-label acessível', () => {
    renderProfileTab();
    expect(screen.getByRole('list', { name: /menu do perfil/i })).toBeInTheDocument();
  });

  it.each([
    ['PLAYER', 'Quadras', '/map/locations'],
    ['FIELD_OWNER', 'Gerenciar Quadras', '/locations'],
    ['ADMIN', 'Gerenciar Quadras', '/locations'],
  ] as const)('oferece uma única ação de Quadras para %s', async (role, label, expected) => {
    mockUserRole = role;
    const user = userEvent.setup();
    renderProfileTab();

    const action = screen.getByRole('button', { name: label });
    await user.click(action);

    expect(mockNavigate).toHaveBeenCalledWith(expected);
    expect(screen.getAllByRole('button', { name: label })).toHaveLength(1);
  });

  it('mostra Gerenciar Usuários para administradores', async () => {
    const user = userEvent.setup();
    mockUserRole = 'ADMIN';

    renderProfileTab();

    await user.click(screen.getByText('Gerenciar Usuários'));
    expect(mockNavigate).toHaveBeenCalledWith('/admin/users');
  });
});

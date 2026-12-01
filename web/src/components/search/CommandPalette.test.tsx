import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeProvider, createTheme } from '@mui/material';
import { MemoryRouter } from 'react-router-dom';

const mockNavigate = vi.fn();
const mockShowError = vi.fn();

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return {
    ...actual,
    useNavigate: () => mockNavigate,
  };
});

vi.mock('firebase/firestore', () => ({
  collection: vi.fn(),
  query: vi.fn(),
  where: vi.fn(),
  limit: vi.fn(),
  orderBy: vi.fn(),
  getDocs: vi.fn().mockResolvedValue({ docs: [] }),
}));

vi.mock('../../services/firebase', () => ({ db: {} }));
vi.mock('../../services/cloudFunctions', () => ({
  getLeaguePlayers: vi.fn().mockResolvedValue({ data: { players: [] } }),
}));

vi.mock('../../utils/firestoreHelpers', () => ({
  snakeToCamel: (obj: unknown) => obj,
}));

vi.mock('../../utils/logger', () => ({
  createLogger: () => ({ info: vi.fn(), warn: vi.fn(), error: vi.fn() }),
}));

vi.mock('../../types/gamification', () => ({
  getLevelForXp: () => 1,
}));

vi.mock('../../utils/dateFormatters', () => ({
  formatGameDate: () => 'Hoje',
}));

vi.mock('../../contexts', () => ({
  useToast: () => ({ showError: mockShowError }),
}));

vi.mock('../common/GameCard', () => ({
  LoadingState: () => <div data-testid="loading-state">Carregando...</div>,
}));

import { CommandPalette } from './CommandPalette';

const theme = createTheme();

function renderWithTheme(ui: React.ReactElement) {
  return render(
    <ThemeProvider theme={theme}>
      <MemoryRouter>{ui}</MemoryRouter>
    </ThemeProvider>
  );
}

// Causa raiz do hang #2330 corrigida: useToast() no SearchPanel interno retornava
// novo showError a cada render, disparando setResults([]) em loop infinito.
describe('CommandPalette', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('renderiza dialog quando aberto', () => {
    renderWithTheme(
      <CommandPalette open={true} onOpen={vi.fn()} onClose={vi.fn()} />
    );

    expect(screen.getByText('Busca global')).toBeInTheDocument();
  });

  it('não renderiza conteúdo quando fechado', () => {
    renderWithTheme(
      <CommandPalette open={false} onOpen={vi.fn()} onClose={vi.fn()} />
    );

    expect(screen.queryByText('Busca global')).not.toBeInTheDocument();
  });

  it('mostra Esc como dica de teclado', () => {
    renderWithTheme(
      <CommandPalette open={true} onOpen={vi.fn()} onClose={vi.fn()} />
    );

    expect(screen.getAllByText('Esc').length).toBeGreaterThanOrEqual(1);
  });

  it('tem botão fechar', () => {
    renderWithTheme(
      <CommandPalette open={true} onOpen={vi.fn()} onClose={vi.fn()} />
    );

    expect(screen.getByLabelText('Fechar busca')).toBeInTheDocument();
  });

  it('chama onClose ao clicar no botão fechar', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    renderWithTheme(
      <CommandPalette open={true} onOpen={vi.fn()} onClose={onClose} />
    );

    await user.click(screen.getByLabelText('Fechar busca'));

    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('chama onClose ao pressionar Escape (MUI nativo)', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    renderWithTheme(
      <CommandPalette open={true} onOpen={vi.fn()} onClose={onClose} />
    );

    await user.keyboard('{Escape}');

    expect(onClose).toHaveBeenCalled();
  });

  it('não monta SearchPanel quando fechado (abertura controlada por GlobalShortcuts)', () => {
    renderWithTheme(
      <CommandPalette open={false} onOpen={vi.fn()} onClose={vi.fn()} />
    );

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.queryByText('Criar Jogo')).not.toBeInTheDocument();
  });

  it('renderiza SearchPanel interno quando aberto', () => {
    renderWithTheme(
      <CommandPalette open={true} onOpen={vi.fn()} onClose={vi.fn()} />
    );

    expect(screen.getByText('Criar Jogo')).toBeInTheDocument();
  });
});

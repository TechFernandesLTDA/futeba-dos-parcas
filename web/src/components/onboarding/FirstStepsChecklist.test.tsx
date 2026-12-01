import type { ComponentProps } from 'react';
import { createTheme, ThemeProvider } from '@mui/material';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ChecklistStep, OnboardingStepId } from './FirstStepsChecklist';
import { FirstStepsChecklist } from './FirstStepsChecklist';

const mockNavigate = vi.hoisted(() => vi.fn());

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual<typeof import('react-router-dom')>('react-router-dom');
  return { ...actual, useNavigate: () => mockNavigate };
});

const theme = createTheme();

function makeStep(
  id: OnboardingStepId,
  label: string,
  completed: boolean,
  overrides: Partial<ChecklistStep> = {},
): ChecklistStep {
  return {
    id,
    label,
    subtitle: `Subtítulo ${label}`,
    actionLabel: `Ação ${label}`,
    navigateTo: `/${id}`,
    completed,
    ...overrides,
  };
}

function renderChecklist(
  steps: ChecklistStep[],
  props: Partial<Omit<ComponentProps<typeof FirstStepsChecklist>, 'steps' | 'visible' | 'onDismiss'>> = {},
) {
  return render(
    <ThemeProvider theme={theme}>
      <FirstStepsChecklist steps={steps} visible onDismiss={vi.fn()} {...props} />
    </ThemeProvider>,
  );
}

describe('FirstStepsChecklist', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('executa a ação customizada sem navegar e desmontar o diálogo aberto', async () => {
    const onAction = vi.fn();
    const user = userEvent.setup();
    renderChecklist([
      {
        id: 'invite_players',
        label: 'Convide jogadores',
        subtitle: 'Compartilhe o convite',
        actionLabel: 'Convidar',
        navigateTo: '/group/group-1?tab=members',
        onAction,
        completed: false,
      },
    ]);

    await user.click(screen.getByRole('button', { name: 'Convidar' }));

    expect(onAction).toHaveBeenCalledTimes(1);
    expect(mockNavigate).not.toHaveBeenCalled();
  });

  it('navega para o destino quando a etapa não possui ação customizada', async () => {
    const user = userEvent.setup();
    renderChecklist([
      {
        id: 'complete_profile',
        label: 'Complete seu perfil',
        subtitle: 'Adicione uma foto',
        actionLabel: 'Ir ao Perfil',
        navigateTo: '/profile',
        completed: false,
      },
    ]);

    await user.click(screen.getByRole('button', { name: 'Ir ao Perfil' }));

    expect(mockNavigate).toHaveBeenCalledWith('/profile');
  });

  it('preserva comportamento atual quando maxVisible é omitido (concluídos sempre visíveis)', () => {
    const steps: ChecklistStep[] = [
      makeStep('complete_profile', 'Passo 1', true),
      makeStep('join_or_create_group', 'Passo 2', true),
      makeStep('confirm_presence', 'Passo 3', true),
      makeStep('play_first_game', 'Passo 4', false),
      makeStep('configure_group', 'Passo 5', false),
      makeStep('invite_players', 'Passo 6', false),
    ];

    renderChecklist(steps, { maxIncomplete: 2 });

    expect(screen.getByText('Passo 1')).toBeInTheDocument();
    expect(screen.getByText('Passo 2')).toBeInTheDocument();
    expect(screen.getByText('Passo 3')).toBeInTheDocument();
    expect(screen.getByText('Passo 4')).toBeInTheDocument();
    expect(screen.getByText('Passo 5')).toBeInTheDocument();
    expect(screen.queryByText('Passo 6')).not.toBeVisible();
    expect(screen.getByRole('button', { name: 'Ver todos (1)' })).toBeInTheDocument();
  });

  it('limita apenas passos pendentes quando não há passos concluídos', async () => {
    const user = userEvent.setup();
    const steps: ChecklistStep[] = [
      makeStep('complete_profile', 'Passo 1', false),
      makeStep('join_or_create_group', 'Passo 2', false),
      makeStep('confirm_presence', 'Passo 3', false),
      makeStep('play_first_game', 'Passo 4', false),
    ];

    renderChecklist(steps, { maxIncomplete: 3, maxVisible: 2 });

    expect(screen.getByText('Passo 1')).toBeVisible();
    expect(screen.getByText('Passo 2')).toBeVisible();
    expect(screen.queryByText('Passo 3')).not.toBeVisible();
    expect(screen.queryByText('Passo 4')).not.toBeVisible();

    await user.click(screen.getByRole('button', { name: 'Ver todos (2)' }));

    await waitFor(() => {
      expect(screen.getByText('Passo 3')).toBeVisible();
      expect(screen.getByText('Passo 4')).toBeVisible();
    });
    expect(screen.getByRole('button', { name: 'Ver menos' })).toBeInTheDocument();
  });

  it('prioriza pendentes e preenche orçamento restante com os concluídos mais recentes mantendo a ordem original', () => {
    const steps: ChecklistStep[] = [
      makeStep('complete_profile', 'Concluído 1', true),
      makeStep('join_or_create_group', 'Pendente 1', false),
      makeStep('confirm_presence', 'Concluído 2', true),
      makeStep('play_first_game', 'Pendente 2', false),
      makeStep('configure_group', 'Concluído 3', true),
    ];

    renderChecklist(steps, { maxIncomplete: 2, maxVisible: 3 });

    expect(screen.queryByText('Concluído 1')).not.toBeInTheDocument();
    expect(screen.queryByText('Concluído 2')).not.toBeInTheDocument();
    expect(screen.getByText('Pendente 1')).toBeInTheDocument();
    expect(screen.getByText('Pendente 2')).toBeInTheDocument();
    expect(screen.getByText('Concluído 3')).toBeInTheDocument();

    // Ordem original preservada: Pendente 1 -> Pendente 2 -> Concluído 3
    const renderedLabels = screen
      .getAllByText(/^(Concluído|Pendente) \d$/)
      .map(el => el.textContent);
    expect(renderedLabels).toEqual(['Pendente 1', 'Pendente 2', 'Concluído 3']);

    // Não há pendentes ocultos: botão de expandir não deve aparecer
    expect(screen.queryByRole('button', { name: /Ver todos/i })).not.toBeInTheDocument();
  });

  it('oculta concluídos quando orçamento é esgotado por pendentes e expande/recolhe pendentes excedentes', async () => {
    const user = userEvent.setup();
    const steps: ChecklistStep[] = [
      makeStep('complete_profile', 'Concluído 1', true),
      makeStep('join_or_create_group', 'Pendente 1', false),
      makeStep('confirm_presence', 'Pendente 2', false),
      makeStep('play_first_game', 'Pendente 3', false),
    ];

    renderChecklist(steps, { maxIncomplete: 2, maxVisible: 2 });

    expect(screen.queryByText('Concluído 1')).not.toBeInTheDocument();
    expect(screen.getByText('Pendente 1')).toBeVisible();
    expect(screen.getByText('Pendente 2')).toBeVisible();
    expect(screen.queryByText('Pendente 3')).not.toBeVisible();

    await user.click(screen.getByRole('button', { name: 'Ver todos (1)' }));

    await waitFor(() => {
      expect(screen.getByText('Pendente 3')).toBeVisible();
    });
    expect(screen.getByRole('button', { name: 'Ver menos' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Ver menos' }));

    await waitFor(() => {
      expect(screen.queryByText('Pendente 3')).not.toBeVisible();
    });
    expect(screen.getByRole('button', { name: 'Ver todos (1)' })).toBeInTheDocument();
  });

  it('mantém contador e barra de progresso com os totais globais mesmo com maxVisible', () => {
    const steps: ChecklistStep[] = [
      makeStep('complete_profile', 'Concluído 1', true),
      makeStep('join_or_create_group', 'Concluído 2', true),
      makeStep('confirm_presence', 'Concluído 3', true),
      makeStep('play_first_game', 'Pendente 1', false),
      makeStep('configure_group', 'Pendente 2', false),
    ];

    renderChecklist(steps, { maxIncomplete: 1, maxVisible: 2 });

    expect(screen.getByText('3/5 concluídos')).toBeInTheDocument();
    const progressBar = screen.getByRole('progressbar', {
      name: '3 de 5 passos concluídos',
    });
    expect(progressBar).toHaveAttribute('aria-valuenow', '60');
    expect(screen.getByRole('button', { name: 'Ver todos (1)' })).toBeInTheDocument();
  });

  it('lida com maxVisible igual a zero ocultando todos os itens iniciais e mantendo progresso global', async () => {
    const user = userEvent.setup();
    const steps: ChecklistStep[] = [
      makeStep('complete_profile', 'Concluído 1', true),
      makeStep('join_or_create_group', 'Pendente 1', false),
    ];

    renderChecklist(steps, { maxVisible: 0 });

    expect(screen.queryByText('Concluído 1')).not.toBeInTheDocument();
    expect(screen.queryByText('Pendente 1')).not.toBeVisible();
    expect(screen.getByText('1/2 concluídos')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Ver todos (1)' }));

    await waitFor(() => {
      expect(screen.getByText('Pendente 1')).toBeVisible();
    });
  });
});

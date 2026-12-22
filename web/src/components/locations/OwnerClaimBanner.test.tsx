import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { ThemeProvider, createTheme } from '@mui/material';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Location } from '../../types/location';

const mockShowSuccess = vi.fn();
const mockShowError = vi.fn();
const mockSubmitClaim = vi.fn();
const authState = vi.hoisted(() => ({
  user: { id: 'owner-candidate', name: 'Carlos Dono', email: 'carlos@arena.com.br', role: 'PLAYER' } as {
    id: string;
    name: string;
    email: string;
    role: string;
  } | null,
}));

vi.mock('../../services/firebase', () => ({ db: {} }));
vi.mock('../../contexts/AuthContext', () => ({
  useAuth: () => ({ user: authState.user }),
}));

vi.mock('../../contexts/ToastContext', () => ({
  useToast: () => ({
    showSuccess: mockShowSuccess,
    showError: mockShowError,
  }),
}));

vi.mock('../../hooks/useCommunityVenueIntelligence', async () => {
  const actual = await vi.importActual<typeof import('../../hooks/useCommunityVenueIntelligence')>(
    '../../hooks/useCommunityVenueIntelligence',
  );
  return {
    ...actual,
    useCommunityVenueIntelligence: () => ({
      loading: false,
      error: null,
      clearError: vi.fn(),
      actionLoading: {
        createLocation: false,
        reportPrice: false,
        crossValidate: false,
        fetchRankings: false,
        submitClaim: false,
      },
      createCommunityLocation: vi.fn(),
      submitLocationPriceReport: vi.fn(),
      submitLocationCrossValidation: vi.fn(),
      getVenueIntelligenceRankings: vi.fn(),
      submitLocationOwnershipClaim: mockSubmitClaim,
    }),
  };
});

import { OwnerClaimBanner } from './OwnerClaimBanner';

const theme = createTheme();

function makeLocation(extra: Record<string, unknown> = {}): Location {
  return {
    id: 'loc-99',
    name: 'Arena Gol de Placa',
    address: 'Av. Brasil, 500',
    cep: '80000000',
    street: 'Av. Brasil',
    number: '500',
    complement: '',
    district: 'Batel',
    city: 'Curitiba',
    state: 'PR',
    country: 'BR',
    neighborhood: 'Batel',
    region: 'Sul',
    ownerId: 'system',
    managers: [],
    isVerified: false,
    isActive: true,
    rating: 4.8,
    ratingCount: 24,
    reviewCount: 24,
    gamesCount: 58,
    description: '',
    amenities: [],
    openingTime: '07:00',
    closingTime: '23:00',
    operatingDays: [1, 2, 3, 4, 5, 6, 7],
    minGameDurationMinutes: 60,
    fieldCount: 2,
    hasActiveFields: true,
    communityContributorsCount: 11,
    communityIntelligenceScore: 87,
    ...extra,
  } as Location;
}

describe('OwnerClaimBanner', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    authState.user = {
      id: 'owner-candidate',
      name: 'Carlos Dono',
      email: 'carlos@arena.com.br',
      role: 'PLAYER',
    };
  });

  it('exibe tração da quadra e links pré-preenchidos de E-mail e WhatsApp', () => {
    render(
      <ThemeProvider theme={theme}>
        <OwnerClaimBanner location={makeLocation()} />
      </ThemeProvider>,
    );

    expect(screen.getByText('É dono desta quadra?')).toBeInTheDocument();
    expect(screen.getByText('58')).toBeInTheDocument();
    expect(screen.getByText('24')).toBeInTheDocument();
    expect(screen.getByText('11')).toBeInTheDocument();
    expect(screen.getByText('87/100')).toBeInTheDocument();

    const emailLink = screen.getByRole('link', { name: /contato@techfernandes\.com\.br/i });
    expect(emailLink).toHaveAttribute(
      'href',
      expect.stringContaining('mailto:contato@techfernandes.com.br?subject='),
    );
    expect(emailLink.getAttribute('href')).toContain(encodeURIComponent('Arena Gol de Placa'));

    const whatsappLink = screen.getByRole('link', { name: /WhatsApp/i });
    expect(whatsappLink).toHaveAttribute(
      'href',
      expect.stringContaining('https://wa.me/?text='),
    );
    expect(whatsappLink).toHaveAttribute('rel', 'noopener noreferrer');
  });

  it('valida campos obrigatórios e envia reivindicação pelo app', async () => {
    mockSubmitClaim.mockResolvedValue({
      claimId: 'claim-1',
      locationId: 'loc-99',
      status: 'PENDING_REVIEW',
      tractionSnapshot: {
        gamesCount: 58,
        reviewsCount: 24,
        contributorsCount: 11,
        intelligenceScore: 87,
      },
      supportEmail: 'contato@techfernandes.com.br',
      contactSummary: 'Resumo',
      mailtoUrl: 'mailto:contato@techfernandes.com.br?subject=ok',
      whatsappUrl: 'https://wa.me/?text=ok',
    });

    render(
      <ThemeProvider theme={theme}>
        <OwnerClaimBanner location={makeLocation()} />
      </ThemeProvider>,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Reivindicar pelo app' }));
    fireEvent.click(screen.getByRole('button', { name: 'Enviar solicitação' }));

    expect(screen.getByText('Informe seu nome completo.')).toBeInTheDocument();
    expect(screen.getByText('Informe um telefone/WhatsApp válido com DDD.')).toBeInTheDocument();
    expect(mockSubmitClaim).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText(/Seu nome completo/i), { target: { value: 'Carlos Silva' } });
    fireEvent.change(screen.getByLabelText(/Telefone \/ WhatsApp/i), { target: { value: '(41) 99888-7766' } });
    fireEvent.click(screen.getByRole('button', { name: 'Enviar solicitação' }));

    await waitFor(() => {
      expect(mockSubmitClaim).toHaveBeenCalledWith({
        locationId: 'loc-99',
        ownerName: 'Carlos Silva',
        role: 'OWNER',
        phone: '(41) 99888-7766',
        email: 'carlos@arena.com.br',
        cnpj: undefined,
        proofNote: undefined,
      });
    });

    expect(await screen.findByText(/Reivindicação enviada com sucesso/i)).toBeInTheDocument();
    expect(mockShowSuccess).toHaveBeenCalled();
  });
});

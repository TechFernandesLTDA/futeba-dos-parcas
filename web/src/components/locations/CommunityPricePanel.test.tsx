import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { ThemeProvider, createTheme } from '@mui/material';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Location } from '../../types/location';

const mockShowSuccess = vi.fn();
const mockShowError = vi.fn();
const mockSubmitPriceReport = vi.fn();
const mockSubmitCrossValidation = vi.fn();
const authState = vi.hoisted(() => ({
  user: { id: 'user-1', name: 'Boleiro Teste', role: 'PLAYER' } as { id: string; name: string; role: string } | null,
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
      submitLocationPriceReport: mockSubmitPriceReport,
      submitLocationCrossValidation: mockSubmitCrossValidation,
      getVenueIntelligenceRankings: vi.fn(),
      submitLocationOwnershipClaim: vi.fn(),
    }),
  };
});

import { CommunityPricePanel } from './CommunityPricePanel';

const theme = createTheme();

function makeLocation(extra: Record<string, unknown> = {}): Location {
  return {
    id: 'loc-1',
    name: 'Arena Central',
    address: 'Rua A, 123',
    cep: '80000000',
    street: 'Rua A',
    number: '123',
    complement: '',
    district: 'Centro',
    city: 'Curitiba',
    state: 'PR',
    country: 'BR',
    neighborhood: 'Centro',
    region: 'Sul',
    ownerId: 'owner-1',
    managers: [],
    isVerified: false,
    isActive: true,
    rating: 4.5,
    ratingCount: 10,
    description: '',
    amenities: [],
    openingTime: '06:00',
    closingTime: '23:00',
    operatingDays: [1, 2, 3, 4, 5, 6, 7],
    minGameDurationMinutes: 60,
    fieldCount: 1,
    hasActiveFields: true,
    ...extra,
  } as Location;
}

function renderPanel(location: Location) {
  return render(
    <ThemeProvider theme={theme}>
      <CommunityPricePanel location={location} />
    </ThemeProvider>,
  );
}

describe('CommunityPricePanel', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    authState.user = { id: 'user-1', name: 'Boleiro Teste', role: 'PLAYER' };
  });

  it('mostra estado vazio quando não há relatos de preço', () => {
    renderPanel(makeLocation());

    expect(screen.getByText('Ainda não temos relatos de preço da galera')).toBeInTheDocument();
  });

  it('exibe mediana, faixa, confiança e quebra por modalidade', () => {
    const location = makeLocation({
      communityStatus: 'COMMUNITY_VERIFIED',
      communityIntelligenceScore: 82,
      communityPricing: {
        medianHourly: 200,
        minHourly: 180,
        maxHourly: 240,
        medianPerPlayer: 15,
        confidenceScore: 78,
        confidenceLevel: 'HIGH',
        sampleCount: 8,
        outlierCount: 1,
        byModality: {
          SOCIETY: { medianHourly: 210, minHourly: 190, maxHourly: 240, sampleCount: 6 },
          FUTSAL: { medianHourly: 170, minHourly: 160, maxHourly: 180, sampleCount: 2 },
        },
        updatedAt: '2026-12-20T12:00:00Z',
      },
    });

    renderPanel(location);

    expect(screen.getByText('Verificada pela comunidade')).toBeInTheDocument();
    expect(screen.getByText('Inteligência 82/100')).toBeInTheDocument();
    expect(screen.getByText(/R\$\s*200,00/)).toBeInTheDocument();
    expect(screen.getByText(/Alta confiança \(78%\)/)).toBeInTheDocument();
    expect(screen.getByText(/8 relatos · 1 outlier\(s\) ignorado\(s\)/)).toBeInTheDocument();
    expect(screen.getAllByText('Society').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText(/R\$\s*210,00\/h/)).toBeInTheDocument();
    expect(screen.getByText('Futsal')).toBeInTheDocument();
    expect(screen.getByText(/R\$\s*170,00\/h/)).toBeInTheDocument();
  });

  it('valida envio vazio e chama submitLocationPriceReport com valores válidos', async () => {
    mockSubmitPriceReport.mockResolvedValue({
      reportId: 'rep-1',
      locationId: 'loc-1',
      hasCheckinEvidence: true,
      weight: 2,
      communityPricing: {
        medianHourly: 220,
        minHourly: 220,
        maxHourly: 220,
        medianPerPlayer: 16,
        confidenceScore: 35,
        confidenceLevel: 'LOW',
        sampleCount: 1,
        outlierCount: 0,
        byModality: {},
        updatedAt: '2026-12-22T00:00:00Z',
      },
      communityIntelligenceScore: 60,
      freshnessScore: 100,
      pointsAwarded: 20,
    });

    renderPanel(makeLocation());

    fireEvent.click(screen.getByRole('button', { name: 'Informar ou atualizar preço' }));
    fireEvent.click(screen.getByRole('button', { name: 'Enviar preço' }));

    expect(screen.getByText('Informe o preço por hora ou o valor por jogador.')).toBeInTheDocument();
    expect(mockSubmitPriceReport).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText('Valor por hora'), { target: { value: '220' } });
    fireEvent.click(screen.getByRole('button', { name: 'Enviar preço' }));

    await waitFor(() => {
      expect(mockSubmitPriceReport).toHaveBeenCalledWith({
        locationId: 'loc-1',
        modality: 'SOCIETY',
        timeSlot: 'WEEKDAY_NIGHT',
        hourlyPrice: 220,
        perPlayerPrice: undefined,
        playersEstimate: 14,
        notes: undefined,
      });
    });
    expect(mockShowSuccess).toHaveBeenCalled();
  });

  it('chama submitLocationCrossValidation ao confirmar atributo', async () => {
    mockSubmitCrossValidation.mockResolvedValue({
      validationId: 'val-1',
      locationId: 'loc-1',
      attribute: 'price',
      vote: 'CONFIRM',
      hasCheckinEvidence: false,
      hasScheduledGameSignal: false,
      weight: 1,
      confirmWeight: 3,
      rejectWeight: 0,
      consensusStatus: 'APPROVED',
      appliedFieldUpdate: true,
      promotedToVerified: true,
      communityStatus: 'COMMUNITY_VERIFIED',
      communityIntelligenceScore: 74,
      freshnessScore: 95,
      pointsAwarded: 15,
    });

    renderPanel(makeLocation());

    fireEvent.click(screen.getByRole('button', { name: 'Validar informações' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirmar' }));

    await waitFor(() => {
      expect(mockSubmitCrossValidation).toHaveBeenCalledWith({
        locationId: 'loc-1',
        attribute: 'price',
        vote: 'CONFIRM',
        suggestedValue: undefined,
        notes: undefined,
      });
    });
    expect(mockShowSuccess).toHaveBeenCalledWith(
      'Boa! Com a sua validação, a quadra virou Verificada pela comunidade!',
    );
  });
});

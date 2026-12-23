import React from 'react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { ThemeProvider, createTheme } from '@mui/material';
import { VenueCommunitySelfServiceHub } from './VenueCommunitySelfServiceHub';
import type { Location } from '../../types/location';

const mockNavigate = vi.fn();
const mockShowSuccess = vi.fn();
const mockShowError = vi.fn();
const mockVotePhoto = vi.fn();
const mockPostMessage = vi.fn();
const mockReactMessage = vi.fn();
const mockUploadPhoto = vi.fn();

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual<typeof import('react-router-dom')>('react-router-dom');
  return { ...actual, useNavigate: () => mockNavigate };
});

vi.mock('react-i18next', () => ({
  useTranslation: () => ({ t: (key: string) => key }),
}));

vi.mock('../../contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'user_me', name: 'Renan' } }),
}));

vi.mock('../../contexts/ToastContext', () => ({
  useToast: () => ({ showSuccess: mockShowSuccess, showError: mockShowError }),
}));

vi.mock('../../hooks/useCommunityVenueIntelligence', () => ({
  readLocationIntelligence: () => ({
    communityStatus: 'COMMUNITY_DRAFT',
    communityIntelligenceScore: 40,
    communityPricing: null,
  }),
}));

vi.mock('../../hooks/useVenueSelfService', () => ({
  PHOTO_MAX_BYTES: 5 * 1024 * 1024,
  useVenueSelfService: () => ({
    photos: [
      {
        id: 'p1',
        locationId: 'loc-1',
        uploaderUid: 'user_other',
        uploaderName: 'João',
        uploaderPhotoUrl: null,
        uploaderTier: 'OLHEIRO',
        photoUrl: 'https://firebasestorage.googleapis.com/v0/b/test/o/a.jpg?alt=media',
        category: 'PITCH',
        caption: 'Gramado excelente!',
        hasCheckinEvidence: true,
        status: 'PENDING',
        confirmWeight: 1,
        rejectWeight: 0,
        confirmCount: 1,
        rejectCount: 0,
        voters: {},
        createdAt: new Date(),
      },
    ],
    posts: [
      {
        id: 'm1',
        locationId: 'loc-1',
        authorUid: 'user_other',
        authorName: 'Carlos',
        authorPhotoUrl: null,
        authorTier: 'BOLEIRO_VERIFICADO',
        type: 'VAGA_ABERTA',
        message: 'Precisando de goleiro quinta às 20h!',
        linkedGroupId: null,
        linkedGroupName: null,
        likedBy: [],
        likesCount: 0,
        flaggedBy: [],
        flagsCount: 0,
        createdAt: new Date(),
      },
    ],
    loading: false,
    error: null,
    uploadingPhoto: false,
    postingMessage: false,
    busyId: null,
    uploadCommunityPhoto: mockUploadPhoto,
    votePhoto: mockVotePhoto,
    postMessage: mockPostMessage,
    reactMessage: mockReactMessage,
  }),
}));

const theme = createTheme();
const fakeLocation = {
  id: 'loc-1',
  name: 'Arena Central',
  address: 'Rua das Flores, 100',
  city: 'Curitiba',
  state: 'PR',
  photoUrl: undefined,
} as unknown as Location;

const renderHub = () =>
  render(
    <ThemeProvider theme={theme}>
      <MemoryRouter>
        <VenueCommunitySelfServiceHub location={fakeLocation} />
      </MemoryRouter>
    </ThemeProvider>,
  );

describe('VenueCommunitySelfServiceHub', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockVotePhoto.mockResolvedValue({ status: 'APPROVED', confirmWeight: 3, rejectWeight: 0 });
    mockPostMessage.mockResolvedValue({ postId: 'm2', status: 'ACTIVE', pointsAwarded: 5 });
    mockReactMessage.mockResolvedValue({ status: 'ACTIVE', likesCount: 1, flagsCount: 0, likedByMe: true });
  });

  it('renders community photos and allows confirming', async () => {
    renderHub();
    expect(screen.getByText('Gramado excelente!')).toBeTruthy();
    expect(screen.getByText('Check-in GPS')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Confirmar' }));
    await waitFor(() => {
      expect(mockVotePhoto).toHaveBeenCalledWith('p1', 'CONFIRM');
      expect(mockShowSuccess).toHaveBeenCalled();
    });
  });

  it('switches to Resenha tab, publishes message and reacts', async () => {
    renderHub();
    fireEvent.click(screen.getByRole('tab', { name: /Resenha da Quadra/i }));
    expect(screen.getByText('Precisando de goleiro quinta às 20h!')).toBeTruthy();

    const input = screen.getByLabelText(/Deixe seu recado/i);
    fireEvent.change(input, { target: { value: 'Quadra ótima, estacionamento amplo!' } });
    fireEvent.click(screen.getByRole('button', { name: /Publicar/i }));
    await waitFor(() => {
      expect(mockPostMessage).toHaveBeenCalledWith('RESENHA', 'Quadra ótima, estacionamento amplo!');
    });

    fireEvent.click(screen.getByRole('button', { name: /Curtir/i }));
    await waitFor(() => {
      expect(mockReactMessage).toHaveBeenCalledWith('m1', 'LIKE');
    });
  });

  it('navigates to CreateGroupScreen with pre-filled location params and CreateGameScreen', () => {
    renderHub();
    fireEvent.click(screen.getByRole('tab', { name: /Convidar & Criar Grupo/i }));
    fireEvent.click(screen.getByRole('button', { name: /Criar grupo nesta quadra/i }));
    expect(mockNavigate).toHaveBeenCalledWith('/group/create?locationName=Arena+Central&city=Curitiba');

    fireEvent.click(screen.getByRole('button', { name: /Criar jogo nesta quadra/i }));
    expect(mockNavigate).toHaveBeenCalledWith('/games/create?locationId=loc-1&locationName=Arena+Central');
  });

  it('opens photo lightbox dialog', () => {
    renderHub();
    fireEvent.click(screen.getByRole('button', { name: /Ampliar foto: Gramado excelente!/i }));
    expect(screen.getByRole('button', { name: /Confirmar foto/i })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'common.close' }));
  });

  it('fills quick template chip and publishes message', async () => {
    renderHub();
    fireEvent.click(screen.getByRole('tab', { name: /Resenha da Quadra/i }));
    fireEvent.click(screen.getByRole('button', { name: /Preciso de goleiro hoje/i }));
    fireEvent.click(screen.getByRole('button', { name: /Publicar/i }));
    await waitFor(() => {
      expect(mockPostMessage).toHaveBeenCalledWith(
        'VAGA_ABERTA',
        'Preciso de goleiro hoje aqui na quadra! Alguém disponível?',
      );
    });
  });
});

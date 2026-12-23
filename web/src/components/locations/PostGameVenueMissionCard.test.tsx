import { describe, expect, it, vi, beforeEach } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { ThemeProvider, createTheme } from '@mui/material';
import { PostGameVenueMissionCard } from './PostGameVenueMissionCard';

const { mockCallable, mockShowSuccess, mockShowError } = vi.hoisted(() => ({
  mockCallable: vi.fn(),
  mockShowSuccess: vi.fn(),
  mockShowError: vi.fn(),
}));

vi.mock('../../services/cloudFunctions', () => ({
  getCallable: () => mockCallable,
}));

vi.mock('../../contexts/ToastContext', () => ({
  useToast: () => ({
    showSuccess: mockShowSuccess,
    showError: mockShowError,
  }),
}));

const theme = createTheme();

describe('PostGameVenueMissionCard', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockCallable.mockResolvedValue({
      data: {
        alreadySubmitted: false,
        missionId: 'mission_g1_u1',
        locationId: 'loc-1',
        xp_awarded: 50,
        weekly_streak: 2,
        weekly_streak_bonus: 25,
      },
    });
  });

  it('enables submission after answering lighting question and displays XP reward', async () => {
    render(
      <ThemeProvider theme={theme}>
        <PostGameVenueMissionCard gameId="g1" locationId="loc-1" locationName="Arena Central" />
      </ThemeProvider>,
    );

    const submit = screen.getByRole('button', { name: /Enviar Missão/i });
    expect((submit as HTMLButtonElement).disabled).toBe(true);

    fireEvent.click(screen.getAllByRole('button', { name: 'Sim' })[0]);
    expect((submit as HTMLButtonElement).disabled).toBe(false);

    fireEvent.click(submit);

    await waitFor(() => {
      expect(mockCallable).toHaveBeenCalledWith({
        gameId: 'g1',
        locationId: 'loc-1',
        lightingGood: true,
      });
      expect(mockShowSuccess).toHaveBeenCalled();
      expect(screen.getByText(/\+50 XP/i)).toBeTruthy();
    });
  });
});

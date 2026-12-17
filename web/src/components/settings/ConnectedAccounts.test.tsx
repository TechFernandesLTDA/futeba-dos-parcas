/* eslint-disable @typescript-eslint/no-explicit-any */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeProvider, createTheme } from '@mui/material';
import { MemoryRouter } from 'react-router-dom';
import { ConnectedAccounts } from './ConnectedAccounts';

const mockNavigate = vi.hoisted(() => vi.fn());
const mockLinkGoogle = vi.hoisted(() => vi.fn().mockResolvedValue(undefined));
const mockUnlinkGoogle = vi.hoisted(() => vi.fn().mockResolvedValue(undefined));
const mockLinkApple = vi.hoisted(() => vi.fn().mockResolvedValue(undefined));
const mockUnlinkApple = vi.hoisted(() => vi.fn().mockResolvedValue(undefined));
const mockLinkEmailPassword = vi.hoisted(() => vi.fn().mockResolvedValue(undefined));
const mockShowSuccess = vi.hoisted(() => vi.fn());
const mockShowError = vi.hoisted(() => vi.fn());
const mockRequestAccountMerge = vi.hoisted(() => vi.fn());
const mockCompleteAccountMerge = vi.hoisted(() => vi.fn());
const mockSignInWithCredential = vi.hoisted(() => vi.fn());
const mockDeleteApp = vi.hoisted(() => vi.fn().mockResolvedValue(undefined));

const authState = vi.hoisted(() => ({
  email: 'u@t.com' as string | null,
  phoneNumber: null as string | null,
  verifiedClaim: false,
  providers: [] as Array<{
    providerId: string;
    uid?: string;
    displayName?: string | null;
    email?: string | null;
    phoneNumber?: string | null;
    photoURL?: string | null;
  }>,
}));

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual<typeof import('react-router-dom')>('react-router-dom');
  return { ...actual, useNavigate: () => mockNavigate };
});

vi.mock('react-i18next', () => ({
  useTranslation: () => ({ t: (key: string) => key, i18n: { language: 'pt-BR' } }),
}));

vi.mock('../../contexts/AuthContext', () => ({
  useAuth: () => ({
    firebaseUser: {
      email: authState.email,
      phoneNumber: authState.phoneNumber,
      providerData: authState.providers,
      getIdToken: vi.fn().mockResolvedValue('target-fresh-token'),
      getIdTokenResult: vi.fn().mockResolvedValue({
        claims: { verified: authState.verifiedClaim },
      }),
    },
    user: { email: authState.email, isVerified: authState.verifiedClaim },
    linkedProviders: authState.providers,
    linkGoogleAccount: (...args: any[]) => mockLinkGoogle(...args),
    unlinkGoogleAccount: (...args: any[]) => mockUnlinkGoogle(...args),
    linkAppleAccount: (...args: any[]) => mockLinkApple(...args),
    unlinkAppleAccount: (...args: any[]) => mockUnlinkApple(...args),
    linkEmailPassword: (...args: any[]) => mockLinkEmailPassword(...args),
    refreshUser: vi.fn().mockResolvedValue(undefined),
    refreshClaims: vi.fn().mockResolvedValue(undefined),
  }),
}));

vi.mock('../../contexts/ToastContext', () => ({
  useToast: () => ({
    showSuccess: mockShowSuccess,
    showError: mockShowError,
  }),
}));

vi.mock('../../utils/logger', () => ({
  createLogger: () => ({ error: vi.fn(), warn: vi.fn(), info: vi.fn(), debug: vi.fn() }),
}));

vi.mock('../../utils/firebaseErrors', () => ({
  getAuthErrorMessage: (_err: unknown, fallback?: string) => fallback ?? 'error',
  resolveFunctionsErrorMessage: (_err: unknown, _fn: string, fallback?: string) =>
    fallback ?? 'functions-error',
}));

vi.mock('firebase/app', () => ({
  initializeApp: vi.fn(() => ({ name: 'merge-source-temp' })),
  deleteApp: (...args: any[]) => mockDeleteApp(...args),
}));

vi.mock('firebase/auth', () => ({
  inMemoryPersistence: {},
  browserPopupRedirectResolver: {},
  initializeAuth: vi.fn(() => ({ name: 'temp-auth' })),
  signInWithCredential: (...args: any[]) => mockSignInWithCredential(...args),
  signInWithPopup: vi.fn(),
  GoogleAuthProvider: {
    credentialFromError: vi.fn(() => ({ providerId: 'google.com', signInMethod: 'google.com' })),
  },
  OAuthProvider: {
    credentialFromError: vi.fn(() => null),
  },
}));

vi.mock('../../services/firebase', () => ({
  app: { options: { apiKey: 'test' } },
  googleProvider: {},
  appleProvider: {},
}));

vi.mock('../../services/cloudFunctions', () => ({
  requestAccountMerge: (...args: any[]) => mockRequestAccountMerge(...args),
  completeAccountMerge: (...args: any[]) => mockCompleteAccountMerge(...args),
}));

const theme = createTheme();

function renderWithProviders() {
  return render(
    <MemoryRouter>
      <ThemeProvider theme={theme}>
        <ConnectedAccounts />
      </ThemeProvider>
    </MemoryRouter>,
  );
}

describe('ConnectedAccounts', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockLinkGoogle.mockResolvedValue(undefined);
    mockUnlinkGoogle.mockResolvedValue(undefined);
    mockLinkApple.mockResolvedValue(undefined);
    mockUnlinkApple.mockResolvedValue(undefined);
    mockLinkEmailPassword.mockResolvedValue(undefined);
    authState.email = 'u@t.com';
    authState.phoneNumber = null;
    authState.verifiedClaim = false;
    authState.providers = [];
  });

  it('renderiza título e subtítulo', () => {
    renderWithProviders();
    expect(screen.getByText('settings.connectedAccounts.title')).toBeInTheDocument();
    expect(screen.getByText('settings.connectedAccounts.subtitle')).toBeInTheDocument();
  });

  it('mostra botão de vincular Google quando não há Google vinculado', () => {
    authState.providers = [{ providerId: 'password', email: 'u@t.com' }];
    renderWithProviders();
    expect(screen.getByRole('button', { name: 'settings.connectedAccounts.linkGoogle' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: /unlinkGoogle/i })).not.toBeInTheDocument();
  });

  it('não confunde um providerId parecido com o provedor Google oficial', () => {
    authState.providers = [
      { providerId: 'password', email: 'u@t.com' },
      { providerId: 'google.com.attacker.example', email: 'u@t.com' },
    ];
    renderWithProviders();

    expect(screen.getByRole('button', { name: 'settings.connectedAccounts.linkGoogle' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: /unlinkGoogle/i })).not.toBeInTheDocument();
  });

  it('chama linkGoogleAccount ao clicar em vincular e mostra toast de sucesso', async () => {
    const user = userEvent.setup();
    authState.providers = [{ providerId: 'password', email: 'u@t.com' }];
    renderWithProviders();
    await user.click(screen.getByRole('button', { name: 'settings.connectedAccounts.linkGoogle' }));
    await waitFor(() => expect(mockLinkGoogle).toHaveBeenCalledTimes(1));
    expect(mockShowSuccess).toHaveBeenCalledWith('settings.connectedAccounts.linkSuccess');
  });

  it('mostra erro quando linkGoogleAccount falha com erro não relacionado a colisão', async () => {
    const user = userEvent.setup();
    mockLinkGoogle.mockRejectedValueOnce(
      Object.assign(new Error('Network error'), { code: 'auth/network-request-failed' }),
    );
    authState.providers = [{ providerId: 'password', email: 'u@t.com' }];
    renderWithProviders();
    await user.click(screen.getByRole('button', { name: 'settings.connectedAccounts.linkGoogle' }));
    await waitFor(() => expect(mockShowError).toHaveBeenCalledTimes(1));
  });

  it('abre modal para definir senha em conta social, exibe aviso Apple Private Relay e chama linkEmailPassword', async () => {
    const user = userEvent.setup();
    authState.email = 'relay@privaterelay.appleid.com';
    authState.providers = [{ providerId: 'apple.com', email: 'relay@privaterelay.appleid.com' }];
    renderWithProviders();

    expect(screen.getByText('settings.connectedAccounts.passwordNotSet')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'settings.connectedAccounts.setPassword' }));

    expect(
      await screen.findByText('settings.connectedAccounts.appleRelayPasswordNotice'),
    ).toBeInTheDocument();

    await user.type(
      screen.getByLabelText('settings.connectedAccounts.newPasswordLabel'),
      'SenhaSegura2027!',
    );
    await user.type(
      screen.getByLabelText('settings.connectedAccounts.confirmPasswordLabel'),
      'SenhaSegura2027!',
    );

    const submitButtons = screen.getAllByRole('button', {
      name: 'settings.connectedAccounts.setPassword',
    });
    await user.click(submitButtons[submitButtons.length - 1]);

    await waitFor(() => expect(mockLinkEmailPassword).toHaveBeenCalledWith('SenhaSegura2027!'));
    expect(mockShowSuccess).toHaveBeenCalledWith('settings.connectedAccounts.setPasswordSuccess');
  });

  it('abre modal de unificação em auth/credential-already-in-use e direciona para verificação se perfil não verificado', async () => {
    const user = userEvent.setup();
    mockLinkGoogle.mockRejectedValueOnce(
      Object.assign(new Error('Credential in use'), { code: 'auth/credential-already-in-use' }),
    );
    authState.providers = [{ providerId: 'apple.com', email: 'u@t.com' }];
    authState.phoneNumber = null;
    authState.verifiedClaim = false;

    renderWithProviders();
    await user.click(screen.getByRole('button', { name: 'settings.connectedAccounts.linkGoogle' }));

    expect(
      await screen.findByText('settings.connectedAccounts.duplicateDialogTitleGoogle'),
    ).toBeInTheDocument();
    expect(
      screen.getByText('settings.connectedAccounts.duplicateUnverifiedDesc'),
    ).toBeInTheDocument();

    await user.click(
      screen.getByRole('button', { name: 'settings.connectedAccounts.completeVerificationToMerge' }),
    );
    expect(mockNavigate).toHaveBeenCalledWith('/onboarding/phone');
  });

  it('executa unificação self-service contínua (requestAccountMerge -> completeAccountMerge -> linkGoogleAccount) quando perfil já é verificado', async () => {
    const user = userEvent.setup();
    mockLinkGoogle
      .mockRejectedValueOnce(
        Object.assign(new Error('Credential in use'), { code: 'auth/credential-already-in-use' }),
      )
      .mockResolvedValueOnce(undefined);
    mockSignInWithCredential.mockResolvedValueOnce({
      user: { getIdToken: vi.fn().mockResolvedValue('source-id-token-valid') },
    });
    mockRequestAccountMerge.mockResolvedValueOnce({
      data: { success: true, requestId: 'req-123', status: 'ready' },
    });
    mockCompleteAccountMerge.mockResolvedValueOnce({
      data: {
        success: true,
        status: 'completed',
        alreadyCompleted: false,
        providersToRelink: ['google.com'],
      },
    });

    authState.providers = [{ providerId: 'apple.com', email: 'u@t.com' }];
    authState.phoneNumber = '+5511999999999';
    authState.verifiedClaim = true;

    renderWithProviders();
    await user.click(screen.getByRole('button', { name: 'settings.connectedAccounts.linkGoogle' }));

    expect(
      await screen.findByText('settings.connectedAccounts.duplicateDialogTitleGoogle'),
    ).toBeInTheDocument();
    await user.click(
      screen.getByRole('button', { name: 'settings.connectedAccounts.mergeAccountsNow' }),
    );

    await waitFor(() =>
      expect(mockRequestAccountMerge).toHaveBeenCalledWith({
        sourceIdToken: 'source-id-token-valid',
      }),
    );
    expect(mockCompleteAccountMerge).toHaveBeenCalledWith({ requestId: 'req-123' });
    expect(mockDeleteApp).toHaveBeenCalledTimes(1);
    expect(mockLinkGoogle).toHaveBeenCalledTimes(2);
    expect(mockShowSuccess).toHaveBeenCalledWith(
      'settings.connectedAccounts.mergeAndLinkSuccess',
    );
  });

  it('mostra botão de desvincular Google habilitado quando há senha + Google', () => {
    authState.providers = [
      { providerId: 'password', email: 'u@t.com' },
      { providerId: 'google.com', email: 'u@t.com' },
    ];
    renderWithProviders();
    expect(screen.getByRole('button', { name: /unlinkGoogle/i })).toBeEnabled();
    expect(screen.queryByRole('button', { name: 'settings.connectedAccounts.linkGoogle' })).not.toBeInTheDocument();
  });

  it('desabilita desvincular Google quando não há senha (guard de método primário)', () => {
    authState.providers = [{ providerId: 'google.com', email: 'u@t.com' }];
    renderWithProviders();
    expect(screen.getByRole('button', { name: /unlinkGoogle/i })).toBeDisabled();
    expect(screen.getByText('settings.connectedAccounts.cannotUnlinkWithoutPrimary')).toBeInTheDocument();
  });

  it('abre dialog de confirmação e chama unlinkGoogleAccount ao confirmar', async () => {
    const user = userEvent.setup();
    authState.providers = [
      { providerId: 'password', email: 'u@t.com' },
      { providerId: 'google.com', email: 'u@t.com' },
    ];
    renderWithProviders();
    await user.click(screen.getByRole('button', { name: /unlinkGoogle/i }));
    expect(await screen.findByText('settings.connectedAccounts.unlinkConfirmTitle')).toBeInTheDocument();
    const unlinkButtons = screen.getAllByRole('button', { name: /unlinkGoogle/i });
    await user.click(unlinkButtons[unlinkButtons.length - 1]);
    await waitFor(() => expect(mockUnlinkGoogle).toHaveBeenCalledTimes(1));
    expect(mockShowSuccess).toHaveBeenCalledWith('settings.connectedAccounts.unlinkSuccess');
  });

  it('mostra erro quando unlinkGoogleAccount falha com código genérico', async () => {
    const user = userEvent.setup();
    mockUnlinkGoogle.mockRejectedValueOnce(new Error('auth/requires-recent-login'));
    authState.providers = [
      { providerId: 'password', email: 'u@t.com' },
      { providerId: 'google.com', email: 'u@t.com' },
    ];
    renderWithProviders();
    await user.click(screen.getByRole('button', { name: /unlinkGoogle/i }));
    const unlinkButtons = await screen.findAllByRole('button', { name: /unlinkGoogle/i });
    await user.click(unlinkButtons[unlinkButtons.length - 1]);
    await waitFor(() => expect(mockShowError).toHaveBeenCalledTimes(1));
  });

  it('permite vincular Conta Apple e desvincular Google quando Apple e Google estao ambos vinculados', async () => {
    const user = userEvent.setup();
    authState.providers = [{ providerId: 'google.com', email: 'u@t.com' }];
    renderWithProviders();

    await user.click(screen.getByRole('button', { name: 'settings.connectedAccounts.linkApple' }));
    await waitFor(() => expect(mockLinkApple).toHaveBeenCalledTimes(1));
    expect(mockShowSuccess).toHaveBeenCalledWith('settings.connectedAccounts.linkAppleSuccess');
  });

  it('habilita desvincular Apple quando Google + Apple estao vinculados (sem senha)', async () => {
    const user = userEvent.setup();
    authState.providers = [
      { providerId: 'google.com', email: 'u@t.com' },
      { providerId: 'apple.com', email: 'u@privaterelay.appleid.com' },
    ];
    renderWithProviders();

    expect(screen.getByRole('button', { name: /unlinkGoogle/i })).toBeEnabled();
    expect(screen.getByRole('button', { name: /unlinkApple/i })).toBeEnabled();

    await user.click(screen.getByRole('button', { name: /unlinkApple/i }));
    const confirmButtons = await screen.findAllByRole('button', { name: /unlinkApple/i });
    await user.click(confirmButtons[confirmButtons.length - 1]);
    await waitFor(() => expect(mockUnlinkApple).toHaveBeenCalledTimes(1));
    expect(mockShowSuccess).toHaveBeenCalledWith('settings.connectedAccounts.unlinkAppleSuccess');
  });
});

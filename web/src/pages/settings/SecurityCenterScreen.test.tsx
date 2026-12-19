import { describe, expect, it, vi, beforeEach } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderWithProviders } from '../../test/renderWithProviders';

const mockGetSecurityCenterState = vi.hoisted(() => vi.fn());
const mockEnrollTotpMfa = vi.hoisted(() => vi.fn());
const mockConfirmTotpMfa = vi.hoisted(() => vi.fn());
const mockDisableTotpMfa = vi.hoisted(() => vi.fn());
const mockRegenerateRecoveryCodes = vi.hoisted(() => vi.fn());
const mockRevokeUserPasskey = vi.hoisted(() => vi.fn());
const mockRevokeAllOtherSessions = vi.hoisted(() => vi.fn());
const mockVerifyMlDsa65SignatureLocal = vi.hoisted(() => vi.fn());
const mockShowSuccess = vi.hoisted(() => vi.fn());
const mockShowError = vi.hoisted(() => vi.fn());

const mockUser = vi.hoisted(() => ({ id: 'uid-1', name: 'Renan', email: 'renan@test.com' }));

vi.mock('../../services/firebase', () => ({
  app: {},
  auth: { currentUser: { uid: 'uid-1' } },
  db: {},
}));

vi.mock('../../contexts/AuthContext', () => ({
  useAuth: () => ({ user: mockUser, loading: false }),
}));

vi.mock('../../contexts/ToastContext', () => ({
  ToastProvider: ({ children }: { children: React.ReactNode }) => children,
  useToast: () => ({
    showSuccess: mockShowSuccess,
    showError: mockShowError,
  }),
}));

vi.mock('../../hooks/useDocumentTitle', () => ({
  useDocumentTitle: vi.fn(),
}));

vi.mock('../../hooks/useNavigateBack', () => ({
  useNavigateBack: () => vi.fn(),
}));

vi.mock('../../services/cloudFunctions', () => ({
  getSecurityCenterState: mockGetSecurityCenterState,
  enrollTotpMfa: mockEnrollTotpMfa,
  confirmTotpMfa: mockConfirmTotpMfa,
  disableTotpMfa: mockDisableTotpMfa,
  regenerateRecoveryCodes: mockRegenerateRecoveryCodes,
  revokeUserPasskey: mockRevokeUserPasskey,
  revokeAllOtherSessions: mockRevokeAllOtherSessions,
}));

vi.mock('../../services/passkeyService', () => ({
  isPasskeySupported: () => true,
  registerPasskeyOnWeb: vi.fn(),
}));

vi.mock('../../utils/pqcClient', () => ({
  verifyMlDsa65SignatureLocal: mockVerifyMlDsa65SignatureLocal,
}));

vi.mock('qrcode', () => ({
  toDataURL: vi.fn().mockResolvedValue('data:image/png;base64,fakeqr'),
}));

import { SecurityCenterScreen } from './SecurityCenterScreen';

const baseState = {
  securityScore: 65,
  breakdown: {
    passkey: true,
    mfaEnabled: false,
    multipleProviders: true,
    emailVerified: true,
    cpfVerified: false,
    pqcActive: true,
  },
  passkeys: [
    {
      credentialId: 'pk-1',
      deviceName: 'MacBook Pro',
      platform: 'web' as const,
      backedUp: true,
      createdAt: '2026-12-19T10:00:00.000Z',
      lastUsedAt: '2026-12-19T12:00:00.000Z',
    },
  ],
  mfaEnabled: false,
  recoveryCodesRemaining: 0,
  activeSessions: [
    {
      sessionId: 'sess-1',
      platform: 'web' as const,
      deviceLabel: 'Chrome macOS',
      authMethod: 'passkey',
      lastSeenAt: '2026-12-19T12:00:00.000Z',
      revoked: false,
    },
  ],
  recentEvents: [
    {
      id: 'evt-1',
      eventType: 'PASSKEY_REGISTERED',
      occurredAt: '2026-12-19T12:00:00.000Z',
      canonicalPayload: '{"event":"PASSKEY_REGISTERED"}',
      signature: {
        alg: 'HYBRID-ED25519-ML-DSA-65',
        standard: 'NIST-FIPS-204' as const,
        keyId: 'futeba-pqc-v1',
        payloadHashSha256: 'abc',
        ed25519Sig: 'ed-sig',
        mlDsa65Sig: 'ml-sig',
        signedAt: '2026-12-19T12:00:00.000Z',
      },
    },
  ],
  pqcPosture: {
    enabled: true,
    kemAlgorithm: 'X25519-ML-KEM-768-AES-256-GCM',
    sigAlgorithm: 'HYBRID-ED25519-ML-DSA-65',
    standards: ['NIST-FIPS-203', 'NIST-FIPS-204'],
    publicKeys: {
      keyId: 'futeba-pqc-v1',
      kemAlgorithm: 'X25519-ML-KEM-768-AES-256-GCM',
      sigAlgorithm: 'HYBRID-ED25519-ML-DSA-65',
      standards: ['NIST-FIPS-203', 'NIST-FIPS-204'],
      x25519PublicKey: 'x-pub',
      mlKem768PublicKey: 'kem-pub',
      ed25519PublicKey: 'ed-pub',
      mlDsa65PublicKey: 'dsa-pub',
    },
  },
};

describe('SecurityCenterScreen', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockGetSecurityCenterState.mockResolvedValue({ data: baseState });
  });

  it('exibe score de segurança, selo pós-quântico, passkey e sessões', async () => {
    renderWithProviders(<SecurityCenterScreen />);

    await waitFor(() => {
      expect(screen.getByLabelText('65 / 100')).toBeInTheDocument();
    });
    expect(screen.getByText('NIST FIPS 203 (ML-KEM-768)')).toBeInTheDocument();
    expect(screen.getByText('NIST FIPS 204 (ML-DSA-65)')).toBeInTheDocument();
    expect(screen.getByText('X25519/Ed25519')).toBeInTheDocument();
    expect(screen.getByText('MacBook Pro')).toBeInTheDocument();
    expect(screen.getByText('Chrome macOS')).toBeInTheDocument();
  });

  it('verifica assinatura ML-DSA-65 localmente no navegador', async () => {
    mockVerifyMlDsa65SignatureLocal.mockResolvedValue(true);
    const user = userEvent.setup();
    renderWithProviders(<SecurityCenterScreen />);

    const verifyBtn = await screen.findByRole('button', { name: /verificar ml-dsa-65 localmente/i });
    await user.click(verifyBtn);

    await waitFor(() => {
      expect(mockVerifyMlDsa65SignatureLocal).toHaveBeenCalledWith(
        '{"event":"PASSKEY_REGISTERED"}',
        'ml-sig',
        'dsa-pub',
      );
    });
    expect(await screen.findByText(/válida \(ml-dsa-65\)/i)).toBeInTheDocument();
  });

  it('inicia configuração 2FA TOTP, exibe QR e mostra códigos de recuperação após confirmação', async () => {
    mockEnrollTotpMfa.mockResolvedValue({
      data: {
        otpauthUri: 'otpauth://totp/Futeba:renan@test.com?secret=JBSWY3DPEHPK3PXP',
        manualSecret: 'JBSWY3DPEHPK3PXP',
        issuer: 'Futeba dos Parças',
      },
    });
    mockConfirmTotpMfa.mockResolvedValue({
      data: {
        enabled: true,
        recoveryCodes: ['AAAA-1111', 'BBBB-2222'],
        enabledAt: '2026-12-19T12:05:00.000Z',
      },
    });

    const user = userEvent.setup();
    renderWithProviders(<SecurityCenterScreen />);

    await user.click(await screen.findByRole('button', { name: /ativar 2fa/i }));

    expect(await screen.findByAltText('QR Code 2FA TOTP')).toBeInTheDocument();
    expect(screen.getByDisplayValue('JBSWY3DPEHPK3PXP')).toBeInTheDocument();

    await user.type(screen.getByLabelText(/código de 6 dígitos/i), '123456');
    await user.click(screen.getByRole('button', { name: /confirmar 2fa/i }));

    expect(await screen.findByText('AAAA-1111')).toBeInTheDocument();
    expect(screen.getByText('BBBB-2222')).toBeInTheDocument();
  });
});

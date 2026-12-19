import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const mockGenerateRegOptions = vi.hoisted(() => vi.fn());
const mockVerifyReg = vi.hoisted(() => vi.fn());
const mockGenerateAuthOptions = vi.hoisted(() => vi.fn());
const mockVerifyAuth = vi.hoisted(() => vi.fn());
const mockSignInWithCustomToken = vi.hoisted(() => vi.fn());

vi.mock('./cloudFunctions', () => ({
  generatePasskeyRegistrationOptions: mockGenerateRegOptions,
  verifyPasskeyRegistration: mockVerifyReg,
  generatePasskeyAuthOptions: mockGenerateAuthOptions,
  verifyPasskeyAuthentication: mockVerifyAuth,
}));

vi.mock('firebase/auth', () => ({
  signInWithCustomToken: mockSignInWithCustomToken,
}));

vi.mock('./firebase', () => ({
  auth: { name: 'mock-auth' },
}));

import {
  authenticateWithPasskeyOnWeb,
  base64UrlToBuffer,
  bufferToBase64Url,
  isPasskeySupported,
  registerPasskeyOnWeb,
} from './passkeyService';

describe('passkeyService', () => {
  const originalPublicKeyCredential = window.PublicKeyCredential;
  const originalCredentials = navigator.credentials;

  beforeEach(() => {
    vi.clearAllMocks();
  });

  afterEach(() => {
    Object.defineProperty(window, 'PublicKeyCredential', {
      configurable: true,
      writable: true,
      value: originalPublicKeyCredential,
    });
    Object.defineProperty(navigator, 'credentials', {
      configurable: true,
      writable: true,
      value: originalCredentials,
    });
  });

  it('converte ArrayBuffer/Uint8Array para base64url e vice-versa', () => {
    const original = new Uint8Array([10, 20, 30, 200, 250, 255]);
    const encoded = bufferToBase64Url(original);
    expect(encoded).not.toMatch(/[+/=]/);
    const decoded = new Uint8Array(base64UrlToBuffer(encoded));
    expect(Array.from(decoded)).toEqual(Array.from(original));
  });

  it('detecta suporte a passkeys corretamente', () => {
    Object.defineProperty(window, 'PublicKeyCredential', {
      configurable: true,
      writable: true,
      value: undefined,
    });
    expect(isPasskeySupported()).toBe(false);

    Object.defineProperty(window, 'PublicKeyCredential', {
      configurable: true,
      writable: true,
      value: function MockPublicKeyCredential() {},
    });
    Object.defineProperty(navigator, 'credentials', {
      configurable: true,
      writable: true,
      value: { create: vi.fn(), get: vi.fn() },
    });
    expect(isPasskeySupported()).toBe(true);
  });

  it('registra passkey no Web e envia payload WebAuthn JSON serializado', async () => {
    const createMock = vi.fn().mockResolvedValue({
      id: 'cred-id-12345',
      rawId: new Uint8Array([1, 2, 3, 4]).buffer,
      type: 'public-key',
      authenticatorAttachment: 'platform',
      response: {
        clientDataJSON: new Uint8Array([5, 6, 7]).buffer,
        attestationObject: new Uint8Array([8, 9, 10]).buffer,
        getTransports: () => ['internal'],
      },
      getClientExtensionResults: () => ({}),
    });

    Object.defineProperty(window, 'PublicKeyCredential', {
      configurable: true,
      writable: true,
      value: function MockPublicKeyCredential() {},
    });
    Object.defineProperty(navigator, 'credentials', {
      configurable: true,
      writable: true,
      value: { create: createMock, get: vi.fn() },
    });

    mockGenerateRegOptions.mockResolvedValue({
      data: {
        challengeId: 'challenge-reg-1',
        options: {
          rp: { name: 'Futeba dos Parças', id: 'futebadosparcas.com.br' },
          user: { id: 'dXNlci0x', name: 'a@b.com', displayName: 'Alice' },
          challenge: 'Y2hhbGxlbmdlLTE',
          pubKeyCredParams: [{ alg: -7, type: 'public-key' }],
        },
      },
    });
    mockVerifyReg.mockResolvedValue({
      data: {
        verified: true,
        credentialId: 'cred-id-12345',
        deviceName: 'MacBook',
        platform: 'web',
        backedUp: true,
        createdAt: '2026-12-19T12:00:00.000Z',
      },
    });

    const result = await registerPasskeyOnWeb('MacBook');
    expect(result.verified).toBe(true);
    expect(createMock).toHaveBeenCalledTimes(1);
    expect(mockVerifyReg).toHaveBeenCalledWith({
      challengeId: 'challenge-reg-1',
      deviceName: 'MacBook',
      platform: 'web',
      response: {
        id: 'cred-id-12345',
        rawId: bufferToBase64Url(new Uint8Array([1, 2, 3, 4])),
        type: 'public-key',
        authenticatorAttachment: 'platform',
        response: {
          clientDataJSON: bufferToBase64Url(new Uint8Array([5, 6, 7])),
          attestationObject: bufferToBase64Url(new Uint8Array([8, 9, 10])),
          transports: ['internal'],
        },
        clientExtensionResults: {},
      },
    });
  });

  it('autentica com passkey e chama signInWithCustomToken', async () => {
    const getMock = vi.fn().mockResolvedValue({
      id: 'cred-id-12345',
      rawId: new Uint8Array([1, 2, 3, 4]).buffer,
      type: 'public-key',
      response: {
        clientDataJSON: new Uint8Array([11, 12]).buffer,
        authenticatorData: new Uint8Array([13, 14]).buffer,
        signature: new Uint8Array([15, 16]).buffer,
        userHandle: new Uint8Array([17, 18]).buffer,
      },
      getClientExtensionResults: () => ({}),
    });

    Object.defineProperty(window, 'PublicKeyCredential', {
      configurable: true,
      writable: true,
      value: function MockPublicKeyCredential() {},
    });
    Object.defineProperty(navigator, 'credentials', {
      configurable: true,
      writable: true,
      value: { create: vi.fn(), get: getMock },
    });

    mockGenerateAuthOptions.mockResolvedValue({
      data: {
        challengeId: 'challenge-auth-1',
        options: {
          challenge: 'Y2hhbGxlbmdlLTI',
          rpId: 'futebadosparcas.com.br',
        },
      },
    });
    mockVerifyAuth.mockResolvedValue({
      data: {
        verified: true,
        uid: 'uid-42',
        customToken: 'custom-jwt-token',
        sessionId: 'sess-1',
      },
    });
    mockSignInWithCustomToken.mockResolvedValue({});

    const result = await authenticateWithPasskeyOnWeb('player@futeba.com');
    expect(result.uid).toBe('uid-42');
    expect(mockGenerateAuthOptions).toHaveBeenCalledWith({ email: 'player@futeba.com' });
    expect(mockVerifyAuth).toHaveBeenCalledWith({
      challengeId: 'challenge-auth-1',
      platform: 'web',
      response: {
        id: 'cred-id-12345',
        rawId: bufferToBase64Url(new Uint8Array([1, 2, 3, 4])),
        type: 'public-key',
        response: {
          clientDataJSON: bufferToBase64Url(new Uint8Array([11, 12])),
          authenticatorData: bufferToBase64Url(new Uint8Array([13, 14])),
          signature: bufferToBase64Url(new Uint8Array([15, 16])),
          userHandle: bufferToBase64Url(new Uint8Array([17, 18])),
        },
        clientExtensionResults: {},
      },
    });
    expect(mockSignInWithCustomToken).toHaveBeenCalledWith(
      { name: 'mock-auth' },
      'custom-jwt-token',
    );
  });
});

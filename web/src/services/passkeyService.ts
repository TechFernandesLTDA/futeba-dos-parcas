/**
 * Serviço WebAuthn / Passkeys (FIDO2) para navegadores.
 *
 * Usa imports dinâmicos para `cloudFunctions` e `firebase/auth` dentro dos
 * fluxos assíncronos para evitar vazamento de chunks frios para o boot estático.
 */

export interface PasskeyRegistrationResult {
  verified: boolean;
  credentialId: string;
  deviceName: string;
  platform: 'web' | 'android' | 'ios';
  backedUp: boolean;
  createdAt: string;
}

export interface PasskeyAuthenticationResult {
  verified: boolean;
  uid: string;
  customToken: string;
  sessionId: string;
}

interface WebAuthnDescriptorJson {
  id: string;
  type: PublicKeyCredentialType;
  transports?: AuthenticatorTransport[];
}

interface WebAuthnRegistrationOptionsJson {
  rp: PublicKeyCredentialRpEntity;
  user: {
    id: string;
    name: string;
    displayName: string;
  };
  challenge: string;
  pubKeyCredParams: PublicKeyCredentialParameters[];
  timeout?: number;
  excludeCredentials?: WebAuthnDescriptorJson[];
  authenticatorSelection?: AuthenticatorSelectionCriteria;
  attestation?: AttestationConveyancePreference;
  extensions?: AuthenticationExtensionsClientInputs;
}

interface WebAuthnAuthOptionsJson {
  challenge: string;
  timeout?: number;
  rpId?: string;
  allowCredentials?: WebAuthnDescriptorJson[];
  userVerification?: UserVerificationRequirement;
  extensions?: AuthenticationExtensionsClientInputs;
}

/**
 * Converte ArrayBuffer ou Uint8Array para string base64url sem padding.
 */
export function bufferToBase64Url(buffer: ArrayBuffer | Uint8Array): string {
  const bytes = buffer instanceof Uint8Array ? buffer : new Uint8Array(buffer);
  let binary = '';
  for (let i = 0; i < bytes.byteLength; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/**
 * Converte string base64url (com ou sem padding) para ArrayBuffer.
 */
export function base64UrlToBuffer(base64url: string): ArrayBuffer {
  const normalized = base64url.trim().replace(/-/g, '+').replace(/_/g, '/');
  const padLength = (4 - (normalized.length % 4)) % 4;
  const padded = normalized + '='.repeat(padLength);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes.buffer;
}

/**
 * Indica se o navegador atual suporta Passkeys (WebAuthn).
 */
export function isPasskeySupported(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.PublicKeyCredential !== 'undefined' &&
    typeof navigator !== 'undefined' &&
    typeof navigator.credentials?.create === 'function' &&
    typeof navigator.credentials?.get === 'function'
  );
}

function toCredentialCreationOptions(
  json: WebAuthnRegistrationOptionsJson,
): PublicKeyCredentialCreationOptions {
  return {
    rp: json.rp,
    user: {
      id: base64UrlToBuffer(json.user.id),
      name: json.user.name,
      displayName: json.user.displayName,
    },
    challenge: base64UrlToBuffer(json.challenge),
    pubKeyCredParams: json.pubKeyCredParams,
    timeout: json.timeout,
    excludeCredentials: json.excludeCredentials?.map((cred) => ({
      id: base64UrlToBuffer(cred.id),
      type: cred.type ?? 'public-key',
      transports: cred.transports,
    })),
    authenticatorSelection: json.authenticatorSelection,
    attestation: json.attestation,
    extensions: json.extensions,
  };
}

function toCredentialRequestOptions(
  json: WebAuthnAuthOptionsJson,
): PublicKeyCredentialRequestOptions {
  return {
    challenge: base64UrlToBuffer(json.challenge),
    timeout: json.timeout,
    rpId: json.rpId,
    allowCredentials: json.allowCredentials?.map((cred) => ({
      id: base64UrlToBuffer(cred.id),
      type: cred.type ?? 'public-key',
      transports: cred.transports,
    })),
    userVerification: json.userVerification,
    extensions: json.extensions,
  };
}

function serializeRegistrationCredential(
  credential: PublicKeyCredential,
): Record<string, unknown> {
  const response = credential.response as AuthenticatorAttestationResponse;
  const transports =
    typeof response.getTransports === 'function' ? response.getTransports() : undefined;

  return {
    id: credential.id,
    rawId: bufferToBase64Url(credential.rawId),
    type: credential.type,
    response: {
      clientDataJSON: bufferToBase64Url(response.clientDataJSON),
      attestationObject: bufferToBase64Url(response.attestationObject),
      ...(transports && transports.length > 0 ? { transports } : {}),
    },
    ...(credential.authenticatorAttachment
      ? { authenticatorAttachment: credential.authenticatorAttachment }
      : {}),
    clientExtensionResults:
      typeof credential.getClientExtensionResults === 'function'
        ? credential.getClientExtensionResults()
        : {},
  };
}

function serializeAuthenticationCredential(
  credential: PublicKeyCredential,
): Record<string, unknown> {
  const response = credential.response as AuthenticatorAssertionResponse;
  const userHandle = response.userHandle ? bufferToBase64Url(response.userHandle) : undefined;

  return {
    id: credential.id,
    rawId: bufferToBase64Url(credential.rawId),
    type: credential.type,
    response: {
      clientDataJSON: bufferToBase64Url(response.clientDataJSON),
      authenticatorData: bufferToBase64Url(response.authenticatorData),
      signature: bufferToBase64Url(response.signature),
      ...(userHandle ? { userHandle } : {}),
    },
    ...(credential.authenticatorAttachment
      ? { authenticatorAttachment: credential.authenticatorAttachment }
      : {}),
    clientExtensionResults:
      typeof credential.getClientExtensionResults === 'function'
        ? credential.getClientExtensionResults()
        : {},
  };
}

/**
 * Registra uma nova passkey no navegador e persiste no backend.
 */
export async function registerPasskeyOnWeb(
  deviceName: string,
): Promise<PasskeyRegistrationResult> {
  if (!isPasskeySupported()) {
    throw new Error('Este navegador não oferece suporte a Passkeys (WebAuthn).');
  }

  const { generatePasskeyRegistrationOptions, verifyPasskeyRegistration } = await import(
    './cloudFunctions'
  );

  const optionsRes = await generatePasskeyRegistrationOptions();
  const { challengeId, options } = optionsRes.data;
  const publicKey = toCredentialCreationOptions(
    options as unknown as WebAuthnRegistrationOptionsJson,
  );

  const credential = (await navigator.credentials.create({
    publicKey,
  })) as PublicKeyCredential | null;

  if (!credential) {
    throw new Error('Cadastro de passkey cancelado pelo usuário.');
  }

  const verifyRes = await verifyPasskeyRegistration({
    challengeId,
    response: serializeRegistrationCredential(credential),
    deviceName: deviceName.trim() || 'Navegador Web',
    platform: 'web',
  });

  return verifyRes.data;
}

/**
 * Autentica o usuário usando uma passkey existente e inicia sessão via Firebase Custom Token.
 */
export async function authenticateWithPasskeyOnWeb(
  email?: string,
): Promise<PasskeyAuthenticationResult> {
  if (!isPasskeySupported()) {
    throw new Error('Este navegador não oferece suporte a Passkeys (WebAuthn).');
  }

  const [{ generatePasskeyAuthOptions, verifyPasskeyAuthentication }, firebaseAuth, firebaseSvc] =
    await Promise.all([
      import('./cloudFunctions'),
      import('firebase/auth'),
      import('./firebase'),
    ]);

  const trimmedEmail = email?.trim();
  const optionsRes = await generatePasskeyAuthOptions(
    trimmedEmail ? { email: trimmedEmail } : undefined,
  );
  const { challengeId, options } = optionsRes.data;
  const publicKey = toCredentialRequestOptions(options as unknown as WebAuthnAuthOptionsJson);

  const credential = (await navigator.credentials.get({
    publicKey,
  })) as PublicKeyCredential | null;

  if (!credential) {
    throw new Error('Autenticação com passkey cancelada pelo usuário.');
  }

  const verifyRes = await verifyPasskeyAuthentication({
    challengeId,
    response: serializeAuthenticationCredential(credential),
    platform: 'web',
  });

  await firebaseAuth.signInWithCustomToken(firebaseSvc.auth, verifyRes.data.customToken);
  return verifyRes.data;
}

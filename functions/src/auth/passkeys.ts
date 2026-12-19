/**
 * PASSKEYS / FIDO2 WEBAUTHN (Web, Android Credential Manager, iOS ASAuthorization)
 *
 * Implementa autenticação resistente a phishing ligada a hardware/cofre de chaves
 * usando `@simplewebauthn/server` v14 com:
 * - Lookup O(1) via índice privado `passkey_index/{credentialId}`
 * - Consumo atômico de challenge em transação (`webauthn_challenges/{id}`, TTL 5 min)
 * - Validação de origem incluindo Web + Android APK key hashes (assetlinks.json)
 * - Proteção contra clonagem via contador de assinatura
 * - Emissão de Firebase Custom Token preservando claims existentes
 * - Auditoria assinada com Ed25519 + ML-DSA-65 (NIST FIPS 204)
 */

import * as admin from "firebase-admin";
import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {HttpsError} from "firebase-functions/v2/https";
import {
  generateAuthenticationOptions,
  generateRegistrationOptions,
  verifyAuthenticationResponse,
  verifyRegistrationResponse,
  type AuthenticationResponseJSON,
  type AuthenticatorTransport,
  type RegistrationResponseJSON,
} from "@simplewebauthn/server";
import {randomUUID} from "node:crypto";
import {db} from "../_db";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {ERROR_MSGS} from "../error-messages";
import {isRecord, requireSafeDocId} from "../validation/guards";
import {recordSignedSecurityEvent} from "../security/audit-events";

export const PASSKEY_RP_ID = "futebadosparcas.com.br";
export const PASSKEY_RP_NAME = "Futeba dos Parças";
const CHALLENGE_TTL_MS = 5 * 60 * 1000;
const MAX_PASSKEYS_PER_USER = 10;

// Fingerprints SHA-256 oficiais de web/public/.well-known/assetlinks.json
const ANDROID_SHA256_FINGERPRINTS = [
  "E2:ED:3C:08:DB:48:B6:8E:FC:30:AD:AD:6A:32:71:11:09:88:3B:6A:10:D7:6A:8F:17:AE:6F:3E:43:37:4A:07",
  "ED:4E:50:D6:FC:5F:E5:53:EC:9E:72:26:DB:60:F7:74:5F:71:53:0A:E4:4E:80:3D:43:34:67:FE:F2:61:01:5A",
];

/**
 * Converte fingerprint SHA-256 hex com dois-pontos para formato de origem Android WebAuthn.
 * @param {string} fingerprint Fingerprint hex separado por ":".
 * @return {string} Origem `android:apk-key-hash:<base64url>`.
 */
export function fingerprintToAndroidOrigin(fingerprint: string): string {
  const bytes = Buffer.from(fingerprint.replace(/:/g, ""), "hex");
  return `android:apk-key-hash:${bytes.toString("base64url")}`;
}

/**
 * Retorna origens aceitas para WebAuthn (Web prod, Android APK hashes, emulador/dev).
 * @return {string[]} Lista de origens autorizadas.
 */
export function getExpectedWebAuthnOrigins(): string[] {
  const base = [
    "https://futebadosparcas.com.br",
    "https://www.futebadosparcas.com.br",
    "https://futebadosparcas.web.app",
    ...ANDROID_SHA256_FINGERPRINTS.map(fingerprintToAndroidOrigin),
  ];
  if (
    process.env.FUNCTIONS_EMULATOR === "true" ||
    process.env.NODE_ENV === "test"
  ) {
    base.push(
      "http://localhost:5173",
      "http://127.0.0.1:5173",
      "http://localhost:4173",
      "http://127.0.0.1:4173"
    );
  }
  return base;
}

/**
 * Sanitiza um ID de credencial WebAuthn para uso seguro como ID de documento Firestore.
 * @param {unknown} raw ID bruto.
 * @return {string} ID base64url seguro.
 */
function requireSafeCredentialId(raw: unknown): string {
  if (typeof raw !== "string") {
    throw new HttpsError("invalid-argument", "ID de passkey inválido.");
  }
  const trimmed = raw.trim();
  if (!/^[A-Za-z0-9_-]{8,512}$/.test(trimmed)) {
    throw new HttpsError("invalid-argument", "Formato de passkey inválido.");
  }
  return trimmed;
}

/**
 * Sanitiza rótulo de dispositivo informado pelo cliente.
 * @param {unknown} raw Rótulo bruto.
 * @return {string} Rótulo seguro.
 */
function sanitizeDeviceName(raw: unknown): string {
  if (typeof raw !== "string") return "Dispositivo Passkey";
  const cleaned = raw.trim().slice(0, 64);
  return cleaned.length > 0 ? cleaned : "Dispositivo Passkey";
}

/**
 * Normaliza plataforma informada pelo cliente.
 * @param {unknown} raw Valor bruto.
 * @return {"web" | "android" | "ios"} Plataforma validada.
 */
function normalizePlatform(raw: unknown): "web" | "android" | "ios" {
  if (raw === "android" || raw === "ios" || raw === "web") {
    return raw;
  }
  return "web";
}

const VALID_TRANSPORTS = new Set<AuthenticatorTransport>([
  "ble",
  "hybrid",
  "internal",
  "nfc",
  "usb",
]);

/**
 * Filtra transports válidos segundo especificação WebAuthn.
 * @param {unknown} raw Lista bruta.
 * @return {AuthenticatorTransport[]} Lista sanitizada.
 */
function sanitizeTransports(raw: unknown): AuthenticatorTransport[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter(
    (t): t is AuthenticatorTransport =>
      typeof t === "string" && VALID_TRANSPORTS.has(t as AuthenticatorTransport)
  );
}

/**
 * Consome um challenge WebAuthn atomicamente impedindo replay e expiração.
 * @param {string} challengeId ID do challenge.
 * @param {"registration" | "authentication"} expectedPurpose Propósito esperado.
 * @param {string} [expectedUid] UID esperado para registro.
 * @return {Promise<string>} Challenge base64url original.
 */
async function consumeChallengeAtomic(
  challengeId: string,
  expectedPurpose: "registration" | "authentication",
  expectedUid?: string
): Promise<string> {
  const safeId = requireSafeDocId(challengeId, "challengeId");
  const challengeRef = db().collection("webauthn_challenges").doc(safeId);

  return db().runTransaction(async (tx) => {
    const snap = await tx.get(challengeRef);
    if (!snap.exists) {
      throw new HttpsError(
        "failed-precondition",
        "Desafio de autenticação não encontrado ou já utilizado."
      );
    }
    const data = snap.data() ?? {};
    tx.delete(challengeRef);

    if (data.purpose !== expectedPurpose) {
      throw new HttpsError("invalid-argument", "Propósito do desafio inválido.");
    }
    if (expectedUid && data.uid !== expectedUid) {
      throw new HttpsError("permission-denied", "Desafio pertence a outra conta.");
    }
    const expiresAtMs =
      data.expiresAt instanceof Timestamp ?
        data.expiresAt.toMillis() :
        Number(data.expiresAtMs ?? 0);
    if (!Number.isFinite(expiresAtMs) || Date.now() > expiresAtMs) {
      throw new HttpsError(
        "deadline-exceeded",
        "Desafio de passkey expirado. Tente novamente."
      );
    }
    if (typeof data.challenge !== "string" || !data.challenge) {
      throw new HttpsError("internal", "Desafio armazenado inválido.");
    }
    return data.challenge;
  });
}

// ==========================================
// 1. REGISTRO DE PASSKEY
// ==========================================

export const generatePasskeyRegistrationOptions = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    rateLimit: {
      maxRequests: 10,
      windowMs: 60 * 1000,
      keyPrefix: "passkey_reg_opts",
    },
    enableAuditLog: false,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }

    const passkeysSnap = await db()
      .collection("users_private")
      .doc(uid)
      .collection("passkeys")
      .get();

    if (passkeysSnap.size >= MAX_PASSKEYS_PER_USER) {
      throw new HttpsError(
        "resource-exhausted",
        `Limite de ${MAX_PASSKEYS_PER_USER} passkeys por conta atingido.`
      );
    }

    const userRecord = await admin.auth().getUser(uid);
    const userName = userRecord.email || userRecord.displayName || uid;
    const userDisplayName = userRecord.displayName || userRecord.email || "Jogador";

    const excludeCredentials = passkeysSnap.docs.map((doc) => {
      const data = doc.data();
      return {
        id: String(data.credentialId || doc.id),
        transports: sanitizeTransports(data.transports),
      };
    });

    const options = await generateRegistrationOptions({
      rpName: PASSKEY_RP_NAME,
      rpID: PASSKEY_RP_ID,
      userID: new Uint8Array(Buffer.from(uid, "utf8")),
      userName,
      userDisplayName,
      attestationType: "none",
      excludeCredentials,
      authenticatorSelection: {
        residentKey: "required",
        userVerification: "preferred",
      },
      timeout: 60000,
    });

    const challengeId = randomUUID();
    const expiresAtMs = Date.now() + CHALLENGE_TTL_MS;
    await db()
      .collection("webauthn_challenges")
      .doc(challengeId)
      .set({
        challenge: options.challenge,
        purpose: "registration",
        uid,
        expiresAt: Timestamp.fromMillis(expiresAtMs),
        expiresAtMs,
        created_at: FieldValue.serverTimestamp(),
      });

    return {challengeId, options};
  }
);

export const verifyPasskeyRegistration = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 10,
      windowMs: 60 * 1000,
      keyPrefix: "passkey_reg_verify",
    },
    enableAuditLog: true,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const challengeId = request.data.challengeId;
    const response = request.data.response as RegistrationResponseJSON | undefined;
    if (typeof challengeId !== "string" || !response || !isRecord(response)) {
      throw new HttpsError(
        "invalid-argument",
        "challengeId e response são obrigatórios."
      );
    }

    const expectedChallenge = await consumeChallengeAtomic(
      challengeId,
      "registration",
      uid
    );

    let verification;
    try {
      verification = await verifyRegistrationResponse({
        response,
        expectedChallenge,
        expectedOrigin: getExpectedWebAuthnOrigins(),
        expectedRPID: PASSKEY_RP_ID,
        requireUserVerification: false,
      });
    } catch (err) {
      throw new HttpsError(
        "invalid-argument",
        `Falha ao validar passkey: ${err instanceof Error ? err.message : "erro desconhecido"}`
      );
    }

    if (!verification.verified || !verification.registrationInfo) {
      throw new HttpsError("failed-precondition", "Passkey não verificada.");
    }

    const {
      credential,
      credentialDeviceType,
      credentialBackedUp,
      aaguid,
    } = verification.registrationInfo;

    const credentialId = requireSafeCredentialId(credential.id);
    const deviceName = sanitizeDeviceName(request.data.deviceName);
    const platform = normalizePlatform(request.data.platform);
    const transports = sanitizeTransports(credential.transports);
    const nowIso = new Date().toISOString();

    const passkeyRef = db()
      .collection("users_private")
      .doc(uid)
      .collection("passkeys")
      .doc(credentialId);
    const indexRef = db().collection("passkey_index").doc(credentialId);
    const privateRef = db().collection("users_private").doc(uid);

    await db().runTransaction(async (tx) => {
      const existingIndex = await tx.get(indexRef);
      if (existingIndex.exists) {
        throw new HttpsError(
          "already-exists",
          "Esta passkey já está cadastrada em uma conta."
        );
      }

      tx.set(passkeyRef, {
        credentialId,
        publicKey: Buffer.from(credential.publicKey).toString("base64url"),
        counter: credential.counter,
        transports,
        deviceName,
        platform,
        deviceType: credentialDeviceType,
        backedUp: credentialBackedUp,
        aaguid: aaguid || "",
        createdAt: nowIso,
        lastUsedAt: nowIso,
        created_at: FieldValue.serverTimestamp(),
      });
      tx.set(indexRef, {
        uid,
        platform,
        createdAt: nowIso,
        created_at: FieldValue.serverTimestamp(),
      });
      tx.set(
        privateRef,
        {
          has_passkey: true,
          updated_at: FieldValue.serverTimestamp(),
        },
        {merge: true}
      );
    });

    await recordSignedSecurityEvent(db(), uid, "PASSKEY_REGISTERED", {
      credentialId: credentialId.slice(0, 16),
      deviceName,
      platform,
      backedUp: credentialBackedUp,
    });

    return {
      verified: true,
      credentialId,
      deviceName,
      platform,
      backedUp: credentialBackedUp,
      createdAt: nowIso,
    };
  }
);

// ==========================================
// 2. AUTENTICAÇÃO COM PASSKEY
// ==========================================

export const generatePasskeyAuthOptions = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: false,
    rateLimit: {
      maxRequests: 20,
      windowMs: 60 * 1000,
      keyPrefix: "passkey_auth_opts",
    },
    enableAuditLog: false,
  },
  async (request) => {
    const emailRaw = isRecord(request.data) ? request.data.email : undefined;
    let allowCredentials: Array<{
      id: string;
      transports?: AuthenticatorTransport[];
    }> | undefined;

    if (typeof emailRaw === "string" && emailRaw.trim().length > 0) {
      try {
        const userRecord = await admin.auth().getUserByEmail(emailRaw.trim());
        const snap = await db()
          .collection("users_private")
          .doc(userRecord.uid)
          .collection("passkeys")
          .get();
        allowCredentials = snap.docs.map((doc) => {
          const data = doc.data();
          return {
            id: String(data.credentialId || doc.id),
            transports: sanitizeTransports(data.transports),
          };
        });
      } catch {
        // Não revela se o e-mail existe (anti-enumeração): mantém discoverable vazio.
        allowCredentials = [];
      }
    }

    const options = await generateAuthenticationOptions({
      rpID: PASSKEY_RP_ID,
      userVerification: "preferred",
      allowCredentials,
      timeout: 60000,
    });

    const challengeId = randomUUID();
    const expiresAtMs = Date.now() + CHALLENGE_TTL_MS;
    await db()
      .collection("webauthn_challenges")
      .doc(challengeId)
      .set({
        challenge: options.challenge,
        purpose: "authentication",
        expiresAt: Timestamp.fromMillis(expiresAtMs),
        expiresAtMs,
        created_at: FieldValue.serverTimestamp(),
      });

    return {challengeId, options};
  }
);

export const verifyPasskeyAuthentication = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: false,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 15,
      windowMs: 60 * 1000,
      keyPrefix: "passkey_auth_verify",
    },
    enableAuditLog: true,
  },
  async (request) => {
    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }

    const challengeId = request.data.challengeId;
    const response = request.data.response as AuthenticationResponseJSON | undefined;
    if (typeof challengeId !== "string" || !response || !isRecord(response)) {
      throw new HttpsError(
        "invalid-argument",
        "challengeId e response são obrigatórios."
      );
    }

    const credentialId = requireSafeCredentialId(response.id);
    const expectedChallenge = await consumeChallengeAtomic(
      challengeId,
      "authentication"
    );

    const indexSnap = await db().collection("passkey_index").doc(credentialId).get();
    if (!indexSnap.exists) {
      throw new HttpsError("not-found", "Passkey não encontrada.");
    }
    const uid = String(indexSnap.data()?.uid || "");
    if (!uid) {
      throw new HttpsError("internal", "Índice de passkey inválido.");
    }

    const passkeyRef = db()
      .collection("users_private")
      .doc(uid)
      .collection("passkeys")
      .doc(credentialId);
    const passkeySnap = await passkeyRef.get();
    if (!passkeySnap.exists) {
      throw new HttpsError("not-found", "Credencial passkey não encontrada.");
    }
    const stored = passkeySnap.data() ?? {};

    let verification;
    try {
      verification = await verifyAuthenticationResponse({
        response,
        expectedChallenge,
        expectedOrigin: getExpectedWebAuthnOrigins(),
        expectedRPID: PASSKEY_RP_ID,
        credential: {
          id: credentialId,
          publicKey: new Uint8Array(Buffer.from(String(stored.publicKey || ""), "base64url")),
          counter: Number(stored.counter ?? 0),
          transports: sanitizeTransports(stored.transports),
        },
        requireUserVerification: false,
      });
    } catch (err) {
      throw new HttpsError(
        "unauthenticated",
        `Falha ao autenticar com passkey: ${err instanceof Error ? err.message : "erro"}`
      );
    }

    if (!verification.verified) {
      throw new HttpsError("unauthenticated", "Assinatura de passkey inválida.");
    }

    const nowIso = new Date().toISOString();
    await passkeyRef.update({
      counter: verification.authenticationInfo.newCounter,
      backedUp: verification.authenticationInfo.credentialBackedUp,
      lastUsedAt: nowIso,
      updated_at: FieldValue.serverTimestamp(),
    });

    // Preserva claims existentes no Custom Token emitido após prova FIDO2.
    const userRecord = await admin.auth().getUser(uid);
    const existingClaims = {...(userRecord.customClaims ?? {}), auth_method: "passkey"};
    const customToken = await admin.auth().createCustomToken(uid, existingClaims);

    const platform = normalizePlatform(request.data.platform);
    const sessionId = randomUUID();
    await db()
      .collection("users_private")
      .doc(uid)
      .collection("sessions")
      .doc(sessionId)
      .set({
        sessionId,
        platform,
        deviceLabel: sanitizeDeviceName(stored.deviceName),
        authMethod: "passkey",
        lastSeenAt: nowIso,
        revoked: false,
        created_at: FieldValue.serverTimestamp(),
      });

    await recordSignedSecurityEvent(db(), uid, "PASSKEY_LOGIN", {
      credentialId: credentialId.slice(0, 16),
      platform,
      userVerified: verification.authenticationInfo.userVerified,
    });

    return {
      verified: true,
      uid,
      customToken,
      sessionId,
    };
  }
);

// ==========================================
// 3. LISTAGEM & REVOGAÇÃO
// ==========================================

export const listUserPasskeys = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    rateLimit: {
      maxRequests: 30,
      windowMs: 60 * 1000,
      keyPrefix: "passkey_list",
    },
    enableAuditLog: false,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }

    const snap = await db()
      .collection("users_private")
      .doc(uid)
      .collection("passkeys")
      .get();

    const passkeys = snap.docs.map((doc) => {
      const data = doc.data();
      return {
        credentialId: String(data.credentialId || doc.id),
        deviceName: String(data.deviceName || "Dispositivo Passkey"),
        platform: normalizePlatform(data.platform),
        backedUp: Boolean(data.backedUp),
        createdAt: String(data.createdAt || ""),
        lastUsedAt: String(data.lastUsedAt || ""),
      };
    });

    return {passkeys};
  }
);

export const revokeUserPasskey = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 15,
      windowMs: 60 * 1000,
      keyPrefix: "passkey_revoke",
    },
    enableAuditLog: true,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const credentialId = requireSafeCredentialId(
      isRecord(request.data) ? request.data.credentialId : undefined
    );

    const passkeysCol = db().collection("users_private").doc(uid).collection("passkeys");
    const passkeyRef = passkeysCol.doc(credentialId);
    const indexRef = db().collection("passkey_index").doc(credentialId);
    const privateRef = db().collection("users_private").doc(uid);

    await db().runTransaction(async (tx) => {
      const snap = await tx.get(passkeyRef);
      if (!snap.exists) {
        throw new HttpsError("not-found", "Passkey não encontrada.");
      }
      const remaining = await tx.get(passkeysCol.limit(2));
      tx.delete(passkeyRef);
      tx.delete(indexRef);
      const willHaveMore = remaining.docs.some((d) => d.id !== credentialId);
      tx.set(
        privateRef,
        {
          has_passkey: willHaveMore,
          updated_at: FieldValue.serverTimestamp(),
        },
        {merge: true}
      );
    });

    await recordSignedSecurityEvent(db(), uid, "PASSKEY_REVOKED", {
      credentialId: credentialId.slice(0, 16),
    });

    return {revoked: true, credentialId};
  }
);

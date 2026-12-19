/**
 * 2FA TOTP (RFC 6238) + CÓDIGOS DE RECUPERAÇÃO COM ENVELOPE PÓS-QUÂNTICO
 *
 * - Segredo TOTP (20 bytes CSPRNG) armazenado exclusivamente em
 *   `users_private/{uid}/security/mfa`, cifrado com envelope híbrido
 *   `X25519 + ML-KEM-768 + AES-256-GCM` (NIST FIPS 203).
 * - Janela de tolerância [-1, 0, +1] passos de 30s com bloqueio de replay
 *   do último `timeStep` aceito.
 * - 8 códigos de recuperação de uso único (`XXXX-XXXX`), salvos como hashes
 *   `scrypt` individuais com salt aleatório.
 * - Auditoria assinada com Ed25519 + ML-DSA-65 (NIST FIPS 204).
 */

import * as admin from "firebase-admin";
import {FieldValue} from "firebase-admin/firestore";
import {HttpsError} from "firebase-functions/v2/https";
import {
  createHmac,
  randomBytes,
  randomInt,
  scryptSync,
  timingSafeEqual,
} from "node:crypto";
import {db} from "../_db";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {ERROR_MSGS} from "../error-messages";
import {isRecord} from "../validation/guards";
import {
  openPqcEnvelope,
  sealPqcEnvelope,
  type PqcEnvelope,
} from "../security/pqc-crypto";
import {recordSignedSecurityEvent} from "../security/audit-events";

const BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
const TOTP_STEP_SECONDS = 30;
const TOTP_DIGITS = 6;
const RECOVERY_CODES_COUNT = 8;
const STEP_UP_DURATION_MS = 10 * 60 * 1000;
const ISSUER_NAME = "Futeba dos Parças";

interface RecoveryCodeEntry {
  salt: string;
  hash: string;
  used: boolean;
}

/**
 * Codifica bytes em Base32 sem padding (RFC 4648).
 * @param {Buffer} buffer Bytes de entrada.
 * @return {string} String Base32.
 */
export function base32Encode(buffer: Buffer): string {
  let bits = 0;
  let value = 0;
  let output = "";
  for (const byte of buffer) {
    value = (value << 8) | byte;
    bits += 8;
    while (bits >= 5) {
      output += BASE32_ALPHABET[(value >>> (bits - 5)) & 31];
      bits -= 5;
    }
  }
  if (bits > 0) {
    output += BASE32_ALPHABET[(value << (5 - bits)) & 31];
  }
  return output;
}

/**
 * Decodifica string Base32 (RFC 4648) para Buffer.
 * @param {string} input String Base32.
 * @return {Buffer} Bytes decodificados.
 */
export function base32Decode(input: string): Buffer {
  const cleaned = input.toUpperCase().replace(/[^A-Z2-7]/g, "");
  let bits = 0;
  let value = 0;
  const out: number[] = [];
  for (const char of cleaned) {
    const idx = BASE32_ALPHABET.indexOf(char);
    if (idx === -1) continue;
    value = (value << 5) | idx;
    bits += 5;
    if (bits >= 8) {
      out.push((value >>> (bits - 8)) & 0xff);
      bits -= 8;
    }
  }
  return Buffer.from(out);
}

/**
 * Calcula código HOTP/TOTP de 6 dígitos para um determinado contador de tempo.
 * @param {string} secretBase32 Segredo em Base32.
 * @param {number} counter Step de 30s (`floor(epochSeconds / 30)`).
 * @return {string} Código numérico com zero-padding.
 */
export function computeTotpAtStep(secretBase32: string, counter: number): string {
  const key = base32Decode(secretBase32);
  const msg = Buffer.alloc(8);
  msg.writeBigUInt64BE(BigInt(Math.floor(counter)));
  const digest = createHmac("sha1", key).update(msg).digest();
  const offset = digest[digest.length - 1] & 0x0f;
  const codeInt =
    ((digest[offset] & 0x7f) << 24) |
    ((digest[offset + 1] & 0xff) << 16) |
    ((digest[offset + 2] & 0xff) << 8) |
    (digest[offset + 3] & 0xff);
  return String(codeInt % 10 ** TOTP_DIGITS).padStart(TOTP_DIGITS, "0");
}

/**
 * Valida código TOTP com janela [-1, 0, +1] e comparação em tempo constante.
 * @param {string} secretBase32 Segredo Base32.
 * @param {string} rawCode Código de 6 dígitos.
 * @param {number} [nowMs] Timestamp atual.
 * @param {number} [lastUsedStep] Último step aceito (anti-replay).
 * @return {{valid: boolean; matchedStep: number | null}} Resultado.
 */
export function verifyTotpCode(
  secretBase32: string,
  rawCode: string,
  nowMs: number = Date.now(),
  lastUsedStep?: number
): {valid: boolean; matchedStep: number | null} {
  const code = rawCode.replace(/\s+/g, "");
  if (!/^\d{6}$/.test(code)) {
    return {valid: false, matchedStep: null};
  }
  const currentStep = Math.floor(nowMs / 1000 / TOTP_STEP_SECONDS);
  const codeBuf = Buffer.from(code, "utf8");

  for (const delta of [-1, 0, 1]) {
    const step = currentStep + delta;
    if (lastUsedStep !== undefined && step <= lastUsedStep) {
      continue;
    }
    const candidate = computeTotpAtStep(secretBase32, step);
    const candidateBuf = Buffer.from(candidate, "utf8");
    if (timingSafeEqual(codeBuf, candidateBuf)) {
      return {valid: true, matchedStep: step};
    }
  }
  return {valid: false, matchedStep: null};
}

/**
 * Gera hash scrypt para código de recuperação.
 * @param {string} code Código normalizado.
 * @param {string} saltHex Salt em hex.
 * @return {string} Hash hex.
 */
function hashRecoveryCode(code: string, saltHex: string): string {
  const normalized = code.toUpperCase().replace(/[^A-Z0-9]/g, "");
  return scryptSync(normalized, Buffer.from(saltHex, "hex"), 32).toString("hex");
}

/**
 * Gera 8 códigos de recuperação `XXXX-XXXX` e suas entradas de hash.
 * @return {{codes: string[]; entries: RecoveryCodeEntry[]}} Par claro/hash.
 */
function generateRecoveryCodesBatch(): {
  codes: string[];
  entries: RecoveryCodeEntry[];
} {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const codes: string[] = [];
  const entries: RecoveryCodeEntry[] = [];

  for (let i = 0; i < RECOVERY_CODES_COUNT; i++) {
    let chars = "";
    for (let j = 0; j < 8; j++) {
      chars += alphabet[randomInt(0, alphabet.length)];
    }
    const formatted = `${chars.slice(0, 4)}-${chars.slice(4, 8)}`;
    const salt = randomBytes(16).toString("hex");
    codes.push(formatted);
    entries.push({
      salt,
      hash: hashRecoveryCode(formatted, salt),
      used: false,
    });
  }
  return {codes, entries};
}

/**
 * Tenta consumir um código de recuperação de uso único.
 * @param {RecoveryCodeEntry[]} entries Lista atual.
 * @param {string} rawCode Código informado.
 * @return {{matched: boolean; updatedEntries: RecoveryCodeEntry[]}} Resultado.
 */
function tryConsumeRecoveryCode(
  entries: RecoveryCodeEntry[],
  rawCode: string
): {matched: boolean; updatedEntries: RecoveryCodeEntry[]} {
  const normalized = rawCode.toUpperCase().replace(/[^A-Z0-9]/g, "");
  if (normalized.length !== 8) {
    return {matched: false, updatedEntries: entries};
  }
  let matched = false;
  const updatedEntries = entries.map((entry) => {
    if (matched || entry.used) return entry;
    const expected = Buffer.from(entry.hash, "hex");
    const candidate = Buffer.from(hashRecoveryCode(normalized, entry.salt), "hex");
    if (expected.length === candidate.length && timingSafeEqual(expected, candidate)) {
      matched = true;
      return {...entry, used: true};
    }
    return entry;
  });
  return {matched, updatedEntries};
}

function mfaAad(uid: string): string {
  return `futeba-totp-mfa:${uid}`;
}

function mfaDocRef(uid: string) {
  return db().collection("users_private").doc(uid).collection("security").doc("mfa");
}

// ==========================================
// 1. INICIAR CONFIGURAÇÃO (ENROLL)
// ==========================================

export const enrollTotpMfa = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 5,
      windowMs: 60 * 1000,
      keyPrefix: "totp_enroll",
    },
    enableAuditLog: false,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }

    const userRecord = await admin.auth().getUser(uid);
    const label = userRecord.email || userRecord.displayName || uid;
    const secretBase32 = base32Encode(randomBytes(20));
    const envelope = sealPqcEnvelope(secretBase32, mfaAad(uid));

    await mfaDocRef(uid).set(
      {
        status: "pending",
        secretEnvelope: envelope,
        updated_at: FieldValue.serverTimestamp(),
      },
      {merge: true}
    );

    const otpauthUri =
      `otpauth://totp/${encodeURIComponent(ISSUER_NAME)}:${encodeURIComponent(label)}` +
      `?secret=${secretBase32}&issuer=${encodeURIComponent(ISSUER_NAME)}&digits=6&period=30`;

    return {
      otpauthUri,
      manualSecret: secretBase32,
      issuer: ISSUER_NAME,
    };
  }
);

// ==========================================
// 2. CONFIRMAR ATIVAÇÃO + RECOVERY CODES
// ==========================================

export const confirmTotpMfa = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 10,
      windowMs: 60 * 1000,
      keyPrefix: "totp_confirm",
    },
    enableAuditLog: true,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const code = isRecord(request.data) ? String(request.data.code || "") : "";
    const snap = await mfaDocRef(uid).get();
    if (!snap.exists || !snap.data()?.secretEnvelope) {
      throw new HttpsError(
        "failed-precondition",
        "Inicie a configuração do 2FA antes de confirmar."
      );
    }

    const data = snap.data() ?? {};
    const secret = openPqcEnvelope(data.secretEnvelope as PqcEnvelope, mfaAad(uid));
    const check = verifyTotpCode(secret, code);
    if (!check.valid || check.matchedStep === null) {
      throw new HttpsError("invalid-argument", "Código de 6 dígitos inválido.");
    }

    const {codes, entries} = generateRecoveryCodesBatch();
    const nowIso = new Date().toISOString();

    await mfaDocRef(uid).set(
      {
        status: "enabled",
        enabledAt: nowIso,
        lastUsedStep: check.matchedStep,
        recoveryCodes: entries,
        updated_at: FieldValue.serverTimestamp(),
      },
      {merge: true}
    );
    await db()
      .collection("users_private")
      .doc(uid)
      .set(
        {mfa_enabled: true, updated_at: FieldValue.serverTimestamp()},
        {merge: true}
      );

    await recordSignedSecurityEvent(db(), uid, "MFA_ENABLED", {
      recoveryCodesIssued: codes.length,
      envelopeAlg: "X25519-ML-KEM-768-AES-256-GCM",
    });

    return {
      enabled: true,
      recoveryCodes: codes,
      enabledAt: nowIso,
    };
  }
);

// ==========================================
// 3. STEP-UP MFA (TOTP OU RECOVERY CODE)
// ==========================================

export const verifyTotpStepUp = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 10,
      windowMs: 60 * 1000,
      keyPrefix: "totp_verify",
    },
    enableAuditLog: true,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const rawCode = isRecord(request.data) ? String(request.data.code || "") : "";
    if (!rawCode.trim()) {
      throw new HttpsError("invalid-argument", "Código obrigatório.");
    }

    const docRef = mfaDocRef(uid);
    const result = await db().runTransaction(async (tx) => {
      const snap = await tx.get(docRef);
      if (!snap.exists || snap.data()?.status !== "enabled") {
        throw new HttpsError("failed-precondition", "2FA não está ativado nesta conta.");
      }
      const data = snap.data() ?? {};
      const secret = openPqcEnvelope(data.secretEnvelope as PqcEnvelope, mfaAad(uid));
      const totp = verifyTotpCode(
        secret,
        rawCode,
        Date.now(),
        typeof data.lastUsedStep === "number" ? data.lastUsedStep : undefined
      );

      let method: "totp" | "recovery_code" = "totp";
      const update: Record<string, unknown> = {
        updated_at: FieldValue.serverTimestamp(),
      };

      if (totp.valid && totp.matchedStep !== null) {
        update.lastUsedStep = totp.matchedStep;
      } else {
        const entries = Array.isArray(data.recoveryCodes) ?
          (data.recoveryCodes as RecoveryCodeEntry[]) :
          [];
        const rec = tryConsumeRecoveryCode(entries, rawCode);
        if (!rec.matched) {
          throw new HttpsError(
            "unauthenticated",
            "Código 2FA ou código de recuperação inválido."
          );
        }
        method = "recovery_code";
        update.recoveryCodes = rec.updatedEntries;
      }

      const validUntil = new Date(Date.now() + STEP_UP_DURATION_MS).toISOString();
      update.stepUpValidUntil = validUntil;
      tx.update(docRef, update);
      return {method, validUntil};
    });

    await recordSignedSecurityEvent(db(), uid, "MFA_STEP_UP_VERIFIED", {
      method: result.method,
    });

    return {
      verified: true,
      method: result.method,
      stepUpValidUntil: result.validUntil,
    };
  }
);

// ==========================================
// 4. DESATIVAR 2FA & REGENERAR RECOVERY CODES
// ==========================================

export const disableTotpMfa = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 5,
      windowMs: 60 * 1000,
      keyPrefix: "totp_disable",
    },
    enableAuditLog: true,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const rawCode = isRecord(request.data) ? String(request.data.code || "") : "";
    const snap = await mfaDocRef(uid).get();
    if (!snap.exists || snap.data()?.status !== "enabled") {
      throw new HttpsError("failed-precondition", "2FA já está desativado.");
    }
    const data = snap.data() ?? {};
    const secret = openPqcEnvelope(data.secretEnvelope as PqcEnvelope, mfaAad(uid));
    const totp = verifyTotpCode(secret, rawCode);
    const entries = Array.isArray(data.recoveryCodes) ?
      (data.recoveryCodes as RecoveryCodeEntry[]) :
      [];
    const rec = totp.valid ? {matched: true} : tryConsumeRecoveryCode(entries, rawCode);
    if (!rec.matched) {
      throw new HttpsError(
        "unauthenticated",
        "Informe um código TOTP ou de recuperação válido para desativar o 2FA."
      );
    }

    await mfaDocRef(uid).delete();
    await db()
      .collection("users_private")
      .doc(uid)
      .set(
        {mfa_enabled: false, updated_at: FieldValue.serverTimestamp()},
        {merge: true}
      );

    await recordSignedSecurityEvent(db(), uid, "MFA_DISABLED", {});
    return {enabled: false};
  }
);

export const regenerateRecoveryCodes = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 5,
      windowMs: 60 * 1000,
      keyPrefix: "totp_regen_codes",
    },
    enableAuditLog: true,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const rawCode = isRecord(request.data) ? String(request.data.code || "") : "";
    const snap = await mfaDocRef(uid).get();
    if (!snap.exists || snap.data()?.status !== "enabled") {
      throw new HttpsError("failed-precondition", "2FA não está ativado.");
    }
    const data = snap.data() ?? {};
    const secret = openPqcEnvelope(data.secretEnvelope as PqcEnvelope, mfaAad(uid));
    const totp = verifyTotpCode(secret, rawCode);
    if (!totp.valid) {
      throw new HttpsError("unauthenticated", "Código TOTP inválido.");
    }

    const {codes, entries} = generateRecoveryCodesBatch();
    await mfaDocRef(uid).update({
      recoveryCodes: entries,
      updated_at: FieldValue.serverTimestamp(),
    });

    await recordSignedSecurityEvent(db(), uid, "RECOVERY_CODES_REGENERATED", {
      recoveryCodesIssued: codes.length,
    });
    return {recoveryCodes: codes};
  }
);

/**
 * SESSÕES ATIVAS, CENTRAL DE SEGURANÇA & VERIFICAÇÃO PÓS-QUÂNTICA
 *
 * - Registra e lista sessões ativas do usuário (`users_private/{uid}/sessions`)
 * - Revoga tokens de atualização em todos os outros dispositivos (`revokeRefreshTokens`)
 * - Calcula Score de Segurança (0–100) com breakdown transparente
 * - Expõe bundle público de chaves NIST FIPS 203/204 (`ML-KEM-768` / `ML-DSA-65`)
 * - Revalida recibos de auditoria assinados com `Ed25519 + ML-DSA-65`
 */

import * as admin from "firebase-admin";
import {FieldValue} from "firebase-admin/firestore";
import {HttpsError} from "firebase-functions/v2/https";
import {randomUUID} from "node:crypto";
import {db} from "../_db";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {ERROR_MSGS} from "../error-messages";
import {isRecord, requireSafeDocId} from "../validation/guards";
import {
  getPublicPqcKeyBundle,
  PQC_KEM_ALGORITHM,
  PQC_SIG_ALGORITHM,
  PQC_STANDARDS,
  verifyHybridPqc,
  type HybridPqcSignature,
} from "../security/pqc-crypto";
import {recordSignedSecurityEvent} from "../security/audit-events";

const MAX_ACTIVE_SESSIONS = 20;

export interface SecurityScoreBreakdown {
  passkey: boolean;
  mfaEnabled: boolean;
  multipleProviders: boolean;
  emailVerified: boolean;
  cpfVerified: boolean;
  pqcActive: boolean;
}

/**
 * Calcula score de segurança (0–100) baseado nos controles ativos da conta.
 * @param {SecurityScoreBreakdown} b Flags dos controles.
 * @return {number} Score entre 0 e 100.
 */
export function calculateSecurityScore(b: SecurityScoreBreakdown): number {
  let score = 0;
  if (b.pqcActive) score += 20;
  if (b.emailVerified) score += 10;
  if (b.multipleProviders) score += 10;
  if (b.cpfVerified) score += 10;
  if (b.passkey) score += 25;
  if (b.mfaEnabled) score += 25;
  return Math.min(100, score);
}

/**
 * Normaliza plataforma de sessão.
 * @param {unknown} raw Valor bruto.
 * @return {"web" | "android" | "ios"} Plataforma validada.
 */
function normalizePlatform(raw: unknown): "web" | "android" | "ios" {
  if (raw === "android" || raw === "ios" || raw === "web") {
    return raw;
  }
  return "web";
}

// ==========================================
// 1. REGISTRAR SESSÃO ATUAL
// ==========================================

export const registerCurrentSession = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    rateLimit: {
      maxRequests: 30,
      windowMs: 60 * 1000,
      keyPrefix: "session_register",
    },
    enableAuditLog: false,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }

    const data = isRecord(request.data) ? request.data : {};
    const rawSessionId = typeof data.sessionId === "string" ? data.sessionId.trim() : "";
    const sessionId = /^[A-Za-z0-9_-]{8,128}$/.test(rawSessionId) ?
      rawSessionId :
      randomUUID();
    const platform = normalizePlatform(data.platform);
    const deviceLabel = typeof data.deviceLabel === "string" && data.deviceLabel.trim() ?
      data.deviceLabel.trim().slice(0, 64) :
      `${platform.toUpperCase()} App`;
    const authMethod = typeof data.authMethod === "string" && data.authMethod.trim() ?
      data.authMethod.trim().slice(0, 32) :
      "firebase";
    const userAgent = typeof data.userAgent === "string" ?
      data.userAgent.trim().slice(0, 160) :
      "";
    const nowIso = new Date().toISOString();

    const sessionsCol = db().collection("users_private").doc(uid).collection("sessions");
    await sessionsCol.doc(sessionId).set(
      {
        sessionId,
        platform,
        deviceLabel,
        authMethod,
        userAgent,
        lastSeenAt: nowIso,
        revoked: false,
        updated_at: FieldValue.serverTimestamp(),
      },
      {merge: true}
    );

    // Mantém apenas as 20 sessões mais recentes para conter crescimento.
    const existing = await sessionsCol.orderBy("lastSeenAt", "desc").get();
    if (existing.size > MAX_ACTIVE_SESSIONS) {
      const batch = db().batch();
      for (const staleDoc of existing.docs.slice(MAX_ACTIVE_SESSIONS)) {
        batch.delete(staleDoc.ref);
      }
      await batch.commit();
    }

    return {sessionId, platform, lastSeenAt: nowIso};
  }
);

// ==========================================
// 2. ENCERRAR TODAS AS OUTRAS SESSÕES
// ==========================================

export const revokeAllOtherSessions = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 5,
      windowMs: 60 * 1000,
      keyPrefix: "session_revoke_all",
    },
    enableAuditLog: true,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }

    const currentSessionId =
      isRecord(request.data) && typeof request.data.keepSessionId === "string" ?
        request.data.keepSessionId.trim() :
        "";

    await admin.auth().revokeRefreshTokens(uid);

    const sessionsSnap = await db()
      .collection("users_private")
      .doc(uid)
      .collection("sessions")
      .where("revoked", "==", false)
      .get();

    const batch = db().batch();
    let revokedCount = 0;
    const nowIso = new Date().toISOString();
    for (const doc of sessionsSnap.docs) {
      if (currentSessionId && doc.id === currentSessionId) continue;
      batch.update(doc.ref, {
        revoked: true,
        revokedAt: nowIso,
        updated_at: FieldValue.serverTimestamp(),
      });
      revokedCount++;
    }
    if (revokedCount > 0) {
      await batch.commit();
    }

    await recordSignedSecurityEvent(db(), uid, "SESSIONS_REVOKED", {
      revokedCount,
      keptCurrentSession: Boolean(currentSessionId),
    });

    return {
      revoked: true,
      revokedCount,
      revokedAt: nowIso,
    };
  }
);

// ==========================================
// 3. ESTADO DA CENTRAL DE SEGURANÇA
// ==========================================

export const getSecurityCenterState = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    consumeAppCheckToken: false,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 30,
      windowMs: 60 * 1000,
      keyPrefix: "security_center_state",
    },
    enableAuditLog: false,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }

    const privateRef = db().collection("users_private").doc(uid);
    const [userRecord, privateSnap, passkeysSnap, mfaSnap, sessionsSnap, eventsSnap] =
      await Promise.all([
        admin.auth().getUser(uid),
        privateRef.get(),
        privateRef.collection("passkeys").get(),
        privateRef.collection("security").doc("mfa").get(),
        privateRef
          .collection("sessions")
          .orderBy("lastSeenAt", "desc")
          .limit(15)
          .get(),
        privateRef
          .collection("security_events")
          .orderBy("occurredAt", "desc")
          .limit(20)
          .get(),
      ]);

    const privateData = privateSnap.data() ?? {};
    const mfaData = mfaSnap.data() ?? {};
    const mfaEnabled = mfaSnap.exists && mfaData.status === "enabled";
    const recoveryCodes = Array.isArray(mfaData.recoveryCodes) ?
      mfaData.recoveryCodes :
      [];
    const recoveryCodesRemaining = recoveryCodes.filter(
      (entry: {used?: boolean}) => !entry?.used
    ).length;

    const passkeys = passkeysSnap.docs.map((doc) => {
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

    const activeSessions = sessionsSnap.docs
      .map((doc) => {
        const data = doc.data();
        return {
          sessionId: String(data.sessionId || doc.id),
          platform: normalizePlatform(data.platform),
          deviceLabel: String(data.deviceLabel || "Dispositivo"),
          authMethod: String(data.authMethod || "firebase"),
          lastSeenAt: String(data.lastSeenAt || ""),
          revoked: Boolean(data.revoked),
        };
      })
      .filter((s) => !s.revoked);

    const recentEvents = eventsSnap.docs.map((doc) => {
      const data = doc.data();
      return {
        id: String(data.id || doc.id),
        eventType: String(data.eventType || ""),
        occurredAt: String(data.occurredAt || ""),
        canonicalPayload: String(data.canonicalPayload || ""),
        signature: (data.signature ?? null) as HybridPqcSignature | null,
      };
    });

    const breakdown: SecurityScoreBreakdown = {
      passkey: passkeys.length > 0,
      mfaEnabled,
      multipleProviders: (userRecord.providerData?.length ?? 0) >= 2,
      emailVerified: Boolean(userRecord.emailVerified),
      cpfVerified: Boolean(privateData.cpf_verified),
      pqcActive: true,
    };

    const publicKeys = getPublicPqcKeyBundle();

    return {
      securityScore: calculateSecurityScore(breakdown),
      breakdown,
      passkeys,
      mfaEnabled,
      recoveryCodesRemaining,
      activeSessions,
      recentEvents,
      pqcPosture: {
        enabled: true,
        kemAlgorithm: PQC_KEM_ALGORITHM,
        sigAlgorithm: PQC_SIG_ALGORITHM,
        standards: PQC_STANDARDS,
        publicKeys,
      },
    };
  }
);

// ==========================================
// 4. CHAVES PÚBLICAS PQC & VERIFICAÇÃO DE RECIBO
// ==========================================

export const getPqcPublicKeys = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: false,
    consumeAppCheckToken: false,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 60,
      windowMs: 60 * 1000,
      keyPrefix: "pqc_pubkeys",
    },
    enableAuditLog: false,
  },
  async () => {
    return getPublicPqcKeyBundle();
  }
);

export const verifySecurityReceipt = secureCallable(
  {
    appCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    requireAuth: true,
    consumeAppCheckToken: false,
    secrets: ["PQC_MASTER_SEED"],
    rateLimit: {
      maxRequests: 30,
      windowMs: 60 * 1000,
      keyPrefix: "pqc_verify_receipt",
    },
    enableAuditLog: false,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    const eventId = requireSafeDocId(
      isRecord(request.data) ? request.data.eventId : undefined,
      "eventId"
    );

    const snap = await db()
      .collection("users_private")
      .doc(uid)
      .collection("security_events")
      .doc(eventId)
      .get();

    if (!snap.exists) {
      throw new HttpsError("not-found", "Evento de segurança não encontrado.");
    }
    const data = snap.data() ?? {};
    const signature = data.signature as HybridPqcSignature | undefined;
    const payload = typeof data.canonicalPayload === "string" ?
      data.canonicalPayload :
      "";

    const valid = signature ? verifyHybridPqc(payload, signature) : false;

    return {
      eventId,
      valid,
      alg: signature?.alg ?? PQC_SIG_ALGORITHM,
      standard: signature?.standard ?? "NIST-FIPS-204",
      payloadHashSha256: signature?.payloadHashSha256 ?? "",
      verifiedAt: new Date().toISOString(),
    };
  }
);

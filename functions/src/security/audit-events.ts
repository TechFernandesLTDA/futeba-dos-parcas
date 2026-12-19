/**
 * AUDITORIA DE SEGURANÇA ASSINADA COM CRIPTOGRAFIA PÓS-QUÂNTICA
 *
 * Persiste eventos críticos da conta em `users_private/{uid}/security_events/{id}`
 * acompanhados de payload canônico e assinatura híbrida Ed25519 + ML-DSA-65
 * (NIST FIPS 204), permitindo verificação independente no servidor ou no cliente.
 */

import {FieldValue} from "firebase-admin/firestore";
import {logger} from "firebase-functions/v2";
import {randomUUID} from "node:crypto";
import {
  canonicalJson,
  signHybridPqc,
  type HybridPqcSignature,
} from "./pqc-crypto";

export type SecurityAuditEventType =
  | "PASSKEY_REGISTERED"
  | "PASSKEY_LOGIN"
  | "PASSKEY_REVOKED"
  | "MFA_ENABLED"
  | "MFA_STEP_UP_VERIFIED"
  | "MFA_DISABLED"
  | "RECOVERY_CODES_REGENERATED"
  | "SESSIONS_REVOKED"
  | "SESSION_REGISTERED";

export interface SecurityAuditRecord {
  id: string;
  uid: string;
  eventType: SecurityAuditEventType;
  metadata: Record<string, string | number | boolean | null>;
  occurredAt: string;
  canonicalPayload: string;
  signature: HybridPqcSignature;
}

/**
 * Sanitiza metadados para garantir serialização estável e sem PII sensível.
 * @param {Record<string, unknown>} raw Metadados brutos.
 * @return {Record<string, string | number | boolean | null>} Mapa seguro.
 */
function sanitizeMetadata(
  raw: Record<string, unknown>
): Record<string, string | number | boolean | null> {
  const clean: Record<string, string | number | boolean | null> = {};
  for (const [key, value] of Object.entries(raw)) {
    if (value === undefined) continue;
    if (
      typeof value === "string" ||
      typeof value === "number" ||
      typeof value === "boolean" ||
      value === null
    ) {
      clean[key] = typeof value === "string" ? value.slice(0, 160) : value;
    }
  }
  return clean;
}

/**
 * Grava um evento de segurança assinado com Ed25519 + ML-DSA-65.
 * @param {FirebaseFirestore.Firestore} database Instância Firestore.
 * @param {string} uid UID do titular da conta.
 * @param {SecurityAuditEventType} eventType Tipo do evento.
 * @param {Record<string, unknown>} [metadata] Detalhes não sensíveis.
 * @return {Promise<SecurityAuditRecord>} Registro persistido.
 */
export async function recordSignedSecurityEvent(
  database: FirebaseFirestore.Firestore,
  uid: string,
  eventType: SecurityAuditEventType,
  metadata: Record<string, unknown> = {}
): Promise<SecurityAuditRecord> {
  const id = randomUUID();
  const occurredAt = new Date().toISOString();
  const safeMeta = sanitizeMetadata(metadata);

  const canonicalPayload = canonicalJson({
    id,
    uid,
    eventType,
    metadata: safeMeta,
    occurredAt,
  });
  const signature = signHybridPqc(canonicalPayload);

  const record: SecurityAuditRecord = {
    id,
    uid,
    eventType,
    metadata: safeMeta,
    occurredAt,
    canonicalPayload,
    signature,
  };

  try {
    await database
      .collection("users_private")
      .doc(uid)
      .collection("security_events")
      .doc(id)
      .set({
        ...record,
        created_at: FieldValue.serverTimestamp(),
      });
  } catch (err) {
    // Não derruba um login já validado por falha transitória de log, mas alerta.
    logger.error("[ALERT][SECURITY_AUDIT] Falha ao gravar evento PQC:", {
      uid,
      eventType,
      err,
    });
  }

  return record;
}

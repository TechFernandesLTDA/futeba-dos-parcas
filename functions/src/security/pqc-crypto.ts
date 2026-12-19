/**
 * CRIPTOGRAFIA PÓS-QUÂNTICA HÍBRIDA (NIST FIPS 203 + FIPS 204)
 *
 * Fornece duas garantias independentes e complementares contra ameaças
 * quânticas ("Harvest Now, Decrypt Later" e forjamento de recibos):
 *
 * 1. Envelope híbrido KEM (`X25519 + ML-KEM-768 + AES-256-GCM`):
 *    - Combina acordo de chaves clássico X25519 com encapsulamento pós-quântico
 *      ML-KEM-768 (NIST FIPS 203) via HKDF-SHA256.
 *    - Segurança mantida enquanto PELO MENOS UM dos primitivos permanecer seguro.
 *    - Usado para proteger segredos TOTP e metadados sensíveis em repouso.
 *
 * 2. Assinatura híbrida (`Ed25519 + ML-DSA-65`):
 *    - Assina o hash SHA-256 do payload canônico com Ed25519 e ML-DSA-65
 *      (NIST FIPS 204).
 *    - Usado para recibos imutáveis de auditoria de segurança e provas
 *      antifraude verificáveis localmente pelos clientes.
 *
 * NOTA: Nunca logar ou retornar seeds/chaves privadas.
 */

import {
  createCipheriv,
  createDecipheriv,
  createHash,
  createPrivateKey,
  createPublicKey,
  diffieHellman,
  generateKeyPairSync,
  hkdfSync,
  randomBytes,
  sign as cryptoSign,
  verify as cryptoVerify,
} from "node:crypto";
import {ml_kem768} from "@noble/post-quantum/ml-kem.js";
import {ml_dsa65} from "@noble/post-quantum/ml-dsa.js";

export const PQC_ENVELOPE_VERSION = "pqc-v1";
export const PQC_KEM_ALGORITHM = "X25519-ML-KEM-768-AES-256-GCM";
export const PQC_SIG_ALGORITHM = "HYBRID-ED25519-ML-DSA-65";
export const PQC_STANDARDS = ["NIST-FIPS-203", "NIST-FIPS-204"] as const;

const DEFAULT_KEY_ID = "futeba-pqc-v1";
const HKDF_HASH = "sha256";
const AES_KEY_LEN = 32;
const GCM_IV_LEN = 12;
const GCM_AUTH_TAG_LEN = 16;

export interface PqcEnvelope {
  version: typeof PQC_ENVELOPE_VERSION;
  alg: typeof PQC_KEM_ALGORITHM;
  keyId: string;
  x25519EphemeralPk: string;
  mlKemCiphertext: string;
  iv: string;
  authTag: string;
  ciphertext: string;
}

export interface HybridPqcSignature {
  alg: typeof PQC_SIG_ALGORITHM;
  standard: "NIST-FIPS-204";
  keyId: string;
  payloadHashSha256: string;
  ed25519Sig: string;
  mlDsa65Sig: string;
  signedAt: string;
}

export interface PublicPqcKeyBundle {
  keyId: string;
  kemAlgorithm: typeof PQC_KEM_ALGORITHM;
  sigAlgorithm: typeof PQC_SIG_ALGORITHM;
  standards: readonly string[];
  x25519PublicKey: string;
  mlKem768PublicKey: string;
  ed25519PublicKey: string;
  mlDsa65PublicKey: string;
}

interface ServerKeyring {
  keyId: string;
  kem: {publicKey: Uint8Array; secretKey: Uint8Array};
  dsa: {publicKey: Uint8Array; secretKey: Uint8Array};
  x25519Priv: ReturnType<typeof createPrivateKey>;
  x25519PubDer: Buffer;
  ed25519Priv: ReturnType<typeof createPrivateKey>;
  ed25519PubDer: Buffer;
}

let cachedKeyring: {seedFingerprint: string; ring: ServerKeyring} | null = null;

/**
 * Converte buffer/Uint8Array para base64url sem padding.
 * @param {Uint8Array | Buffer} data Bytes.
 * @return {string} Base64url.
 */
function toB64Url(data: Uint8Array | Buffer): string {
  return Buffer.from(data).toString("base64url");
}

/**
 * Converte base64url para Buffer.
 * @param {string} value String base64url.
 * @return {Buffer} Bytes decodificados.
 */
function fromB64Url(value: string): Buffer {
  return Buffer.from(value, "base64url");
}

/**
 * Deriva seed mestre do servidor via HKDF sem jamais expor material sensível.
 * Em produção, configure o secret `PQC_MASTER_SEED` (base64url ou hex >= 32 bytes).
 * Em emulador/CI, usa derivação determinística baseada no projectId.
 * @return {Buffer} 64 bytes de material mestre.
 */
function resolveMasterSeed(): {keyId: string; seed: Buffer} {
  const configured = process.env.PQC_MASTER_SEED?.trim();
  const keyId = process.env.PQC_KEY_ID?.trim() || DEFAULT_KEY_ID;
  const projectId = process.env.GCLOUD_PROJECT?.trim() ||
    process.env.FIREBASE_PROJECT_ID?.trim() ||
    "futebadosparcas";

  const ikm = configured && configured.length >= 16 ?
    Buffer.from(configured, "utf8") :
    Buffer.from(`futeba-pqc-dev-domain:${projectId}:${keyId}`, "utf8");

  const seed = Buffer.from(
    hkdfSync(
      HKDF_HASH,
      ikm,
      Buffer.from("futeba-dos-parcas/pqc/master-salt/v1", "utf8"),
      Buffer.from(`master-keyring:${keyId}`, "utf8"),
      64
    )
  );
  return {keyId, seed};
}

/**
 * Constrói chave PKCS#8 DER para X25519 a partir de seed de 32 bytes (RFC 8410).
 * @param {Buffer} raw32 Seed de 32 bytes.
 * @return {KeyObject} Chave privada X25519.
 */
function x25519PrivateKeyFromSeed(raw32: Buffer) {
  const pkcs8Prefix = Buffer.from("302e020100300506032b656e04220420", "hex");
  return createPrivateKey({
    key: Buffer.concat([pkcs8Prefix, raw32]),
    format: "der",
    type: "pkcs8",
  });
}

/**
 * Constrói chave PKCS#8 DER para Ed25519 a partir de seed de 32 bytes (RFC 8410).
 * @param {Buffer} raw32 Seed de 32 bytes.
 * @return {KeyObject} Chave privada Ed25519.
 */
function ed25519PrivateKeyFromSeed(raw32: Buffer) {
  const pkcs8Prefix = Buffer.from("302e020100300506032b657004220420", "hex");
  return createPrivateKey({
    key: Buffer.concat([pkcs8Prefix, raw32]),
    format: "der",
    type: "pkcs8",
  });
}

/**
 * Deriva (e mantém em cache por fingerprint da seed) o keyring PQC híbrido.
 * @return {ServerKeyring} Keyring ativo.
 */
function getServerKeyring(): ServerKeyring {
  const {keyId, seed} = resolveMasterSeed();
  const seedFingerprint = createHash("sha256")
    .update(keyId)
    .update(":")
    .update(seed)
    .digest("hex");

  if (cachedKeyring && cachedKeyring.seedFingerprint === seedFingerprint) {
    return cachedKeyring.ring;
  }

  const kemSeed = new Uint8Array(
    hkdfSync(HKDF_HASH, seed, Buffer.alloc(0), Buffer.from("ml-kem-768:seed:v1"), 64)
  );
  const dsaSeed = new Uint8Array(
    hkdfSync(HKDF_HASH, seed, Buffer.alloc(0), Buffer.from("ml-dsa-65:seed:v1"), 32)
  );
  const xSeed = Buffer.from(
    hkdfSync(HKDF_HASH, seed, Buffer.alloc(0), Buffer.from("x25519:seed:v1"), 32)
  );
  const edSeed = Buffer.from(
    hkdfSync(HKDF_HASH, seed, Buffer.alloc(0), Buffer.from("ed25519:seed:v1"), 32)
  );

  const kem = ml_kem768.keygen(kemSeed);
  const dsa = ml_dsa65.keygen(dsaSeed);
  const x25519Priv = x25519PrivateKeyFromSeed(xSeed);
  const x25519PubDer = createPublicKey(x25519Priv).export({
    type: "spki",
    format: "der",
  }) as Buffer;
  const ed25519Priv = ed25519PrivateKeyFromSeed(edSeed);
  const ed25519PubDer = createPublicKey(ed25519Priv).export({
    type: "spki",
    format: "der",
  }) as Buffer;

  const ring: ServerKeyring = {
    keyId,
    kem,
    dsa,
    x25519Priv,
    x25519PubDer,
    ed25519Priv,
    ed25519PubDer,
  };
  cachedKeyring = {seedFingerprint, ring};
  return ring;
}

/**
 * Combina segredo compartilhado X25519 + ML-KEM-768 em chave AES-256 via HKDF-SHA256.
 * @param {Buffer} x25519Shared Segredo ECDH X25519.
 * @param {Uint8Array} mlKemShared Segredo ML-KEM-768.
 * @param {string} keyId Identificador de rotação.
 * @return {Buffer} DEK de 32 bytes.
 */
function deriveHybridDek(
  x25519Shared: Buffer,
  mlKemShared: Uint8Array,
  keyId: string
): Buffer {
  const combined = Buffer.concat([x25519Shared, Buffer.from(mlKemShared)]);
  return Buffer.from(
    hkdfSync(
      HKDF_HASH,
      combined,
      Buffer.from(`futeba-pqc-hybrid-dek:${keyId}`, "utf8"),
      Buffer.from(PQC_KEM_ALGORITHM, "utf8"),
      AES_KEY_LEN
    )
  );
}

/**
 * Serializa JSON de forma determinística (chaves ordenadas) para assinatura.
 * @param {unknown} value Valor qualquer.
 * @return {string} JSON canônico.
 */
export function canonicalJson(value: unknown): string {
  if (value === null || typeof value !== "object") {
    return JSON.stringify(value);
  }
  if (Array.isArray(value)) {
    return `[${value.map((item) => canonicalJson(item)).join(",")}]`;
  }
  const record = value as Record<string, unknown>;
  const keys = Object.keys(record)
    .filter((k) => record[k] !== undefined)
    .sort();
  return `{${keys
    .map((k) => `${JSON.stringify(k)}:${canonicalJson(record[k])}`)
    .join(",")}}`;
}

/**
 * Cifra um segredo em envelope híbrido X25519 + ML-KEM-768 + AES-256-GCM.
 * @param {string | Buffer} plaintext Dados sensíveis.
 * @param {string} [aad] Dados autenticados adicionais (ex.: uid ou finalidade).
 * @return {PqcEnvelope} Envelope pronto para persistência.
 */
export function sealPqcEnvelope(
  plaintext: string | Buffer,
  aad?: string
): PqcEnvelope {
  const ring = getServerKeyring();
  const data = typeof plaintext === "string" ?
    Buffer.from(plaintext, "utf8") :
    plaintext;

  // 1. Acordo efêmero clássico X25519
  const ephemeral = generateKeyPairSync("x25519");
  const serverXPub = createPublicKey({
    key: ring.x25519PubDer,
    format: "der",
    type: "spki",
  });
  const x25519Shared = diffieHellman({
    privateKey: ephemeral.privateKey,
    publicKey: serverXPub,
  });
  const ephemeralPubDer = ephemeral.publicKey.export({
    type: "spki",
    format: "der",
  }) as Buffer;

  // 2. Encapsulamento pós-quântico ML-KEM-768 (NIST FIPS 203)
  const {cipherText: mlKemCiphertext, sharedSecret: mlKemShared} =
    ml_kem768.encapsulate(ring.kem.publicKey);

  // 3. KDF híbrida + cifragem autenticada AES-256-GCM
  const dek = deriveHybridDek(x25519Shared, mlKemShared, ring.keyId);
  const iv = randomBytes(GCM_IV_LEN);
  const cipher = createCipheriv("aes-256-gcm", dek, iv, {
    authTagLength: GCM_AUTH_TAG_LEN,
  });
  if (aad) {
    cipher.setAAD(Buffer.from(aad, "utf8"));
  }
  const ciphertext = Buffer.concat([cipher.update(data), cipher.final()]);
  const authTag = cipher.getAuthTag();

  return {
    version: PQC_ENVELOPE_VERSION,
    alg: PQC_KEM_ALGORITHM,
    keyId: ring.keyId,
    x25519EphemeralPk: toB64Url(ephemeralPubDer),
    mlKemCiphertext: toB64Url(mlKemCiphertext),
    iv: toB64Url(iv),
    authTag: toB64Url(authTag),
    ciphertext: toB64Url(ciphertext),
  };
}

/**
 * Decifra um envelope híbrido X25519 + ML-KEM-768 + AES-256-GCM.
 * Rejeita qualquer adulteração em ciphertext, authTag, IV ou AAD.
 * @param {PqcEnvelope} envelope Envelope cifrado.
 * @param {string} [aad] Mesmo AAD informado na cifragem.
 * @return {string} Texto em claro UTF-8.
 */
export function openPqcEnvelope(envelope: PqcEnvelope, aad?: string): string {
  if (
    !envelope ||
    envelope.version !== PQC_ENVELOPE_VERSION ||
    envelope.alg !== PQC_KEM_ALGORITHM
  ) {
    throw new Error("Envelope pós-quântico inválido ou incompatível.");
  }
  const ring = getServerKeyring();
  if (envelope.keyId !== ring.keyId) {
    throw new Error(`Chave PQC '${envelope.keyId}' não disponível para decifragem.`);
  }

  const ephemeralPub = createPublicKey({
    key: fromB64Url(envelope.x25519EphemeralPk),
    format: "der",
    type: "spki",
  });
  const x25519Shared = diffieHellman({
    privateKey: ring.x25519Priv,
    publicKey: ephemeralPub,
  });

  const mlKemShared = ml_kem768.decapsulate(
    new Uint8Array(fromB64Url(envelope.mlKemCiphertext)),
    ring.kem.secretKey
  );

  const dek = deriveHybridDek(x25519Shared, mlKemShared, ring.keyId);
  const authTag = fromB64Url(envelope.authTag);
  if (authTag.length !== GCM_AUTH_TAG_LEN) {
    throw new Error("AuthTag GCM inválido.");
  }
  const decipher = createDecipheriv(
    "aes-256-gcm",
    dek,
    fromB64Url(envelope.iv),
    {authTagLength: GCM_AUTH_TAG_LEN}
  );
  decipher.setAuthTag(authTag);
  if (aad) {
    decipher.setAAD(Buffer.from(aad, "utf8"));
  }
  const decrypted = Buffer.concat([
    decipher.update(fromB64Url(envelope.ciphertext)),
    decipher.final(),
  ]);
  return decrypted.toString("utf8");
}

/**
 * Assina um payload canônico usando assinatura híbrida Ed25519 + ML-DSA-65.
 * @param {string} payloadCanonicalJson String canônica (use canonicalJson()).
 * @return {HybridPqcSignature} Assinatura verificável no servidor e no cliente.
 */
export function signHybridPqc(payloadCanonicalJson: string): HybridPqcSignature {
  const ring = getServerKeyring();
  const digest = createHash("sha256")
    .update(payloadCanonicalJson, "utf8")
    .digest();
  const messageBytes = new Uint8Array(Buffer.from(payloadCanonicalJson, "utf8"));

  const ed25519Sig = cryptoSign(null, Buffer.from(messageBytes), ring.ed25519Priv);
  const mlDsa65Sig = ml_dsa65.sign(messageBytes, ring.dsa.secretKey);

  return {
    alg: PQC_SIG_ALGORITHM,
    standard: "NIST-FIPS-204",
    keyId: ring.keyId,
    payloadHashSha256: digest.toString("hex"),
    ed25519Sig: toB64Url(ed25519Sig),
    mlDsa65Sig: toB64Url(mlDsa65Sig),
    signedAt: new Date().toISOString(),
  };
}

/**
 * Verifica uma assinatura híbrida Ed25519 + ML-DSA-65.
 * Retorna true somente se hash SHA-256, Ed25519 e ML-DSA-65 forem válidos.
 * @param {string} payloadCanonicalJson String canônica.
 * @param {HybridPqcSignature} signature Assinatura emitida por signHybridPqc.
 * @return {boolean} Verdadeiro se íntegra e autêntica.
 */
export function verifyHybridPqc(
  payloadCanonicalJson: string,
  signature: HybridPqcSignature
): boolean {
  try {
    if (
      !signature ||
      signature.alg !== PQC_SIG_ALGORITHM ||
      signature.standard !== "NIST-FIPS-204"
    ) {
      return false;
    }
    const ring = getServerKeyring();
    if (signature.keyId !== ring.keyId) {
      return false;
    }

    const digestHex = createHash("sha256")
      .update(payloadCanonicalJson, "utf8")
      .digest("hex");
    if (digestHex !== signature.payloadHashSha256) {
      return false;
    }

    const messageBytes = new Uint8Array(Buffer.from(payloadCanonicalJson, "utf8"));
    const edPub = createPublicKey({
      key: ring.ed25519PubDer,
      format: "der",
      type: "spki",
    });

    const edValid = cryptoVerify(
      null,
      Buffer.from(messageBytes),
      edPub,
      fromB64Url(signature.ed25519Sig)
    );
    if (!edValid) {
      return false;
    }

    return ml_dsa65.verify(
      new Uint8Array(fromB64Url(signature.mlDsa65Sig)),
      messageBytes,
      ring.dsa.publicKey
    );
  } catch {
    return false;
  }
}

/**
 * Retorna o bundle público de chaves PQC para verificação nos clientes.
 * @return {PublicPqcKeyBundle} Somente chaves públicas.
 */
export function getPublicPqcKeyBundle(): PublicPqcKeyBundle {
  const ring = getServerKeyring();
  return {
    keyId: ring.keyId,
    kemAlgorithm: PQC_KEM_ALGORITHM,
    sigAlgorithm: PQC_SIG_ALGORITHM,
    standards: PQC_STANDARDS,
    x25519PublicKey: toB64Url(ring.x25519PubDer),
    mlKem768PublicKey: toB64Url(ring.kem.publicKey),
    ed25519PublicKey: toB64Url(ring.ed25519PubDer),
    mlDsa65PublicKey: toB64Url(ring.dsa.publicKey),
  };
}

/**
 * Limpa cache do keyring (útil exclusivamente em testes de rotação de chaves).
 */
export function resetPqcKeyringCacheForTests(): void {
  cachedKeyring = null;
}

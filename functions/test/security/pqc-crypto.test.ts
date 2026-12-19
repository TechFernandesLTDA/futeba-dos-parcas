import {
  canonicalJson,
  getPublicPqcKeyBundle,
  openPqcEnvelope,
  PQC_KEM_ALGORITHM,
  PQC_SIG_ALGORITHM,
  PQC_STANDARDS,
  resetPqcKeyringCacheForTests,
  sealPqcEnvelope,
  signHybridPqc,
  verifyHybridPqc,
} from "../../src/security/pqc-crypto";

describe("pqc-crypto (NIST FIPS 203 ML-KEM-768 + FIPS 204 ML-DSA-65)", () => {
  beforeEach(() => {
    resetPqcKeyringCacheForTests();
    process.env.PQC_MASTER_SEED = "unit-test-pqc-master-seed-material-2026";
    process.env.PQC_KEY_ID = "test-pqc-v1";
  });

  afterEach(() => {
    delete process.env.PQC_MASTER_SEED;
    delete process.env.PQC_KEY_ID;
    resetPqcKeyringCacheForTests();
  });

  it("cifra e decifra envelope híbrido X25519 + ML-KEM-768 + AES-256-GCM", () => {
    const secret = "JBSWY3DPEHPK3PXP";
    const aad = "futeba-totp-mfa:uid-123";
    const env = sealPqcEnvelope(secret, aad);

    expect(env.version).toBe("pqc-v1");
    expect(env.alg).toBe(PQC_KEM_ALGORITHM);
    expect(env.keyId).toBe("test-pqc-v1");
    expect(env.ciphertext).not.toContain(secret);

    expect(openPqcEnvelope(env, aad)).toBe(secret);
  });

  it("rejeita envelope com AAD diferente ou ciphertext adulterado", () => {
    const env = sealPqcEnvelope("segredo-critico", "aad-original");

    expect(() => openPqcEnvelope(env, "aad-adulterado")).toThrow();

    const tamperedCt = Buffer.from(env.ciphertext, "base64url");
    tamperedCt[0] ^= 0xff;
    expect(() =>
      openPqcEnvelope(
        {...env, ciphertext: tamperedCt.toString("base64url")},
        "aad-original"
      )
    ).toThrow();
  });

  it("rejeita envelope após rotação de keyId", () => {
    const env = sealPqcEnvelope("totp-secret", "aad");
    process.env.PQC_KEY_ID = "test-pqc-v2";
    resetPqcKeyringCacheForTests();

    expect(() => openPqcEnvelope(env, "aad")).toThrow(/não disponível/i);
  });

  it("assina e verifica recibos com assinatura híbrida Ed25519 + ML-DSA-65", () => {
    const payload = canonicalJson({b: 2, a: "passkey", nested: {z: true, y: 1}});
    expect(payload).toBe('{"a":"passkey","b":2,"nested":{"y":1,"z":true}}');

    const sig = signHybridPqc(payload);
    expect(sig.alg).toBe(PQC_SIG_ALGORITHM);
    expect(sig.standard).toBe("NIST-FIPS-204");
    expect(sig.payloadHashSha256).toHaveLength(64);
    expect(verifyHybridPqc(payload, sig)).toBe(true);
  });

  it("rejeita payload adulterado, assinatura Ed25519 ou ML-DSA-65 adulterada", () => {
    const payload = canonicalJson({uid: "u1", eventType: "PASSKEY_REGISTERED"});
    const sig = signHybridPqc(payload);

    expect(
      verifyHybridPqc(
        canonicalJson({uid: "u1", eventType: "PASSKEY_REVOKED"}),
        sig
      )
    ).toBe(false);

    const badEd = Buffer.from(sig.ed25519Sig, "base64url");
    badEd[0] ^= 0x01;
    expect(verifyHybridPqc(payload, {...sig, ed25519Sig: badEd.toString("base64url")})).toBe(false);

    const badDsa = Buffer.from(sig.mlDsa65Sig, "base64url");
    badDsa[10] ^= 0x01;
    expect(verifyHybridPqc(payload, {...sig, mlDsa65Sig: badDsa.toString("base64url")})).toBe(false);
  });

  it("expõe bundle público sem chaves privadas", () => {
    const bundle = getPublicPqcKeyBundle();
    expect(bundle.standards).toEqual(PQC_STANDARDS);
    expect(bundle.mlKem768PublicKey.length).toBeGreaterThan(1000);
    expect(bundle.mlDsa65PublicKey.length).toBeGreaterThan(1500);
    expect(bundle.ed25519PublicKey.length).toBeGreaterThan(20);
    expect(bundle.x25519PublicKey.length).toBeGreaterThan(20);
    expect(JSON.stringify(bundle)).not.toContain("secretKey");
  });
});

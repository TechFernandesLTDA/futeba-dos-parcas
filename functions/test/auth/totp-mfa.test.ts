import {
  base32Decode,
  base32Encode,
  computeTotpAtStep,
  verifyTotpCode,
} from "../../src/auth/totp-mfa";

describe("totp-mfa (RFC 6238)", () => {
  // Vetor oficial RFC 6238 (seed ASCII "12345678901234567890")
  const rfcSeedBase32 = base32Encode(Buffer.from("12345678901234567890", "ascii"));

  it("faz roundtrip exato de Base32 sem padding", () => {
    const raw = Buffer.from("FutebaDosParcas-2026", "utf8");
    const encoded = base32Encode(raw);
    expect(encoded).not.toContain("=");
    expect(base32Decode(encoded).toString("utf8")).toBe("FutebaDosParcas-2026");
  });

  it("corresponde aos vetores de teste da RFC 6238 (últimos 6 dígitos)", () => {
    // T = 59s -> step 1 -> HOTP 94287082 -> 287082
    expect(computeTotpAtStep(rfcSeedBase32, Math.floor(59 / 30))).toBe("287082");
    // T = 1111111109s -> 07081804 -> 081804
    expect(computeTotpAtStep(rfcSeedBase32, Math.floor(1111111109 / 30))).toBe("081804");
    // T = 1234567890s -> 89005924 -> 005924
    expect(computeTotpAtStep(rfcSeedBase32, Math.floor(1234567890 / 30))).toBe("005924");
  });

  it("aceita janela [-1, 0, +1] e bloqueia replay do mesmo timeStep", () => {
    const nowMs = 1700000000 * 1000;
    const step = Math.floor(1700000000 / 30);
    const code = computeTotpAtStep(rfcSeedBase32, step);

    const first = verifyTotpCode(rfcSeedBase32, code, nowMs);
    expect(first.valid).toBe(true);
    expect(first.matchedStep).toBe(step);

    // Replay no mesmo step deve falhar
    const replay = verifyTotpCode(rfcSeedBase32, code, nowMs, step);
    expect(replay.valid).toBe(false);
    expect(replay.matchedStep).toBeNull();

    // Tolerância +1 step funciona
    const nextCode = computeTotpAtStep(rfcSeedBase32, step + 1);
    const skew = verifyTotpCode(rfcSeedBase32, nextCode, nowMs, step);
    expect(skew.valid).toBe(true);
    expect(skew.matchedStep).toBe(step + 1);
  });

  it("rejeita código malformado ou fora da janela", () => {
    const nowMs = 1700000000 * 1000;
    const step = Math.floor(1700000000 / 30);
    const farCode = computeTotpAtStep(rfcSeedBase32, step + 5);

    expect(verifyTotpCode(rfcSeedBase32, "12ab56", nowMs).valid).toBe(false);
    expect(verifyTotpCode(rfcSeedBase32, "123", nowMs).valid).toBe(false);
    expect(verifyTotpCode(rfcSeedBase32, farCode, nowMs).valid).toBe(false);
  });
});

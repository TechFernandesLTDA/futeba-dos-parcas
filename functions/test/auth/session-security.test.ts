import {calculateSecurityScore} from "../../src/auth/session-security";

describe("session-security calculateSecurityScore", () => {
  it("soma 100 pontos quando todos os controles estão ativos", () => {
    expect(
      calculateSecurityScore({
        pqcActive: true,
        emailVerified: true,
        multipleProviders: true,
        cpfVerified: true,
        passkey: true,
        mfaEnabled: true,
      })
    ).toBe(100);
  });

  it("retorna 20 apenas com PQC ativo e cresce com passkey (+25) e 2FA (+25)", () => {
    expect(
      calculateSecurityScore({
        pqcActive: true,
        emailVerified: false,
        multipleProviders: false,
        cpfVerified: false,
        passkey: false,
        mfaEnabled: false,
      })
    ).toBe(20);

    expect(
      calculateSecurityScore({
        pqcActive: true,
        emailVerified: true,
        multipleProviders: false,
        cpfVerified: false,
        passkey: true,
        mfaEnabled: false,
      })
    ).toBe(55);

    expect(
      calculateSecurityScore({
        pqcActive: true,
        emailVerified: true,
        multipleProviders: false,
        cpfVerified: false,
        passkey: true,
        mfaEnabled: true,
      })
    ).toBe(80);
  });
});

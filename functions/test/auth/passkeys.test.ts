import {
  fingerprintToAndroidOrigin,
  getExpectedWebAuthnOrigins,
  PASSKEY_RP_ID,
} from "../../src/auth/passkeys";

describe("passkeys helpers & origins", () => {
  it("usa o RP ID canônico futebadosparcas.com.br", () => {
    expect(PASSKEY_RP_ID).toBe("futebadosparcas.com.br");
  });

  it("converte fingerprint SHA-256 hex para origem android:apk-key-hash base64url", () => {
    const origin = fingerprintToAndroidOrigin(
      "E2:ED:3C:08:DB:48:B6:8E:FC:30:AD:AD:6A:32:71:11:09:88:3B:6A:10:D7:6A:8F:17:AE:6F:3E:43:37:4A:07"
    );
    expect(origin.startsWith("android:apk-key-hash:")).toBe(true);
    expect(origin).not.toContain("=");
    expect(origin).not.toContain("+");
    expect(origin).not.toContain("/");
    expect(origin.length).toBe("android:apk-key-hash:".length + 43);
  });

  it("inclui origens web de produção e hashes APK do assetlinks.json", () => {
    const origins = getExpectedWebAuthnOrigins();
    expect(origins).toContain("https://futebadosparcas.com.br");
    expect(origins).toContain("https://www.futebadosparcas.com.br");
    expect(origins).toContain("https://futebadosparcas.web.app");
    const androidOrigins = origins.filter((o) =>
      o.startsWith("android:apk-key-hash:")
    );
    expect(androidOrigins).toHaveLength(2);
  });
});

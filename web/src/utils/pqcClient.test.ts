import { describe, expect, it } from 'vitest';
import { ml_dsa65 } from '@noble/post-quantum/ml-dsa.js';
import {
  base64UrlToUint8Array,
  uint8ArrayToBase64Url,
  verifyMlDsa65SignatureLocal,
} from './pqcClient';

describe('pqcClient', () => {
  it('faz roundtrip base64url corretamente', () => {
    const raw = new Uint8Array([0, 1, 2, 250, 251, 252, 253, 254, 255]);
    const encoded = uint8ArrayToBase64Url(raw);
    expect(encoded).not.toMatch(/[+/=]/);
    const decoded = base64UrlToUint8Array(encoded);
    expect(Array.from(decoded)).toEqual(Array.from(raw));
  });

  it('verifica assinatura real ML-DSA-65 (NIST FIPS 204) e rejeita adulteração', async () => {
    const seed = new Uint8Array(32);
    seed.fill(7);
    const { publicKey, secretKey } = ml_dsa65.keygen(seed);

    const payload = JSON.stringify({
      eventType: 'PASSKEY_REGISTERED',
      occurredAt: '2026-12-19T12:00:00.000Z',
      uid: 'user-123',
    });
    const messageBytes = new TextEncoder().encode(payload);
    const signature = ml_dsa65.sign(messageBytes, secretKey);

    const sigB64Url = uint8ArrayToBase64Url(signature);
    const pubB64Url = uint8ArrayToBase64Url(publicKey);

    await expect(verifyMlDsa65SignatureLocal(payload, sigB64Url, pubB64Url)).resolves.toBe(true);

    // Payload adulterado deve ser rejeitado
    const tamperedPayload = payload.replace('user-123', 'user-999');
    await expect(
      verifyMlDsa65SignatureLocal(tamperedPayload, sigB64Url, pubB64Url),
    ).resolves.toBe(false);

    // Assinatura adulterada deve ser rejeitada
    const tamperedSig = new Uint8Array(signature);
    tamperedSig[0] ^= 0xff;
    await expect(
      verifyMlDsa65SignatureLocal(payload, uint8ArrayToBase64Url(tamperedSig), pubB64Url),
    ).resolves.toBe(false);
  });

  it('rejeita entradas vazias ou base64url malformado sem lançar erro', async () => {
    await expect(verifyMlDsa65SignatureLocal('', 'abc', 'def')).resolves.toBe(false);
    await expect(verifyMlDsa65SignatureLocal('payload', '', 'def')).resolves.toBe(false);
    await expect(verifyMlDsa65SignatureLocal('payload', 'abc', '')).resolves.toBe(false);
    await expect(
      verifyMlDsa65SignatureLocal('payload', '!!!invalid!!!', '!!!invalid!!!'),
    ).resolves.toBe(false);
  });
});

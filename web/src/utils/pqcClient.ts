/**
 * Verificação pós-quântica local no navegador (NIST FIPS 204 — ML-DSA-65).
 *
 * ATENÇÃO DE BUNDLE:
 * `@noble/post-quantum/ml-dsa.js` é carregado EXCLUSIVAMENTE via dynamic import
 * para manter 0 bytes adicionados ao grafo estático de boot do app Web.
 */

/**
 * Decodifica uma string base64url (com ou sem padding) para Uint8Array.
 */
export function base64UrlToUint8Array(value: string): Uint8Array {
  const normalized = value.trim().replace(/-/g, '+').replace(/_/g, '/');
  if (!normalized || !/^[A-Za-z0-9+/]+={0,2}$/.test(normalized)) {
    throw new Error('Base64URL inválido.');
  }
  const padLength = (4 - (normalized.length % 4)) % 4;
  const padded = normalized + '='.repeat(padLength);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

/**
 * Codifica Uint8Array para base64url sem padding.
 */
export function uint8ArrayToBase64Url(bytes: Uint8Array): string {
  let binary = '';
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/**
 * Verifica localmente no navegador uma assinatura ML-DSA-65 (NIST FIPS 204)
 * sobre o payload canônico UTF-8 usando a chave pública do servidor.
 */
export async function verifyMlDsa65SignatureLocal(
  canonicalPayload: string,
  mlDsa65SigB64Url: string,
  mlDsa65PublicKeyB64Url: string,
): Promise<boolean> {
  if (!canonicalPayload || !mlDsa65SigB64Url || !mlDsa65PublicKeyB64Url) {
    return false;
  }

  try {
    const signatureBytes = base64UrlToUint8Array(mlDsa65SigB64Url);
    const publicKeyBytes = base64UrlToUint8Array(mlDsa65PublicKeyB64Url);
    const messageBytes = new TextEncoder().encode(canonicalPayload);

    const { ml_dsa65 } = await import('@noble/post-quantum/ml-dsa.js');
    return ml_dsa65.verify(signatureBytes, messageBytes, publicKeyBytes);
  } catch {
    return false;
  }
}

/**
 * Utilitários compartilhados para manipulação de arrays.
 */

/**
 * Divide uma lista em blocos (chunks) de tamanho fixo, preservando a ordem.
 *
 * @template T
 * @param {readonly T[]} items - Lista de entrada.
 * @param {number} size - Tamanho máximo de cada bloco (inteiro >= 1).
 * @return {T[][]} Lista de blocos.
 */
export function chunkArray<T>(items: readonly T[], size: number): T[][] {
  const chunkSize = Math.floor(size);
  if (!Number.isFinite(size) || chunkSize <= 0) {
    throw new RangeError(
      `chunkArray: size must be a positive finite number (received ${size})`
    );
  }

  if (items.length === 0) {
    return [];
  }

  const chunks: T[][] = [];
  for (let index = 0; index < items.length; index += chunkSize) {
    chunks.push(items.slice(index, index + chunkSize));
  }
  return chunks;
}

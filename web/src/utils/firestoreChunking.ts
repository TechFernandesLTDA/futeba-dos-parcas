import { CollectionReference, DocumentData, QueryDocumentSnapshot, documentId, getDocs, query, where } from 'firebase/firestore';

export const FIRESTORE_WHERE_IN_LIMIT = 10;

export function chunkArray<T>(items: readonly T[], size = FIRESTORE_WHERE_IN_LIMIT): T[][] {
  if (size < 1 || size > FIRESTORE_WHERE_IN_LIMIT) {
    throw new RangeError(`Firestore whereIn chunk size must be between 1 and ${FIRESTORE_WHERE_IN_LIMIT}`);
  }
  const chunks: T[][] = [];
  for (let i = 0; i < items.length; i += size) {
    chunks.push(items.slice(i, i + size));
  }
  return chunks;
}

export function chunkDistinctIds(
  ids: readonly (string | null | undefined)[],
  size = FIRESTORE_WHERE_IN_LIMIT,
): string[][] {
  const seen = new Set<string>();
  const unique: string[] = [];
  for (const raw of ids) {
    if (typeof raw !== 'string') continue;
    const trimmed = raw.trim();
    if (!trimmed || seen.has(trimmed)) continue;
    seen.add(trimmed);
    unique.push(trimmed);
  }
  return chunkArray(unique, size);
}

/**
 * Busca documentos por lista arbitrária de IDs fatiando em lotes paralelos de até 10 (`whereIn`).
 * Resiliente a falhas parciais de chunk via `Promise.allSettled` + `onChunkError`.
 */
export async function fetchDocsByIdsChunked<T = DocumentData>(
  collectionRef: CollectionReference<T>,
  ids: readonly (string | null | undefined)[],
  onChunkError?: (reason: unknown, chunk: string[]) => void,
): Promise<QueryDocumentSnapshot<T>[]> {
  const chunks = chunkDistinctIds(ids, FIRESTORE_WHERE_IN_LIMIT);
  if (chunks.length === 0) return [];

  const settled = await Promise.allSettled(
    chunks.map((chunk) => getDocs(query(collectionRef, where(documentId(), 'in', chunk)))),
  );

  const docs: QueryDocumentSnapshot<T>[] = [];
  settled.forEach((result, index) => {
    if (result.status === 'fulfilled') {
      docs.push(...result.value.docs);
    } else {
      onChunkError?.(result.reason, chunks[index]);
    }
  });
  return docs;
}

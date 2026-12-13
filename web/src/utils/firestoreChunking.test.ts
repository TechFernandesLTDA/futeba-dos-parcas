import { describe, expect, it, vi, beforeEach } from 'vitest';
import {
  FIRESTORE_WHERE_IN_LIMIT,
  chunkArray,
  chunkDistinctIds,
  fetchDocsByIdsChunked,
} from './firestoreChunking';

const mockGetDocs = vi.fn();
const mockQuery = vi.fn((...args: unknown[]) => ({ args }));
const mockWhere = vi.fn((...args: unknown[]) => ({ where: args }));
const mockDocumentId = vi.fn(() => '__name__');

vi.mock('firebase/firestore', () => ({
  getDocs: (...args: unknown[]) => mockGetDocs(...args),
  query: (...args: unknown[]) => mockQuery(...args),
  where: (...args: unknown[]) => mockWhere(...args),
  documentId: () => mockDocumentId(),
}));

describe('firestoreChunking', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('divide arrays em lotes de ate FIRESTORE_WHERE_IN_LIMIT (10)', () => {
    expect(FIRESTORE_WHERE_IN_LIMIT).toBe(10);
    const items = Array.from({ length: 23 }, (_, idx) => idx + 1);
    const chunks = chunkArray(items);
    expect(chunks).toHaveLength(3);
    expect(chunks.map((c) => c.length)).toEqual([10, 10, 3]);
  });

  it('lanca RangeError para tamanho invalido fora de 1..10', () => {
    expect(() => chunkArray([1, 2], 0)).toThrow(RangeError);
    expect(() => chunkArray([1, 2], 11)).toThrow(RangeError);
  });

  it('deduplica, remove vazios/nulos e preserva ordem em chunkDistinctIds', () => {
    const chunks = chunkDistinctIds([
      'a',
      ' b ',
      'a',
      '',
      '   ',
      null,
      undefined,
      'c',
      'd',
      'e',
      'f',
      'g',
      'h',
      'i',
      'j',
      'k',
    ]);

    expect(chunks).toEqual([
      ['a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j'],
      ['k'],
    ]);
  });

  it('fetchDocsByIdsChunked retorna docs de chunks bem-sucedidos e reporta erro parcial', async () => {
    mockGetDocs
      .mockResolvedValueOnce({ docs: [{ id: 'g1' }, { id: 'g2' }] })
      .mockRejectedValueOnce(new Error('permission-denied'));

    const errors: Array<{ reason: unknown; chunk: string[] }> = [];
    const fakeCollection = { path: 'groups' } as never;
    const ids = Array.from({ length: 12 }, (_, idx) => `g${idx + 1}`);

    const docs = await fetchDocsByIdsChunked(fakeCollection, ids, (reason, chunk) => {
      errors.push({ reason, chunk });
    });

    expect(mockGetDocs).toHaveBeenCalledTimes(2);
    expect(docs).toEqual([{ id: 'g1' }, { id: 'g2' }]);
    expect(errors).toHaveLength(1);
    expect(errors[0].chunk).toEqual(['g11', 'g12']);
  });

  it('fetchDocsByIdsChunked nao consulta Firestore quando lista fica vazia', async () => {
    const fakeCollection = { path: 'groups' } as never;
    const docs = await fetchDocsByIdsChunked(fakeCollection, [null, undefined, '  ']);
    expect(docs).toEqual([]);
    expect(mockGetDocs).not.toHaveBeenCalled();
  });
});

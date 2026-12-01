// @vitest-environment jsdom
import React from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

const mockCollection = vi.fn((...args: unknown[]) => ({ type: 'collection', args }));
const mockQuery = vi.fn((...args: unknown[]) => ({ type: 'query', args }));
const mockWhere = vi.fn((field: string, op: string, value: unknown) => ({ field, op, value }));
const mockGetCountFromServer = vi.fn();
const mockWarn = vi.fn();

vi.mock('firebase/firestore', () => ({
  collection: (...args: unknown[]) => mockCollection(...args),
  query: (...args: unknown[]) => mockQuery(...args),
  where: (field: string, op: string, value: unknown) => mockWhere(field, op, value),
  getCountFromServer: (...args: unknown[]) => mockGetCountFromServer(...args),
}));

vi.mock('../services/firebase', () => ({ db: { name: 'mock-db' } }));
vi.mock('../utils/logger', () => ({
  createLogger: () => ({
    debug: vi.fn(),
    info: vi.fn(),
    warn: (...args: unknown[]) => mockWarn(...args),
    error: vi.fn(),
  }),
}));

import { useGroupFinishedGameCounts } from './useGroupFinishedGameCounts';

function createWrapper() {
  const client = new QueryClient({
    defaultOptions: {
      queries: { retry: false, staleTime: 0, gcTime: 0 },
    },
  });
  return function Wrapper({ children }: { children: React.ReactNode }) {
    return React.createElement(QueryClientProvider, { client }, children);
  };
}

describe('useGroupFinishedGameCounts', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('não consulta o Firestore quando a lista de grupos está vazia', () => {
    const { result } = renderHook(() => useGroupFinishedGameCounts([]), {
      wrapper: createWrapper(),
    });

    expect(result.current.data).toBeUndefined();
    expect(result.current.isLoading).toBe(false);
    expect(mockGetCountFromServer).not.toHaveBeenCalled();
  });

  it('deduplica e ordena os IDs e retorna o mapa de contagens finalizadas', async () => {
    mockGetCountFromServer.mockImplementation(async (q: { args: unknown[] }) => {
      const constraints = q.args.slice(1) as Array<{ field: string; value: unknown }>;
      const groupId = constraints.find((c) => c.field === 'group_id')?.value as string;
      const countsByGroup: Record<string, number> = {
        'group-a': 13,
        'group-b': 4,
      };
      return { data: () => ({ count: countsByGroup[groupId] ?? 0 }) };
    });

    const { result } = renderHook(
      () => useGroupFinishedGameCounts(['group-b', 'group-a', 'group-b']),
      { wrapper: createWrapper() },
    );

    await waitFor(() => expect(result.current.isSuccess).toBe(true));

    expect(result.current.data).toEqual({
      'group-a': 13,
      'group-b': 4,
    });
    expect(mockGetCountFromServer).toHaveBeenCalledTimes(2);
    expect(mockWhere).toHaveBeenCalledWith('group_id', '==', 'group-a');
    expect(mockWhere).toHaveBeenCalledWith('group_id', '==', 'group-b');
    expect(mockWhere).toHaveBeenCalledWith('status', '==', 'FINISHED');
  });

  it('omite grupos cuja contagem falhou sem derrubar os demais', async () => {
    const failure = new Error('permission-denied');
    mockGetCountFromServer.mockImplementation(async (q: { args: unknown[] }) => {
      const constraints = q.args.slice(1) as Array<{ field: string; value: unknown }>;
      const groupId = constraints.find((c) => c.field === 'group_id')?.value as string;
      if (groupId === 'group-fail') {
        throw failure;
      }
      return { data: () => ({ count: 7 }) };
    });

    const { result } = renderHook(
      () => useGroupFinishedGameCounts(['group-ok', 'group-fail']),
      { wrapper: createWrapper() },
    );

    await waitFor(() => expect(result.current.isSuccess).toBe(true));

    expect(result.current.data).toEqual({ 'group-ok': 7 });
    expect(result.current.data).not.toHaveProperty('group-fail');
    expect(mockWarn).toHaveBeenCalledWith('Falha ao contar jogos do grupo:', failure);
  });
});

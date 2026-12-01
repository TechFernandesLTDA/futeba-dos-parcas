// @vitest-environment jsdom
import React from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

const mockDoc = vi.fn((_db: unknown, ...segments: string[]) => ({
  path: segments.join('/'),
}));
const mockGetDoc = vi.fn();
const mockUseAuth = vi.fn();

vi.mock('firebase/firestore', () => ({
  doc: (db: unknown, ...segments: string[]) => mockDoc(db, ...segments),
  getDoc: (...args: unknown[]) => mockGetDoc(...args),
}));

vi.mock('../services/firebase', () => ({ db: { name: 'mock-db' } }));
vi.mock('../contexts/AuthContext', () => ({
  useAuth: () => mockUseAuth(),
}));

import { useIsGroupMember } from './useIsGroupMember';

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

describe('useIsGroupMember', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockUseAuth.mockReturnValue({ firebaseUser: { uid: 'user-1' } });
  });

  it('retorna false sem consultar Firestore quando falta usuário ou groupId', () => {
    mockUseAuth.mockReturnValue({ firebaseUser: null });
    const { result: noUser } = renderHook(() => useIsGroupMember('group-1'), {
      wrapper: createWrapper(),
    });
    expect(noUser.current).toEqual({ isMember: false, loading: false, error: null });

    mockUseAuth.mockReturnValue({ firebaseUser: { uid: 'user-1' } });
    const { result: noGroup } = renderHook(() => useIsGroupMember(null), {
      wrapper: createWrapper(),
    });
    expect(noGroup.current).toEqual({ isMember: false, loading: false, error: null });
    expect(mockGetDoc).not.toHaveBeenCalled();
  });

  it('retorna true quando documento em members está ACTIVE sem precisar ler o grupo', async () => {
    mockGetDoc.mockResolvedValueOnce({
      exists: () => true,
      data: () => ({ status: 'ACTIVE' }),
    });

    const { result } = renderHook(() => useIsGroupMember('group-1'), {
      wrapper: createWrapper(),
    });

    await waitFor(() => expect(result.current.loading).toBe(false));

    expect(result.current.isMember).toBe(true);
    expect(result.current.error).toBeNull();
    expect(mockGetDoc).toHaveBeenCalledTimes(1);
    expect(mockDoc).toHaveBeenCalledWith(expect.anything(), 'groups', 'group-1', 'members', 'user-1');
  });

  it('faz fallback para owner_id do grupo quando member doc não está ACTIVE', async () => {
    mockGetDoc
      .mockResolvedValueOnce({
        exists: () => true,
        data: () => ({ status: 'INACTIVE' }),
      })
      .mockResolvedValueOnce({
        exists: () => true,
        data: () => ({ owner_id: 'user-1' }),
      });

    const { result } = renderHook(() => useIsGroupMember('group-1'), {
      wrapper: createWrapper(),
    });

    await waitFor(() => expect(result.current.loading).toBe(false));

    expect(result.current.isMember).toBe(true);
    expect(mockGetDoc).toHaveBeenCalledTimes(2);
    expect(mockDoc).toHaveBeenNthCalledWith(1, expect.anything(), 'groups', 'group-1', 'members', 'user-1');
    expect(mockDoc).toHaveBeenNthCalledWith(2, expect.anything(), 'groups', 'group-1');
  });

  it('retorna false quando usuário não é membro ativo nem dono', async () => {
    mockGetDoc
      .mockResolvedValueOnce({ exists: () => false })
      .mockResolvedValueOnce({
        exists: () => true,
        data: () => ({ owner_id: 'other-owner' }),
      });

    const { result } = renderHook(() => useIsGroupMember('group-1'), {
      wrapper: createWrapper(),
    });

    await waitFor(() => expect(result.current.loading).toBe(false));

    expect(result.current.isMember).toBe(false);
    expect(result.current.error).toBeNull();
  });

  it('expõe error e mantém isMember false quando getDoc falha', async () => {
    const firestoreError = new Error('network-error');
    mockGetDoc.mockRejectedValueOnce(firestoreError);

    const { result } = renderHook(() => useIsGroupMember('group-1'), {
      wrapper: createWrapper(),
    });

    await waitFor(() => expect(result.current.loading).toBe(false));

    expect(result.current.isMember).toBe(false);
    expect(result.current.error).toBe(firestoreError);
  });
});

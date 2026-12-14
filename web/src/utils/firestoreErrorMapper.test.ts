import { describe, expect, it } from 'vitest';
import { mapFirestoreErrorMessage } from './firestoreErrorMapper';

describe('firestoreErrorMapper', () => {
  it('mapeia permission-denied em codigo e mensagem para PT-BR acionavel', () => {
    const msg = mapFirestoreErrorMessage(
      { code: 'permission-denied', message: 'Missing or insufficient permissions.' },
      'criar o jogo',
    );
    expect(msg).toContain('Sem permissão para criar o jogo');
    expect(msg).toContain('telefone e CPF');
  });

  it('mapeia falhas de rede, sessao expirada, pre-condicao e quota', () => {
    expect(mapFirestoreErrorMessage({ code: 'unavailable' })).toContain('Sem conexão estável');
    expect(mapFirestoreErrorMessage({ code: 'unauthenticated' })).toContain('sessão expirou');
    expect(mapFirestoreErrorMessage({ code: 'failed-precondition' }, 'agendar')).toContain('agendar');
    expect(mapFirestoreErrorMessage({ code: 'resource-exhausted' })).toContain('Muitas tentativas');
  });

  it('preserva mensagem amigavel existente e oculta stack/jargao Firebase', () => {
    expect(mapFirestoreErrorMessage(new Error('Selecione uma quadra ativa'))).toBe(
      'Selecione uma quadra ativa',
    );
    const sanitized = mapFirestoreErrorMessage(
      new Error('FirebaseError: internal failure'),
      'atualizar jogo',
    );
    expect(sanitized).toBe('Não foi possível atualizar jogo. Tente novamente em instantes.');
  });
});

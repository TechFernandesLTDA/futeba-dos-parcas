import { describe, it, expect } from 'vitest';
import { canUserFormTeams } from './teamFormationPermissions';

describe('canUserFormTeams', () => {
  it('retorna false quando usuário ou jogo estão ausentes ou sem id', () => {
    expect(canUserFormTeams(null, { ownerId: 'u1' })).toBe(false);
    expect(canUserFormTeams({ id: 'u1' }, null)).toBe(false);
    expect(canUserFormTeams({}, { ownerId: 'u1' })).toBe(false);
  });

  it('permite o dono do jogo em camelCase ou snake_case e com id ou uid', () => {
    expect(canUserFormTeams({ id: 'owner-1' }, { ownerId: 'owner-1' })).toBe(true);
    expect(canUserFormTeams({ uid: 'owner-1' }, { owner_id: 'owner-1' })).toBe(true);
  });

  it('permite administradores independentemente de serem donos', () => {
    expect(canUserFormTeams({ id: 'admin-1', role: 'ADMIN' }, { ownerId: 'owner-1' })).toBe(true);
  });

  it('permite co-organizadores em camelCase ou snake_case', () => {
    expect(
      canUserFormTeams({ id: 'co-1' }, { ownerId: 'owner-1', coOrganizers: ['co-1', 'co-2'] }),
    ).toBe(true);
    expect(
      canUserFormTeams({ uid: 'co-2' }, { owner_id: 'owner-1', co_organizers: ['co-2'] }),
    ).toBe(true);
  });

  it('nega jogadores comuns que não são donos nem co-organizadores', () => {
    expect(
      canUserFormTeams({ id: 'player-1', role: 'PLAYER' }, { ownerId: 'owner-1', coOrganizers: ['co-1'] }),
    ).toBe(false);
  });
});

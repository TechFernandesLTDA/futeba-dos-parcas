import { describe, expect, it } from 'vitest';
import {
  canManageGroupGames,
  isActiveGroupStatus,
  resolveEffectiveGroupRole,
  resolveGroupPermissions,
} from './groupGamePolicy';

describe('groupGamePolicy', () => {
  describe('isActiveGroupStatus', () => {
    it('permite ACTIVE, undefined, null ou string vazia sem deletedAt', () => {
      expect(isActiveGroupStatus('ACTIVE')).toBe(true);
      expect(isActiveGroupStatus(' active ')).toBe(true);
      expect(isActiveGroupStatus(undefined)).toBe(true);
      expect(isActiveGroupStatus(null)).toBe(true);
      expect(isActiveGroupStatus('')).toBe(true);
    });

    it('rejeita grupos inativos ou com deletedAt', () => {
      expect(isActiveGroupStatus('INACTIVE')).toBe(false);
      expect(isActiveGroupStatus('ARCHIVED')).toBe(false);
      expect(isActiveGroupStatus('ACTIVE', new Date())).toBe(false);
      expect(isActiveGroupStatus(undefined, { seconds: 1 })).toBe(false);
    });
  });

  describe('resolveEffectiveGroupRole', () => {
    it('promove para OWNER quando liveOwnerId confere com currentUserId mesmo com espelho MEMBER', () => {
      expect(resolveEffectiveGroupRole('MEMBER', 'uid-1', 'uid-1')).toBe('OWNER');
    });

    it('normaliza OWNER/ADMIN do espelho e faz fallback para MEMBER', () => {
      expect(resolveEffectiveGroupRole(' owner ', 'uid-2', 'uid-1')).toBe('OWNER');
      expect(resolveEffectiveGroupRole('admin', 'uid-2', 'uid-1')).toBe('ADMIN');
      expect(resolveEffectiveGroupRole('GUEST', 'uid-2', 'uid-1')).toBe('MEMBER');
      expect(resolveEffectiveGroupRole(null, null, 'uid-1')).toBe('MEMBER');
    });
  });

  describe('canManageGroupGames', () => {
    it('autoriza dono pelo ownerId mesmo sem member doc ativo ou role elevado', () => {
      expect(
        canManageGroupGames({
          ownerId: 'uid-1',
          currentUserId: 'uid-1',
          role: 'MEMBER',
          memberStatus: 'INACTIVE',
          groupStatus: 'ACTIVE',
        }),
      ).toBe(true);
    });

    it('autoriza ADMIN/OWNER ativo e bloqueia MEMBER ou grupo inativo', () => {
      expect(
        canManageGroupGames({
          ownerId: 'other',
          currentUserId: 'uid-1',
          role: 'ADMIN',
          memberStatus: 'ACTIVE',
          groupStatus: 'ACTIVE',
        }),
      ).toBe(true);

      expect(
        canManageGroupGames({
          ownerId: 'other',
          currentUserId: 'uid-1',
          role: 'MEMBER',
          memberStatus: 'ACTIVE',
          groupStatus: 'ACTIVE',
        }),
      ).toBe(false);

      expect(
        canManageGroupGames({
          ownerId: 'other',
          currentUserId: 'uid-1',
          role: 'ADMIN',
          memberStatus: 'INACTIVE',
          groupStatus: 'ACTIVE',
        }),
      ).toBe(false);

      expect(
        canManageGroupGames({
          ownerId: 'uid-1',
          currentUserId: 'uid-1',
          groupStatus: 'INACTIVE',
        }),
      ).toBe(false);
    });
  });

  describe('resolveGroupPermissions', () => {
    it('trata dono legado sem documento de membro como membro/owner apto a criar jogos', () => {
      const perms = resolveGroupPermissions({
        groupOwnerId: 'uid-1',
        currentUserId: 'uid-1',
        memberRole: undefined,
        memberStatus: undefined,
        groupStatus: 'ACTIVE',
      });

      expect(perms).toEqual({
        isGroupOwner: true,
        hasActiveMember: false,
        isLegacyOwnerMember: true,
        isOwner: true,
        isAdmin: true,
        isMember: true,
        canCreateGroupGame: true,
      });
    });

    it('nega criacao para membro comum ativo mas concede acesso de leitura', () => {
      const perms = resolveGroupPermissions({
        groupOwnerId: 'owner-2',
        currentUserId: 'uid-1',
        memberRole: 'MEMBER',
        memberStatus: 'ACTIVE',
        groupStatus: 'ACTIVE',
      });

      expect(perms).toEqual({
        isGroupOwner: false,
        hasActiveMember: true,
        isLegacyOwnerMember: false,
        isOwner: false,
        isAdmin: false,
        isMember: true,
        canCreateGroupGame: false,
      });
    });
  });
});

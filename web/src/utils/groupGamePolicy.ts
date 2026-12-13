/**
 * Política canônica de elegibilidade e permissões de grupos na Web.
 * Espelha `firestore.rules` (`isQualifiedOwnedGroup`) e KMP `GroupGameCreationPolicy`.
 */

export type EffectiveGroupRole = 'OWNER' | 'ADMIN' | 'MEMBER';

export function isActiveGroupStatus(status?: string | null, deletedAt?: unknown): boolean {
  if (deletedAt) return false;
  const normalized = status?.trim().toUpperCase();
  return !normalized || normalized === 'ACTIVE';
}

export function resolveEffectiveGroupRole(
  mirrorRole?: string | null,
  liveOwnerId?: string | null,
  currentUserId?: string | null,
): EffectiveGroupRole {
  if (liveOwnerId && currentUserId && liveOwnerId === currentUserId) {
    return 'OWNER';
  }
  const normalized = mirrorRole?.trim().toUpperCase();
  if (normalized === 'OWNER' || normalized === 'ADMIN') return normalized;
  return 'MEMBER';
}

export function canManageGroupGames(params: {
  ownerId?: string | null;
  currentUserId?: string | null;
  role?: string | null;
  memberStatus?: string | null;
  groupStatus?: string | null;
  deletedAt?: unknown;
}): boolean {
  const { ownerId, currentUserId, role, memberStatus, groupStatus, deletedAt } = params;
  if (!isActiveGroupStatus(groupStatus, deletedAt)) return false;
  if (ownerId && currentUserId && ownerId === currentUserId) return true;

  const normalizedMemberStatus = memberStatus?.trim().toUpperCase();
  const isMemberActive = !normalizedMemberStatus || normalizedMemberStatus === 'ACTIVE';
  if (!isMemberActive) return false;

  const normalizedRole = role?.trim().toUpperCase();
  return normalizedRole === 'OWNER' || normalizedRole === 'ADMIN';
}

export function resolveGroupPermissions(params: {
  groupOwnerId?: string | null;
  currentUserId?: string | null;
  memberRole?: string | null;
  memberStatus?: string | null;
  groupStatus?: string | null;
  deletedAt?: unknown;
}) {
  const isGroupOwner = Boolean(
    params.groupOwnerId && params.currentUserId && params.groupOwnerId === params.currentUserId,
  );
  const normalizedMemberStatus = params.memberStatus?.trim().toUpperCase();
  const hasActiveMember = normalizedMemberStatus === 'ACTIVE';
  const isLegacyOwnerMember = isGroupOwner && params.memberStatus === undefined;
  const isOwner = isGroupOwner || (params.memberRole === 'OWNER' && hasActiveMember);
  const isAdmin = isOwner || (params.memberRole === 'ADMIN' && hasActiveMember);
  const isMember = isGroupOwner || hasActiveMember || isLegacyOwnerMember;
  const canCreateGroupGame = canManageGroupGames({
    ownerId: params.groupOwnerId,
    currentUserId: params.currentUserId,
    role: params.memberRole,
    memberStatus: isLegacyOwnerMember ? 'ACTIVE' : (params.memberStatus ?? 'INACTIVE'),
    groupStatus: params.groupStatus,
    deletedAt: params.deletedAt,
  });

  return {
    isGroupOwner,
    hasActiveMember,
    isLegacyOwnerMember,
    isOwner,
    isAdmin,
    isMember,
    canCreateGroupGame,
  };
}

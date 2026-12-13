import type { GameGender } from './game';

export type GroupRole = 'OWNER' | 'ADMIN' | 'MEMBER';

export type GroupType = 'PRIVATE' | 'PUBLIC';

export type GroupStatus = 'ACTIVE' | 'ARCHIVED' | 'DELETED';

export type GroupMemberStatus = 'ACTIVE' | 'INACTIVE' | 'REMOVED' | 'BLOCKED' | 'BANNED';

export interface GroupMember {
  userId: string;
  userName: string;
  userPhotoUrl?: string;
  favoriteTeam?: string;
  role: GroupRole;
  status?: GroupMemberStatus;
  joinedAt: Date;
  totalGames: number;
  level: number;
}

export interface Group {
  id: string;
  name: string;
  description?: string;
  photoUrl?: string;
  
  // Type
  type: GroupType;
  status?: GroupStatus | string;
  isPublic: boolean;
  isPrivate?: boolean;
  
  // Owner
  // #4113: o doc no Firestore grava snake_case (`owner_id`/`owner_name` —
  // ver useGroups.ts `newGroup`/transferência de posse em
  // GroupSettingsScreen.tsx). Os leitores web (parseGroupDoc/fetchPublicGroups
  // em useGroups.ts) passam o doc por `snakeToCamel()` antes de tipar como
  // `Group`, então `ownerId`/`ownerName` aqui refletem o campo já convertido
  // — não é o nome bruto do doc. Não usar `raw.ownerId`/`raw.ownerName` direto
  // num doc do Firestore sem passar por `snakeToCamel` primeiro.
  ownerId: string;
  ownerName: string;
  
  // Members
  members: GroupMember[];
  memberCount: number;
  
  // Role do usuário atual (da subcoleção users/{uid}/groups)
  role?: GroupRole;
  
  // Config
  defaultFieldType?: string;
  defaultMaxPlayers?: number;
  defaultPrice?: number;
  // Genero padrao dos jogos do grupo (MALE/FEMALE/MIXED). Jogos herdam, podem sobrescrever.
  defaultGender?: GameGender;
  
  // Stats
  totalGamesPlayed: number;
  nextGameDate?: Date;
  nextGameTitle?: string;
  
  // Invite
  inviteCode?: string;
  
  // Cashbox
  totalBalance?: number;
  
  // Timestamps
  createdAt: Date;
  updatedAt: Date;
  deletedAt?: Date;
}

export interface GroupInvite {
  id: string;
  code: string;
  groupId: string;
  groupName: string;
  inviterId: string;
  inviterName: string;
  createdAt: Date;
  expiresAt: Date;
  used: boolean;
  usedBy?: string;
}

export interface CashboxTransaction {
  id: string;
  groupId: string;
  type: 'INCOME' | 'EXPENSE';
  amount: number;
  description: string;
  category: string;
  userId: string;
  userName: string;
  date: Date;
  createdAt: Date;
}

export type OfficialGroupCategory = 'REGIAO' | 'DIA_SEMANA' | 'TIPO_CAMPO' | 'FAIXA_ETARIA' | 'GENERO';

export const OFFICIAL_GROUP_CATEGORY_LABELS: Record<OfficialGroupCategory, string> = {
  REGIAO: 'Região',
  DIA_SEMANA: 'Dia da Semana',
  TIPO_CAMPO: 'Tipo de Campo',
  FAIXA_ETARIA: 'Faixa Etária',
  GENERO: 'Gênero',
};

export interface OfficialGroup {
  id: string;
  name: string;
  description: string;
  category: OfficialGroupCategory;
  icon: string;
  memberCount: number;
  createdAt: Date;
}

export interface AmbassadorBadge {
  level: 'BRONZE' | 'PRATA' | 'OURO' | 'LENDA';
  inviteCount: number;
  earnedAt: Date;
}

import {
  Field,
  Location,
  LocationPublicationStatus,
  LocationSubscriptionStatus,
  getLocationAmenitySet,
  locationHasAmenities,
} from '../../types/location';
import { normalizeUf } from '../../utils/brazilStates';
import { locationMatchesVenueQuery, normalizeVenueText } from '../../utils/venueSearch';

import { isLocationOpenNowEnhanced } from '../../utils/locationEnhancements';

export type LocationDueFilter = 'ALL' | 'NO_DUE' | '1_7' | '8_14' | '15_21' | '22_28';
export type LocationBooleanFilter = 'ALL' | 'YES' | 'NO';
export type LocationMonthlyFeeFilter = 'ALL' | 'NO_FEE' | 'UP_TO_100' | '100_300' | '300_PLUS';

/** Atalhos rápidos do admin (#4372). */
export type ManageQuickFilter = 'DRAFT_IMPORTED' | 'UNVERIFIED' | 'NO_COORDINATES' | 'NO_PHONE';

export const MANAGE_QUICK_FILTERS: readonly ManageQuickFilter[] = [
  'DRAFT_IMPORTED',
  'UNVERIFIED',
  'NO_COORDINATES',
  'NO_PHONE',
];

export interface ManageLocationFilterState {
  searchQuery: string;
  ownerFilter: string;
  publicationFilter: 'ALL' | LocationPublicationStatus;
  subscriptionFilter: 'ALL' | LocationSubscriptionStatus;
  typeFilter: 'ALL' | string;
  /** Filtros em cascata Estado (UF) → Cidade → Bairro, com multi-seleção. */
  stateFilters: string[];
  cityFilters: string[];
  neighborhoodFilters: string[];
  quickFilters: ManageQuickFilter[];
  dueFilter: LocationDueFilter;
  verifiedFilter: LocationBooleanFilter;
  activeFilter: LocationBooleanFilter;
  activeFieldsFilter: LocationBooleanFilter;
  monthlyFeeFilter: LocationMonthlyFeeFilter;
  amenityFilters: string[];
  openNowFilter?: LocationBooleanFilter;
  coveredFilter?: LocationBooleanFilter;
  surfaceFilters?: string[];
}

export interface LocationQualityChecklistItem {
  id: string;
  label: string;
  description: string;
  complete: boolean;
  actionLabel: string;
}

export const getLocationPublicationStatus = (location: Location): LocationPublicationStatus =>
  location.publicationStatus || (location.isVerified ? 'PUBLISHED' : 'PENDING_REVIEW');

// #4110: `venueAccountStatus` (denormalizado, escrito só por admin na mão) não
// pode sombrear `subscriptionStatus` (atualizado diariamente pelo cron de
// cobrança) — senão uma quadra suspensa por inadimplência continua exibindo
// "ACTIVE" no admin porque o cron nunca toca em `venueAccountStatus`. Vence o
// status mais severo entre os dois eixos.
const LOCATION_SUBSCRIPTION_STATUS_SEVERITY: LocationSubscriptionStatus[] = [
  'CANCELLED',
  'SUSPENDED',
  'OVERDUE',
  'TRIAL',
  'ACTIVE',
];

export const getLocationSubscriptionStatus = (location: Location): LocationSubscriptionStatus => {
  const individual = location.subscriptionStatus || 'ACTIVE';
  const account = location.venueAccountStatus;
  if (!account) return individual;
  return LOCATION_SUBSCRIPTION_STATUS_SEVERITY.indexOf(account) <
    LOCATION_SUBSCRIPTION_STATUS_SEVERITY.indexOf(individual)
    ? account
    : individual;
};

const matchesBooleanFilter = (value: boolean | undefined, filter: LocationBooleanFilter) => {
  if (filter === 'ALL') return true;
  return filter === 'YES' ? value === true : value !== true;
};

const matchesDueFilter = (dueDay: number | null, filter: LocationDueFilter) =>
  filter === 'ALL' ||
  (filter === 'NO_DUE' && dueDay === null) ||
  (filter === '1_7' && dueDay !== null && dueDay >= 1 && dueDay <= 7) ||
  (filter === '8_14' && dueDay !== null && dueDay >= 8 && dueDay <= 14) ||
  (filter === '15_21' && dueDay !== null && dueDay >= 15 && dueDay <= 21) ||
  (filter === '22_28' && dueDay !== null && dueDay >= 22 && dueDay <= 28);

const matchesMonthlyFeeFilter = (monthlyFeeCents: number | undefined, filter: LocationMonthlyFeeFilter) => {
  const fee = monthlyFeeCents || 0;
  if (filter === 'ALL') return true;
  if (filter === 'NO_FEE') return fee <= 0;
  if (filter === 'UP_TO_100') return fee > 0 && fee <= 10000;
  if (filter === '100_300') return fee > 10000 && fee <= 30000;
  return fee > 30000;
};

export const getLocationCommercialIssues = (location: Location): string[] => {
  const issues: string[] = [];
  const publicationStatus = getLocationPublicationStatus(location);
  const subscriptionStatus = location.subscriptionStatus || 'ACTIVE';

  if (location.isActive !== true) issues.push('inativa');
  if (location.isVerified !== true) issues.push('não verificada');
  if (publicationStatus !== 'PUBLISHED') issues.push('não publicada');
  // #4110: os dois eixos são independentes (conta comercial vs. mensalidade
  // individual) e podem estar irregulares ao mesmo tempo — `else if` escondia
  // "mensalidade irregular" sempre que a conta comercial (congelada) estava
  // ACTIVE, mesmo com o cron tendo suspendido a quadra.
  if (location.venueAccountId && !['TRIAL', 'ACTIVE'].includes(location.venueAccountStatus || 'ACTIVE')) {
    issues.push('conta comercial irregular');
  }
  if (!['TRIAL', 'ACTIVE'].includes(subscriptionStatus)) {
    issues.push('mensalidade irregular');
  }
  if ((location.fieldCount || 0) <= 0) issues.push('sem quadras cadastradas');
  if (location.hasActiveFields === false) issues.push('sem quadras ativas');
  if (!location.monthlyFeeCents || location.monthlyFeeCents <= 0) issues.push('sem mensalidade');
  if (!location.billingDueDay) issues.push('sem vencimento');
  if (!location.city || !location.state) issues.push('endereço incompleto');

  return issues;
};

export const getLocationQualityChecklist = (
  location: Location,
  fields: Field[] = [],
  photos: string[] = [],
): LocationQualityChecklistItem[] => {
  const activeFields = fields.filter((field) => field.isActive !== false);
  const hasFieldRegistry = fields.length > 0 || (location.fieldCount || 0) > 0;
  const hasActiveFieldRegistry = activeFields.length > 0 || location.hasActiveFields === true;
  const hasPricedField = activeFields.some((field) =>
    typeof field.hourlyPrice === 'number' && field.hourlyPrice > 0,
  );
  const hasCompleteFieldDetails = activeFields.length > 0 && activeFields.every((field) => {
    const hasPlayersPerTeam = typeof field.playersPerTeam === 'number' &&
      field.playersPerTeam >= 3 &&
      field.playersPerTeam <= 11;
    const hasMinBooking = typeof field.minBookingMinutes === 'number' &&
      field.minBookingMinutes >= 30 &&
      field.minBookingMinutes <= 240 &&
      field.minBookingMinutes % 30 === 0;
    return hasPlayersPerTeam &&
      hasMinBooking &&
      Boolean(field.surface?.trim()) &&
      Boolean(field.dimensions?.trim()) &&
      Boolean(field.rules?.trim()) &&
      Boolean(field.amenities?.length || field.isCovered);
  });
  const hasContact = Boolean(location.phone || location.whatsapp || location.website || location.instagram);
  const hasAddress = Boolean(location.address && location.city && location.state);
  const hasGeolocation = typeof location.latitude === 'number' &&
    Number.isFinite(location.latitude) &&
    typeof location.longitude === 'number' &&
    Number.isFinite(location.longitude);
  const hasOperatingHours = Boolean(
    location.openingTime &&
    location.closingTime &&
    location.openingTime !== location.closingTime &&
    location.operatingDays?.length &&
    typeof location.minGameDurationMinutes === 'number' &&
    location.minGameDurationMinutes >= 30,
  );
  const hasAmenities = getLocationAmenitySet(location).size > 0;
  const publicationStatus = getLocationPublicationStatus(location);
  const subscriptionStatus = getLocationSubscriptionStatus(location);

  return [
    {
      id: 'identity',
      label: 'Identidade e descrição',
      description: 'Nome, descrição e contexto ajudam o usuário a reconhecer a quadra.',
      complete: Boolean(location.name?.trim() && location.description?.trim()),
      actionLabel: 'Completar nome e descrição',
    },
    {
      id: 'address',
      label: 'Endereço completo',
      description: 'Endereço, cidade e UF são obrigatórios para descoberta e navegação.',
      complete: hasAddress,
      actionLabel: 'Completar endereço',
    },
    {
      id: 'contact',
      label: 'Contato do local',
      description: 'Telefone, WhatsApp, site ou Instagram reduzem atrito operacional.',
      complete: hasContact,
      actionLabel: 'Adicionar contato',
    },
    {
      id: 'geolocation',
      label: 'Ponto no mapa',
      description: 'Latitude e longitude evitam seleção incorreta e melhoram descoberta por proximidade.',
      complete: hasGeolocation,
      actionLabel: 'Capturar localização',
    },
    {
      id: 'operating-hours',
      label: 'Horários de funcionamento',
      description: 'Dias, abertura, fechamento e duração mínima precisam estar claros para reservas.',
      complete: hasOperatingHours,
      actionLabel: 'Definir horários',
    },
    {
      id: 'photos',
      label: 'Fotos reais',
      description: 'Pelo menos uma foto evita cadastro genérico e melhora confiança.',
      complete: photos.length > 0,
      actionLabel: 'Adicionar fotos',
    },
    {
      id: 'fields',
      label: 'Campos cadastrados',
      description: 'A unidade precisa ter campos/quadras operacionais associados.',
      complete: hasFieldRegistry,
      actionLabel: 'Cadastrar campos',
    },
    {
      id: 'active-fields',
      label: 'Campos ativos',
      description: 'Ao menos um campo ativo deve estar disponível para seleção.',
      complete: hasActiveFieldRegistry,
      actionLabel: 'Ativar campo',
    },
    {
      id: 'pricing',
      label: 'Preço por campo',
      description: 'Preço/hora preenchido habilita comparação e filtros comerciais.',
      complete: hasPricedField,
      actionLabel: 'Definir preços',
    },
    {
      id: 'field-details',
      label: 'Detalhes operacionais dos campos',
      description: 'Capacidade, superfície, dimensões, duração, regras e comodidades por campo precisam estar completos.',
      complete: hasCompleteFieldDetails,
      actionLabel: 'Completar detalhes dos campos',
    },
    {
      id: 'amenities',
      label: 'Comodidades',
      description: 'Banheiro, estacionamento, churrasqueira e similares melhoram filtros.',
      complete: hasAmenities,
      actionLabel: 'Marcar comodidades',
    },
    {
      id: 'commercial',
      label: 'Publicação e mensalidade',
      description: 'Publicação, verificação, atividade e mensalidade precisam estar válidas.',
      complete: location.isActive === true &&
        location.isVerified === true &&
        publicationStatus === 'PUBLISHED' &&
        ['TRIAL', 'ACTIVE'].includes(subscriptionStatus) &&
        Boolean(location.monthlyFeeCents && location.monthlyFeeCents > 0) &&
        Boolean(location.billingDueDay),
      actionLabel: 'Regularizar publicação',
    },
  ];
};

// ---------------------------------------------------------------------------
// Geografia (Estado → Cidade → Bairro) e atalhos rápidos
// ---------------------------------------------------------------------------

export const getLocationUf = (location: Pick<Location, 'state'>) => normalizeUf(location.state);

export const getLocationCityName = (location: Pick<Location, 'city'>) => (location.city ?? '').trim();

export const getLocationNeighborhood = (location: Pick<Location, 'neighborhood' | 'district'>) =>
  (location.neighborhood || location.district || '').trim();

/** Chave de comparação (sem acento/caixa) usada por cidade e bairro. */
export const geoKey = (value?: string | null) => normalizeVenueText(value);

const hasCoordinates = (location: Pick<Location, 'latitude' | 'longitude'>) =>
  typeof location.latitude === 'number' && Number.isFinite(location.latitude) &&
  typeof location.longitude === 'number' && Number.isFinite(location.longitude) &&
  !(location.latitude === 0 && location.longitude === 0);

/** Rascunho importado: DRAFT e ainda não verificado (entra pelo importador de quadras). */
export const isImportedDraft = (location: Location) =>
  getLocationPublicationStatus(location) === 'DRAFT' && location.isVerified !== true;

export const matchesQuickFilter = (location: Location, filter: ManageQuickFilter) => {
  switch (filter) {
    case 'DRAFT_IMPORTED': return isImportedDraft(location);
    case 'UNVERIFIED': return location.isVerified !== true;
    case 'NO_COORDINATES': return !hasCoordinates(location);
    case 'NO_PHONE': return !location.phone?.trim();
    default: return true;
  }
};

export type ManageGeoDimension = 'state' | 'city' | 'neighborhood';

const includesKey = (selected: readonly string[], value: string) => {
  if (selected.length === 0) return true;
  const key = geoKey(value);
  return selected.some((item) => geoKey(item) === key);
};

export const matchesGeoFilters = (
  location: Location,
  filters: Pick<ManageLocationFilterState, 'stateFilters' | 'cityFilters' | 'neighborhoodFilters'>,
  skip: readonly ManageGeoDimension[] = [],
) =>
  (skip.includes('state') || filters.stateFilters.length === 0 ||
    filters.stateFilters.some((uf) => normalizeUf(uf) === getLocationUf(location))) &&
  (skip.includes('city') || includesKey(filters.cityFilters, getLocationCityName(location))) &&
  (skip.includes('neighborhood') || includesKey(filters.neighborhoodFilters, getLocationNeighborhood(location)));

/** Campos extras pesquisáveis só no admin: telefone, id e dono. */
const adminSearchExtras = (location: Location) => [
  location.id,
  location.ownerId,
  location.phone,
  location.whatsapp,
];

/**
 * Aplica todos os filtros. `skipGeo` ignora dimensões geográficas — usado para
 * montar as contagens em cascata (cada faceta ignora o próprio filtro).
 */
export const locationMatchesManageFilters = (
  location: Location,
  filters: ManageLocationFilterState,
  skipGeo: readonly ManageGeoDimension[] = [],
) => {
  const ownerQuery = filters.ownerFilter.trim().toLowerCase();
  const dueDay = location.billingDueDay ?? null;

  return locationMatchesVenueQuery(location, filters.searchQuery, adminSearchExtras(location)) &&
    matchesGeoFilters(location, filters, skipGeo) &&
    (filters.quickFilters ?? []).every((quick) => matchesQuickFilter(location, quick)) &&
    (filters.publicationFilter === 'ALL' || getLocationPublicationStatus(location) === filters.publicationFilter) &&
    (filters.subscriptionFilter === 'ALL' || getLocationSubscriptionStatus(location) === filters.subscriptionFilter) &&
    (filters.typeFilter === 'ALL' || location.fieldType === filters.typeFilter || location.primaryFieldType === filters.typeFilter) &&
    (!ownerQuery || location.ownerId?.toLowerCase().includes(ownerQuery)) &&
    matchesDueFilter(dueDay, filters.dueFilter) &&
    matchesBooleanFilter(location.isVerified, filters.verifiedFilter) &&
    matchesBooleanFilter(location.isActive, filters.activeFilter) &&
    matchesBooleanFilter(location.hasActiveFields, filters.activeFieldsFilter) &&
    matchesMonthlyFeeFilter(location.monthlyFeeCents, filters.monthlyFeeFilter) &&
    locationHasAmenities(location, filters.amenityFilters) &&
    (!filters.openNowFilter ||
      filters.openNowFilter === 'ALL' ||
      matchesBooleanFilter(isLocationOpenNowEnhanced(location), filters.openNowFilter)) &&
    (!filters.coveredFilter ||
      filters.coveredFilter === 'ALL' ||
      matchesBooleanFilter(location.hasCoveredField, filters.coveredFilter)) &&
    (!(filters.surfaceFilters && filters.surfaceFilters.length > 0) ||
      filters.surfaceFilters.some((sf) => (location.activeFieldSurfaces || []).includes(sf)));
};

import { useCallback, useRef, useState } from 'react';
import { useToast } from '../contexts/ToastContext';
import type { Location } from '../types/location';
import { createLogger } from '../utils/logger';
import { getFirestoreErrorMessage } from '../utils/firebaseErrors';

const logger = createLogger('useCommunityVenueIntelligence');

export const COMMUNITY_SUPPORT_EMAIL = 'contato@techfernandes.com.br';

export type CommunityVenueStatus = 'COMMUNITY_DRAFT' | 'COMMUNITY_VERIFIED' | 'OFFICIAL';
export type VenueModality = 'SOCIETY' | 'FUTSAL' | 'CAMPO' | 'AREIA' | 'OUTROS';
export type PriceTimeSlot = 'WEEKDAY_DAY' | 'WEEKDAY_NIGHT' | 'WEEKEND';
export type ContributorTier = 'OLHEIRO' | 'BOLEIRO_VERIFICADO' | 'CURADOR' | 'EMBAIXADOR';
export type CrossValidationAttribute =
  | 'price'
  | 'surface'
  | 'lighting'
  | 'cover'
  | 'parking'
  | 'showers'
  | 'hours'
  | 'whatsapp'
  | 'operational_status';
export type CrossValidationVote = 'CONFIRM' | 'REJECT';
export type OwnershipClaimRole = 'OWNER' | 'MANAGER' | 'PARTNER' | 'AUTHORIZED_REPRESENTATIVE';
export type OwnershipClaimStatus = 'PENDING_REVIEW' | 'CONTACTED' | 'APPROVED' | 'REJECTED';
export type PricingConfidenceLevel = 'HIGH' | 'MEDIUM' | 'LOW';

export const VENUE_MODALITY_LABELS: Record<VenueModality, string> = {
  SOCIETY: 'Society',
  FUTSAL: 'Futsal',
  CAMPO: 'Campo',
  AREIA: 'Areia',
  OUTROS: 'Outros',
};

export const PRICE_TIME_SLOT_LABELS: Record<PriceTimeSlot, string> = {
  WEEKDAY_DAY: 'Dia útil (dia)',
  WEEKDAY_NIGHT: 'Dia útil (noite)',
  WEEKEND: 'Fim de semana',
};

export const CONTRIBUTOR_TIER_LABELS: Record<ContributorTier, string> = {
  OLHEIRO: 'Olheiro',
  BOLEIRO_VERIFICADO: 'Boleiro Verificado',
  CURADOR: 'Curador',
  EMBAIXADOR: 'Embaixador',
};

export const CROSS_VALIDATION_ATTRIBUTE_LABELS: Record<CrossValidationAttribute, string> = {
  price: 'Preço',
  surface: 'Piso',
  lighting: 'Iluminação',
  cover: 'Cobertura',
  parking: 'Estacionamento',
  showers: 'Chuveiro / Vestiário',
  hours: 'Horário',
  whatsapp: 'WhatsApp',
  operational_status: 'Funcionamento',
};

export const OWNERSHIP_CLAIM_ROLE_LABELS: Record<OwnershipClaimRole, string> = {
  OWNER: 'Proprietário(a)',
  MANAGER: 'Gerente',
  PARTNER: 'Sócio(a)',
  AUTHORIZED_REPRESENTATIVE: 'Representante autorizado',
};

export const COMMUNITY_STATUS_LABELS: Record<CommunityVenueStatus, string> = {
  COMMUNITY_DRAFT: 'Rascunho comunitário',
  COMMUNITY_VERIFIED: 'Verificada pela comunidade',
  OFFICIAL: 'Quadra oficial',
};

export const CONFIDENCE_LEVEL_LABELS: Record<PricingConfidenceLevel, string> = {
  HIGH: 'Alta confiança',
  MEDIUM: 'Média confiança',
  LOW: 'Baixa confiança',
};

export interface ContributorStatsSummary {
  uid?: string;
  displayName?: string;
  photoUrl?: string | null;
  tier: ContributorTier;
  points: number;
  trustScore: number;
  accuracyRate?: number;
  venuesCreated?: number;
  pricesReported?: number;
  validationsCount?: number;
}

export interface ModalityPricingSummary {
  medianHourly: number | null;
  minHourly: number | null;
  maxHourly: number | null;
  medianPerPlayer?: number | null;
  sampleCount: number;
  outlierCount?: number;
}

export interface CommunityPricingSummary {
  medianHourly: number | null;
  minHourly: number | null;
  maxHourly: number | null;
  medianPerPlayer: number | null;
  confidenceScore: number;
  confidenceLevel: PricingConfidenceLevel;
  sampleCount: number;
  outlierCount: number;
  byModality: Partial<Record<VenueModality, ModalityPricingSummary>>;
  updatedAt: string | Date | null;
}

export interface DuplicateVenueCandidate {
  locationId: string;
  name: string;
  city: string;
  state: string;
  address?: string | null;
  distanceMeters?: number | null;
  nameSimilarity: number;
  reason: string;
}

export interface CreateCommunityLocationRequest {
  name: string;
  city: string;
  state: string;
  address?: string;
  neighborhood?: string;
  modalities?: VenueModality[];
  latitude?: number;
  longitude?: number;
  initialHourlyPrice?: number;
  hasLighting?: boolean;
  hasCover?: boolean;
  hasParking?: boolean;
  hasShowers?: boolean;
  whatsapp?: string;
  notes?: string;
  confirmNotDuplicate?: boolean;
}

export interface CreateCommunityLocationResponse {
  created: boolean;
  duplicateFound: boolean;
  locationId: string | null;
  communityStatus: CommunityVenueStatus | null;
  duplicateCandidates: DuplicateVenueCandidate[];
  contributorStats?: ContributorStatsSummary | null;
}

export interface SubmitLocationPriceReportRequest {
  locationId: string;
  modality: VenueModality;
  timeSlot: PriceTimeSlot;
  hourlyPrice?: number;
  perPlayerPrice?: number;
  playersEstimate?: number;
  notes?: string;
}

export interface SubmitLocationPriceReportResponse {
  reportId: string;
  locationId: string;
  hasCheckinEvidence: boolean;
  weight: number;
  communityPricing: CommunityPricingSummary | null;
  communityIntelligenceScore: number;
  freshnessScore: number;
  pointsAwarded: number;
  contributorStats?: ContributorStatsSummary | null;
}

export interface SubmitLocationCrossValidationRequest {
  locationId: string;
  attribute: CrossValidationAttribute;
  vote: CrossValidationVote;
  suggestedValue?: string | number | boolean;
  notes?: string;
}

export interface SubmitLocationCrossValidationResponse {
  validationId: string;
  locationId: string;
  attribute: CrossValidationAttribute;
  vote: CrossValidationVote;
  hasCheckinEvidence: boolean;
  hasScheduledGameSignal: boolean;
  weight: number;
  confirmWeight: number;
  rejectWeight: number;
  consensusStatus: string;
  appliedFieldUpdate: boolean;
  promotedToVerified: boolean;
  communityStatus: CommunityVenueStatus | null;
  communityIntelligenceScore: number;
  freshnessScore: number;
  pointsAwarded: number;
  contributorStats?: ContributorStatsSummary | null;
}

export interface RankedVenueEntry {
  locationId: string;
  name: string;
  city: string;
  state: string;
  neighborhood?: string | null;
  communityStatus?: CommunityVenueStatus | null;
  communityIntelligenceScore?: number;
  intelligenceScore?: number;
  profileCompletenessScore?: number;
  freshnessScore?: number;
  sampleCount?: number;
  contributorsCount?: number;
  medianHourly?: number | null;
  missingFields?: string[];
}

export interface GetVenueIntelligenceRankingsRequest {
  city?: string;
  state?: string;
  limit?: number;
}

export interface GetVenueIntelligenceRankingsResponse {
  topContributors: ContributorStatsSummary[];
  topVenues: RankedVenueEntry[];
  venuesNeedingHelp: RankedVenueEntry[];
  generatedAtIso: string;
}

export interface SubmitLocationOwnershipClaimRequest {
  locationId: string;
  ownerName: string;
  role: OwnershipClaimRole;
  phone: string;
  email: string;
  cnpj?: string;
  proofNote?: string;
}

export interface OwnershipTractionSnapshot {
  gamesCount: number;
  reviewsCount: number;
  contributorsCount: number;
  intelligenceScore: number;
}

export interface SubmitLocationOwnershipClaimResponse {
  claimId: string;
  locationId: string;
  status: OwnershipClaimStatus;
  tractionSnapshot: OwnershipTractionSnapshot;
  supportEmail: string;
  contactSummary: string;
  mailtoUrl: string;
  whatsappUrl: string;
}

export interface LocationIntelligenceFields {
  communityStatus: CommunityVenueStatus | null;
  communityPricing: CommunityPricingSummary | null;
  communityIntelligenceScore: number;
  freshnessScore: number;
  communityContributorsCount: number;
  communityValidationsCount: number;
  hasActiveOwnershipClaim: boolean;
}

function asNumber(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function asDateValue(value: unknown): string | Date | null {
  if (!value) return null;
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value;
  if (typeof value === 'string') return value;
  if (
    typeof value === 'object' &&
    'toDate' in value &&
    typeof (value as { toDate?: unknown }).toDate === 'function'
  ) {
    const parsed = (value as { toDate: () => Date }).toDate();
    return parsed instanceof Date && !Number.isNaN(parsed.getTime()) ? parsed : null;
  }
  return null;
}

function inferConfidenceLevel(score: number, sampleCount: number): PricingConfidenceLevel {
  if (score >= 70 || sampleCount >= 6) return 'HIGH';
  if (score >= 40 || sampleCount >= 3) return 'MEDIUM';
  return 'LOW';
}

export function normalizeCommunityPricing(raw: unknown): CommunityPricingSummary | null {
  if (!raw || typeof raw !== 'object') return null;
  const obj = raw as Record<string, unknown>;
  const medianHourly = asNumber(obj.medianHourly ?? obj.median_hourly);
  const minHourly = asNumber(obj.minHourly ?? obj.min_hourly);
  const maxHourly = asNumber(obj.maxHourly ?? obj.max_hourly);
  const medianPerPlayer = asNumber(obj.medianPerPlayer ?? obj.median_per_player);
  const sampleCount = asNumber(obj.sampleCount ?? obj.sample_count) ?? 0;
  const outlierCount = asNumber(obj.outlierCount ?? obj.outlier_count) ?? 0;
  const confidenceScore = Math.min(
    100,
    Math.max(0, Math.round(asNumber(obj.confidenceScore ?? obj.confidence_score) ?? 0)),
  );
  const rawLevel = obj.confidenceLevel ?? obj.confidence_level;
  const confidenceLevel: PricingConfidenceLevel =
    rawLevel === 'HIGH' || rawLevel === 'MEDIUM' || rawLevel === 'LOW'
      ? rawLevel
      : inferConfidenceLevel(confidenceScore, sampleCount);

  const rawByModality = obj.byModality ?? obj.by_modality;
  const byModality: Partial<Record<VenueModality, ModalityPricingSummary>> = {};
  if (rawByModality && typeof rawByModality === 'object') {
    for (const [key, entry] of Object.entries(rawByModality as Record<string, unknown>)) {
      const upperKey = key.toUpperCase() as VenueModality;
      if (!(upperKey in VENUE_MODALITY_LABELS) || !entry || typeof entry !== 'object') continue;
      const e = entry as Record<string, unknown>;
      byModality[upperKey] = {
        medianHourly: asNumber(e.medianHourly ?? e.median_hourly),
        minHourly: asNumber(e.minHourly ?? e.min_hourly),
        maxHourly: asNumber(e.maxHourly ?? e.max_hourly),
        medianPerPlayer: asNumber(e.medianPerPlayer ?? e.median_per_player),
        sampleCount: asNumber(e.sampleCount ?? e.sample_count) ?? 0,
        outlierCount: asNumber(e.outlierCount ?? e.outlier_count) ?? 0,
      };
    }
  }

  if (sampleCount === 0 && medianHourly === null && Object.keys(byModality).length === 0) {
    return null;
  }

  return {
    medianHourly,
    minHourly,
    maxHourly,
    medianPerPlayer,
    confidenceScore,
    confidenceLevel,
    sampleCount,
    outlierCount,
    byModality,
    updatedAt: asDateValue(obj.updatedAt ?? obj.updated_at),
  };
}

export function readLocationIntelligence(location: Location): LocationIntelligenceFields {
  const raw = location as unknown as Record<string, unknown>;
  const rawStatus = raw.communityStatus ?? raw.community_status;
  const communityStatus: CommunityVenueStatus | null =
    rawStatus === 'COMMUNITY_DRAFT' || rawStatus === 'COMMUNITY_VERIFIED' || rawStatus === 'OFFICIAL'
      ? rawStatus
      : null;

  return {
    communityStatus,
    communityPricing: normalizeCommunityPricing(raw.communityPricing ?? raw.community_pricing),
    communityIntelligenceScore: Math.min(
      100,
      Math.max(0, Math.round(asNumber(raw.communityIntelligenceScore ?? raw.community_intelligence_score) ?? 0)),
    ),
    freshnessScore: Math.min(
      100,
      Math.max(0, Math.round(asNumber(raw.freshnessScore ?? raw.freshness_score) ?? 0)),
    ),
    communityContributorsCount: Math.max(
      0,
      Math.round(asNumber(raw.communityContributorsCount ?? raw.community_contributors_count) ?? 0),
    ),
    communityValidationsCount: Math.max(
      0,
      Math.round(asNumber(raw.communityValidationsCount ?? raw.community_validations_count) ?? 0),
    ),
    hasActiveOwnershipClaim: Boolean(raw.hasActiveOwnershipClaim ?? raw.has_active_ownership_claim),
  };
}

export function buildOwnerClaimSummaryText(params: {
  locationName: string;
  locationId: string;
  traction: OwnershipTractionSnapshot;
  ownerName?: string;
  phone?: string;
}): string {
  const lines = [
    `Olá, equipe Futeba dos Parças!`,
    `Gostaria de reivindicar a gestão da quadra "${params.locationName}" (ID: ${params.locationId}).`,
    `Dados atuais no app: ${params.traction.gamesCount} jogos, ${params.traction.reviewsCount} avaliações, ${params.traction.contributorsCount} contribuidores, score de inteligência ${params.traction.intelligenceScore}/100.`,
  ];
  if (params.ownerName?.trim()) lines.push(`Responsável: ${params.ownerName.trim()}`);
  if (params.phone?.trim()) lines.push(`Contato/WhatsApp: ${params.phone.trim()}`);
  return lines.join('\n');
}

export function buildOwnerClaimMailtoUrl(params: {
  locationName: string;
  locationId: string;
  traction: OwnershipTractionSnapshot;
  ownerName?: string;
  phone?: string;
}): string {
  const subject = `Reivindicação de quadra: ${params.locationName}`;
  const body = buildOwnerClaimSummaryText(params);
  return `mailto:${COMMUNITY_SUPPORT_EMAIL}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(body)}`;
}

export function buildOwnerClaimWhatsappUrl(params: {
  locationName: string;
  locationId: string;
  traction: OwnershipTractionSnapshot;
  ownerName?: string;
  phone?: string;
}): string {
  const message = buildOwnerClaimSummaryText(params);
  return `https://wa.me/?text=${encodeURIComponent(message)}`;
}

async function invokeCallable<TReq, TRes>(name: string, payload: TReq): Promise<TRes> {
  const [{ httpsCallable }, { functions }] = await Promise.all([
    import('firebase/functions'),
    import('../services/firebaseFunctions'),
  ]);
  const callable = httpsCallable<TReq, TRes>(functions, name);
  const response = await callable(payload);
  return response.data;
}

export interface UseCommunityVenueIntelligenceReturn {
  loading: boolean;
  error: string | null;
  clearError: () => void;
  actionLoading: {
    createLocation: boolean;
    reportPrice: boolean;
    crossValidate: boolean;
    fetchRankings: boolean;
    submitClaim: boolean;
  };
  createCommunityLocation: (
    payload: CreateCommunityLocationRequest,
  ) => Promise<CreateCommunityLocationResponse | null>;
  submitLocationPriceReport: (
    payload: SubmitLocationPriceReportRequest,
  ) => Promise<SubmitLocationPriceReportResponse | null>;
  submitLocationCrossValidation: (
    payload: SubmitLocationCrossValidationRequest,
  ) => Promise<SubmitLocationCrossValidationResponse | null>;
  getVenueIntelligenceRankings: (
    payload?: GetVenueIntelligenceRankingsRequest,
  ) => Promise<GetVenueIntelligenceRankingsResponse | null>;
  submitLocationOwnershipClaim: (
    payload: SubmitLocationOwnershipClaimRequest,
  ) => Promise<SubmitLocationOwnershipClaimResponse | null>;
}

export function useCommunityVenueIntelligence(): UseCommunityVenueIntelligenceReturn {
  const { showError } = useToast();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;

  const [error, setError] = useState<string | null>(null);
  const [actionLoading, setActionLoading] = useState({
    createLocation: false,
    reportPrice: false,
    crossValidate: false,
    fetchRankings: false,
    submitClaim: false,
  });

  const clearError = useCallback(() => setError(null), []);

  const runAction = useCallback(async <TReq, TRes>(
    key: keyof typeof actionLoading,
    callableName: string,
    payload: TReq,
    fallbackErrorMessage: string,
  ): Promise<TRes | null> => {
    setError(null);
    setActionLoading((prev) => ({ ...prev, [key]: true }));
    try {
      return await invokeCallable<TReq, TRes>(callableName, payload);
    } catch (err) {
      logger.error(`${callableName} failed`, err);
      const message = getFirestoreErrorMessage(err) || fallbackErrorMessage;
      setError(message);
      showErrorRef.current(message);
      return null;
    } finally {
      setActionLoading((prev) => ({ ...prev, [key]: false }));
    }
  }, []);

  const createCommunityLocation = useCallback(
    (payload: CreateCommunityLocationRequest) =>
      runAction<CreateCommunityLocationRequest, CreateCommunityLocationResponse>(
        'createLocation',
        'createCommunityLocation',
        payload,
        'Não foi possível cadastrar a quadra agora. Tente novamente.',
      ),
    [runAction],
  );

  const submitLocationPriceReport = useCallback(
    (payload: SubmitLocationPriceReportRequest) =>
      runAction<SubmitLocationPriceReportRequest, SubmitLocationPriceReportResponse>(
        'reportPrice',
        'submitLocationPriceReport',
        payload,
        'Não foi possível enviar o relato de preço. Tente novamente.',
      ),
    [runAction],
  );

  const submitLocationCrossValidation = useCallback(
    (payload: SubmitLocationCrossValidationRequest) =>
      runAction<SubmitLocationCrossValidationRequest, SubmitLocationCrossValidationResponse>(
        'crossValidate',
        'submitLocationCrossValidation',
        payload,
        'Não foi possível registrar sua validação. Tente novamente.',
      ),
    [runAction],
  );

  const getVenueIntelligenceRankings = useCallback(
    (payload: GetVenueIntelligenceRankingsRequest = {}) =>
      runAction<GetVenueIntelligenceRankingsRequest, GetVenueIntelligenceRankingsResponse>(
        'fetchRankings',
        'getVenueIntelligenceRankings',
        payload,
        'Não foi possível carregar os rankings da comunidade.',
      ),
    [runAction],
  );

  const submitLocationOwnershipClaim = useCallback(
    (payload: SubmitLocationOwnershipClaimRequest) =>
      runAction<SubmitLocationOwnershipClaimRequest, SubmitLocationOwnershipClaimResponse>(
        'submitClaim',
        'submitLocationOwnershipClaim',
        payload,
        'Não foi possível enviar sua reivindicação de propriedade.',
      ),
    [runAction],
  );

  const loading =
    actionLoading.createLocation ||
    actionLoading.reportPrice ||
    actionLoading.crossValidate ||
    actionLoading.fetchRankings ||
    actionLoading.submitClaim;

  return {
    loading,
    error,
    clearError,
    actionLoading,
    createCommunityLocation,
    submitLocationPriceReport,
    submitLocationCrossValidation,
    getVenueIntelligenceRankings,
    submitLocationOwnershipClaim,
  };
}

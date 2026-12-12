import React, { useEffect, useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Collapse,
  Divider,
  LinearProgress,
  Paper,
  Stack,
  TextField,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  AutoFixHigh as ContributeIcon,
  Check as ApproveIcon,
  CheckCircle as FreshIcon,
  Close as RejectIcon,
  ExpandLess as CollapseIcon,
  ExpandMore as ExpandIcon,
  HowToVote as VoteIcon,
  ThumbDownOffAlt as ThumbDownIcon,
  ThumbUpOffAlt as ThumbUpIcon,
  VerifiedUser as VerifiedCheckinIcon,
  WarningAmber as AgingIcon,
} from '@mui/icons-material';
import {
  collection,
  limit,
  onSnapshot,
  query,
  where,
} from 'firebase/firestore';
import { useTranslation } from 'react-i18next';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import {
  reviewLocationCorrection,
  submitLocationQuickContribution,
  verifyLocationFreshness,
  voteLocationCorrection,
} from '../../services/cloudFunctions';
import { db } from '../../services/firebase';
import {
  AMENITY_LABELS,
  Location,
  LocationCorrectionReport,
  RainPolicy,
} from '../../types/location';
import { RAIN_POLICY_LABELS } from '../../utils/locationEnhancements';
import { createLogger } from '../../utils/logger';

const logger = createLogger('LocationCommunityHub');

const QUICK_AMENITY_KEYS = [
  'parking',
  'locker_room',
  'shower',
  'bbq',
  'bar',
  'wifi',
  'lighting',
  'covered',
] as const;

const RAIN_POLICY_OPTIONS: RainPolicy[] = [
  'COVERED',
  'FREE_RESCHEDULE',
  'CREDIT',
  'NO_REFUND',
];

const FIELD_KEY_LABELS: Record<string, string> = {
  whatsapp: 'WhatsApp',
  phone: 'Telefone',
  opening_time: 'Horário de abertura',
  closing_time: 'Horário de fechamento',
  rain_policy: 'Política de chuva',
  allowed_footwear: 'Calçado permitido',
  ball_provided: 'Bola fornecida',
  bibs_provided: 'Coletes fornecidos',
  instagram: 'Instagram',
  website: 'Site',
  amenities: 'Comodidades',
  cep: 'CEP',
  neighborhood: 'Bairro',
  district: 'Região/Bairro',
  address: 'Endereço',
  description: 'Descrição',
  is_active: 'Funcionamento',
  name: 'Nome',
};

interface LocationCommunityHubProps {
  location: Location;
  canEdit: boolean;
}

function toDateSafe(value: unknown): Date | null {
  if (!value) return null;
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value;
  if (typeof value === 'object' && 'toDate' in value && typeof (value as { toDate?: unknown }).toDate === 'function') {
    const parsed = (value as { toDate: () => Date }).toDate();
    return parsed instanceof Date && !Number.isNaN(parsed.getTime()) ? parsed : null;
  }
  return null;
}

function mapCorrectionDoc(
  id: string,
  locationId: string,
  raw: Record<string, unknown>,
): LocationCorrectionReport {
  const rawVoters = raw.voters && typeof raw.voters === 'object'
    ? (raw.voters as Record<string, { vote?: string; weight?: number; has_checkin_evidence?: boolean }>)
    : {};
  const voters: LocationCorrectionReport['voters'] = {};
  for (const [uid, entry] of Object.entries(rawVoters)) {
    if (entry && (entry.vote === 'CONFIRM' || entry.vote === 'REJECT')) {
      voters[uid] = {
        vote: entry.vote,
        weight: typeof entry.weight === 'number' ? entry.weight : 1,
        hasCheckinEvidence: entry.has_checkin_evidence === true,
      };
    }
  }

  return {
    id,
    locationId,
    reporterUserId: String(raw.reporter_user_id || raw.reporterUserId || ''),
    fieldKey: String(raw.field_key || raw.fieldKey || ''),
    suggestedValue: String(raw.suggested_value || raw.suggestedValue || ''),
    notes: typeof raw.notes === 'string' ? raw.notes : null,
    hasCheckinEvidence: raw.has_checkin_evidence === true || raw.hasCheckinEvidence === true,
    confirmWeight: typeof raw.confirm_weight === 'number' ? raw.confirm_weight : 0,
    rejectWeight: typeof raw.reject_weight === 'number' ? raw.reject_weight : 0,
    confirmCount: typeof raw.confirm_count === 'number' ? raw.confirm_count : 0,
    rejectCount: typeof raw.reject_count === 'number' ? raw.reject_count : 0,
    voters,
    status: (raw.status as LocationCorrectionReport['status']) || 'PENDING',
    createdAt: toDateSafe(raw.created_at),
  };
}

export const LocationCommunityHub: React.FC<LocationCommunityHubProps> = ({
  location,
  canEdit,
}) => {
  const theme = useTheme();
  const { t } = useTranslation();
  const { user } = useAuth();
  const { showSuccess, showError } = useToast();

  const [verifying, setVerifying] = useState(false);
  const [verifiedLocally, setVerifiedLocally] = useState(false);
  const [localVerifiedCount, setLocalVerifiedCount] = useState<number | null>(null);

  const [contributeOpen, setContributeOpen] = useState(false);
  const [rainPolicyDraft, setRainPolicyDraft] = useState<RainPolicy | ''>('');
  const [ballDraft, setBallDraft] = useState<boolean | null>(null);
  const [bibsDraft, setBibsDraft] = useState<boolean | null>(null);
  const [whatsappDraft, setWhatsappDraft] = useState('');
  const [instagramDraft, setInstagramDraft] = useState('');
  const [amenitiesDraft, setAmenitiesDraft] = useState<string[]>([]);
  const [submittingQuick, setSubmittingQuick] = useState(false);

  const [pendingReports, setPendingReports] = useState<LocationCorrectionReport[]>([]);
  const [reportsLoading, setReportsLoading] = useState(false);
  const [reportsError, setReportsError] = useState<string | null>(null);
  const [busyReportId, setBusyReportId] = useState<string | null>(null);

  useEffect(() => {
    if (!user?.id || !location.id) {
      setPendingReports([]);
      setReportsLoading(false);
      setReportsError(null);
      return undefined;
    }

    setReportsLoading(true);
    setReportsError(null);
    const reportsQuery = query(
      collection(db, 'locations', location.id, 'correction_reports'),
      where('status', '==', 'PENDING'),
      limit(15),
    );

    const unsubscribe = onSnapshot(
      reportsQuery,
      (snap) => {
        const mapped = snap.docs
          .map((d) => mapCorrectionDoc(d.id, location.id, d.data() as Record<string, unknown>))
          .sort((a, b) => (b.createdAt?.getTime() || 0) - (a.createdAt?.getTime() || 0));
        setPendingReports(mapped);
        setReportsLoading(false);
      },
      (err) => {
        logger.error('Failed to load pending correction reports', err);
        setReportsError(t('locations.community.reportsLoadError'));
        setReportsLoading(false);
      },
    );

    return () => unsubscribe();
  }, [location.id, user?.id, t]);

  const missingPrompts = useMemo(() => {
    const missing: string[] = [];
    if (!location.rainPolicy) missing.push('rain_policy');
    if (typeof location.ballProvided !== 'boolean') missing.push('ball_provided');
    if (typeof location.bibsProvided !== 'boolean') missing.push('bibs_provided');
    if (!location.whatsapp?.trim()) missing.push('whatsapp');
    if (!location.instagram?.trim()) missing.push('instagram');
    if (!location.amenities || location.amenities.length === 0) missing.push('amenities');
    return missing;
  }, [location]);

  const verifiedCount = localVerifiedCount ?? location.communityVerifiedCount ?? 0;
  const lastVerifiedDate = toDateSafe(location.lastCommunityVerifiedAt);
  const freshnessStatus = verifiedLocally
    ? 'FRESH'
    : location.freshnessStatus || (lastVerifiedDate ? 'FRESH' : 'STALE');

  const freshnessChipConfig = useMemo(() => {
    if (freshnessStatus === 'FRESH') {
      return {
        color: 'success' as const,
        icon: <FreshIcon fontSize="small" />,
        label: verifiedCount > 0
          ? t('locations.community.freshWithCount', { count: verifiedCount })
          : t('locations.community.freshLabel'),
      };
    }
    if (freshnessStatus === 'AGING') {
      return {
        color: 'warning' as const,
        icon: <AgingIcon fontSize="small" />,
        label: t('locations.community.agingLabel'),
      };
    }
    return {
      color: 'default' as const,
      icon: <AgingIcon fontSize="small" />,
      label: t('locations.community.staleLabel'),
    };
  }, [freshnessStatus, verifiedCount, t]);

  const handleVerifyFreshness = async () => {
    if (!user) return;
    setVerifying(true);
    try {
      const res = await verifyLocationFreshness({
        locationId: location.id,
        stillActive: true,
      });
      setLocalVerifiedCount(res.data.communityVerifiedCount);
      setVerifiedLocally(true);
      if (res.data.alreadyVerifiedRecently) {
        showSuccess(t('locations.community.alreadyVerifiedRecently'));
      } else {
        showSuccess(
          res.data.hasCheckinEvidence
            ? t('locations.community.verifySuccessCheckedIn')
            : t('locations.community.verifySuccess'),
        );
      }
    } catch (err) {
      logger.error('verifyLocationFreshness failed', err);
      showError(t('locations.community.verifyError'));
    } finally {
      setVerifying(false);
    }
  };

  const toggleQuickAmenity = (amenityKey: string) => {
    setAmenitiesDraft((prev) =>
      prev.includes(amenityKey)
        ? prev.filter((item) => item !== amenityKey)
        : [...prev, amenityKey],
    );
  };

  const handleSubmitQuickContributions = async () => {
    const contributions: Array<{ fieldKey: string; value: unknown }> = [];
    if (rainPolicyDraft) contributions.push({ fieldKey: 'rain_policy', value: rainPolicyDraft });
    if (ballDraft !== null) contributions.push({ fieldKey: 'ball_provided', value: ballDraft });
    if (bibsDraft !== null) contributions.push({ fieldKey: 'bibs_provided', value: bibsDraft });
    if (whatsappDraft.trim()) contributions.push({ fieldKey: 'whatsapp', value: whatsappDraft.trim() });
    if (instagramDraft.trim()) contributions.push({ fieldKey: 'instagram', value: instagramDraft.trim() });
    if (amenitiesDraft.length > 0) contributions.push({ fieldKey: 'amenities', value: amenitiesDraft });

    if (contributions.length === 0) {
      showError(t('locations.community.quickEmptyError'));
      return;
    }

    setSubmittingQuick(true);
    try {
      const res = await submitLocationQuickContribution({
        locationId: location.id,
        contributions: contributions.slice(0, 5),
      });
      const applied = res.data.appliedFields.length;
      const queued = res.data.queuedReports.length;
      if (applied > 0 && queued === 0) {
        showSuccess(t('locations.community.quickAppliedSuccess', { count: applied }));
      } else if (applied > 0 && queued > 0) {
        showSuccess(t('locations.community.quickMixedSuccess', { applied, queued }));
      } else {
        showSuccess(t('locations.community.quickQueuedSuccess', { count: queued }));
      }
      setRainPolicyDraft('');
      setBallDraft(null);
      setBibsDraft(null);
      setWhatsappDraft('');
      setInstagramDraft('');
      setAmenitiesDraft([]);
      setContributeOpen(false);
    } catch (err) {
      logger.error('submitLocationQuickContribution failed', err);
      showError(t('locations.community.quickError'));
    } finally {
      setSubmittingQuick(false);
    }
  };

  const handleVote = async (reportId: string, vote: 'CONFIRM' | 'REJECT') => {
    setBusyReportId(reportId);
    try {
      const res = await voteLocationCorrection({
        locationId: location.id,
        reportId,
        vote,
      });
      if (res.data.applied) {
        showSuccess(t('locations.community.voteAutoApproved'));
      } else if (res.data.status === 'REJECTED') {
        showSuccess(t('locations.community.voteAutoRejected'));
      } else {
        showSuccess(
          res.data.hasCheckinEvidence
            ? t('locations.community.voteRecordedWeighted', { weight: res.data.weight })
            : t('locations.community.voteRecorded'),
        );
      }
    } catch (err) {
      logger.error('voteLocationCorrection failed', err);
      showError(t('locations.community.voteError'));
    } finally {
      setBusyReportId(null);
    }
  };

  const handleReview = async (reportId: string, decision: 'APPROVE' | 'REJECT') => {
    setBusyReportId(reportId);
    try {
      await reviewLocationCorrection({
        locationId: location.id,
        reportId,
        decision,
      });
      showSuccess(
        decision === 'APPROVE'
          ? t('locations.community.reviewApproved')
          : t('locations.community.reviewRejected'),
      );
    } catch (err) {
      logger.error('reviewLocationCorrection failed', err);
      showError(t('locations.community.reviewError'));
    } finally {
      setBusyReportId(null);
    }
  };

  if (!user) {
    return null;
  }

  return (
    <Card
      sx={{
        mb: 2,
        borderColor: alpha(theme.palette.primary.main, 0.25),
      }}
      variant="outlined"
    >
      <CardContent>
        <Stack spacing={2}>
          <Stack
            direction={{ xs: 'column', sm: 'row' }}
            spacing={1.5}
            justifyContent="space-between"
            alignItems={{ xs: 'flex-start', sm: 'center' }}
          >
            <Box>
              <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap" useFlexGap>
                <Typography variant="subtitle1" fontWeight={700}>
                  {t('locations.community.title')}
                </Typography>
                <Chip
                  size="small"
                  color={freshnessChipConfig.color}
                  icon={freshnessChipConfig.icon}
                  label={freshnessChipConfig.label}
                />
                {pendingReports.length > 0 && (
                  <Chip
                    size="small"
                    color="info"
                    variant="outlined"
                    icon={<VoteIcon fontSize="small" />}
                    label={t('locations.community.pendingCount', { count: pendingReports.length })}
                  />
                )}
              </Stack>
              <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
                {t('locations.community.subtitle')}
              </Typography>
            </Box>

            <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
              <Button
                variant={verifiedLocally ? 'outlined' : 'contained'}
                color="success"
                size="small"
                disabled={verifying}
                startIcon={verifying ? <CircularProgress size={16} color="inherit" /> : <FreshIcon />}
                onClick={handleVerifyFreshness}
                aria-label={t('locations.community.verifyButtonAria')}
              >
                {verifiedLocally
                  ? t('locations.community.verifiedButtonDone')
                  : t('locations.community.verifyButton')}
              </Button>
              {missingPrompts.length > 0 && (
                <Button
                  variant="outlined"
                  size="small"
                  startIcon={<ContributeIcon />}
                  endIcon={contributeOpen ? <CollapseIcon /> : <ExpandIcon />}
                  onClick={() => setContributeOpen((prev) => !prev)}
                  aria-label={t('locations.community.contributeButtonAria')}
                >
                  {t('locations.community.contributeButton', { count: missingPrompts.length })}
                </Button>
              )}
            </Stack>
          </Stack>

          <Collapse in={contributeOpen}>
            <Paper
              variant="outlined"
              sx={{
                p: 2,
                bgcolor: alpha(theme.palette.primary.main, 0.03),
              }}
            >
              <Stack spacing={2}>
                <Typography variant="subtitle2" fontWeight={700}>
                  {t('locations.community.quickFormTitle')}
                </Typography>
                <Typography variant="caption" color="text.secondary">
                  {t('locations.community.quickFormHint')}
                </Typography>

                {missingPrompts.includes('rain_policy') && (
                  <Box>
                    <Typography variant="caption" fontWeight={600} display="block" sx={{ mb: 0.75 }}>
                      {t('locations.community.promptRainPolicy')}
                    </Typography>
                    <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                      {RAIN_POLICY_OPTIONS.map((policy) => (
                        <Chip
                          key={policy}
                          size="small"
                          clickable
                          color={rainPolicyDraft === policy ? 'primary' : 'default'}
                          variant={rainPolicyDraft === policy ? 'filled' : 'outlined'}
                          label={RAIN_POLICY_LABELS[policy]}
                          onClick={() =>
                            setRainPolicyDraft((prev) => (prev === policy ? '' : policy))
                          }
                        />
                      ))}
                    </Stack>
                  </Box>
                )}

                {(missingPrompts.includes('ball_provided') || missingPrompts.includes('bibs_provided')) && (
                  <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2}>
                    {missingPrompts.includes('ball_provided') && (
                      <Box>
                        <Typography variant="caption" fontWeight={600} display="block" sx={{ mb: 0.75 }}>
                          {t('locations.community.promptBall')}
                        </Typography>
                        <Stack direction="row" spacing={1}>
                          <Chip
                            size="small"
                            clickable
                            color={ballDraft === true ? 'success' : 'default'}
                            variant={ballDraft === true ? 'filled' : 'outlined'}
                            label={t('common.yes')}
                            onClick={() => setBallDraft((prev) => (prev === true ? null : true))}
                          />
                          <Chip
                            size="small"
                            clickable
                            color={ballDraft === false ? 'warning' : 'default'}
                            variant={ballDraft === false ? 'filled' : 'outlined'}
                            label={t('common.no')}
                            onClick={() => setBallDraft((prev) => (prev === false ? null : false))}
                          />
                        </Stack>
                      </Box>
                    )}

                    {missingPrompts.includes('bibs_provided') && (
                      <Box>
                        <Typography variant="caption" fontWeight={600} display="block" sx={{ mb: 0.75 }}>
                          {t('locations.community.promptBibs')}
                        </Typography>
                        <Stack direction="row" spacing={1}>
                          <Chip
                            size="small"
                            clickable
                            color={bibsDraft === true ? 'success' : 'default'}
                            variant={bibsDraft === true ? 'filled' : 'outlined'}
                            label={t('common.yes')}
                            onClick={() => setBibsDraft((prev) => (prev === true ? null : true))}
                          />
                          <Chip
                            size="small"
                            clickable
                            color={bibsDraft === false ? 'warning' : 'default'}
                            variant={bibsDraft === false ? 'filled' : 'outlined'}
                            label={t('common.no')}
                            onClick={() => setBibsDraft((prev) => (prev === false ? null : false))}
                          />
                        </Stack>
                      </Box>
                    )}
                  </Stack>
                )}

                {(missingPrompts.includes('whatsapp') || missingPrompts.includes('instagram')) && (
                  <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
                    {missingPrompts.includes('whatsapp') && (
                      <TextField
                        size="small"
                        fullWidth
                        label={t('locations.community.promptWhatsapp')}
                        placeholder="(41) 99999-9999"
                        value={whatsappDraft}
                        onChange={(e) => setWhatsappDraft(e.target.value)}
                      />
                    )}
                    {missingPrompts.includes('instagram') && (
                      <TextField
                        size="small"
                        fullWidth
                        label={t('locations.community.promptInstagram')}
                        placeholder="@arenaexemplo"
                        value={instagramDraft}
                        onChange={(e) => setInstagramDraft(e.target.value)}
                      />
                    )}
                  </Stack>
                )}

                {missingPrompts.includes('amenities') && (
                  <Box>
                    <Typography variant="caption" fontWeight={600} display="block" sx={{ mb: 0.75 }}>
                      {t('locations.community.promptAmenities')}
                    </Typography>
                    <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap>
                      {QUICK_AMENITY_KEYS.map((key) => {
                        const selected = amenitiesDraft.includes(key);
                        return (
                          <Chip
                            key={key}
                            size="small"
                            clickable
                            color={selected ? 'primary' : 'default'}
                            variant={selected ? 'filled' : 'outlined'}
                            label={AMENITY_LABELS[key] || key}
                            onClick={() => toggleQuickAmenity(key)}
                          />
                        );
                      })}
                    </Stack>
                  </Box>
                )}

                <Stack direction="row" spacing={1} justifyContent="flex-end">
                  <Button
                    size="small"
                    onClick={() => setContributeOpen(false)}
                    disabled={submittingQuick}
                  >
                    {t('common.cancel')}
                  </Button>
                  <Button
                    size="small"
                    variant="contained"
                    disabled={submittingQuick}
                    startIcon={submittingQuick ? <CircularProgress size={16} color="inherit" /> : <ContributeIcon />}
                    onClick={handleSubmitQuickContributions}
                  >
                    {t('locations.community.submitQuick')}
                  </Button>
                </Stack>
              </Stack>
            </Paper>
          </Collapse>

          {reportsLoading && <LinearProgress />}
          {reportsError && <Alert severity="error">{reportsError}</Alert>}

          {pendingReports.length > 0 && (
            <>
              <Divider />
              <Box>
                <Typography variant="subtitle2" fontWeight={700} sx={{ mb: 1 }}>
                  {t('locations.community.openQueueTitle')}
                </Typography>
                <Stack spacing={1.25}>
                  {pendingReports.map((report) => {
                    const reportId = report.id || '';
                    const isBusy = busyReportId === reportId;
                    const isReporter = report.reporterUserId === user.id;
                    const userVote = report.voters?.[user.id]?.vote;
                    const confirmWeight = report.confirmWeight ?? 0;
                    const progress = Math.min(100, Math.round((confirmWeight / 3) * 100));
                    const fieldLabel = FIELD_KEY_LABELS[report.fieldKey] || report.fieldKey;

                    return (
                      <Paper
                        key={reportId}
                        variant="outlined"
                        sx={{ p: 1.5 }}
                      >
                        <Stack spacing={1}>
                          <Stack
                            direction="row"
                            spacing={1}
                            alignItems="center"
                            justifyContent="space-between"
                            flexWrap="wrap"
                            useFlexGap
                          >
                            <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap" useFlexGap>
                              <Chip size="small" label={fieldLabel} color="primary" variant="outlined" />
                              <Typography variant="body2" fontWeight={600}>
                                {report.suggestedValue}
                              </Typography>
                            </Stack>
                            {report.hasCheckinEvidence && (
                              <Chip
                                size="small"
                                color="success"
                                variant="outlined"
                                icon={<VerifiedCheckinIcon fontSize="small" />}
                                label={t('locations.community.checkinBadge')}
                              />
                            )}
                          </Stack>

                          {report.notes && (
                            <Typography variant="caption" color="text.secondary">
                              {report.notes}
                            </Typography>
                          )}

                          <Box>
                            <Stack direction="row" justifyContent="space-between" sx={{ mb: 0.5 }}>
                              <Typography variant="caption" color="text.secondary">
                                {t('locations.community.consensusProgress', {
                                  weight: confirmWeight,
                                  target: 3,
                                })}
                              </Typography>
                              <Typography variant="caption" color="text.secondary">
                                {t('locations.community.votesSummary', {
                                  confirms: report.confirmCount ?? 0,
                                  rejects: report.rejectCount ?? 0,
                                })}
                              </Typography>
                            </Stack>
                            <LinearProgress
                              variant="determinate"
                              value={progress}
                              color="success"
                              sx={{ height: 6, borderRadius: 3 }}
                            />
                          </Box>

                          <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                            {!isReporter && (
                              <>
                                <Button
                                  size="small"
                                  variant={userVote === 'CONFIRM' ? 'contained' : 'outlined'}
                                  color="success"
                                  disabled={isBusy}
                                  startIcon={isBusy ? <CircularProgress size={14} color="inherit" /> : <ThumbUpIcon />}
                                  onClick={() => handleVote(reportId, 'CONFIRM')}
                                  aria-label={t('locations.community.confirmVoteAria')}
                                >
                                  {t('locations.community.confirmVote')}
                                </Button>
                                <Button
                                  size="small"
                                  variant={userVote === 'REJECT' ? 'contained' : 'outlined'}
                                  color="warning"
                                  disabled={isBusy}
                                  startIcon={<ThumbDownIcon />}
                                  onClick={() => handleVote(reportId, 'REJECT')}
                                  aria-label={t('locations.community.rejectVoteAria')}
                                >
                                  {t('locations.community.rejectVote')}
                                </Button>
                              </>
                            )}
                            {isReporter && (
                              <Typography variant="caption" color="text.secondary" sx={{ alignSelf: 'center' }}>
                                {t('locations.community.yourSuggestionHint')}
                              </Typography>
                            )}
                            {canEdit && (
                              <>
                                <Button
                                  size="small"
                                  variant="contained"
                                  color="primary"
                                  disabled={isBusy}
                                  startIcon={<ApproveIcon />}
                                  onClick={() => handleReview(reportId, 'APPROVE')}
                                  aria-label={t('locations.community.approveOperatorAria')}
                                >
                                  {t('locations.community.approveOperator')}
                                </Button>
                                <Button
                                  size="small"
                                  variant="outlined"
                                  color="error"
                                  disabled={isBusy}
                                  startIcon={<RejectIcon />}
                                  onClick={() => handleReview(reportId, 'REJECT')}
                                  aria-label={t('locations.community.rejectOperatorAria')}
                                >
                                  {t('locations.community.rejectOperator')}
                                </Button>
                              </>
                            )}
                          </Stack>
                        </Stack>
                      </Paper>
                    );
                  })}
                </Stack>
              </Box>
            </>
          )}
        </Stack>
      </CardContent>
    </Card>
  );
};

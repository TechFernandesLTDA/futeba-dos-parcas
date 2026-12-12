import React, { useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Grid,
  LinearProgress,
  MenuItem,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import {
  CheckCircle as VerifiedIcon,
  Flag as ReportIcon,
  GpsFixed as GpsIcon,
  QrCode2 as QrIcon,
  Schedule as ScheduleIcon,
  SportsSoccer as BallIcon,
  Umbrella as RainIcon,
  WhatsApp as WhatsAppIcon,
} from '@mui/icons-material';
import { useTranslation } from 'react-i18next';
import { useToast } from '../../contexts/ToastContext';
import { submitLocationCorrection } from '../../services/cloudFunctions';
import { Field, Location } from '../../types/location';
import {
  buildWhatsAppVenueUrl,
  computeLocationCompletenessClient,
  FOOTWEAR_LABELS,
  getSurfaceLabel,
  isLocationOpenNowEnhanced,
  isPartnerVerifiedLocation,
  RAIN_POLICY_LABELS,
} from '../../utils/locationEnhancements';

interface LocationEnhancementsPanelProps {
  location: Location;
  fields: Field[];
  canEdit: boolean;
}

const CORRECTION_FIELD_KEYS = [
  'phone',
  'whatsapp',
  'opening_time',
  'address',
  'rain_policy',
  'allowed_footwear',
  'website',
  'instagram',
  'is_active',
  'amenities',
] as const;

export const LocationEnhancementsPanel: React.FC<LocationEnhancementsPanelProps> = ({
  location,
  fields,
  canEdit,
}) => {
  const { t } = useTranslation();
  const { showSuccess, showError } = useToast();

  const [reportOpen, setReportOpen] = useState(false);
  const [fieldKey, setFieldKey] = useState<string>('whatsapp');
  const [suggestedValue, setSuggestedValue] = useState('');
  const [notes, setNotes] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const openNow = useMemo(() => isLocationOpenNowEnhanced(location), [location]);
  const partnerVerified = useMemo(() => isPartnerVerifiedLocation(location), [location]);
  const completeness = useMemo(() => computeLocationCompletenessClient(location), [location]);

  const whatsappUrl = useMemo(
    () => buildWhatsAppVenueUrl(location.whatsapp || location.phone, location.name),
    [location.whatsapp, location.phone, location.name],
  );

  const surfaces = useMemo(
    () =>
      Array.from(
        new Set([
          ...(location.activeFieldSurfaces || []),
          ...fields.filter((f) => f.isActive !== false && f.surface).map((f) => f.surface!),
        ]),
      ),
    [location.activeFieldSurfaces, fields],
  );

  const hasCovered = useMemo(
    () => location.hasCoveredField || fields.some((f) => f.isActive !== false && f.isCovered),
    [location.hasCoveredField, fields],
  );

  const dimensionRatings = useMemo(
    () =>
      [
        { key: 'pitch', label: t('locations.enhancements.ratingPitch'), value: location.ratingPitch },
        { key: 'lighting', label: t('locations.enhancements.ratingLighting'), value: location.ratingLighting },
        { key: 'facilities', label: t('locations.enhancements.ratingFacilities'), value: location.ratingFacilities },
        { key: 'service', label: t('locations.enhancements.ratingService'), value: location.ratingService },
      ].filter((d) => typeof d.value === 'number' && Number.isFinite(d.value)),
    [
      location.ratingPitch,
      location.ratingLighting,
      location.ratingFacilities,
      location.ratingService,
      t,
    ],
  );

  const handleSubmitReport = async () => {
    const trimmed = suggestedValue.trim();
    if (!trimmed) {
      showError(t('locations.enhancements.reportRequired'));
      return;
    }
    setSubmitting(true);
    try {
      const res = await submitLocationCorrection({
        locationId: location.id,
        fieldKey,
        suggestedValue: trimmed,
        notes: notes.trim() || undefined,
      });
      showSuccess(
        res.data.hasCheckinEvidence
          ? t('locations.enhancements.reportSuccessVerified')
          : t('locations.enhancements.reportSuccess'),
      );
      setReportOpen(false);
      setSuggestedValue('');
      setNotes('');
    } catch {
      showError(t('locations.enhancements.reportError'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Card sx={{ mb: 2 }}>
      <CardContent>
        <Stack spacing={2}>
          <Stack direction="row" spacing={1} useFlexGap flexWrap="wrap" alignItems="center">
            {partnerVerified && (
              <Chip
                size="small"
                color="primary"
                icon={<VerifiedIcon />}
                label={t('locations.enhancements.partnerVerified')}
              />
            )}
            <Chip
              size="small"
              color={openNow ? 'success' : 'default'}
              variant={openNow ? 'filled' : 'outlined'}
              icon={<ScheduleIcon />}
              label={
                openNow
                  ? t('locations.enhancements.openNow')
                  : t('locations.enhancements.closedNow')
              }
            />
            {hasCovered && (
              <Chip
                size="small"
                variant="outlined"
                color="info"
                label={t('locations.enhancements.hasCoveredField')}
              />
            )}
            {surfaces.map((surface) => (
              <Chip
                key={surface}
                size="small"
                variant="outlined"
                label={getSurfaceLabel(surface)}
              />
            ))}
          </Stack>

          {(location.rainPolicy ||
            (location.allowedFootwear && location.allowedFootwear.length > 0) ||
            location.ballProvided !== undefined ||
            location.bibsProvided !== undefined) && (
            <Stack spacing={1}>
              {location.rainPolicy && (
                <Stack direction="row" spacing={1} alignItems="center">
                  <RainIcon fontSize="small" color="info" />
                  <Typography variant="body2" color="text.secondary">
                    {t('locations.enhancements.rainPrefix', {
                      policy: RAIN_POLICY_LABELS[location.rainPolicy],
                    })}
                  </Typography>
                </Stack>
              )}
              {location.allowedFootwear && location.allowedFootwear.length > 0 && (
                <Stack direction="row" spacing={0.75} useFlexGap flexWrap="wrap" alignItems="center">
                  <Typography variant="caption" color="text.secondary">
                    {t('locations.enhancements.allowedFootwearPrefix')}
                  </Typography>
                  {location.allowedFootwear.map((fw) => (
                    <Chip
                      key={fw}
                      size="small"
                      variant="outlined"
                      label={FOOTWEAR_LABELS[fw] || fw}
                    />
                  ))}
                </Stack>
              )}
              {(location.ballProvided !== undefined || location.bibsProvided !== undefined) && (
                <Stack direction="row" spacing={1} useFlexGap flexWrap="wrap" alignItems="center">
                  <BallIcon fontSize="small" color="action" />
                  {location.ballProvided !== undefined && (
                    <Chip
                      size="small"
                      color={location.ballProvided ? 'success' : 'default'}
                      variant="outlined"
                      label={
                        location.ballProvided
                          ? t('locations.enhancements.ballProvidedYes')
                          : t('locations.enhancements.ballProvidedNo')
                      }
                    />
                  )}
                  {location.bibsProvided !== undefined && (
                    <Chip
                      size="small"
                      color={location.bibsProvided ? 'success' : 'default'}
                      variant="outlined"
                      label={
                        location.bibsProvided
                          ? t('locations.enhancements.bibsProvidedYes')
                          : t('locations.enhancements.bibsProvidedNo')
                      }
                    />
                  )}
                </Stack>
              )}
            </Stack>
          )}

          {dimensionRatings.length > 0 && (
            <Box>
              <Typography variant="subtitle2" fontWeight={600} sx={{ mb: 1 }}>
                {t('locations.enhancements.detailedRatingTitle')}
              </Typography>
              <Grid container spacing={1}>
                {dimensionRatings.map((item) => (
                  <Grid xs={6} sm={3} key={item.key}>
                    <Box sx={{ p: 1, borderRadius: 2, bgcolor: 'action.hover' }}>
                      <Typography variant="caption" color="text.secondary" display="block">
                        {item.label}
                      </Typography>
                      <Typography variant="subtitle2" fontWeight={700}>
                        {Number(item.value).toFixed(1)} / 5.0
                      </Typography>
                    </Box>
                  </Grid>
                ))}
              </Grid>
            </Box>
          )}

          {typeof location.gpsCheckinReliability === 'number' && (
            <Alert
              severity={location.gpsCheckinReliability >= 0.7 ? 'success' : 'info'}
              icon={
                location.recommendedCheckinMethod === 'QR' ? (
                  <QrIcon fontSize="small" />
                ) : (
                  <GpsIcon fontSize="small" />
                )
              }
            >
              {t('locations.enhancements.gpsReliabilityLabel', {
                pct: Math.round(location.gpsCheckinReliability * 100),
              })}{' '}
              {location.recommendedCheckinMethod === 'QR'
                ? t('locations.enhancements.gpsRecommendQr')
                : t('locations.enhancements.gpsRecommendGps')}
            </Alert>
          )}

          {(canEdit || completeness.score < 100) && (
            <Box>
              <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 0.5 }}>
                <Typography variant="caption" color="text.secondary" fontWeight={600}>
                  {t('locations.enhancements.completenessLabel')}
                </Typography>
                <Typography variant="caption" color="text.secondary" fontWeight={700}>
                  {completeness.score}%
                </Typography>
              </Stack>
              <LinearProgress
                variant="determinate"
                value={completeness.score}
                color={completeness.score >= 85 ? 'success' : completeness.score >= 60 ? 'primary' : 'warning'}
                sx={{ height: 6, borderRadius: 999 }}
              />
              {canEdit && completeness.missingKeys.length > 0 && (
                <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                  {t('locations.enhancements.completenessMissing', {
                    items: completeness.missingKeys.join(', '),
                  })}
                </Typography>
              )}
            </Box>
          )}

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1}>
            {whatsappUrl && (
              <Button
                variant="contained"
                color="success"
                startIcon={<WhatsAppIcon />}
                component="a"
                href={whatsappUrl}
                target="_blank"
                rel="noopener noreferrer"
                sx={{ minHeight: 44 }}
              >
                {t('locations.enhancements.whatsappCta')}
              </Button>
            )}
            <Button
              variant="outlined"
              startIcon={<ReportIcon />}
              onClick={() => setReportOpen(true)}
              aria-label={t('locations.enhancements.reportActionAria')}
              sx={{ minHeight: 44 }}
            >
              {t('locations.enhancements.reportButton')}
            </Button>
          </Stack>
        </Stack>
      </CardContent>

      <Dialog open={reportOpen} onClose={() => !submitting && setReportOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>{t('locations.enhancements.reportButton')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              select
              label={t('locations.enhancements.reportFieldLabel')}
              value={fieldKey}
              onChange={(e) => setFieldKey(e.target.value)}
              fullWidth
            >
              {CORRECTION_FIELD_KEYS.map((key) => (
                <MenuItem key={key} value={key}>
                  {t(`locations.enhancements.reportFields.${key}`)}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              label={t('locations.enhancements.reportValueLabel')}
              value={suggestedValue}
              onChange={(e) => setSuggestedValue(e.target.value)}
              placeholder={t('locations.enhancements.reportValuePlaceholder')}
              fullWidth
              required
            />
            <TextField
              label={t('locations.enhancements.reportNotesLabel')}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              multiline
              rows={2}
              fullWidth
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setReportOpen(false)} disabled={submitting}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            onClick={handleSubmitReport}
            disabled={submitting}
            startIcon={submitting ? <CircularProgress size={16} /> : null}
          >
            {t('locations.enhancements.reportSubmit')}
          </Button>
        </DialogActions>
      </Dialog>
    </Card>
  );
};

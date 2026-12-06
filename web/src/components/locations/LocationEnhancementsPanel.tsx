import React, { useState } from 'react';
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

const CORRECTION_FIELDS = [
  { value: 'phone', label: 'Telefone / Contato' },
  { value: 'whatsapp', label: 'WhatsApp' },
  { value: 'opening_time', label: 'Horário de funcionamento' },
  { value: 'address', label: 'Endereço / Bairro / CEP' },
  { value: 'rain_policy', label: 'Política de chuva' },
  { value: 'allowed_footwear', label: 'Calçado permitido' },
  { value: 'website', label: 'Site oficial' },
  { value: 'instagram', label: 'Instagram' },
  { value: 'is_active', label: 'Local fechado / inativo' },
  { value: 'amenities', label: 'Comodidades' },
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

  const openNow = isLocationOpenNowEnhanced(location);
  const partnerVerified = isPartnerVerifiedLocation(location);
  const completeness = computeLocationCompletenessClient(location);

  const whatsappUrl = buildWhatsAppVenueUrl(
    location.whatsapp || location.phone,
    location.name,
  );

  const surfaces = Array.from(
    new Set([
      ...(location.activeFieldSurfaces || []),
      ...fields.filter((f) => f.isActive !== false && f.surface).map((f) => f.surface!),
    ]),
  );
  const hasCovered = location.hasCoveredField || fields.some((f) => f.isActive !== false && f.isCovered);

  const dimensionRatings = [
    { key: 'pitch', label: 'Gramado / Piso', value: location.ratingPitch },
    { key: 'lighting', label: 'Iluminação', value: location.ratingLighting },
    { key: 'facilities', label: 'Estrutura / Vestiário', value: location.ratingFacilities },
    { key: 'service', label: 'Atendimento', value: location.ratingService },
  ].filter((d) => typeof d.value === 'number' && Number.isFinite(d.value));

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
                label="Parceiro Verificado"
              />
            )}
            <Chip
              size="small"
              color={openNow ? 'success' : 'default'}
              variant={openNow ? 'filled' : 'outlined'}
              icon={<ScheduleIcon />}
              label={openNow ? 'Aberto agora' : 'Fechado no momento'}
            />
            {hasCovered && (
              <Chip size="small" variant="outlined" color="info" label="Possui quadra coberta" />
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
                    Chuva: {RAIN_POLICY_LABELS[location.rainPolicy]}
                  </Typography>
                </Stack>
              )}
              {location.allowedFootwear && location.allowedFootwear.length > 0 && (
                <Stack direction="row" spacing={0.75} useFlexGap flexWrap="wrap" alignItems="center">
                  <Typography variant="caption" color="text.secondary">
                    Calçado permitido:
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
                      label={location.ballProvided ? 'Bola fornecida' : 'Levar própria bola'}
                    />
                  )}
                  {location.bibsProvided !== undefined && (
                    <Chip
                      size="small"
                      color={location.bibsProvided ? 'success' : 'default'}
                      variant="outlined"
                      label={location.bibsProvided ? 'Coletes fornecidos' : 'Sem coletes no local'}
                    />
                  )}
                </Stack>
              )}
            </Stack>
          )}

          {dimensionRatings.length > 0 && (
            <Box>
              <Typography variant="subtitle2" fontWeight={600} sx={{ mb: 1 }}>
                Avaliação detalhada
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
              Confiabilidade de check-in GPS:{' '}
              <strong>{Math.round(location.gpsCheckinReliability * 100)}%</strong>
              {location.recommendedCheckinMethod === 'QR'
                ? ' · Recomendado usar QR Code fixo na portaria.'
                : ' · Sinal GPS estável para presença automática.'}
            </Alert>
          )}

          {(canEdit || completeness.score < 100) && (
            <Box>
              <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ mb: 0.5 }}>
                <Typography variant="caption" color="text.secondary" fontWeight={600}>
                  Completude da ficha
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
                  Pendências para 100%: {completeness.missingKeys.join(', ')}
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
                Consultar no WhatsApp
              </Button>
            )}
            <Button
              variant="outlined"
              startIcon={<ReportIcon />}
              onClick={() => setReportOpen(true)}
              aria-label={t('locations.enhancements.reportActionAria')}
              sx={{ minHeight: 44 }}
            >
              Reportar informação desatualizada
            </Button>
          </Stack>
        </Stack>
      </CardContent>

      <Dialog open={reportOpen} onClose={() => !submitting && setReportOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>Reportar informação desatualizada</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1 }}>
            <TextField
              select
              label="Campo para corrigir"
              value={fieldKey}
              onChange={(e) => setFieldKey(e.target.value)}
              fullWidth
            >
              {CORRECTION_FIELDS.map((opt) => (
                <MenuItem key={opt.value} value={opt.value}>
                  {opt.label}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              label="Informação atual / sugerida"
              value={suggestedValue}
              onChange={(e) => setSuggestedValue(e.target.value)}
              placeholder="Ex.: (41) 99999-0000 ou Fecha às 23:30"
              fullWidth
              required
            />
            <TextField
              label="Observações (opcional)"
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
            Cancelar
          </Button>
          <Button
            variant="contained"
            onClick={handleSubmitReport}
            disabled={submitting}
            startIcon={submitting ? <CircularProgress size={16} /> : null}
          >
            Enviar sugestão
          </Button>
        </DialogActions>
      </Dialog>
    </Card>
  );
};

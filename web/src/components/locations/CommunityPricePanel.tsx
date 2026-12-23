import React, { useMemo, useState } from 'react';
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
  Grid,
  InputAdornment,
  MenuItem,
  Paper,
  Stack,
  TextField,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  AttachMoney as MoneyIcon,
  CheckCircle as ConfirmIcon,
  ExpandLess as CollapseIcon,
  ExpandMore as ExpandIcon,
  ThumbDownOffAlt as RejectIcon,
  Verified as VerifiedIcon,
} from '@mui/icons-material';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import {
  COMMUNITY_STATUS_LABELS,
  CONFIDENCE_LEVEL_LABELS,
  CROSS_VALIDATION_ATTRIBUTE_LABELS,
  CommunityPricingSummary,
  CrossValidationAttribute,
  PRICE_TIME_SLOT_LABELS,
  PriceTimeSlot,
  VENUE_MODALITY_LABELS,
  VenueModality,
  readLocationIntelligence,
  useCommunityVenueIntelligence,
} from '../../hooks/useCommunityVenueIntelligence';
import type { Location } from '../../types/location';
import { formatBRL } from '../../utils/formatCurrency';

const MODALITY_OPTIONS: VenueModality[] = ['SOCIETY', 'FUTSAL', 'CAMPO', 'AREIA', 'OUTROS'];
const TIME_SLOT_OPTIONS: PriceTimeSlot[] = ['WEEKDAY_DAY', 'WEEKDAY_NIGHT', 'WEEKEND'];
const ATTRIBUTE_OPTIONS: CrossValidationAttribute[] = [
  'price',
  'surface',
  'lighting',
  'cover',
  'parking',
  'showers',
  'hours',
  'whatsapp',
  'operational_status',
];

export interface CommunityPricePanelProps {
  location: Location;
}

export const CommunityPricePanel: React.FC<CommunityPricePanelProps> = ({ location }) => {
  const theme = useTheme();
  const { user } = useAuth();
  const { showSuccess, showError } = useToast();
  const {
    submitLocationPriceReport,
    submitLocationCrossValidation,
    actionLoading,
    error,
    clearError,
  } = useCommunityVenueIntelligence();

  const initial = useMemo(() => readLocationIntelligence(location), [location]);
  const [livePricing, setLivePricing] = useState<CommunityPricingSummary | null>(null);
  const [liveIntelligenceScore, setLiveIntelligenceScore] = useState<number | null>(null);
  const [liveStatus, setLiveStatus] = useState(initial.communityStatus);

  const [priceFormOpen, setPriceFormOpen] = useState(false);
  const [modality, setModality] = useState<VenueModality>('SOCIETY');
  const [timeSlot, setTimeSlot] = useState<PriceTimeSlot>('WEEKDAY_NIGHT');
  const [hourlyPrice, setHourlyPrice] = useState('');
  const [perPlayerPrice, setPerPlayerPrice] = useState('');
  const [playersEstimate, setPlayersEstimate] = useState('14');
  const [priceNotes, setPriceNotes] = useState('');
  const [priceError, setPriceError] = useState<string | null>(null);

  const [validationOpen, setValidationOpen] = useState(false);
  const [attribute, setAttribute] = useState<CrossValidationAttribute>('price');
  const [suggestedValue, setSuggestedValue] = useState('');
  const [validationNotes, setValidationNotes] = useState('');

  const pricing = livePricing ?? initial.communityPricing;
  const intelligenceScore = liveIntelligenceScore ?? initial.communityIntelligenceScore;
  const communityStatus = liveStatus ?? initial.communityStatus;

  const modalityRows = useMemo(() => {
    if (!pricing?.byModality) return [];
    return Object.entries(pricing.byModality).filter(([, summary]) => Boolean(summary));
  }, [pricing]);

  const confidenceColor: 'success' | 'warning' | 'default' =
    pricing?.confidenceLevel === 'HIGH'
      ? 'success'
      : pricing?.confidenceLevel === 'MEDIUM'
        ? 'warning'
        : 'default';

  const handleSubmitPrice = async () => {
    const hourlyNum = hourlyPrice.trim() ? Number(hourlyPrice.replace(',', '.')) : undefined;
    const perPlayerNum = perPlayerPrice.trim() ? Number(perPlayerPrice.replace(',', '.')) : undefined;
    const playersNum = playersEstimate.trim() ? Number(playersEstimate) : undefined;

    if (hourlyNum === undefined && perPlayerNum === undefined) {
      setPriceError('Informe o preço por hora ou o valor por jogador.');
      showError('Informe pelo menos um preço (por hora ou por jogador).');
      return;
    }
    if (hourlyNum !== undefined && (!Number.isFinite(hourlyNum) || hourlyNum <= 0)) {
      setPriceError('O preço por hora precisa ser maior que zero.');
      showError('O preço por hora precisa ser maior que zero.');
      return;
    }
    if (perPlayerNum !== undefined && (!Number.isFinite(perPlayerNum) || perPlayerNum <= 0)) {
      setPriceError('O valor por jogador precisa ser maior que zero.');
      showError('O valor por jogador precisa ser maior que zero.');
      return;
    }
    if (playersNum !== undefined && (!Number.isFinite(playersNum) || playersNum <= 0)) {
      setPriceError('A quantidade estimada de jogadores precisa ser positiva.');
      showError('A quantidade estimada de jogadores precisa ser positiva.');
      return;
    }

    setPriceError(null);
    const res = await submitLocationPriceReport({
      locationId: location.id,
      modality,
      timeSlot,
      hourlyPrice: hourlyNum,
      perPlayerPrice: perPlayerNum,
      playersEstimate: playersNum,
      notes: priceNotes.trim() || undefined,
    });
    if (!res) return;

    if (res.communityPricing) setLivePricing(res.communityPricing);
    setLiveIntelligenceScore(res.communityIntelligenceScore);
    setHourlyPrice('');
    setPerPlayerPrice('');
    setPriceNotes('');
    setPriceFormOpen(false);
    showSuccess(
      res.hasCheckinEvidence
        ? `Valeu! Preço registrado com peso extra de check-in (+${res.pointsAwarded} pts).`
        : `Valeu! Preço registrado pela comunidade (+${res.pointsAwarded} pts).`,
    );
  };

  const handleCrossValidate = async (vote: 'CONFIRM' | 'REJECT') => {
    if (vote === 'REJECT' && !suggestedValue.trim() && !validationNotes.trim()) {
      showError('Ao contestar, informe o valor sugerido ou uma observação rápida.');
      return;
    }

    const res = await submitLocationCrossValidation({
      locationId: location.id,
      attribute,
      vote,
      suggestedValue: suggestedValue.trim() || undefined,
      notes: validationNotes.trim() || undefined,
    });
    if (!res) return;

    setLiveIntelligenceScore(res.communityIntelligenceScore);
    if (res.communityStatus) setLiveStatus(res.communityStatus);
    setSuggestedValue('');
    setValidationNotes('');
    if (res.promotedToVerified) {
      showSuccess('Boa! Com a sua validação, a quadra virou Verificada pela comunidade!');
    } else if (res.appliedFieldUpdate) {
      showSuccess(`Informação atualizada por consenso da galera (+${res.pointsAwarded} pts).`);
    } else {
      showSuccess(`Validação registrada (+${res.pointsAwarded} pts).`);
    }
  };

  return (
    <Card
      variant="outlined"
      sx={{
        mb: 2,
        borderColor: alpha(theme.palette.primary.main, 0.28),
        bgcolor: 'background.paper',
      }}
    >
      <CardContent>
        <Stack
          direction={{ xs: 'column', sm: 'row' }}
          spacing={1.5}
          justifyContent="space-between"
          alignItems={{ xs: 'flex-start', sm: 'center' }}
          sx={{ mb: 2 }}
        >
          <Stack direction="row" spacing={1} alignItems="center">
            <MoneyIcon color="primary" />
            <Box>
              <Typography variant="subtitle1" fontWeight={700}>
                Preço comunitário
              </Typography>
              <Typography variant="caption" color="text.secondary">
                Estimativa colaborativa com descarte automático de valores fora da curva
              </Typography>
            </Box>
          </Stack>

          <Stack direction="row" spacing={1} useFlexGap flexWrap="wrap">
            {communityStatus && (
              <Chip
                size="small"
                color={communityStatus === 'COMMUNITY_DRAFT' ? 'warning' : 'success'}
                icon={communityStatus === 'COMMUNITY_DRAFT' ? undefined : <VerifiedIcon fontSize="small" />}
                label={COMMUNITY_STATUS_LABELS[communityStatus]}
              />
            )}
            {intelligenceScore > 0 && (
              <Chip
                size="small"
                variant="outlined"
                color="primary"
                label={`Inteligência ${intelligenceScore}/100`}
              />
            )}
          </Stack>
        </Stack>

        {error && (
          <Alert
            severity="error"
            sx={{ mb: 2 }}
            onClose={clearError}
            action={(
              <Button color="inherit" size="small" onClick={clearError}>
                Fechar
              </Button>
            )}
          >
            {error}
          </Alert>
        )}

        {pricing && pricing.medianHourly !== null ? (
          <Stack spacing={2}>
            <Paper
              variant="outlined"
              sx={{
                p: 2.25,
                borderRadius: 3,
                background: `linear-gradient(135deg, ${alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.14 : 0.06)} 0%, ${alpha(theme.palette.success.main, theme.palette.mode === 'dark' ? 0.08 : 0.03)} 100%)`,
                borderColor: alpha(theme.palette.primary.main, 0.28),
              }}
            >
              <Stack
                direction={{ xs: 'column', sm: 'row' }}
                spacing={1.5}
                justifyContent="space-between"
                alignItems={{ xs: 'flex-start', sm: 'center' }}
              >
                <Box>
                  <Typography variant="caption" color="text.secondary">
                    Mediana por hora
                  </Typography>
                  <Typography variant="h5" fontWeight={800} color="primary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                    {formatBRL(pricing.medianHourly)}
                    <Typography component="span" variant="body2" color="text.secondary" sx={{ ml: 0.5 }}>
                      /hora
                    </Typography>
                  </Typography>
                  {pricing.minHourly !== null && pricing.maxHourly !== null && (
                    <Typography variant="body2" color="text.secondary">
                      Faixa típica: {formatBRL(pricing.minHourly)} – {formatBRL(pricing.maxHourly)}
                    </Typography>
                  )}
                  {pricing.medianPerPlayer !== null && (
                    <Typography variant="caption" color="text.secondary" display="block">
                      Média por boleiro: {formatBRL(pricing.medianPerPlayer)}
                    </Typography>
                  )}
                </Box>

                <Stack spacing={0.75} alignItems={{ xs: 'flex-start', sm: 'flex-end' }}>
                  <Chip
                    size="small"
                    color={confidenceColor}
                    label={`${CONFIDENCE_LEVEL_LABELS[pricing.confidenceLevel]} (${pricing.confidenceScore}%)`}
                  />
                  <Typography variant="caption" color="text.secondary">
                    {pricing.sampleCount} {pricing.sampleCount === 1 ? 'relato' : 'relatos'}
                    {pricing.outlierCount > 0 ? ` · ${pricing.outlierCount} outlier(s) ignorado(s)` : ''}
                  </Typography>
                </Stack>
              </Stack>
            </Paper>

            {modalityRows.length > 0 && (
              <Box>
                <Typography variant="caption" fontWeight={700} color="text.secondary" sx={{ mb: 1, display: 'block' }}>
                  Por modalidade
                </Typography>
                <Grid container spacing={1}>
                  {modalityRows.map(([key, item]) => {
                    if (!item) return null;
                    const modKey = key as VenueModality;
                    return (
                      <Grid item xs={12} sm={6} key={key}>
                        <Paper variant="outlined" sx={{ p: 1.25 }}>
                          <Stack direction="row" justifyContent="space-between" alignItems="center">
                            <Typography variant="body2" fontWeight={700}>
                              {VENUE_MODALITY_LABELS[modKey] || key}
                            </Typography>
                            <Typography variant="body2" fontWeight={700} color="primary">
                              {item.medianHourly !== null ? `${formatBRL(item.medianHourly)}/h` : 'Sem dados'}
                            </Typography>
                          </Stack>
                          <Typography variant="caption" color="text.secondary">
                            {item.minHourly !== null && item.maxHourly !== null
                              ? `${formatBRL(item.minHourly)} – ${formatBRL(item.maxHourly)} · `
                              : ''}
                            {item.sampleCount} {item.sampleCount === 1 ? 'relato' : 'relatos'}
                          </Typography>
                        </Paper>
                      </Grid>
                    );
                  })}
                </Grid>
              </Box>
            )}
          </Stack>
        ) : (
          <Paper
            variant="outlined"
            sx={{
              p: 2,
              textAlign: 'center',
              bgcolor: alpha(theme.palette.text.primary, theme.palette.mode === 'dark' ? 0.04 : 0.02),
            }}
          >
            <Typography variant="body2" fontWeight={600} gutterBottom>
              Ainda não temos relatos de preço da galera
            </Typography>
            <Typography variant="caption" color="text.secondary">
              Já jogou aqui? Compartilhe quanto saiu a hora ou o rateio por jogador.
            </Typography>
          </Paper>
        )}

        <Divider sx={{ my: 2 }} />

        {!user ? (
          <Typography variant="body2" color="text.secondary">
            Entre na sua conta para informar preços e validar os dados desta quadra.
          </Typography>
        ) : (
          <Stack spacing={1.5}>
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1}>
              <Button
                variant={priceFormOpen ? 'contained' : 'outlined'}
                size="small"
                startIcon={<MoneyIcon />}
                endIcon={priceFormOpen ? <CollapseIcon /> : <ExpandIcon />}
                onClick={() => setPriceFormOpen((prev) => !prev)}
              >
                Informar ou atualizar preço
              </Button>
              <Button
                variant={validationOpen ? 'contained' : 'outlined'}
                color="secondary"
                size="small"
                startIcon={<VerifiedIcon />}
                endIcon={validationOpen ? <CollapseIcon /> : <ExpandIcon />}
                onClick={() => setValidationOpen((prev) => !prev)}
              >
                Validar informações
              </Button>
            </Stack>

            <Collapse in={priceFormOpen}>
              <Paper variant="outlined" sx={{ p: 2, mt: 0.5 }}>
                <Stack spacing={1.5}>
                  <Typography variant="subtitle2" fontWeight={700}>
                    Enviar relato de preço
                  </Typography>
                  {priceError && <Alert severity="warning">{priceError}</Alert>}
                  <Grid container spacing={1.5}>
                    <Grid item xs={12} sm={6}>
                      <TextField
                        select
                        size="small"
                        label="Modalidade"
                        value={modality}
                        onChange={(e) => setModality(e.target.value as VenueModality)}
                        fullWidth
                      >
                        {MODALITY_OPTIONS.map((opt) => (
                          <MenuItem key={opt} value={opt}>
                            {VENUE_MODALITY_LABELS[opt]}
                          </MenuItem>
                        ))}
                      </TextField>
                    </Grid>
                    <Grid item xs={12} sm={6}>
                      <TextField
                        select
                        size="small"
                        label="Horário"
                        value={timeSlot}
                        onChange={(e) => setTimeSlot(e.target.value as PriceTimeSlot)}
                        fullWidth
                      >
                        {TIME_SLOT_OPTIONS.map((opt) => (
                          <MenuItem key={opt} value={opt}>
                            {PRICE_TIME_SLOT_LABELS[opt]}
                          </MenuItem>
                        ))}
                      </TextField>
                    </Grid>
                    <Grid item xs={12} sm={4}>
                      <TextField
                        size="small"
                        label="Valor por hora"
                        value={hourlyPrice}
                        onChange={(e) => {
                          setHourlyPrice(e.target.value);
                          setPriceError(null);
                        }}
                        placeholder="180"
                        fullWidth
                        inputMode="decimal"
                        InputProps={{
                          startAdornment: <InputAdornment position="start">R$</InputAdornment>,
                        }}
                      />
                    </Grid>
                    <Grid item xs={12} sm={4}>
                      <TextField
                        size="small"
                        label="Por jogador"
                        value={perPlayerPrice}
                        onChange={(e) => {
                          setPerPlayerPrice(e.target.value);
                          setPriceError(null);
                        }}
                        placeholder="15"
                        fullWidth
                        inputMode="decimal"
                        InputProps={{
                          startAdornment: <InputAdornment position="start">R$</InputAdornment>,
                        }}
                      />
                    </Grid>
                    <Grid item xs={12} sm={4}>
                      <TextField
                        size="small"
                        label="Jogadores (estim.)"
                        value={playersEstimate}
                        onChange={(e) => setPlayersEstimate(e.target.value.replace(/\D/g, '').slice(0, 2))}
                        fullWidth
                        inputMode="numeric"
                      />
                    </Grid>
                  </Grid>
                  <TextField
                    size="small"
                    label="Observação (opcional)"
                    value={priceNotes}
                    onChange={(e) => setPriceNotes(e.target.value)}
                    placeholder="Ex.: mensalista sai mais barato"
                    fullWidth
                    inputProps={{ maxLength: 240 }}
                  />
                  <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
                    <Button
                      variant="contained"
                      size="small"
                      disabled={actionLoading.reportPrice}
                      onClick={handleSubmitPrice}
                      startIcon={
                        actionLoading.reportPrice
                          ? <CircularProgress size={16} color="inherit" />
                          : <MoneyIcon />
                      }
                    >
                      Enviar preço
                    </Button>
                  </Box>
                </Stack>
              </Paper>
            </Collapse>

            <Collapse in={validationOpen}>
              <Paper variant="outlined" sx={{ p: 2, mt: 0.5 }}>
                <Stack spacing={1.5}>
                  <Typography variant="subtitle2" fontWeight={700}>
                    Validação cruzada da comunidade
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    Confirme se a informação atual bate com a realidade ou sugira uma correção.
                  </Typography>
                  <Grid container spacing={1.5}>
                    <Grid item xs={12} sm={6}>
                      <TextField
                        select
                        size="small"
                        label="O que você quer validar?"
                        value={attribute}
                        onChange={(e) => setAttribute(e.target.value as CrossValidationAttribute)}
                        fullWidth
                      >
                        {ATTRIBUTE_OPTIONS.map((opt) => (
                          <MenuItem key={opt} value={opt}>
                            {CROSS_VALIDATION_ATTRIBUTE_LABELS[opt]}
                          </MenuItem>
                        ))}
                      </TextField>
                    </Grid>
                    <Grid item xs={12} sm={6}>
                      <TextField
                        size="small"
                        label="Valor sugerido (se contestar)"
                        value={suggestedValue}
                        onChange={(e) => setSuggestedValue(e.target.value)}
                        placeholder="Ex.: R$ 200 ou 06:00-23:00"
                        fullWidth
                        inputProps={{ maxLength: 120 }}
                      />
                    </Grid>
                  </Grid>
                  <TextField
                    size="small"
                    label="Observação rápida (opcional)"
                    value={validationNotes}
                    onChange={(e) => setValidationNotes(e.target.value)}
                    fullWidth
                    inputProps={{ maxLength: 240 }}
                  />
                  <Stack direction="row" spacing={1} justifyContent="flex-end">
                    <Button
                      variant="outlined"
                      color="error"
                      size="small"
                      disabled={actionLoading.crossValidate}
                      onClick={() => handleCrossValidate('REJECT')}
                      startIcon={
                        actionLoading.crossValidate
                          ? <CircularProgress size={16} color="inherit" />
                          : <RejectIcon />
                      }
                    >
                      Contestar
                    </Button>
                    <Button
                      variant="contained"
                      color="success"
                      size="small"
                      disabled={actionLoading.crossValidate}
                      onClick={() => handleCrossValidate('CONFIRM')}
                      startIcon={
                        actionLoading.crossValidate
                          ? <CircularProgress size={16} color="inherit" />
                          : <ConfirmIcon />
                      }
                    >
                      Confirmar
                    </Button>
                  </Stack>
                </Stack>
              </Paper>
            </Collapse>
          </Stack>
        )}
      </CardContent>
    </Card>
  );
};

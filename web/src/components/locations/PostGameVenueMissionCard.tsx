import React, { useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Rating,
  Stack,
  TextField,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  Bolt as BoltIcon,
  CheckCircle as CheckIcon,
  ThumbDown as ThumbDownIcon,
  ThumbUp as ThumbUpIcon,
} from '@mui/icons-material';
import { useToast } from '../../contexts/ToastContext';
import { getCallable } from '../../services/cloudFunctions';

interface SubmitPostGameVenueMissionPayload {
  gameId: string;
  locationId: string;
  lightingGood?: boolean;
  priceStillAccurate?: boolean;
  hourlyPrice?: number;
  surfaceQuality?: number;
  notes?: string;
}

interface SubmitPostGameVenueMissionResult {
  alreadySubmitted: boolean;
  missionId: string;
  locationId: string;
  xp_awarded?: number;
  daily_cap_reached?: boolean;
  weekly_streak?: number;
  weekly_streak_bonus?: number;
}

interface PostGameVenueMissionCardProps {
  gameId: string;
  locationId: string;
  locationName?: string;
}

export const PostGameVenueMissionCard: React.FC<PostGameVenueMissionCardProps> = ({
  gameId,
  locationId,
  locationName,
}) => {
  const theme = useTheme();
  const { showSuccess, showError } = useToast();

  const [lightingGood, setLightingGood] = useState<boolean | null>(null);
  const [priceStillAccurate, setPriceStillAccurate] = useState<boolean | null>(null);
  const [hourlyPriceDraft, setHourlyPriceDraft] = useState('');
  const [surfaceQuality, setSurfaceQuality] = useState<number | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [earnedMessage, setEarnedMessage] = useState<string | null>(null);

  const hasAnswer =
    lightingGood !== null || priceStillAccurate !== null || surfaceQuality !== null;

  const handleSubmit = async () => {
    if (!hasAnswer) {
      showError('Responda pelo menos uma pergunta rápida da quadra.');
      return;
    }

    const parsedPrice = hourlyPriceDraft.trim() ? Number(hourlyPriceDraft.replace(',', '.')) : undefined;
    if (
      priceStillAccurate === false &&
      parsedPrice !== undefined &&
      (!Number.isFinite(parsedPrice) || parsedPrice < 20 || parsedPrice > 5000)
    ) {
      showError('Informe um valor por hora válido entre R$ 20 e R$ 5.000.');
      return;
    }

    setSubmitting(true);
    try {
      const payload: SubmitPostGameVenueMissionPayload = {
        gameId,
        locationId,
        ...(lightingGood !== null ? { lightingGood } : {}),
        ...(priceStillAccurate !== null ? { priceStillAccurate } : {}),
        ...(priceStillAccurate === false && parsedPrice !== undefined ? { hourlyPrice: parsedPrice } : {}),
        ...(surfaceQuality !== null ? { surfaceQuality } : {}),
      };
      const submitPostGameVenueMissionCallable = getCallable<
        SubmitPostGameVenueMissionPayload,
        SubmitPostGameVenueMissionResult
      >('submitPostGameVenueMission');
      const res = await submitPostGameVenueMissionCallable(payload);
      const data = res.data;
      setSubmitted(true);
      if (data.alreadySubmitted) {
        const msg = 'Você já completou a missão desta quadra nesta partida.';
        setEarnedMessage(msg);
        showSuccess(msg);
      } else {
        const xp = typeof data.xp_awarded === 'number' ? data.xp_awarded : 0;
        const streakBonus = typeof data.weekly_streak_bonus === 'number' ? data.weekly_streak_bonus : 0;
        const msg =
          xp > 0
            ? streakBonus > 0
              ? `Missão concluída! +${xp} XP (inclui +${streakBonus} XP de sequência semanal!)`
              : `Missão concluída! +${xp} XP creditado na sua Trilha Dupla.`
            : data.daily_cap_reached
              ? 'Missão registrada! Teto diário de 150 XP atingido.'
              : 'Missão registrada! Obrigado por validar a quadra.';
        setEarnedMessage(msg);
        showSuccess(msg);
      }
    } catch (err) {
      showError(err instanceof Error ? err.message : 'Não foi possível enviar a missão pós-jogo.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Card
      variant="outlined"
      sx={{
        mb: 2,
        borderRadius: 3,
        borderColor: alpha(theme.palette.primary.main, 0.28),
        bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.08 : 0.03),
      }}
    >
      <CardContent sx={{ p: 2 }}>
        <Stack direction="row" justifyContent="space-between" alignItems="center" spacing={1} sx={{ mb: 1.5 }}>
          <Stack direction="row" spacing={1} alignItems="center">
            <BoltIcon color="primary" fontSize="small" />
            <Box>
              <Typography variant="subtitle1" fontWeight={700} lineHeight={1.2}>
                Missão Pós-Jogo (10 segundos)
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {locationName ? `Valide ${locationName} com peso 2x de check-in` : 'Valide esta quadra com peso 2x de check-in'}
              </Typography>
            </Box>
          </Stack>
          <Chip size="small" color="primary" label="+25 XP" sx={{ fontWeight: 700, fontVariantNumeric: 'tabular-nums' }} />
        </Stack>

        {submitted ? (
          <Alert icon={<CheckIcon fontSize="inherit" />} severity="success" sx={{ borderRadius: 2 }}>
            {earnedMessage || 'Missão concluída!'}
          </Alert>
        ) : (
          <Stack spacing={1.5}>
            <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
              <Typography variant="body2" fontWeight={500}>
                1. A iluminação estava boa?
              </Typography>
              <Stack direction="row" spacing={1}>
                <Button
                  size="small"
                  variant={lightingGood === true ? 'contained' : 'outlined'}
                  color="success"
                  startIcon={<ThumbUpIcon fontSize="small" />}
                  onClick={() => setLightingGood(true)}
                >
                  Sim
                </Button>
                <Button
                  size="small"
                  variant={lightingGood === false ? 'contained' : 'outlined'}
                  color="warning"
                  startIcon={<ThumbDownIcon fontSize="small" />}
                  onClick={() => setLightingGood(false)}
                >
                  Não
                </Button>
              </Stack>
            </Stack>

            <Stack spacing={1}>
              <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
                <Typography variant="body2" fontWeight={500}>
                  2. O preço da quadra continua atual?
                </Typography>
                <Stack direction="row" spacing={1}>
                  <Button
                    size="small"
                    variant={priceStillAccurate === true ? 'contained' : 'outlined'}
                    color="success"
                    onClick={() => setPriceStillAccurate(true)}
                  >
                    Sim
                  </Button>
                  <Button
                    size="small"
                    variant={priceStillAccurate === false ? 'contained' : 'outlined'}
                    color="warning"
                    onClick={() => setPriceStillAccurate(false)}
                  >
                    Mudou
                  </Button>
                </Stack>
              </Stack>
              {priceStillAccurate === false && (
                <TextField
                  size="small"
                  label="Novo valor por hora (R$, opcional)"
                  placeholder="Ex.: 180"
                  value={hourlyPriceDraft}
                  onChange={(e) => setHourlyPriceDraft(e.target.value)}
                  inputProps={{ inputMode: 'decimal' }}
                />
              )}
            </Stack>

            <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1}>
              <Typography variant="body2" fontWeight={500}>
                3. Qualidade do piso/gramado
              </Typography>
              <Rating
                name="mission-surface-quality"
                value={surfaceQuality}
                onChange={(_e, val) => setSurfaceQuality(val)}
              />
            </Stack>

            <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
              <Button
                variant="contained"
                disabled={submitting || !hasAnswer}
                startIcon={submitting ? <CircularProgress size={16} color="inherit" /> : <BoltIcon />}
                onClick={handleSubmit}
                sx={{ minHeight: 40 }}
              >
                {submitting ? 'Enviando...' : 'Enviar Missão (+25 XP)'}
              </Button>
            </Box>
          </Stack>
        )}
      </CardContent>
    </Card>
  );
};

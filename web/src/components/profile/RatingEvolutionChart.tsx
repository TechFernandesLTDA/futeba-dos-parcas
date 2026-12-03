import React, { useMemo } from 'react';
import { LineChart, Line, XAxis, YAxis, CartesianGrid, Tooltip, Legend, ResponsiveContainer } from 'recharts';
import { Alert, Box, Paper, Skeleton, Typography, useTheme } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useRatingHistory } from '../../hooks/useRatingHistory';
import { PlayerRatingRole } from '../../types/user';

interface RatingEvolutionChartProps {
  userId: string;
}

type RatingChartRow = { date: string } & Partial<Record<PlayerRatingRole, number>>;

const POSITION_NAMES: Record<string, string> = {
  STRIKER: 'Atacante',
  MID: 'Meio-campo',
  DEFENDER: 'Defensor',
  GOALKEEPER: 'Goleiro',
};

export const RatingEvolutionChart: React.FC<RatingEvolutionChartProps> = React.memo(({ userId }) => {
  const { t } = useTranslation();
  const { history, loading, error } = useRatingHistory(userId);
  const theme = useTheme();

  const aggregated = useMemo(() => {
    if (history.length === 0) return [];
    const sorted = [...history].sort((a, b) => a.calculatedAt.getTime() - b.calculatedAt.getTime());
    const byDate = new Map<string, RatingChartRow>();
    for (const entry of sorted) {
      const date = entry.calculatedAt.toLocaleDateString('pt-BR');
      const existing = byDate.get(date);
      if (existing) {
        existing[entry.position] = entry.rating;
      } else {
        byDate.set(date, { date, [entry.position]: entry.rating });
      }
    }
    return Array.from(byDate.values());
  }, [history]);

  if (loading) {
    return (
      <Paper sx={{ p: 2 }} aria-busy="true" aria-label={t('a11y.loadingContent')}>
        <Skeleton variant="text" width="40%" height={32} sx={{ mb: 1 }} />
        <Skeleton variant="rounded" height={300} />
      </Paper>
    );
  }

  if (error) {
    return (
      <Paper sx={{ p: 2 }}>
        <Alert severity="error">Erro ao carregar evolução dos ratings: {error}</Alert>
      </Paper>
    );
  }

  if (aggregated.length === 0) {
    return (
      <Paper sx={{ p: 2 }}>
        <Typography color="text.secondary">
          Nenhum histórico de ratings disponível ainda.
        </Typography>
      </Paper>
    );
  }

  return (
    <Paper sx={{ p: 2 }}>
      <Typography variant="h6" gutterBottom>
        Evolução dos Ratings
      </Typography>
      <Box sx={{ width: '100%', height: 300 }}>
        <ResponsiveContainer>
          <LineChart data={aggregated}>
            <CartesianGrid strokeDasharray="3 3" stroke={theme.palette.divider} />
            <XAxis dataKey="date" tick={{ fill: theme.palette.text.secondary, fontSize: 12 }} />
            <YAxis domain={[0, 5]} tick={{ fill: theme.palette.text.secondary, fontSize: 12 }} />
            <Tooltip
              contentStyle={{
                backgroundColor: theme.palette.background.paper,
                border: `1px solid ${theme.palette.divider}`,
                borderRadius: theme.shape.borderRadius,
                color: theme.palette.text.primary,
              }}
            />
            <Legend />
            <Line type="monotone" dataKey="STRIKER" stroke={theme.palette.warning.main} name={POSITION_NAMES.STRIKER} />
            <Line type="monotone" dataKey="MID" stroke={theme.palette.success.dark} name={POSITION_NAMES.MID} />
            <Line type="monotone" dataKey="DEFENDER" stroke={theme.palette.secondary.main} name={POSITION_NAMES.DEFENDER} />
            <Line type="monotone" dataKey="GOALKEEPER" stroke={theme.palette.info.main} name={POSITION_NAMES.GOALKEEPER} />
          </LineChart>
        </ResponsiveContainer>
      </Box>
    </Paper>
  );
});

RatingEvolutionChart.displayName = 'RatingEvolutionChart';

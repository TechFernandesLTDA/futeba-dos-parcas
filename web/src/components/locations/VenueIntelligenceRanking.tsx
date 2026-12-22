import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Alert,
  Avatar,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  LinearProgress,
  Paper,
  Stack,
  Tab,
  Tabs,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  EmojiEvents as TrophyIcon,
  HelpOutline as HelpIcon,
  Refresh as RefreshIcon,
  Verified as VerifiedIcon,
} from '@mui/icons-material';
import { useNavigate } from 'react-router-dom';
import {
  CONTRIBUTOR_TIER_LABELS,
  ContributorTier,
  GetVenueIntelligenceRankingsResponse,
  useCommunityVenueIntelligence,
} from '../../hooks/useCommunityVenueIntelligence';
import { formatBRL } from '../../utils/formatCurrency';

export interface VenueIntelligenceRankingProps {
  city?: string;
  state?: string;
  limit?: number;
}

const TIER_COLORS: Record<ContributorTier, 'default' | 'info' | 'secondary' | 'warning'> = {
  OLHEIRO: 'default',
  BOLEIRO_VERIFICADO: 'info',
  CURADOR: 'secondary',
  EMBAIXADOR: 'warning',
};

export const VenueIntelligenceRanking: React.FC<VenueIntelligenceRankingProps> = ({
  city,
  state,
  limit = 10,
}) => {
  const theme = useTheme();
  const navigate = useNavigate();
  const { getVenueIntelligenceRankings, actionLoading, error } = useCommunityVenueIntelligence();
  const fetchRef = useRef(getVenueIntelligenceRankings);
  fetchRef.current = getVenueIntelligenceRankings;

  const [tab, setTab] = useState<'contributors' | 'venues' | 'help'>('contributors');
  const [data, setData] = useState<GetVenueIntelligenceRankingsResponse | null>(null);
  const [hasLoaded, setHasLoaded] = useState(false);

  const loadRankings = useCallback(async () => {
    const res = await fetchRef.current({ city, state, limit });
    if (res) {
      setData(res);
    }
    setHasLoaded(true);
  }, [city, state, limit]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      const res = await fetchRef.current({ city, state, limit });
      if (cancelled) return;
      if (res) setData(res);
      setHasLoaded(true);
    })();
    return () => {
      cancelled = true;
    };
  }, [city, state, limit]);

  const loading = actionLoading.fetchRankings || !hasLoaded;

  return (
    <Card variant="outlined" sx={{ mb: 2, bgcolor: 'background.paper' }}>
      <CardContent>
        <Stack
          direction={{ xs: 'column', sm: 'row' }}
          spacing={1}
          justifyContent="space-between"
          alignItems={{ xs: 'flex-start', sm: 'center' }}
          sx={{ mb: 1.5 }}
        >
          <Stack direction="row" spacing={1} alignItems="center">
            <TrophyIcon color="warning" />
            <Box>
              <Typography variant="subtitle1" fontWeight={700}>
                Ranking de inteligência da comunidade
              </Typography>
              <Typography variant="caption" color="text.secondary">
                Olheiros, quadras mais confiáveis e onde sua ajuda faz diferença
              </Typography>
            </Box>
          </Stack>
          <Button
            size="small"
            variant="outlined"
            startIcon={loading ? <CircularProgress size={14} color="inherit" /> : <RefreshIcon />}
            disabled={loading}
            onClick={loadRankings}
          >
            Atualizar
          </Button>
        </Stack>

        <Tabs
          value={tab}
          onChange={(_, next) => setTab(next)}
          variant="scrollable"
          scrollButtons="auto"
          sx={{ mb: 2, borderBottom: `1px solid ${theme.palette.divider}` }}
        >
          <Tab value="contributors" label="Top Contribuidores" icon={<TrophyIcon fontSize="small" />} iconPosition="start" />
          <Tab value="venues" label="Melhores Quadras" icon={<VerifiedIcon fontSize="small" />} iconPosition="start" />
          <Tab value="help" label="Precisam de Ajuda" icon={<HelpIcon fontSize="small" />} iconPosition="start" />
        </Tabs>

        {loading && (
          <Stack spacing={1.5} sx={{ py: 3, alignItems: 'center' }}>
            <CircularProgress size={28} />
            <Typography variant="body2" color="text.secondary">
              Carregando ranking da comunidade...
            </Typography>
          </Stack>
        )}

        {!loading && error && !data && (
          <Alert
            severity="error"
            action={(
              <Button color="inherit" size="small" onClick={loadRankings}>
                Tentar novamente
              </Button>
            )}
          >
            {error}
          </Alert>
        )}

        {!loading && data && tab === 'contributors' && (
          data.topContributors.length === 0 ? (
            <Paper variant="outlined" sx={{ p: 3, textAlign: 'center' }}>
              <Typography variant="body2" color="text.secondary">
                Nenhum contribuidor pontuou ainda. Que tal inaugurar o ranking?
              </Typography>
            </Paper>
          ) : (
            <Stack spacing={1}>
              {data.topContributors.map((entry, idx) => (
                <Paper
                  key={entry.uid || `${entry.displayName}-${idx}`}
                  variant="outlined"
                  sx={{
                    p: 1.25,
                    bgcolor: idx === 0
                      ? alpha(theme.palette.warning.main, theme.palette.mode === 'dark' ? 0.14 : 0.08)
                      : 'background.paper',
                  }}
                >
                  <Stack direction="row" spacing={1.5} alignItems="center">
                    <Typography variant="subtitle2" fontWeight={800} sx={{ width: 28, textAlign: 'center' }}>
                      #{idx + 1}
                    </Typography>
                    <Avatar src={entry.photoUrl || undefined} sx={{ width: 36, height: 36 }}>
                      {(entry.displayName || 'B').charAt(0).toUpperCase()}
                    </Avatar>
                    <Box sx={{ flex: 1, minWidth: 0 }}>
                      <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap" useFlexGap>
                        <Typography variant="body2" fontWeight={700} noWrap>
                          {entry.displayName || 'Boleiro'}
                        </Typography>
                        <Chip
                          size="small"
                          color={TIER_COLORS[entry.tier] || 'default'}
                          label={CONTRIBUTOR_TIER_LABELS[entry.tier] || entry.tier}
                        />
                      </Stack>
                      <Typography variant="caption" color="text.secondary">
                        Confiança: {Math.round(entry.trustScore)} pts
                        {typeof entry.validationsCount === 'number' ? ` · ${entry.validationsCount} validações` : ''}
                        {typeof entry.pricesReported === 'number' ? ` · ${entry.pricesReported} preços` : ''}
                      </Typography>
                    </Box>
                    <Typography variant="subtitle2" fontWeight={800} color="primary">
                      {entry.points} pts
                    </Typography>
                  </Stack>
                </Paper>
              ))}
            </Stack>
          )
        )}

        {!loading && data && tab === 'venues' && (
          data.topVenues.length === 0 ? (
            <Paper variant="outlined" sx={{ p: 3, textAlign: 'center' }}>
              <Typography variant="body2" color="text.secondary">
                Nenhuma quadra com pontuação suficiente ainda nesta área.
              </Typography>
            </Paper>
          ) : (
            <Stack spacing={1}>
              {data.topVenues.map((venue, idx) => (
                <Paper
                  key={venue.locationId}
                  variant="outlined"
                  sx={{ p: 1.5 }}
                >
                  <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} alignItems={{ xs: 'flex-start', sm: 'center' }}>
                    <Typography variant="subtitle2" fontWeight={800} sx={{ width: 28 }}>
                      #{idx + 1}
                    </Typography>
                    <Box sx={{ flex: 1, minWidth: 0, width: '100%' }}>
                      <Typography variant="body2" fontWeight={700} noWrap>
                        {venue.name}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {[venue.neighborhood, `${venue.city} - ${venue.state}`].filter(Boolean).join(' · ')}
                        {typeof (venue.medianHourlyPrice ?? venue.medianHourly) === 'number'
                          ? ` · ${formatBRL((venue.medianHourlyPrice ?? venue.medianHourly) as number)}/h`
                          : ''}
                      </Typography>
                      <Stack direction="row" spacing={1} alignItems="center" sx={{ mt: 0.75 }}>
                        <LinearProgress
                          variant="determinate"
                          value={Math.min(
                            100,
                            Math.max(0, venue.communityIntelligenceScore ?? venue.intelligenceScore ?? 0),
                          )}
                          sx={{ flex: 1, height: 6, borderRadius: 999 }}
                        />
                        <Typography variant="caption" fontWeight={700} color="primary">
                          {Math.round(venue.communityIntelligenceScore ?? venue.intelligenceScore ?? 0)}/100
                        </Typography>
                      </Stack>
                    </Box>
                    <Button
                      size="small"
                      variant="outlined"
                      onClick={() => navigate(`/location/${venue.locationId}`)}
                      sx={{ flexShrink: 0 }}
                    >
                      Ver quadra
                    </Button>
                  </Stack>
                </Paper>
              ))}
            </Stack>
          )
        )}

        {!loading && data && tab === 'help' && (
          data.venuesNeedingHelp.length === 0 ? (
            <Paper variant="outlined" sx={{ p: 3, textAlign: 'center' }}>
              <Typography variant="body2" color="text.secondary">
                Tudo redondinho por aqui! Nenhuma quadra aguardando dados urgentes.
              </Typography>
            </Paper>
          ) : (
            <Stack spacing={1}>
              {data.venuesNeedingHelp.map((venue) => (
                <Paper key={venue.locationId} variant="outlined" sx={{ p: 1.5 }}>
                  <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} alignItems={{ xs: 'flex-start', sm: 'center' }}>
                    <Box sx={{ flex: 1, minWidth: 0 }}>
                      <Typography variant="body2" fontWeight={700} noWrap>
                        {venue.name}
                      </Typography>
                      <Typography variant="caption" color="text.secondary" display="block">
                        {[venue.neighborhood, `${venue.city} - ${venue.state}`].filter(Boolean).join(' · ')}
                      </Typography>
                      {venue.missingFields && venue.missingFields.length > 0 && (
                        <Stack direction="row" spacing={0.5} useFlexGap flexWrap="wrap" sx={{ mt: 0.75 }}>
                          {venue.missingFields.slice(0, 4).map((field) => (
                            <Chip key={field} size="small" variant="outlined" color="warning" label={`Falta ${field}`} />
                          ))}
                        </Stack>
                      )}
                    </Box>
                    <Button
                      size="small"
                      variant="contained"
                      onClick={() => navigate(`/location/${venue.locationId}`)}
                      sx={{ flexShrink: 0 }}
                    >
                      Contribuir
                    </Button>
                  </Stack>
                </Paper>
              ))}
            </Stack>
          )
        )}
      </CardContent>
    </Card>
  );
};

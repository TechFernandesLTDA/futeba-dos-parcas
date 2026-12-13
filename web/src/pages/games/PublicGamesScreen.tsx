import React, { useState, useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import {
  Box,
  Button,
  Card,
  CardActionArea,
  CardContent,
  Chip,
  CircularProgress,
  IconButton,
  InputAdornment,
  LinearProgress,
  Skeleton,
  Stack,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
  Typography,
  alpha,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import Grid from '@mui/material/Unstable_Grid2';
import {
  Refresh as RefreshIcon,
  CalendarToday as CalendarIcon,
  LocationOn as LocationIcon,
  Group as GroupIcon,
  SportsSoccer as SoccerIcon,
  Wc as GenderIcon,
  Search as SearchIcon,
  Close as CloseIcon,
} from '@mui/icons-material';
import { usePublicGames, useJoinPublicGame } from '../../hooks/usePublicGames';
import { EmptyState } from '../../components/common/EmptyState';
import { ErrorState } from '../../components/common/ErrorState';
import { PageContainer } from '../../components/common/PageContainer';
import { ScreenHeader } from '../../components/common/ScreenHeader';
import { PositionChoiceDialog } from '../game/PositionChoiceDialog';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { useDebounce } from '../../hooks/useDebounce';
import { Game, FIELD_TYPE_LABELS, FieldType, GameGender } from '../../types/game';
import { resolveExpectedPayment } from '../../utils/gamePayment';
import { formatBRL } from '../../utils/formatCurrency';
import { useTranslation } from 'react-i18next';
import { formatGameDate } from '../../utils/dateFormatters';

export const PublicGamesScreen: React.FC = () => {
  const { t } = useTranslation();
  const theme = useTheme();
  const isMobile = useMediaQuery(theme.breakpoints.down('sm'));
  const navigate = useNavigate();
  useDocumentTitle(t('games.public.title'));
  const goBack = useNavigateBack('/?tab=1');
  const { data: games, loading: isLoading, error, refetch } = usePublicGames('open');
  const joinGame = useJoinPublicGame();
  const [joiningId, setJoiningId] = useState<string | null>(null);
  const [positionTargetGame, setPositionTargetGame] = useState<Game | null>(null);
  const [searchQuery, setSearchQuery] = useState('');
  const debouncedSearch = useDebounce(searchQuery, 250);
  const [genderFilter, setGenderFilter] = useState<'all' | GameGender>('all');
  const [fieldTypeFilter, setFieldTypeFilter] = useState<'all' | FieldType>('all');

  const filteredGames = useMemo(() => {
    if (!games) return [];
    return games.filter((g: Game) => {
      if (genderFilter !== 'all' && (g.gender ?? 'MIXED') !== genderFilter) return false;
      if (fieldTypeFilter !== 'all' && g.fieldType !== fieldTypeFilter) return false;
      if (debouncedSearch.trim()) {
        const q = debouncedSearch.trim().toLowerCase();
        const hay = `${g.locationName ?? ''} ${g.locationAddress ?? ''} ${g.groupName ?? ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }, [games, genderFilter, fieldTypeFilter, debouncedSearch]);

  const handleConfirmPositionJoin = async (position: 'FIELD' | 'GOALKEEPER') => {
    if (!positionTargetGame) return;
    setJoiningId(positionTargetGame.id);
    try {
      await joinGame.mutateAsync({ game: positionTargetGame, position });
      setPositionTargetGame(null);
    } finally {
      setJoiningId(null);
    }
  };

  return (
    <Box sx={{ pb: 4 }}>
      <ScreenHeader
        title={t('games.public.title')}
        subtitle={t('games.public.info')}
        maxWidth="dashboard"
        onBack={goBack}
        backAriaLabel={t('a11y.back')}
        actions={
          <IconButton onClick={() => refetch()} aria-label={t('a11y.refresh')}>
            <RefreshIcon />
          </IconButton>
        }
      />

      <PageContainer maxWidth="dashboard">
        {/* Busca e filtros */}
        <Card component="search" sx={{ display: 'block', mb: 2.5, borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 1.5, sm: 2 }, '&:last-child': { pb: { xs: 1.5, sm: 2 } } }}>
            <TextField
              fullWidth
              size="small"
              placeholder={t('games.search.placeholder')}
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              inputProps={{ 'aria-label': t('games.search.placeholder'), type: 'search' }}
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <SearchIcon color="action" />
                  </InputAdornment>
                ),
                endAdornment: searchQuery ? (
                  <InputAdornment position="end">
                    <IconButton size="small" onClick={() => setSearchQuery('')} aria-label={t('games.search.clear')}>
                      <CloseIcon fontSize="small" />
                    </IconButton>
                  </InputAdornment>
                ) : null,
              }}
              sx={{ mb: 1.5 }}
            />

            <Box
              sx={{
                display: 'flex',
                alignItems: 'center',
                gap: 1.5,
                overflowX: 'auto',
                scrollbarWidth: 'none',
                '&::-webkit-scrollbar': { display: 'none' },
              }}
            >
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75, flexShrink: 0 }}>
                <GenderIcon fontSize="small" color="action" />
                <ToggleButtonGroup
                  value={genderFilter}
                  exclusive
                  onChange={(_, v: 'all' | GameGender | null) => { if (v !== null) setGenderFilter(v); }}
                  size="small"
                  aria-label={t('games.genderFilter.ariaLabel')}
                >
                  <ToggleButton value="all" sx={{ px: 1.25, py: 0.4, textTransform: 'none', fontSize: '0.78rem', fontWeight: 600 }}>
                    {t('games.genderFilter.all')}
                  </ToggleButton>
                  <ToggleButton value="MALE" sx={{ px: 1.25, py: 0.4, textTransform: 'none', fontSize: '0.78rem', fontWeight: 600 }}>
                    {t('games.genderFilter.male')}
                  </ToggleButton>
                  <ToggleButton value="FEMALE" sx={{ px: 1.25, py: 0.4, textTransform: 'none', fontSize: '0.78rem', fontWeight: 600 }}>
                    {t('games.genderFilter.female')}
                  </ToggleButton>
                  <ToggleButton value="MIXED" sx={{ px: 1.25, py: 0.4, textTransform: 'none', fontSize: '0.78rem', fontWeight: 600 }}>
                    {t('games.genderFilter.mixed')}
                  </ToggleButton>
                </ToggleButtonGroup>
              </Box>

              <Box sx={{ display: 'flex', gap: 0.75, flexShrink: 0 }}>
                <Chip
                  size="small"
                  label={t('games.tabs.all')}
                  clickable
                  color={fieldTypeFilter === 'all' ? 'primary' : 'default'}
                  variant={fieldTypeFilter === 'all' ? 'filled' : 'outlined'}
                  onClick={() => setFieldTypeFilter('all')}
                  sx={{ borderRadius: 999, fontWeight: 600 }}
                />
                {(Object.entries(FIELD_TYPE_LABELS) as [FieldType, string][]).map(([type, label]) => (
                  <Chip
                    key={type}
                    size="small"
                    label={label}
                    clickable
                    color={fieldTypeFilter === type ? 'primary' : 'default'}
                    variant={fieldTypeFilter === type ? 'filled' : 'outlined'}
                    onClick={() => setFieldTypeFilter(type)}
                    sx={{ borderRadius: 999, fontWeight: 600 }}
                  />
                ))}
              </Box>
            </Box>
          </CardContent>
        </Card>

        {isLoading && (
          <Grid container spacing={2}>
            {Array.from({ length: 6 }).map((_, i) => (
              <Grid key={i} xs={12} md={6} xl={4}>
                <Card sx={{ borderRadius: 3.5 }}>
                  <CardContent>
                    <Skeleton width="40%" height={22} />
                    <Skeleton width="75%" height={28} sx={{ mt: 0.5 }} />
                    <Skeleton width="90%" />
                    <Skeleton variant="rounded" height={6} sx={{ mt: 2, borderRadius: 3 }} />
                    <Skeleton variant="rounded" height={40} sx={{ mt: 2, borderRadius: 999 }} />
                  </CardContent>
                </Card>
              </Grid>
            ))}
          </Grid>
        )}

        {!isLoading && error && (
          <ErrorState
            message={error}
            onRetry={() => refetch()}
            retryLabel={t('common.retry')}
          />
        )}

        {!isLoading && !error && filteredGames.length === 0 && (
          <EmptyState
            arte="prancheta_vazia"
            icon={<SoccerIcon />}
            title={t('games.public.empty')}
            description={t('games.public.emptyDesc')}
          />
        )}

        {!isLoading && !error && filteredGames.length > 0 && (
          <Grid container spacing={2}>
            {filteredGames.map((game) => {
              const isFull = game.maxPlayers > 0 && game.playersCount >= game.maxPlayers;
              const progress = game.maxPlayers > 0 ? Math.min(100, (game.playersCount / game.maxPlayers) * 100) : 0;
              const expectedPayment = resolveExpectedPayment(game);
              return (
                <Grid key={game.id} xs={12} md={6} xl={4}>
                  <Card sx={{ height: '100%', borderRadius: 3.5, display: 'flex', flexDirection: 'column' }}>
                    <CardActionArea onClick={() => navigate(`/game/${game.id}`)} sx={{ flex: 1, display: 'flex', flexDirection: 'column', alignItems: 'stretch' }}>
                      <CardContent sx={{ p: 2.25, flex: 1, display: 'flex', flexDirection: 'column' }}>
                        <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, mb: 1 }}>
                          <Stack direction="row" spacing={0.75} alignItems="center" flexWrap="wrap" useFlexGap>
                            <Chip
                              icon={<SoccerIcon />}
                              label={FIELD_TYPE_LABELS[game.fieldType] || 'Society'}
                              size="small"
                              variant="outlined"
                              sx={{ fontWeight: 600 }}
                            />
                            {(game.gender === 'MALE' || game.gender === 'FEMALE') && (
                              <Chip
                                label={game.gender === 'MALE' ? t('games.genderFilter.male') : t('games.genderFilter.female')}
                                size="small"
                                sx={{
                                  fontWeight: 600,
                                  bgcolor: alpha(
                                    game.gender === 'MALE' ? theme.palette.info.main : theme.palette.secondary.main,
                                    0.12,
                                  ),
                                  color: theme.palette.mode === 'dark'
                                    ? (game.gender === 'MALE' ? theme.palette.info.light : theme.palette.secondary.light)
                                    : (game.gender === 'MALE' ? theme.palette.info.dark : theme.palette.secondary.dark),
                                }}
                              />
                            )}
                          </Stack>
                          {expectedPayment > 0 && (
                            <Typography variant="subtitle2" fontWeight={800} color="primary.main" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                              {formatBRL(expectedPayment)}
                            </Typography>
                          )}
                        </Box>

                        <Typography variant="h6" fontWeight={800} sx={{ overflowWrap: 'anywhere', lineHeight: 1.25 }}>
                          {game.locationName || 'Pelada'}
                        </Typography>

                        <Stack spacing={0.5} sx={{ mt: 1, mb: 1.5 }}>
                          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75 }}>
                            <CalendarIcon sx={{ fontSize: 16, color: 'text.secondary' }} />
                            <Typography variant="body2" color="text.secondary" fontWeight={500}>
                              {formatGameDate(game.date)} · {game.time}
                            </Typography>
                          </Box>
                          {game.locationAddress && (
                            <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75 }}>
                              <LocationIcon sx={{ fontSize: 16, color: 'text.secondary', flexShrink: 0 }} />
                              <Typography variant="caption" color="text.secondary" noWrap>
                                {game.locationAddress}
                              </Typography>
                            </Box>
                          )}
                        </Stack>

                        <Box sx={{ mt: 'auto' }}>
                          <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 0.5 }}>
                            <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                              <GroupIcon sx={{ fontSize: 16, color: isFull ? 'error.main' : 'primary.main' }} />
                              <Typography variant="body2" fontWeight={700} color={isFull ? 'error.main' : 'text.primary'} sx={{ fontVariantNumeric: 'tabular-nums' }}>
                                {game.playersCount ?? 0}/{game.maxPlayers}
                              </Typography>
                            </Box>
                            {isFull && <Chip label={t('games.public.full')} color="error" size="small" />}
                          </Box>
                          <LinearProgress
                            variant="determinate"
                            value={progress}
                            sx={{
                              height: 6,
                              borderRadius: 3,
                              bgcolor: alpha(theme.palette.primary.main, 0.1),
                              '& .MuiLinearProgress-bar': {
                                borderRadius: 3,
                                bgcolor: isFull ? 'error.main' : 'primary.main',
                              },
                            }}
                          />
                        </Box>
                      </CardContent>
                    </CardActionArea>

                    {!isFull && (
                      <Box sx={{ px: 2.25, pb: 2, pt: 0.5 }}>
                        <Button
                          variant="contained"
                          fullWidth
                          size="small"
                          disabled={joiningId === game.id}
                          onClick={() => setPositionTargetGame(game)}
                          sx={{ minHeight: 42, borderRadius: 999, fontWeight: 700 }}
                        >
                          {joiningId === game.id ? (
                            <CircularProgress size={20} color="inherit" />
                          ) : (
                            t('games.public.join')
                          )}
                        </Button>
                      </Box>
                    )}
                  </Card>
                </Grid>
              );
            })}
          </Grid>
        )}
      </PageContainer>

      {positionTargetGame && (
        <PositionChoiceDialog
          open={Boolean(positionTargetGame)}
          fullScreen={isMobile}
          loading={joiningId === positionTargetGame.id}
          expectedPayment={resolveExpectedPayment(positionTargetGame)}
          totalCost={positionTargetGame.totalCost}
          playersFull={positionTargetGame.playersCount >= positionTargetGame.maxPlayers}
          goalkeepersFull={positionTargetGame.goalkeepersCount >= positionTargetGame.maxGoalkeepers}
          onClose={() => setPositionTargetGame(null)}
          onConfirm={handleConfirmPositionJoin}
        />
      )}
    </Box>
  );
};

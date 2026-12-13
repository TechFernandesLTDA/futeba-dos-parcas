import { useState, useMemo, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Box,
  Typography,
  Card,
  CardContent,
  CardActionArea,
  Chip,
  TextField,
  InputAdornment,
  Tabs,
  Tab,
  Skeleton,
  LinearProgress,
  Button,
  alpha,
  useTheme,
  useMediaQuery,
  IconButton,
  ToggleButtonGroup,
  ToggleButton,
} from '@mui/material';
import Grid from '@mui/material/Unstable_Grid2';
import {
  Add,
  Search,
  CalendarMonth,
  LocationOn,
  People,
  SportsSoccer,
  Close,
  FilterListOff,
  SortByAlpha,
  EventAvailable,
  AccessTime,
  Wc as GenderIcon,
  Public as PublicIcon,
} from '@mui/icons-material';
import { FIELD_TYPE_LABELS, GameStatus, GameGender, getStatusChipColors } from '../../../types/game';
import { pageSpacing } from '../../../theme/pageTokens';
import { useGames } from '../../../hooks/useGames';
import { useGroups } from '../../../hooks/useGroups';
import { useDebounce } from '../../../hooks/useDebounce';
import { formatGameDate } from '../../../utils/dateFormatters';
import { formatBRL } from '../../../utils/formatCurrency';
import { useTranslation } from 'react-i18next';
import { ErrorState } from '../../../components/common/ErrorState';
import { EmptyState } from '../../../components/common/EmptyState';
import { PageContainer } from '../../../components/common/PageContainer';
import { PullToRefresh } from '../../../components/common/PullToRefresh';
import { useDocumentTitle } from '../../../hooks/useDocumentTitle';
import { ScreenFab } from '../../../components/layout';
import { getGameStartTime, sortGamesForDisplay } from '../../../utils/gameSorting';
import { resolveExpectedPayment } from '../../../utils/gamePayment';

const livePulseKeyframes = {
  '@keyframes livePulse': {
    '0%': { opacity: 1 },
    '50%': { opacity: 0.3 },
    '100%': { opacity: 1 },
  },
};

type FilterStatus = 'all' | GameStatus;
type SortBy = 'date' | 'spots' | 'nearest';

const ACTIVE_STATUSES: GameStatus[] = ['SCHEDULED', 'CONFIRMED', 'LIVE'];
const ACTIVE_GAME_DISPLAY_GRACE_MS = 4 * 60 * 60 * 1000;

const SORT_OPTIONS: { value: SortBy; labelKey: string; icon: React.ReactNode }[] = [
  { value: 'date', labelKey: 'games.sort.date', icon: <CalendarMonth fontSize="small" /> },
  { value: 'spots', labelKey: 'games.sort.spots', icon: <EventAvailable fontSize="small" /> },
  { value: 'nearest', labelKey: 'games.sort.nearest', icon: <AccessTime fontSize="small" /> },
];

function getActiveGamesThreshold() {
  return new Date(Date.now() - ACTIVE_GAME_DISPLAY_GRACE_MS);
}

function isExpiredActiveGame(game: { status: GameStatus; dateTime?: Date; date: string; time?: string }): boolean {
  if (!ACTIVE_STATUSES.includes(game.status)) return false;
  const startTime = getGameStartTime(game);
  if (startTime === null) return false;
  return startTime + ACTIVE_GAME_DISPLAY_GRACE_MS < Date.now();
}

export function GamesTab() {
  const navigate = useNavigate();
  const theme = useTheme();
  const isLg = useMediaQuery(theme.breakpoints.up('lg'));
  const { t } = useTranslation();
  useDocumentTitle(t('nav.games'));
  const [searchQuery, setSearchQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<FilterStatus>('all');
  const [sortBy, setSortBy] = useState<SortBy>('date');
  const [genderFilter, setGenderFilter] = useState<'all' | GameGender>('all');
  const [onlyOpenSpots, setOnlyOpenSpots] = useState(false);
  const debouncedSearch = useDebounce(searchQuery, 300);
  const activeGamesThreshold = useMemo(() => getActiveGamesThreshold(), []);
  const { groups, loading: groupsLoading } = useGroups();

  const memberGroupIdsKey = groups.map((group) => group.id).filter(Boolean).sort().join(',');
  const gamesQueryFilters = useMemo(() => ({
    ...(statusFilter === 'all'
      ? { statuses: ACTIVE_STATUSES, startDateTime: activeGamesThreshold }
      : {
          status: statusFilter,
          ...(ACTIVE_STATUSES.includes(statusFilter) ? { startDateTime: activeGamesThreshold } : {}),
        }),
    limitCount: statusFilter === 'all' ? 150 : 100,
    orderDirection: statusFilter === 'FINISHED' ? 'desc' as const : 'asc' as const,
    memberGroupIds: memberGroupIdsKey ? memberGroupIdsKey.split(',') : undefined,
  }), [activeGamesThreshold, memberGroupIdsKey, statusFilter]);

  const { games, loading, error, refetch } = useGames(gamesQueryFilters, { enabled: !groupsLoading });
  const hasGroups = groups.length > 0;
  const ownerGroups = groups.filter((group) => group.role === 'OWNER');
  const hasQualifiedOwnerGroup = ownerGroups.some((group) => (group.memberCount ?? 0) >= 5);

  const hasActiveFilters = searchQuery !== '' || statusFilter !== 'all' || genderFilter !== 'all' || onlyOpenSpots;

  const clearFilters = useCallback(() => {
    setSearchQuery('');
    setStatusFilter('all');
    setGenderFilter('all');
    setOnlyOpenSpots(false);
  }, []);

  const filteredGames = useMemo(() => {
    let result = games.filter((game) => {
      if (statusFilter !== 'all') return true;
      return !isExpiredActiveGame(game);
    });

    if (statusFilter !== 'all') {
      result = result.filter(game => game.status === statusFilter);
    }

    if (genderFilter !== 'all') {
      result = result.filter(game => (game.gender ?? 'MIXED') === genderFilter);
    }

    if (onlyOpenSpots) {
      result = result.filter(game => game.maxPlayers > 0 && game.playersCount < game.maxPlayers);
    }

    if (debouncedSearch) {
      const query = debouncedSearch.toLowerCase();
      result = result.filter(
        game =>
          game.locationName?.toLowerCase().includes(query) ||
          (game.locationAddress?.toLowerCase() || '').includes(query) ||
          (game.groupName?.toLowerCase() || '').includes(query)
      );
    }

    return sortGamesForDisplay(result, sortBy, statusFilter);
  }, [games, debouncedSearch, statusFilter, genderFilter, onlyOpenSpots, sortBy]);

  const handleCardClick = useCallback((gameId: string) => {
    navigate(`/game/${gameId}`);
  }, [navigate]);

  const handleRefresh = useCallback(async () => {
    await refetch();
  }, [refetch]);

  return (
    <PullToRefresh onRefresh={handleRefresh}>
      <PageContainer maxWidth="dashboard" sx={{ pt: { xs: 1.5, md: 2.5 } }}>
        {/* Header + Filters Card 2027 */}
        <Card
          role="search"
          sx={{
            display: 'block',
            position: 'sticky',
            top: { xs: 0, md: 8 },
            zIndex: 5,
            borderRadius: 3.5,
            mb: 2,
            bgcolor: alpha(theme.palette.background.paper, 0.92),
            backdropFilter: 'blur(14px)',
          }}
        >
          <CardContent sx={{ p: { xs: 1.5, sm: 2 }, '&:last-child': { pb: { xs: 1.5, sm: 2 } } }}>
            {/* Header com título + atalhos (md+) */}
            <Box
              sx={{
                display: { xs: 'none', md: 'flex' },
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: 1.5,
                mb: 1.5,
              }}
            >
              <Typography variant="h5" fontWeight={800} sx={{ letterSpacing: '-0.02em' }}>
                {t('games.title')}
              </Typography>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                <Button
                  variant="outlined"
                  startIcon={<PublicIcon />}
                  onClick={() => navigate('/public-games')}
                  sx={{ borderRadius: 999, px: 2, fontWeight: 600 }}
                >
                  {t('games.public.title')}
                </Button>
                <Button
                  variant="contained"
                  startIcon={<Add />}
                  onClick={() => navigate('/game/create')}
                  sx={{ borderRadius: 999, px: 2.5, fontWeight: 700 }}
                >
                  {t('games.createGame')}
                </Button>
              </Box>
            </Box>

            <TextField
              fullWidth
              size="small"
              placeholder={t('games.search.placeholder')}
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              inputProps={{
                'aria-label': t('games.search.placeholder'),
                type: 'search',
                autoCapitalize: 'none',
                spellCheck: false,
              }}
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <Search color="action" />
                  </InputAdornment>
                ),
                endAdornment: searchQuery ? (
                  <InputAdornment position="end">
                    <IconButton size="small" onClick={() => setSearchQuery('')} edge="end" aria-label={t('games.search.clear')} sx={{ minWidth: 44, minHeight: 44 }}>
                      <Close fontSize="small" />
                    </IconButton>
                  </InputAdornment>
                ) : null,
              }}
              sx={{ mb: 1 }}
            />

            <Box sx={{ display: 'flex', alignItems: 'center', borderBottom: 1, borderColor: 'divider', mb: 1.25 }}>
              <Tabs
                value={statusFilter}
                onChange={(_, value) => setStatusFilter(value)}
                aria-label={t('games.search.filterByStatus')}
                variant="scrollable"
                scrollButtons="auto"
                sx={{ minHeight: 38, flex: 1 }}
              >
                <Tab value="all" label={t('games.tabs.all')} sx={{ minHeight: 38, py: 0, fontWeight: 600 }} />
                <Tab value="SCHEDULED" label={t('games.tabs.scheduled')} sx={{ minHeight: 38, py: 0, fontWeight: 600 }} />
                <Tab value="CONFIRMED" label={t('games.tabs.confirmed')} sx={{ minHeight: 38, py: 0, fontWeight: 600 }} />
                <Tab value="LIVE" label={t('games.tabs.live')} sx={{ minHeight: 38, py: 0, fontWeight: 600 }} />
                <Tab value="FINISHED" label={t('games.tabs.finished')} sx={{ minHeight: 38, py: 0, fontWeight: 600 }} />
              </Tabs>
              {hasActiveFilters && (
                <IconButton onClick={clearFilters} sx={{ ml: 0.5 }} aria-label={t('games.search.clearFilters')}>
                  <FilterListOff fontSize="small" />
                </IconButton>
              )}
            </Box>

            {/* Controles horizontais em faixa única com scroll suave no mobile (zero overflow em 360px) */}
            <Box
              sx={{
                display: 'flex',
                alignItems: 'center',
                gap: 1.25,
                overflowX: 'auto',
                pb: 0.25,
                scrollbarWidth: 'none',
                '&::-webkit-scrollbar': { display: 'none' },
              }}
            >
              <Box sx={{ display: 'flex', alignItems: 'center', flexShrink: 0 }}>
                <SortByAlpha fontSize="small" color="action" sx={{ mr: 0.75, flexShrink: 0 }} />
                <ToggleButtonGroup
                  value={sortBy}
                  exclusive
                  onChange={(_, v: SortBy | null) => { if (v !== null) setSortBy(v); }}
                  size="small"
                  sx={{ flexWrap: 'nowrap' }}
                >
                  {SORT_OPTIONS.map((opt) => (
                    <ToggleButton
                      key={opt.value}
                      value={opt.value}
                      aria-label={t(opt.labelKey)}
                      sx={{ px: 1.25, py: 0.35, textTransform: 'none', fontSize: '0.76rem', gap: 0.5, fontWeight: 600, whiteSpace: 'nowrap' }}
                    >
                      {opt.icon}
                      {t(opt.labelKey)}
                    </ToggleButton>
                  ))}
                </ToggleButtonGroup>
              </Box>

              <Box sx={{ display: 'flex', alignItems: 'center', flexShrink: 0 }}>
                <GenderIcon fontSize="small" color="action" sx={{ mr: 0.75, flexShrink: 0 }} />
                <ToggleButtonGroup
                  value={genderFilter}
                  exclusive
                  onChange={(_, v: 'all' | GameGender | null) => { if (v !== null) setGenderFilter(v); }}
                  size="small"
                  aria-label={t('games.genderFilter.all')}
                  sx={{ flexWrap: 'nowrap' }}
                >
                  <ToggleButton value="all" sx={{ px: 1.25, py: 0.35, textTransform: 'none', fontSize: '0.76rem', fontWeight: 600, whiteSpace: 'nowrap' }}>
                    {t('games.genderFilter.all')}
                  </ToggleButton>
                  <ToggleButton value="MALE" sx={{ px: 1.25, py: 0.35, textTransform: 'none', fontSize: '0.76rem', fontWeight: 600, whiteSpace: 'nowrap' }}>
                    {t('games.genderFilter.male')}
                  </ToggleButton>
                  <ToggleButton value="FEMALE" sx={{ px: 1.25, py: 0.35, textTransform: 'none', fontSize: '0.76rem', fontWeight: 600, whiteSpace: 'nowrap' }}>
                    {t('games.genderFilter.female')}
                  </ToggleButton>
                  <ToggleButton value="MIXED" sx={{ px: 1.25, py: 0.35, textTransform: 'none', fontSize: '0.76rem', fontWeight: 600, whiteSpace: 'nowrap' }}>
                    {t('games.genderFilter.mixed')}
                  </ToggleButton>
                </ToggleButtonGroup>
              </Box>

              <Chip
                size="small"
                clickable
                color={onlyOpenSpots ? 'primary' : 'default'}
                variant={onlyOpenSpots ? 'filled' : 'outlined'}
                label={t('games.sort.spots')}
                onClick={() => setOnlyOpenSpots((prev) => !prev)}
                aria-pressed={onlyOpenSpots}
                sx={{ flexShrink: 0, borderRadius: 999, fontWeight: 600, minHeight: 32 }}
              />
            </Box>
          </CardContent>
        </Card>

        <Box sx={{ pt: 0.5 }}>
          {error ? (
            <ErrorState
              message={error}
              onRetry={() => refetch()}
              retryLabel={t('common.retry')}
            />
          ) : loading || groupsLoading ? (
            <Grid container spacing={{ xs: 2, md: 1.5, xl: 2 }}>
              {Array.from({ length: 8 }).map((_, i) => (
                <Grid xs={12} md={6} lg={4} xl={3} key={i}>
                  <Card sx={{ borderRadius: 3.5 }}>
                    <CardContent>
                      <Box sx={{ display: 'flex', gap: 0.5, mb: 1 }}>
                        <Skeleton variant="rounded" width={70} height={22} />
                        <Skeleton variant="rounded" width={60} height={22} />
                      </Box>
                      <Skeleton variant="text" width="70%" height={28} />
                      <Skeleton variant="text" width="55%" />
                      <Skeleton variant="text" width="45%" />
                      <Skeleton variant="rectangular" height={6} sx={{ borderRadius: 3, mt: 2 }} />
                    </CardContent>
                  </Card>
                </Grid>
              ))}
            </Grid>
          ) : filteredGames.length === 0 ? (
            <EmptyState
              arte={hasActiveFilters ? 'lupa' : hasQualifiedOwnerGroup ? 'prancheta_vazia' : 'coletes_varal'}
              icon={hasActiveFilters || hasQualifiedOwnerGroup ? <SportsSoccer /> : <People />}
              title={
                hasActiveFilters
                  ? t('games.empty.filteredTitle')
                  : hasQualifiedOwnerGroup
                    ? t('games.empty.noScheduledTitle')
                    : hasGroups
                      ? t('games.empty.noQualifiedGroupTitle')
                    : t('games.empty.joinGroupTitle')
              }
              description={
                hasActiveFilters
                  ? t('games.empty.filteredDesc')
                  : !hasGroups
                    ? t('games.empty.joinGroupDesc')
                    : !hasQualifiedOwnerGroup
                      ? t('games.empty.noQualifiedGroupDesc')
                    : statusFilter === 'all'
                      ? t('games.empty.noneAvailable')
                      : statusFilter === 'SCHEDULED'
                        ? t('games.empty.noneOpen')
                        : statusFilter === 'LIVE'
                          ? t('games.empty.noneLive')
                          : t('games.empty.noneFinished')
              }
              actionLabel={hasActiveFilters ? t('games.empty.clearFilters') : hasQualifiedOwnerGroup ? t('games.createGame') : hasGroups ? t('common.viewGroups') : t('groups.discoverGroupsBtn')}
              actionIcon={hasActiveFilters ? <FilterListOff /> : hasQualifiedOwnerGroup ? <Add /> : <People />}
              onAction={hasActiveFilters ? clearFilters : () => navigate(hasQualifiedOwnerGroup ? '/game/create' : hasGroups ? '/?tab=2' : '/groups/discover')}
              secondaryActionLabel={!hasActiveFilters && !hasQualifiedOwnerGroup ? t('groups.createGroup') : undefined}
              secondaryActionIcon={!hasActiveFilters && !hasQualifiedOwnerGroup ? <Add /> : undefined}
              onSecondaryAction={!hasActiveFilters && !hasQualifiedOwnerGroup ? () => navigate('/group/create') : undefined}
            />
          ) : (
            <Box sx={{ px: isLg ? 0.5 : 0 }}>
              <Grid container spacing={{ xs: 2, md: 1.75, xl: 2 }} className="stagger-fade-in">
                {filteredGames.map((game) => {
                  const progress = game.maxPlayers > 0 ? Math.min((game.playersCount / game.maxPlayers) * 100, 100) : 0;
                  const isFull = game.maxPlayers > 0 && game.playersCount >= game.maxPlayers;
                  const isLive = game.status === 'LIVE';
                  const expectedPayment = resolveExpectedPayment(game);
                  const sc = getStatusChipColors(theme, game.status);

                  return (
                    <Grid xs={12} md={6} lg={4} xl={3} key={game.id}>
                      <Card
                        sx={{
                          height: '100%',
                          borderRadius: 3.5,
                          display: 'flex',
                          flexDirection: 'column',
                          ...(isLive ? { borderLeft: `3.5px solid ${theme.palette.error.main}` } : {}),
                        }}
                      >
                        <CardActionArea
                          onClick={() => handleCardClick(game.id)}
                          sx={{ height: '100%', display: 'flex', flexDirection: 'column', alignItems: 'stretch' }}
                        >
                          <CardContent sx={{ p: 2, flex: 1, display: 'flex', flexDirection: 'column', '&:last-child': { pb: 2 } }}>
                            {/* Topo: Status + Campo + Preço */}
                            <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 1, mb: 1 }}>
                              <Box sx={{ display: 'flex', gap: 0.5, alignItems: 'center', flexWrap: 'wrap', minWidth: 0 }}>
                                <Chip
                                  label={sc.label || game.status}
                                  size="small"
                                  sx={{
                                    bgcolor: alpha(sc.color, 0.15),
                                    color: sc.color,
                                    fontWeight: 700,
                                    fontSize: '0.73rem',
                                    height: 22,
                                  }}
                                />
                                {isLive && (
                                  <Box
                                    aria-hidden="true"
                                    sx={{
                                      width: 8,
                                      height: 8,
                                      borderRadius: '50%',
                                      bgcolor: theme.palette.error.main,
                                      animation: 'livePulse 1.5s ease-in-out infinite',
                                      ...livePulseKeyframes,
                                    }}
                                  />
                                )}
                                {game.fieldType && (
                                  <Chip
                                    label={FIELD_TYPE_LABELS[game.fieldType] || game.fieldType}
                                    size="small"
                                    variant="outlined"
                                    sx={{ fontSize: '0.72rem', height: 20 }}
                                  />
                                )}
                              </Box>

                              {game.status === 'SCHEDULED' && expectedPayment > 0 && (
                                <Typography
                                  variant="body2"
                                  fontWeight={800}
                                  color="primary.main"
                                  sx={{ flexShrink: 0, fontVariantNumeric: 'tabular-nums' }}
                                >
                                  {formatBRL(expectedPayment)}
                                </Typography>
                              )}
                              {(game.status === 'LIVE' || game.status === 'FINISHED') && (
                                <Typography variant="subtitle1" fontWeight={800} sx={{ flexShrink: 0, fontVariantNumeric: 'tabular-nums' }}>
                                  {game.team1Score ?? 0} - {game.team2Score ?? 0}
                                </Typography>
                              )}
                            </Box>

                            <Typography variant="subtitle1" fontWeight={800} noWrap sx={{ letterSpacing: '-0.01em', mb: 0.75 }}>
                              {game.locationName || 'Local não definido'}
                            </Typography>

                            <Box sx={{ display: 'flex', flexDirection: 'column', gap: 0.4, mb: 1.5 }}>
                              <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                                <CalendarMonth fontSize="small" color="action" sx={{ fontSize: 16 }} />
                                <Typography variant="body2" color="text.secondary" fontWeight={500}>
                                  {formatGameDate(game.date)}{game.time ? ` às ${game.time}` : ''}
                                </Typography>
                              </Box>
                              {game.locationAddress && (
                                <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                                  <LocationOn fontSize="small" color="action" sx={{ fontSize: 16, flexShrink: 0 }} />
                                  <Typography variant="caption" color="text.secondary" noWrap>
                                    {game.locationAddress}
                                  </Typography>
                                </Box>
                              )}
                            </Box>

                            <Box sx={{ mt: 'auto' }}>
                              <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 0.5 }}>
                                <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                                  <People fontSize="small" color={isFull ? 'error' : 'primary'} sx={{ fontSize: 16 }} />
                                  <Typography
                                    variant="body2"
                                    fontWeight={600}
                                    color={isFull ? 'error.main' : 'text.primary'}
                                    sx={{ fontVariantNumeric: 'tabular-nums' }}
                                  >
                                    {game.playersCount}/{game.maxPlayers} jogadores
                                  </Typography>
                                </Box>
                                {(game.gender === 'MALE' || game.gender === 'FEMALE') && (
                                  <Typography variant="caption" color="text.secondary" fontWeight={600}>
                                    {game.gender === 'MALE' ? t('games.genderFilter.male') : t('games.genderFilter.female')}
                                  </Typography>
                                )}
                              </Box>

                              {game.status === 'SCHEDULED' && (
                                <LinearProgress
                                  variant="determinate"
                                  value={progress}
                                  sx={{
                                    height: 6,
                                    borderRadius: 3,
                                    bgcolor: alpha(theme.palette.primary.main, 0.1),
                                    '& .MuiLinearProgress-bar': {
                                      borderRadius: 3,
                                      bgcolor: isFull ? theme.palette.error.main : theme.palette.primary.main,
                                    },
                                  }}
                                />
                              )}

                              {game.groupName && (
                                <Typography variant="caption" color="text.secondary" noWrap sx={{ mt: 1, display: 'block', fontWeight: 500 }}>
                                  {game.groupName}
                                </Typography>
                              )}
                            </Box>
                          </CardContent>
                        </CardActionArea>
                      </Card>
                    </Grid>
                  );
                })}
              </Grid>
            </Box>
          )}
        </Box>

        <ScreenFab
          icon={<Add />}
          aria-label={t('games.createGame')}
          onClick={() => navigate('/game/create')}
          sx={{
            display: { xs: 'flex', md: 'none' },
            bottom: { xs: pageSpacing.bottomBarHeight + 16, md: 24 },
            right: { xs: 16, md: 24 },
          }}
        />
      </PageContainer>
    </PullToRefresh>
  );
}

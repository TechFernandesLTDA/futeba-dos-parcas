import { useState, useMemo, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import {
  Box,
  Typography,
  Card,
  CardContent,
  CardActionArea,
  Avatar,
  TextField,
  InputAdornment,
  Skeleton,
  Button,
  IconButton,
  useTheme,
  Stack,
  Chip,
  alpha,
} from '@mui/material';
import Grid from '@mui/material/Unstable_Grid2';
import {
  Add,
  Search,
  People,
  Lock,
  Public,
  Star,
  Event,
  Close,
  Explore,
  Groups as GroupsIcon,
  ArrowForward,
} from '@mui/icons-material';
import { useGroups } from '../../../hooks/useGroups';
import { useGroupFinishedGameCounts } from '../../../hooks/useGroupFinishedGameCounts';
import { iconSizes } from '../../../theme/iconSizes';
import { pageSpacing } from '../../../theme/pageTokens';
import { PullToRefresh } from '../../../components/common/PullToRefresh';
import { useDebounce } from '../../../hooks/useDebounce';
import { formatDateShort } from '../../../utils/dateFormatters';
import { getPrimaryOnTint } from '../../../theme';
import { ErrorState } from '../../../components/common/ErrorState';
import { EmptyState } from '../../../components/common/EmptyState';
import { PageContainer } from '../../../components/common/PageContainer';
import { ScreenFab } from '../../../components/layout';

type GroupQuickFilter = 'all' | 'owner' | 'public' | 'private';

export function GroupsTab() {
  const navigate = useNavigate();
  const theme = useTheme();
  const { t } = useTranslation();
  const [searchQuery, setSearchQuery] = useState('');
  const [quickFilter, setQuickFilter] = useState<GroupQuickFilter>('all');
  const debouncedSearch = useDebounce(searchQuery, 300);
  const { groups, loading, error, refetch } = useGroups();

  const groupIds = useMemo(() => (groups ?? []).map((g) => g.id), [groups]);
  const { data: finishedGameCounts } = useGroupFinishedGameCounts(groupIds);

  const handleRefresh = useCallback(async () => { await refetch(); }, [refetch]);

  const filteredGroups = useMemo(() => {
    let result = groups;
    if (quickFilter === 'owner') {
      result = result.filter((g) => g.role === 'OWNER');
    } else if (quickFilter === 'public') {
      result = result.filter((g) => g.type === 'PUBLIC');
    } else if (quickFilter === 'private') {
      result = result.filter((g) => g.type !== 'PUBLIC');
    }
    if (!debouncedSearch) return result;
    const query = debouncedSearch.toLowerCase();
    return result.filter(
      (group) =>
        group.name.toLowerCase().includes(query) ||
        group.description?.toLowerCase().includes(query),
    );
  }, [groups, debouncedSearch, quickFilter]);

  const myGroupsCount = groups?.length || 0;
  const hasGroups = !loading && myGroupsCount > 0;
  const hasActiveFilter = Boolean(searchQuery) || quickFilter !== 'all';

  return (
    <PageContainer maxWidth="dashboard" sx={{ pt: { xs: 1.5, md: 2.5 } }}>
      {/* Barra sticky de cabeçalho + busca + filtros 2027 */}
      <Card
        role="search"
        sx={{
          display: 'block',
          position: 'sticky',
          top: { xs: 0, md: 8 },
          zIndex: 5,
          mb: 2.5,
          borderRadius: 3.5,
          bgcolor: alpha(theme.palette.background.paper, 0.92),
          backdropFilter: 'blur(14px)',
        }}
      >
        <CardContent sx={{ p: { xs: 1.5, sm: 2.25 }, '&:last-child': { pb: { xs: 1.5, sm: 2.25 } } }}>
          {/* Header com título + Criar (md+) */}
          <Box
            sx={{
              display: { xs: 'none', md: 'flex' },
              justifyContent: 'space-between',
              alignItems: 'center',
              mb: 1.5,
            }}
          >
            <Stack direction="row" alignItems="center" spacing={1.25}>
              <Typography variant="h5" fontWeight={800} sx={{ letterSpacing: '-0.02em' }}>
                {t('groups.title')}
              </Typography>
              {hasGroups && (
                <Chip
                  label={`${myGroupsCount}`}
                  size="small"
                  color="primary"
                  variant="outlined"
                  sx={{ fontWeight: 700 }}
                />
              )}
            </Stack>
            <Stack direction="row" spacing={1.25}>
              <Button
                variant="outlined"
                startIcon={<Explore />}
                onClick={() => navigate('/groups/discover')}
                sx={{ borderRadius: 999, px: 2.25, fontWeight: 600 }}
              >
                {t('groups.discoverGroupsBtn')}
              </Button>
              <Button
                variant="contained"
                startIcon={<Add />}
                onClick={() => navigate('/group/create')}
                sx={{ borderRadius: 999, px: 2.5, fontWeight: 700 }}
              >
                {t('groups.createGroup')}
              </Button>
            </Stack>
          </Box>

          <TextField
            fullWidth
            size="small"
            placeholder={t('groups.search.placeholder')}
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            inputProps={{ 'aria-label': t('groups.search.ariaLabel'), type: 'search' }}
            InputProps={{
              startAdornment: (
                <InputAdornment position="start">
                  <Search color="action" />
                </InputAdornment>
              ),
              endAdornment: searchQuery ? (
                <InputAdornment position="end">
                  <IconButton size="small" onClick={() => setSearchQuery('')} edge="end" aria-label={t('groups.search.clear')} sx={{ minWidth: 44, minHeight: 44 }}>
                    <Close fontSize="small" />
                  </IconButton>
                </InputAdornment>
              ) : null,
            }}
            sx={{ mb: 1.25 }}
          />

          {/* Linha de status + filtros rápidos */}
          <Stack direction="row" alignItems="center" justifyContent="space-between" spacing={1} sx={{ mb: hasGroups ? 1 : 0 }}>
            <Stack direction="row" alignItems="center" spacing={1}>
              <GroupsIcon fontSize="small" color="primary" />
              <Typography variant="subtitle2" color="primary.main" fontWeight={700}>
                {t('groups.myGroups')}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {loading ? '...' : t('groups.groupCountLabel', { count: filteredGroups.length })}
              </Typography>
            </Stack>
            <Button
              size="small"
              variant="text"
              startIcon={<Explore />}
              onClick={() => navigate('/groups/discover')}
              sx={{ display: { xs: 'inline-flex', md: 'none' }, fontWeight: 600 }}
            >
              {t('groups.discoverGroupsShort')}
            </Button>
          </Stack>

          {hasGroups && (
            <Box
              sx={{
                display: 'flex',
                gap: 0.75,
                overflowX: 'auto',
                scrollbarWidth: 'none',
                '&::-webkit-scrollbar': { display: 'none' },
              }}
            >
              {[
                { key: 'all' as const, label: t('games.tabs.all') },
                { key: 'owner' as const, label: t('group.role.owner') },
                { key: 'public' as const, label: t('groups.openGroup') },
                { key: 'private' as const, label: t('groups.privateGroupLabel') },
              ].map((item) => {
                const selected = quickFilter === item.key;
                return (
                  <Chip
                    key={item.key}
                    size="small"
                    clickable
                    label={item.label}
                    color={selected ? 'primary' : 'default'}
                    variant={selected ? 'filled' : 'outlined'}
                    onClick={() => setQuickFilter(item.key)}
                    aria-pressed={selected}
                    sx={{ flexShrink: 0, borderRadius: 999, fontWeight: selected ? 700 : 500, minHeight: 32 }}
                  />
                );
              })}
            </Box>
          )}
        </CardContent>
      </Card>

      {/* Lista de grupos */}
      <PullToRefresh onRefresh={handleRefresh}>
        <Box>
          {error ? (
            <ErrorState
              message={error}
              onRetry={() => refetch()}
              retryLabel={t('groups.retry')}
            />
          ) : loading ? (
            <Grid container spacing={2}>
              {Array.from({ length: 6 }).map((_, i) => (
                <Grid xs={12} md={6} lg={4} xl={3} key={i}>
                  <Card sx={{ borderRadius: 3.5 }}>
                    <CardContent>
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                        <Skeleton variant="circular" width={56} height={56} />
                        <Box sx={{ flex: 1 }}>
                          <Skeleton variant="text" width="70%" height={24} />
                          <Skeleton variant="text" width="45%" />
                        </Box>
                      </Box>
                      <Skeleton variant="text" width="85%" sx={{ mt: 1.5 }} />
                      <Box sx={{ display: 'flex', gap: 2, mt: 2 }}>
                        <Skeleton variant="text" width="35%" />
                        <Skeleton variant="text" width="25%" />
                      </Box>
                    </CardContent>
                  </Card>
                </Grid>
              ))}
            </Grid>
          ) : filteredGroups.length === 0 ? (
            hasActiveFilter ? (
              <EmptyState
                arte="coletes_varal"
                icon={<People />}
                title={t('groups.noResultsSearch')}
                description={t('groups.tryDifferentSearch')}
                actionLabel={t('groups.clearSearch')}
                actionVariant="outlined"
                onAction={() => {
                  setSearchQuery('');
                  setQuickFilter('all');
                }}
              />
            ) : (
              <EmptyState
                arte="coletes_varal"
                icon={<People />}
                title={t('groups.noResults')}
                description={t('groups.emptyFirstGroupDesc')}
                actionLabel={t('groups.createGroup')}
                actionIcon={<Add />}
                onAction={() => navigate('/group/create')}
                secondaryActionLabel={t('groups.discoverGroupsBtn')}
                secondaryActionIcon={<Explore />}
                onSecondaryAction={() => navigate('/groups/discover')}
              />
            )
          ) : (
            <Grid container spacing={2} className="stagger-fade-in">
              {filteredGroups.map((group) => {
                const isOwner = group.role === 'OWNER';

                return (
                  <Grid xs={12} md={6} lg={4} xl={3} key={group.id}>
                    <Card
                      sx={{
                        height: '100%',
                        borderRadius: 3.5,
                        display: 'flex',
                        flexDirection: 'column',
                        ...(isOwner ? { borderLeft: `3.5px solid ${theme.palette.warning.main}` } : {}),
                      }}
                    >
                      <CardActionArea
                        onClick={() => navigate(`/group/${group.id}`)}
                        sx={{ height: '100%', display: 'flex', flexDirection: 'column', alignItems: 'stretch' }}
                      >
                        <CardContent sx={{ p: 2, flex: 1, display: 'flex', flexDirection: 'column' }}>
                          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.75 }}>
                            <Avatar
                              src={group.photoUrl || undefined}
                              alt={group.name}
                              sx={{
                                width: 52,
                                height: 52,
                                bgcolor: 'primary.main',
                                fontSize: '1.35rem',
                                fontWeight: 800,
                                flexShrink: 0,
                              }}
                            >
                              {group.name.charAt(0).toUpperCase()}
                            </Avatar>

                            <Box sx={{ flex: 1, minWidth: 0 }}>
                              <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75 }}>
                                <Typography
                                  variant="subtitle1"
                                  fontWeight={800}
                                  title={group.name}
                                  sx={{
                                    display: '-webkit-box',
                                    WebkitLineClamp: 2,
                                    WebkitBoxOrient: 'vertical',
                                    overflow: 'hidden',
                                    wordBreak: 'break-word',
                                    lineHeight: 1.25,
                                  }}
                                >
                                  {group.name}
                                </Typography>
                                {group.type === 'PUBLIC' ? (
                                  <Public fontSize="small" color="action" role="img" aria-label={t('groups.publicGroupLabel')} sx={{ flexShrink: 0, fontSize: 16 }} />
                                ) : (
                                  <Lock fontSize="small" color="action" role="img" aria-label={t('groups.privateGroupLabel')} sx={{ flexShrink: 0, fontSize: 16 }} />
                                )}
                              </Box>

                              <Stack direction="row" spacing={0.5} alignItems="center" sx={{ mt: 0.5 }} flexWrap="wrap" useFlexGap>
                                {isOwner && (
                                  <Chip
                                    icon={<Star sx={{ fontSize: iconSizes.xs }} />}
                                    label={t('groups.owner')}
                                    size="small"
                                    color="warning"
                                    variant="outlined"
                                    sx={{ height: 22, '& .MuiChip-label': { fontSize: '0.73rem', px: 0.75, fontWeight: 700 }, '& .MuiChip-icon': { ml: 0.5 } }}
                                  />
                                )}
                                {group.type === 'PUBLIC' && (
                                  <Chip
                                    label={t('groups.openGroup')}
                                    size="small"
                                    color="success"
                                    variant="outlined"
                                    sx={{ height: 22, '& .MuiChip-label': { fontSize: '0.73rem', px: 0.75, fontWeight: 600 } }}
                                  />
                                )}
                              </Stack>
                            </Box>
                          </Box>

                          {group.description && (
                            <Typography
                              variant="body2"
                              color="text.secondary"
                              sx={{
                                mt: 1.25,
                                display: '-webkit-box',
                                WebkitLineClamp: 2,
                                WebkitBoxOrient: 'vertical',
                                overflow: 'hidden',
                              }}
                            >
                              {group.description}
                            </Typography>
                          )}

                          <Box sx={{ mt: 'auto', pt: 1.5 }}>
                            <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                              <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                                <People fontSize="small" color="action" sx={{ fontSize: 16 }} />
                                <Typography variant="body2" color="text.secondary" fontWeight={500}>
                                  {t('groups.membersCount', { count: group.memberCount || 0 })}
                                </Typography>
                              </Box>
                              {finishedGameCounts?.[group.id] !== undefined && (
                                <Typography variant="body2" color="text.secondary" fontWeight={500}>
                                  {t('groups.gamesCount', { count: finishedGameCounts[group.id] })}
                                </Typography>
                              )}
                            </Box>

                            {group.nextGameDate && (
                              <Box
                                sx={{
                                  display: 'flex',
                                  alignItems: 'center',
                                  gap: 0.5,
                                  mt: 1.25,
                                  p: 1,
                                  bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.14 : 0.06),
                                  borderRadius: 2,
                                }}
                              >
                                <Event fontSize="small" color="primary" sx={{ fontSize: 16 }} />
                                <Typography
                                  variant="caption"
                                  fontWeight={700}
                                  noWrap
                                  sx={{ color: getPrimaryOnTint(theme) }}
                                >
                                  {t('groups.nextGame')}: {group.nextGameTitle || 'Jogo'} • {formatDateShort(group.nextGameDate)}
                                </Typography>
                              </Box>
                            )}
                          </Box>
                        </CardContent>
                      </CardActionArea>
                    </Card>
                  </Grid>
                );
              })}
            </Grid>
          )}

          {hasGroups && !hasActiveFilter && myGroupsCount <= 2 && (
            <Card
              sx={{
                mt: 2.5,
                borderRadius: 3.5,
                border: `1px dashed ${alpha(theme.palette.primary.main, 0.35)}`,
                bgcolor: alpha(theme.palette.primary.main, 0.03),
              }}
            >
              <CardActionArea onClick={() => navigate('/groups/discover')}>
                <CardContent>
                  <Stack direction="row" spacing={2} alignItems="center">
                    <Box
                      sx={{
                        width: 44,
                        height: 44,
                        borderRadius: '50%',
                        bgcolor: alpha(theme.palette.primary.main, 0.1),
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        flexShrink: 0,
                      }}
                    >
                      <Explore sx={{ color: 'primary.main' }} />
                    </Box>
                    <Box flex={1}>
                      <Typography variant="subtitle2" fontWeight={700}>
                        {t('groups.discoverMoreGroups')}
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        {t('groups.discoverMoreGroupsDesc')}
                      </Typography>
                    </Box>
                    <ArrowForward color="action" sx={{ flexShrink: 0 }} />
                  </Stack>
                </CardContent>
              </CardActionArea>
            </Card>
          )}
        </Box>
      </PullToRefresh>

      <ScreenFab
        icon={<Add />}
        aria-label={t('groups.createNewGroup')}
        onClick={() => navigate('/group/create')}
        sx={{
          display: { xs: 'flex', md: 'none' },
          bottom: { xs: pageSpacing.bottomBarHeight + 16, sm: pageSpacing.bottomBarHeight + 16, md: 24 },
          right: { xs: 16, md: 24 },
        }}
      />
    </PageContainer>
  );
}

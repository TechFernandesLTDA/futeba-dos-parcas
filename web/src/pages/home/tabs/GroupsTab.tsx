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
  useMediaQuery,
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

export function GroupsTab() {
  const navigate = useNavigate();
  const theme = useTheme();
  const isMd = useMediaQuery(theme.breakpoints.up('md'));
  const { t } = useTranslation();
  const [searchQuery, setSearchQuery] = useState('');
  const debouncedSearch = useDebounce(searchQuery, 300);
  const { groups, loading, error, refetch } = useGroups();
  // #4629 item 13: `total_games_played` não é atualizado; conta os jogos finalizados.
  const groupIds = useMemo(() => (groups ?? []).map((g) => g.id), [groups]);
  const { data: finishedGameCounts } = useGroupFinishedGameCounts(groupIds);

  const handleRefresh = useCallback(async () => { await refetch(); }, [refetch]);

  const filteredGroups = useMemo(() => {
    if (!debouncedSearch) return groups;

    const query = debouncedSearch.toLowerCase();
    return groups.filter(
      group =>
        group.name.toLowerCase().includes(query) ||
        group.description?.toLowerCase().includes(query)
    );
  }, [groups, debouncedSearch]);

  const myGroupsCount = groups?.length || 0;
  const hasGroups = !loading && myGroupsCount > 0;

  return (
    <PageContainer maxWidth="dashboard" sx={{ pt: { xs: 1.5, md: 2.5 } }}>
      {/* Barra de cabeçalho + busca 2027 */}
      <Card sx={{ mb: 2.5, borderRadius: 3.5 }}>
        <CardContent sx={{ p: { xs: 1.75, sm: 2.25 }, '&:last-child': { pb: { xs: 1.75, sm: 2.25 } } }}>
          {/* Header com título + Criar (md+) */}
          <Box
            sx={{
              display: { xs: 'none', md: 'flex' },
              justifyContent: 'space-between',
              alignItems: 'center',
              mb: 1.75,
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
                sx={{ borderRadius: 999, px: 2.25 }}
              >
                {t('groups.discoverGroupsBtn')}
              </Button>
              <Button
                variant="contained"
                startIcon={<Add />}
                onClick={() => navigate('/group/create')}
                sx={{ borderRadius: 999, px: 2.5 }}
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
            inputProps={{ 'aria-label': t('groups.search.ariaLabel') }}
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
            sx={{ mb: 1.5 }}
          />

          {/* Seção: Meus Grupos */}
          <Stack direction="row" alignItems="center" justifyContent="space-between">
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
          Array.from({ length: 4 }).map((_, i) => (
            <Card key={i} sx={{ mb: 2 }}>
              <CardContent>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                  <Skeleton variant="circular" width={56} height={56} />
                  <Box sx={{ flex: 1 }}>
                    <Skeleton variant="text" width="60%" height={24} />
                    <Skeleton variant="text" width="40%" />
                  </Box>
                </Box>
                <Skeleton variant="text" width="80%" sx={{ mt: 1.5 }} />
                <Box sx={{ display: 'flex', gap: 2, mt: 2 }}>
                  <Skeleton variant="text" width="30%" />
                  <Skeleton variant="text" width="20%" />
                </Box>
              </CardContent>
            </Card>
          ))
        ) : filteredGroups.length === 0 ? (
          // #2268: usa o componente EmptyState padrão (ícone circular + fade-in)
          searchQuery ? (
            <EmptyState
              arte="coletes_varal"
              icon={<People />}
              title={t('groups.noResultsSearch')}
              description={t('groups.tryDifferentSearch')}
              actionLabel={t('groups.clearSearch')}
              actionVariant="outlined"
              onAction={() => setSearchQuery('')}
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
              <Card sx={{ ...(isMd ? { height: '100%' } : { mb: 2 }), ...(isOwner ? { borderLeft: `4px solid ${theme.palette.warning.main}` } : {}) }}>
                <CardActionArea onClick={() => navigate(`/group/${group.id}`)}>
                  <CardContent>
                    {/* Header */}
                    <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                      <Avatar
                        src={group.photoUrl || undefined}
                        alt={group.name}
                        sx={{
                          width: 56,
                          height: 56,
                          bgcolor: 'primary.main',
                          fontSize: '1.5rem',
                        }}
                      >
                        {group.name.charAt(0).toUpperCase()}
                      </Avatar>

                      <Box sx={{ flex: 1, minWidth: 0 }}>
                        <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                          {/* Até duas linhas: com nomes parecidos, cortar em uma linha
                              deixava os cards iguais (#4629, item 13). */}
                          <Typography
                            variant="subtitle1"
                            fontWeight="bold"
                            title={group.name}
                            sx={{
                              display: '-webkit-box',
                              WebkitLineClamp: 2,
                              WebkitBoxOrient: 'vertical',
                              overflow: 'hidden',
                              wordBreak: 'break-word',
                            }}
                          >
                            {group.name}
                          </Typography>
                          {/* #2213: ícone transmite estado (público/privado) — usar role="img"
                              para expor o aria-label a leitores de tela (SvgIcon sem role não
                              é anunciado de forma confiável). */}
                          {group.type === 'PUBLIC' ? (
                            <Public fontSize="small" color="action" role="img" aria-label={t('groups.publicGroupLabel')} sx={{ flexShrink: 0 }} />
                          ) : (
                            <Lock fontSize="small" color="action" role="img" aria-label={t('groups.privateGroupLabel')} sx={{ flexShrink: 0 }} />
                          )}
                        </Box>

                        <Stack direction="row" spacing={0.5} alignItems="center" sx={{ mt: 0.5 }}>
                          {isOwner && (
                            <Chip
                              icon={<Star sx={{ fontSize: iconSizes.xs }} />}
                              label={t('groups.owner')}
                              size="small"
                              color="warning"
                              variant="outlined"
                              sx={{ height: 22, '& .MuiChip-label': { fontSize: '0.75rem', px: 0.75 }, '& .MuiChip-icon': { ml: 0.5 } }}
                            />
                          )}
                          {group.type === 'PUBLIC' && (
                            <Chip
                              icon={<Public sx={{ fontSize: iconSizes.xs }} />}
                              label={t('groups.openGroup')}
                              size="small"
                              color="success"
                              variant="outlined"
                              sx={{ height: 22, '& .MuiChip-label': { fontSize: '0.75rem', px: 0.75 }, '& .MuiChip-icon': { ml: 0.5 } }}
                            />
                          )}
                        </Stack>
                      </Box>
                    </Box>

                    {/* Descrição */}
                    {group.description && (
                      <Typography variant="body2" color="text.secondary" sx={{ mt: 1.5 }}>
                        {group.description}
                      </Typography>
                    )}

                    {/* Stats */}
                    <Box sx={{ display: 'flex', alignItems: 'center', gap: 2, mt: 2 }}>
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                        <People fontSize="small" color="action" />
                        <Typography variant="body2" color="text.secondary">
                          {t('groups.membersCount', { count: group.memberCount || 0 })}
                        </Typography>
                      </Box>
                      {finishedGameCounts?.[group.id] !== undefined && (
                        <Typography variant="body2" color="text.secondary">
                          {t('groups.gamesCount', { count: finishedGameCounts[group.id] })}
                        </Typography>
                      )}
                    </Box>

                    {/* Próximo jogo */}
                    {group.nextGameDate && (
                      <Box
                        sx={{
                          display: 'flex',
                          alignItems: 'center',
                          gap: 0.5,
                          mt: 1.5,
                          p: 1,
                          bgcolor: 'action.hover',
                          borderRadius: 1,
                        }}
                      >
                        <Event fontSize="small" color="primary" />
                        {/* #4048: primary.main (4.79:1 no branco) cai para 4.39:1
                            sobre o véu neutro action.hover — usa o token AA
                            getPrimaryOnTint (primary.dark #005A1C no light,
                            ~7.5:1 sobre o véu; primary.main no dark já passa). */}
                        <Typography
                          variant="body2"
                          fontWeight="medium"
                          noWrap
                          sx={{ color: getPrimaryOnTint(theme) }}
                        >
                          {t('groups.nextGame')}: {group.nextGameTitle || 'Jogo'} • {formatDateShort(group.nextGameDate)}
                        </Typography>
                      </Box>
                    )}
                  </CardContent>
                </CardActionArea>
              </Card>
              </Grid>
            );
          })}
          </Grid>
        )}

        {/* Descobrir Grupos — CTA quando tem poucos grupos ou sempre visível */}
        {hasGroups && !searchQuery && (
          <Card
            sx={{
              mt: 2,
              border: (theme) => `1px dashed ${alpha(theme.palette.primary.main, 0.3)}`,
              bgcolor: (theme) => alpha(theme.palette.primary.main, 0.02),
            }}
          >
            <CardActionArea onClick={() => navigate('/groups/discover')}>
              <CardContent>
                <Stack direction="row" spacing={2} alignItems="center">
                  <Box
                    sx={{
                      width: 48,
                      height: 48,
                      borderRadius: '50%',
                      bgcolor: (theme) => alpha(theme.palette.primary.main, 0.08),
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flexShrink: 0,
                    }}
                  >
                    <Explore sx={{ color: 'primary.main' }} />
                  </Box>
                  <Box flex={1}>
                    <Typography variant="subtitle2" fontWeight={600}>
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

      {/* #2178: ScreenFab padronizado (xs/sm only) */}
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

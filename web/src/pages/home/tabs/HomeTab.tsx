import Grid from '@mui/material/Unstable_Grid2';
import { PageContainer } from '../../../components/common/PageContainer';
import { useState, useEffect, useRef, useMemo, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import {
  getLevelForXp,
  getXpProgress,
  getLevelEntry,
  getXpRemaining,
  normalizeLeagueDivision,
} from '../../../types/gamification';
import { getEffectiveLevel } from '../../../utils/xpAccounting';
import { useAuth } from '../../../contexts/AuthContext';
import { useOnboarding } from '../../../hooks/useOnboarding';
import { PullToRefresh } from '../../../components/common/PullToRefresh';
import { FirstStepsChecklist } from '../../../components/onboarding/FirstStepsChecklist';
import type { ChecklistStep } from '../../../components/onboarding/FirstStepsChecklist';
import {
  Box,
  Typography,
  Card,
  CardContent,
  CardActionArea,
  Chip,
  Avatar,
  List,
  ListItem,
  ListItemAvatar,
  ListItemButton,
  ListItemText,
  Skeleton,
  LinearProgress,
  Link,
  Alert,
  Button,
  ButtonBase,
  CircularProgress,
  Stack,
  TextField,
  useTheme,
  useMediaQuery,
  alpha,
} from '@mui/material';
import {
  SportsSoccer,
  SportsScore,
  CalendarMonth,
  LocationOn,
  People,
  EmojiEvents,
  CheckCircle,
  LiveTv,
  Add as AddIcon,
  Groups as GroupsIcon,
  Replay as ReplayIcon,
} from '@mui/icons-material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { collection, query, where, orderBy, limit, onSnapshot, doc, getDoc, getDocs } from 'firebase/firestore';
import { db } from '../../../services/firebase';
import { iconSizes } from '../../../theme/iconSizes';
import { Arte } from '../../../components/artes/Arte';
import { pageSpacing } from '../../../theme/pageTokens';
import { sxPresets } from '../../../theme/sxPresets';
import { useGamificationColors, useGamificationTextColors } from '../../../hooks/useGamificationColors';
import { useConfirmPresence } from '../../../hooks/useGames';
import { useNextGame } from '../../../hooks/useNextGame';
import { getUsersByIds } from '../../../utils/userBatch';
import { useWaitlist } from '../../../hooks/useWaitlist';
import { useGroups } from '../../../hooks/useGroups';
import { useActiveSeason } from '../../../hooks/useActiveSeason';
import { snakeToCamel } from '../../../utils/firestoreHelpers';
import { formatGameDateLong, formatTimeAgo as formatTimeAgoUtil } from '../../../utils/dateFormatters';
import { useToast } from '../../../contexts/ToastContext';
import { createLogger } from '../../../utils/logger';
import { useDocumentTitle } from '../../../hooks/useDocumentTitle';
import { TeamBadge } from '../../../components/team/TeamBadge';
import PlayerCard from '../../../components/player/PlayerCard';
import { LeaguePlayer } from '../../../hooks/useLeague';
import { StreakWidget } from './StreakWidget';
import { RecentActivityFeed } from './RecentActivityFeed';
import type { Activity } from './RecentActivityFeed';
import { QuickCreateCard } from '../../../components/game/QuickCreateCard';
import { HomeInviteCard } from '../../../components/invite/HomeInviteCard';
import {
  getReconnectSuggestions,
  RECONNECT_WINDOW_DAYS,
  type ReconnectSuggestion,
} from '../../../utils/reconnectSuggestions';
import type { Group } from '../../../types/group';

const logger = createLogger('HomeTab');

// #2276: interface tipada para o doc de atividade/notificação (substitui Record<string, any>).
interface RawActivityDoc {
  type?: string;
  title?: string;
  message?: string;
  body?: string;
  senderName?: string;
  senderPhoto?: string;
  referenceType?: string;
  referenceId?: string;
  groupId?: string;
  senderId?: string;
}

// ─── NextGameWidget ──────────────────────────────────────────────────────────

function NextGameWidget() {
  const { t } = useTranslation();
  const { user } = useAuth();
  const navigate = useNavigate();
  const theme = useTheme();
  const { showError } = useToast();
  const queryClient = useQueryClient();

  const { nextGame, isLoading: gamesLoading } = useNextGame();

  const { confirmPresence, cancelPresence, loading: confirmLoading } = useConfirmPresence();

  // #1336: lista de espera (subcoleção games/{id}/waitlist, paridade
  // Android + CF). Chamado antes de qualquer early return (rules of hooks).
  const {
    myEntry: waitlistEntry,
    acting: waitlistActing,
    joinWaitlist,
    leaveWaitlist,
  } = useWaitlist(nextGame?.id ?? null);

  const { data: userConfirmation, isLoading: confCheckLoading } = useQuery({
    queryKey: ['confirmation', nextGame?.id, user?.id],
    queryFn: async () => {
      if (!nextGame?.id || !user?.id) return null;
      const docRef = doc(db, 'confirmations', `${nextGame.id}_${user.id}`);
      const snap = await getDoc(docRef);
      if (!snap.exists()) return null;
      return snap.data();
    },
    enabled: !!nextGame?.id && !!user?.id,
    staleTime: 30_000,
  });

  const [optimisticConfirmed, setOptimisticConfirmed] = useState(false);
  const isConfirmed = !!userConfirmation || optimisticConfirmed;

  useEffect(() => {
    setOptimisticConfirmed(false);
  }, [nextGame?.id]);

  const handleConfirm = useCallback(
    async (e: React.MouseEvent) => {
      e.stopPropagation();
      if (!nextGame) return;
      try {
        setOptimisticConfirmed(true);
        await confirmPresence(nextGame.id);
        queryClient.invalidateQueries({ queryKey: ['confirmation', nextGame.id, user?.id] });
        queryClient.invalidateQueries({ queryKey: ['games'] });
      } catch (err) {
        setOptimisticConfirmed(false);
        showError(t('games.presenceConfirmError'));
        logger.error('Confirm presence failed:', err);
      }
    },
    [nextGame, confirmPresence, queryClient, user?.id, showError, t],
  );

  const handleCancel = useCallback(
    async (e: React.MouseEvent) => {
      e.stopPropagation();
      if (!nextGame) return;
      try {
        setOptimisticConfirmed(false);
        await cancelPresence(nextGame.id);
        queryClient.invalidateQueries({ queryKey: ['confirmation', nextGame.id, user?.id] });
        queryClient.invalidateQueries({ queryKey: ['games'] });
      } catch (err) {
        showError(t('games.presenceCancelError'));
        logger.error('Cancel presence failed:', err);
      }
    },
    [nextGame, cancelPresence, queryClient, user?.id, showError, t],
  );

  const handleJoinWaitlist = useCallback(
    async (e: React.MouseEvent) => {
      e.stopPropagation();
      await joinWaitlist();
    },
    [joinWaitlist],
  );

  const handleLeaveWaitlist = useCallback(
    async (e: React.MouseEvent) => {
      e.stopPropagation();
      await leaveWaitlist();
    },
    [leaveWaitlist],
  );

  const statusColors: Record<string, string> = {
    SCHEDULED: theme.palette.success.main,
    CONFIRMED: theme.palette.info.main,
    LIVE: theme.palette.error.main,
  };
  const statusLabels: Record<string, string> = {
    SCHEDULED: t('games.statusOpen'),
    CONFIRMED: t('games.statusClosed'),
    LIVE: t('games.statusLive'),
  };

  // ── Loading ──
  if (gamesLoading || confCheckLoading) {
    return (
      <Card sx={{ mb: pageSpacing.sectionSpacing }}>
        <CardContent>
          <Skeleton variant="text" width="45%" height={28} />
          <Skeleton variant="text" width="65%" />
          <Skeleton variant="text" width="40%" />
          <Skeleton variant="rounded" height={36} sx={{ mt: 1.5 }} />
        </CardContent>
      </Card>
    );
  }

  // ── No game ──
  if (!nextGame) {
    return (
      <Card
        sx={{
          mb: pageSpacing.sectionSpacing,
          bgcolor: 'background.paper',
          border: `1px solid ${alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.28 : 0.16)}`,
        }}
      >
        <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
          <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 2 }}>
            <Box
              sx={{
                width: 68,
                height: 68,
                borderRadius: 3,
                bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.14 : 0.06),
                display: 'grid',
                placeItems: 'center',
                flexShrink: 0,
                p: 0.75,
              }}
            >
              <Arte id="prancheta_vazia" animar={false} />
            </Box>
            <Box sx={{ flex: '1 1 160px', minWidth: 0 }}>
              <Typography variant="subtitle1" fontWeight={700} sx={{ fontSize: '1rem', letterSpacing: '-0.01em' }}>
                {t('games.noGameScheduled')}
              </Typography>
              <Typography variant="body2" color="text.secondary" sx={{ mt: 0.25 }}>
                {t('games.noGameScheduledDesc')}
              </Typography>
            </Box>
            <Button
              variant="contained"
              size="medium"
              startIcon={<AddIcon />}
              onClick={(e) => {
                e.stopPropagation();
                navigate('/?tab=1');
              }}
              sx={{ flexShrink: 0, borderRadius: 999, px: 2.5 }}
            >
              {t('games.createGame')}
            </Button>
          </Box>
        </CardContent>
      </Card>
    );
  }

  // ── LIVE ──
  if (nextGame.status === 'LIVE') {
    return (
      <Card
        sx={[sxPresets.softOutlinedCard('error'), { mb: pageSpacing.sectionSpacing }]}
      >
        <CardActionArea onClick={() => navigate(`/game/${nextGame.id}`)}>
          <CardContent sx={{ py: 2 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 2 }}>
              <LiveTv sx={{ fontSize: iconSizes.xl, color: theme.palette.error.main, flexShrink: 0 }} />
              <Box sx={{ flex: '1 1 140px', minWidth: 0 }}>
                <Typography variant="subtitle2" fontWeight={600}>
                  {t('games.liveNow')}
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  {nextGame.locationName} • {t('games.playersCount', { current: nextGame.playersCount, max: nextGame.maxPlayers })}
                </Typography>
              </Box>
              {/* span: o cartão inteiro já é o botão; um <button> aqui seria aninhado. */}
              <Button component="span" variant="contained" color="error" size="small" startIcon={<LiveTv />}>
                {t('games.watchLive')}
              </Button>
            </Box>
          </CardContent>
        </CardActionArea>
      </Card>
    );
  }

  // ── Has game (SCHEDULED / CONFIRMED) ──
  const isFull = nextGame.playersCount >= nextGame.maxPlayers;

  return (
    <Card
      sx={{
        mb: pageSpacing.sectionSpacing,
        border: isConfirmed
          ? `1px solid ${alpha(theme.palette.success.main, 0.3)}`
          : `1px solid ${alpha(statusColors[nextGame.status] || theme.palette.primary.main, 0.12)}`,
      }}
    >
      <CardActionArea onClick={() => navigate(`/game/${nextGame.id}`)}>
        {/* Topo do cartão: o campo da pelada. Decorativo; as informações estão no texto. */}
        <Box sx={{ bgcolor: alpha(theme.palette.primary.main, 0.06), px: 2, pt: 1.5, pb: 0.5 }}>
          <Arte id="campo" larguraMaxima={300} />
        </Box>
        <CardContent sx={{ py: 2 }}>
          <Box sx={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', mb: 1 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flex: 1, minWidth: 0 }}>
              <Typography variant="subtitle1" fontWeight={700} noWrap>
                {t('games.nextGame')}
              </Typography>
              <Chip
                label={statusLabels[nextGame.status]}
                size="small"
                sx={sxPresets.softStatusChip(statusColors[nextGame.status] || theme.palette.primary.main)}
              />
              {isConfirmed && (
                <Chip
                  icon={<CheckCircle sx={{ fontSize: iconSizes.xs }} />}
                  label={t('games.confirmed_chip')}
                  size="small"
                  sx={sxPresets.softStatusChip(theme.palette.success.main)}
                />
              )}
            </Box>
            <Chip
              icon={<People sx={{ fontSize: iconSizes.sm }} />}
              label={`${nextGame.playersCount}/${nextGame.maxPlayers}`}
              size="small"
              sx={{ flexShrink: 0, ml: 1, fontWeight: 600 }}
            />
          </Box>

          <Typography variant="body2" fontWeight={500} sx={{ mb: 0.5 }}>
            {nextGame.locationName}
          </Typography>

          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, mb: 1.5 }}>
            <CalendarMonth sx={{ fontSize: iconSizes.sm, color: 'text.secondary' }} />
            <Typography variant="body2" color="text.secondary">
              {formatGameDateLong(nextGame.date)} às {nextGame.time}
            </Typography>
          </Box>

          {nextGame.locationAddress && (
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, mb: 1.5 }}>
              <LocationOn sx={{ fontSize: iconSizes.sm, color: 'text.secondary' }} />
              <Typography variant="body2" color="text.secondary" noWrap>
                {nextGame.locationAddress}
              </Typography>
            </Box>
          )}

        </CardContent>
      </CardActionArea>
      {/* Ações fora do CardActionArea: botão dentro de botão é HTML inválido
          e o leitor de tela anuncia o cartão inteiro como um botão só. */}
      <CardContent sx={{ pt: 0, pb: 2 }}>
          {isConfirmed ? (
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
              <Chip
                icon={<CheckCircle />}
                label={t('games.confirmedCheck')}
                color="success"
                size="small"
                sx={{ fontWeight: 600 }}
              />
              <Button
                size="small"
                variant="text"
                onClick={handleCancel}
                disabled={confirmLoading}
                sx={{ fontSize: '0.75rem' }}
              >
                {t('games.changeResponse')}
              </Button>
            </Box>
          ) : isFull ? (
            // #1336: lista de espera funcional (era stub "(em breve)").
            waitlistEntry ? (
              <Box
                sx={{
                  py: 1,
                  px: 2,
                  borderRadius: 2,
                  bgcolor: alpha(theme.palette.warning.main, 0.08),
                  textAlign: 'center',
                }}
                onClick={(e) => e.stopPropagation()}
              >
                <Typography
                  variant="body2"
                  sx={{ color: theme.palette.mode === 'dark' ? theme.palette.warning.light : theme.palette.warning.dark }}
                  fontWeight={600}
                >
                  {t('games.waitlistPosition', { position: waitlistEntry.queuePosition })}
                </Typography>
                <Button
                  size="small"
                  variant="text"
                  color="warning"
                  onClick={handleLeaveWaitlist}
                  disabled={waitlistActing}
                  sx={{ fontSize: '0.75rem' }}
                >
                  {waitlistActing ? t('games.leavingWaitlist') : t('games.leaveWaitlist')}
                </Button>
              </Box>
            ) : (
              <Button
                variant="outlined"
                color="warning"
                fullWidth
                onClick={handleJoinWaitlist}
                disabled={waitlistActing}
                startIcon={
                  waitlistActing ? (
                    <CircularProgress size={16} color="inherit" />
                  ) : undefined
                }
                sx={{ fontWeight: 700 }}
              >
                {waitlistActing
                  ? t('games.joiningWaitlist')
                  : t('games.gameFullJoinWaitlist')}
              </Button>
            )
          ) : (
            <Button
              variant="contained"
              fullWidth
              onClick={handleConfirm}
              disabled={confirmLoading}
              startIcon={confirmLoading ? <CircularProgress size={16} color="inherit" /> : undefined}
              sx={{ fontWeight: 700 }}
            >
              {confirmLoading ? t('games.confirming') : t('games.confirmPresenceBtn')}
            </Button>
          )}
        </CardContent>
    </Card>
  );
}

// ─── MiniRankingWidget ───────────────────────────────────────────────────────

function MiniRankingWidget({ groups }: { groups: Group[] }) {
  const { t } = useTranslation();
  const { user } = useAuth();
  const navigate = useNavigate();
  const gTextColors = useGamificationTextColors();

  // Com mais de um grupo, a pessoa escolhe qual ranking ver (antes era sempre groups[0]).
  const [selectedGroupId, setSelectedGroupId] = useState<string | null>(null);
  const primaryGroup = groups?.find((g) => g.id === selectedGroupId) ?? groups?.[0];
  const { seasonId, loading: seasonLoading } = useActiveSeason({ enabled: !!user?.id && !!primaryGroup?.id });

  const { data: players = [], isLoading: rankingLoading, isError: rankingError, refetch: refetchRanking } = useQuery<LeaguePlayer[]>({
    queryKey: ['miniRanking', user?.id, primaryGroup?.id, seasonId],
    queryFn: async () => {
      if (!primaryGroup?.id || !seasonId) return [];
      const seasonRef = collection(db, 'season_participation');
      // Temporada ativa + group_ids (todos os grupos em que a pessoa jogou na
      // temporada). O group_id escalar guarda só o último grupo, então quem
      // jogou em dois grupos sumia de um deles; sem season_id, misturava meses.
      // A ordem por user_id desempata e casa com o índice existente.
      const q = query(
        seasonRef,
        where('season_id', '==', seasonId),
        where('group_ids', 'array-contains', primaryGroup.id),
        orderBy('points', 'desc'),
        orderBy('user_id', 'asc'),
        limit(3),
      );
      const snapshot = await getDocs(q);
      if (snapshot.empty) return [];

      // snakeToCamel uma única vez por doc (antes era feito 2x).
      const rows = snapshot.docs.map((docSnapshot) => {
        const raw = docSnapshot.data();
        const data = snakeToCamel(raw) as Record<string, unknown>;
        const uid = (raw.user_id || data.userId || docSnapshot.id) as string;
        return { docSnapshot, raw, data, uid };
      });
      const userIds = rows.map((r) => r.uid);

      const uniqueIds = [...new Set(userIds)];

      const usersMap = new Map<string, { name: string; photoUrl: string | null; favoriteTeam?: string }>();
      const publicUsers = await getUsersByIds(uniqueIds);
      publicUsers.forEach((d, userId) => {
          usersMap.set(userId, {
            name: (d.name as string) || 'Jogador',
            photoUrl: (d.photoUrl as string) || null,
            favoriteTeam: (d.favoriteTeam as string) || undefined,
          });
      });

      return rows.map(({ docSnapshot, raw, data, uid }) => {
        const userData = usersMap.get(uid) || { name: 'Jogador', photoUrl: null, favoriteTeam: undefined };
        return {
          id: docSnapshot.id,
          userId: uid,
          userName: userData.name,
          userPhoto: userData.photoUrl || undefined,
          favoriteTeam: userData.favoriteTeam,
          level: getEffectiveLevel({ ...raw, ...data }),
          points: (data.points as number) || 0,
          gamesPlayed: (data.gamesPlayed as number) || 0,
          wins: (data.wins as number) || 0,
          goals: (data.goals as number) || 0,
          assists: (data.assists as number) || 0,
          mvpCount: (data.mvpCount as number) || 0,
          division: normalizeLeagueDivision(data.division),
          leagueRating: typeof data.league_rating === 'number'
            ? data.league_rating
            : typeof data.leagueRating === 'number'
              ? data.leagueRating
              : undefined,
          isCurrentUser: uid === user?.id,
        };
      });
    },
    enabled: !!user?.id && !!primaryGroup?.id && !!seasonId,
    staleTime: 3 * 60 * 1000,
  });
  const isLoading = seasonLoading || (!!seasonId && rankingLoading);

  const [selectedPlayerId, setSelectedPlayerId] = useState<string | null>(null);

  if (!primaryGroup) {
    return (
      <Card sx={{ mb: pageSpacing.sectionSpacing }}>
        <CardContent sx={{ py: 2.5 }}>
          <Box sx={{ textAlign: 'center' }}>
            <EmojiEvents sx={{ fontSize: iconSizes.xxl, color: 'text.disabled', mb: 1 }} />
            <Typography variant="subtitle2" fontWeight={600} sx={{ mb: 0.5 }}>
              {t('groups.noRankingMembers')}
            </Typography>
            <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mb: 1.5 }}>
              {t('ranking.joinGroupToCompete', 'Entre em um grupo para competir no ranking')}
            </Typography>
            <Box sx={{ display: 'flex', gap: 1, justifyContent: 'center', flexWrap: 'wrap' }}>
              <Button
                variant="outlined"
                size="small"
                onClick={() => navigate('/?tab=2')}
              >
                {t('common.viewGroups')}
              </Button>
              <Button
                variant="contained"
                size="small"
                startIcon={<SportsSoccer />}
                onClick={() => navigate('/?tab=1')}
              >
                {t('nav.games')}
              </Button>
            </Box>
          </Box>
        </CardContent>
      </Card>
    );
  }

  return (
    <>
      <Card sx={{ mb: pageSpacing.sectionSpacing }}>
        <CardContent sx={{ py: 1.5, '&:last-child': { pb: 1.5 } }}>
          <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', mb: 1 }}>
            <Typography variant="subtitle2" fontWeight={700} sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
              <EmojiEvents sx={{ fontSize: iconSizes.md, color: gTextColors.gold }} />
              {t('ranking.title')}
            </Typography>
            <Link
              component="button"
              type="button"
              variant="caption"
              color="primary"
              fontWeight={600}
              onClick={() => navigate('/?tab=3')}
            >
              {t('ranking.viewFull')}
            </Link>
          </Box>
          {(groups?.length ?? 0) > 1 && (
            <TextField
              select
              size="small"
              fullWidth
              label={t('ranking.groupSelectLabel')}
              value={primaryGroup.id}
              onChange={(e) => setSelectedGroupId(e.target.value)}
              SelectProps={{ native: true }}
              sx={{ mb: 1 }}
            >
              {groups.map((g) => (
                <option key={g.id} value={g.id}>{g.name}</option>
              ))}
            </TextField>
          )}
          {isLoading ? (
            Array.from({ length: 3 }).map((_, i) => (
              <Box key={i} sx={{ display: 'flex', alignItems: 'center', gap: 1.5, py: 1 }}>
                <Skeleton variant="circular" width={30} height={30} />
                <Skeleton variant="text" width="60%" />
                <Skeleton variant="text" width={40} sx={{ ml: 'auto' }} />
              </Box>
            ))
          ) : rankingError ? (
            <Alert
              severity="error"
              action={
                <Button color="inherit" size="small" onClick={() => { void refetchRanking(); }}>
                  {t('common.retry')}
                </Button>
              }
            >
              {t('ranking.loadError')}
            </Alert>
          ) : players.length === 0 ? (
            <Box sx={{ textAlign: 'center', py: 1.5 }}>
              <SportsSoccer sx={{ fontSize: iconSizes.xl, color: 'text.disabled', mb: 0.5 }} />
              <Typography variant="body2" color="text.secondary" fontWeight={500}>
                {t('ranking.noPlayersYet')}
              </Typography>
              <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.5, mb: 1 }}>
                {t('ranking.participateToAppear', 'Participe de jogos para aparecer no ranking')}
              </Typography>
              <Button
                variant="outlined"
                size="small"
                startIcon={<SportsSoccer />}
                onClick={() => navigate('/?tab=1')}
              >
                {t('games.viewGames', 'Ver jogos')}
              </Button>
            </Box>
          ) : (
            <List disablePadding dense>
              {players.map((player, index) => (
                <ListItem key={player.id} disablePadding sx={{ py: 0 }}>
                  <ListItemButton
                    onClick={() => setSelectedPlayerId(player.userId)}
                    sx={{ borderRadius: 2, py: 1, px: 1 }}
                  >
                    <ListItemAvatar sx={{ minWidth: 34 }}>
                      <Box sx={{ position: 'relative' }}>
                        <Avatar
                          src={player.userPhoto}
                          alt={player.userName}
                          sx={{ width: 30, height: 30, fontSize: '0.8rem' }}
                        >
                          {player.userName?.charAt(0)?.toUpperCase() || '?'}
                        </Avatar>
                        {index === 0 && (
                          <EmojiEvents
                            sx={{
                              fontSize: iconSizes.xs,
                              color: gTextColors.gold,
                              position: 'absolute',
                              top: -6,
                              right: -6,
                            }}
                          />
                        )}
                      </Box>
                    </ListItemAvatar>
                    <ListItemText
                      primary={player.userName}
                      primaryTypographyProps={{ variant: 'body2', fontWeight: 500, noWrap: true }}
                    />
                    <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5, ml: 1, flexShrink: 0 }}>
                      <Typography variant="body2" fontWeight={700} color="primary">
                        {player.points}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {t('ranking.pts')}
                      </Typography>
                    </Box>
                  </ListItemButton>
                </ListItem>
              ))}
            </List>
          )}
        </CardContent>
      </Card>
      {selectedPlayerId && (
        <PlayerCard userId={selectedPlayerId} onClose={() => setSelectedPlayerId(null)} />
      )}
    </>
  );
}

function ReconnectSuggestionWidget({
  groups,
  loading,
  error,
}: {
  groups: Group[];
  loading: boolean;
  error: string | null;
}) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const theme = useTheme();

  const suggestions = useMemo(
    () => getReconnectSuggestions(groups).slice(0, 1),
    [groups],
  );
  const suggestion: ReconnectSuggestion | undefined = suggestions[0];

  const handleCreateGame = useCallback(() => {
    if (!suggestion) return;
    navigate(`/game/create?groupId=${encodeURIComponent(suggestion.groupId)}&source=reconnect`);
  }, [navigate, suggestion]);

  if (loading) {
    return (
      <Card sx={{ mb: pageSpacing.sectionSpacing }}>
        <CardContent sx={{ py: 2 }}>
          <Skeleton variant="text" width="45%" height={24} />
          <Skeleton variant="text" width="75%" />
          <Skeleton variant="rounded" height={36} sx={{ mt: 1.5 }} />
        </CardContent>
      </Card>
    );
  }

  if (error) {
    return (
      <Card sx={{ mb: pageSpacing.sectionSpacing }}>
        <CardContent sx={{ py: 2 }}>
          <Alert severity="warning">{t('home.reconnect.loadError')}</Alert>
        </CardContent>
      </Card>
    );
  }

  if (!suggestion) return null;

  return (
    <Card
      sx={{
        mb: pageSpacing.sectionSpacing,
        border: `1px solid ${alpha(theme.palette.warning.main, 0.24)}`,
        bgcolor: alpha(theme.palette.warning.main, 0.06),
      }}
    >
      <CardContent sx={{ py: 2, '&:last-child': { pb: 2 } }}>
        <Box sx={{ display: 'flex', gap: 1.5, alignItems: 'flex-start' }}>
          <Avatar
            aria-hidden="true"
            sx={{
              bgcolor: alpha(theme.palette.warning.main, 0.16),
              color: theme.palette.mode === 'dark' ? theme.palette.warning.light : theme.palette.warning.dark,
              width: 44,
              height: 44,
            }}
          >
            <ReplayIcon />
          </Avatar>
          <Box sx={{ flex: 1, minWidth: 0 }}>
            <Typography variant="subtitle2" fontWeight={700}>
              {t('home.reconnect.title')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
              {suggestion.daysWithoutGame === null
                ? t('home.reconnect.noScheduleMessage', { group: suggestion.groupName })
                : t('home.reconnect.staleMessage', {
                  group: suggestion.groupName,
                  days: suggestion.daysWithoutGame,
                })}
            </Typography>
            <Box sx={{ display: 'flex', gap: 1, flexWrap: 'wrap', mt: 1.25 }}>
              <Chip
                size="small"
                icon={<GroupsIcon fontSize="small" />}
                label={t('home.reconnect.members', { count: suggestion.memberCount })}
                sx={sxPresets.softStatusChip(theme.palette.warning.main)}
              />
              <Chip
                size="small"
                label={t('home.reconnect.window', { days: RECONNECT_WINDOW_DAYS })}
                variant="outlined"
              />
            </Box>
            <Button
              variant="contained"
              size="small"
              startIcon={<SportsSoccer />}
              onClick={handleCreateGame}
              sx={{ mt: 1.5, fontWeight: 700 }}
            >
              {t('home.reconnect.action')}
            </Button>
          </Box>
        </Box>
      </CardContent>
    </Card>
  );
}

// ─── HomeTab ─────────────────────────────────────────────────────────────────

export function HomeTab() {
  const { t } = useTranslation();
  useDocumentTitle(t('nav.home'));
  const { user } = useAuth();
  const navigate = useNavigate();
  const theme = useTheme();
  const gColors = useGamificationColors();
  const isMd = useMediaQuery(theme.breakpoints.up('md'));

  const [activities, setActivities] = useState<Activity[]>([]);
  const [activitiesLoading, setActivitiesLoading] = useState(true);
  const [activitiesError, setActivitiesError] = useState(false);
  const [activitiesRetryKey, setActivitiesRetryKey] = useState(0);
  const { showError } = useToast();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;
  // Ref para t() — usado dentro do listener (useEffect dep [user?.id]) sem
  // re-subscrever ao trocar idioma
  const tRef = useRef(t);
  tRef.current = t;

  const [isPlayerCardOpen, setIsPlayerCardOpen] = useState(false);
  const queryClient = useQueryClient();

  // Escopado às queries desta tela (antes invalidava o cache do app inteiro).
  const handleRefresh = useCallback(async () => {
    await Promise.all(
      ['nextGame', 'miniRanking', 'confirmation', 'games', 'groups', 'activeSeason'].map((key) =>
        queryClient.invalidateQueries({ queryKey: [key] }),
      ),
    );
  }, [queryClient]);

  // ─── Checklist de Primeiros Passos (Fase 1) ──────────────────────────────────
  const {
    state: onboardingState,
    loading: onboardingLoading,
    hasSeenCarousel,
    onChecklistDismissed,
  } = useOnboarding();
  const { groups, loading: groupsLoading, error: groupsError } = useGroups();

  useEffect(() => {
    if (onboardingLoading || hasSeenCarousel()) return;
    navigate('/guide');
  }, [hasSeenCarousel, navigate, onboardingLoading]);

  // Deriva passos de dados de domínio existentes — não são checkboxes manuais
  const checklistSteps: ChecklistStep[] = useMemo(() => [
    {
      id: 'complete_profile',
      label: t('onboarding.checklistCompleteProfile'),
      subtitle: t('onboarding.checklistCompleteProfileDesc'),
      actionLabel: t('onboarding.checklistGoToProfile'),
      navigateTo: '/profile',
      completed: !!(user?.nickname || user?.photoUrl),
    },
    {
      id: 'join_or_create_group',
      label: t('onboarding.checklistJoinGroup'),
      subtitle: t('onboarding.checklistJoinGroupDesc'),
      actionLabel: t('common.viewGroups'),
      navigateTo: '/?tab=2',
      completed: (groups?.length ?? 0) > 0,
    },
    {
      id: 'confirm_presence',
      label: t('onboarding.checklistConfirmPresence'),
      subtitle: t('onboarding.checklistConfirmPresenceDesc'),
      actionLabel: t('common.viewGames'),
      navigateTo: '/?tab=1',
      completed: (user?.totalGames ?? 0) > 0
    },
    {
      id: 'play_first_game',
      label: t('onboarding.checklistPlayFirstGame'),
      subtitle: t('onboarding.checklistPlayFirstGameDesc'),
      actionLabel: t('common.viewGames'),
      navigateTo: '/?tab=1',
      completed: (user?.totalGames ?? 0) > 0
    },
  ], [user, groups, t]);

  const checklistVisible =
    !onboardingLoading &&
    !onboardingState.checklistDismissed &&
    onboardingState.checklistCompletedAt === null &&
    checklistSteps.some(s => !s.completed);

  // #4629 item 14: novato (sem jogo, sem grupo) vê boas-vindas com ações de
  // jogo em vez do destaque para convidar amigos.
  const isNewUser = (user?.totalGames ?? 0) === 0 && (groups?.length ?? 0) === 0;

  const currentXp = user?.experiencePoints || 0;
  const { currentLevel, levelEntry, progress, xpRemaining, nextLevelName } = useMemo(() => {
    const level = getLevelForXp(currentXp);
    return {
      currentLevel: level,
      levelEntry: getLevelEntry(level),
      progress: getXpProgress(currentXp),
      xpRemaining: getXpRemaining(currentXp),
      nextLevelName: level < 20 ? getLevelEntry(level + 1).name : '',
    };
  }, [currentXp]);
  const levelColor = currentLevel >= 19 ? gColors.gold
    : currentLevel >= 16 ? theme.palette.error.main
    : currentLevel >= 13 ? gColors.mvp
    : currentLevel >= 11 ? theme.palette.info.main
    : currentLevel >= 9 ? gColors.level
    : currentLevel >= 6 ? theme.palette.success.main
    : currentLevel >= 3 ? gColors.silver
    : gColors.bronze;

  const heroStats = useMemo(
    () => [
      { value: user?.totalGames || 0, label: t('profile.games'), icon: <SportsSoccer aria-hidden="true" sx={{ fontSize: 18, opacity: 0.92 }} />, navigateTo: '/?tab=1' },
      { value: user?.totalGoals || 0, label: t('profile.goals'), icon: <SportsScore aria-hidden="true" sx={{ fontSize: 18, opacity: 0.92 }} />, navigateTo: '/statistics' },
      { value: user?.mvpCount || 0, label: t('profile.mvp'), icon: <EmojiEvents aria-hidden="true" sx={{ fontSize: 18, opacity: 0.92 }} />, navigateTo: '/statistics' },
    ],
    [user?.totalGames, user?.totalGoals, user?.mvpCount, t],
  );

  useEffect(() => {
    const uid = user?.id;
    if (!uid) {
      setActivitiesLoading(false);
      return;
    }

    let cancelled = false;
    setActivitiesError(false);

    const notificationsRef = collection(db, 'notifications');
    const q = query(
      notificationsRef,
      where('user_id', '==', uid),
      orderBy('created_at', 'desc'),
      limit(5),
    );

    const unsubscribe = onSnapshot(
      q,
      (snapshot) => {
        if (cancelled) return;
        const data = snapshot.docs.map((docSnap) => {
          const raw = docSnap.data();
          const d = snakeToCamel<RawActivityDoc>(raw);
          const createdAt = (raw.created_at || raw.createdAt)?.toDate?.();
          return {
            id: docSnap.id,
            type: d.type || 'notification',
            title: d.title || '',
            message: d.message || d.body || '',
            time: createdAt ? formatTimeAgoUtil(createdAt) : '',
            createdAt,
            actorName: d.senderName || '',
            actorPhoto: d.senderPhoto || '',
            referenceType: d.referenceType || '',
            referenceId: d.referenceId || '',
            groupId: d.groupId || '',
            senderId: d.senderId || '',
          } as Activity;
        });
        if (!cancelled) {
          setActivities(data);
          setActivitiesError(false);
          setActivitiesLoading(false);
        }
      },
      (err) => {
        if (cancelled) return;
        logger.error('Error in recent activities listener:', err);
        showErrorRef.current(tRef.current('ranking.loadActivitiesError'));
        setActivitiesError(true);
        setActivitiesLoading(false);
      },
    );

    return () => {
      cancelled = true;
      unsubscribe();
    };
  }, [user?.id, activitiesRetryKey]);

  const activitiesFeed = activitiesError && activities.length === 0 ? (
    <Alert
      severity="error"
      sx={{ mb: 2 }}
      action={
        <Button
          color="inherit"
          size="small"
          onClick={() => {
            setActivitiesLoading(true);
            setActivitiesRetryKey((k) => k + 1);
          }}
        >
          {t('common.retry')}
        </Button>
      }
    >
      {t('ranking.loadActivitiesError')}
    </Alert>
  ) : (
    <RecentActivityFeed activities={activities} loading={activitiesLoading} />
  );

  // ====== Main Render ======

  return (
    <PullToRefresh onRefresh={handleRefresh}>
    <PageContainer maxWidth="dashboard">
      {/* Hub Header — Hero Editorial 2027 (2 zonas no desktop, fluido no mobile) */}
      <Card
        sx={[
          sxPresets.gradientHero,
          {
            flexShrink: 0,
            mb: 2.5,
            borderRadius: 4,
            '&::before': {
              content: '""',
              position: 'absolute',
              inset: 0,
              background: `radial-gradient(circle at 88% 12%, ${alpha(theme.palette.common.white, 0.18)} 0%, transparent 52%)`,
              pointerEvents: 'none',
            },
          },
        ]}
      >
        <CardContent sx={{ p: { xs: 2.25, sm: 3 }, position: 'relative', zIndex: 1 }}>
          <Box
            sx={{
              display: 'grid',
              gridTemplateColumns: { xs: '1fr', lg: 'minmax(0, 1.35fr) minmax(0, 1fr)' },
              gap: { xs: 2.25, lg: 3.5 },
              alignItems: 'center',
            }}
          >
            {/* Coluna esquerda: Identidade + XP */}
            <Box sx={{ minWidth: 0 }}>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 2, mb: 2 }}>
                <Box sx={{ position: 'relative', flexShrink: 0 }}>
                  <Avatar
                    src={user?.photoUrl}
                    alt={user?.name || t('profile.defaultUserName')}
                    onClick={() => setIsPlayerCardOpen(true)}
                    role="button"
                    tabIndex={0}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        setIsPlayerCardOpen(true);
                      }
                    }}
                    aria-label={t('profile.openPlayerCardAria')}
                    sx={{
                      width: { xs: 56, sm: 64 },
                      height: { xs: 56, sm: 64 },
                      bgcolor: alpha(theme.palette.common.white, 0.2),
                      color: 'common.white',
                      fontWeight: 'bold',
                      fontSize: '1.4rem',
                      border: `2.5px solid ${alpha(theme.palette.common.white, 0.85)}`,
                      boxShadow: `0 4px 14px ${alpha(theme.palette.common.black, 0.25)}`,
                      cursor: 'pointer',
                    }}
                  >
                    {user?.name?.charAt(0)?.toUpperCase() || '?'}
                  </Avatar>
                  <Box
                    component="button"
                    type="button"
                    onClick={() => navigate('/level-journey')}
                    aria-label={t('profile.viewLevelJourneyAria', { level: currentLevel })}
                    sx={{
                      position: 'absolute',
                      bottom: -4,
                      right: -4,
                      width: 26,
                      height: 26,
                      borderRadius: '50%',
                      bgcolor: levelColor,
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      border: '2px solid',
                      borderColor: 'background.paper',
                      boxShadow: `0 2px 8px ${alpha(theme.palette.common.black, 0.35)}`,
                      cursor: 'pointer',
                      appearance: 'none',
                      p: 0,
                      '&::after': { content: '""', position: 'absolute', inset: -10 },
                    }}
                  >
                    <Typography variant="caption" fontWeight="bold" sx={{ color: theme.palette.getContrastText(levelColor), lineHeight: 1 }}>
                      {currentLevel}
                    </Typography>
                  </Box>
                </Box>

                <Box
                  sx={{ flex: 1, minWidth: 0, cursor: 'pointer' }}
                  onClick={() => setIsPlayerCardOpen(true)}
                  role="button"
                  tabIndex={0}
                  aria-label={t('profile.openPlayerCardAria')}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      setIsPlayerCardOpen(true);
                    }
                  }}
                >
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                    <Typography
                      variant="h5"
                      fontWeight={800}
                      noWrap
                      sx={{
                        fontSize: { xs: '1.25rem', sm: '1.5rem' },
                        lineHeight: 1.2,
                        letterSpacing: '-0.02em',
                        color: 'common.white',
                      }}
                    >
                      {t('profile.greeting', { name: user?.name?.split(' ')[0] || t('profile.defaultPlayerName') })}
                    </Typography>
                    <TeamBadge teamId={user?.favoriteTeam} size={24} />
                  </Box>
                  <Typography
                    variant="body2"
                    noWrap
                    sx={{ color: alpha(theme.palette.common.white, 0.88), mt: 0.25, fontWeight: 500 }}
                  >
                    {levelEntry.name} • {currentXp.toLocaleString(navigator.language || 'pt-BR')} XP
                  </Typography>
                </Box>

                <Button
                  variant="outlined"
                  size="small"
                  onClick={() => navigate('/level-journey')}
                  sx={{
                    display: { xs: 'none', sm: 'inline-flex' },
                    flexShrink: 0,
                    borderRadius: 999,
                    px: 2,
                    minHeight: 36,
                    color: 'common.white',
                    borderColor: alpha(theme.palette.common.white, 0.36),
                    bgcolor: alpha(theme.palette.common.white, 0.1),
                    backdropFilter: 'blur(6px)',
                    fontWeight: 600,
                    '&:hover': {
                      borderColor: alpha(theme.palette.common.white, 0.7),
                      bgcolor: alpha(theme.palette.common.white, 0.18),
                    },
                  }}
                >
                  {t('profile.viewLevelJourney')}
                </Button>
              </Box>

              {/* Progresso de XP */}
              <Box
                sx={{ cursor: 'pointer' }}
                onClick={() => navigate('/level-journey')}
                role="button"
                tabIndex={0}
                aria-label={t('profile.viewLevelJourneyAria', { level: currentLevel })}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    navigate('/level-journey');
                  }
                }}
              >
                <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', mb: 0.75, gap: 1 }}>
                  <Typography variant="caption" sx={{ color: alpha(theme.palette.common.white, 0.9), fontWeight: 600 }}>
                    {currentLevel < 20
                      ? t('profile.xpToNextLevel', { xp: xpRemaining.toLocaleString(navigator.language || 'pt-BR'), levelName: nextLevelName })
                      : t('profile.levelMax')}
                  </Typography>
                  <Typography variant="caption" sx={{ color: alpha(theme.palette.common.white, 0.8), fontWeight: 600, flexShrink: 0 }}>
                    {t('profile.levelLabel', { level: currentLevel })}
                    {currentLevel < 20 ? ` → ${currentLevel + 1}` : ''}
                  </Typography>
                </Box>
                <LinearProgress
                  variant="determinate"
                  value={progress * 100}
                  aria-label={t('profile.levelProgressAria')}
                  sx={[
                    sxPresets.roundedProgress,
                    {
                      height: 8,
                      bgcolor: alpha(theme.palette.common.white, 0.18),
                      '& .MuiLinearProgress-bar': {
                        borderRadius: 999,
                        bgcolor: theme.palette.common.white,
                      },
                    },
                  ]}
                />
              </Box>
            </Box>

            {/* Coluna direita: 3 KPIs em vidro translúcido harmonizados */}
            <Box>
              <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(3, minmax(0, 1fr))', gap: 1.25 }}>
                {heroStats.map((stat) => (
                  <ButtonBase
                    key={stat.label}
                    aria-label={t('home.viewStat', { stat: stat.label })}
                    onClick={(e) => {
                      e.stopPropagation();
                      navigate(stat.navigateTo);
                    }}
                    sx={{
                      textAlign: 'center',
                      bgcolor: alpha(theme.palette.common.white, 0.12),
                      border: `1px solid ${alpha(theme.palette.common.white, 0.18)}`,
                      backdropFilter: 'blur(8px)',
                      borderRadius: 3,
                      py: { xs: 1.25, sm: 1.75 },
                      px: 1,
                      display: 'flex',
                      flexDirection: 'column',
                      alignItems: 'center',
                      gap: 0.25,
                      color: 'common.white',
                      transition: theme.transitions.create(['background-color', 'border-color'], {
                        duration: theme.transitions.duration.shortest,
                      }),
                      '&:hover': {
                        bgcolor: alpha(theme.palette.common.white, 0.2),
                        borderColor: alpha(theme.palette.common.white, 0.35),
                      },
                    }}
                  >
                    <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                      {stat.icon}
                      <Typography
                        variant="h5"
                        fontWeight={800}
                        sx={{
                          fontSize: { xs: '1.25rem', sm: '1.5rem' },
                          lineHeight: 1.15,
                          fontVariantNumeric: 'tabular-nums',
                          color: 'common.white',
                        }}
                      >
                        {stat.value}
                      </Typography>
                    </Box>
                    <Typography
                      variant="caption"
                      sx={{ color: alpha(theme.palette.common.white, 0.85), fontWeight: 600 }}
                    >
                      {stat.label}
                    </Typography>
                  </ButtonBase>
                ))}
              </Box>

              {/* No mobile, botão "Ver jornada" compacto abaixo dos KPIs */}
              <Button
                variant="outlined"
                fullWidth
                size="small"
                onClick={() => navigate('/level-journey')}
                sx={{
                  display: { xs: 'inline-flex', sm: 'none' },
                  mt: 1.5,
                  borderRadius: 999,
                  minHeight: 38,
                  color: 'common.white',
                  borderColor: alpha(theme.palette.common.white, 0.36),
                  bgcolor: alpha(theme.palette.common.white, 0.1),
                  fontWeight: 600,
                }}
              >
                {t('profile.viewLevelJourney')}
              </Button>
            </Box>
          </Box>
        </CardContent>
      </Card>

      {isNewUser && (
        <Card
          sx={{
            mb: 2.5,
            overflow: 'hidden',
            border: `1px solid ${alpha(theme.palette.primary.main, 0.28)}`,
            background: `linear-gradient(120deg, ${alpha(theme.palette.primary.main, 0.1)}, ${theme.palette.background.paper} 65%)`,
          }}
        >
          <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
            <Typography variant="subtitle1" fontWeight={800} sx={{ mb: 0.5, letterSpacing: '-0.01em' }}>
              {t('home.welcomeTitle')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
              {t('home.welcomeDesc')}
            </Typography>
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.25}>
              <Button
                variant="contained"
                onClick={() => navigate('/public-games')}
                startIcon={<SportsSoccer aria-hidden="true" />}
                sx={{ borderRadius: 999, px: 2.5 }}
              >
                {t('home.welcomeViewPublic')}
              </Button>
              <Button
                variant="outlined"
                onClick={() => navigate('/game/create')}
                startIcon={<AddIcon aria-hidden="true" />}
                sx={{ borderRadius: 999, px: 2.5 }}
              >
                {t('home.welcomeCreate')}
              </Button>
            </Stack>
          </CardContent>
        </Card>
      )}

      {isMd ? (
        <Grid container spacing={2.5} sx={{ flex: 1, minHeight: 0, alignItems: 'stretch' }}>
          <Grid xs={12} md={7} lg={8} sx={{ display: 'flex', flexDirection: 'column' }}>
            <FirstStepsChecklist
              steps={checklistSteps}
              visible={checklistVisible}
              title={t('onboarding.playerFirstStepsTitle')}
              onDismiss={() => {
                const stepsDone = checklistSteps.filter(s => s.completed).length;
                onChecklistDismissed(stepsDone, checklistSteps.length);
              }}
              maxIncomplete={2}
            />

            <QuickCreateCard />

            <ReconnectSuggestionWidget
              groups={groups}
              loading={groupsLoading}
              error={groupsError}
            />

            <NextGameWidget />

            <MiniRankingWidget groups={groups} />
          </Grid>

          <Grid xs={12} md={5} lg={4} sx={{ display: 'flex', flexDirection: 'column' }}>
            <Box sx={{ flexShrink: 0 }}>
              <StreakWidget streak={user?.currentStreak || 0} bestStreak={user?.bestStreak} mb={2} />
            </Box>

            {!isNewUser && (
              <Box sx={{ flexShrink: 0 }}>
                <HomeInviteCard onInvite={() => navigate('/invite-friend')} />
              </Box>
            )}

            <Box sx={{ flex: 1, minHeight: 0, overflow: 'auto' }}>
              {activitiesFeed}
            </Box>
          </Grid>
        </Grid>
      ) : (
        <>
          <FirstStepsChecklist
            steps={checklistSteps}
            visible={checklistVisible}
            title={t('onboarding.playerFirstStepsTitle')}
            onDismiss={() => {
              const stepsDone = checklistSteps.filter(s => s.completed).length;
              onChecklistDismissed(stepsDone, checklistSteps.length);
            }}
            maxIncomplete={2}
          />

          <QuickCreateCard />

          <ReconnectSuggestionWidget
            groups={groups}
            loading={groupsLoading}
            error={groupsError}
          />

          <NextGameWidget />

          <StreakWidget streak={user?.currentStreak || 0} bestStreak={user?.bestStreak} mb={2} />

          {!isNewUser && (
            <HomeInviteCard onInvite={() => navigate('/invite-friend')} />
          )}

          <MiniRankingWidget groups={groups} />

          <Box sx={{ mt: 1 }}>
            {activitiesFeed}
          </Box>
        </>
      )}
      {isPlayerCardOpen && (
        <PlayerCard userId={user?.id || null} onClose={() => setIsPlayerCardOpen(false)} />
      )}
    </PageContainer>
    </PullToRefresh>
  );
}

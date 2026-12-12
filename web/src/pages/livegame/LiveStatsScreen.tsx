import { useState, useEffect, useRef, useMemo } from 'react';
import { useParams } from 'react-router-dom';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import {
  Box,
  Typography,
  Card,
  CardContent,
  IconButton,
  Tabs,
  Tab,
  Paper,
  Avatar,
  List,
  ListItem,
  ListItemAvatar,
  ListItemText,
  Divider,
  Chip,
  useTheme,
  alpha,
} from '@mui/material';
import Grid from '@mui/material/Unstable_Grid2';
import {
  ArrowBack as BackIcon,
  SportsSoccer as SoccerIcon,
  TrendingUp as TrendingIcon,
  Person as PersonIcon,
  Star as StarIcon,
} from '@mui/icons-material';
import { doc, collection, query, where, limit, onSnapshot } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { useToast } from '../../contexts/ToastContext';
import { LoadingState } from '../../components/common/GameCard';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { readScoresMap } from '../../utils/liveScores';
import { createLogger } from '../../utils/logger';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { PageContainer } from '../../components/common/PageContainer';
import { useTranslation } from 'react-i18next';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';

const logger = createLogger('LiveStatsScreen');
const EVENTS_LIMIT = 500;
const TEAMS_LIMIT = 50;

interface GameEvent {
  id: string;
  type: 'GOAL' | 'ASSIST' | 'YELLOW_CARD' | 'RED_CARD' | 'SAVE';
  playerId: string;
  playerName: string;
  assistedById?: string;
  assistedByName?: string;
  teamId?: string;
  minute: number;
  createdAt: Date;
}

interface TeamSummary {
  id: string;
  name: string;
  score: number;
}

interface PlayerMatchStat {
  playerId: string;
  playerName: string;
  teamId?: string;
  goals: number;
  assists: number;
  saves: number;
  yellowCards: number;
  redCards: number;
}

interface RawGameDoc {
  status?: string;
  team1Name?: string;
  team2Name?: string;
  teamAScore?: number;
  team1Score?: number;
  teamBScore?: number;
  team2Score?: number;
}

export const LiveStatsScreen: React.FC = () => {
  useHideMobileTopBar();
  const { t } = useTranslation();
  useDocumentTitle(t('games.liveStats.title'));
  const navigateBack = useNavigateBack('/?tab=1');
  const theme = useTheme();
  const { gameId } = useParams<{ gameId: string }>();
  const { showError } = useToast();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;
  const tRef = useRef(t);
  tRef.current = t;

  const [tabValue, setTabValue] = useState(0);
  const [gameMeta, setGameMeta] = useState<RawGameDoc | null>(null);
  const [liveScoreRaw, setLiveScoreRaw] = useState<Record<string, unknown> | null>(null);
  const [teamsById, setTeamsById] = useState<Record<string, TeamSummary>>({});
  const [events, setEvents] = useState<GameEvent[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [retryCount, setRetryCount] = useState(0);

  const handleRetry = () => {
    setError(null);
    setLoading(true);
    setRetryCount((n) => n + 1);
  };

  useEffect(() => {
    if (!gameId) {
      setError(tRef.current('games.notFound'));
      setLoading(false);
      return undefined;
    }

    let cancelled = false;

    const unsubscribeGame = onSnapshot(
      doc(db, 'games', gameId),
      (snap) => {
        if (cancelled) return;
        if (!snap.exists()) {
          setError(tRef.current('games.notFound'));
          setLoading(false);
          return;
        }
        const raw = snap.data();
        const data = snakeToCamel<RawGameDoc>(raw);
        setGameMeta({
          status: String(raw.status ?? data.status ?? ''),
          team1Name: String(raw.team1_name ?? data.team1Name ?? ''),
          team2Name: String(raw.team2_name ?? data.team2Name ?? ''),
          team1Score: Number(raw.team1_score ?? data.team1Score ?? data.teamAScore ?? 0),
          team2Score: Number(raw.team2_score ?? data.team2Score ?? data.teamBScore ?? 0),
        });
        setError(null);
        setLoading(false);
      },
      (err) => {
        logger.error('Error listening game stats:', err);
        if (!cancelled) {
          setError(tRef.current('feedback.statistics.loadLiveError'));
          showErrorRef.current(tRef.current('games.liveStats.loadError'));
          setLoading(false);
        }
      },
    );

    const unsubscribeLiveScore = onSnapshot(
      doc(db, 'live_scores', gameId),
      (snap) => {
        if (cancelled) return;
        setLiveScoreRaw(snap.exists() ? (snap.data() as Record<string, unknown>) : null);
      },
      (err) => {
        logger.error('Error listening live_scores:', err);
      },
    );

    const unsubscribeTeams = onSnapshot(
      query(collection(db, 'teams'), where('game_id', '==', gameId), limit(TEAMS_LIMIT)),
      (snap) => {
        if (cancelled) return;
        const map: Record<string, TeamSummary> = {};
        for (const teamDoc of snap.docs) {
          const raw = teamDoc.data();
          map[teamDoc.id] = {
            id: teamDoc.id,
            name: String(raw.name ?? teamDoc.id),
            score: Number(raw.score ?? 0),
          };
        }
        setTeamsById(map);
      },
      (err) => {
        logger.error('Error listening teams:', err);
      },
    );

    const unsubscribeEvents = onSnapshot(
      query(collection(db, 'game_events'), where('game_id', '==', gameId), limit(EVENTS_LIMIT)),
      (snap) => {
        if (cancelled) return;
        const mapped: GameEvent[] = snap.docs.map((d) => {
          const raw = d.data();
          const data = snakeToCamel(raw);
          return {
            id: d.id,
            type: String(raw.event_type ?? raw.type ?? data.eventType ?? data.type ?? 'GOAL') as GameEvent['type'],
            playerId: String(raw.player_id ?? data.playerId ?? ''),
            playerName: String(raw.player_name ?? data.playerName ?? 'Jogador'),
            assistedById: typeof (raw.assisted_by_id ?? data.assistedById) === 'string'
              ? String(raw.assisted_by_id ?? data.assistedById)
              : undefined,
            assistedByName: typeof (raw.assisted_by_name ?? data.assistedByName) === 'string'
              ? String(raw.assisted_by_name ?? data.assistedByName)
              : undefined,
            teamId: typeof (raw.team_id ?? data.teamId) === 'string'
              ? String(raw.team_id ?? data.teamId)
              : undefined,
            minute: Number(raw.minute ?? data.minute ?? 0),
            createdAt: (raw.created_at || raw.createdAt)?.toDate?.() || new Date(),
          };
        });
        mapped.sort((a, b) => a.minute - b.minute || a.createdAt.getTime() - b.createdAt.getTime());
        setEvents(mapped);
      },
      (err) => {
        logger.error('Error listening live game events:', err);
      },
    );

    return () => {
      cancelled = true;
      unsubscribeGame();
      unsubscribeLiveScore();
      unsubscribeTeams();
      unsubscribeEvents();
    };
  }, [gameId, retryCount]);

  // Placar autoritativo: live_scores (durante LIVE) com fallback para games (pós-FINISHED).
  const scoreboard = useMemo(() => {
    const scoresMap = liveScoreRaw ? readScoresMap(liveScoreRaw) : new Map<string, number>();
    const team1Id = typeof liveScoreRaw?.team1_id === 'string' ? liveScoreRaw.team1_id : Object.keys(teamsById)[0] ?? '';
    const team2Id = typeof liveScoreRaw?.team2_id === 'string' ? liveScoreRaw.team2_id : Object.keys(teamsById)[1] ?? '';

    const teamAName = (team1Id && teamsById[team1Id]?.name) || gameMeta?.team1Name || t('games.teamA');
    const teamBName = (team2Id && teamsById[team2Id]?.name) || gameMeta?.team2Name || t('games.teamB');

    const teamAScore =
      (team1Id && scoresMap.has(team1Id) ? scoresMap.get(team1Id)! : undefined)
      ?? (typeof liveScoreRaw?.team1_score === 'number' ? liveScoreRaw.team1_score : undefined)
      ?? gameMeta?.team1Score
      ?? 0;
    const teamBScore =
      (team2Id && scoresMap.has(team2Id) ? scoresMap.get(team2Id)! : undefined)
      ?? (typeof liveScoreRaw?.team2_score === 'number' ? liveScoreRaw.team2_score : undefined)
      ?? gameMeta?.team2Score
      ?? 0;

    return { team1Id, team2Id, teamAName, teamBName, teamAScore, teamBScore };
  }, [liveScoreRaw, teamsById, gameMeta, t]);

  // Estatísticas individuais derivadas em tempo real do stream oficial game_events.
  const playerStats = useMemo<PlayerMatchStat[]>(() => {
    const byPlayer = new Map<string, PlayerMatchStat>();
    const ensure = (playerId: string, playerName: string, teamId?: string) => {
      let entry = byPlayer.get(playerId);
      if (!entry) {
        entry = {
          playerId,
          playerName,
          teamId,
          goals: 0,
          assists: 0,
          saves: 0,
          yellowCards: 0,
          redCards: 0,
        };
        byPlayer.set(playerId, entry);
      }
      return entry;
    };

    for (const ev of events) {
      if (ev.playerId) {
        const entry = ensure(ev.playerId, ev.playerName, ev.teamId);
        if (ev.type === 'GOAL') entry.goals += 1;
        else if (ev.type === 'ASSIST') entry.assists += 1;
        else if (ev.type === 'SAVE') entry.saves += 1;
        else if (ev.type === 'YELLOW_CARD') entry.yellowCards += 1;
        else if (ev.type === 'RED_CARD') entry.redCards += 1;
      }
      if (ev.type === 'GOAL' && ev.assistedById && ev.assistedById !== ev.playerId) {
        const assistEntry = ensure(
          ev.assistedById,
          ev.assistedByName || t('players.defaultName'),
          ev.teamId,
        );
        assistEntry.assists += 1;
      }
    }

    return [...byPlayer.values()].sort(
      (a, b) =>
        b.goals - a.goals
        || b.assists - a.assists
        || b.saves - a.saves
        || a.playerName.localeCompare(b.playerName),
    );
  }, [events, t]);

  const topScorerA = useMemo(() => {
    const candidates = playerStats.filter(
      (p) => p.goals > 0 && (!scoreboard.team1Id || p.teamId === scoreboard.team1Id),
    );
    return candidates[0] ? { name: candidates[0].playerName, goals: candidates[0].goals } : null;
  }, [playerStats, scoreboard.team1Id]);

  const topScorerB = useMemo(() => {
    const candidates = playerStats.filter(
      (p) => p.goals > 0 && Boolean(scoreboard.team2Id) && p.teamId === scoreboard.team2Id,
    );
    return candidates[0] ? { name: candidates[0].playerName, goals: candidates[0].goals } : null;
  }, [playerStats, scoreboard.team2Id]);

  const getEventLabel = (type: string): string => {
    switch (type) {
      case 'GOAL': return t('games.events.goal');
      case 'ASSIST': return t('games.events.assist');
      case 'YELLOW_CARD': return t('games.events.yellow_card');
      case 'RED_CARD': return t('games.events.red_card');
      case 'SAVE': return t('games.events.save');
      default: return type;
    }
  };

  const getEventIcon = (type: string) => {
    switch (type) {
      case 'GOAL':
        return <SoccerIcon color="success" />;
      case 'ASSIST':
        return <TrendingIcon color="info" />;
      case 'YELLOW_CARD':
        return <Box sx={{ width: 12, height: 16, bgcolor: 'warning.main', borderRadius: 0.5 }} />;
      case 'RED_CARD':
        return <Box sx={{ width: 12, height: 16, bgcolor: 'error.main', borderRadius: 0.5 }} />;
      case 'SAVE':
        return <StarIcon color="warning" />;
      default:
        return <PersonIcon />;
    }
  };

  return (
    <Box sx={{ pb: 4 }}>
      <Box
        sx={{
          position: 'sticky',
          top: 0,
          bgcolor: 'background.paper',
          zIndex: 10,
          borderBottom: `1px solid ${theme.palette.divider}`,
        }}
      >
        <Box sx={{ display: 'flex', alignItems: 'center', p: 1 }}>
          <IconButton onClick={navigateBack} aria-label={t('a11y.back')} sx={{ minWidth: 44, minHeight: 44 }}>
            <BackIcon />
          </IconButton>
          <Typography variant="h6" component="h1" noWrap sx={{ ml: 1, minWidth: 0, flex: 1 }}>
            {t('games.liveStats.title')}
          </Typography>
          {gameMeta?.status === 'LIVE' && (
            <Chip label={t('games.status.LIVE', { defaultValue: 'AO VIVO' })} color="error" size="small" sx={{ mr: 1, fontWeight: 700 }} />
          )}
        </Box>
        {!error && !loading && (
          <Tabs value={tabValue} onChange={(_, v) => setTabValue(v)} variant="fullWidth" aria-label={t('a11y.liveStatsCategories')}>
            <Tab label={t('games.liveStats.tabScoreboard')} />
            <Tab label={`${t('games.liveStats.tabEvents')} (${events.length})`} />
            <Tab label={`${t('games.liveStats.tabPlayers')} (${playerStats.length})`} />
          </Tabs>
        )}
      </Box>

      {error ? (
        <ErrorState message={error} onRetry={handleRetry} />
      ) : loading ? (
        <LoadingState shimmerCount={4} itemType="CARD" />
      ) : (
        <PageContainer maxWidth="dashboard">
          {tabValue === 0 && (
            <>
              <Card sx={{ mb: 2, textAlign: 'center' }}>
                <CardContent>
                  <Grid container spacing={2} alignItems="center">
                    <Grid xs={5}>
                      <Typography variant="h2" fontWeight={700} color="primary">
                        {scoreboard.teamAScore}
                      </Typography>
                      <Chip label={scoreboard.teamAName} color="primary" />
                    </Grid>
                    <Grid xs={2}>
                      <Typography variant="h5" color="text.secondary">
                        X
                      </Typography>
                    </Grid>
                    <Grid xs={5}>
                      <Typography variant="h2" fontWeight={700} color="secondary">
                        {scoreboard.teamBScore}
                      </Typography>
                      <Chip label={scoreboard.teamBName} color="secondary" />
                    </Grid>
                  </Grid>
                </CardContent>
              </Card>

              <Grid container spacing={2}>
                <Grid xs={12} sm={6}>
                  <Paper variant="outlined" sx={{ p: 2 }}>
                    <Typography variant="caption" color="text.secondary">
                      {t('games.liveStats.topScorerA')}
                    </Typography>
                    {topScorerA ? (
                      <>
                        <Typography variant="subtitle1" fontWeight={600} noWrap>
                          {topScorerA.name}
                        </Typography>
                        <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                          <SoccerIcon fontSize="small" color="success" />
                          <Typography>{t('games.liveStats.goals', { count: topScorerA.goals })}</Typography>
                        </Box>
                      </>
                    ) : (
                      <Typography variant="body2" color="text.disabled">
                        {t('games.liveStats.noGoals')}
                      </Typography>
                    )}
                  </Paper>
                </Grid>
                <Grid xs={12} sm={6}>
                  <Paper variant="outlined" sx={{ p: 2 }}>
                    <Typography variant="caption" color="text.secondary">
                      {t('games.liveStats.topScorerB')}
                    </Typography>
                    {topScorerB ? (
                      <>
                        <Typography variant="subtitle1" fontWeight={600} noWrap>
                          {topScorerB.name}
                        </Typography>
                        <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                          <SoccerIcon fontSize="small" color="success" />
                          <Typography>{t('games.liveStats.goals', { count: topScorerB.goals })}</Typography>
                        </Box>
                      </>
                    ) : (
                      <Typography variant="body2" color="text.disabled">
                        {t('games.liveStats.noGoals')}
                      </Typography>
                    )}
                  </Paper>
                </Grid>
              </Grid>
            </>
          )}

          {tabValue === 1 && (
            <Card>
              <List disablePadding aria-label={t('a11y.gameEvents')}>
                {events.length === 0 ? (
                  <EmptyState arte="prancheta_vazia" icon={<SoccerIcon />} title={t('empty.noEventYet')} animate={false} sx={{ py: 4 }} />
                ) : (
                  events.map((event, index) => (
                    <Box key={event.id}>
                      {index > 0 && <Divider />}
                      <ListItem>
                        <ListItemAvatar>
                          <Avatar aria-hidden="true" sx={{ bgcolor: alpha(theme.palette.primary.main, 0.1) }}>
                            {getEventIcon(event.type)}
                          </Avatar>
                        </ListItemAvatar>
                        <ListItemText
                          primary={event.playerName}
                          primaryTypographyProps={{ noWrap: true }}
                          sx={{ minWidth: 0 }}
                          secondary={
                            `${getEventLabel(event.type)}`
                            + (event.assistedByName ? ` · ${t('games.events.assist')}: ${event.assistedByName}` : '')
                            + (event.teamId && teamsById[event.teamId]?.name ? ` · ${teamsById[event.teamId].name}` : '')
                          }
                        />
                        <Chip label={`${event.minute}'`} size="small" sx={{ flexShrink: 0, ml: 1 }} />
                      </ListItem>
                    </Box>
                  ))
                )}
              </List>
            </Card>
          )}

          {tabValue === 2 && (
            <Card>
              {playerStats.length === 0 ? (
                <EmptyState arte="prancheta_vazia" icon={<SoccerIcon />} title={t('empty.noEventYet')} animate={false} sx={{ py: 4 }} />
              ) : (
                <List disablePadding aria-label={t('games.liveStats.tabPlayers')}>
                  {playerStats.map((stat, index) => (
                    <Box key={stat.playerId}>
                      {index > 0 && <Divider />}
                      <ListItem>
                        <ListItemAvatar>
                          <Avatar sx={{ bgcolor: alpha(theme.palette.primary.main, 0.14), color: 'primary.main', fontWeight: 700 }}>
                            {index + 1}
                          </Avatar>
                        </ListItemAvatar>
                        <ListItemText
                          primary={stat.playerName}
                          primaryTypographyProps={{ noWrap: true, fontWeight: 600 }}
                          secondary={stat.teamId ? (teamsById[stat.teamId]?.name ?? undefined) : undefined}
                          sx={{ minWidth: 0 }}
                        />
                        <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap', justifyContent: 'flex-end' }}>
                          {stat.goals > 0 && (
                            <Chip size="small" color="success" label={`${stat.goals}G`} aria-label={`${stat.goals} gols`} />
                          )}
                          {stat.assists > 0 && (
                            <Chip size="small" color="info" label={`${stat.assists}A`} aria-label={`${stat.assists} assistências`} />
                          )}
                          {stat.saves > 0 && (
                            <Chip size="small" color="primary" label={`${stat.saves}D`} aria-label={`${stat.saves} defesas`} />
                          )}
                          {stat.yellowCards > 0 && (
                            <Chip size="small" color="warning" label={`${stat.yellowCards}CA`} aria-label={`${stat.yellowCards} cartões amarelos`} />
                          )}
                          {stat.redCards > 0 && (
                            <Chip size="small" color="error" label={`${stat.redCards}CV`} aria-label={`${stat.redCards} cartões vermelhos`} />
                          )}
                        </Box>
                      </ListItem>
                    </Box>
                  ))}
                </List>
              )}
            </Card>
          )}
        </PageContainer>
      )}
    </Box>
  );
};

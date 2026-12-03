import { useState, useEffect, useRef } from 'react';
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
import { doc, getDoc, collection, query, where, orderBy, limit, getDocs } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { useToast } from '../../contexts/ToastContext';
import { LoadingState } from '../../components/common/GameCard';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { createLogger } from '../../utils/logger';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { PageContainer } from '../../components/common/PageContainer';
import { useTranslation } from 'react-i18next';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';

const logger = createLogger('LiveStatsScreen');

// Teto generoso de eventos por jogo (não altera o comportamento em jogos reais).
const EVENTS_LIMIT = 500;

interface GameEvent {
  id: string;
  type: 'GOAL' | 'ASSIST' | 'YELLOW_CARD' | 'RED_CARD' | 'SAVE';
  playerId: string;
  playerName: string;
  team: 'A' | 'B';
  minute: number;
  createdAt: Date;
}

interface LiveStats {
  teamAScore: number;
  teamBScore: number;
  topScorerA: { name: string; goals: number } | null;
  topScorerB: { name: string; goals: number } | null;
}

// #2276: interface tipada para o doc games (substitui Record<string, any>).
interface RawGameStats {
  teamAScore?: number;
  team1Score?: number;
  teamBScore?: number;
  team2Score?: number;
  topScorerA?: { name: string; goals: number } | null;
  topScorerB?: { name: string; goals: number } | null;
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
  const [stats, setStats] = useState<LiveStats | null>(null);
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
    // Sem gameId não há o que carregar — encerra o loading e sinaliza erro.
    if (!gameId) {
      setError(tRef.current('games.notFound'));
      setLoading(false);
      return;
    }
    let cancelled = false; // #2278: evita setState após unmount

    const fetchData = async () => {
      try {
        const gameDoc = await getDoc(doc(db, 'games', gameId));
        if (gameDoc.exists() && !cancelled) {
          const data = snakeToCamel<RawGameStats>(gameDoc.data());
          setStats({
            teamAScore: data.teamAScore || data.team1Score || 0,
            teamBScore: data.teamBScore || data.team2Score || 0,
            topScorerA: data.topScorerA || null,
            topScorerB: data.topScorerB || null,
          });
        }

        const eventsRef = collection(db, 'game_events');
        const q = query(
          eventsRef,
          where('game_id', '==', gameId),
          orderBy('minute', 'asc'),
          limit(EVENTS_LIMIT),
        );
        const eventsSnap = await getDocs(q);
        const eventsData = eventsSnap.docs.map((d) => {
          const raw = d.data();
          const data = snakeToCamel(raw);
          return {
            id: d.id,
            ...data,
            createdAt: (raw.created_at || raw.createdAt)?.toDate?.() || new Date(),
          };
        }) as GameEvent[];
        if (!cancelled) setEvents(eventsData);
      } catch (error) {
        logger.error('Error fetching stats:', error);
        if (!cancelled) {
          setError(tRef.current('feedback.statistics.loadLiveError'));
          showErrorRef.current(tRef.current('games.liveStats.loadError'));
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    };

    fetchData();
    return () => {
      cancelled = true;
    };
  }, [gameId, retryCount]);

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
          <IconButton onClick={navigateBack} aria-label={t('a11y.back')}>
            <BackIcon />
          </IconButton>
          <Typography variant="h6" component="h1" noWrap sx={{ ml: 1, minWidth: 0 }}>
            {t('games.liveStats.title')}
          </Typography>
        </Box>
        {!error && !loading && (
        <Tabs value={tabValue} onChange={(_, v) => setTabValue(v)} variant="fullWidth" aria-label={t('a11y.liveStatsCategories')}>
          <Tab label={t('games.liveStats.tabScoreboard')} />
          <Tab label={t('games.liveStats.tabEvents')} />
          <Tab label={t('games.liveStats.tabPlayers')} />
        </Tabs>
        )}
      </Box>

      {error ? (
        <ErrorState message={error} onRetry={handleRetry} />
      ) : loading ? (
        <LoadingState shimmerCount={4} itemType="CARD" />
      ) : (
      <PageContainer maxWidth="dashboard">
        {tabValue === 0 && stats && (
          <>
            <Card sx={{ mb: 2, textAlign: 'center' }}>
              <CardContent>
                <Grid container spacing={2} alignItems="center">
                  <Grid xs={5}>
                    <Typography variant="h2" fontWeight={700} color="primary">
                      {stats.teamAScore}
                    </Typography>
                    <Chip label="Time A" color="primary" />
                  </Grid>
                  <Grid xs={2}>
                    <Typography variant="h5" color="text.secondary">
                      X
                    </Typography>
                  </Grid>
                  <Grid xs={5}>
                    <Typography variant="h2" fontWeight={700} color="secondary">
                      {stats.teamBScore}
                    </Typography>
                    <Chip label="Time B" color="secondary" />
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
                  {stats.topScorerA ? (
                    <>
                      <Typography variant="subtitle1" fontWeight={600} noWrap>
                        {stats.topScorerA.name}
                      </Typography>
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                        <SoccerIcon fontSize="small" color="success" />
                        <Typography>{t('games.liveStats.goals', { count: stats.topScorerA.goals })}</Typography>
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
                  {stats.topScorerB ? (
                    <>
                      <Typography variant="subtitle1" fontWeight={600} noWrap>
                        {stats.topScorerB.name}
                      </Typography>
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                        <SoccerIcon fontSize="small" color="success" />
                        <Typography>{t('games.liveStats.goals', { count: stats.topScorerB.goals })}</Typography>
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
                        {/* #2213: avatar decorativo (ícone do evento) — texto adjacente já descreve. */}
                        <Avatar aria-hidden="true" sx={{ bgcolor: alpha(theme.palette.primary.main, 0.1) }}>
                          {getEventIcon(event.type)}
                        </Avatar>
                      </ListItemAvatar>
                      <ListItemText
                        primary={event.playerName}
                        primaryTypographyProps={{ noWrap: true }}
                        sx={{ minWidth: 0 }}
                        secondary={`${getEventLabel(event.type)} • ${t(event.team === 'A' ? 'games.teamA' : 'games.teamB')}`}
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
          <Box sx={{ textAlign: 'center', py: 4 }}>
            <Typography color="text.secondary">{t('games.liveStats.perPlayerSoon')}</Typography>
          </Box>
        )}
      </PageContainer>
      )}
    </Box>
  );
};

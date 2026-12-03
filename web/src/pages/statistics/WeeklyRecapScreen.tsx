import Grid from '@mui/material/Unstable_Grid2';
import { PageContainer } from '../../components/common/PageContainer';
import { useState, useEffect, useRef } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  Box,
  Typography,
  Card,
  CardContent,
  IconButton,
  Avatar,
  Chip,
  Divider,
  Paper,
  useTheme,
  alpha,
  List,
  ListItem,
  ListItemIcon,
  ListItemText,
} from '@mui/material';
import {
  ArrowBack as BackIcon,
  SportsSoccer as SoccerIcon,
  TrendingUp as TrendingIcon,
  CalendarMonth as CalendarIcon,
  Star as StarIcon,
  LocalFireDepartment as FireIcon,
  Timeline as TimelineIcon,
} from '@mui/icons-material';
import { doc, getDoc, collection, query, where, limit, getDocs } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { LoadingState } from '../../components/common/GameCard';
import { createLogger } from '../../utils/logger';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { useTranslation } from 'react-i18next';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import { useBreadcrumbEntityLabel } from '../../contexts/BreadcrumbEntityContext';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';
import { isInLastWeek, resolveWeeklyGameDate } from './weeklyRecapUtils';

const logger = createLogger('WeeklyRecapScreen');

interface WeeklyStats {
  gamesPlayed: number;
  wins: number;
  goals: number;
  assists: number;
  mvpCount: number;
  xpEarned: number;
  streak: number;
}

interface GameRecord {
  id: string;
  date: Date;
  opponent?: string;
  result: 'WIN' | 'LOSS' | 'DRAW';
  score?: string;
  goals: number;
  assists: number;
  isMvp: boolean;
}

// #2276: interface tipada para o doc games lido (substitui Record<string, any>).
interface RawWeeklyGameDoc {
  team1Players?: string[];
  team2Players?: string[];
  date?: { toDate?: () => Date } | string;
  dateTime?: { toDate?: () => Date };
  time?: string;
  winnerTeam?: 'A' | 'B';
  goals?: Record<string, number>;
  assists?: Record<string, number>;
  mvpId?: string;
}

export const WeeklyRecapScreen: React.FC = () => {
  useHideMobileTopBar();
  const { t } = useTranslation();
  useDocumentTitle(t('weeklyRecap.title'));
  const navigate = useNavigate();
  const goBack = useNavigateBack();
  const theme = useTheme();
  const { userId } = useParams<{ userId: string }>();
  const { user: currentUser } = useAuth();
  const { showError } = useToast();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;

  const [weeklyStats, setWeeklyStats] = useState<WeeklyStats | null>(null);
  const [recentGames, setRecentGames] = useState<GameRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [retryCount, setRetryCount] = useState(0);

  const handleRetry = () => {
    setError(null);
    setLoading(true);
    setRetryCount((n) => n + 1);
  };

  const targetUserId = userId || currentUser?.id;
  useBreadcrumbEntityLabel(
    'user',
    targetUserId,
    targetUserId === currentUser?.id ? currentUser?.name : null,
  );

  useEffect(() => {
    if (!targetUserId) {
      setLoading(false);
      return;
    }

    let cancelled = false; // #2278: evita setState após unmount
    const fetchData = async () => {
      try {
        const now = new Date();

        const gamesRef = collection(db, 'games');
        // FIX #4126: LIST de games exige constraint provável pelas rules —
        // array-contains em `participants` não é constraint provável. O
        // caminho autoritativo é confirmations (user_id == alvo) e depois
        // leitura unitária dos jogos (get já coberto por dono/membro/público).
        const confQ = query(
          collection(db, 'confirmations'),
          where('user_id', '==', targetUserId),
          where('status', 'in', ['CONFIRMED', 'CHECKED_IN']),
          limit(30),
        );
        // weekly_stats e confirmations são independentes: busca em paralelo.
        const [statsDoc, confSnapshot] = await Promise.all([
          getDoc(doc(db, 'weekly_stats', targetUserId)),
          getDocs(confQ),
        ]);
        if (cancelled) return;
        if (statsDoc.exists()) {
          setWeeklyStats(snakeToCamel(statsDoc.data()) as WeeklyStats);
        } else {
          setWeeklyStats({
            gamesPlayed: 0,
            wins: 0,
            goals: 0,
            assists: 0,
            mvpCount: 0,
            xpEarned: 0,
            streak: 0,
          });
        }

        // Sem orderBy (exigiria índice composto novo): lê os jogos de todas as
        // confirmações retornadas (máx. 30, sem duplicatas) e ordena/recorta
        // por data do jogo, para que os 10 mais recentes não dependam da ordem
        // arbitrária do snapshot.
        const participantGameIds = Array.from(
          new Set(
            confSnapshot.docs
              .map((confDoc) => (confDoc.data() as { game_id?: string }).game_id)
              .filter((id): id is string => Boolean(id)),
          ),
        );
        const gameSnaps = await Promise.all(
          participantGameIds.map((id) => getDoc(doc(gamesRef, id))),
        );
        if (cancelled) return;
        // snakeToCamel uma única vez por documento (fora do comparator do sort).
        const parsedGames = gameSnaps
          .filter((gameSnap) => gameSnap.exists())
          .map((gameSnap) => {
            const data = snakeToCamel<RawWeeklyGameDoc>(gameSnap.data() ?? {});
            return { id: gameSnap.id, data, gameDate: resolveWeeklyGameDate(data) };
          })
          // Resumo da semana: só jogos dos últimos 7 dias.
          .filter((g): g is typeof g & { gameDate: Date } => isInLastWeek(g.gameDate, now))
          .sort((left, right) => right.gameDate.getTime() - left.gameDate.getTime())
          .slice(0, 10);

        const gamesData: GameRecord[] = parsedGames.map(({ id, data, gameDate }) => {
          const userTeam = data.team1Players?.includes(targetUserId) ? 'A' : data.team2Players?.includes(targetUserId) ? 'B' : null;
          return {
            id,
            date: gameDate,
            result: !data.winnerTeam ? 'DRAW' : (data.winnerTeam === userTeam ? 'WIN' : 'LOSS'),
            goals: data.goals?.[targetUserId] || 0,
            assists: data.assists?.[targetUserId] || 0,
            isMvp: data.mvpId === targetUserId,
          };
        });

        if (!cancelled) setRecentGames(gamesData);
      } catch (error) {
        logger.error('Error fetching weekly recap:', error);
        if (!cancelled) {
          setError(t('weeklyRecap.loadError'));
          showErrorRef.current(t('weeklyRecap.loadError'));
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    };

    fetchData();
    return () => {
      cancelled = true;
    };
  }, [targetUserId, retryCount, t]);

  const header = (
    <Box
      sx={{
        position: 'sticky',
        top: 0,
        bgcolor: 'background.default',
        zIndex: 10,
        borderBottom: `1px solid ${theme.palette.divider}`,
      }}
    >
      <Box sx={{ display: 'flex', alignItems: 'center', p: 1 }}>
        <IconButton onClick={goBack} aria-label={t('a11y.back')}>
          <BackIcon />
        </IconButton>
        <Typography component="h1" variant="h6" sx={{ ml: 1 }}>
          {t('weeklyRecap.title')}
        </Typography>
      </Box>
    </Box>
  );

  // Header de voltar sempre visível (a top bar mobile está oculta por
  // useHideMobileTopBar): erro/loading/vazio não podem deixar o usuário preso.
  if (error) {
    return (
      <Box sx={{ pb: 4 }}>
        {header}
        <ErrorState message={error} onRetry={handleRetry} />
      </Box>
    );
  }

  if (loading) {
    return (
      <Box sx={{ pb: 4 }}>
        {header}
        <LoadingState shimmerCount={6} itemType="CARD" />
      </Box>
    );
  }

  if (!weeklyStats) {
    return (
      <Box sx={{ pb: 4 }}>
        {header}
        <EmptyState
          arte="placar_zerado"
          icon={<TimelineIcon />}
          title={t('weeklyRecap.noDataAvailable')}
        />
      </Box>
    );
  }

  return (
    <Box sx={{ pb: 4 }}>
      {header}

      <PageContainer maxWidth="dashboard">
        <Card sx={{ mb: 2, bgcolor: alpha(theme.palette.primary.main, 0.05) }}>
          <CardContent>
            <Typography variant="subtitle2" color="text.secondary" gutterBottom>
              {t('weeklyRecap.last7Days')}
            </Typography>
            <Grid container spacing={2}>
              <Grid xs={12} sm={4}>
                <Box sx={{ textAlign: 'center' }}>
                  <Typography variant="h3" fontWeight={700} color="primary">
                    {weeklyStats.gamesPlayed}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('weeklyRecap.games')}
                  </Typography>
                </Box>
              </Grid>
              <Grid xs={12} sm={4}>
                <Box sx={{ textAlign: 'center' }}>
                  <Typography variant="h3" fontWeight={700} color="success.main">
                    {weeklyStats.wins}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('weeklyRecap.wins')}
                  </Typography>
                </Box>
              </Grid>
              <Grid xs={12} sm={4}>
                <Box sx={{ textAlign: 'center' }}>
                  <Typography variant="h3" fontWeight={700} color="warning.main">
                    +{weeklyStats.xpEarned}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('weeklyRecap.xp')}
                  </Typography>
                </Box>
              </Grid>
            </Grid>
          </CardContent>
        </Card>

        <Card sx={{ mb: 2 }}>
          <CardContent>
            <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 2 }}>
              {t('weeklyRecap.weekStats')}
            </Typography>
            <Grid container spacing={2}>
              <Grid xs={12} sm={6}>
                <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center' }}>
                  <SoccerIcon color="success" sx={{ mb: 0.5 }} />
                  <Typography variant="h5" fontWeight={600}>
                    {weeklyStats.goals}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('weeklyRecap.goals')}
                  </Typography>
                </Paper>
              </Grid>
              <Grid xs={12} sm={6}>
                <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center' }}>
                  <TrendingIcon color="info" sx={{ mb: 0.5 }} />
                  <Typography variant="h5" fontWeight={600}>
                    {weeklyStats.assists}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('weeklyRecap.assists')}
                  </Typography>
                </Paper>
              </Grid>
              <Grid xs={12} sm={6}>
                <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center' }}>
                  <StarIcon color="warning" sx={{ mb: 0.5 }} />
                  <Typography variant="h5" fontWeight={600}>
                    {weeklyStats.mvpCount}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('weeklyRecap.mvps')}
                  </Typography>
                </Paper>
              </Grid>
              <Grid xs={12} sm={6}>
                <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center' }}>
                  <FireIcon color="error" sx={{ mb: 0.5 }} />
                  <Typography variant="h5" fontWeight={600}>
                    {weeklyStats.streak}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('weeklyRecap.streak')}
                  </Typography>
                </Paper>
              </Grid>
            </Grid>
          </CardContent>
        </Card>

        <Card>
          <CardContent>
            <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1.5 }}>
              {t('weeklyRecap.recentGames')}
            </Typography>
            {recentGames.length === 0 ? (
              <EmptyState
                arte="prancheta_vazia"
                icon={<CalendarIcon />}
                title={t('weeklyRecap.noGamesThisWeek')}
                description={t('weeklyRecap.startPlayingPrompt')}
                actionLabel={t('weeklyRecap.goToGames')}
                onAction={() => navigate('/?tab=1')}
                sx={{ py: 3 }}
              />
            ) : (
              <List disablePadding aria-label={t('a11y.recentGames')}>
                {recentGames.map((game, index) => (
                  <Box key={game.id}>
                    {index > 0 && <Divider />}
                    <ListItem sx={{ px: 0 }}>
                      <ListItemIcon sx={{ minWidth: 40 }}>
                        <Avatar
                          sx={{
                            bgcolor:
                              game.result === 'WIN'
                                ? alpha(theme.palette.success.main, 0.1)
                                : game.result === 'LOSS'
                                ? alpha(theme.palette.error.main, 0.1)
                                : alpha(theme.palette.grey[500], 0.1),
                            color:
                              game.result === 'WIN'
                                ? 'success.main'
                                : game.result === 'LOSS'
                                ? 'error.main'
                                : 'grey.500',
                            width: 32,
                            height: 32,
                          }}
                        >
                          {game.result === 'WIN' ? 'V' : game.result === 'LOSS' ? 'D' : 'E'}
                        </Avatar>
                      </ListItemIcon>
                      <ListItemText
                        primary={game.date.toLocaleDateString('pt-BR', { weekday: 'short', day: 'numeric', month: 'short' })}
                        secondary={`${t('weeklyRecap.goalsCount', { count: game.goals })} • ${t('weeklyRecap.assistsCount', { count: game.assists })}`}
                      />
                      {game.isMvp && (
                        <Chip icon={<StarIcon />} label="MVP" size="small" color="warning" />
                      )}
                    </ListItem>
                  </Box>
                ))}
              </List>
            )}
          </CardContent>
        </Card>
      </PageContainer>
    </Box>
  );
};

import { useState, useEffect, useRef } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import {
  Box,
  Typography,
  Card,
  CardContent,
  IconButton,
  Avatar,
  Divider,
  Button,
  useTheme,
  alpha,
  Chip,
  List,
  LinearProgress,
} from '@mui/material';
import Grid from '@mui/material/Unstable_Grid2';
import {
  ArrowBack as BackIcon,
  SportsSoccer as SoccerIcon,
  EmojiEvents as TrophyIcon,
  TrendingUp as TrendingIcon,
  Assessment as ReportIcon,
  Share as ShareIcon,
} from '@mui/icons-material';
import { doc, getDoc, collection, query, where, getDocs } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { LoadingState } from '../../components/common/GameCard';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { PageContainer } from '../../components/common/PageContainer';
import { createLogger } from '../../utils/logger';
import { getLevelForXp, getLevelEntry, getXpProgress } from '../../types/gamification';
import { useTranslation } from 'react-i18next';
import { getExperiencePoints, getXpEarned } from '../../utils/xpAccounting';
import { useReducedMotion } from '../../hooks/useReducedMotion';
import { getUsersByIds } from '../../utils/userBatch';
import { resolveExpectedPayment } from '../../utils/gamePayment';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';

const logger = createLogger('PostGameReportScreen');

interface PostGameStats {
  teamAScore: number;
  teamBScore: number;
  teamAName?: string;
  teamBName?: string;
  winner: 'A' | 'B' | 'DRAW';
  mvpId?: string;
  mvpName?: string;
  bolaMurchaId?: string;
  bolaMurchaName?: string;
  scorers: { userId: string; userName: string; goals: number }[];
  assistants: { userId: string; userName: string; assists: number }[];
  participants: { userId: string; userName: string; team: 'A' | 'B' }[];
}

interface GamificationData {
  xpEarned: number;
  isMvp: boolean;
  isWorstPlayer: boolean;
}

interface LevelData {
  levelBefore: number;
  levelAfter: number;
  xpProgress: number;
  leveledUp: boolean;
  levelName: string;
}

interface FinancialData {
  totalCollected: number;
  totalPending: number;
  paidCount: number;
  unpaidCount: number;
}

// #2276: interfaces tipadas para os docs lidos (substituem Record<string, any>).
interface RawGameReportDoc {
  status?: string;
  mvpId?: string;
  bolaMurchaId?: string;
  teamAScore?: number;
  team1Score?: number;
  teamBScore?: number;
  team2Score?: number;
  team1Name?: string;
  teamAName?: string;
  team2Name?: string;
  teamBName?: string;
  winnerTeam?: PostGameStats['winner'];
  scorers?: PostGameStats['scorers'];
  assistants?: PostGameStats['assistants'];
  participants?: PostGameStats['participants'];
  dailyPrice?: number;
  totalCost?: number;
  maxPlayers?: number;
  priceManualOverride?: boolean;
}
interface RawConfirmationDoc {
  userId?: string;
  xpEarned?: number;
  isMvp?: boolean;
  isWorstPlayer?: boolean;
  status?: string;
  paymentStatus?: string;
  partialPayment?: number;
}
interface RawNamedUserDoc {
  name?: string;
  xp?: number;
  totalXp?: number;
}

export const PostGameReportScreen: React.FC = () => {
  useHideMobileTopBar();
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.postGameReport'));
  const navigateBack = useNavigateBack('/?tab=1');
  const navigate = useNavigate();
  const theme = useTheme();
  const { gameId } = useParams<{ gameId: string }>();
  const { user } = useAuth();
  const { showError, showSuccess } = useToast();
  const reduceMotion = useReducedMotion();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;
  const navigateRef = useRef(navigate);
  navigateRef.current = navigate;

  const [stats, setStats] = useState<PostGameStats | null>(null);
  const [gamification, setGamification] = useState<GamificationData | null>(null);
  const [levelData, setLevelData] = useState<LevelData | null>(null);
  const [financialData, setFinancialData] = useState<FinancialData | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [retryCount, setRetryCount] = useState(0);

  const handleRetry = () => {
    setError(null);
    setLoading(true);
    setRetryCount((n) => n + 1);
  };

  useEffect(() => {
    if (!gameId) return;

    let cancelled = false;

    const fetchReport = async () => {
      try {
        const gameDoc = await getDoc(doc(db, 'games', gameId));
        if (cancelled) return;
        if (!gameDoc.exists()) {
          showErrorRef.current('Jogo não encontrado.');
          navigateRef.current('/?tab=1', { replace: true });
          return;
        }

        const data = snakeToCamel<RawGameReportDoc>(gameDoc.data());

        if (data.status !== 'FINISHED') {
          showErrorRef.current('Relatório só disponível após o jogo ser finalizado.');
          navigateRef.current(`/game/${gameId}`, { replace: true });
          return;
        }

        const awardUsersById = await getUsersByIds(
          [data.mvpId, data.bolaMurchaId].filter(Boolean) as string[]
        );
        if (cancelled) return;

        const mvpName = data.mvpId ? (awardUsersById.get(data.mvpId)?.name as string | undefined) || '' : '';
        const bolaMurchaName = data.bolaMurchaId
          ? (awardUsersById.get(data.bolaMurchaId)?.name as string | undefined) || ''
          : '';

        if (cancelled) return;

        setStats({
          teamAScore: data.teamAScore || data.team1Score || 0,
          teamBScore: data.teamBScore || data.team2Score || 0,
          teamAName: data.team1Name || data.teamAName || undefined,
          teamBName: data.team2Name || data.teamBName || undefined,
          winner: data.winnerTeam || 'DRAW',
          mvpId: data.mvpId,
          mvpName,
          bolaMurchaId: data.bolaMurchaId,
          bolaMurchaName,
          scorers: data.scorers || [],
          assistants: data.assistants || [],
          participants: data.participants || [],
        });

        const uid = user?.id;
        if (uid) {
          const confirmationsRef = collection(db, 'confirmations');
          const confirmationQ = query(confirmationsRef, where('game_id', '==', gameId));
          const confirmationsSnap = await getDocs(confirmationQ);
          if (cancelled) return;
          const confirmationsData = confirmationsSnap.docs.map((d) => snakeToCamel<RawConfirmationDoc>(d.data()));

          const myConfirmation = confirmationsData.find((c) => c.userId === uid);
          if (myConfirmation) {
            setGamification({
              xpEarned: myConfirmation.xpEarned || 0,
              isMvp: myConfirmation.isMvp || false,
              isWorstPlayer: myConfirmation.isWorstPlayer || false,
            });
          }

          const paidConfirmations = confirmationsData.filter(
            (c) => c.paymentStatus === 'PAID' || c.paymentStatus === 'paid'
          );
          const unpaidConfirmations = confirmationsData.filter(
            (c) => c.status === 'CONFIRMED' && c.paymentStatus !== 'PAID' && c.paymentStatus !== 'paid'
          );

          const dailyPrice = resolveExpectedPayment({
            dailyPrice: data.dailyPrice || 0,
            totalCost: data.totalCost || 0,
            maxPlayers: data.maxPlayers || 0,
            priceManualOverride: data.priceManualOverride,
          });
          const partialPaidTotal = confirmationsData
            .filter((c) => (c.paymentStatus === 'PARTIAL' || c.paymentStatus === 'partial') && typeof c.partialPayment === 'number')
            .reduce((sum, c) => sum + (c.partialPayment as number), 0);
          setFinancialData({
            totalCollected: paidConfirmations.length * dailyPrice + partialPaidTotal,
            totalPending: unpaidConfirmations.length * dailyPrice,
            paidCount: paidConfirmations.length,
            unpaidCount: unpaidConfirmations.length,
          });

          const userDoc = await getDoc(doc(db, 'users', uid));
          if (cancelled) return;
          if (userDoc.exists()) {
            const rawUserData = userDoc.data();
            const userData = snakeToCamel<RawNamedUserDoc>(rawUserData);
            const currentXp = getExperiencePoints({ ...rawUserData, ...userData });
            const xpEarned = getXpEarned((myConfirmation ?? {}) as Record<string, unknown>);
            const xpBefore = currentXp - xpEarned;
            const levelBefore = getLevelForXp(xpBefore > 0 ? xpBefore : 0);
            const levelAfter = getLevelForXp(currentXp);
            setLevelData({
              levelBefore,
              levelAfter,
              xpProgress: getXpProgress(currentXp),
              leveledUp: levelAfter > levelBefore,
              levelName: getLevelEntry(levelAfter).name,
            });
          }
        }
      } catch (error) {
        if (!cancelled) {
          logger.error('Error fetching report:', error);
          setError(t('feedback.generic.loadDataError'));
          showErrorRef.current('Erro ao carregar dados. Tente novamente.');
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    };

    fetchReport();
    return () => { cancelled = true; };
  }, [gameId, user?.id, retryCount, t]);

  // #2724: motion de celebração ao subir de nível. Respeita prefers-reduced-motion.
  useEffect(() => {
    if (reduceMotion || !levelData?.leveledUp) return;
    let cancelled = false;
    import('canvas-confetti')
      .then(({ default: confetti }) => {
        if (cancelled) return;
        confetti({
          particleCount: 120,
          spread: 70,
          origin: { y: 0.6 },
          disableForReducedMotion: true,
        });
      })
      .catch(() => {
        // Confetti é opcional; erro ao carregar chunk não afeta o relatório
      });
    return () => {
      cancelled = true;
    };
  }, [reduceMotion, levelData?.leveledUp]);

  const handleShare = async () => {
    if (!stats) return;

    const text = `⚽ Futeba dos Parças - Relatório do Jogo\n\n${stats.teamAName || 'Time A'} ${stats.teamAScore} x ${stats.teamBScore} ${stats.teamBName || 'Time B'}${stats.mvpName ? `\n\nMVP: ${stats.mvpName}` : ''}${gamification?.xpEarned ? `\nXP: +${gamification.xpEarned}` : ''}`;

    try {
      if (navigator.share) {
        await navigator.share({ title: 'Futeba dos Parças', text, url: window.location.href });
      } else {
        await navigator.clipboard.writeText(text);
        showSuccess(t('feedback.share.resultCopied'));
      }
    } catch {
      try {
        await navigator.clipboard.writeText(text);
        showSuccess(t('feedback.share.resultCopied'));
      } catch {
        showError(t('feedback.share.cannotShare'));
      }
    }
  };

  if (error) {
    return <ErrorState message={error} onRetry={handleRetry} />;
  }

  if (loading) {
    return <LoadingState shimmerCount={6} itemType="CARD" />;
  }

  if (!stats) {
    return (
      <EmptyState
        arte="placar_zerado"
        icon={<ReportIcon />}
        title={t('empty.noReportAvailable')}
        description={t('empty.noReportAvailableDesc')}
      />
    );
  }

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
          <Typography variant="h6" sx={{ ml: 1, flex: 1 }}>
            Relatório do Jogo
          </Typography>
          <IconButton onClick={handleShare} aria-label={t('a11y.share')}>
            <ShareIcon />
          </IconButton>
        </Box>
      </Box>

      <PageContainer maxWidth="detail">
        <Card sx={{ mb: 2, textAlign: 'center' }}>
          <CardContent>
            <Typography variant="subtitle2" color="text.secondary" gutterBottom>
              Resultado Final
            </Typography>
            <Grid container spacing={2} alignItems="center">
              <Grid xs={5}>
                <Typography
                  variant="h3"
                  fontWeight={700}
                  color={stats.winner === 'A' ? 'success.main' : 'text.primary'}
                >
                  {stats.teamAScore}
                </Typography>
                <Chip
                  label={stats.teamAName || 'Time A'}
                  size="small"
                  color={stats.winner === 'A' ? 'success' : 'default'}
                />
              </Grid>
              <Grid xs={2}>
                <Typography variant="h5" color="text.secondary">
                  X
                </Typography>
              </Grid>
              <Grid xs={5}>
                <Typography
                  variant="h3"
                  fontWeight={700}
                  color={stats.winner === 'B' ? 'success.main' : 'text.primary'}
                >
                  {stats.teamBScore}
                </Typography>
                <Chip
                  label={stats.teamBName || 'Time B'}
                  size="small"
                  color={stats.winner === 'B' ? 'success' : 'default'}
                />
              </Grid>
            </Grid>
          </CardContent>
        </Card>

        {gamification && gamification.xpEarned > 0 && (
          <Card sx={{ mb: 2, bgcolor: alpha(theme.palette.success.main, 0.06) }}>
            <CardContent sx={{ textAlign: 'center' }}>
              <Box
                sx={{
                  width: 80,
                  height: 80,
                  borderRadius: '50%',
                  bgcolor: alpha(theme.palette.success.main, 0.12),
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  mx: 'auto',
                  mb: 1,
                }}
              >
                <Typography variant="h4" fontWeight={700} color="success.main">
                  +{gamification.xpEarned}
                </Typography>
              </Box>
              <Typography variant="body2" color="text.secondary">
                XP ganho nesta partida
              </Typography>
              {gamification.isMvp && (
                <Chip
                  icon={<TrophyIcon />}
                  label="MVP da Partida"
                  color="warning"
                  size="small"
                  sx={{ mt: 1 }}
                />
              )}
            </CardContent>
          </Card>
        )}

        {levelData?.leveledUp && (
          <Card sx={{ mb: 2, bgcolor: alpha(theme.palette.primary.main, 0.06) }}>
            <CardContent sx={{ textAlign: 'center' }}>
              <Typography variant="h6" color="primary" fontWeight={700} gutterBottom>
                Level Up!
              </Typography>
              <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 1 }}>
                <Chip label={`Nível ${levelData.levelBefore}`} size="small" variant="outlined" />
                <Typography variant="h6" color="primary">
                  →
                </Typography>
                <Chip label={`Nível ${levelData.levelAfter} - ${levelData.levelName}`} size="small" color="primary" />
              </Box>
            </CardContent>
          </Card>
        )}

        {levelData && !levelData.leveledUp && (
          <Card sx={{ mb: 2 }}>
            <CardContent>
              <Typography variant="body2" color="text.secondary" gutterBottom>
                Nível {levelData.levelAfter} · {levelData.levelName}
              </Typography>
              <LinearProgress
                variant="determinate"
                value={levelData.xpProgress * 100}
                sx={{ height: 6, borderRadius: 3 }}
              />
              <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                {Math.round(levelData.xpProgress * 100)}% para o próximo nível
              </Typography>
            </CardContent>
          </Card>
        )}

        {financialData && financialData.paidCount > 0 && (
          <Card sx={{ mb: 2 }}>
            <CardContent>
              <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 1 }}>
                Resumo Financeiro
              </Typography>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 1 }}>
                <Typography variant="body2" color="text.secondary">
                  Pagantes ({financialData.paidCount})
                </Typography>
                <Typography variant="body2" fontWeight={600} color="success.main">
                  R$ {financialData.totalCollected.toFixed(2)}
                </Typography>
              </Box>
              {financialData.unpaidCount > 0 && (
                <Box sx={{ display: 'flex', justifyContent: 'space-between' }}>
                  <Typography variant="body2" color="text.secondary">
                    Pendentes ({financialData.unpaidCount})
                  </Typography>
                  <Typography variant="body2" fontWeight={600} color="warning.main">
                    R$ {financialData.totalPending.toFixed(2)}
                  </Typography>
                </Box>
              )}
            </CardContent>
          </Card>
        )}

        {stats.mvpName && (
          <Card sx={{ mb: 2, bgcolor: alpha(theme.palette.warning.main, 0.05) }}>
            <CardContent>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                <Avatar sx={{ bgcolor: theme.palette.warning.main }}>
                  <TrophyIcon />
                </Avatar>
                <Box>
                  <Typography variant="caption" color="warning.main" fontWeight={600}>
                    MVP
                  </Typography>
                  <Typography variant="h6">{stats.mvpName}</Typography>
                </Box>
              </Box>
            </CardContent>
          </Card>
        )}

        {/* Card do Bola Murcha — exibido apenas quando o nome foi buscado do Firestore */}
        {stats.bolaMurchaName && (
          <Card sx={{ mb: 2, bgcolor: alpha(theme.palette.error.main, 0.05) }}>
            <CardContent>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                <Avatar sx={{ bgcolor: theme.palette.error.main }}>
                  <SoccerIcon />
                </Avatar>
                <Box>
                  <Typography variant="caption" color="error.main" fontWeight={600}>
                    Bola Murcha
                  </Typography>
                  <Typography variant="h6">{stats.bolaMurchaName}</Typography>
                </Box>
              </Box>
            </CardContent>
          </Card>
        )}

        <Card sx={{ mb: 2 }}>
          <CardContent>
            <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 2 }}>
              Artilheiros
            </Typography>
            {stats.scorers.length === 0 ? (
              <Typography variant="body2" color="text.secondary">
                Nenhum gol registrado
              </Typography>
            ) : (
              <List dense disablePadding>
                {stats.scorers.slice(0, 5).map((scorer, index) => (
                  <Box key={scorer.userId}>
                    {index > 0 && <Divider />}
                    <Box sx={{ display: 'flex', alignItems: 'center', py: 1 }}>
                      <Typography variant="body2" sx={{ width: 24 }}>
                        {index + 1}.
                      </Typography>
                      <Typography variant="body2" sx={{ flex: 1 }}>
                        {scorer.userName}
                      </Typography>
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                        <SoccerIcon fontSize="small" color="success" />
                        <Typography variant="body2" fontWeight={600}>
                          {scorer.goals}
                        </Typography>
                      </Box>
                    </Box>
                  </Box>
                ))}
              </List>
            )}
          </CardContent>
        </Card>

        <Card sx={{ mb: 2 }}>
          <CardContent>
            <Typography variant="subtitle1" fontWeight={600} sx={{ mb: 2 }}>
              Garçons (Assistências)
            </Typography>
            {stats.assistants.length === 0 ? (
              <Typography variant="body2" color="text.secondary">
                Nenhuma assistência registrada
              </Typography>
            ) : (
              <List dense disablePadding>
                {stats.assistants.slice(0, 5).map((assistant, index) => (
                  <Box key={assistant.userId}>
                    {index > 0 && <Divider />}
                    <Box sx={{ display: 'flex', alignItems: 'center', py: 1 }}>
                      <Typography variant="body2" sx={{ width: 24 }}>
                        {index + 1}.
                      </Typography>
                      <Typography variant="body2" sx={{ flex: 1 }}>
                        {assistant.userName}
                      </Typography>
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                        <TrendingIcon fontSize="small" color="info" />
                        <Typography variant="body2" fontWeight={600}>
                          {assistant.assists}
                        </Typography>
                      </Box>
                    </Box>
                  </Box>
                ))}
              </List>
            )}
          </CardContent>
        </Card>

        <Button variant="outlined" fullWidth onClick={navigateBack}>
          Voltar
        </Button>
      </PageContainer>
    </Box>
  );
};

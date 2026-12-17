import React, { useState, useEffect, useRef, useCallback, useMemo } from 'react';
import { useTranslation } from 'react-i18next';
import { useParams, useNavigate, useInRouterContext } from 'react-router-dom';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import {
  Alert,
  Box,
  Typography,
  Card,
  IconButton,
  Avatar,
  List,
  ListItem,
  ListItemAvatar,
  ListItemText,
  Chip,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogActions,
  Button,
  TextField,
  CircularProgress,
  MenuItem,
  ToggleButton,
  ToggleButtonGroup,
  useTheme,
  useMediaQuery,
  alpha,
} from '@mui/material';
import {
  ArrowBack as BackIcon,
  Add as AddIcon,
  SaveAlt as SaveIcon,
  SportsSoccer as SoccerIcon,
  TrendingUp as TrendingIcon,
  Person as PersonIcon,
  DeleteOutline as DeleteIcon,
  BarChart as StatsIcon,
} from '@mui/icons-material';
import {
  collection,
  query,
  where,
  orderBy,
  onSnapshot,
  doc,
  getDoc,
  getDocs,
  limit,
  startAfter,
  documentId,
  type DocumentData,
  type QueryDocumentSnapshot,
} from 'firebase/firestore';
import { db } from '../../services/firebase';
import { deleteLiveGameEvent, submitLiveGameEvent } from '../../services/cloudFunctions';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { LoadingState } from '../../components/common/GameCard';
import { EmptyState } from '../../components/common/EmptyState';
import { ScreenFab } from '../../components/layout';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { createLogger } from '../../utils/logger';
import { getFirestoreErrorMessage } from '../../utils/firebaseErrors';
import { PageContainer } from '../../components/common/PageContainer';
import { pageSpacing } from '../../theme/pageTokens';
import type { Team } from '../../types/game';
import { mergeRealtimePageById } from '../../hooks/realtimePageMerge';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';

const logger = createLogger('LiveEventsScreen');
const EVENT_PAGE_SIZE = 50;

function createEventRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now()}_${Math.random().toString(36).slice(2, 14)}`;
}

interface GameEvent {
  id: string;
  type: 'GOAL' | 'OWN_GOAL' | 'YELLOW_CARD' | 'RED_CARD' | 'SAVE';
  playerId: string;
  playerName: string;
  playerPhoto?: string;
  assistedById?: string;
  assistedByName?: string;
  teamId?: string;
  beneficiaryTeamId?: string;
  createdBy?: string;
  minute: number;
  createdAt: Date;
}

interface EventPlayerOption {
  id: string;
  name: string;
  teamId: string;
  teamName: string;
}

// #2276: interface tipada para o doc games (substitui Record<string, any>).
interface RawGameOwner {
  ownerId?: string;
  owner_id?: string;
  coOrganizers?: string[];
  co_organizers?: string[];
  status?: string;
  liveStartedAt?: { toDate?: () => Date };
  live_started_at?: { toDate?: () => Date };
}

function mapGameEvent(eventDoc: QueryDocumentSnapshot<DocumentData>): GameEvent {
  const raw = eventDoc.data();
  const converted = snakeToCamel(raw);
  return {
    id: eventDoc.id,
    type: String(converted.eventType ?? converted.type ?? 'GOAL') as GameEvent['type'],
    playerId: String(converted.playerId ?? raw.player_id ?? ''),
    playerName: String(converted.playerName ?? raw.player_name ?? 'Jogador'),
    assistedById: typeof (converted.assistedById ?? raw.assisted_by_id) === 'string'
      ? String(converted.assistedById ?? raw.assisted_by_id)
      : undefined,
    assistedByName: typeof (converted.assistedByName ?? raw.assisted_by_name) === 'string'
      ? String(converted.assistedByName ?? raw.assisted_by_name)
      : undefined,
    teamId: typeof (converted.teamId ?? raw.team_id) === 'string'
      ? String(converted.teamId ?? raw.team_id)
      : undefined,
    beneficiaryTeamId: typeof (converted.beneficiaryTeamId ?? raw.beneficiary_team_id ?? raw.score_team_id) === 'string'
      ? String(converted.beneficiaryTeamId ?? raw.beneficiary_team_id ?? raw.score_team_id)
      : undefined,
    createdBy: typeof (converted.createdBy ?? raw.created_by) === 'string'
      ? String(converted.createdBy ?? raw.created_by)
      : undefined,
    minute: Number(converted.minute ?? raw.minute ?? 0),
    createdAt: (raw.created_at || raw.createdAt)?.toDate?.() || new Date(),
  };
}

const EventsRouterNavButtons: React.FC<{ gameId?: string }> = ({ gameId }) => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  if (!gameId) return null;
  return (
    <Box role="navigation" aria-label={t('a11y.liveNavigation')} sx={{ display: 'flex', gap: 0.75, mr: 0.5 }}>
      <Button
        size="small"
        variant="outlined"
        startIcon={<SoccerIcon fontSize="small" />}
        onClick={() => navigate(`/game/${gameId}/live`)}
        sx={{ borderRadius: 999, minHeight: 34 }}
      >
        {t('games.live.navLiveScore')}
      </Button>
      <Button
        size="small"
        variant="outlined"
        startIcon={<StatsIcon fontSize="small" />}
        onClick={() => navigate(`/game/${gameId}/stats`)}
        sx={{ borderRadius: 999, minHeight: 34 }}
      >
        {t('games.live.navLiveStats')}
      </Button>
    </Box>
  );
};

const SafeEventsNavButtons: React.FC<{ gameId?: string }> = ({ gameId }) => {
  const inRouter = useInRouterContext();
  const { t } = useTranslation();
  if (!gameId) return null;
  if (inRouter) {
    return <EventsRouterNavButtons gameId={gameId} />;
  }
  return (
    <Box role="navigation" aria-label={t('a11y.liveNavigation')} sx={{ display: 'flex', gap: 0.75, mr: 0.5 }}>
      <Button
        size="small"
        variant="outlined"
        component="a"
        href={`/game/${gameId}/live`}
        startIcon={<SoccerIcon fontSize="small" />}
        sx={{ borderRadius: 999, minHeight: 34 }}
      >
        {t('games.live.navLiveScore')}
      </Button>
      <Button
        size="small"
        variant="outlined"
        component="a"
        href={`/game/${gameId}/stats`}
        startIcon={<StatsIcon fontSize="small" />}
        sx={{ borderRadius: 999, minHeight: 34 }}
      >
        {t('games.live.navLiveStats')}
      </Button>
    </Box>
  );
};

export const LiveEventsScreen: React.FC = () => {
  useHideMobileTopBar();
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.liveEvents'));
  const navigateBack = useNavigateBack('/?tab=1');
  const theme = useTheme();
  const isMobile = useMediaQuery(theme.breakpoints.down('sm')); // #2238: dialog responsivo
  const { gameId } = useParams<{ gameId: string }>();
  const { user } = useAuth();

  const [events, setEvents] = useState<GameEvent[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [hasMore, setHasMore] = useState(false);
  const [eventsError, setEventsError] = useState<string | null>(null);
  const [eventsRetryKey, setEventsRetryKey] = useState(0);
  const [canManage, setCanManage] = useState(false);
  const [isLive, setIsLive] = useState(true);
  const [liveStartedAtMs, setLiveStartedAtMs] = useState<number | null>(null);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [eventType, setEventType] = useState<'GOAL' | 'OWN_GOAL' | 'YELLOW_CARD' | 'RED_CARD' | 'SAVE'>('GOAL');
  const [selectedPlayerId, setSelectedPlayerId] = useState('');
  const [selectedAssistId, setSelectedAssistId] = useState('');
  const [beneficiaryTeamId, setBeneficiaryTeamId] = useState('');
  const [minute, setMinute] = useState('0');
  const [players, setPlayers] = useState<EventPlayerOption[]>([]);
  const [teamsById, setTeamsById] = useState<Record<string, Team>>({});
  const [selectedPlayerTouched, setSelectedPlayerTouched] = useState(false);
  const [minuteTouched, setMinuteTouched] = useState(false); // #2231
  const [submitting, setSubmitting] = useState(false);
  const [eventToDelete, setEventToDelete] = useState<GameEvent | null>(null);
  const [deletingEventId, setDeletingEventId] = useState<string | null>(null);
  const [rosterError, setRosterError] = useState<string | null>(null);
  const [rosterRetryKey, setRosterRetryKey] = useState(0);
  const { showError, showSuccess } = useToast();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;
  const oldestEventDocRef = useRef<QueryDocumentSnapshot<DocumentData> | null>(null);
  const historyLoadedRef = useRef(false);
  const activeEventsGameIdRef = useRef<string | null>(null);
  const pendingEventRequestIdRef = useRef<string | null>(null);
  const openEventDialog = () => {
    pendingEventRequestIdRef.current ??= createEventRequestId();
    if (liveStartedAtMs) {
      const elapsedMin = Math.max(0, Math.min(200, Math.floor((Date.now() - liveStartedAtMs) / 60000)));
      setMinute(String(elapsedMin));
    }
    setDialogOpen(true);
  };
  const closeEventDialog = () => {
    pendingEventRequestIdRef.current = null;
    setDialogOpen(false);
    setSelectedPlayerTouched(false);
    setMinuteTouched(false);
    setSelectedAssistId('');
    setBeneficiaryTeamId('');
  };
  const retryRosterListeners = () => {
    setRosterError(null);
    setRosterRetryKey((current) => current + 1);
  };

  useEffect(() => {
    if (!gameId || !user) return;
    let cancelled = false; // #2278: evita setState após unmount

    // Verificar se o usuário pode gerenciar eventos (dono, co-organizador ou admin).
    // Antes considerava apenas owner_id, escondendo o botão de co-organizadores
    // e admins mesmo com permissão server-side valida.
    const checkManagePermission = async () => {
      try {
        const gameDoc = await getDoc(doc(db, 'games', gameId));
        if (gameDoc.exists() && !cancelled) {
          const rawGame = gameDoc.data();
          const gameData = snakeToCamel<RawGameOwner>(rawGame);
          const ownerId = gameData.ownerId || gameData.owner_id;
          const coOrganizers = gameData.coOrganizers ?? gameData.co_organizers ?? [];
          const isAdminRole = user?.role === 'ADMIN';
          setCanManage(user.id === ownerId || coOrganizers.includes(user.id) || isAdminRole);
          const status = (rawGame.status ?? gameData.status) as string | undefined;
          setIsLive(!status || status === 'LIVE');
          const startedAt = (rawGame.live_started_at ?? gameData.liveStartedAt)?.toDate?.();
          setLiveStartedAtMs(startedAt ? startedAt.getTime() : null);
        }
      } catch (err) {
        logger.error('Erro ao verificar permissão de gerenciamento:', err);
        if (!cancelled) showErrorRef.current('Erro ao verificar permissões. Tente novamente.');
      }
    };

    checkManagePermission();
    return () => {
      cancelled = true;
    };
  }, [gameId, user]);

  useEffect(() => {
    if (!gameId) {
      setEvents([]);
      setEventsError(t('games.notFound'));
      setLoading(false);
      return undefined;
    }

    let cancelled = false;
    if (activeEventsGameIdRef.current !== gameId) {
      activeEventsGameIdRef.current = gameId;
      setEvents([]);
      setHasMore(false);
      oldestEventDocRef.current = null;
      historyLoadedRef.current = false;
    }
    setLoading(true);
    setEventsError(null);

    const eventsRef = collection(db, 'game_events');
    const q = query(
      eventsRef,
      where('game_id', '==', gameId),
      orderBy('created_at', 'desc'),
      orderBy(documentId(), 'desc'),
      limit(EVENT_PAGE_SIZE),
    );

    const unsubscribe = onSnapshot(
      q,
      (snapshot) => {
        if (cancelled) return;
        const snapshotIds = snapshot.docs.map((eventDoc) => eventDoc.id);
        const liveEvents = snapshot.docs.map(mapGameEvent);
        setEvents((current) => mergeRealtimePageById(current, liveEvents, snapshotIds, 'prepend'));

        if (!historyLoadedRef.current) {
          setHasMore(snapshot.size === EVENT_PAGE_SIZE);
          oldestEventDocRef.current = snapshot.docs[snapshot.docs.length - 1] ?? null;
        }

        // A removed change in a limited query can mean either a real deletion or
        // a document shifted past the live window. Confirm existence so loaded
        // history is not accidentally truncated when a new event arrives.
        const removedDocs = snapshot.docChanges().filter((change) => change.type === 'removed');
        if (removedDocs.length > 0) {
          void Promise.all(removedDocs.map(async (change) => ({
            id: change.doc.id,
            exists: (await getDoc(change.doc.ref)).exists(),
          }))).then((removedStates) => {
            if (cancelled) return;
            const deletedIds = new Set(
              removedStates.filter((removed) => !removed.exists).map((removed) => removed.id),
            );
            if (deletedIds.size > 0) {
              setEvents((current) => current.filter((event) => !deletedIds.has(event.id)));
            }
          }).catch((error) => {
            logger.error('Error resolving removed live game events:', error);
          });
        }

        setEventsError(null);
        setLoading(false);
      },
      (err) => {
        if (cancelled) return;
        logger.error('Error in live game events listener:', err);
        const message = getFirestoreErrorMessage(
          err,
          t('games.live.loadEventsError', { defaultValue: 'Erro ao carregar eventos do jogo.' }),
        );
        setEventsError(message);
        showErrorRef.current(message);
        setLoading(false);
      }
    );

    return () => {
      cancelled = true;
      unsubscribe();
    };
  }, [eventsRetryKey, gameId, t]);

  const loadMoreEvents = useCallback(async () => {
    if (!gameId || !oldestEventDocRef.current || loadingMore || !hasMore) return;
    const cursor = oldestEventDocRef.current;
    setLoadingMore(true);
    try {
      const olderQuery = query(
        collection(db, 'game_events'),
        where('game_id', '==', gameId),
        orderBy('created_at', 'desc'),
        orderBy(documentId(), 'desc'),
        startAfter(cursor),
        limit(EVENT_PAGE_SIZE),
      );
      const snapshot = await getDocs(olderQuery);
      const olderEvents = snapshot.docs.map(mapGameEvent);
      const olderIds = snapshot.docs.map((eventDoc) => eventDoc.id);
      oldestEventDocRef.current = snapshot.docs[snapshot.docs.length - 1] ?? cursor;
      historyLoadedRef.current = true;
      setHasMore(snapshot.size === EVENT_PAGE_SIZE);
      setEvents((current) => mergeRealtimePageById(current, olderEvents, olderIds, 'append'));
    } catch (error) {
      logger.error('Error loading older live game events:', error);
      showErrorRef.current(getFirestoreErrorMessage(error, 'Erro ao carregar eventos anteriores.'));
    } finally {
      setLoadingMore(false);
    }
  }, [gameId, hasMore, loadingMore]);

  const retryEventsListener = useCallback(() => {
    setEventsError(null);
    setEventsRetryKey((current) => current + 1);
  }, []);

  useEffect(() => {
    if (!gameId) return;
    let currentTeamsById: Record<string, Team> = {};
    let currentConfirmationDocs: Array<{ data: () => Record<string, unknown> }> = [];
    setRosterError(null);

    const teamsQuery = query(collection(db, 'teams'), where('game_id', '==', gameId));
    const confirmationsQuery = query(
      collection(db, 'confirmations'),
      where('game_id', '==', gameId),
    );

    const syncPlayers = () => {
      const confirmedPlayers = currentConfirmationDocs
        .filter((confirmationDoc) => confirmationDoc.data().status === 'CONFIRMED')
        .map((confirmationDoc) => {
          const raw = confirmationDoc.data();
          const playerId = String(raw.user_id ?? '');
          const explicitTeamId = typeof raw.team_id === 'string' ? raw.team_id : undefined;
          const inferredTeamId = explicitTeamId ?? Object.values(currentTeamsById).find((team) => team.playerIds.includes(playerId))?.id;
          if (!playerId || !inferredTeamId) return null;
          return {
            id: playerId,
            name: String(raw.user_name ?? 'Jogador'),
            teamId: inferredTeamId,
            teamName: currentTeamsById[inferredTeamId]?.name ?? 'Time',
          } satisfies EventPlayerOption;
        })
        .filter((player): player is EventPlayerOption => player !== null);

      setPlayers(confirmedPlayers);
    };

    const unsubscribeTeams = onSnapshot(
      teamsQuery,
      (snapshot) => {
        const mappedTeams = snapshot.docs.reduce<Record<string, Team>>((acc, teamDoc) => {
          const raw = teamDoc.data();
          const converted = snakeToCamel(raw);
          acc[teamDoc.id] = {
            id: teamDoc.id,
            gameId: String(raw.game_id ?? converted.gameId ?? gameId),
            name: String(raw.name ?? converted.name ?? 'Time'),
            color: String(raw.color ?? converted.color ?? ''),
            playerIds: Array.isArray(raw.player_ids) ? raw.player_ids as string[] : Array.isArray(converted.playerIds) ? converted.playerIds as string[] : [],
            score: Number(raw.score ?? converted.score ?? 0),
          };
          return acc;
        }, {});
        currentTeamsById = mappedTeams;
        setTeamsById(mappedTeams);
        setRosterError(null);
        syncPlayers();
      },
      (err) => {
        logger.error('Erro ao carregar times do jogo:', err);
        const message = getFirestoreErrorMessage(err, 'Erro ao carregar times do jogo.');
        setRosterError(message);
        showErrorRef.current(message);
      },
    );

    const unsubscribeConfirmations = onSnapshot(
      confirmationsQuery,
      (snapshot) => {
        currentConfirmationDocs = snapshot.docs;
        setRosterError(null);
        syncPlayers();
      },
      (err) => {
        logger.error('Erro ao carregar jogadores confirmados:', err);
        const message = getFirestoreErrorMessage(err, 'Erro ao carregar jogadores confirmados.');
        setRosterError(message);
        showErrorRef.current(message);
      },
    );

    return () => {
      unsubscribeTeams();
      unsubscribeConfirmations();
    };
  }, [gameId, rosterRetryKey]);

  const opposingTeamsForSelectedPlayer = useMemo(() => {
    const selected = players.find((p) => p.id === selectedPlayerId);
    const allTeams = Object.values(teamsById);
    if (!selected?.teamId) return allTeams;
    return allTeams.filter((team) => team.id !== selected.teamId);
  }, [players, selectedPlayerId, teamsById]);

  useEffect(() => {
    if (eventType !== 'OWN_GOAL') return;
    if (opposingTeamsForSelectedPlayer.length === 1) {
      setBeneficiaryTeamId(opposingTeamsForSelectedPlayer[0].id);
    } else if (
      beneficiaryTeamId &&
      !opposingTeamsForSelectedPlayer.some((team) => team.id === beneficiaryTeamId)
    ) {
      setBeneficiaryTeamId('');
    }
  }, [eventType, opposingTeamsForSelectedPlayer, beneficiaryTeamId]);

  const handleAddEvent = async () => {
    if (!gameId || !user || !selectedPlayerId || !eventType) return;
    setSubmitting(true);
    try {
      const selectedPlayer = players.find((player) => player.id === selectedPlayerId);
      if (!selectedPlayer) {
        showError('Selecione um jogador confirmado para registrar o evento.');
        return;
      }

      const assistant = eventType === 'GOAL' && selectedAssistId
        ? players.find((p) => p.id === selectedAssistId && p.teamId === selectedPlayer.teamId && p.id !== selectedPlayer.id)
        : undefined;

      let resolvedBeneficiaryId: string | undefined;
      if (eventType === 'OWN_GOAL') {
        if (beneficiaryTeamId && opposingTeamsForSelectedPlayer.some((tItem) => tItem.id === beneficiaryTeamId)) {
          resolvedBeneficiaryId = beneficiaryTeamId;
        } else if (opposingTeamsForSelectedPlayer.length === 1) {
          resolvedBeneficiaryId = opposingTeamsForSelectedPlayer[0].id;
        } else if (opposingTeamsForSelectedPlayer.length > 1) {
          showError(t('games.live.selectBeneficiaryRequired'));
          return;
        }
      }

      const requestId = pendingEventRequestIdRef.current ?? createEventRequestId();
      pendingEventRequestIdRef.current = requestId;
      await submitLiveGameEvent({
        gameId,
        requestId,
        eventType,
        playerId: selectedPlayer.id,
        playerName: selectedPlayer.name,
        teamId: selectedPlayer.teamId,
        ...(eventType === 'OWN_GOAL' && resolvedBeneficiaryId
          ? { beneficiaryTeamId: resolvedBeneficiaryId }
          : {}),
        minute: parseInt(minute, 10) || 0,
        ...(assistant ? { assistedById: assistant.id, assistedByName: assistant.name } : {}),
      });
      closeEventDialog();
      setSelectedPlayerId('');
      setSelectedAssistId('');
      setBeneficiaryTeamId('');
      setMinute('0');
    } catch (err: unknown) {
      showError(getFirestoreErrorMessage(err, 'Erro ao adicionar evento'));
    } finally {
      setSubmitting(false);
    }
  };

  const canDeleteEvent = (event: GameEvent) => (
    isLive && (canManage || Boolean(user?.id && event.createdBy === user.id))
  );

  const handleDeleteEvent = async () => {
    if (!gameId || !eventToDelete) return;
    setDeletingEventId(eventToDelete.id);
    try {
      await deleteLiveGameEvent({ gameId, eventId: eventToDelete.id });
      showSuccess?.(t('games.live.eventDeleted', { defaultValue: 'Evento removido com sucesso' }));
      setEventToDelete(null);
    } catch (err: unknown) {
      showError(getFirestoreErrorMessage(err, t('games.live.eventDeleteError', { defaultValue: 'Não foi possível remover o evento.' })));
    } finally {
      setDeletingEventId(null);
    }
  };

  const getEventIcon = (type: string) => {
    switch (type) {
      case 'GOAL':
        return <SoccerIcon color="success" />;
      case 'OWN_GOAL':
        return <SoccerIcon color="error" />;
      case 'ASSIST':
        return <TrendingIcon color="info" />;
      case 'YELLOW_CARD':
        return <Box sx={{ width: 12, height: 16, bgcolor: 'warning.main', borderRadius: 0.5 }} />;
      case 'RED_CARD':
        return <Box sx={{ width: 12, height: 16, bgcolor: 'error.main', borderRadius: 0.5 }} />;
      case 'SAVE':
        return <SaveIcon color="warning" />;
      default:
        return <PersonIcon />;
    }
  };

  const getEventStyle = (type: string) => {
    switch (type) {
      case 'GOAL':
        return {
          bgcolor: alpha(theme.palette.success.main, 0.12),
          borderColor: alpha(theme.palette.success.main, 0.3),
        };
      case 'OWN_GOAL':
        return {
          bgcolor: alpha(theme.palette.error.main, 0.12),
          borderColor: alpha(theme.palette.error.main, 0.3),
        };
      case 'ASSIST':
        return {
          bgcolor: alpha(theme.palette.info.main, 0.12),
          borderColor: alpha(theme.palette.info.main, 0.3),
        };
      case 'YELLOW_CARD':
        return {
          bgcolor: alpha(theme.palette.warning.main, 0.12),
          borderColor: alpha(theme.palette.warning.main, 0.3),
        };
      case 'RED_CARD':
        return {
          bgcolor: alpha(theme.palette.error.main, 0.12),
          borderColor: alpha(theme.palette.error.main, 0.3),
        };
      case 'SAVE':
        return {
          bgcolor: alpha(theme.palette.secondary.main, 0.12),
          borderColor: alpha(theme.palette.secondary.main, 0.3),
        };
      default:
        return {
          bgcolor: 'background.paper',
          borderColor: 'divider',
        };
    }
  };

  const getEventLabel = (type: string) => {
    switch (type) {
      case 'GOAL': return 'Gol';
      case 'OWN_GOAL': return t('games.events.own_goal');
      case 'ASSIST': return 'Assistência';
      case 'YELLOW_CARD': return 'Cartão Amarelo';
      case 'RED_CARD': return 'Cartão Vermelho';
      case 'SAVE': return 'Defesa';
      default: return type;
    }
  };

  return (
    <Box sx={{ pb: 8 }}>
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
          <Typography component="h1" variant="h6" noWrap sx={{ ml: 1, flex: 1, minWidth: 0 }}>
            {t('games.live.gameEvents')}
          </Typography>
          <SafeEventsNavButtons gameId={gameId} />
          {canManage && isLive && (
            <Button
              variant="contained"
              startIcon={<AddIcon />}
              onClick={openEventDialog}
              sx={{ display: { xs: 'none', md: 'inline-flex' } }}
            >
              Adicionar Evento
            </Button>
          )}
        </Box>
      </Box>

      <PageContainer maxWidth="list">
        {eventsError && (
          <Alert
            severity="error"
            sx={{ mb: 2 }}
            action={
              <Button color="inherit" size="small" onClick={retryEventsListener}>
                {t('common.retry')}
              </Button>
            }
          >
            {eventsError}
          </Alert>
        )}
        {rosterError && (
          <Alert
            severity="error"
            sx={{ mb: 2 }}
            action={
              <Button color="inherit" size="small" onClick={retryRosterListeners}>
                {t('common.retry')}
              </Button>
            }
          >
            {rosterError}
          </Alert>
        )}
        {loading ? (
          <LoadingState shimmerCount={6} itemType="LIST" />
        ) : events.length === 0 && !eventsError ? (
          <EmptyState
            arte="prancheta_vazia"
            icon={<SoccerIcon />}
            title={t('empty.noEvent')}
            description={t('empty.noEventDesc')}
          />
        ) : events.length > 0 ? (
          <>
            <List disablePadding aria-label={t('a11y.gameEvents')}>
              {events.map((event) => {
                const eventStyle = getEventStyle(event.type);
                return (
                <Card key={event.id} sx={{ mb: 1, ...eventStyle, borderWidth: 1, borderStyle: 'solid' }}>
                  <ListItem sx={{ py: 1.5 }}>
                    <ListItemAvatar>
                      {/* #2213: avatar decorativo (ícone do evento) — texto adjacente já descreve. */}
                      <Avatar aria-hidden="true" sx={{ bgcolor: alpha(theme.palette.primary.main, 0.1) }}>
                        {getEventIcon(event.type)}
                      </Avatar>
                    </ListItemAvatar>
                    <ListItemText
                      primary={
                        <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, minWidth: 0, flexWrap: 'wrap' }}>
                          <Typography component="span" variant="body2" fontWeight={600} noWrap sx={{ minWidth: 0 }}>
                            {event.playerName}
                          </Typography>
                          <Chip
                            label={getEventLabel(event.type)}
                            size="small"
                            color={
                              event.type === 'GOAL'
                                ? 'success'
                                : event.type === 'RED_CARD' || event.type === 'OWN_GOAL'
                                  ? 'error'
                                  : 'default'
                            }
                          />
                        </Box>
                      }
                      secondary={
                        (event.teamId
                          ? (teamsById[event.teamId]?.name ?? event.teamId)
                          : t('games.live.unknownTeam', { defaultValue: 'Time não identificado' }))
                        + (event.type === 'OWN_GOAL' && event.beneficiaryTeamId && teamsById[event.beneficiaryTeamId]?.name
                          ? ` · ${t('games.live.ownGoalForTeam', { team: teamsById[event.beneficiaryTeamId].name })}`
                          : '')
                        + (event.assistedByName ? ` · ${t('games.events.assist')}: ${event.assistedByName}` : '')
                      }
                      sx={{ minWidth: 0 }}
                    />
                    <Chip label={`${event.minute}'`} variant="outlined" sx={{ flexShrink: 0, ml: 1 }} />
                    {canDeleteEvent(event) && (
                      <IconButton
                        size="small"
                        aria-label={t('games.live.deleteEvent', { defaultValue: 'Remover evento' })}
                        onClick={() => setEventToDelete(event)}
                        disabled={deletingEventId === event.id}
                        sx={{ ml: 0.5, minWidth: 40, minHeight: 40 }}
                      >
                        {deletingEventId === event.id ? <CircularProgress size={18} /> : <DeleteIcon fontSize="small" />}
                      </IconButton>
                    )}
                  </ListItem>
                </Card>
                );
              })}
            </List>
            {hasMore && (
              <Box sx={{ display: 'flex', justifyContent: 'center', mt: 2 }}>
                <Button
                  variant="outlined"
                  onClick={loadMoreEvents}
                  disabled={loadingMore}
                  aria-label={t('common.loadMore', { defaultValue: 'Carregar mais' })}
                >
                  {loadingMore ? (
                    <>
                      <CircularProgress size={18} sx={{ mr: 1 }} />
                      {t('common.loadingMore', { defaultValue: 'Carregando mais...' })}
                    </>
                  ) : t('common.loadMore', { defaultValue: 'Carregar mais' })}
                </Button>
              </Box>
            )}
          </>
        ) : null}
      </PageContainer>

      {/* #2178: ScreenFab padronizado — #2161: acima da bottom nav */}
      {canManage && isLive && (
        <ScreenFab
          icon={<AddIcon />}
          aria-label={t('a11y.addEvent')}
          onClick={openEventDialog}
          sx={{
            display: { xs: 'flex', md: 'none' },
            bottom: { xs: pageSpacing.bottomBarHeight + 16, md: 24 },
            right: { xs: 16, sm: 'max(16px, calc(50% - 300px + 16px))' },
          }}
        />
      )}

      <Dialog open={dialogOpen} onClose={() => { if (!submitting) closeEventDialog(); }} fullWidth fullScreen={isMobile} aria-labelledby="add-event-dialog-title">
        <DialogTitle id="add-event-dialog-title">{t('games.live.addEvent')}</DialogTitle>
        <DialogContent>
          <Box sx={{ py: 2 }}>
            {rosterError && (
              <Alert
                severity="error"
                sx={{ mb: 2 }}
                action={
                  <Button color="inherit" size="small" onClick={retryRosterListeners}>
                    {t('common.retry')}
                  </Button>
                }
              >
                {rosterError}
              </Alert>
            )}
            <ToggleButtonGroup
              value={eventType}
              exclusive
              onChange={(_, v) => {
                if (v) {
                  setEventType(v);
                  setSelectedAssistId('');
                  setBeneficiaryTeamId('');
                }
              }}
              fullWidth
              sx={{ mb: 2, flexWrap: 'wrap' }}
              aria-label={t('a11y.eventType')}
            >
              <ToggleButton value="GOAL">Gol</ToggleButton>
              <ToggleButton value="OWN_GOAL">{t('games.events.own_goal')}</ToggleButton>
              <ToggleButton value="SAVE">Defesa</ToggleButton>
              <ToggleButton value="YELLOW_CARD">Amarelo</ToggleButton>
              <ToggleButton value="RED_CARD">Vermelho</ToggleButton>
            </ToggleButtonGroup>

            <TextField
              select
              fullWidth
              label="Jogador confirmado"
              value={selectedPlayerId}
              disabled={Boolean(rosterError)}
              onChange={(e) => {
                setSelectedPlayerId(e.target.value);
                setSelectedAssistId('');
              }}
              onBlur={() => setSelectedPlayerTouched(true)}
              error={selectedPlayerTouched && !selectedPlayerId}
              helperText={selectedPlayerTouched && !selectedPlayerId ? t('validation.selectRequired') : ' '}
              sx={{ mb: 2 }}
            >
              {players.map((player) => (
                <MenuItem key={player.id} value={player.id}>
                  {player.name} - {player.teamName}
                </MenuItem>
              ))}
            </TextField>

            {eventType === 'GOAL' && selectedPlayerId && (
              <TextField
                select
                fullWidth
                label={t('games.live.assistOptional', { defaultValue: 'Assistência (opcional)' })}
                value={selectedAssistId}
                onChange={(e) => setSelectedAssistId(e.target.value)}
                sx={{ mb: 2 }}
              >
                <MenuItem value="">
                  {t('games.live.noAssist', { defaultValue: 'Sem assistência' })}
                </MenuItem>
                {players
                  .filter((candidate) => {
                    const scorer = players.find((p) => p.id === selectedPlayerId);
                    return candidate.id !== selectedPlayerId && Boolean(scorer?.teamId) && candidate.teamId === scorer?.teamId;
                  })
                  .map((candidate) => (
                    <MenuItem key={candidate.id} value={candidate.id}>
                      {candidate.name}
                    </MenuItem>
                  ))}
              </TextField>
            )}

            {eventType === 'OWN_GOAL' && opposingTeamsForSelectedPlayer.length > 1 && (
              <TextField
                select
                fullWidth
                label={t('games.live.ownGoalBeneficiaryLabel')}
                value={beneficiaryTeamId}
                onChange={(e) => setBeneficiaryTeamId(e.target.value)}
                sx={{ mb: 2 }}
              >
                {opposingTeamsForSelectedPlayer.map((teamItem) => (
                  <MenuItem key={teamItem.id} value={teamItem.id}>
                    {teamItem.name}
                  </MenuItem>
                ))}
              </TextField>
            )}

            <TextField
              fullWidth
              label="Minuto"
              type="number"
              value={minute}
              onChange={(e) => setMinute(e.target.value)}
              onBlur={() => setMinuteTouched(true)}
              error={minuteTouched && (minute === '' || Number(minute) < 0)}
              helperText={minuteTouched && (minute === '' || Number(minute) < 0) ? t('validation.positiveNumber') : ' '}
              inputProps={{ min: 0, max: 200 }}
            />
          </Box>
        </DialogContent>
        <DialogActions>
          <Button onClick={closeEventDialog} disabled={submitting}>{t('common.cancel')}</Button>
          <Button
            variant="contained"
            onClick={handleAddEvent}
            disabled={submitting || !selectedPlayerId || !eventType || Boolean(rosterError)}
            startIcon={submitting ? <CircularProgress size={16} /> : undefined}
          >
            {submitting ? t('common.loading') : t('games.live.add')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog
        open={Boolean(eventToDelete)}
        onClose={() => !deletingEventId && setEventToDelete(null)}
        fullWidth
        maxWidth="xs"
        aria-labelledby="delete-live-event-title"
      >
        <DialogTitle id="delete-live-event-title">
          {t('games.live.deleteEvent', { defaultValue: 'Remover evento' })}
        </DialogTitle>
        <DialogContent>
          <Typography>
            {t('games.live.deleteEventConfirm', { defaultValue: 'Remover este evento do jogo?' })}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setEventToDelete(null)} disabled={Boolean(deletingEventId)}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            color="error"
            onClick={() => void handleDeleteEvent()}
            disabled={Boolean(deletingEventId)}
            startIcon={deletingEventId ? <CircularProgress size={16} color="inherit" /> : <DeleteIcon />}
          >
            {t('common.delete')}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
};

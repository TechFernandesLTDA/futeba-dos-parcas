import React, { useState, useEffect, useRef, useCallback, useMemo } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import {
  Box,
  Typography,
  Card,
  CardContent,
  Button,
  IconButton,
  Chip,
  List,
  ListItem,
  ListItemAvatar,
  ListItemText,
  Avatar,
  Divider,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogActions,
  TextField,
  Alert,
  CircularProgress,
  useTheme,
  useMediaQuery,
  alpha,
  MenuItem,
} from '@mui/material';
import {
  PlayArrow as PlayIcon,
  Stop as StopIcon,
  SportsSoccer as SoccerIcon,
  Add as AddIcon,
  Timer as TimerIcon,
  Square as YellowCardIcon,
  Block as RedCardIcon,
  SaveAlt as SaveIcon,
  VolumeUp as SoundOnIcon,
  VolumeOff as SoundOffIcon,
  History as HistoryIcon,
  ArrowBack as BackIcon,
  DeleteOutline as DeleteIcon,
  VerifiedUser as VerifiedIcon,
} from '@mui/icons-material';
import { ScreenHeader } from '../../components/common/ScreenHeader';
import { PageContainer } from '../../components/common/PageContainer';
import { doc, collection, query, where, limit, onSnapshot } from 'firebase/firestore';
import { db } from '../../services/firebase';
import {
  deleteLiveGameEvent,
  finishGameLifecycle,
  startGameLifecycle,
  submitLiveGameEvent,
} from '../../services/cloudFunctions';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { getFirestoreErrorMessage, resolveFunctionsErrorMessage } from '../../utils/firebaseErrors';
import { Game, GameEvent, GameEventType, Team } from '../../types/game';
import { snakeToCamel } from '../../utils/firestoreHelpers';
// #3942: placar ao vivo para 2-4 times (mapa canônico scores + fallback legado).
import { buildTeamScores, readScoresMap, type TeamScore } from '../../utils/liveScores';
import { LiveScoreboard } from './LiveScoreboard';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { createLogger } from '../../utils/logger';
import { EmptyState } from '../../components/common/EmptyState';
import { LoadingState } from '../../components/common/GameCard';
import { FixedBottomBar } from '../../components/layout';

const logger = createLogger('LiveGameScreen');

interface LiveScore {
  id: string;
  // #3942: campos legados team1/team2 (dual-write do backend).
  team1Id: string;
  team1Score: number;
  team2Id: string;
  team2Score: number;
  // #3942: mapa canônico teamId → placar (2-4 times).
  scoresMap: Map<string, number>;
  startedAt: Date;
}

interface ConfirmedPlayer {
  id: string;
  name: string;
  photo?: string;
  teamId?: string;
}

function canManageGame(game: Game | null, uid?: string, isAdmin = false): boolean {
  if (!game || !uid) return false;
  if (isAdmin) return true;
  if (game.ownerId === uid) return true;
  if (game.coOrganizers?.includes(uid)) return true;
  return false;
}

function createEventRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now()}_${Math.random().toString(36).slice(2, 14)}`;
}

const STREAM_SOURCE_PROTOCOLS = new Set(['http:', 'https:']);
const YOUTUBE_HOSTS = new Set([
  'youtube.com',
  'www.youtube.com',
  'm.youtube.com',
  'music.youtube.com',
]);
const YOUTUBE_SHORT_HOSTS = new Set(['youtu.be', 'www.youtu.be']);
const TWITCH_HOSTS = new Set(['twitch.tv', 'www.twitch.tv', 'm.twitch.tv']);
const YOUTUBE_PATH_PREFIXES = new Set(['embed', 'live', 'shorts']);
const YOUTUBE_VIDEO_ID = /^[A-Za-z0-9_-]{6,20}$/;
const TWITCH_CHANNEL = /^[A-Za-z0-9_]{3,25}$/;

function getYouTubeVideoId(url: URL): string | null {
  const segments = url.pathname.split('/').filter(Boolean);
  let candidate: string | null | undefined;

  if (YOUTUBE_SHORT_HOSTS.has(url.hostname)) {
    candidate = segments[0];
  } else {
    candidate = url.searchParams.get('v');
    if (!candidate && YOUTUBE_PATH_PREFIXES.has(segments[0])) {
      candidate = segments[1];
    }
  }

  return candidate && YOUTUBE_VIDEO_ID.test(candidate) ? candidate : null;
}

// Exportado apenas para os testes de segurança do parser.
// eslint-disable-next-line react-refresh/only-export-components
export function getStreamEmbedUrl(
  streamUrl: string,
  parentHostname = window.location.hostname,
): string | null {
  try {
    const url = new URL(streamUrl);
    if (
      !STREAM_SOURCE_PROTOCOLS.has(url.protocol)
      || url.username
      || url.password
      || url.port
    ) {
      return null;
    }

    if (YOUTUBE_HOSTS.has(url.hostname) || YOUTUBE_SHORT_HOSTS.has(url.hostname)) {
      const videoId = getYouTubeVideoId(url);
      if (!videoId) return null;

      const embedUrl = new URL(`https://www.youtube.com/embed/${videoId}`);
      embedUrl.searchParams.set('autoplay', '1');
      return embedUrl.toString();
    }

    if (TWITCH_HOSTS.has(url.hostname)) {
      const channel = url.pathname.split('/').filter(Boolean)[0];
      if (!channel || !TWITCH_CHANNEL.test(channel) || !parentHostname.trim()) return null;

      const embedUrl = new URL('https://player.twitch.tv/');
      embedUrl.searchParams.set('channel', channel);
      embedUrl.searchParams.set('parent', parentHostname.trim().toLowerCase());
      return embedUrl.toString();
    }
  } catch {
    return null;
  }
  return null;
}

function getEventTypeLabel(t: ReturnType<typeof useTranslation>['t'], eventType: string): string {
  return t(`games.events.${eventType.toLowerCase()}`, { defaultValue: eventType });
}

// Limites generosos dos listeners (evitam leituras ilimitadas sem alterar o comportamento).
const LIVE_EVENTS_LIMIT = 500;
const LIVE_CONFIRMATIONS_LIMIT = 200;
const LIVE_TEAMS_LIMIT = 50;

function formatClock(seconds: number): string {
  const mins = Math.floor(seconds / 60);
  const secs = seconds % 60;
  return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
}

// Relógio isolado: o setInterval de 1s re-renderiza apenas este chip, não a tela inteira.
const GameTimer: React.FC<{ isRunning: boolean; startedAtMs?: number }> = React.memo(
  function GameTimer({ isRunning, startedAtMs }) {
    const computeElapsed = useCallback(
      () => (isRunning && startedAtMs ? Math.max(0, Math.floor((Date.now() - startedAtMs) / 1000)) : 0),
      [isRunning, startedAtMs],
    );
    const [elapsedTime, setElapsedTime] = useState<number>(computeElapsed);

    useEffect(() => {
      setElapsedTime(computeElapsed());
      if (!isRunning || !startedAtMs) return undefined;
      const timer = setInterval(() => {
        setElapsedTime(computeElapsed());
      }, 1000);
      return () => clearInterval(timer);
    }, [isRunning, startedAtMs, computeElapsed]);

    return (
      <Chip
        icon={<TimerIcon />}
        label={formatClock(elapsedTime)}
        color="error"
        sx={{ fontWeight: 700 }}
      />
    );
  },
);

export const LiveGameScreen: React.FC = () => {
  const { t } = useTranslation();
  const tRef = useRef(t);
  tRef.current = t;
  useDocumentTitle(t('games.liveTitle'));
  const { gameId } = useParams<{ gameId: string }>();
  const navigate = useNavigate();
  const theme = useTheme();
  const isMobile = useMediaQuery(theme.breakpoints.down('sm'));
  const navigateBack = useNavigateBack('/?tab=1');
  const { currentUser, user } = useAuth();
  const { showError } = useToast();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;

  const uid = currentUser?.uid;

  const [game, setGame] = useState<Game | null>(null);
  const [score, setScore] = useState<LiveScore | null>(null);
  const [events, setEvents] = useState<GameEvent[]>([]);
  // #3942: metadados dos times (id → name) da collection teams/{gameId},
  // necessários para rotular times 3 e 4 (não presentes no doc games).
  const [teamsById, setTeamsById] = useState<Record<string, Team>>({});
  const [confirmedPlayers, setConfirmedPlayers] = useState<ConfirmedPlayer[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [isRunning, setIsRunning] = useState(false);
  const [addEventDialog, setAddEventDialog] = useState(false);
  const [selectedEventType, setSelectedEventType] = useState<GameEventType>('GOAL');
  const [selectedPlayer, setSelectedPlayer] = useState('');
  const [selectedAssist, setSelectedAssist] = useState('');
  const [showStream, setShowStream] = useState(true);

  const isAdmin = user?.role === 'ADMIN';
  const canManage = canManageGame(game, uid, isAdmin);
  // Infere teamId a partir da collection teams quando confirmations não tem team_id gravado.
  const resolvedConfirmedPlayers = useMemo<ConfirmedPlayer[]>(() => {
    const teamList = Object.values(teamsById);
    return confirmedPlayers.map((player) => {
      if (player.teamId) return player;
      const inferredTeam = teamList.find((team) => team.playerIds.includes(player.id));
      return inferredTeam ? { ...player, teamId: inferredTeam.id } : player;
    });
  }, [confirmedPlayers, teamsById]);
  const isConfirmedPlayer = Boolean(uid && resolvedConfirmedPlayers.some((player) => player.id === uid));
  const canSubmitEvents = canManage || isConfirmedPlayer;
  const selectableEventPlayers = useMemo(() => {
    // Anti-auto-farm alinhado com live-events.ts: jogador não-gestor não pode
    // creditar gols ou defesas para si próprio.
    if (canManage || !uid || (selectedEventType !== 'GOAL' && selectedEventType !== 'SAVE')) {
      return resolvedConfirmedPlayers;
    }
    return resolvedConfirmedPlayers.filter((player) => player.id !== uid);
  }, [resolvedConfirmedPlayers, canManage, uid, selectedEventType]);

  // #3942: resolve a lista ordenada de placares (2-4 times) combinando o mapa
  // canônico de live_scores, os times da collection teams e os nomes legados do
  // doc games. Quando ainda não há live_scores (pré-início), mostra 0-0 com os
  // nomes legados team1Name/team2Name — preservando o comportamento anterior.
  const teamScores = useMemo<TeamScore[]>(() => {
    const resolved = buildTeamScores({
      scoresMap: score?.scoresMap,
      teams: teamsById,
      seedTeamIds: [score?.team1Id, score?.team2Id],
      fallbackNames: score
        ? {
            ...(score.team1Id
              ? { [score.team1Id]: game?.team1Name || t('games.teamA') }
              : {}),
            ...(score.team2Id
              ? { [score.team2Id]: game?.team2Name || t('games.teamB') }
              : {}),
          }
        : {},
      fallbackLabel: (index) => t('games.live.team', { team: index + 1 }),
    });
    if (resolved.length > 0) return resolved;
    return [
      {
        teamId: '__team1__',
        name: game?.team1Name || t('games.teamA'),
        score: 0,
        paletteKey: 'primary',
        isLeader: false,
        isTied: false,
      },
      {
        teamId: '__team2__',
        name: game?.team2Name || t('games.teamB'),
        score: 0,
        paletteKey: 'secondary',
        isLeader: false,
        isTied: false,
      },
    ];
  }, [score, teamsById, game, t]);

  const [actionLoading, setActionLoading] = useState(false);
  const [finishing, setFinishing] = useState(false);
  const finishingRef = useRef(false);
  const [confirmFinishOpen, setConfirmFinishOpen] = useState(false);
  const [eventToDelete, setEventToDelete] = useState<GameEvent | null>(null);
  const [deletingEventId, setDeletingEventId] = useState<string | null>(null);
  const [listenerRetryKey, setListenerRetryKey] = useState(0);
  const [listenerErrors, setListenerErrors] = useState<Record<string, string>>({});
  const [soundEnabled, setSoundEnabled] = useState(() => {
    try {
      const stored = localStorage.getItem('live_sound_enabled');
      return stored !== 'false';
    } catch (error) {
      logger.warn('Failed to read sound setting from localStorage:', error);
      return true;
    }
  });
  const audioCtxRef = useRef<AudioContext | null>(null);
  const eventRequestIdRef = useRef<string | null>(null);
  const seenEventIdsRef = useRef<Set<string>>(new Set());
  const hydratedEventsGameIdRef = useRef<string | null>(null);

  const setListenerError = useCallback((stream: string, message?: string) => {
    setListenerErrors((current) => {
      if (!message) {
        if (!(stream in current)) return current;
        const next = { ...current };
        delete next[stream];
        return next;
      }
      return { ...current, [stream]: message };
    });
  }, []);

  useEffect(() => {
    // #2229: sem gameId não há o que carregar — encerra o loading e sinaliza
    // erro em vez de deixar o spinner girando indefinidamente.
    if (!gameId) {
      setError(tRef.current('games.notFound'));
      setLoading(false);
      return;
    }

    const gameRef = doc(db, 'games', gameId);

    const unsubscribeGame = onSnapshot(
      gameRef,
      (docSnap) => {
        if (docSnap.exists()) {
          const raw = docSnap.data();
          const data = snakeToCamel(raw);
          const parsedGame = { id: docSnap.id, ...data } as Game;
          setGame(parsedGame);
          setIsRunning(raw.status === 'LIVE');
          setError(null);
        } else {
          setGame(null);
          setError(tRef.current('games.notFound'));
        }
        setLoading(false);
      },
      (err) => {
        logger.error('Error fetching game:', err);
        setError(getFirestoreErrorMessage(err));
        setLoading(false);
      }
    );

    const scoreRef = doc(db, 'live_scores', gameId);
    const unsubscribeScore = onSnapshot(scoreRef, (docSnap) => {
      if (docSnap.exists()) {
        const raw = docSnap.data();
        // #3942: lê o mapa canônico scores (2-4 times) com fallback legado
        // team1_id/team2_id. readScoresMap é o espelho web do backend.
        setScore({
          id: docSnap.id,
          team1Id: typeof raw.team1_id === 'string' ? raw.team1_id : '',
          team1Score: Number(raw.team1_score ?? 0),
          team2Id: typeof raw.team2_id === 'string' ? raw.team2_id : '',
          team2Score: Number(raw.team2_score ?? 0),
          scoresMap: readScoresMap(raw as Record<string, unknown>),
          startedAt: (raw.started_at as { toDate?: () => Date })?.toDate?.() || new Date(),
        });
      } else {
        setScore(null);
      }
      setListenerError('score');
    }, (err) => {
      logger.error('Error in score listener:', err);
      const message = tRef.current('games.live.errorLoadScore');
      setListenerError('score', message);
      showErrorRef.current(message);
    });

    const eventsQuery = query(
      collection(db, 'game_events'),
      where('game_id', '==', gameId),
      limit(LIVE_EVENTS_LIMIT),
    );
    const unsubscribeEvents = onSnapshot(eventsQuery, (snapshot) => {
      const eventsData = snapshot.docs.map((d) => {
        const raw = d.data();
        const data = snakeToCamel(raw);
        return {
          id: d.id,
          ...data,
          createdAt: (raw.created_at || raw.createdAt)?.toDate?.(),
        };
      }) as GameEvent[];
      setEvents([...eventsData].sort((a, b) => {
        const minuteDiff = (b.minute ?? 0) - (a.minute ?? 0);
        if (minuteDiff !== 0) return minuteDiff;
        const createdAtDiff = (b.createdAt?.getTime?.() ?? 0) - (a.createdAt?.getTime?.() ?? 0);
        return createdAtDiff !== 0 ? createdAtDiff : a.id.localeCompare(b.id);
      }));
      setListenerError('events');
    }, (err) => {
      logger.error('Error in events listener:', err);
      const message = tRef.current('games.live.errorLoadEvents');
      setListenerError('events', message);
      showErrorRef.current(message);
    });

    const confirmationsQuery = query(
      collection(db, 'confirmations'),
      where('game_id', '==', gameId),
      limit(LIVE_CONFIRMATIONS_LIMIT),
    );
    const unsubscribeConfirmations = onSnapshot(confirmationsQuery, (snapshot) => {
      const players = snapshot.docs
        .filter((d) => d.data().status === 'CONFIRMED')
        .map((d) => {
          const raw = d.data();
          return {
            id: raw.user_id,
            name: raw.user_name || 'Jogador',
            photo: raw.user_photo || undefined,
            teamId: raw.team_id || undefined,
          };
        });
      setConfirmedPlayers(players);
      setListenerError('confirmations');
    }, (err) => {
      logger.error('Error in confirmations listener:', err);
      const message = tRef.current('games.live.errorLoadPresence');
      setListenerError('confirmations', message);
      showErrorRef.current(message);
    });

    // #3942: times da collection teams/{gameId} — fornece nomes para times 3 e 4
    // (não presentes nos campos team1Name/team2Name do doc games). Listener
    // realtime mantém os rótulos sincronizados conforme a formação muda.
    const teamsQuery = query(
      collection(db, 'teams'),
      where('game_id', '==', gameId),
      limit(LIVE_TEAMS_LIMIT),
    );
    const unsubscribeTeams = onSnapshot(teamsQuery, (snapshot) => {
      const mapped = snapshot.docs.reduce<Record<string, Team>>((acc, teamDoc) => {
        const raw = teamDoc.data();
        const converted = snakeToCamel(raw);
        acc[teamDoc.id] = {
          id: teamDoc.id,
          gameId: String(raw.game_id ?? converted.gameId ?? gameId),
          name: String(raw.name ?? converted.name ?? ''),
          color: String(raw.color ?? converted.color ?? ''),
          playerIds: Array.isArray(raw.player_ids)
            ? (raw.player_ids as string[])
            : Array.isArray(converted.playerIds)
              ? (converted.playerIds as string[])
              : [],
          score: Number(raw.score ?? converted.score ?? 0),
        };
        return acc;
      }, {});
      setTeamsById(mapped);
      setListenerError('teams');
    }, (err) => {
      logger.error('Error in teams listener:', err);
      // Teams ausentes não bloqueiam o placar (fallback para nomes legados),
      // então apenas sinalizamos sem disparar toast para não ser ruidoso.
      setListenerError('teams', tRef.current('games.live.errorLoadTeams', { defaultValue: 'Erro ao carregar times.' }));
    });

    return () => {
      unsubscribeGame();
      unsubscribeScore();
      unsubscribeEvents();
      unsubscribeConfirmations();
      unsubscribeTeams();
    };
  }, [gameId, listenerRetryKey, setListenerError]);

  // Timestamp (number) estável para o <GameTimer> e para o minuto do evento.
  const startedAtMs = score?.startedAt?.getTime();

  const playTone = useCallback((frequency: number, duration: number, type: OscillatorType = 'sine') => {
    if (!soundEnabled) return;
    try {
      if (!audioCtxRef.current) {
        audioCtxRef.current = new AudioContext();
      }
      const ctx = audioCtxRef.current;
      const oscillator = ctx.createOscillator();
      const gain = ctx.createGain();
      oscillator.type = type;
      oscillator.frequency.setValueAtTime(frequency, ctx.currentTime);
      gain.gain.setValueAtTime(0.3, ctx.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.01, ctx.currentTime + duration / 1000);
      oscillator.connect(gain);
      gain.connect(ctx.destination);
      oscillator.start(ctx.currentTime);
      oscillator.stop(ctx.currentTime + duration / 1000);
    } catch {
      /* Web Audio API not available */
    }
  }, [soundEnabled]);

  const triggerFeedback = useCallback((eventType: string) => {
    if (eventType === 'GOAL') {
      if (navigator.vibrate) navigator.vibrate(100);
      playTone(880, 300, 'sine');
    } else if (eventType === 'YELLOW_CARD' || eventType === 'RED_CARD') {
      if (navigator.vibrate) navigator.vibrate([50, 50, 50]);
      playTone(1200, 150, 'square');
    }
  }, [playTone]);

  useEffect(() => {
    const currentIds = new Set(events.map((event) => event.id));
    if (hydratedEventsGameIdRef.current !== gameId) {
      hydratedEventsGameIdRef.current = gameId ?? null;
      seenEventIdsRef.current = currentIds;
      return;
    }

    events
      .filter((event) => !seenEventIdsRef.current.has(event.id))
      .forEach((event) => triggerFeedback(event.eventType));
    seenEventIdsRef.current = currentIds;
  }, [events, gameId, triggerFeedback]);

  const toggleSound = useCallback(() => {
    setSoundEnabled((prev) => {
      const next = !prev;
      try {
        localStorage.setItem('live_sound_enabled', String(next));
      } catch (error) {
        logger.warn('Failed to save sound setting to localStorage:', error);
      }
      return next;
    });
  }, []);

  const openAddEventDialog = (presetType?: GameEventType) => {
    eventRequestIdRef.current = createEventRequestId();
    if (presetType) setSelectedEventType(presetType);
    setSelectedPlayer('');
    setSelectedAssist('');
    setAddEventDialog(true);
  };

  const closeAddEventDialog = () => {
    if (actionLoading) return;
    eventRequestIdRef.current = null;
    setSelectedAssist('');
    setAddEventDialog(false);
  };

  const retryLiveListeners = () => {
    setError(null);
    setListenerErrors({});
    setLoading(true);
    setListenerRetryKey((current) => current + 1);
  };

  const handleAddEvent = async () => {
    if (!selectedPlayer || !gameId) return;
    if (!canSubmitEvents) {
      showError(t('games.live.onlyOrganizerAddEvents'));
      return;
    }

    setActionLoading(true);
    try {
      const player = resolvedConfirmedPlayers.find((p) => p.id === selectedPlayer);
      if (!player?.teamId) {
        showError('Selecione um jogador confirmado com time definido para registrar o evento.');
        return;
      }

      const assistant = selectedEventType === 'GOAL' && selectedAssist
        ? resolvedConfirmedPlayers.find((candidate) => candidate.id === selectedAssist)
        : undefined;
      if (assistant && (assistant.id === player.id || assistant.teamId !== player.teamId)) {
        showError(t('games.live.invalidAssist', { defaultValue: 'A assistência deve ser de outro jogador do mesmo time.' }));
        return;
      }

      await submitLiveGameEvent({
        gameId,
        requestId: eventRequestIdRef.current ?? createEventRequestId(),
        eventType: selectedEventType as 'GOAL' | 'SAVE' | 'YELLOW_CARD' | 'RED_CARD',
        playerId: selectedPlayer,
        playerName: player.name || t('profile.defaultPlayerName'),
        teamId: player.teamId,
        minute: isRunning && startedAtMs
          ? Math.max(0, Math.floor((Date.now() - startedAtMs) / 60000))
          : 0,
        assistedById: assistant?.id ?? null,
        assistedByName: assistant?.name ?? null,
      });
      eventRequestIdRef.current = null;
      setAddEventDialog(false);
      setSelectedPlayer('');
      setSelectedAssist('');
    } catch (err) {
      logger.error('Error adding event:', err);
      showError(getFirestoreErrorMessage(err, t('games.live.errorAddEvent')));
    } finally {
      setActionLoading(false);
    }
  };

  const canDeleteEvent = (event: GameEvent) => (
    isRunning && (canManage || Boolean(uid && isConfirmedPlayer && event.createdBy === uid))
  );
  const isUnderMinimumLiveDuration = Boolean(
    isRunning && startedAtMs && (Date.now() - startedAtMs) < 10 * 60 * 1000,
  );

  const handleDeleteEvent = async () => {
    if (!gameId || !eventToDelete || !canDeleteEvent(eventToDelete)) return;
    setDeletingEventId(eventToDelete.id);
    try {
      await deleteLiveGameEvent({ gameId, eventId: eventToDelete.id });
      setEventToDelete(null);
    } catch (err) {
      logger.error('Error deleting live event:', err);
      showError(getFirestoreErrorMessage(err, t('games.live.errorDeleteEvent', {
        defaultValue: 'Não foi possível remover o evento.',
      })));
    } finally {
      setDeletingEventId(null);
    }
  };

  // #1539: abre diálogo de confirmação antes de finalizar
  const handleFinishGameClick = () => {
    if (!canManage) {
      showError(t('games.live.onlyOrganizerFinish'));
      return;
    }
    setConfirmFinishOpen(true);
  };

  // #1537: finaliza o jogo com loading state via try/finally
  const handleFinishGame = async () => {
    if (!gameId || !game || finishingRef.current) return;
    finishingRef.current = true;
    setConfirmFinishOpen(false);
    setFinishing(true);
    try {
      await finishGameLifecycle({ gameId });
      navigate(`/game/${gameId}/vote`);
    } catch (err) {
      logger.error('Error finishing game:', err);
      showError(resolveFunctionsErrorMessage(err, 'finishGameLifecycle', t('games.live.errorFinish')));
    } finally {
      finishingRef.current = false;
      setFinishing(false);
    }
  };

  // #1529: guard de status — só inicia se o jogo estiver em CONFIRMED
  const handleStartGame = async () => {
    if (!gameId) return;
    if (game?.status !== 'CONFIRMED') {
      showError(t('games.live.mustBeConfirmedToStart'));
      return;
    }
    setActionLoading(true);
    try {
      await startGameLifecycle({ gameId });
    } catch (err: unknown) {
      showError(getFirestoreErrorMessage(err));
    } finally {
      setActionLoading(false);
    }
  };

  if (loading) {
    return (
      <PageContainer maxWidth="detail">
        <LoadingState shimmerCount={3} itemType="CARD" />
      </PageContainer>
    );
  }

  if (error || !game) {
    return (
      <PageContainer maxWidth="detail">
        <Alert severity="error">{error || t('games.notFound')}</Alert>
        <Box sx={{ mt: 2, display: 'flex', gap: 1 }}>
          <Button startIcon={<BackIcon />} onClick={navigateBack}>
            {t('common.back')}
          </Button>
          {error && (
            <Button variant="contained" onClick={retryLiveListeners}>
              {t('common.retry')}
            </Button>
          )}
        </Box>
      </PageContainer>
    );
  }

  return (
    <Box sx={{ pb: 10 }}>
      {/* Cabeçalho padronizado — som e timer passados via prop `actions` */}
      <ScreenHeader
        title={t('games.liveTitle')}
        maxWidth="detail"
        onBack={navigateBack}
        backAriaLabel={t('common.back')}
        actions={
          <>
            <IconButton
              onClick={toggleSound}
              aria-label={soundEnabled ? t('games.live.disableSounds') : t('games.live.enableSounds')}
            >
              {soundEnabled ? <SoundOnIcon /> : <SoundOffIcon />}
            </IconButton>
            <GameTimer isRunning={isRunning} startedAtMs={startedAtMs} />
          </>
        }
      />

      <PageContainer maxWidth="detail">
        {Object.keys(listenerErrors).length > 0 && (
          <Alert
            severity="error"
            sx={{ mb: 2 }}
            action={(
              <Button color="inherit" size="small" onClick={retryLiveListeners}>
                {t('common.retry')}
              </Button>
            )}
          >
            {Object.values(listenerErrors)[0]}
          </Alert>
        )}
        <Card
          sx={{
            mb: 2,
            overflow: 'hidden',
            background: `linear-gradient(135deg, ${alpha(theme.palette.primary.main, 0.16)} 0%, ${alpha(theme.palette.secondary.main, 0.14)} 100%)`,
          }}
        >
          <CardContent>
            <Box sx={{ display: 'flex', justifyContent: 'flex-end', mb: 1 }}>
              <Chip
                size="small"
                icon={<VerifiedIcon />}
                label={t('games.live.verifiedLiveBadge', { defaultValue: 'Placar auditado no servidor' })}
                color="success"
                variant="outlined"
              />
            </Box>
            {/* #3942: placar ao vivo para 2-4 times. LiveScoreboard resolve o
                layout (clássico de 2 ou grid de 3-4) e a acessibilidade
                (role=group + região aria-live). */}
            <LiveScoreboard teamScores={teamScores} isLive={isRunning} />

            {/* Atalhos rápidos de marcação ao vivo (1 toque) */}
            {isRunning && canSubmitEvents && (
              <Box sx={{ display: 'flex', gap: 1, mt: 2, flexWrap: 'wrap' }}>
                <Button
                  size="small"
                  variant="contained"
                  color="success"
                  startIcon={<SoccerIcon />}
                  onClick={() => openAddEventDialog('GOAL')}
                  sx={{ flex: 1, minHeight: 44 }}
                >
                  {t('games.live.quickGoal', { defaultValue: '+ Gol' })}
                </Button>
                <Button
                  size="small"
                  variant="outlined"
                  color="primary"
                  startIcon={<SaveIcon />}
                  onClick={() => openAddEventDialog('SAVE')}
                  sx={{ flex: 1, minHeight: 44 }}
                >
                  {t('games.live.quickSave', { defaultValue: '+ Defesa' })}
                </Button>
              </Box>
            )}

            {/* O placar segue apenas eventos validados no servidor. */}
            {canManage && isRunning && (
              <Alert severity="info" sx={{ mt: 2 }}>
                O placar ao vivo segue apenas eventos validados no servidor. Para ajustar o resultado, registre ou reverta eventos oficiais do jogo.
              </Alert>
            )}
          </CardContent>
        </Card>

        <Card sx={{ mb: 2 }}>
          <CardContent>
            <Typography variant="subtitle1" fontWeight={600} gutterBottom>
              {t('games.live.gameEvents')}
            </Typography>

            {events.length === 0 ? (
              <EmptyState
                arte="placar_zerado"
                icon={<HistoryIcon />}
                title={t('games.live.noEvents')}
                description={t('games.live.noEventsDesc')}
              />
            ) : (
              <List disablePadding aria-label={t('games.live.gameEvents')}>
                {events.map((event, index) => (
                  <React.Fragment key={event.id}>
                    <ListItem
                      secondaryAction={canDeleteEvent(event) ? (
                        <IconButton
                          edge="end"
                          aria-label={t('games.live.deleteEvent', { defaultValue: 'Remover evento' })}
                          onClick={() => setEventToDelete(event)}
                          disabled={deletingEventId === event.id}
                        >
                          {deletingEventId === event.id
                            ? <CircularProgress size={20} />
                            : <DeleteIcon />}
                        </IconButton>
                      ) : undefined}
                    >
                      <ListItemAvatar>
                        <Avatar
                          sx={{
                            bgcolor:
                              event.eventType === 'GOAL'
                                ? 'success.main'
                                : event.eventType === 'YELLOW_CARD'
                                ? 'warning.main'
                                : event.eventType === 'RED_CARD'
                                ? 'error.main'
                                : 'primary.main',
                          }}
                        >
                          {/* Ícones vetoriais por tipo de evento — fix #762 */}
                          {/* Backend só suporta GOAL, SAVE, YELLOW_CARD, RED_CARD
                              (functions/src/games/live-events.ts SUPPORTED_EVENT_TYPES). */}
                          {event.eventType === 'GOAL' && <SoccerIcon aria-label={t('games.events.goal')} />}
                          {/* Alto contraste sobre Avatar warning.main (warning.contrastText) */}
                          {event.eventType === 'YELLOW_CARD' && <YellowCardIcon aria-label={t('games.events.yellow_card')} sx={{ color: 'warning.contrastText' }} />}
                          {event.eventType === 'RED_CARD' && <RedCardIcon aria-label={t('games.events.red_card')} />}
                          {event.eventType === 'SAVE' && <SaveIcon aria-label={t('games.events.save')} />}
                        </Avatar>
                      </ListItemAvatar>
                      <ListItemText
                        primary={event.playerName}
                        secondary={event.assistedByName
                          ? `${getEventTypeLabel(t, event.eventType)} · ${t('games.events.assist')}: ${event.assistedByName} · ${event.minute}'`
                          : `${getEventTypeLabel(t, event.eventType)} · ${event.minute}'`}
                      />
                    </ListItem>
                    {index < events.length - 1 && <Divider />}
                  </React.Fragment>
                ))}
              </List>
            )}
          </CardContent>
        </Card>

        {game.streamUrl && (() => {
          const embedUrl = getStreamEmbedUrl(game.streamUrl);
          return embedUrl ? (
            <Card sx={{ mb: 2 }}>
              <CardContent>
                <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', mb: 1 }}>
                  <Typography variant="subtitle1" fontWeight={600}>
                    {t('games.live.liveStream')}
                  </Typography>
                  <Button size="small" onClick={() => setShowStream(!showStream)} sx={{ minHeight: 44 }}>
                    {showStream ? t('games.live.hide') : t('games.live.show')}
                  </Button>
                </Box>
                {showStream && (
                  <Box sx={{ position: 'relative', width: '100%', paddingTop: '56.25%' }}>
                    <iframe
                      src={embedUrl}
                      title={t('games.live.liveStream')}
                      allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture"
                      allowFullScreen
                      style={{
                        position: 'absolute',
                        top: 0,
                        left: 0,
                        width: '100%',
                        height: '100%',
                        border: 'none',
                        borderRadius: `${theme.shape.borderRadius / 1.5}px`,
                      }}
                    />
                  </Box>
                )}
              </CardContent>
            </Card>
          ) : null;
        })()}
      </PageContainer>

      {/* #2178: FixedBottomBar. #2164: tela full-screen (fora do AppLayout),
          centraliza no viewport — sem offset de sidebar. */}
      {((isRunning && (canSubmitEvents || canManage)) || (game.status === 'CONFIRMED' && canManage)) && (
        <FixedBottomBar inLayout={false}>
          <Box sx={{ width: '100%' }}>
            <Box sx={{ display: 'flex', gap: 1 }}>
              {isRunning ? (
                <>
                  {canSubmitEvents && (
                    <Button variant="outlined" startIcon={<AddIcon />} onClick={() => openAddEventDialog()} fullWidth>
                      {t('games.live.addEvent')}
                    </Button>
                  )}
                  {canManage && (
                    <Button
                      variant="contained"
                      color="error"
                      startIcon={finishing ? <CircularProgress size={20} color="inherit" /> : <StopIcon />}
                      onClick={handleFinishGameClick}
                      disabled={finishing}
                      fullWidth
                    >
                      {finishing ? t('games.live.finishing') : t('games.live.finishGame')}
                    </Button>
                  )}
                </>
              ) : (
                <Button
                  variant="contained"
                  color="success"
                  startIcon={actionLoading ? <CircularProgress size={20} /> : <PlayIcon />}
                  onClick={handleStartGame}
                  disabled={actionLoading}
                  fullWidth
                >
                  {actionLoading ? t('games.live.starting') : t('games.live.startGame')}
                </Button>
              )}
            </Box>
          </Box>
        </FixedBottomBar>
      )}

      {/* #1539: Diálogo de confirmação para finalizar jogo */}
      <Dialog open={confirmFinishOpen} onClose={() => { if (!finishing) setConfirmFinishOpen(false); }} maxWidth="xs" fullWidth aria-labelledby="confirm-finish-dialog-title">
        <DialogTitle id="confirm-finish-dialog-title">{t('games.live.finishGame')}</DialogTitle>
        <DialogContent>
          <Typography>
            {t('games.live.finishConfirm')}
          </Typography>
          {isUnderMinimumLiveDuration && (
            <Alert severity="warning" sx={{ mt: 2 }}>
              {t('games.live.earlyFinishWarning', {
                defaultValue: 'A partida está ao vivo há menos de 10 minutos. Encerrar muito cedo pode reter o XP para auditoria anti-fraude.',
              })}
            </Alert>
          )}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmFinishOpen(false)} disabled={finishing}>{t('common.cancel')}</Button>
          <Button
            variant="contained"
            color="error"
            onClick={handleFinishGame}
            disabled={finishing}
            startIcon={finishing ? <CircularProgress size={16} color="inherit" /> : undefined}
          >
            {t('games.live.finish')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={addEventDialog} onClose={closeAddEventDialog} fullScreen={isMobile} fullWidth maxWidth="sm" aria-labelledby="add-event-dialog-title">
        <DialogTitle id="add-event-dialog-title">{t('games.live.addEvent')}</DialogTitle>
        <DialogContent>
          <Box sx={{ pt: 2, display: 'flex', flexDirection: 'column', gap: 2 }}>
            <TextField
              select
              label={t('games.live.eventType')}
              value={selectedEventType}
              onChange={(e) => {
                setSelectedEventType(e.target.value as GameEventType);
                setSelectedAssist('');
              }}
              fullWidth
            >
              {[
                { value: 'GOAL', label: t('games.events.goal') },
                { value: 'SAVE', label: t('games.events.save') },
                { value: 'YELLOW_CARD', label: t('games.events.yellow_card') },
                { value: 'RED_CARD', label: t('games.events.red_card') },
              ].map((type) => (
                <MenuItem key={type.value} value={type.value}>{type.label}</MenuItem>
              ))}
            </TextField>
            <TextField
              select
              label={t('games.players')}
              value={selectedPlayer}
              onChange={(e) => {
                setSelectedPlayer(e.target.value);
                setSelectedAssist('');
              }}
              fullWidth
              required
              error={!selectedPlayer && actionLoading}
              helperText={!selectedPlayer && actionLoading ? t('validation.selectRequired') : ' '}
            >
              {selectableEventPlayers.map((p) => (
                <MenuItem key={p.id} value={p.id}>
                  {p.teamId && teamsById[p.teamId]?.name ? `${p.name} (${teamsById[p.teamId].name})` : p.name}
                </MenuItem>
              ))}
            </TextField>
            {selectedEventType === 'GOAL' && selectedPlayer && (
              <TextField
                select
                label={t('games.live.assistedBy', { defaultValue: 'Assistência (opcional)' })}
                value={selectedAssist}
                onChange={(event) => setSelectedAssist(event.target.value)}
                fullWidth
                helperText={t('games.live.assistedByHint', {
                  defaultValue: 'Selecione outro jogador do mesmo time.',
                })}
              >
                <MenuItem value="">{t('games.live.noAssist', { defaultValue: 'Sem assistência' })}</MenuItem>
                {resolvedConfirmedPlayers
                  .filter((candidate) => {
                    const scorer = resolvedConfirmedPlayers.find((player) => player.id === selectedPlayer);
                    const isSelfAssistByNonManager = !canManage && Boolean(uid) && candidate.id === uid;
                    return (
                      !isSelfAssistByNonManager
                      && candidate.id !== selectedPlayer
                      && Boolean(scorer?.teamId)
                      && candidate.teamId === scorer?.teamId
                    );
                  })
                  .map((candidate) => (
                    <MenuItem key={candidate.id} value={candidate.id}>{candidate.name}</MenuItem>
                  ))}
              </TextField>
            )}
          </Box>
        </DialogContent>
        <DialogActions>
          <Button onClick={closeAddEventDialog} disabled={actionLoading}>{t('common.cancel')}</Button>
          <Button variant="contained" onClick={handleAddEvent} disabled={actionLoading || !selectedPlayer} startIcon={actionLoading ? <CircularProgress size={16} /> : undefined}>{t('games.live.add')}</Button>
        </DialogActions>
      </Dialog>

      <Dialog
        open={Boolean(eventToDelete)}
        onClose={() => !deletingEventId && setEventToDelete(null)}
        maxWidth="xs"
        fullWidth
        aria-labelledby="delete-live-event-dialog-title"
      >
        <DialogTitle id="delete-live-event-dialog-title">
          {t('games.live.deleteEvent', { defaultValue: 'Remover evento' })}
        </DialogTitle>
        <DialogContent>
          <Typography>
            {t('games.live.deleteEventConfirm', {
              defaultValue: 'Deseja remover este evento? Placar e estatísticas serão recalculados.',
            })}
          </Typography>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setEventToDelete(null)} disabled={Boolean(deletingEventId)}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            color="error"
            onClick={handleDeleteEvent}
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

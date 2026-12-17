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
  Snackbar,
  CircularProgress,
  Stack,
  Tooltip,
  useTheme,
  useMediaQuery,
  alpha,
  MenuItem,
} from '@mui/material';
import {
  PlayArrow as PlayIcon,
  Pause as PauseIcon,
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
  Undo as UndoIcon,
  CloudDone as CloudDoneIcon,
  CloudOff as CloudOffIcon,
  LightMode as WakeLockOnIcon,
  BedtimeOutlined as WakeLockOffIcon,
  Replay as ResetRoundIcon,
  BarChart as StatsIcon,
  FormatListBulleted as EventsListIcon,
  EmojiEvents as TrophyIcon,
} from '@mui/icons-material';
import { ScreenHeader } from '../../components/common/ScreenHeader';
import { PageContainer } from '../../components/common/PageContainer';
import {
  doc,
  collection,
  query,
  where,
  limit,
  onSnapshot,
  updateDoc,
  arrayUnion,
  arrayRemove,
} from 'firebase/firestore';
import { db } from '../../services/firebase';
import {
  controlLiveGameClock,
  deleteLiveGameEvent,
  finishGameLifecycle,
  startGameLifecycle,
  submitLiveGameEvent,
} from '../../services/cloudFunctions';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import {
  resolveFirestoreErrorMessage,
  resolveFunctionsErrorMessage,
} from '../../utils/firebaseErrors';
import {
  Game,
  GameEvent,
  GameEventType,
  LiveClockAction,
  LiveClockPeriod,
  Team,
} from '../../types/game';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { buildTeamScores, readScoresMap, type TeamScore } from '../../utils/liveScores';
import {
  LIVE_CLOCK_PERIODS,
  buildMonotonicClockAnchor,
  computeElapsedSeconds,
  computeLiveTimelineBadges,
  formatLiveClock,
  type MonotonicClockAnchor,
} from '../../utils/liveGameClock';
import {
  REACTION_EMOJIS,
  getUserReaction,
  type ReactionEmoji,
  type ReactionsMap,
} from '../../constants/reactions';
import { LiveScoreboard } from './LiveScoreboard';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { createLogger } from '../../utils/logger';
import { EmptyState } from '../../components/common/EmptyState';
import { LoadingState } from '../../components/common/GameCard';
import { FixedBottomBar } from '../../components/layout';

const logger = createLogger('LiveGameScreen');

// Subconjunto compacto de reações ao vivo — 100% contido em REACTION_EMOJIS e permitido
// por `isOwnReactionOnlyChange` nas `firestore.rules`.
const LIVE_TIMELINE_REACTION_EMOJIS: readonly ReactionEmoji[] = [
  '🔥',
  '😂',
  '👏',
  '👑',
  '💀',
  '⚽',
] as const;

const STOPPAGE_QUICK_OPTIONS = [1, 2, 3, 5] as const;
const UNDO_BANNER_DURATION_MS = 8_000;

interface LiveScore {
  id: string;
  team1Id: string;
  team1Score: number;
  team2Id: string;
  team2Score: number;
  scoresMap: Map<string, number>;
  startedAt?: Date;
}

interface ConfirmedPlayer {
  id: string;
  name: string;
  photo?: string;
  teamId?: string;
}

interface UndoableLiveEvent {
  eventId: string;
  playerName: string;
  eventType: GameEventType;
}

interface WakeLockSentinelLike {
  released?: boolean;
  release: () => Promise<void>;
  addEventListener?: (type: 'release', listener: () => void) => void;
  removeEventListener?: (type: 'release', listener: () => void) => void;
}

interface NavigatorWithWakeLock {
  wakeLock?: {
    request: (type: 'screen') => Promise<WakeLockSentinelLike>;
  };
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

function getPeriodLabel(t: ReturnType<typeof useTranslation>['t'], period: LiveClockPeriod): string {
  switch (period) {
    case '1ST_HALF':
      return t('games.live.period1stHalf');
    case 'HALFTIME':
      return t('games.live.periodHalftime');
    case '2ND_HALF':
      return t('games.live.period2ndHalf');
    case 'EXTRA':
      return t('games.live.periodExtra');
  }
}

const LIVE_EVENTS_LIMIT = 500;
const LIVE_CONFIRMATIONS_LIMIT = 200;
const LIVE_TEAMS_LIMIT = 50;

// Relógio isolado sem clock drift (baseado em âncora monotônica performance.now()).
const GameTimer: React.FC<{
  anchor: MonotonicClockAnchor | null;
  isLiveGame: boolean;
}> = React.memo(function GameTimer({ anchor, isLiveGame }) {
  const [elapsedTime, setElapsedTime] = useState<number>(() => computeElapsedSeconds(anchor));

  useEffect(() => {
    setElapsedTime(computeElapsedSeconds(anchor));
    if (!isLiveGame || !anchor || anchor.clockStatus !== 'RUNNING') {
      return undefined;
    }
    const timer = setInterval(() => {
      setElapsedTime(computeElapsedSeconds(anchor));
    }, 1000);
    return () => clearInterval(timer);
  }, [anchor, isLiveGame]);

  const stoppageSuffix = anchor && anchor.stoppageMinutes > 0 ? ` +${anchor.stoppageMinutes}'` : '';
  const isPaused = isLiveGame && anchor?.clockStatus === 'PAUSED';

  return (
    <Chip
      icon={isPaused ? <PauseIcon /> : <TimerIcon />}
      label={`${formatLiveClock(elapsedTime)}${stoppageSuffix}`}
      color={isPaused ? 'warning' : 'error'}
      sx={{ fontWeight: 700, fontVariantNumeric: 'tabular-nums' }}
    />
  );
});

const LiveEventReactionRow: React.FC<{
  eventId: string;
  reactions: ReactionsMap | undefined;
  currentUserId?: string;
  disabled?: boolean;
}> = React.memo(function LiveEventReactionRow({
  eventId,
  reactions,
  currentUserId,
  disabled = false,
}) {
  const { t } = useTranslation();
  const { showError } = useToast();
  const theme = useTheme();
  const [optimisticReactions, setOptimisticReactions] = useState<ReactionsMap>(reactions ?? {});
  const [pending, setPending] = useState(false);

  useEffect(() => {
    setOptimisticReactions(reactions ?? {});
  }, [reactions]);

  const selectedEmoji = getUserReaction(optimisticReactions, currentUserId);

  const handleToggle = async (emoji: ReactionEmoji) => {
    if (!currentUserId || pending || disabled) return;
    const previous = optimisticReactions;
    const next: ReactionsMap = {};
    const updates: Record<string, unknown> = {};

    for (const candidate of REACTION_EMOJIS) {
      next[candidate] = (previous[candidate] ?? []).filter((id) => id !== currentUserId);
      if (selectedEmoji === emoji || candidate !== emoji) {
        updates[`reactions.${candidate}`] = arrayRemove(currentUserId);
      }
    }
    if (selectedEmoji !== emoji) {
      next[emoji] = [...(next[emoji] ?? []), currentUserId];
      updates[`reactions.${emoji}`] = arrayUnion(currentUserId);
    }

    setPending(true);
    setOptimisticReactions(next);
    try {
      await updateDoc(doc(db, 'game_events', eventId), updates);
    } catch (err) {
      setOptimisticReactions(previous);
      logger.error('Erro ao reagir ao evento ao vivo:', err);
      showError(t('reactions.updateError'));
    } finally {
      setPending(false);
    }
  };

  return (
    <Box
      role="group"
      aria-label={t('a11y.liveEventReactions')}
      sx={{ display: 'flex', alignItems: 'center', gap: 0.5, flexWrap: 'wrap', mt: 0.75 }}
    >
      {LIVE_TIMELINE_REACTION_EMOJIS.map((emoji) => {
        const count = optimisticReactions[emoji]?.length ?? 0;
        const isSelected = selectedEmoji === emoji;
        return (
          <Chip
            key={emoji}
            size="small"
            clickable
            disabled={disabled || pending || !currentUserId}
            onClick={() => void handleToggle(emoji)}
            aria-label={
              count > 0
                ? t('reactions.toggleEmoji', { emoji, count })
                : t('reactions.reactWithEmoji', { emoji })
            }
            color={isSelected ? 'primary' : 'default'}
            variant={isSelected ? 'filled' : 'outlined'}
            label={count > 0 ? `${emoji} ${count}` : emoji}
            sx={{
              height: 26,
              fontSize: '0.78rem',
              bgcolor: isSelected ? undefined : alpha(theme.palette.action.hover, 0.35),
            }}
          />
        );
      })}
    </Box>
  );
});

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
  const { showError, showSuccess } = useToast();
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;

  const uid = currentUser?.uid;

  const [game, setGame] = useState<Game | null>(null);
  const [score, setScore] = useState<LiveScore | null>(null);
  const [clockAnchor, setClockAnchor] = useState<MonotonicClockAnchor | null>(null);
  const clockAnchorRef = useRef<MonotonicClockAnchor | null>(null);
  clockAnchorRef.current = clockAnchor;
  const serverOffsetMsRef = useRef<number>(0);

  const [events, setEvents] = useState<GameEvent[]>([]);
  const [optimisticEvents, setOptimisticEvents] = useState<GameEvent[]>([]);
  const [teamsById, setTeamsById] = useState<Record<string, Team>>({});
  const [confirmedPlayers, setConfirmedPlayers] = useState<ConfirmedPlayer[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [isRunning, setIsRunning] = useState(false);
  const isRunningRef = useRef(false);
  isRunningRef.current = isRunning;

  // Quick-Tap + Dialog state
  const [addEventDialog, setAddEventDialog] = useState(false);
  const [selectedEventType, setSelectedEventType] = useState<GameEventType>('GOAL');
  const [quickTeamFilterId, setQuickTeamFilterId] = useState<string>('');
  const [selectedPlayer, setSelectedPlayer] = useState('');
  const [selectedAssist, setSelectedAssist] = useState('');
  const [beneficiaryTeamId, setBeneficiaryTeamId] = useState('');
  const [showStream, setShowStream] = useState(true);

  // Realtime status & WakeLock (Modo Mesário)
  const [isBrowserOnline, setIsBrowserOnline] = useState<boolean>(() =>
    typeof navigator !== 'undefined' ? navigator.onLine !== false : true,
  );
  const [isSnapshotFromCache, setIsSnapshotFromCache] = useState(false);
  const [wakeLockEnabled, setWakeLockEnabled] = useState(false);
  const wakeLockSentinelRef = useRef<WakeLockSentinelLike | null>(null);

  // Undo 8s (1 clique sem modal)
  const [undoBanner, setUndoBanner] = useState<UndoableLiveEvent | null>(null);
  const [undoLoading, setUndoLoading] = useState(false);
  const undoTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  // Clock controls loading
  const [clockActionLoading, setClockActionLoading] = useState(false);

  const isAdmin = user?.role === 'ADMIN';
  const canManage = canManageGame(game, uid, isAdmin);

  const resolvedConfirmedPlayers = useMemo<ConfirmedPlayer[]>(() => {
    const teamList = Object.values(teamsById);
    return confirmedPlayers.map((player) => {
      if (player.teamId) return player;
      const inferredTeam = teamList.find((team) => team.playerIds.includes(player.id));
      return inferredTeam ? { ...player, teamId: inferredTeam.id } : player;
    });
  }, [confirmedPlayers, teamsById]);

  const isConfirmedPlayer = Boolean(
    uid && resolvedConfirmedPlayers.some((player) => player.id === uid),
  );
  const canSubmitEvents = canManage || isConfirmedPlayer;

  const selectableEventPlayers = useMemo(() => {
    // Anti-auto-farm alinhado com live-events.ts: jogador não-gestor não pode
    // creditar gols ou defesas para si próprio.
    if (canManage || !uid || (selectedEventType !== 'GOAL' && selectedEventType !== 'SAVE')) {
      return resolvedConfirmedPlayers;
    }
    return resolvedConfirmedPlayers.filter((player) => player.id !== uid);
  }, [resolvedConfirmedPlayers, canManage, uid, selectedEventType]);

  // Mescla eventos oficiais com eventos otimistas ainda não confirmados no snapshot.
  const mergedEvents = useMemo<GameEvent[]>(() => {
    const serverIds = new Set(events.map((e) => e.id));
    const pendingOptimistic = optimisticEvents.filter((opt) => !serverIds.has(opt.id));
    if (pendingOptimistic.length === 0) return events;
    return [...pendingOptimistic, ...events].sort((a, b) => {
      const minuteDiff = (b.minute ?? 0) - (a.minute ?? 0);
      if (minuteDiff !== 0) return minuteDiff;
      const createdAtDiff = (b.createdAt?.getTime?.() ?? 0) - (a.createdAt?.getTime?.() ?? 0);
      return createdAtDiff !== 0 ? createdAtDiff : a.id.localeCompare(b.id);
    });
  }, [events, optimisticEvents]);

  // Remove automaticamente placeholders otimistas assim que o snapshot oficial chega.
  useEffect(() => {
    if (optimisticEvents.length === 0) return;
    const serverIds = new Set(events.map((e) => e.id));
    if (optimisticEvents.some((opt) => serverIds.has(opt.id))) {
      setOptimisticEvents((prev) => prev.filter((opt) => !serverIds.has(opt.id)));
    }
  }, [events, optimisticEvents]);

  // Placar com ajuste otimista imediato para eventos GOAL / OWN_GOAL ainda em trânsito.
  const effectiveScoresMap = useMemo<Map<string, number> | undefined>(() => {
    const serverIds = new Set(events.map((e) => e.id));
    const pendingScoring = optimisticEvents.filter(
      (opt) =>
        !serverIds.has(opt.id) &&
        (opt.eventType === 'GOAL' || opt.eventType === 'OWN_GOAL') &&
        Boolean(opt.scoreTeamId),
    );
    if (!score?.scoresMap && pendingScoring.length === 0) return undefined;
    const map = new Map<string, number>(score?.scoresMap ?? []);
    for (const opt of pendingScoring) {
      if (opt.scoreTeamId) {
        map.set(opt.scoreTeamId, (map.get(opt.scoreTeamId) ?? 0) + 1);
      }
    }
    return map;
  }, [score?.scoresMap, optimisticEvents, events]);

  const teamScores = useMemo<TeamScore[]>(() => {
    const resolved = buildTeamScores({
      scoresMap: effectiveScoresMap,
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
  }, [effectiveScoresMap, score, teamsById, game, t]);

  const realTeamOptions = useMemo(() => {
    const options: Array<{ id: string; name: string }> = [];
    const seen = new Set<string>();
    for (const ts of teamScores) {
      if (!ts.teamId.startsWith('__') && !seen.has(ts.teamId)) {
        seen.add(ts.teamId);
        options.push({ id: ts.teamId, name: ts.name });
      }
    }
    for (const team of Object.values(teamsById)) {
      if (team.id && !seen.has(team.id)) {
        seen.add(team.id);
        options.push({ id: team.id, name: team.name || team.id });
      }
    }
    return options;
  }, [teamScores, teamsById]);

  const isMultiTeamGame = realTeamOptions.length >= 3 || (game?.numberOfTeams ?? 2) >= 3;

  const timelineBadges = useMemo(
    () => computeLiveTimelineBadges(mergedEvents),
    [mergedEvents],
  );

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
    } catch (err) {
      logger.warn('Failed to read sound setting from localStorage:', err);
      return true;
    }
  });
  const audioCtxRef = useRef<AudioContext | null>(null);
  const eventRequestIdRef = useRef<string | null>(null);
  const seenEventIdsRef = useRef<Set<string>>(new Set());
  const hydratedEventsGameIdRef = useRef<string | null>(null);

  // Monitora status de conectividade do browser
  useEffect(() => {
    const handleOnline = () => setIsBrowserOnline(true);
    const handleOffline = () => setIsBrowserOnline(false);
    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);
    return () => {
      window.removeEventListener('online', handleOnline);
      window.removeEventListener('offline', handleOffline);
    };
  }, []);

  // Modo Mesário: Screen Wake Lock API com reaquisição no visibilitychange e cleanup no unmount
  const wakeLockSupported =
    typeof navigator !== 'undefined' &&
    Boolean((navigator as unknown as NavigatorWithWakeLock).wakeLock?.request);

  const releaseWakeLock = useCallback(async () => {
    const sentinel = wakeLockSentinelRef.current;
    wakeLockSentinelRef.current = null;
    if (sentinel && !sentinel.released) {
      try {
        await sentinel.release();
      } catch (err) {
        logger.debug('WakeLock release skipped:', err);
      }
    }
  }, []);

  const acquireWakeLock = useCallback(async () => {
    const nav = navigator as unknown as NavigatorWithWakeLock;
    if (!nav.wakeLock?.request) return;
    try {
      const sentinel = await nav.wakeLock.request('screen');
      wakeLockSentinelRef.current = sentinel;
    } catch (err) {
      logger.debug('WakeLock request declined or unavailable:', err);
    }
  }, []);

  useEffect(() => {
    if (!wakeLockEnabled) {
      void releaseWakeLock();
      return undefined;
    }
    void acquireWakeLock();
    const handleVisibilityChange = () => {
      if (document.visibilityState === 'visible' && wakeLockEnabled) {
        void acquireWakeLock();
      }
    };
    document.addEventListener('visibilitychange', handleVisibilityChange);
    return () => {
      document.removeEventListener('visibilitychange', handleVisibilityChange);
      void releaseWakeLock();
    };
  }, [wakeLockEnabled, acquireWakeLock, releaseWakeLock]);

  // Limpa timer de Undo no unmount
  useEffect(() => () => {
    if (undoTimerRef.current) {
      clearTimeout(undoTimerRef.current);
    }
  }, []);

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
    if (!gameId) {
      setError(tRef.current('games.notFound'));
      setLoading(false);
      return;
    }

    const gameRef = doc(db, 'games', gameId);

    const unsubscribeGame = onSnapshot(
      gameRef,
      (docSnap) => {
        setIsSnapshotFromCache(Boolean(docSnap.metadata?.fromCache));
        if (docSnap.exists()) {
          const raw = docSnap.data();
          const data = snakeToCamel(raw);
          const parsedGame = { id: docSnap.id, ...data } as Game;
          const nextRunning = raw.status === 'LIVE';
          setGame(parsedGame);
          setIsRunning(nextRunning);
          setError(null);
          if (!nextRunning) {
            setClockAnchor((prev) =>
              prev ? { ...prev, clockStatus: 'PAUSED' } : null,
            );
          }
        } else {
          setGame(null);
          setError(tRef.current('games.notFound'));
        }
        setLoading(false);
      },
      (err) => {
        logger.error('Error fetching game:', err);
        setError(resolveFirestoreErrorMessage(err));
        setLoading(false);
      },
    );

    const scoreRef = doc(db, 'live_scores', gameId);
    const unsubscribeScore = onSnapshot(
      scoreRef,
      (docSnap) => {
        if (docSnap.metadata) {
          setIsSnapshotFromCache(Boolean(docSnap.metadata.fromCache));
        }
        if (docSnap.exists()) {
          const raw = docSnap.data();
          const startedAtDate = (raw.started_at as { toDate?: () => Date })?.toDate?.();
          setScore({
            id: docSnap.id,
            team1Id: typeof raw.team1_id === 'string' ? raw.team1_id : '',
            team1Score: Number(raw.team1_score ?? 0),
            team2Id: typeof raw.team2_id === 'string' ? raw.team2_id : '',
            team2Score: Number(raw.team2_score ?? 0),
            scoresMap: readScoresMap(raw as Record<string, unknown>),
            startedAt: startedAtDate,
          });
          setClockAnchor((prev) =>
            buildMonotonicClockAnchor(
              {
                clockStatus: raw.clock_status,
                period: raw.period,
                accumulatedSeconds: raw.accumulated_seconds,
                periodStartedAt: raw.period_started_at,
                startedAt: raw.started_at,
                stoppageMinutes: raw.stoppage_minutes,
                roundNumber: raw.round_number,
                isGameLive: isRunningRef.current || raw.clock_status !== undefined || Boolean(raw.started_at),
              },
              {
                serverOffsetMs: serverOffsetMsRef.current,
                previousAnchor: prev,
              },
            ),
          );
        } else {
          setScore(null);
          setClockAnchor(null);
        }
        setListenerError('score');
      },
      (err) => {
        logger.error('Error in score listener:', err);
        const message = tRef.current('games.live.errorLoadScore');
        setListenerError('score', message);
        showErrorRef.current(message);
      },
    );

    const eventsQuery = query(
      collection(db, 'game_events'),
      where('game_id', '==', gameId),
      limit(LIVE_EVENTS_LIMIT),
    );
    const unsubscribeEvents = onSnapshot(
      eventsQuery,
      (snapshot) => {
        if (snapshot.metadata) {
          setIsSnapshotFromCache(Boolean(snapshot.metadata.fromCache));
        }
        const eventsData = snapshot.docs.map((d) => {
          const raw = d.data();
          const data = snakeToCamel(raw);
          return {
            id: d.id,
            ...data,
            eventType: String(raw.event_type ?? data.eventType ?? raw.type ?? 'GOAL') as GameEventType,
            beneficiaryTeamId:
              typeof (raw.beneficiary_team_id ?? data.beneficiaryTeamId) === 'string'
                ? String(raw.beneficiary_team_id ?? data.beneficiaryTeamId)
                : undefined,
            scoreTeamId:
              typeof (raw.score_team_id ?? data.scoreTeamId) === 'string'
                ? String(raw.score_team_id ?? data.scoreTeamId)
                : undefined,
            reactions:
              raw.reactions && typeof raw.reactions === 'object' && !Array.isArray(raw.reactions)
                ? (raw.reactions as Record<string, string[]>)
                : undefined,
            createdAt: (raw.created_at || raw.createdAt)?.toDate?.() ?? new Date(0),
          };
        }) as GameEvent[];
        setEvents(
          [...eventsData].sort((a, b) => {
            const minuteDiff = (b.minute ?? 0) - (a.minute ?? 0);
            if (minuteDiff !== 0) return minuteDiff;
            const createdAtDiff = (b.createdAt?.getTime?.() ?? 0) - (a.createdAt?.getTime?.() ?? 0);
            return createdAtDiff !== 0 ? createdAtDiff : a.id.localeCompare(b.id);
          }),
        );
        setListenerError('events');
      },
      (err) => {
        logger.error('Error in events listener:', err);
        const message = tRef.current('games.live.errorLoadEvents');
        setListenerError('events', message);
        showErrorRef.current(message);
      },
    );

    const confirmationsQuery = query(
      collection(db, 'confirmations'),
      where('game_id', '==', gameId),
      limit(LIVE_CONFIRMATIONS_LIMIT),
    );
    const unsubscribeConfirmations = onSnapshot(
      confirmationsQuery,
      (snapshot) => {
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
      },
      (err) => {
        logger.error('Error in confirmations listener:', err);
        const message = tRef.current('games.live.errorLoadPresence');
        setListenerError('confirmations', message);
        showErrorRef.current(message);
      },
    );

    const teamsQuery = query(
      collection(db, 'teams'),
      where('game_id', '==', gameId),
      limit(LIVE_TEAMS_LIMIT),
    );
    const unsubscribeTeams = onSnapshot(
      teamsQuery,
      (snapshot) => {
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
      },
      (err) => {
        logger.error('Error in teams listener:', err);
        setListenerError(
          'teams',
          tRef.current('games.live.errorLoadTeams', { defaultValue: 'Erro ao carregar times.' }),
        );
      },
    );

    return () => {
      unsubscribeGame();
      unsubscribeScore();
      unsubscribeEvents();
      unsubscribeConfirmations();
      unsubscribeTeams();
    };
  }, [gameId, listenerRetryKey, setListenerError]);

  const playTone = useCallback(
    (frequency: number, duration: number, type: OscillatorType = 'sine') => {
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
    },
    [soundEnabled],
  );

  const triggerFeedback = useCallback(
    (eventType: string) => {
      if (eventType === 'GOAL' || eventType === 'OWN_GOAL') {
        if (navigator.vibrate) navigator.vibrate(100);
        playTone(880, 300, 'sine');
      } else if (eventType === 'YELLOW_CARD' || eventType === 'RED_CARD') {
        if (navigator.vibrate) navigator.vibrate([50, 50, 50]);
        playTone(1200, 150, 'square');
      }
    },
    [playTone],
  );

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
      } catch (err) {
        logger.warn('Failed to save sound setting to localStorage:', err);
      }
      return next;
    });
  }, []);

  const openAddEventDialog = (presetType?: GameEventType, presetTeamId?: string) => {
    eventRequestIdRef.current = createEventRequestId();
    setSelectedEventType(presetType ?? 'GOAL');
    setQuickTeamFilterId(presetTeamId ?? '');
    setSelectedPlayer('');
    setSelectedAssist('');
    setBeneficiaryTeamId('');
    setAddEventDialog(true);
  };

  const closeAddEventDialog = () => {
    if (actionLoading) return;
    eventRequestIdRef.current = null;
    setSelectedAssist('');
    setBeneficiaryTeamId('');
    setAddEventDialog(false);
  };

  const retryLiveListeners = () => {
    setError(null);
    setListenerErrors({});
    setLoading(true);
    setListenerRetryKey((current) => current + 1);
  };

  const handleControlClock = async (
    action: LiveClockAction,
    extra: { period?: LiveClockPeriod; stoppageMinutes?: number } = {},
  ) => {
    if (!gameId || !canManage || clockActionLoading) return;
    setClockActionLoading(true);
    try {
      const res = await controlLiveGameClock({
        gameId,
        action,
        ...(extra.period ? { period: extra.period } : {}),
        ...(extra.stoppageMinutes !== undefined ? { stoppageMinutes: extra.stoppageMinutes } : {}),
      });
      const data = res.data;
      if (data && typeof data.serverNowMs === 'number') {
        serverOffsetMsRef.current = data.serverNowMs - Date.now();
        setClockAnchor(
          buildMonotonicClockAnchor(
            {
              clockStatus: data.clockStatus,
              period: data.period,
              accumulatedSeconds: data.accumulatedSeconds,
              periodStartedAt: data.clockStatus === 'RUNNING' ? data.serverNowMs : null,
              stoppageMinutes: data.stoppageMinutes,
              roundNumber: data.roundNumber,
              isGameLive: true,
            },
            {
              nowWallMs: Date.now(),
              serverOffsetMs: serverOffsetMsRef.current,
            },
          ),
        );
      }
    } catch (err) {
      logger.error('Error controlling live game clock:', err);
      showError(
        resolveFunctionsErrorMessage(
          err,
          'controlLiveGameClock',
          t('games.live.clockControlError'),
        ),
      );
    } finally {
      setClockActionLoading(false);
    }
  };

  const scheduleUndoBanner = useCallback((info: UndoableLiveEvent) => {
    if (undoTimerRef.current) {
      clearTimeout(undoTimerRef.current);
    }
    setUndoBanner(info);
    undoTimerRef.current = setTimeout(() => {
      setUndoBanner((curr) => (curr?.eventId === info.eventId ? null : curr));
      undoTimerRef.current = null;
    }, UNDO_BANNER_DURATION_MS);
  }, []);

  const handleQuickUndo = async () => {
    if (!gameId || !undoBanner || undoLoading) return;
    const targetEventId = undoBanner.eventId;
    if (undoTimerRef.current) {
      clearTimeout(undoTimerRef.current);
      undoTimerRef.current = null;
    }
    setUndoLoading(true);
    try {
      await deleteLiveGameEvent({ gameId, eventId: targetEventId });
      setOptimisticEvents((prev) => prev.filter((ev) => ev.id !== targetEventId));
      setUndoBanner(null);
      showSuccess(t('games.live.undoSuccess'));
    } catch (err) {
      logger.error('Error undoing live event:', err);
      showError(
        resolveFunctionsErrorMessage(
          err,
          'deleteLiveGameEvent',
          t('games.live.errorDeleteEvent'),
        ),
      );
    } finally {
      setUndoLoading(false);
    }
  };

  // Opções de time adversário quando o evento é OWN_GOAL
  const selectedPlayerObj = useMemo(
    () => resolvedConfirmedPlayers.find((p) => p.id === selectedPlayer),
    [resolvedConfirmedPlayers, selectedPlayer],
  );

  const opposingTeamOptions = useMemo(() => {
    const authorTeamId = selectedPlayerObj?.teamId || quickTeamFilterId;
    if (!authorTeamId) return realTeamOptions;
    return realTeamOptions.filter((team) => team.id !== authorTeamId);
  }, [realTeamOptions, selectedPlayerObj?.teamId, quickTeamFilterId]);

  // Em jogos de 2 times, pré-seleciona automaticamente o único adversário para OWN_GOAL.
  useEffect(() => {
    if (selectedEventType !== 'OWN_GOAL') return;
    if (opposingTeamOptions.length === 1) {
      setBeneficiaryTeamId(opposingTeamOptions[0].id);
    } else if (
      beneficiaryTeamId &&
      !opposingTeamOptions.some((team) => team.id === beneficiaryTeamId)
    ) {
      setBeneficiaryTeamId('');
    }
  }, [selectedEventType, opposingTeamOptions, beneficiaryTeamId]);

  const submitEventAction = async (params?: {
    overridePlayerId?: string;
    overrideAssistId?: string;
    overrideBeneficiaryTeamId?: string;
  }) => {
    const targetPlayerId = params?.overridePlayerId ?? selectedPlayer;
    const targetAssistId =
      params?.overrideAssistId !== undefined ? params.overrideAssistId : selectedAssist;
    const targetBeneficiaryId =
      params?.overrideBeneficiaryTeamId !== undefined
        ? params.overrideBeneficiaryTeamId
        : beneficiaryTeamId;

    if (!targetPlayerId || !gameId) return;
    if (!canSubmitEvents) {
      showError(t('games.live.onlyOrganizerAddEvents'));
      return;
    }

    const player = resolvedConfirmedPlayers.find((p) => p.id === targetPlayerId);
    if (!player?.teamId) {
      showError('Selecione um jogador confirmado com time definido para registrar o evento.');
      return;
    }

    const assistant =
      selectedEventType === 'GOAL' && targetAssistId
        ? resolvedConfirmedPlayers.find((candidate) => candidate.id === targetAssistId)
        : undefined;
    if (assistant && (assistant.id === player.id || assistant.teamId !== player.teamId)) {
      showError(t('games.live.invalidAssist'));
      return;
    }

    let resolvedBeneficiaryTeamId: string | null = null;
    if (selectedEventType === 'OWN_GOAL') {
      const opponents = realTeamOptions.filter((team) => team.id !== player.teamId);
      if (targetBeneficiaryId && opponents.some((team) => team.id === targetBeneficiaryId)) {
        resolvedBeneficiaryTeamId = targetBeneficiaryId;
      } else if (opponents.length === 1) {
        resolvedBeneficiaryTeamId = opponents[0].id;
      } else if (opponents.length > 1) {
        showError(t('games.live.selectBeneficiaryRequired'));
        return;
      }
    }

    const requestId = eventRequestIdRef.current ?? createEventRequestId();
    const optimisticId = `${gameId}_${requestId}`;
    const currentElapsedSec = isRunning ? computeElapsedSeconds(clockAnchorRef.current) : 0;
    const computedMinute = isRunning ? Math.max(0, Math.floor(currentElapsedSec / 60)) : 0;
    const playerName = player.name || t('profile.defaultPlayerName');
    const scoreTargetTeamId =
      selectedEventType === 'GOAL'
        ? player.teamId
        : selectedEventType === 'OWN_GOAL'
          ? (resolvedBeneficiaryTeamId ?? undefined)
          : undefined;

    const optimisticEvent: GameEvent = {
      id: optimisticId,
      gameId,
      eventType: selectedEventType,
      playerId: targetPlayerId,
      playerName,
      teamId: player.teamId,
      beneficiaryTeamId: resolvedBeneficiaryTeamId ?? undefined,
      scoreTeamId: scoreTargetTeamId,
      assistedById: assistant?.id,
      assistedByName: assistant?.name,
      minute: computedMinute,
      createdBy: uid ?? '',
      createdAt: new Date(),
      isOptimistic: true,
    };

    // UI Otimista: fecha diálogo e reflete na timeline/placar instantaneamente
    eventRequestIdRef.current = null;
    setOptimisticEvents((prev) => [optimisticEvent, ...prev]);
    setAddEventDialog(false);
    setSelectedPlayer('');
    setSelectedAssist('');
    setBeneficiaryTeamId('');
    setActionLoading(true);

    try {
      const response = await submitLiveGameEvent({
        gameId,
        requestId,
        eventType: selectedEventType as
          | 'GOAL'
          | 'OWN_GOAL'
          | 'SAVE'
          | 'YELLOW_CARD'
          | 'RED_CARD',
        playerId: targetPlayerId,
        playerName,
        teamId: player.teamId,
        ...(selectedEventType === 'OWN_GOAL' && resolvedBeneficiaryTeamId
          ? { beneficiaryTeamId: resolvedBeneficiaryTeamId }
          : {}),
        minute: computedMinute,
        assistedById: assistant?.id ?? null,
        assistedByName: assistant?.name ?? null,
      });

      const serverEventId = response?.data?.eventId || optimisticId;
      setOptimisticEvents((prev) =>
        prev.map((ev) =>
          ev.id === optimisticId ? { ...ev, id: serverEventId, isOptimistic: false } : ev,
        ),
      );
      scheduleUndoBanner({
        eventId: serverEventId,
        playerName,
        eventType: selectedEventType,
      });
    } catch (err) {
      // Reverte imediatamente o evento e o placar otimista se a callable falhar
      setOptimisticEvents((prev) => prev.filter((ev) => ev.id !== optimisticId));
      logger.error('Error adding event:', err);
      showError(
        resolveFunctionsErrorMessage(err, 'submitLiveGameEvent', t('games.live.errorAddEvent')),
      );
    } finally {
      setActionLoading(false);
    }
  };

  const handleAddEvent = () => submitEventAction();

  const canDeleteEvent = (event: GameEvent) =>
    !event.isOptimistic &&
    isRunning &&
    (canManage || Boolean(uid && isConfirmedPlayer && event.createdBy === uid));

  const currentElapsedForFinishCheck = computeElapsedSeconds(clockAnchor);
  const isUnderMinimumLiveDuration = Boolean(
    isRunning &&
      clockAnchor?.hasTimestampSource &&
      currentElapsedForFinishCheck < 10 * 60,
  );

  const handleDeleteEvent = async () => {
    if (!gameId || !eventToDelete || !canDeleteEvent(eventToDelete)) return;
    setDeletingEventId(eventToDelete.id);
    try {
      await deleteLiveGameEvent({ gameId, eventId: eventToDelete.id });
      setOptimisticEvents((prev) => prev.filter((ev) => ev.id !== eventToDelete.id));
      if (undoBanner?.eventId === eventToDelete.id) {
        setUndoBanner(null);
      }
      setEventToDelete(null);
    } catch (err) {
      logger.error('Error deleting live event:', err);
      showError(
        resolveFunctionsErrorMessage(err, 'deleteLiveGameEvent', t('games.live.errorDeleteEvent')),
      );
    } finally {
      setDeletingEventId(null);
    }
  };

  const handleFinishGameClick = () => {
    if (!canManage) {
      showError(t('games.live.onlyOrganizerFinish'));
      return;
    }
    setConfirmFinishOpen(true);
  };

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
      showError(
        resolveFunctionsErrorMessage(err, 'finishGameLifecycle', t('games.live.errorFinish')),
      );
    } finally {
      finishingRef.current = false;
      setFinishing(false);
    }
  };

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
      showError(resolveFunctionsErrorMessage(err, 'startGameLifecycle'));
    } finally {
      setActionLoading(false);
    }
  };

  // Jogadores filtrados pelo time selecionado no Quick-Tap
  const quickTapPlayers = useMemo(() => {
    if (!quickTeamFilterId) return selectableEventPlayers;
    return selectableEventPlayers.filter((p) => p.teamId === quickTeamFilterId);
  }, [selectableEventPlayers, quickTeamFilterId]);

  const quickTapAssistCandidates = useMemo(() => {
    if (selectedEventType !== 'GOAL' || !selectedPlayerObj?.teamId) return [];
    return resolvedConfirmedPlayers.filter((candidate) => {
      const isSelfAssistByNonManager = !canManage && Boolean(uid) && candidate.id === uid;
      return (
        !isSelfAssistByNonManager &&
        candidate.id !== selectedPlayerObj.id &&
        candidate.teamId === selectedPlayerObj.teamId
      );
    });
  }, [selectedEventType, selectedPlayerObj, resolvedConfirmedPlayers, canManage, uid]);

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

  const isRealtimeOnline = isBrowserOnline && !isSnapshotFromCache;
  const activePeriod = clockAnchor?.period ?? '1ST_HALF';
  const activeClockStatus = clockAnchor?.clockStatus ?? (isRunning ? 'RUNNING' : 'PAUSED');
  const activeRoundNumber = clockAnchor?.roundNumber ?? 1;

  return (
    <Box sx={{ pb: 12 }}>
      <ScreenHeader
        title={t('games.liveTitle')}
        maxWidth="detail"
        onBack={navigateBack}
        backAriaLabel={t('common.back')}
        actions={
          <>
            {wakeLockSupported && (
              <Tooltip
                title={
                  wakeLockEnabled
                    ? t('games.live.keepScreenAwakeActive')
                    : t('games.live.keepScreenAwake')
                }
              >
                <IconButton
                  onClick={() => setWakeLockEnabled((prev) => !prev)}
                  color={wakeLockEnabled ? 'warning' : 'default'}
                  aria-label={t('games.live.keepScreenAwake')}
                >
                  {wakeLockEnabled ? <WakeLockOnIcon /> : <WakeLockOffIcon />}
                </IconButton>
              </Tooltip>
            )}
            <IconButton
              onClick={toggleSound}
              aria-label={
                soundEnabled ? t('games.live.disableSounds') : t('games.live.enableSounds')
              }
            >
              {soundEnabled ? <SoundOnIcon /> : <SoundOffIcon />}
            </IconButton>
            <GameTimer anchor={clockAnchor} isLiveGame={isRunning} />
          </>
        }
      />

      <PageContainer maxWidth="detail">
        {/* Barra superior: Status Realtime + WakeLock (Modo Mesário) + Navegação Live */}
        <Box
          sx={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 1,
            flexWrap: 'wrap',
            mb: 1.5,
          }}
        >
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75, flexWrap: 'wrap' }}>
            <Chip
              size="small"
              icon={isRealtimeOnline ? <CloudDoneIcon /> : <CloudOffIcon />}
              label={
                isRealtimeOnline
                  ? t('games.live.realtimeSynced')
                  : t('games.live.realtimeOfflineCache')
              }
              color={isRealtimeOnline ? 'success' : 'warning'}
              variant="outlined"
              sx={{ fontWeight: 700 }}
            />
            {isRunning && (
              <Chip
                size="small"
                label={getPeriodLabel(t, activePeriod)}
                color="primary"
                variant="outlined"
                sx={{ fontWeight: 700 }}
              />
            )}
            {isRunning && isMultiTeamGame && (
              <Chip
                size="small"
                color="secondary"
                label={t('games.live.roundChip', { round: activeRoundNumber })}
                sx={{ fontWeight: 700 }}
              />
            )}
            {wakeLockSupported && (
              <Chip
                size="small"
                clickable
                icon={wakeLockEnabled ? <WakeLockOnIcon /> : <WakeLockOffIcon />}
                label={
                  wakeLockEnabled
                    ? t('games.live.keepScreenAwakeActive')
                    : t('games.live.keepScreenAwake')
                }
                color={wakeLockEnabled ? 'warning' : 'default'}
                variant={wakeLockEnabled ? 'filled' : 'outlined'}
                onClick={() => setWakeLockEnabled((prev) => !prev)}
                aria-label={t('games.live.keepScreenAwake')}
                sx={{ fontWeight: 600 }}
              />
            )}
          </Box>

          <Box
            role="navigation"
            aria-label={t('a11y.liveNavigation')}
            sx={{ display: 'flex', gap: 0.75 }}
          >
            <Button
              size="small"
              variant="outlined"
              startIcon={<StatsIcon fontSize="small" />}
              onClick={() => navigate(`/game/${gameId}/stats`)}
              sx={{ borderRadius: 999, minHeight: 34 }}
            >
              {t('games.live.navLiveStats')}
            </Button>
            <Button
              size="small"
              variant="outlined"
              startIcon={<EventsListIcon fontSize="small" />}
              onClick={() => navigate(`/game/${gameId}/events`)}
              sx={{ borderRadius: 999, minHeight: 34 }}
            >
              {t('games.live.navLiveEvents')}
            </Button>
          </Box>
        </Box>

        {Object.keys(listenerErrors).length > 0 && (
          <Alert
            severity="error"
            sx={{ mb: 2 }}
            action={
              <Button color="inherit" size="small" onClick={retryLiveListeners}>
                {t('common.retry')}
              </Button>
            }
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
            <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 1, gap: 1, flexWrap: 'wrap' }}>
              {isRunning && activeClockStatus === 'PAUSED' ? (
                <Chip
                  size="small"
                  icon={<PauseIcon />}
                  label={t('games.live.clockPaused')}
                  color="warning"
                  sx={{ fontWeight: 700 }}
                />
              ) : (
                <Box />
              )}
              <Chip
                size="small"
                icon={<VerifiedIcon />}
                label={t('games.live.verifiedLiveBadge')}
                color="success"
                variant="outlined"
              />
            </Box>

            <LiveScoreboard
              teamScores={teamScores}
              isLive={isRunning}
              onQuickGoalForTeam={
                isRunning && canSubmitEvents
                  ? (teamId) => openAddEventDialog('GOAL', teamId)
                  : undefined
              }
            />

            {/* Controles compactos do cronômetro autoritativo para gestores */}
            {canManage && isRunning && (
              <Box
                role="group"
                aria-label={t('a11y.liveClockControls')}
                sx={{
                  mt: 2,
                  p: 1.25,
                  borderRadius: 2,
                  bgcolor: alpha(theme.palette.background.paper, 0.72),
                  border: `1px solid ${theme.palette.divider}`,
                }}
              >
                <Stack spacing={1}>
                  <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap', alignItems: 'center' }}>
                    <Button
                      size="small"
                      variant="contained"
                      color={activeClockStatus === 'PAUSED' ? 'success' : 'warning'}
                      startIcon={
                        clockActionLoading ? (
                          <CircularProgress size={14} color="inherit" />
                        ) : activeClockStatus === 'PAUSED' ? (
                          <PlayIcon />
                        ) : (
                          <PauseIcon />
                        )
                      }
                      disabled={clockActionLoading}
                      onClick={() =>
                        void handleControlClock(
                          activeClockStatus === 'PAUSED' ? 'RESUME' : 'PAUSE',
                        )
                      }
                      sx={{ borderRadius: 999, fontWeight: 700, minHeight: 34 }}
                    >
                      {activeClockStatus === 'PAUSED'
                        ? t('games.live.resumeClock')
                        : t('games.live.pauseClock')}
                    </Button>

                    {LIVE_CLOCK_PERIODS.map((periodOption) => (
                      <Chip
                        key={periodOption}
                        size="small"
                        clickable
                        disabled={clockActionLoading}
                        label={getPeriodLabel(t, periodOption)}
                        color={activePeriod === periodOption ? 'primary' : 'default'}
                        variant={activePeriod === periodOption ? 'filled' : 'outlined'}
                        onClick={() =>
                          void handleControlClock('SET_PERIOD', { period: periodOption })
                        }
                        sx={{ fontWeight: 600 }}
                      />
                    ))}

                    {isMultiTeamGame && (
                      <Button
                        size="small"
                        variant="outlined"
                        color="secondary"
                        startIcon={<ResetRoundIcon fontSize="small" />}
                        disabled={clockActionLoading}
                        onClick={() => void handleControlClock('RESET_ROUND')}
                        sx={{ borderRadius: 999, fontWeight: 700, minHeight: 32, ml: 'auto' }}
                      >
                        {t('games.live.newRound')}
                      </Button>
                    )}
                  </Box>

                  <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap', alignItems: 'center' }}>
                    <Typography variant="caption" color="text.secondary" fontWeight={600}>
                      {t('games.live.stoppageLabel')}:
                    </Typography>
                    {STOPPAGE_QUICK_OPTIONS.map((mins) => (
                      <Chip
                        key={mins}
                        size="small"
                        clickable
                        disabled={clockActionLoading}
                        color={clockAnchor?.stoppageMinutes === mins ? 'info' : 'default'}
                        variant={clockAnchor?.stoppageMinutes === mins ? 'filled' : 'outlined'}
                        label={t('games.live.addStoppage', { minutes: mins })}
                        onClick={() =>
                          void handleControlClock('ADD_STOPPAGE', { stoppageMinutes: mins })
                        }
                        sx={{ fontWeight: 700 }}
                      />
                    ))}
                  </Box>
                </Stack>
              </Box>
            )}

            {/* Atalhos rápidos globais de marcação ao vivo */}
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
                  {t('games.live.quickGoal')}
                </Button>
                <Button
                  size="small"
                  variant="outlined"
                  color="error"
                  startIcon={<SoccerIcon />}
                  onClick={() => openAddEventDialog('OWN_GOAL')}
                  sx={{ flex: 1, minHeight: 44 }}
                >
                  {t('games.live.quickOwnGoal')}
                </Button>
                <Button
                  size="small"
                  variant="outlined"
                  color="primary"
                  startIcon={<SaveIcon />}
                  onClick={() => openAddEventDialog('SAVE')}
                  sx={{ flex: 1, minHeight: 44 }}
                >
                  {t('games.live.quickSave')}
                </Button>
              </Box>
            )}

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

            {mergedEvents.length === 0 ? (
              <EmptyState
                arte="placar_zerado"
                icon={<HistoryIcon />}
                title={t('games.live.noEvents')}
                description={t('games.live.noEventsDesc')}
              />
            ) : (
              <List disablePadding aria-label={t('games.live.gameEvents')}>
                {mergedEvents.map((event, index) => {
                  const badges = timelineBadges[event.id] ?? [];
                  const beneficiaryTeamKey = event.beneficiaryTeamId || event.scoreTeamId;
                  const beneficiaryTeamName = beneficiaryTeamKey
                    ? teamsById[beneficiaryTeamKey]?.name
                    : undefined;

                  return (
                    <React.Fragment key={event.id}>
                      <ListItem
                        alignItems="flex-start"
                        sx={{ opacity: event.isOptimistic ? 0.78 : 1 }}
                        secondaryAction={
                          canDeleteEvent(event) ? (
                            <IconButton
                              edge="end"
                              aria-label={t('games.live.deleteEvent')}
                              onClick={() => setEventToDelete(event)}
                              disabled={deletingEventId === event.id}
                            >
                              {deletingEventId === event.id ? (
                                <CircularProgress size={20} />
                              ) : (
                                <DeleteIcon />
                              )}
                            </IconButton>
                          ) : undefined
                        }
                      >
                        <ListItemAvatar>
                          <Avatar
                            sx={{
                              bgcolor:
                                event.eventType === 'GOAL'
                                  ? 'success.main'
                                  : event.eventType === 'OWN_GOAL' || event.eventType === 'RED_CARD'
                                    ? 'error.main'
                                    : event.eventType === 'YELLOW_CARD'
                                      ? 'warning.main'
                                      : 'primary.main',
                            }}
                          >
                            {event.eventType === 'GOAL' && (
                              <SoccerIcon aria-label={t('games.events.goal')} />
                            )}
                            {event.eventType === 'OWN_GOAL' && (
                              <SoccerIcon aria-label={t('games.events.own_goal')} />
                            )}
                            {event.eventType === 'YELLOW_CARD' && (
                              <YellowCardIcon
                                aria-label={t('games.events.yellow_card')}
                                sx={{ color: 'warning.contrastText' }}
                              />
                            )}
                            {event.eventType === 'RED_CARD' && (
                              <RedCardIcon aria-label={t('games.events.red_card')} />
                            )}
                            {event.eventType === 'SAVE' && (
                              <SaveIcon aria-label={t('games.events.save')} />
                            )}
                          </Avatar>
                        </ListItemAvatar>
                        <ListItemText
                          disableTypography={true}
                          primary={
                            <Box
                              sx={{
                                display: 'flex',
                                alignItems: 'center',
                                gap: 0.75,
                                flexWrap: 'wrap',
                                pr: canDeleteEvent(event) ? 4 : 0,
                              }}
                            >
                              <Typography variant="body1" fontWeight={600}>
                                {event.playerName}
                              </Typography>
                              {event.eventType === 'OWN_GOAL' && (
                                <Chip
                                  size="small"
                                  color="error"
                                  variant="outlined"
                                  label={t('games.events.own_goal')}
                                  sx={{ height: 22, fontWeight: 700 }}
                                />
                              )}
                              {badges.includes('BRACE') && (
                                <Chip
                                  size="small"
                                  color="success"
                                  icon={<TrophyIcon />}
                                  label={t('games.live.badgeBrace')}
                                  sx={{ height: 22, fontWeight: 700 }}
                                />
                              )}
                              {badges.includes('HAT_TRICK') && (
                                <Chip
                                  size="small"
                                  color="warning"
                                  icon={<TrophyIcon />}
                                  label={t('games.live.badgeHatTrick')}
                                  sx={{ height: 22, fontWeight: 700 }}
                                />
                              )}
                              {badges.includes('WALL') && (
                                <Chip
                                  size="small"
                                  color="info"
                                  icon={<SaveIcon />}
                                  label={t('games.live.badgeWall')}
                                  sx={{ height: 22, fontWeight: 700 }}
                                />
                              )}
                              {event.isOptimistic && (
                                <Chip
                                  size="small"
                                  variant="outlined"
                                  icon={<CircularProgress size={10} />}
                                  label={t('games.live.syncingEvent')}
                                  sx={{ height: 22 }}
                                />
                              )}
                            </Box>
                          }
                          secondary={
                            <Box sx={{ mt: 0.25 }}>
                              <Typography variant="body2" color="text.secondary">
                                {event.eventType === 'OWN_GOAL' && beneficiaryTeamName
                                  ? `${getEventTypeLabel(t, event.eventType)} · ${t('games.live.ownGoalForTeam', { team: beneficiaryTeamName })} · ${event.minute}'`
                                  : event.assistedByName
                                    ? `${getEventTypeLabel(t, event.eventType)} · ${t('games.events.assist')}: ${event.assistedByName} · ${event.minute}'`
                                    : `${getEventTypeLabel(t, event.eventType)} · ${event.minute}'`}
                              </Typography>
                              {!event.isOptimistic && (
                                <LiveEventReactionRow
                                  eventId={event.id}
                                  reactions={event.reactions}
                                  currentUserId={uid}
                                />
                              )}
                            </Box>
                          }
                        />
                      </ListItem>
                      {index < mergedEvents.length - 1 && <Divider />}
                    </React.Fragment>
                  );
                })}
              </List>
            )}
          </CardContent>
        </Card>

        {game.streamUrl &&
          (() => {
            const embedUrl = getStreamEmbedUrl(game.streamUrl);
            return embedUrl ? (
              <Card sx={{ mb: 2 }}>
                <CardContent>
                  <Box
                    sx={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      mb: 1,
                    }}
                  >
                    <Typography variant="subtitle1" fontWeight={600}>
                      {t('games.live.liveStream')}
                    </Typography>
                    <Button
                      size="small"
                      onClick={() => setShowStream(!showStream)}
                      sx={{ minHeight: 44 }}
                    >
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

      {/* Snackbar 1-Toque "Desfazer" por 8 segundos para o evento recém-criado */}
      <Snackbar
        open={Boolean(undoBanner)}
        anchorOrigin={{ vertical: 'bottom', horizontal: 'center' }}
        sx={{ bottom: { xs: 88, sm: 92 } }}
      >
        <Alert
          severity="success"
          variant="filled"
          sx={{ alignItems: 'center', borderRadius: 3 }}
          action={
            <Button
              color="inherit"
              size="small"
              startIcon={
                undoLoading ? <CircularProgress size={14} color="inherit" /> : <UndoIcon />
              }
              disabled={undoLoading}
              onClick={() => void handleQuickUndo()}
              sx={{ fontWeight: 800 }}
            >
              {t('games.live.undo')}
            </Button>
          }
        >
          {undoBanner
            ? t('games.live.undoBannerText', {
                event: getEventTypeLabel(t, undoBanner.eventType),
                player: undoBanner.playerName,
              })
            : ''}
        </Alert>
      </Snackbar>

      {((isRunning && (canSubmitEvents || canManage)) ||
        (game.status === 'CONFIRMED' && canManage)) && (
        <FixedBottomBar inLayout={false}>
          <Box sx={{ width: '100%' }}>
            <Box sx={{ display: 'flex', gap: 1 }}>
              {isRunning ? (
                <>
                  {canSubmitEvents && (
                    <Button
                      variant="outlined"
                      startIcon={<AddIcon />}
                      onClick={() => openAddEventDialog()}
                      fullWidth
                    >
                      {t('games.live.addEvent')}
                    </Button>
                  )}
                  {canManage && (
                    <Button
                      variant="contained"
                      color="error"
                      startIcon={
                        finishing ? (
                          <CircularProgress size={20} color="inherit" />
                        ) : (
                          <StopIcon />
                        )
                      }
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

      {/* Diálogo de confirmação para finalizar jogo */}
      <Dialog
        open={confirmFinishOpen}
        onClose={() => {
          if (!finishing) setConfirmFinishOpen(false);
        }}
        maxWidth="xs"
        fullWidth
        aria-labelledby="confirm-finish-dialog-title"
      >
        <DialogTitle id="confirm-finish-dialog-title">{t('games.live.finishGame')}</DialogTitle>
        <DialogContent>
          <Typography>{t('games.live.finishConfirm')}</Typography>
          {isUnderMinimumLiveDuration && (
            <Alert severity="warning" sx={{ mt: 2 }}>
              {t('games.live.earlyFinishWarning')}
            </Alert>
          )}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmFinishOpen(false)} disabled={finishing}>
            {t('common.cancel')}
          </Button>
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

      {/* Diálogo Quick-Tap (2 Toques na Beira da Quadra) + Formulário Acessível */}
      <Dialog open={addEventDialog}
        onClose={closeAddEventDialog}
        fullScreen={isMobile}
        fullWidth
        maxWidth="sm"
        aria-labelledby="add-event-dialog-title"
      >
        <DialogTitle id="add-event-dialog-title">{t('games.live.addEvent')}</DialogTitle>
        <DialogContent>
          <Box sx={{ pt: 1.5, display: 'flex', flexDirection: 'column', gap: 2 }}>
            {/* Filtro rápido por time */}
            {realTeamOptions.length > 0 && (
              <Box
                role="group"
                aria-label={t('a11y.quickSelectTeam')}
                sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap' }}
              >
                {realTeamOptions.map((teamOpt) => {
                  const isSelected = quickTeamFilterId === teamOpt.id;
                  return (
                    <Chip
                      key={teamOpt.id}
                      clickable
                      color={isSelected ? 'primary' : 'default'}
                      variant={isSelected ? 'filled' : 'outlined'}
                      label={teamOpt.name}
                      onClick={() => {
                        setQuickTeamFilterId(isSelected ? '' : teamOpt.id);
                        setSelectedPlayer('');
                        setSelectedAssist('');
                      }}
                      sx={{ fontWeight: 700, minHeight: 36 }}
                    />
                  );
                })}
              </Box>
            )}

            {/* Quick-Tap Passo 1: Cards grandes com Avatar + Nome */}
            {quickTapPlayers.length > 0 && (
              <Box>
                <Typography variant="caption" color="text.secondary" fontWeight={700} sx={{ mb: 0.75, display: 'block' }}>
                  {t('games.live.quickTapSelectPlayer')}
                </Typography>
                <Box
                  role="group"
                  aria-label={t('a11y.quickSelectPlayer')}
                  sx={{ display: 'flex', gap: 1, flexWrap: 'wrap' }}
                >
                  {quickTapPlayers.map((p) => {
                    const isPicked = selectedPlayer === p.id;
                    return (
                      <Chip
                        key={p.id}
                        clickable
                        avatar={<Avatar src={p.photo} alt={p.name}>{p.name.charAt(0).toUpperCase()}</Avatar>}
                        label={p.name}
                        color={isPicked ? 'success' : 'default'}
                        variant={isPicked ? 'filled' : 'outlined'}
                        onClick={() => {
                          setSelectedPlayer(p.id);
                          setSelectedAssist('');
                        }}
                        sx={{ minHeight: 42, px: 0.5, fontWeight: 700 }}
                      />
                    );
                  })}
                </Box>
              </Box>
            )}

            {/* Quick-Tap Passo 2 (GOAL): Chips de Assistência — 1 toque confirma imediatamente */}
            {selectedEventType === 'GOAL' && selectedPlayer && (
              <Box>
                <Typography variant="caption" color="text.secondary" fontWeight={700} sx={{ mb: 0.75, display: 'block' }}>
                  {t('games.live.quickTapSelectAssist')}
                </Typography>
                <Box
                  role="group"
                  aria-label={t('a11y.quickSelectAssist')}
                  sx={{ display: 'flex', gap: 1, flexWrap: 'wrap' }}
                >
                  <Chip
                    clickable
                    color="primary"
                    variant="filled"
                    label={t('games.live.noAssist')}
                    disabled={actionLoading}
                    onClick={() =>
                      void submitEventAction({
                        overridePlayerId: selectedPlayer,
                        overrideAssistId: '',
                      })
                    }
                    sx={{ minHeight: 40, fontWeight: 700 }}
                  />
                  {quickTapAssistCandidates.map((mate) => (
                    <Chip
                      key={mate.id}
                      clickable
                      avatar={<Avatar src={mate.photo} alt={mate.name}>{mate.name.charAt(0).toUpperCase()}</Avatar>}
                      label={mate.name}
                      color="info"
                      variant="outlined"
                      disabled={actionLoading}
                      onClick={() =>
                        void submitEventAction({
                          overridePlayerId: selectedPlayer,
                          overrideAssistId: mate.id,
                        })
                      }
                      sx={{ minHeight: 40, fontWeight: 700 }}
                    />
                  ))}
                </Box>
              </Box>
            )}

            {/* Gol Contra (OWN_GOAL): Seleção do time adversário beneficiado (automático em 2 times, chips em 3-4 times) */}
            {selectedEventType === 'OWN_GOAL' && opposingTeamOptions.length === 1 && (
              <Alert severity="info" variant="outlined" sx={{ py: 0.5 }}>
                {t('games.live.ownGoalAutoBeneficiary', { team: opposingTeamOptions[0].name })}
              </Alert>
            )}
            {selectedEventType === 'OWN_GOAL' && opposingTeamOptions.length > 1 && (
              <Box>
                <Typography variant="caption" color="text.secondary" fontWeight={700} sx={{ mb: 0.75, display: 'block' }}>
                  {t('games.live.ownGoalBeneficiaryLabel')}
                </Typography>
                <Box
                  role="group"
                  aria-label={t('a11y.quickSelectBeneficiaryTeam')}
                  sx={{ display: 'flex', gap: 1, flexWrap: 'wrap' }}
                >
                  {opposingTeamOptions.map((teamOpt) => {
                    const isChosen = beneficiaryTeamId === teamOpt.id;
                    return (
                      <Chip
                        key={teamOpt.id}
                        clickable
                        label={teamOpt.name}
                        color={isChosen ? 'error' : 'default'}
                        variant={isChosen ? 'filled' : 'outlined'}
                        onClick={() => setBeneficiaryTeamId(teamOpt.id)}
                        sx={{ minHeight: 40, fontWeight: 700 }}
                      />
                    );
                  })}
                </Box>
              </Box>
            )}

            <TextField
              select
              label={t('games.live.eventType')}
              value={selectedEventType}
              onChange={(e) => {
                setSelectedEventType(e.target.value as GameEventType);
                setSelectedAssist('');
                setBeneficiaryTeamId('');
              }}
              fullWidth
            >
              {[
                { value: 'GOAL', label: t('games.events.goal') },
                { value: 'OWN_GOAL', label: t('games.events.own_goal') },
                { value: 'SAVE', label: t('games.events.save') },
                { value: 'YELLOW_CARD', label: t('games.events.yellow_card') },
                { value: 'RED_CARD', label: t('games.events.red_card') },
              ].map((type) => (
                <MenuItem key={type.value} value={type.value}>
                  {type.label}
                </MenuItem>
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
              {quickTapPlayers.map((p) => (
                <MenuItem key={p.id} value={p.id}>
                  {p.teamId && teamsById[p.teamId]?.name
                    ? `${p.name} (${teamsById[p.teamId].name})`
                    : p.name}
                </MenuItem>
              ))}
            </TextField>

            {selectedEventType === 'GOAL' && selectedPlayer && (
              <TextField
                select
                label={t('games.live.assistedBy')}
                value={selectedAssist}
                onChange={(event) => setSelectedAssist(event.target.value)}
                fullWidth
                helperText={t('games.live.assistedByHint')}
              >
                <MenuItem value="">{t('games.live.noAssist')}</MenuItem>
                {quickTapAssistCandidates.map((candidate) => (
                  <MenuItem key={candidate.id} value={candidate.id}>
                    {candidate.name}
                  </MenuItem>
                ))}
              </TextField>
            )}
          </Box>
        </DialogContent>
        <DialogActions>
          <Button onClick={closeAddEventDialog} disabled={actionLoading}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            onClick={() => void handleAddEvent()}
            disabled={
              actionLoading ||
              !selectedPlayer ||
              (selectedEventType === 'OWN_GOAL' &&
                opposingTeamOptions.length > 1 &&
                !beneficiaryTeamId)
            }
            startIcon={actionLoading ? <CircularProgress size={16} /> : undefined}
          >
            {t('games.live.add')}
          </Button>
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
          {t('games.live.deleteEvent')}
        </DialogTitle>
        <DialogContent>
          <Typography>{t('games.live.deleteEventConfirm')}</Typography>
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
            startIcon={
              deletingEventId ? <CircularProgress size={16} color="inherit" /> : <DeleteIcon />
            }
          >
            {t('common.delete')}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
};

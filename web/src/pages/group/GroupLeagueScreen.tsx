import { PageContainer } from '../../components/common/PageContainer';
import React, { useMemo, useCallback, useRef, useState, useEffect } from 'react';
import { useTranslation } from 'react-i18next';
import { useParams, useNavigate } from 'react-router-dom';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import { getPositionBadgeStyle } from '../../utils/gamificationStyle';
import {
  Box,
  Typography,
  Card,
  CardContent,
  IconButton,
  Chip,
  Alert,
  Button,
  useTheme,
  alpha,
  List,
  Tooltip,
  Collapse,
  Divider,
  FormControl,
  Select,
  MenuItem,
  InputLabel,
} from '@mui/material';
import {
  ArrowBack as BackIcon,
  EmojiEvents as TrophyIcon,
  Refresh as RefreshIcon,
  ExpandMore as ExpandMoreIcon,
  ExpandLess as ExpandLessIcon,
  SportsSoccer as SoccerIcon,
} from '@mui/icons-material';
import { useAuth } from '../../contexts/AuthContext';
import { useGroupLeague } from '../../hooks/useGroupLeague';
import { useIsGroupMember } from '../../hooks/useGroups';
import { PlayerAvatar, LoadingState } from '../../components/common/GameCard';
import { TeamBadge } from '../../components/team/TeamBadge';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { HallOfFame } from '../../components/group/HallOfFame';
import { ScreenHeader } from '../../components/common/ScreenHeader';

export const GroupLeagueScreen: React.FC = () => {
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.groupLeague'));
  const { groupId } = useParams<{ groupId: string }>();
  const navigate = useNavigate();
  const goBack = useNavigateBack();
  const theme = useTheme();
  const { user } = useAuth();

  const { isMember, loading: memberLoading } = useIsGroupMember(groupId);
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const [selectedSeasonId, setSelectedSeasonId] = useState<string | null>(null);
  const { standings, seasons, activeSeason, selectedSeason, loading, error, refetch } = useGroupLeague(
    groupId,
    user?.id,
    selectedSeasonId,
  );

  useEffect(() => {
    const defaultSeason = activeSeason || seasons[0];
    if (!selectedSeasonId && defaultSeason) {
      setSelectedSeasonId(defaultSeason.id);
      return;
    }

    if (selectedSeasonId && seasons.length > 0 && !seasons.some((season) => season.id === selectedSeasonId)) {
      setSelectedSeasonId(defaultSeason?.id ?? null);
    }
  }, [activeSeason, seasons, selectedSeasonId]);

  const handleToggleExpand = useCallback((id: string) => {
    setExpandedId((prev) => (prev === id ? null : id));
  }, []);

  const positions = useMemo(() => {
    const posMap = new Map<string, number>();
    standings.forEach((s, i) => posMap.set(s.id, i + 1));
    return posMap;
  }, [standings]);

  const currentUserStanding = useMemo(
    () => standings.find((s) => s.isCurrentUser),
    [standings]
  );

  const currentUserPosition = useMemo(
    () => (currentUserStanding ? positions.get(currentUserStanding.id) || null : null),
    [currentUserStanding, positions]
  );

  const positionStyleCache = useRef(new Map<number, { bgcolor: string; color: string }>());
  const getPositionStyle = useCallback(
    (position: number) => {
      const cached = positionStyleCache.current.get(position);
      if (cached) return cached;
      const style = getPositionBadgeStyle(position, theme);
      positionStyleCache.current.set(position, style);
      return style;
    },
    [theme]
  );

  // #2215: enquanto verifica associação, mostra loading explícito em vez de
  // cair no return undefined (tela em branco durante memberLoading).
  if (memberLoading) {
    return (
      <PageContainer maxWidth="dashboard">
        <LoadingState shimmerCount={8} itemType="RANKING" />
      </PageContainer>
    );
  }

  if (!isMember) {
    return (
      <PageContainer maxWidth="dashboard">
        <Alert severity="warning" sx={{ mb: 2 }}>
          {t('feedback.app.mustBeGroupMember')}
        </Alert>
        <Button startIcon={<BackIcon />} onClick={goBack}>
          {t('common.back')}
        </Button>
      </PageContainer>
    );
  }

  return (
    <Box sx={{ pb: 4 }}>
      <ScreenHeader
        title={t('groupDetail.groupLeague')}
        maxWidth="dashboard"
        onBack={goBack}
        actions={
          <IconButton onClick={() => refetch()} aria-label={t('a11y.refresh')} size="small">
            <RefreshIcon />
          </IconButton>
        }
      />
      {seasons.length > 0 && (
        <Box sx={{ px: 2, pb: 1 }}>
          <FormControl size="small" fullWidth disabled={loading}>
            {/* #2213: InputLabel fornece label acessível ao Select de temporada */}
            <InputLabel id="group-league-season-label">{t('league.season')}</InputLabel>
            <Select
              labelId="group-league-season-label"
              label={t('league.season')}
              value={selectedSeason?.id || selectedSeasonId || ''}
              onChange={(e) => setSelectedSeasonId(e.target.value)}
              variant="outlined"
              sx={{ fontSize: '0.875rem' }}
            >
              {seasons.map((s) => (
                <MenuItem key={s.id} value={s.id}>
                  {s.name}
                  {s.isActive ? t('league.activeSeasonSuffix') : ''}
                </MenuItem>
              ))}
            </Select>
          </FormControl>
          <Chip
            size="small"
            variant="outlined"
            label={t('league.presenceTieBreaker')}
            sx={{ mt: 1 }}
          />
        </Box>
      )}

      <PageContainer maxWidth="dashboard">
        {loading ? (
          <LoadingState shimmerCount={8} itemType="RANKING" />
        ) : error ? (
          <ErrorState
            message={error}
            onRetry={() => refetch()}
          />
        ) : standings.length === 0 ? (
          <EmptyState
            arte="podio"
            icon={<TrophyIcon />}
            title={t('empty.leagueNotStarted')}
            description={t('empty.leagueNotStartedDesc')}
            actionLabel={t('empty.createGame')}
            actionIcon={<SoccerIcon />}
            onAction={() => navigate(`/game/create?groupId=${groupId}`)}
            secondaryActionLabel={t('group.tabGames')}
            secondaryActionIcon={<SoccerIcon />}
            onSecondaryAction={() => navigate(`/group/${groupId}`)}
          />
        ) : (
          <Box>
            {currentUserStanding && currentUserPosition && (
              <Card sx={{ mb: 2, border: `2px solid ${theme.palette.primary.main}` }}>
                <CardContent sx={{ py: 1.5, '&:last-child': { pb: 1.5 } }}>
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                    <Chip
                      label={`${currentUserPosition}º`}
                      size="small"
                      color="primary"
                      sx={{ fontWeight: 700 }}
                    />
                    <PlayerAvatar
                      name={currentUserStanding.userName}
                      photoUrl={currentUserStanding.userPhoto}
                      size={40}
                      level={currentUserStanding.level}
                    />
                    <Box sx={{ flex: 1 }}>
                      <Typography variant="subtitle2" fontWeight={600} noWrap>
                        {currentUserStanding.userName}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {t('league.groupStandingSummary', {
                          games: currentUserStanding.gamesPlayed,
                          wins: currentUserStanding.wins,
                        })}
                      </Typography>
                    </Box>
                    <Typography variant="h6" fontWeight={700} color="primary">
                      {currentUserStanding.points}
                    </Typography>
                  </Box>
                </CardContent>
              </Card>
            )}

            <List disablePadding>
              {standings.map((standing) => {
                const position = positions.get(standing.id) ?? -1;
                return (
                  <GroupLeagueItem
                    key={standing.id}
                    standing={standing}
                    position={position}
                    positionStyle={getPositionStyle(position)}
                    isExpanded={expandedId === standing.id}
                    onToggleExpand={handleToggleExpand}
                  />
                );
              })}
            </List>
          </Box>
        )}

        <Divider sx={{ my: 3 }} />

        <HallOfFame groupId={groupId || ''} />
      </PageContainer>
    </Box>
  );
};

const GroupLeagueItem = React.memo(function GroupLeagueItem({
  standing,
  position,
  positionStyle,
  isExpanded,
  onToggleExpand,
}: {
  standing: {
    id: string;
    userId: string;
    userName: string;
    userPhoto?: string;
    favoriteTeam?: string;
    level: number;
    points: number;
    gamesPlayed: number;
    wins: number;
    draws: number;
    losses: number;
    goalsScored: number;
    goalsConceded: number;
    goalDifference: number;
    mvpCount: number;
    isCurrentUser?: boolean;
  };
  position: number;
  positionStyle: { bgcolor: string; color: string };
  isExpanded: boolean;
  onToggleExpand: (id: string) => void;
}) {
  const theme = useTheme();
  const { t } = useTranslation();
  const winRate = standing.gamesPlayed > 0 ? Math.round((standing.wins / standing.gamesPlayed) * 100) : 0;

  const handleToggle = useCallback(
    (e: React.MouseEvent) => {
      e.stopPropagation();
      onToggleExpand(standing.id);
    },
    [onToggleExpand, standing.id]
  );

  return (
    <Card
      onClick={() => onToggleExpand(standing.id)}
      role="button"
      tabIndex={0}
      aria-expanded={isExpanded}
      aria-label={t('league.togglePlayerAria', { name: standing.userName })}
      onKeyDown={(e) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          onToggleExpand(standing.id);
        }
      }}
      sx={{
        mb: 1,
        cursor: 'pointer',
        bgcolor: standing.isCurrentUser
          ? (t) => alpha(t.palette.primary.main, 0.1)
          : 'background.paper',
        border: standing.isCurrentUser ? '2px solid' : '1px solid',
        borderColor: standing.isCurrentUser ? 'primary.main' : 'divider',
      }}
    >
      <CardContent sx={{ py: 1.5 }}>
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
          <Tooltip title={t('league.positionTooltipDefault', { position })} arrow placement="top">
            <Box
              sx={{
                width: 32,
                height: 32,
                borderRadius: '50%',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                fontWeight: 700,
                ...positionStyle,
              }}
            >
              {position >= 1 && position <= 3 ? <TrophyIcon fontSize="small" /> : position > 0 ? position : '—'}
            </Box>
          </Tooltip>

          <PlayerAvatar
            name={standing.userName}
            photoUrl={standing.userPhoto}
            size={48}
            level={standing.level}
          />

          <Box sx={{ flex: 1, minWidth: 0 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
              <Typography variant="subtitle1" fontWeight={600} noWrap>
                {standing.userName}
              </Typography>
              <TeamBadge teamId={standing.favoriteTeam} size={18} />
              {standing.isCurrentUser && <Chip label={t('common.you')} size="small" color="primary" />}
            </Box>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, flexWrap: 'wrap' }}>
              <Typography variant="caption" color="text.secondary">
                {standing.gamesPlayed}{t('league.gamesShort')}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {standing.wins}{t('league.winsShort')} {standing.draws}{t('league.drawsShort')}{' '}
                {standing.losses}{t('league.lossesShort')}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {standing.goalsScored}{t('league.goalsShort')}
              </Typography>
            </Box>
          </Box>

          <Box sx={{ textAlign: 'right', flexShrink: 0 }}>
            <Typography variant="h6" fontWeight={700} color="primary">
              {standing.points}
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {t('league.pointsShort')}
            </Typography>
          </Box>

          <IconButton
            onClick={handleToggle}
            aria-label={t(isExpanded ? 'league.collapsePlayerAria' : 'league.togglePlayerAria', {
              name: standing.userName,
            })}
          >
            {isExpanded ? <ExpandLessIcon /> : <ExpandMoreIcon />}
          </IconButton>
        </Box>

        <Collapse in={isExpanded}>
          <Divider sx={{ my: 1.5 }} />
          <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 1.5, textAlign: 'center' }}>
            <StatBox label={t('statistics.wins')} value={standing.wins} color={theme.palette.success.main} />
            <StatBox label={t('statistics.draws')} value={standing.draws} color={theme.palette.warning.main} />
            <StatBox label={t('statistics.losses')} value={standing.losses} color={theme.palette.error.main} />
            <StatBox label={t('league.goalsFor')} value={standing.goalsScored} color={theme.palette.primary.main} />
            <StatBox label={t('league.goalsAgainst')} value={standing.goalsConceded} color={theme.palette.error.main} />
            <StatBox label={t('league.saldo')} value={standing.goalDifference >= 0 ? `+${standing.goalDifference}` : standing.goalDifference} color={standing.goalDifference >= 0 ? theme.palette.success.main : theme.palette.error.main} />
            <StatBox label={t('statistics.winRate')} value={`${winRate}%`} color={theme.palette.info.main} />
            <StatBox label={t('league.mvpCount')} value={standing.mvpCount} color={theme.palette.secondary.main} />
          </Box>
        </Collapse>
      </CardContent>
    </Card>
  );
});

const StatBox = React.memo(function StatBox({
  label,
  value,
  color,
}: {
  label: string;
  value: string | number;
  color: string;
}) {
  return (
    <Box>
      <Typography variant="h6" fontWeight={700} sx={{ color }}>
        {value}
      </Typography>
      <Typography variant="caption" color="text.secondary">
        {label}
      </Typography>
    </Box>
  );
});

import { PageContainer } from '../../../components/common/PageContainer';
import React, { useState, useMemo, useEffect } from 'react';
import { useAuth } from '../../../contexts/AuthContext';
import {
  Box,
  Typography,
  Card,
  CardActionArea,
  CardContent,
  Avatar,
  LinearProgress,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Divider,
  Button,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogContentText,
  DialogActions,
  useTheme,
  useMediaQuery,
  alpha,
  Skeleton,
  Alert,
  CircularProgress,
  Chip,
} from '@mui/material';
import {
  EmojiEvents,
  MilitaryTech,
  LocalFireDepartment,
  Settings,
  Edit,
  Logout,
  SportsSoccer,
  TrendingUp,
  Timeline,
  Star,
  Shield,
  DirectionsRun,
  SportsKabaddi,
  ChevronRight,
  AdminPanelSettings,
  Stadium,
  BugReport,
  Dashboard,
} from '@mui/icons-material';
import { getLevelColor } from '../../../types/user';
import { getLevelBadgeImage, getLevelBadgeDescription, handleBadgeImageError } from '../../../utils/levelBadge';
import { getLocationsPath } from '../../../config/navItems';
import { getXpProgress, getLevelEntry } from '../../../types/gamification';
import { getEffectiveLevel, getExperiencePoints } from '../../../utils/xpAccounting';
import { useGamificationColors, useGamificationTextColors } from '../../../hooks/useGamificationColors';
import { iconSizes } from '../../../theme/iconSizes';
import { pageSpacing } from '../../../theme/pageTokens';
import { useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useToast } from '../../../contexts/ToastContext';
import { createLogger } from '../../../utils/logger';
import { useDocumentTitle } from '../../../hooks/useDocumentTitle';
import { TeamBadge } from '../../../components/team/TeamBadge';
import { useLookingForGameToday } from '../../../hooks/useLookingForGameToday';
import { isLookingForGameToday } from '../../../utils/lookingForGameToday';
import { useBadges } from '../../../hooks/useBadges';
import { getNearBadgeInsights, getNearLevelInsight } from '../../../utils/gamificationInsights';

const logger = createLogger('ProfileTab');

/** Nota de 0 a 5 com vírgula ("1,6"), como o resto do texto em pt-BR. */
function formatRating(value: number): string {
  return value.toLocaleString('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
}

// #2272: função pura movida para fora do componente — não precisa ser recriada
// a cada render.
function getInitials(name: string): string {
  const parts = name.trim().split(' ');
  if (parts.length >= 2) {
    return `${parts[0].charAt(0)}${parts[parts.length - 1].charAt(0)}`.toUpperCase();
  }
  return name.substring(0, 2).toUpperCase();
}

export function ProfileTab() {
  const { t } = useTranslation();
  useDocumentTitle(t('nav.profile'));
  const { user, firebaseUser, logout, loading, refreshUser } = useAuth();
  const navigate = useNavigate();
  const theme = useTheme();
  const gColors = useGamificationColors();
  const gTextColors = useGamificationTextColors();
  const isMobile = useMediaQuery(theme.breakpoints.down('sm'));
  const { showError, showSuccess } = useToast();
  const [logoutDialogOpen, setLogoutDialogOpen] = useState(false);
  const { setLookingForGameToday, loading: lookingForGameLoading } = useLookingForGameToday(firebaseUser?.uid);
  const lookingForGameToday = isLookingForGameToday(user);
  const { unlockedIds } = useBadges(user?.id);

  // Calcular progresso usando LevelTable (fonte única de verdade)
  const { currentXp, currentLevel, levelProgress, currentEntry, xpInLevel, xpNeededForNext } = useMemo(() => {
    const xpData = (user ?? {}) as unknown as Record<string, unknown>;
    const xp = getExperiencePoints(xpData);
    const level = getEffectiveLevel(xpData, xp);
    const entry = getLevelEntry(level);
    const next = level < 20 ? getLevelEntry(level + 1) : null;
    return {
      currentXp: xp,
      currentLevel: level,
      levelProgress: getXpProgress(xp) * 100,
      currentEntry: entry,
      xpInLevel: xp - entry.xpRequired,
      xpNeededForNext: next ? next.xpRequired - entry.xpRequired : 0,
    };
  }, [user]);
  const levelColor = getLevelColor(currentLevel, theme);
  const isDarkTheme = theme.palette.mode === 'dark';
  const profileHeaderBackground = isDarkTheme
    ? `linear-gradient(135deg, ${theme.palette.primary.main} 0%, ${theme.palette.primary.dark} 100%)`
    : `linear-gradient(135deg, ${theme.palette.surfaceBright} 0%, ${alpha(theme.palette.primary.light, 0.2)} 55%, ${alpha(theme.palette.primary.main, 0.12)} 100%)`;
  const profileHeaderTextColor = isDarkTheme
    ? theme.palette.primary.contrastText
    : theme.palette.text.primary;
  const profileHeaderMutedColor = isDarkTheme
    ? alpha(theme.palette.primary.contrastText, 0.85)
    : theme.palette.text.secondary;
  const profileLevelCardBg = isDarkTheme
    ? alpha(theme.palette.common.white, 0.15)
    : alpha(theme.palette.background.paper, 0.82);
  const profileLevelCardBorder = isDarkTheme
    ? alpha(theme.palette.common.white, 0.25)
    : alpha(theme.palette.primary.main, 0.16);
  const nearLevelInsight = useMemo(() => getNearLevelInsight(currentXp), [currentXp]);
  const nearBadgeInsights = useMemo(
    () => getNearBadgeInsights(user as unknown as Record<string, unknown>, unlockedIds),
    [user, unlockedIds],
  );

  const [animatedProgress, setAnimatedProgress] = useState(0);
  useEffect(() => {
    const timer = requestAnimationFrame(() => {
      setAnimatedProgress(levelProgress);
    });
    return () => cancelAnimationFrame(timer);
  }, [levelProgress]);

  const handleLogout = async () => {
    try {
      await logout();
      navigate('/login');
    } catch (error) {
      logger.error('Erro ao sair:', error);
      showError(t('profile.signOutError'));
    }
  };

  const handleLookingForGameToggle = async () => {
    const nextValue = !lookingForGameToday;
    try {
      await setLookingForGameToday(nextValue);
      await refreshUser();
      showSuccess(t(nextValue ? 'profile.lookingForGameEnabled' : 'profile.lookingForGameDisabled'));
    } catch (error) {
      logger.error('Erro ao atualizar disponibilidade de jogo:', error);
      showError(t('profile.lookingForGameError'));
    }
  };

  const isAdmin = user?.role === 'ADMIN';
  const isFieldOwner = user?.role === 'FIELD_OWNER';

  // Inclui a descoberta pública de quadras para PLAYER no mobile; donos e
  // admins recebem a mesma entrada, apontando para a gestão (#3737).
  const menuItems = useMemo(() => [
    { icon: <Timeline />, label: t('profile.starRoad'), onClick: () => navigate('/level-journey') },
    { icon: <MilitaryTech />, label: t('profile.badges'), onClick: () => navigate('/badges') },
    { icon: <TrendingUp />, label: t('profile.statistics'), onClick: () => navigate('/statistics') },
    {
      icon: <Stadium />,
      label: isAdmin || isFieldOwner ? t('profile.adminMenu.manageFields') : t('nav.locations'),
      onClick: () => navigate(getLocationsPath(user?.role)),
    },
    { icon: <Settings />, label: t('profile.settings'), onClick: () => navigate('/settings') },
  ], [isAdmin, isFieldOwner, navigate, t, user?.role]);

  // Memoizado: recriado apenas quando role do usuário muda
  const adminMenuItems = useMemo<Array<{ icon: React.ReactNode; label: string; onClick: () => void }>>(() => {
    const items: Array<{ icon: React.ReactNode; label: string; onClick: () => void }> = [];
    if (isFieldOwner) {
      items.push({
        icon: <Dashboard />,
        label: t('profile.adminMenu.ownerDashboard'),
        onClick: () => navigate('/owner/dashboard'),
      });
    }
    if (isAdmin) {
      items.push({
        icon: <AdminPanelSettings />,
        label: t('profile.manageUsers'),
        onClick: () => navigate('/admin/users'),
      });
      items.push({
        icon: <BugReport />,
        label: t('profile.adminMenu.feedbackOperations'),
        onClick: () => navigate('/admin/feedback'),
      });
      items.push({
        icon: <EmojiEvents />,
        label: t('profile.adminMenu.gameReview'),
        onClick: () => navigate('/admin/game-reviews'),
      });
      items.push({
        icon: <EmojiEvents />,
        label: t('profile.leagueSettings'),
        onClick: () => navigate('/settings/gamification'),
      });
      items.push({
        icon: <BugReport />,
        label: t('profile.adminMenu.devTools'),
        onClick: () => navigate('/dev'),
      });
    }
    return items;
  }, [isAdmin, isFieldOwner, navigate, t]);

  // Memoizado: recriado apenas quando ratings do usuário ou tema mudam
  const positionRatings = useMemo(() => [
    { icon: <SportsSoccer fontSize="small" />, label: t('profile.positionStriker'), value: user?.strikerRating || 0, autoValue: user?.autoStrikerRating || 0, color: theme.palette.error.main },
    { icon: <DirectionsRun fontSize="small" />, label: t('profile.positionMidfielder'), value: user?.midRating || 0, autoValue: user?.autoMidRating || 0, color: theme.palette.warning.main },
    { icon: <Shield fontSize="small" />, label: t('profile.positionDefender'), value: user?.defenderRating || 0, autoValue: user?.autoDefenderRating || 0, color: theme.palette.info.main },
    { icon: <SportsKabaddi fontSize="small" />, label: t('profile.positionGoalkeeper'), value: user?.gkRating || 0, autoValue: user?.autoGkRating || 0, color: theme.palette.success.main },
  ], [user?.strikerRating, user?.midRating, user?.defenderRating, user?.gkRating, user?.autoStrikerRating, user?.autoMidRating, user?.autoDefenderRating, user?.autoGkRating, theme.palette, t]);

  if (loading) {
    return (
      <Box sx={{ pb: pageSpacing.pagePaddingBottom }}>
        <Box
          sx={{
            background: profileHeaderBackground,
            pt: 2,
            pb: 6,
            px: 2,
            textAlign: 'center',
          }}
        >
          <Skeleton variant="circular" width={100} height={100} sx={{ mx: 'auto', bgcolor: alpha(theme.palette.common.white, 0.2) }} />
          <Skeleton variant="text" width={200} height={40} sx={{ mx: 'auto', mt: 2, bgcolor: alpha(theme.palette.common.white, 0.2) }} />
          <Skeleton variant="text" width={150} height={24} sx={{ mx: 'auto', mt: 0.5, bgcolor: alpha(theme.palette.common.white, 0.2) }} />
        </Box>
        <Box sx={{ px: 2, mt: -3, display: 'flex', gap: 2 }}>
          {[1, 2, 3].map((i) => (
            <Skeleton key={i} variant="rectangular" height={90} sx={{ flex: 1, borderRadius: 3 }} />
          ))}
        </Box>
        <Box sx={{ px: 2, mt: 2 }}>
          <Skeleton variant="rectangular" height={200} sx={{ borderRadius: 3 }} />
        </Box>
        <Box sx={{ px: 2, mt: 2 }}>
          <Skeleton variant="rectangular" height={120} sx={{ borderRadius: 3 }} />
        </Box>
        <Box sx={{ px: 2, mt: 2 }}>
          <Skeleton variant="rectangular" height={180} sx={{ borderRadius: 3 }} />
        </Box>
      </Box>
    );
  }

  if (!firebaseUser && !loading) {
    return (
      <Box sx={{ pb: pageSpacing.pagePaddingBottom, px: pageSpacing.pagePadding, pt: 4, textAlign: 'center' }}>
        <Alert
          severity="warning"
          sx={{ mb: 2 }}
        >
          {t('profile.signInPrompt')}
        </Alert>
        <Button variant="contained" onClick={() => navigate('/login')} sx={{ borderRadius: 3 }}>
          {t('profile.goToLogin')}
        </Button>
      </Box>
    );
  }

  if (firebaseUser && !user && !loading) {
    return (
      <Box sx={{ pb: pageSpacing.pagePaddingBottom, px: pageSpacing.pagePadding, pt: 4 }}>
        <Alert
          severity="error"
          action={
            <Button color="inherit" size="small" onClick={() => refreshUser()}>
              {t('common.retry')}
            </Button>
          }
        >
          {t('profile.loadErrorSimple')}
        </Alert>
      </Box>
    );
  }

  return (
    <PageContainer maxWidth="dashboard" sx={{ pt: { xs: 2, md: 2.5 } }}>
      {/* Profile Hero 2027 — Horizontal 2 zonas no desktop, centrado no mobile */}
      <Card
        sx={{
          mb: 2.5,
          borderRadius: 4,
          overflow: 'hidden',
          background: profileHeaderBackground,
          border: `1px solid ${alpha(theme.palette.primary.main, isDarkTheme ? 0.28 : 0.16)}`,
        }}
      >
        <CardContent sx={{ p: { xs: 2.5, sm: 3 } }}>
          <Box
            sx={{
              display: 'grid',
              gridTemplateColumns: { xs: '1fr', md: 'minmax(0, 1.35fr) minmax(260px, 340px)' },
              gap: { xs: 2.5, md: 3 },
              alignItems: 'center',
            }}
          >
            {/* Identidade */}
            <Box
              sx={{
                display: 'flex',
                flexDirection: { xs: 'column', sm: 'row' },
                alignItems: 'center',
                gap: 2.5,
                textAlign: { xs: 'center', sm: 'left' },
                minWidth: 0,
              }}
            >
              <Box sx={{ position: 'relative', flexShrink: 0 }}>
                <Avatar
                  src={user?.photoUrl}
                  alt={user?.name || t('settings.defaultUserName')}
                  slotProps={{ img: { loading: 'lazy' } }}
                  sx={{
                    width: { xs: 88, sm: 92 },
                    height: { xs: 88, sm: 92 },
                    bgcolor: 'background.paper',
                    color: 'primary.main',
                    fontSize: '2.25rem',
                    fontWeight: 'bold',
                    border: '3px solid',
                    borderColor: 'background.paper',
                    boxShadow: `0 6px 18px ${alpha(theme.palette.common.black, 0.18)}`,
                  }}
                >
                  {user?.name ? getInitials(user.name) : '?'}
                </Avatar>

                <Box
                  sx={{
                    position: 'absolute',
                    bottom: -6,
                    right: -6,
                    width: 40,
                    height: 40,
                    filter: `drop-shadow(0 2px 6px ${alpha(levelColor, 0.5)})`,
                  }}
                >
                  <Box
                    component="img"
                    src={getLevelBadgeImage(currentLevel)}
                    onError={handleBadgeImageError}
                    loading="lazy"
                    decoding="async"
                    alt={getLevelBadgeDescription(currentLevel, currentEntry.name)}
                    sx={{ width: '100%', height: '100%', objectFit: 'contain' }}
                  />
                </Box>
              </Box>

              <Box sx={{ flex: 1, minWidth: 0 }}>
                <Box
                  sx={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: { xs: 'center', sm: 'flex-start' },
                    gap: 1,
                    flexWrap: 'wrap',
                  }}
                >
                  <Typography
                    variant="h5"
                    fontWeight={800}
                    sx={{
                      color: profileHeaderTextColor,
                      letterSpacing: '-0.02em',
                      fontSize: { xs: '1.35rem', sm: '1.6rem' },
                    }}
                  >
                    {user?.name || 'Jogador'}
                  </Typography>
                  <TeamBadge teamId={user?.favoriteTeam} size={26} />
                </Box>

                {user?.nickname && (
                  <Typography variant="body2" sx={{ color: profileHeaderMutedColor, fontWeight: 500 }}>
                    "{user.nickname}"
                  </Typography>
                )}

                <Typography variant="body2" noWrap sx={{ color: profileHeaderMutedColor, mt: 0.25 }}>
                  {user?.email}
                </Typography>

                <Button
                  variant="contained"
                  size="small"
                  startIcon={<Edit />}
                  onClick={() => navigate('/profile/edit')}
                  sx={{
                    mt: 1.75,
                    minHeight: 40,
                    px: 2.5,
                    borderRadius: 999,
                    bgcolor: 'background.paper',
                    color: 'primary.main',
                    '&:hover': {
                      bgcolor: (buttonTheme) => buttonTheme.palette.mode === 'dark'
                        ? buttonTheme.palette.background.default
                        : buttonTheme.palette.grey[100],
                    },
                  }}
                >
                  {t('profile.editProfile')}
                </Button>
              </Box>
            </Box>

            {/* Level Card */}
            <Card
              sx={{
                borderRadius: 3,
                bgcolor: profileLevelCardBg,
                border: '1px solid',
                borderColor: profileLevelCardBorder,
                backdropFilter: 'blur(8px)',
                boxShadow: 'none',
                color: profileHeaderTextColor,
              }}
            >
              <CardActionArea
                onClick={() => navigate('/level-journey')}
                aria-label={t('profile.viewLevelJourneyAria', { level: currentLevel })}
                sx={{ borderRadius: 'inherit', color: 'inherit' }}
              >
                <CardContent sx={{ p: 2 }}>
                  <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', mb: 1 }}>
                    <Typography variant="subtitle2" fontWeight={700} sx={{ color: profileHeaderTextColor }}>
                      {t('profile.level')} {currentLevel}
                    </Typography>
                    <Typography variant="caption" fontWeight={700} sx={{ color: profileHeaderMutedColor }}>
                      {currentEntry.name}
                    </Typography>
                  </Box>

                  <LinearProgress
                    variant="determinate"
                    value={animatedProgress}
                    aria-label={t('profile.levelProgressAria')}
                    sx={{
                      height: 8,
                      borderRadius: 4,
                      bgcolor: alpha(profileHeaderTextColor, 0.14),
                      '& .MuiLinearProgress-bar': {
                        borderRadius: 4,
                        background: `linear-gradient(90deg, ${levelColor}, ${alpha(levelColor, 0.75)})`,
                        transition: 'transform 1s ease-in-out',
                      },
                    }}
                  />

                  <Typography
                    variant="caption"
                    fontWeight={600}
                    sx={{ display: 'block', mt: 1, color: profileHeaderMutedColor }}
                  >
                    {currentLevel >= 20
                      ? t('player.card.maxLevel')
                      : `${Math.max(0, xpInLevel)} / ${xpNeededForNext} XP`}
                  </Typography>
                </CardContent>
              </CardActionArea>
            </Card>
          </Box>
        </CardContent>
      </Card>

      {/* Bento 2 colunas no desktop, vertical fluido no mobile */}
      <Box
        sx={{
          display: 'grid',
          gridTemplateColumns: { xs: '1fr', lg: 'minmax(0, 1.35fr) minmax(0, 0.95fr)' },
          gap: 2.5,
          alignItems: 'start',
        }}
      >
        {/* Coluna esquerda: Stats + Disponibilidade + Streak + Insights + Ratings */}
        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2.5, minWidth: 0 }}>
          {/* Stats Cards */}
          <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(3, minmax(0, 1fr))', gap: { xs: 1.25, sm: 2 } }}>
            {[
              { icon: <SportsSoccer fontSize="small" />, color: theme.palette.primary.main, value: user?.totalGames || 0, label: t('profile.games') },
              { icon: <EmojiEvents fontSize="small" />, color: theme.palette.warning.main, value: user?.totalGoals || 0, label: t('profile.goals') },
              { icon: <Star fontSize="small" />, color: theme.palette.secondary.main, value: user?.mvpCount || 0, label: t('profile.mvps') },
            ].map((stat) => (
              <Card key={stat.label} sx={{ borderRadius: 3.5 }}>
                <CardContent sx={{ textAlign: 'center', p: { xs: 1.5, sm: 2 } }}>
                  <Box
                    sx={{
                      width: 36,
                      height: 36,
                      borderRadius: 2.25,
                      mx: 'auto',
                      mb: 1,
                      display: 'grid',
                      placeItems: 'center',
                      bgcolor: alpha(stat.color, theme.palette.mode === 'dark' ? 0.18 : 0.1),
                      color: stat.color,
                    }}
                  >
                    {stat.icon}
                  </Box>
                  <Typography
                    variant="h5"
                    fontWeight={800}
                    noWrap
                    sx={{ fontSize: { xs: '1.25rem', sm: '1.5rem' }, fontVariantNumeric: 'tabular-nums' }}
                  >
                    {stat.value}
                  </Typography>
                  <Typography variant="caption" color="text.secondary" fontWeight={600}>
                    {stat.label}
                  </Typography>
                </CardContent>
              </Card>
            ))}
          </Box>

          <Card sx={{ borderRadius: 3.5 }}>
            <CardContent sx={{ p: { xs: 2, sm: 2.5 }, display: 'flex', alignItems: { xs: 'stretch', sm: 'center' }, justifyContent: 'space-between', gap: 2, flexDirection: { xs: 'column', sm: 'row' } }}>
              <Box sx={{ minWidth: 0 }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap', mb: 0.5 }}>
                  <Typography variant="subtitle2" fontWeight={700}>
                    {t('profile.lookingForGameTitle')}
                  </Typography>
                  <Chip
                    size="small"
                    color={lookingForGameToday ? 'success' : 'default'}
                    label={t(lookingForGameToday ? 'profile.lookingForGameActive' : 'profile.lookingForGameInactive')}
                  />
                </Box>
                <Typography variant="body2" color="text.secondary">
                  {t(lookingForGameToday ? 'profile.lookingForGameActiveDescription' : 'profile.lookingForGameDescription')}
                </Typography>
              </Box>
              <Button
                variant={lookingForGameToday ? 'outlined' : 'contained'}
                color={lookingForGameToday ? 'inherit' : 'success'}
                disabled={lookingForGameLoading}
                onClick={handleLookingForGameToggle}
                startIcon={lookingForGameLoading ? <CircularProgress size={18} color="inherit" /> : <SportsSoccer />}
                sx={{ borderRadius: 999, px: 2.5, flexShrink: 0 }}
              >
                {t(lookingForGameToday ? 'profile.lookingForGameDisable' : 'profile.lookingForGameEnable')}
              </Button>
            </CardContent>
          </Card>

          {/* Streak Card */}
          {(user?.currentStreak || 0) > 0 && (
            <Card
              sx={{
                borderRadius: 3.5,
                background: `linear-gradient(135deg, ${alpha(gColors.streak, 0.12)}, ${alpha(gColors.streak, 0.04)})`,
                border: `1px solid ${alpha(gColors.streak, 0.25)}`,
              }}
            >
              <CardContent sx={{ display: 'flex', alignItems: 'center', gap: 2, p: { xs: 2, sm: 2.5 } }}>
                <LocalFireDepartment sx={{ fontSize: iconSizes.xl, color: gTextColors.streak }} />
                <Box>
                  <Typography variant="subtitle1" fontWeight="bold">
                    {t('profile.streakActive', { count: user?.currentStreak || 0 })}
                  </Typography>
                  <Typography variant="caption" color="text.secondary">
                    {t('profile.streakRecord', { count: user?.bestStreak || 0 })}
                  </Typography>
                </Box>
              </CardContent>
            </Card>
          )}

          {(nearLevelInsight || nearBadgeInsights.length > 0) && (
            <Card sx={{ borderRadius: 3.5 }}>
              <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
                <Typography variant="subtitle2" fontWeight={700} sx={{ mb: 1.5 }}>
                  {t('profile.gamificationFocus')}
                </Typography>
                {nearLevelInsight && (
                  <Alert severity="warning" sx={{ mb: nearBadgeInsights.length > 0 ? 1.5 : 0, borderRadius: 2.5 }}>
                    {t('profile.nearLevelHint', {
                      xp: nearLevelInsight.remainingXp.toLocaleString('pt-BR'),
                      level: nearLevelInsight.level,
                      levelName: nearLevelInsight.levelName,
                    })}
                  </Alert>
                )}
                {nearBadgeInsights.map((insight) => (
                  <Alert key={insight.badgeId} severity="info" sx={{ mb: 1, borderRadius: 2.5 }}>
                    {t('profile.nearBadgeHint', {
                      count: insight.remaining,
                      badge: insight.badge.name,
                      current: insight.currentValue,
                      target: insight.threshold,
                    })}
                  </Alert>
                ))}
              </CardContent>
            </Card>
          )}

          {/* Ratings por Posição — Grade 2x2 no sm+ */}
          <Card sx={{ borderRadius: 3.5 }}>
            <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
              <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', mb: 2 }}>
                <Typography variant="subtitle1" fontWeight={700} sx={{ letterSpacing: '-0.01em' }}>
                  {t('profile.skillsByPosition')}
                </Typography>
                <Typography variant="caption" color="text.secondary">
                  {t('profile.scaleLabel')}
                </Typography>
              </Box>
              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, minmax(0, 1fr))' },
                  gap: 1.5,
                }}
              >
                {positionRatings.map((pos) => (
                  <Box
                    key={pos.label}
                    sx={{
                      p: 1.5,
                      borderRadius: 2.5,
                      bgcolor: theme.palette.mode === 'light' ? theme.palette.surfaceContainerLow : 'action.hover',
                      border: 1,
                      borderColor: 'divider',
                    }}
                  >
                    <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', mb: 0.75 }}>
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                        <Box sx={{ color: pos.color, display: 'flex' }}>{pos.icon}</Box>
                        <Typography variant="body2" fontWeight={600}>{pos.label}</Typography>
                      </Box>
                      <Typography variant="body2" fontWeight={800} sx={{ color: pos.color, fontVariantNumeric: 'tabular-nums' }}>
                        {formatRating(pos.value)}
                      </Typography>
                    </Box>
                    <LinearProgress
                      variant="determinate"
                      value={Math.min(100, Math.max(0, (pos.value / 5) * 100))}
                      aria-label={`${pos.label}: ${formatRating(pos.value)}`}
                      sx={{
                        height: 6,
                        borderRadius: 3,
                        bgcolor: alpha(pos.color, 0.14),
                        '& .MuiLinearProgress-bar': {
                          borderRadius: 3,
                          bgcolor: pos.color,
                        },
                      }}
                    />
                    {pos.autoValue > 0 && (
                      <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.5 }}>
                        {t('profile.autoRatingValue', { value: formatRating(pos.autoValue) })}
                      </Typography>
                    )}
                  </Box>
                ))}
              </Box>
              {positionRatings.some((pos) => pos.autoValue > 0) && (
                <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 1.5 }}>
                  {t('profile.autoRatingExplain')}
                </Typography>
              )}
            </CardContent>
          </Card>
        </Box>

        {/* Coluna direita: Atalhos do perfil + Administração + Sair */}
        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2.5, minWidth: 0 }}>
          <Card sx={{ borderRadius: 3.5, overflow: 'hidden' }}>
            <List disablePadding aria-label={t('a11y.profileMenu')}>
              {menuItems.map((item, index) => (
                <React.Fragment key={item.label}>
                  {index > 0 && <Divider component="li" sx={{ ml: 7.5 }} />}
                  <ListItemButton onClick={item.onClick} aria-label={item.label} sx={{ py: 1.5, px: 2, gap: 1.5 }}>
                    <ListItemIcon sx={{ minWidth: 36 }}>
                      <Box
                        sx={{
                          width: 36,
                          height: 36,
                          borderRadius: 2.25,
                          display: 'grid',
                          placeItems: 'center',
                          bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.18 : 0.1),
                          color: 'primary.main',
                        }}
                      >
                        {item.icon}
                      </Box>
                    </ListItemIcon>
                    <ListItemText primary={item.label} primaryTypographyProps={{ fontWeight: 600 }} />
                    <ChevronRight sx={{ color: 'text.disabled' }} fontSize="small" />
                  </ListItemButton>
                </React.Fragment>
              ))}
            </List>
          </Card>

          {adminMenuItems.length > 0 && (
            <Box>
              <Typography
                variant="overline"
                sx={{ color: 'text.secondary', pl: 1, fontWeight: 700, letterSpacing: '0.08em' }}
              >
                Administração
              </Typography>
              <Card sx={{ mt: 0.75, borderRadius: 3.5, overflow: 'hidden' }}>
                <List disablePadding aria-label={t('a11y.adminMenu')}>
                  {adminMenuItems.map((item, index) => (
                    <React.Fragment key={item.label}>
                      {index > 0 && <Divider component="li" sx={{ ml: 7.5 }} />}
                      <ListItemButton onClick={item.onClick} aria-label={item.label} sx={{ py: 1.4, px: 2, gap: 1.5 }}>
                        <ListItemIcon sx={{ minWidth: 36 }}>
                          <Box
                            sx={{
                              width: 36,
                              height: 36,
                              borderRadius: 2.25,
                              display: 'grid',
                              placeItems: 'center',
                              bgcolor: alpha(theme.palette.secondary.main, theme.palette.mode === 'dark' ? 0.18 : 0.1),
                              color: 'secondary.main',
                            }}
                          >
                            {item.icon}
                          </Box>
                        </ListItemIcon>
                        <ListItemText primary={item.label} primaryTypographyProps={{ fontWeight: 600 }} />
                        <ChevronRight sx={{ color: 'text.disabled' }} fontSize="small" />
                      </ListItemButton>
                    </React.Fragment>
                  ))}
                </List>
              </Card>
            </Box>
          )}

          <Button
            variant="outlined"
            color="error"
            startIcon={<Logout />}
            fullWidth
            onClick={() => setLogoutDialogOpen(true)}
            sx={{ borderRadius: 999, minHeight: 44 }}
          >
            {t('nav.logout')}
          </Button>
        </Box>
      </Box>

      {/* Logout Confirmation Dialog */}
      <Dialog
        open={logoutDialogOpen}
        onClose={() => setLogoutDialogOpen(false)}
        fullScreen={isMobile}
        fullWidth
        maxWidth="sm"
        aria-labelledby="logout-dialog-title"
      >
        <DialogTitle id="logout-dialog-title">{t('profile.logoutTitle')}</DialogTitle>
        <DialogContent>
          <DialogContentText>
            {t('profile.logoutMessage')}
          </DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setLogoutDialogOpen(false)}>{t('common.cancel')}</Button>
          <Button onClick={handleLogout} color="error" variant="contained">
            {t('nav.logout')}
          </Button>
        </DialogActions>
      </Dialog>
    </PageContainer>
  );
}

import React, { useState, useMemo, useEffect, useCallback } from 'react';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import { useTranslation } from 'react-i18next';
import { useReducedMotion } from '../../hooks/useReducedMotion';
import {
  Box,
  Typography,
  Card,
  CardContent,
  IconButton,
  Button,
  Chip,
  Dialog,
  DialogContent,
  DialogTitle,
  useTheme,
  alpha,
  Tooltip,
  LinearProgress,
  Tabs,
  Tab,
} from '@mui/material';
import {
  Lock as LockIcon,
  WorkspacePremium as BadgeIcon,
  Close as CloseIcon,
  GridView as GridViewIcon,
  SportsSoccer as SportsSoccerIcon,
  LocalFireDepartment as FireIcon,
  EmojiEvents as TrophyIcon,
  Handshake as HandshakeIcon,
  Star as StarIcon,
  EventAvailable as EventAvailableIcon,
  Groups as GroupsIcon,
  MilitaryTech as MilitaryTechIcon,
  SportsHandball as SportsHandballIcon,
} from '@mui/icons-material';
import Grid from '@mui/material/Unstable_Grid2';
import { gridLayout } from '../../theme/pageTokens';
import { useQueryClient } from '@tanstack/react-query';
import { useAuth } from '../../contexts/AuthContext';
import { useBadges } from '../../hooks/useBadges';
import { LoadingState } from '../../components/common/GameCard';
import { ErrorState } from '../../components/common/ErrorState';
import { BADGE_DEFINITIONS, getDynamicBadgeDefinition, BadgeDefinition } from '../../types/gamification';
import { rarityLabel } from '../../utils/rarityLabel';
import { rarityColors, rarityColorsDark, getPrimaryOnTint } from '../../theme';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { PageContainer } from '../../components/common/PageContainer';
import { ScreenHeader } from '../../components/common/ScreenHeader';

const ALL_CATEGORIES = ['all', ...new Set(BADGE_DEFINITIONS.map((b) => b.category))] as const;
type CategoryFilter = (typeof ALL_CATEGORIES)[number];


const CATEGORY_ICONS: Record<CategoryFilter, React.ReactElement> = {
  all: <GridViewIcon fontSize="small" />,
  participation: <SportsSoccerIcon fontSize="small" />,
  streak: <FireIcon fontSize="small" />,
  mvp: <TrophyIcon fontSize="small" />,
  goals: <SportsSoccerIcon fontSize="small" />,
  assists: <HandshakeIcon fontSize="small" />,
  wins: <TrophyIcon fontSize="small" />,
  performance: <StarIcon fontSize="small" />,
  presence: <EventAvailableIcon fontSize="small" />,
  community: <GroupsIcon fontSize="small" />,
  level: <MilitaryTechIcon fontSize="small" />,
  saves: <SportsHandballIcon fontSize="small" />,
};

export const BadgesScreen: React.FC = () => {
  const { t } = useTranslation();
  useDocumentTitle(t('badges.title'));
  const goBack = useNavigateBack();
  const theme = useTheme();
  const { user } = useAuth();
  const queryClient = useQueryClient();

  const { unlockedIds, loading, error } = useBadges(user?.id);
  const rarityMap = theme.palette.mode === 'dark' ? rarityColorsDark : rarityColors;
  const [selectedCategory, setSelectedCategory] = useState<CategoryFilter>('all');
  const [detailBadge, setDetailBadge] = useState<BadgeDefinition | null>(null);

  // Rótulos de categoria traduzidos — recalcula quando o idioma muda.
  const categoryLabels = useMemo<Record<CategoryFilter, string>>(() => ({
    all: t('badges.categories.all'),
    participation: t('badges.categories.participation'),
    streak: t('badges.categories.streak'),
    mvp: t('badges.categories.mvp'),
    goals: t('badges.categories.goals'),
    assists: t('badges.categories.assists'),
    wins: t('badges.categories.wins'),
    performance: t('badges.categories.performance'),
    presence: t('badges.categories.presence'),
    community: t('badges.categories.community'),
    level: t('badges.categories.level'),
    saves: t('badges.categories.saves'),
  }), [t]);

  const filteredBadges = useMemo(() => {
    // FIX #4138: badges dinâmicas (mito_rodada_*/mvp_liga_*) desbloqueadas
    // pelo usuário entram na grade mesmo sem estar no catálogo estático.
    const dynamic = Array.from(unlockedIds)
      .map((id) => getDynamicBadgeDefinition(id))
      .filter((d): d is BadgeDefinition => d !== null);
    const all = [...BADGE_DEFINITIONS, ...dynamic];
    if (selectedCategory === 'all') return all;
    return all.filter((b) => b.category === selectedCategory);
  }, [selectedCategory, unlockedIds]);

  // Conta apenas badges do catálogo estático: badges dinâmicas (mito_rodada_*,
  // mvp_liga_*) não entram no denominador, então não podem inflar o numerador.
  const staticUnlockedCount = useMemo(
    () => BADGE_DEFINITIONS.reduce((acc, b) => acc + (unlockedIds.has(b.id) ? 1 : 0), 0),
    [unlockedIds],
  );

  const progress = useMemo(() => (
    BADGE_DEFINITIONS.length > 0
      ? Math.min(100, Math.max(0, Math.round((staticUnlockedCount / BADGE_DEFINITIONS.length) * 100)))
      : 0
  ), [staticUnlockedCount]);

  // Estilos por raridade memoizados: referência estável p/ React.memo(BadgeItem).
  const rarityStyles = useMemo(() => {
    const styles: Record<string, { border: string; boxShadow: string }> = {};
    for (const key of Object.keys(rarityMap)) {
      const color = rarityMap[key] ?? rarityMap.COMUM;
      styles[key] = {
        border: `2px solid ${color}`,
        boxShadow: `0 0 10px ${alpha(color, 0.3)}`,
      };
    }
    return styles;
  }, [rarityMap]);

  const handleSelectBadge = useCallback((badge: BadgeDefinition) => setDetailBadge(badge), []);
  const handleCloseDetail = useCallback(() => setDetailBadge(null), []);
  const handleRetry = useCallback(
    () => { void queryClient.invalidateQueries({ queryKey: ['badges', user?.id] }); },
    [queryClient, user?.id],
  );

  return (
    <Box>
      <ScreenHeader title={t('badges.title')} maxWidth="dashboard" onBack={goBack} />

      <PageContainer maxWidth="dashboard">
        {error ? (
          <ErrorState
            message={t('feedback.badges.loadError')}
            onRetry={handleRetry}
          />
        ) : (
          <>
            <Card sx={{ mb: 2, bgcolor: alpha(theme.palette.primary.main, 0.1) }}>
              <CardContent>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                  <BadgeIcon color="primary" sx={{ fontSize: 40 }} />
                  <Box sx={{ flex: 1 }}>
                    <Typography variant="h5" fontWeight={700}>
                      {staticUnlockedCount} / {BADGE_DEFINITIONS.length}
                    </Typography>
                    <Typography variant="body2" color="text.secondary">
                      {t('badges.unlockedCount')}
                    </Typography>
                    <LinearProgress
                      variant="determinate"
                      value={progress}
                      aria-label={t('badges.unlockedCount')}
                      sx={{ mt: 1, height: 6, borderRadius: 3, bgcolor: alpha(theme.palette.primary.main, 0.15) }}
                    />
                    <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
                      {t('badges.progressComplete', { progress })}
                    </Typography>
                  </Box>
                </Box>
              </CardContent>
            </Card>

            <Tabs
              value={selectedCategory}
              onChange={(_e, val) => setSelectedCategory(val)}
              variant="scrollable"
              scrollButtons="auto"
              sx={{ mb: 2 }}
            >
              {ALL_CATEGORIES.map((cat) => (
                <Tab
                  key={cat}
                  value={cat}
                  icon={CATEGORY_ICONS[cat]}
                  iconPosition="start"
                  label={categoryLabels[cat]}
                  sx={{ textTransform: 'none', minWidth: 'auto' }}
                />
              ))}
            </Tabs>

            {loading ? (
              <LoadingState shimmerCount={8} itemType="CARD" />
            ) : (
              <Grid container spacing={2}>
                {filteredBadges.map((badge) => (
                  <Grid {...gridLayout.cards} key={badge.id}>
                    <BadgeItem
                      badge={badge}
                      isUnlocked={unlockedIds.has(badge.id)}
                      rarityStyle={rarityStyles[badge.rarity] ?? rarityStyles.COMUM}
                      rarityMap={rarityMap}
                      onSelect={handleSelectBadge}
                    />
                  </Grid>
                ))}
              </Grid>
            )}
          </>
        )}
      </PageContainer>

      <BadgeDetailDialog
        badge={detailBadge}
        isUnlocked={detailBadge ? unlockedIds.has(detailBadge.id) : false}
        onClose={handleCloseDetail}
        rarityMap={rarityMap}
      />
    </Box>
  );
};

const BadgeItem = React.memo(function BadgeItem({
  badge,
  isUnlocked,
  rarityStyle,
  rarityMap,
  onSelect,
}: {
  badge: BadgeDefinition;
  isUnlocked: boolean;
  rarityStyle: { border: string; boxShadow: string };
  rarityMap: Record<string, string>;
  onSelect: (badge: BadgeDefinition) => void;
}) {
  const { t } = useTranslation();
  const onClick = useCallback(() => onSelect(badge), [onSelect, badge]);
  return (
    <Tooltip title={isUnlocked ? t('badges.clickForDetails') : badge.requirement}>
      <Card
        onClick={onClick}
        role="button"
        tabIndex={0}
        aria-label={isUnlocked ? `${badge.name}. ${t('badges.clickForDetails')}` : `${badge.name}. ${badge.requirement}`}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            onClick();
          }
        }}
        sx={{
          height: '100%',
          // #4050: opacity removida — o card bloqueado é INTERATIVO (click +
          // teclado + aria-label) e a opacidade 0.5 multiplicava o contraste do
          // nome/chip de raridade para 2.07-4.48:1 (AA pede 4.5). O estado
          // "bloqueado" já é sinalizado pelo grayscale do ícone (:250) +
          // LockIcon + aria-label.
          ...rarityStyle,
          cursor: 'pointer',
          transition: (t) => t.transitions.create('transform', { duration: t.transitions.duration.shorter }),
          '&:hover': { transform: 'scale(1.04)' },
        }}
      >
        <CardContent sx={{ textAlign: 'center', py: 2 }}>
          <Box
            sx={{
              width: 60,
              height: 60,
              borderRadius: '50%',
              bgcolor: alpha(rarityMap[badge.rarity] ?? rarityMap.COMUM, 0.1),
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              mx: 'auto',
              mb: 1,
              fontSize: 32,
              filter: isUnlocked ? 'none' : 'grayscale(100%)',
            }}
          >
            {isUnlocked ? badge.icon : <LockIcon />}
          </Box>
          <Typography variant="subtitle2" fontWeight={600} noWrap>
            {badge.name}
          </Typography>
          <Chip
            label={rarityLabel(badge.rarity)}
            size="small"
            sx={{
              mt: 0.5,
              bgcolor: alpha(rarityMap[badge.rarity] ?? rarityMap.COMUM, 0.1),
              color: rarityMap[badge.rarity] ?? rarityMap.COMUM,
              fontSize: '0.75rem',
              height: 20,
            }}
          />
          {isUnlocked && (
            <Typography variant="caption" color="success.main" sx={{ display: 'block', mt: 0.5 }}>
              +{badge.xpReward} XP
            </Typography>
          )}
        </CardContent>
      </Card>
    </Tooltip>
  );
});

function BadgeDetailDialog({
  badge,
  isUnlocked,
  onClose,
  rarityMap,
}: {
  badge: BadgeDefinition | null;
  isUnlocked: boolean;
  onClose: () => void;
  rarityMap: Record<string, string>;
}) {
  const theme = useTheme();
  const { t } = useTranslation();
  const reduceMotion = useReducedMotion();
  const badgeId = badge?.id;

  // #2724: motion de celebração ao desbloquear/abrir detalhe de badge conquistada.
  // Respeita prefers-reduced-motion. Hooks declarados antes de qualquer early return.
  useEffect(() => {
    if (!badgeId || !isUnlocked || reduceMotion) return;
    let cancelled = false;
    import('canvas-confetti')
      .then(({ default: confetti }) => {
        if (cancelled) return;
        confetti({
          particleCount: 80,
          spread: 60,
          origin: { y: 0.4 },
          disableForReducedMotion: true,
        });
      })
      .catch(() => {
        // Confetti é opcional; erro ao carregar chunk não afeta a exibição
      });
    return () => {
      cancelled = true;
    };
  }, [badgeId, isUnlocked, reduceMotion]);

  if (!badge) return null;

  const rarityColor = rarityMap[badge.rarity] ?? rarityMap.COMUM;
  const titleId = 'badge-dialog-title';
  const descriptionId = 'badge-dialog-description';

  return (
    <Dialog
      open={true}
      onClose={onClose}
      maxWidth="xs"
      fullWidth
      aria-labelledby={titleId}
      aria-describedby={descriptionId}
    >
      <DialogTitle component="div" sx={{ textAlign: 'right', p: 1 }}>
        <IconButton onClick={onClose} aria-label={t('common.close')}>
          <CloseIcon aria-hidden="true" />
        </IconButton>
      </DialogTitle>
      <DialogContent sx={{ textAlign: 'center', pb: 4, pt: 0 }}>
        <Box
          sx={{
            width: 100,
            height: 100,
            borderRadius: '50%',
            border: `4px solid ${rarityColor}`,
            boxShadow: `0 0 20px ${alpha(rarityColor, 0.4)}`,
            bgcolor: alpha(rarityColor, 0.1),
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            mx: 'auto',
            mb: 2,
            fontSize: 48,
            filter: isUnlocked ? 'none' : 'grayscale(100%)',
          }}
        >
          {isUnlocked ? badge.icon : <LockIcon sx={{ fontSize: 48 }} />}
        </Box>

        <Typography id={titleId} variant="h5" component="h2" fontWeight={700} gutterBottom>
          {badge.name}
        </Typography>

        <Typography id={descriptionId} variant="body1" color="text.secondary" sx={{ mb: 2 }}>
          {badge.description}
        </Typography>

        <Box sx={{ display: 'flex', justifyContent: 'center', gap: 1, mb: 2 }}>
          <Chip
            label={rarityLabel(badge.rarity)}
            size="small"
            sx={{
              bgcolor: alpha(rarityColor, 0.15),
              color: rarityColor,
              fontWeight: 600,
            }}
          />
          <Chip
            label={t(`badges.categories.${badge.category}`, { defaultValue: badge.category })}
            size="small"
            variant="outlined"
          />
        </Box>

        <Card sx={{ mb: 2, bgcolor: alpha(theme.palette.success.main, 0.08) }}>
          <CardContent>
            <Typography variant="h6" sx={{ color: getPrimaryOnTint(theme) }} fontWeight={700}>
              +{badge.xpReward} XP
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {t('badges.xpReward')}
            </Typography>
          </CardContent>
        </Card>

        <Card sx={{ bgcolor: alpha(theme.palette.info.main, 0.06) }}>
          <CardContent>
            <Typography variant="subtitle2" color="text.secondary" gutterBottom>
              {t('badges.howToUnlock')}
            </Typography>
            <Typography variant="body2">{badge.requirement}</Typography>
          </CardContent>
        </Card>

        <Button
          variant="contained"
          onClick={onClose}
          fullWidth
          sx={{ mt: 3, borderRadius: 2 }}
        >
          {isUnlocked ? t('badges.continue') : t('badges.understood')}
        </Button>
      </DialogContent>
    </Dialog>
  );
}

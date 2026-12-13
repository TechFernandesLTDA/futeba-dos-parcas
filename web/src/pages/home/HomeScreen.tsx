import { useState, useEffect, lazy, Suspense } from 'react';
import { AdSenseBanner } from '../../components/ads/AdSenseBanner';
import { useSearchParams } from 'react-router-dom';
import {
  Box,
  Skeleton,
  Collapse,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  ExpandLess,
  ExpandMore,
  AutoAwesome,
} from '@mui/icons-material';
import { useTranslation } from 'react-i18next';
import { usePerformanceMonitoring } from '../../hooks/usePerformanceMonitoring';
import { PerformanceOverlay } from '../../hooks/usePerformanceMonitoring';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';

const HomeTab = lazy(() => import('./tabs/HomeTab').then(m => ({ default: m.HomeTab })));
const GamesTab = lazy(() => import('./tabs/GamesTab').then(m => ({ default: m.GamesTab })));
const GroupsTab = lazy(() => import('./tabs/GroupsTab').then(m => ({ default: m.GroupsTab })));
const LeagueScreen = lazy(() => import('../league/LeagueScreen').then(m => ({ default: m.LeagueScreen })));
const ProfileTab = lazy(() => import('./tabs/ProfileTab').then(m => ({ default: m.ProfileTab })));

const HOME_TAB_COUNT = 5;

import { WhatsNewPopupHost } from '../../components/whatsnew/WhatsNewPopupHost';
import { QuickActions } from '../../components/home/QuickActions';
import { InstallAppPrompt } from '../../components/common/InstallAppPrompt';
import { AppPermissionsPrompt } from '../../components/common/AppPermissionsPrompt';
import { PageContainer } from '../../components/common/PageContainer';
import { useAuth } from '../../contexts/AuthContext';
import { pageSpacing } from '../../theme/pageTokens';

const TeamOfTheWeek = lazy(() => import('../../components/game/TeamOfTheWeek').then(m => ({ default: m.TeamOfTheWeek })));

function TabSkeleton() {
  return (
    <Box sx={{ p: pageSpacing.pagePadding }}>
      {[...Array(4)].map((_, i) => (
        <Skeleton key={i} variant="rounded" sx={{ height: { xs: 80, md: 64 }, mb: { xs: 1.5, md: 1 } }} />
      ))}
    </Box>
  );
}

function getSafeHomeTabValue(value: string | null): number {
  const parsed = Number(value ?? 0);
  return Number.isInteger(parsed) && parsed >= 0 && parsed < HOME_TAB_COUNT ? parsed : 0;
}

export function HomeScreen() {
  const [searchParams] = useSearchParams();
  const tabValue = getSafeHomeTabValue(searchParams.get('tab'));
  const [mountedTabs, setMountedTabs] = useState<Set<number>>(() => new Set([tabValue]));
  const [towExpanded, setTowExpanded] = useState(false);
  const { user } = useAuth();
  const { t } = useTranslation();
  const theme = useTheme();
  useDocumentTitle(t('common.appName'));

  const { metrics } = usePerformanceMonitoring({ screenName: 'HomeScreen' });

  useEffect(() => {
    setMountedTabs(prev => {
      if (prev.has(tabValue)) return prev;
      return new Set([...prev, tabValue]);
    });
  }, [tabValue]);

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', flex: 1, minHeight: 0 }}>
      {tabValue === 0 && (
        <PageContainer
          maxWidth="dashboard"
          sx={{
            flexShrink: 0,
            pt: { xs: 1.5, md: 2 },
            pb: towExpanded ? 1 : 0.75,
          }}
        >
          <InstallAppPrompt sx={{ mb: 1 }} />
          {/* #4629 item 14: sem primeiro jogo confirmado, a faixa de permissões
              vira ruído antes de qualquer valor; aparece depois do 1º jogo. */}
          {(user?.totalGames ?? 0) > 0 && <AppPermissionsPrompt />}
          <Box
            onClick={() => setTowExpanded(!towExpanded)}
            role="button"
            tabIndex={0}
            onKeyDown={(e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                setTowExpanded(!towExpanded);
              }
            }}
            aria-expanded={towExpanded}
            aria-label={t('home.highlightsAria', 'Destaques — Time da Semana e Ações Rápidas')}
            sx={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              cursor: 'pointer',
              minHeight: 44,
              py: 0.75,
              px: 1.5,
              borderRadius: 3,
              mb: towExpanded ? 1.25 : 0,
              bgcolor: 'background.paper',
              border: `1px solid ${alpha(theme.palette.divider, 0.9)}`,
              boxShadow: theme.shadowsCustom?.nav,
              transition: theme.transitions.create(['border-color', 'background-color'], {
                duration: theme.transitions.duration.shortest,
              }),
              '&:hover': {
                borderColor: alpha(theme.palette.primary.main, 0.45),
                bgcolor: alpha(theme.palette.primary.main, 0.03),
              },
              userSelect: 'none',
            }}
          >
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.25 }}>
              <Box
                sx={{
                  width: 28,
                  height: 28,
                  borderRadius: 2,
                  display: 'grid',
                  placeItems: 'center',
                  bgcolor: alpha(theme.palette.primary.main, 0.12),
                  color: 'primary.main',
                  flexShrink: 0,
                }}
              >
                <AutoAwesome sx={{ fontSize: 16 }} aria-hidden="true" />
              </Box>
              <Typography variant="subtitle2" fontWeight={700} sx={{ letterSpacing: '-0.01em' }}>
                {t('home.highlights', 'Destaques')}
              </Typography>
            </Box>
            {towExpanded ? <ExpandLess fontSize="small" color="action" /> : <ExpandMore fontSize="small" color="action" />}
          </Box>
          <Collapse in={towExpanded} mountOnEnter>
            <Suspense fallback={null}>
              <TeamOfTheWeek />
            </Suspense>
            <QuickActions />
          </Collapse>
        </PageContainer>
      )}

      <Box
        role="tabpanel"
        id="main-tabpanel"
        aria-labelledby={`tab-${tabValue}`}
        sx={{ flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column' }}
      >
        <Suspense fallback={<TabSkeleton />}>
          {mountedTabs.has(0) && <Box sx={{ display: tabValue === 0 ? 'block' : 'none' }}><HomeTab /></Box>}
          {mountedTabs.has(1) && <Box sx={{ display: tabValue === 1 ? 'block' : 'none' }}><GamesTab /></Box>}
          {mountedTabs.has(2) && <Box sx={{ display: tabValue === 2 ? 'block' : 'none' }}><GroupsTab /></Box>}
          {mountedTabs.has(3) && <Box sx={{ display: tabValue === 3 ? 'block' : 'none' }}><LeagueScreen embedded active={tabValue === 3} /></Box>}
          {mountedTabs.has(4) && <Box sx={{ display: tabValue === 4 ? 'block' : 'none' }}><ProfileTab /></Box>}
        </Suspense>
      </Box>

      <AdSenseBanner />

      <WhatsNewPopupHost />
      <PerformanceOverlay metrics={metrics} />
    </Box>
  );
}

import Grid from '@mui/material/Unstable_Grid2';
import { PageContainer } from '../../components/common/PageContainer';
import React, { useState, useEffect, useMemo } from 'react';
import {
  Box,
  Typography,
  Card,
  CardContent,
  IconButton,
  Chip,
  LinearProgress,
  useTheme,
} from '@mui/material';
import {
  ArrowBack as BackIcon,
  Speed as SpeedIcon,
} from '@mui/icons-material';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import { EmptyState } from '../../components/common/EmptyState';
import { ErrorState } from '../../components/common/ErrorState';
import { collection, query, orderBy, limit, getDocs } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { useAuth } from '../../contexts/AuthContext';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { useTranslation } from 'react-i18next';
import { buildScreenPerformanceStats } from '../../utils/performanceDashboard';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';
import { getFirestoreErrorMessage } from '../../utils/firebaseErrors';
import { createLogger } from '../../utils/logger';

const logger = createLogger('PerformanceDashboard');

interface PerformanceRecord {
  id: string;
  screenName: string;
  timestamp: number;
  timeToInteractive: number;
  lcp?: number;
  fid?: number;
  cls?: number;
  fcp?: number;
  firestoreQueries: number;
  dataDownloaded: number;
  performanceViolations: string;
}

const PERFORMANCE_BUDGETS = {
  tti: { good: 3000, poor: 7300, label: 'Time to Interactive' },
  lcp: { good: 2500, poor: 4000, label: 'Largest Contentful Paint' },
  fid: { good: 100, poor: 300, label: 'First Input Delay' },
  cls: { good: 0.1, poor: 0.25, label: 'Cumulative Layout Shift' },
  fcp: { good: 1800, poor: 3000, label: 'First Contentful Paint' },
};

function getScoreColor(value: number, good: number, poor: number): string {
  if (value <= good) return 'success.main';
  if (value <= poor) return 'warning.main';
  return 'error.main';
}

export const PerformanceDashboard: React.FC = () => {
  useHideMobileTopBar();
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.performance'));
  const goBack = useNavigateBack();
  const theme = useTheme();
  const { user } = useAuth();
  const [records, setRecords] = useState<PerformanceRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [retryCount, setRetryCount] = useState(0);

  useEffect(() => {
    if (!user) {
      setLoading(false);
      return;
    }
    let cancelled = false; // #2278: evita setState após unmount
    setLoading(true);
    setError(null);

    const loadRecords = async () => {
      try {
        const perfRef = collection(db, 'performance_metrics');
        const q = query(perfRef, orderBy('timestamp', 'desc'), limit(100));
        const snapshot = await getDocs(q);

        const data: PerformanceRecord[] = snapshot.docs.map(doc => ({
          id: doc.id,
          ...doc.data(),
        } as PerformanceRecord));

        if (!cancelled) setRecords(data);
      } catch (err) {
        logger.error('Error loading performance records:', err);
        if (!cancelled) setError(getFirestoreErrorMessage(err));
      } finally {
        if (!cancelled) setLoading(false);
      }
    };

    loadRecords();
    return () => {
      cancelled = true;
    };
  }, [user, retryCount]);

  // Agrupar por tela (memoizado para evitar recálculos em renders de UI)
  const screenStats = useMemo(() => buildScreenPerformanceStats(records), [records]);

  const sortedScreens = useMemo(
    () => Object.entries(screenStats).sort((a, b) => b[1].count - a[1].count),
    [screenStats],
  );

  const { avgTti, violationsCount } = useMemo(() => {
    if (records.length === 0) return { avgTti: 0, violationsCount: 0 };
    let ttiSum = 0;
    let violations = 0;
    for (const r of records) {
      ttiSum += r.timeToInteractive;
      if (r.performanceViolations) violations += 1;
    }
    return { avgTti: Math.round(ttiSum / records.length), violationsCount: violations };
  }, [records]);

  return (
    <Box sx={{ pb: 8 }}>
      <Box
        sx={{
          position: 'sticky',
          top: 0,
          bgcolor: 'background.paper',
          zIndex: 10,
          borderBottom: `1px solid ${theme.palette.divider}`,
          p: 2,
        }}
      >
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 2, flexWrap: 'wrap' }}>
          <IconButton onClick={goBack} aria-label={t('a11y.back')}>
            <BackIcon />
          </IconButton>
          <SpeedIcon sx={{ color: 'primary.main' }} />
          <Typography variant="h6" fontWeight={700}>
            Performance Dashboard
          </Typography>
        </Box>
      </Box>

      <PageContainer maxWidth="dashboard">
        {loading ? (
          <LinearProgress />
        ) : error ? (
          <ErrorState
            message={error}
            error={error}
            onRetry={() => setRetryCount((c) => c + 1)}
            retryLabel={t('common.retry')}
          />
        ) : records.length === 0 ? (
          <EmptyState
            icon={<SpeedIcon />}
            title={t('empty.noMetricsCollected')}
            description={t('empty.noMetricsCollectedDesc')}
          />
        ) : (
          <>
            {/* Resumo Geral */}
            <Card sx={{ mb: 3 }}>
              <CardContent>
                <Typography variant="h6" fontWeight={700} gutterBottom>
                  Resumo Geral
                </Typography>
                <Grid container spacing={2} sx={{ mt: 1 }}>
                  <Grid xs={6} sm={6} md={3}>
                    <Box sx={{ textAlign: 'center' }}>
                      <Typography variant="h4" fontWeight={700} color="primary">
                        {records.length}
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        Total de Registros
                      </Typography>
                    </Box>
                  </Grid>
                  <Grid xs={6} sm={6} md={3}>
                    <Box sx={{ textAlign: 'center' }}>
                      <Typography variant="h4" fontWeight={700} color="primary">
                        {Object.keys(screenStats).length}
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        Telas Monitoradas
                      </Typography>
                    </Box>
                  </Grid>
                  <Grid xs={6} sm={6} md={3}>
                    <Box sx={{ textAlign: 'center' }}>
                      <Typography variant="h4" fontWeight={700} color="success.main">
                        {avgTti}ms
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        TTI Médio
                      </Typography>
                    </Box>
                  </Grid>
                  <Grid xs={6} sm={6} md={3}>
                    <Box sx={{ textAlign: 'center' }}>
                      <Typography variant="h4" fontWeight={700} color="warning.main">
                        {violationsCount}
                      </Typography>
                      <Typography variant="body2" color="text.secondary">
                        Violações
                      </Typography>
                    </Box>
                  </Grid>
                </Grid>
              </CardContent>
            </Card>

            {/* Performance por Tela */}
            <Typography variant="h6" fontWeight={700} gutterBottom sx={{ mt: 4, mb: 2 }}>
              Performance por Tela
            </Typography>
            <Grid container spacing={2}>
              {sortedScreens.map(([screenName, stats]) => (
                <Grid xs={12} sm={6} lg={4} xl={3} key={screenName}>
                  <Card sx={{ height: '100%' }}>
                    <CardContent>
                      <Typography variant="subtitle1" fontWeight={700} gutterBottom sx={{ overflowWrap: 'anywhere' }}>
                        {screenName}
                      </Typography>
                      
                      <Box sx={{ mb: 2 }}>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 0.5 }}>
                          <Typography variant="caption" color="text.secondary">
                            TTI Médio
                          </Typography>
                          <Typography 
                            variant="caption" 
                            fontWeight={700}
                            sx={{ color: getScoreColor(stats.avgTTI, PERFORMANCE_BUDGETS.tti.good, PERFORMANCE_BUDGETS.tti.poor) }}
                          >
                            {Math.round(stats.avgTTI)}ms
                          </Typography>
                        </Box>
                        <LinearProgress
                          variant="determinate"
                          value={Math.min((stats.avgTTI / PERFORMANCE_BUDGETS.tti.poor) * 100, 100)}
                          aria-label={`TTI Médio: ${Math.round(stats.avgTTI)}ms`}
                          sx={{
                            height: 8,
                            borderRadius: 4,
                            bgcolor: theme.palette.action.hover,
                            '& .MuiLinearProgress-bar': {
                              bgcolor: getScoreColor(stats.avgTTI, PERFORMANCE_BUDGETS.tti.good, PERFORMANCE_BUDGETS.tti.poor),
                            },
                          }}
                        />
                      </Box>

                      {stats.avgLCP > 0 && (
                        <Box sx={{ mb: 2 }}>
                          <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 0.5 }}>
                            <Typography variant="caption" color="text.secondary">
                              LCP Médio
                            </Typography>
                            <Typography 
                              variant="caption" 
                              fontWeight={700}
                              sx={{ color: getScoreColor(stats.avgLCP, PERFORMANCE_BUDGETS.lcp.good, PERFORMANCE_BUDGETS.lcp.poor) }}
                            >
                              {Math.round(stats.avgLCP)}ms
                            </Typography>
                          </Box>
                          <LinearProgress
                            variant="determinate"
                            value={Math.min((stats.avgLCP / PERFORMANCE_BUDGETS.lcp.poor) * 100, 100)}
                            aria-label={`LCP Médio: ${Math.round(stats.avgLCP)}ms`}
                            sx={{
                              height: 8,
                              borderRadius: 4,
                              bgcolor: theme.palette.action.hover,
                              '& .MuiLinearProgress-bar': {
                                bgcolor: getScoreColor(stats.avgLCP, PERFORMANCE_BUDGETS.lcp.good, PERFORMANCE_BUDGETS.lcp.poor),
                              },
                            }}
                          />
                        </Box>
                      )}

                      <Box sx={{ display: 'flex', justifyContent: 'space-between', mt: 2 }}>
                        <Chip 
                          label={`${stats.count} visitas`} 
                          size="small" 
                          variant="outlined"
                        />
                        {stats.violations > 0 && (
                          <Chip 
                            label={`${stats.violations} violações`} 
                            size="small" 
                            color="warning"
                          />
                        )}
                      </Box>
                    </CardContent>
                  </Card>
                </Grid>
              ))}
            </Grid>

            {/* Performance Budgets */}
            <Typography variant="h6" fontWeight={700} gutterBottom sx={{ mt: 4, mb: 2 }}>
              Performance Budgets
            </Typography>
            <Card>
              <CardContent>
                <Grid container spacing={2}>
                  {Object.entries(PERFORMANCE_BUDGETS).map(([key, budget]) => (
                    <Grid xs={12} sm={6} lg={4} key={key}>
                      <Box sx={{ p: 2, border: `1px solid ${theme.palette.divider}`, borderRadius: 2, height: '100%' }}>
                        <Typography variant="subtitle2" fontWeight={700} gutterBottom>
                          {budget.label}
                        </Typography>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 1 }}>
                          <Typography variant="caption" color="text.secondary">
                            Good:
                          </Typography>
                          <Typography variant="caption" fontWeight={700} sx={{ color: 'success.main' }}>
                            ≤ {budget.good}{key === 'cls' ? '' : 'ms'}
                          </Typography>
                        </Box>
                        <Box sx={{ display: 'flex', justifyContent: 'space-between' }}>
                          <Typography variant="caption" color="text.secondary">
                            Poor:
                          </Typography>
                          <Typography variant="caption" fontWeight={700} sx={{ color: 'error.main' }}>
                            {'>'} {budget.poor}{key === 'cls' ? '' : 'ms'}
                          </Typography>
                        </Box>
                      </Box>
                    </Grid>
                  ))}
                </Grid>
              </CardContent>
            </Card>
          </>
        )}
      </PageContainer>
    </Box>
  );
};

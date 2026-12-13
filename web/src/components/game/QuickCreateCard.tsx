import React from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Box,
  Card,
  CardContent,
  Typography,
  Button,
  Chip,
  Skeleton,
  alpha,
  useTheme,
  Alert,
} from '@mui/material';
import {
  FlashOn as QuickIcon,
  Settings as CustomizeIcon,
  Add as AddIcon,
  LocationOn,
  People,
  SportsSoccer,
  Refresh as RefreshIcon,
} from '@mui/icons-material';
import { useGameTemplates } from '../../hooks/useGameTemplates';
import { FIELD_TYPE_LABELS } from '../../types/game';
import { iconSizes } from '../../theme/iconSizes';
import { getPrimaryOnTint } from '../../theme';
import { useTranslation } from 'react-i18next';

export const QuickCreateCard: React.FC = () => {
  const navigate = useNavigate();
  const theme = useTheme();
  const { t } = useTranslation();
  const { templates, loading, error, refetch } = useGameTemplates();

  const topTemplates = templates.slice(0, 3);

  if (loading) {
    return (
      <Card sx={{ mb: 2, borderRadius: 3.5 }}>
        <CardContent sx={{ py: 2 }}>
          <Skeleton variant="text" width="40%" height={24} />
          <Skeleton variant="rounded" height={56} sx={{ mt: 1.5, borderRadius: 2.5 }} />
          <Skeleton variant="rounded" height={56} sx={{ mt: 1, borderRadius: 2.5 }} />
        </CardContent>
      </Card>
    );
  }

  if (error) {
    return (
      <Card sx={{ mb: 2, borderRadius: 3.5 }}>
        <CardContent sx={{ py: 2 }}>
          <Alert
            severity="warning"
            sx={{ borderRadius: 2 }}
            action={(
              <Button color="inherit" size="small" startIcon={<RefreshIcon />} onClick={() => void refetch()}>
                {t('common.retry')}
              </Button>
            )}
          >
            {error}
          </Alert>
        </CardContent>
      </Card>
    );
  }

  if (topTemplates.length === 0) {
    return null;
  }

  return (
    <Card
      sx={{
        mb: 2,
        borderRadius: 3.5,
        bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.08 : 0.03),
        border: `1px solid ${alpha(theme.palette.primary.main, 0.16)}`,
      }}
    >
      <CardContent sx={{ p: { xs: 2, sm: 2.5 }, '&:last-child': { pb: { xs: 2, sm: 2.5 } } }}>
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, mb: 1.5 }}>
          <Box
            aria-hidden="true"
            sx={{
              width: 32,
              height: 32,
              borderRadius: 2,
              display: 'grid',
              placeItems: 'center',
              bgcolor: alpha(theme.palette.primary.main, 0.14),
              color: getPrimaryOnTint(theme),
            }}
          >
            <QuickIcon sx={{ fontSize: iconSizes.sm }} />
          </Box>
          <Typography variant="subtitle2" fontWeight={800}>
            {t('games.quickCreate.title')}
          </Typography>
          <Chip
            label={`${topTemplates.length}`}
            size="small"
            sx={{
              ml: 'auto',
              bgcolor: alpha(theme.palette.primary.main, 0.12),
              color: getPrimaryOnTint(theme),
              fontWeight: 700,
              fontSize: '0.75rem',
              height: 22,
            }}
          />
        </Box>

        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.25 }}>
          {topTemplates.map((tpl) => {
            const fieldLabel = tpl.field_type ? (FIELD_TYPE_LABELS[tpl.field_type] || tpl.field_type) : '';
            return (
              <Box
                key={tpl.id}
                sx={{
                  display: 'flex',
                  flexDirection: { xs: 'column', sm: 'row' },
                  alignItems: { xs: 'stretch', sm: 'center' },
                  gap: 1.25,
                  p: 1.5,
                  borderRadius: 2.5,
                  border: `1px solid ${alpha(theme.palette.divider, 0.9)}`,
                  bgcolor: theme.palette.background.paper,
                }}
              >
                <Box sx={{ flex: 1, minWidth: 0 }}>
                  <Typography variant="body2" fontWeight={700} noWrap>
                    {tpl.name}
                  </Typography>
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.25, mt: 0.4, flexWrap: 'wrap' }}>
                    {tpl.location_name && (
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.4, minWidth: 0 }}>
                        <LocationOn sx={{ fontSize: iconSizes.xs, color: 'text.secondary', flexShrink: 0 }} />
                        <Typography variant="caption" color="text.secondary" noWrap>
                          {tpl.location_name}
                        </Typography>
                      </Box>
                    )}
                    <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.4 }}>
                      <People sx={{ fontSize: iconSizes.xs, color: 'text.secondary' }} />
                      <Typography variant="caption" color="text.secondary">
                        {tpl.max_players} {tpl.max_goalkeepers > 0 ? `+${tpl.max_goalkeepers}g` : ''}
                      </Typography>
                    </Box>
                    {fieldLabel && (
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.4 }}>
                        <SportsSoccer sx={{ fontSize: iconSizes.xs, color: 'text.secondary' }} />
                        <Typography variant="caption" color="text.secondary">
                          {fieldLabel}
                        </Typography>
                      </Box>
                    )}
                  </Box>
                </Box>

                <Box sx={{ display: 'flex', gap: 1, flexShrink: 0 }}>
                  <Button
                    variant="contained"
                    size="small"
                    startIcon={<AddIcon />}
                    onClick={() => navigate(`/game/create?template=${encodeURIComponent(tpl.id)}&mode=quick`)}
                    sx={{
                      flex: { xs: 1, sm: 'none' },
                      minHeight: 38,
                      borderRadius: 999,
                      px: 1.75,
                      fontWeight: 700,
                      fontSize: '0.78rem',
                      textTransform: 'none',
                    }}
                  >
                    {tpl.name}
                  </Button>
                  <Button
                    variant="outlined"
                    size="small"
                    startIcon={<CustomizeIcon />}
                    onClick={() => navigate(`/game/create?template=${encodeURIComponent(tpl.id)}`)}
                    sx={{
                      minHeight: 38,
                      borderRadius: 999,
                      px: 1.5,
                      fontWeight: 600,
                      fontSize: '0.78rem',
                      textTransform: 'none',
                    }}
                  >
                    {t('games.quickCreate.customize')}
                  </Button>
                </Box>
              </Box>
            );
          })}
        </Box>
      </CardContent>
    </Card>
  );
};

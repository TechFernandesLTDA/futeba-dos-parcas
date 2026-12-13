import { useTranslation } from 'react-i18next';
import { useTheme } from '@mui/material/styles';
import {
  Box,
  Card,
  CardContent,
  Chip,
  Typography,
  alpha,
} from '@mui/material';
import { LocalFireDepartment } from '@mui/icons-material';
import { iconSizes } from '../../../theme/iconSizes';
import { useGamificationColors, useGamificationTextColors } from '../../../hooks/useGamificationColors';
import { XP_VALUES } from '../../../types/gamification';

interface StreakWidgetProps {
  streak: number;
  bestStreak?: number;
  mb?: number;
}

function computeStreakBonus(streak: number): number {
  return streak >= 10 ? XP_VALUES.STREAK_10
    : streak >= 7 ? XP_VALUES.STREAK_7
    : streak >= 5 ? XP_VALUES.STREAK_5
    : streak >= 3 ? XP_VALUES.STREAK_3
    : 0;
}

export function StreakWidget({ streak, bestStreak = 0, mb = 3 }: StreakWidgetProps) {
  const { t } = useTranslation();
  const theme = useTheme();
  const gColors = useGamificationColors();
  const gTextColors = useGamificationTextColors();
  const streakBonus = computeStreakBonus(streak);

  if (streak > 0) {
    return (
      <Card
        sx={{
          mb,
          bgcolor: alpha(gColors.streak, 0.08),
          border: `1px solid ${alpha(gColors.streak, 0.3)}`,
          borderRadius: 3,
        }}
      >
        <CardContent sx={{ display: 'flex', alignItems: 'center', gap: 2, py: 1.5, '&:last-child': { pb: 1.5 } }}>
          <LocalFireDepartment sx={{ fontSize: iconSizes.xl, color: gTextColors.streak }} />
          <Box sx={{ flex: 1 }}>
            <Typography variant="subtitle2" fontWeight="bold">
              {t('profile.streakGamesInARow', { count: streak })}
            </Typography>
            {streak >= bestStreak ? (
              <Typography variant="caption" sx={{ color: gTextColors.gold, fontWeight: 600 }}>
                {t('profile.streakBestRecord', { record: bestStreak })}
              </Typography>
            ) : (
              <Typography variant="caption" color="text.secondary">
                {t('profile.streakRecord', { record: bestStreak })}
              </Typography>
            )}
          </Box>
          {streakBonus > 0 && (
            <Chip
              label={`+${streakBonus} XP`}
              size="small"
              sx={{ bgcolor: alpha(gColors.streak, 0.15), color: gTextColors.streak, fontWeight: 600 }}
            />
          )}
        </CardContent>
      </Card>
    );
  }

  return (
    <Card
      sx={{
        mb,
        bgcolor: 'background.paper',
        border: `1px solid ${alpha(theme.palette.divider, 0.9)}`,
        borderRadius: 3,
      }}
    >
      <CardContent sx={{ display: 'flex', alignItems: 'center', gap: 1.75, py: 1.75, '&:last-child': { pb: 1.75 } }}>
        <Box
          sx={{
            width: 44,
            height: 44,
            borderRadius: 2.5,
            display: 'grid',
            placeItems: 'center',
            flexShrink: 0,
            bgcolor: alpha(gColors.streak, theme.palette.mode === 'dark' ? 0.18 : 0.1),
            color: gTextColors.streak,
          }}
        >
          <LocalFireDepartment sx={{ fontSize: 22 }} aria-hidden="true" />
        </Box>
        <Box sx={{ flex: 1, minWidth: 0 }}>
          <Typography variant="subtitle2" fontWeight={700} sx={{ letterSpacing: '-0.01em' }}>
            {t('profile.startStreak')}
          </Typography>
          <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.25 }}>
            {t('profile.startStreakDesc')}
          </Typography>
        </Box>
      </CardContent>
    </Card>
  );
}

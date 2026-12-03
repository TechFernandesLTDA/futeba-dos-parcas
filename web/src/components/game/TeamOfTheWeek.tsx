import React from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Alert,
  Avatar,
  Button,
  ButtonBase,
  Card,
  CardContent,
  Chip,
  Skeleton,
  Stack,
  Typography,
} from '@mui/material';
import { EmojiEvents as TrophyIcon } from '@mui/icons-material';
import { useWeeklyRanking } from '../../hooks/useWeeklyRanking';
import { useGamificationColors, useGamificationTextColors } from '../../hooks/useGamificationColors';
import { iconSizes } from '../../theme/iconSizes';
import { radii } from '../../theme';
import { useTranslation } from 'react-i18next';

const TOP_POSITION_LABELS = [1, 2, 3, 4, 5] as const;

export const TeamOfTheWeek: React.FC = () => {
  const navigate = useNavigate();
  const { t } = useTranslation();
  const gColors = useGamificationColors();
  const gTextColors = useGamificationTextColors();
  const { data, isLoading, error, refetch } = useWeeklyRanking();

  if (isLoading) {
    return (
      <Card sx={{ mb: 2 }}>
        <CardContent>
          <Skeleton width="40%" height={28} />
          <Stack direction="row" spacing={2} mt={2}>
            {[1, 2, 3].map((i) => (
              <Stack key={i} alignItems="center" spacing={1} flex={1}>
                <Skeleton variant="circular" width={48} height={48} />
                <Skeleton variant="text" width={60} />
                <Skeleton variant="text" width={40} />
              </Stack>
            ))}
          </Stack>
        </CardContent>
      </Card>
    );
  }

  if (error && !data) {
    return (
      <Alert
        severity="error"
        sx={{ mb: 2 }}
        action={
          <Button color="inherit" size="small" onClick={() => refetch()}>
            {t('common.retry')}
          </Button>
        }
      >
        {error instanceof Error ? error.message : t('common.error')}
      </Alert>
    );
  }

  if (!data || !data.rankings || data.rankings.length === 0) {
    return null;
  }

  const top5 = data.rankings.slice(0, 5);
  const medalBorderColors = [gColors.gold, gColors.silver, gColors.bronze, 'text.secondary', 'text.secondary'];
  const medalTextColors = [gTextColors.gold, gTextColors.silver, gTextColors.bronze, 'text.secondary', 'text.secondary'];

  return (
    <Card sx={{ mb: 2 }}>
      <CardContent>
        <Stack direction="row" alignItems="center" spacing={1} mb={2}>
          <TrophyIcon color="warning" />
          <Typography variant="h6" fontWeight="bold">
            {t('home.teamOfTheWeek')}
          </Typography>
          <Chip
            label={t('home.round', { week: data.weekKey })}
            size="small"
            color="primary"
            variant="outlined"
          />
        </Stack>

        <Stack direction="row" spacing={1} justifyContent="space-around" flexWrap="wrap" useFlexGap>
          {top5.map((player, index) => {
            const positionLabels = TOP_POSITION_LABELS;
            return (
              <ButtonBase
                key={player.userId}
                aria-label={t('profile.viewProfileAria', { name: player.userName })}
                onClick={() => navigate(`/profile/${player.userId}`)}
                sx={{
                  flex: 1,
                  maxWidth: 80,
                  borderRadius: `${radii.xl}px`,
                  p: 0.5,
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 0.5,
                  alignItems: 'center',
                }}
              >
                {index < 3 ? (
                  <TrophyIcon sx={{ color: medalTextColors[index], fontSize: iconSizes.md }} />
                ) : (
                  <Typography variant="body2" fontWeight="bold" fontSize="0.75rem">
                    {positionLabels[index]}º
                  </Typography>
                )}
                <Avatar
                  src={player.userPhoto}
                  alt={player.userName}
                  sx={{
                    width: 44,
                    height: 44,
                    border: '2px solid',
                    borderColor: medalBorderColors[index],
                  }}
                >
                  {player.userName?.charAt(0) || '?'}
                </Avatar>
                <Typography
                  variant="body2"
                  noWrap
                  sx={{ maxWidth: '100%', fontSize: '0.75rem' }}
                  title={player.userName}
                >
                  {player.userName?.split(' ')[0] || '?'}
                </Typography>
                <Typography
                  variant="subtitle2"
                  fontWeight="bold"
                  color="primary"
                  fontSize="0.75rem"
                >
                  {player.points} pts
                </Typography>
              </ButtonBase>
            );
          })}
        </Stack>
        <Button
          variant="text"
          color="primary"
          size="small"
          fullWidth
          onClick={() => navigate('/weekly-ranking')}
          sx={{ mt: 1 }}
        >
          {t('home.viewFullRanking')}
        </Button>
      </CardContent>
    </Card>
  );
};

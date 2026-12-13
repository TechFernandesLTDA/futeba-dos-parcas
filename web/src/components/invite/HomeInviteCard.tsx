import { ArrowForward as ArrowForwardIcon, PersonAddAlt as InviteIcon } from '@mui/icons-material';
import { Box, Card, CardActionArea, Stack, Typography, alpha, useTheme } from '@mui/material';
import { useTranslation } from 'react-i18next';

interface HomeInviteCardProps {
  onInvite: () => void;
}

/** CTA principal da Home para crescimento orgânico por convite. */
export function HomeInviteCard({ onInvite }: HomeInviteCardProps) {
  const { t } = useTranslation();
  const theme = useTheme();

  return (
    <Card
      sx={{
        mb: 2,
        overflow: 'hidden',
        border: `1px solid ${alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.3 : 0.2)}`,
        background: theme.palette.mode === 'dark'
          ? `linear-gradient(135deg, ${alpha(theme.palette.primary.main, 0.16)}, ${alpha(theme.palette.background.paper, 0.96)})`
          : `linear-gradient(135deg, ${alpha(theme.palette.primary.main, 0.08)}, ${theme.palette.background.paper} 65%)`,
      }}
    >
      <CardActionArea
        onClick={onInvite}
        aria-label={t('home.inviteFriends')}
        sx={{ p: { xs: 1.75, sm: 2 } }}
      >
        <Stack direction="row" spacing={1.5} alignItems="center">
          <Box
            sx={{
              width: 44,
              height: 44,
              borderRadius: 2.5,
              display: 'grid',
              placeItems: 'center',
              flexShrink: 0,
              color: 'primary.contrastText',
              bgcolor: 'primary.main',
              boxShadow: `0 6px 16px ${alpha(theme.palette.primary.main, 0.24)}`,
            }}
          >
            <InviteIcon fontSize="small" />
          </Box>

          <Box sx={{ flex: 1, minWidth: 0 }}>
            <Typography variant="subtitle2" fontWeight={700} sx={{ letterSpacing: '-0.01em' }}>
              {t('home.inviteFriends')}
            </Typography>
            <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.25, lineHeight: 1.4 }}>
              {t('invite.shareDescription')}
            </Typography>
          </Box>

          <Box
            sx={{
              display: 'grid',
              placeItems: 'center',
              width: 34,
              height: 34,
              borderRadius: '50%',
              flexShrink: 0,
              color: 'primary.main',
              bgcolor: alpha(theme.palette.primary.main, 0.1),
            }}
            aria-hidden
          >
            <ArrowForwardIcon fontSize="small" />
          </Box>
        </Stack>
      </CardActionArea>
    </Card>
  );
}

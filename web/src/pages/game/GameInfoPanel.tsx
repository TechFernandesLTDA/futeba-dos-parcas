import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Box,
  Card,
  CardContent,
  Button,
  Chip,
  Divider,
  Typography,
  alpha,
} from '@mui/material';
import { useTheme } from '@mui/material/styles';
import LocationIcon from '@mui/icons-material/LocationOn';
import TimeIcon from '@mui/icons-material/AccessTime';
import PeopleIcon from '@mui/icons-material/People';
import PaymentIcon from '@mui/icons-material/Payments';
import NavIcon from '@mui/icons-material/Navigation';
import ContentCopyIcon from '@mui/icons-material/ContentCopy';
import CheckIcon from '@mui/icons-material/Check';
import GroupsIcon from '@mui/icons-material/Groups';
import { getStatusChipColors } from '../../types/game';
import { formatGameDateLong } from '../../utils/dateFormatters';
import type { Game } from '../../types/game';
import { resolveExpectedPayment } from '../../utils/gamePayment';
import { formatBRL } from '../../utils/formatCurrency';
import { useTranslation } from 'react-i18next';

interface GameInfoPanelProps {
  game: Game;
}

export const GameInfoPanel: React.FC<GameInfoPanelProps> = ({ game }) => {
  const theme = useTheme();
  const navigate = useNavigate();
  const { t } = useTranslation();
  const [pixCopied, setPixCopied] = useState(false);
  const expectedPayment = resolveExpectedPayment(game);
  const sc = getStatusChipColors(theme, game.status);
  const fillPercent = game.maxPlayers > 0
    ? Math.min(100, Math.max(0, (game.playersCount / game.maxPlayers) * 100))
    : 0;
  const isFull = game.maxPlayers > 0 && game.playersCount >= game.maxPlayers;

  const handleCopyPix = async () => {
    if (!game.pixKey) return;
    try {
      await navigator.clipboard.writeText(game.pixKey);
      setPixCopied(true);
      setTimeout(() => setPixCopied(false), 2000);
    } catch {
      // Clipboard indisponível em contextos sem permissão
    }
  };

  return (
    <Card sx={{ mb: 2, borderRadius: 3.5 }}>
      <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
        {/* Status + Tipo + Grupo */}
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75, mb: 2, flexWrap: 'wrap' }}>
          <Chip
            label={sc.label}
            size="small"
            sx={{ backgroundColor: sc.bgColor, color: sc.color, fontWeight: 700, fontSize: '0.75rem' }}
          />
          {game.gameType && <Chip label={game.gameType} size="small" variant="outlined" sx={{ fontWeight: 600 }} />}
          {game.groupId && game.groupName && (
            <Chip
              icon={<GroupsIcon sx={{ fontSize: 15 }} />}
              label={game.groupName}
              size="small"
              variant="outlined"
              clickable
              onClick={() => navigate(`/group/${game.groupId}`)}
              sx={{ fontWeight: 600, borderRadius: 999 }}
            />
          )}
        </Box>

        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
            <Box
              aria-hidden="true"
              sx={{
                width: 38,
                height: 38,
                borderRadius: 2.5,
                display: 'grid',
                placeItems: 'center',
                bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.16 : 0.1),
                color: 'primary.main',
                flexShrink: 0,
              }}
            >
              <TimeIcon fontSize="small" />
            </Box>
            <Box sx={{ minWidth: 0 }}>
              <Typography variant="subtitle1" fontWeight={700} sx={{ lineHeight: 1.25 }}>
                {formatGameDateLong(game.date)}
              </Typography>
              <Typography variant="body2" color="text.secondary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                {game.time} {game.endTime && `- ${game.endTime}`}
              </Typography>
            </Box>
          </Box>

          <Box sx={{ display: 'flex', alignItems: 'flex-start', gap: 1.5 }}>
            <Box
              aria-hidden="true"
              sx={{
                width: 38,
                height: 38,
                borderRadius: 2.5,
                display: 'grid',
                placeItems: 'center',
                bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.16 : 0.1),
                color: 'primary.main',
                flexShrink: 0,
                mt: 0.25,
              }}
            >
              <LocationIcon fontSize="small" />
            </Box>
            <Box sx={{ minWidth: 0, flex: 1 }}>
              <Typography variant="subtitle1" fontWeight={700} sx={{ lineHeight: 1.25 }}>
                {game.locationName}
              </Typography>
              <Typography variant="body2" color="text.secondary">
                {game.locationAddress}
              </Typography>
              {game.locationLat && game.locationLng && (
                <Button
                  size="small"
                  variant="outlined"
                  startIcon={<NavIcon />}
                  sx={{ mt: 1, borderRadius: 999, px: 1.75, minHeight: 34, fontWeight: 600 }}
                  onClick={() =>
                    window.open(
                      `https://www.google.com/maps/dir/?api=1&destination=${game.locationLat},${game.locationLng}`,
                      '_blank',
                      'noopener,noreferrer'
                    )
                  }
                >
                  Navegar
                </Button>
              )}
            </Box>
          </Box>

          {expectedPayment > 0 && (
            <Box sx={{ display: 'flex', alignItems: 'flex-start', gap: 1.5 }}>
              <Box
                aria-hidden="true"
                sx={{
                  width: 38,
                  height: 38,
                  borderRadius: 2.5,
                  display: 'grid',
                  placeItems: 'center',
                  bgcolor: alpha(theme.palette.success.main, theme.palette.mode === 'dark' ? 0.16 : 0.1),
                  color: 'success.main',
                  flexShrink: 0,
                  mt: 0.25,
                }}
              >
                <PaymentIcon fontSize="small" />
              </Box>
              <Box sx={{ minWidth: 0, flex: 1 }}>
                <Typography variant="subtitle1" fontWeight={700} sx={{ lineHeight: 1.25, fontVariantNumeric: 'tabular-nums' }}>
                  {t('games.detail.pricePerPlayer', { price: formatBRL(expectedPayment) })}
                </Typography>
                {game.pixKey && (
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap', mt: 0.5 }}>
                    <Typography variant="body2" color="text.secondary" sx={{ overflowWrap: 'anywhere' }}>
                      Pix: {game.pixKey}
                    </Typography>
                    <Button
                      size="small"
                      variant="text"
                      startIcon={pixCopied ? <CheckIcon fontSize="small" /> : <ContentCopyIcon fontSize="small" />}
                      onClick={() => void handleCopyPix()}
                      sx={{ minHeight: 32, borderRadius: 999, px: 1, fontWeight: 600 }}
                    >
                      {pixCopied ? 'Copiado' : 'Copiar'}
                    </Button>
                  </Box>
                )}
              </Box>
            </Box>
          )}
        </Box>

        <Divider sx={{ my: 2 }} />

        {/* Ocupação de vagas */}
        <Box>
          <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', mb: 1 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
              <PeopleIcon color={isFull ? 'error' : 'primary'} fontSize="small" />
              <Typography variant="subtitle1" fontWeight={700}>
                Jogadores
              </Typography>
            </Box>
            <Typography
              variant="h6"
              fontWeight={800}
              color={isFull ? 'error.main' : 'primary.main'}
              sx={{ fontVariantNumeric: 'tabular-nums' }}
            >
              {game.playersCount}/{game.maxPlayers}
            </Typography>
          </Box>

          <Box
            sx={{
              width: '100%',
              height: 8,
              bgcolor: alpha(theme.palette.primary.main, 0.12),
              borderRadius: 4,
              mb: 1,
              overflow: 'hidden',
            }}
          >
            <Box
              sx={{
                width: `${fillPercent}%`,
                height: '100%',
                bgcolor: isFull ? 'error.main' : 'primary.main',
                borderRadius: 4,
                transition: (tTheme) => tTheme.transitions.create('width', { duration: tTheme.transitions.duration.standard }),
              }}
            />
          </Box>

          <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 2, flexWrap: 'wrap' }}>
            <Typography variant="caption" color="text.secondary" fontWeight={600}>
              Goleiros: {game.goalkeepersCount}/{game.maxGoalkeepers}
            </Typography>
            {game.maxPlayers > game.playersCount && (
              <Typography variant="caption" color="primary.main" fontWeight={700}>
                {game.maxPlayers - game.playersCount} vaga{game.maxPlayers - game.playersCount === 1 ? '' : 's'} restante{game.maxPlayers - game.playersCount === 1 ? '' : 's'}
              </Typography>
            )}
          </Box>
        </Box>
      </CardContent>
    </Card>
  );
};

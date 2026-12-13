import React, { useEffect, useMemo, useState } from 'react';
import {
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  LinearProgress,
  Stack,
  TextField,
  Typography,
  alpha,
  useMediaQuery,
  useTheme,
} from '@mui/material';
import {
  AccountBalanceWallet as CashboxIcon,
  Campaign as LastCallIcon,
  Chat as ResenhaIcon,
  ContentCopy as CopyIcon,
  GroupAdd as InviteIcon,
  HowToVote as PollIcon,
  LocalFireDepartment as PulseIcon,
  SportsSoccer as SoccerIcon,
  WhatsApp as WhatsAppIcon,
} from '@mui/icons-material';
import { useTranslation } from 'react-i18next';
import { useToast } from '../../contexts/ToastContext';
import type { Game } from '../../types/game';
import {
  buildCashboxStatementMessage,
  buildGameSummonMessage,
  buildGroupInviteMessage,
  buildLastMinuteCallMessage,
  buildWhatsAppShareUrl,
  formatBrl,
} from '../../utils/groupWhatsApp';

type WhatsAppTemplateMode = 'game_summon' | 'last_call' | 'invite' | 'cashbox';

export interface GroupInteractionHubProps {
  groupId: string;
  groupName: string;
  groupDescription?: string;
  inviteCode?: string;
  activeMembersCount: number;
  games: Game[];
  nextGame?: Game;
  balanceCents: number;
  onOpenGame: (gameId: string) => void;
  onCreateGame: () => void;
  canCreateGame?: boolean;
  onOpenCashbox: () => void;
  onSelectTab: (tabIndex: number) => void;
}

function formatGameDateShort(game: Game): string {
  if (game.dateTime instanceof Date && !Number.isNaN(game.dateTime.getTime())) {
    return new Intl.DateTimeFormat('pt-BR', {
      weekday: 'short',
      day: '2-digit',
      month: '2-digit',
    }).format(game.dateTime);
  }
  return game.date || '';
}

export const GroupInteractionHub: React.FC<GroupInteractionHubProps> = ({
  groupId,
  groupName,
  groupDescription,
  inviteCode,
  activeMembersCount,
  games,
  nextGame,
  balanceCents,
  onOpenGame,
  onCreateGame,
  canCreateGame = true,
  onOpenCashbox,
  onSelectTab,
}) => {
  const theme = useTheme();
  const isMobile = useMediaQuery(theme.breakpoints.down('sm'));
  const { t } = useTranslation();
  const { showSuccess, showError } = useToast();

  const [dialogOpen, setDialogOpen] = useState(false);
  const [mode, setMode] = useState<WhatsAppTemplateMode>(nextGame ? 'game_summon' : 'invite');
  const [draftMessage, setDraftMessage] = useState('');

  const utilization = useMemo(() => {
    const now = Date.now();
    const thirtyDaysAgo = now - 30 * 86400000;
    const recentGames = games.filter((g) => {
      if (g.status === 'CANCELLED') return false;
      const ts = g.dateTime?.getTime();
      return typeof ts === 'number' && ts >= thirtyDaysAgo && ts <= now + 7 * 86400000;
    });
    const occupancySamples = recentGames
      .filter((g) => g.maxPlayers > 0)
      .map((g) => Math.min(100, Math.round((g.playersCount / g.maxPlayers) * 100)));
    const avgOccupancy = occupancySamples.length > 0
      ? Math.round(occupancySamples.reduce((a, b) => a + b, 0) / occupancySamples.length)
      : null;

    return {
      recentGamesCount: recentGames.length,
      avgOccupancy,
    };
  }, [games]);

  const buildMessageForMode = useMemo(() => {
    return (targetMode: WhatsAppTemplateMode): string => {
      if (targetMode === 'game_summon') {
        return buildGameSummonMessage({
          groupName,
          gameId: nextGame?.id,
          dateLabel: nextGame ? formatGameDateShort(nextGame) : undefined,
          timeLabel: nextGame?.time,
          locationName: nextGame?.locationName,
          locationAddress: nextGame?.locationAddress,
          confirmedCount: nextGame?.playersCount,
          maxPlayers: nextGame?.maxPlayers,
          goalkeepersCount: nextGame?.goalkeepersCount,
          maxGoalkeepers: nextGame?.maxGoalkeepers,
          dailyPrice: nextGame?.dailyPrice,
        });
      }
      if (targetMode === 'last_call') {
        const spotsLeft = nextGame && nextGame.maxPlayers > 0
          ? Math.max(0, nextGame.maxPlayers - nextGame.playersCount)
          : undefined;
        return buildLastMinuteCallMessage({
          groupName,
          gameId: nextGame?.id,
          dateLabel: nextGame ? formatGameDateShort(nextGame) : undefined,
          timeLabel: nextGame?.time,
          locationName: nextGame?.locationName,
          spotsLeft,
        });
      }
      if (targetMode === 'cashbox') {
        const balance = balanceCents / 100;
        return buildCashboxStatementMessage({
          groupId,
          groupName,
          balance,
          totalIncome: Math.max(0, balance),
          totalExpense: 0,
        });
      }
      return buildGroupInviteMessage({
        groupId,
        groupName,
        description: groupDescription,
        inviteCode,
        memberCount: activeMembersCount,
      });
    };
  }, [
    activeMembersCount,
    balanceCents,
    groupDescription,
    groupId,
    groupName,
    inviteCode,
    nextGame,
  ]);

  useEffect(() => {
    if (dialogOpen) {
      setDraftMessage(buildMessageForMode(mode));
    }
  }, [dialogOpen, mode, buildMessageForMode]);

  const openModalWithMode = (targetMode: WhatsAppTemplateMode) => {
    setMode(targetMode);
    setDraftMessage(buildMessageForMode(targetMode));
    setDialogOpen(true);
  };

  const handleCopyMessage = async () => {
    if (!draftMessage.trim()) return;
    try {
      await navigator.clipboard.writeText(draftMessage);
      showSuccess(t('groupHub.copySuccess'));
    } catch {
      showError(t('groupHub.copyError'));
    }
  };

  const handleOpenWhatsApp = () => {
    if (!draftMessage.trim()) return;
    const url = buildWhatsAppShareUrl(draftMessage);
    window.open(url, '_blank', 'noopener,noreferrer');
  };

  const nextGameOccupancy = nextGame && nextGame.maxPlayers > 0
    ? Math.min(100, Math.round((nextGame.playersCount / nextGame.maxPlayers) * 100))
    : null;
  const nextGameSpotsLeft = nextGame && nextGame.maxPlayers > 0
    ? Math.max(0, nextGame.maxPlayers - nextGame.playersCount)
    : null;

  return (
    <>
      <Card
        variant="outlined"
        sx={{
          mb: 2,
          borderColor: alpha(theme.palette.success.main, 0.3),
          background: `linear-gradient(135deg, ${alpha(theme.palette.success.main, 0.06)} 0%, ${alpha(theme.palette.primary.main, 0.04)} 100%)`,
        }}
      >
        <CardContent sx={{ py: 1.75, '&:last-child': { pb: 1.75 } }}>
          <Stack spacing={1.5}>
            <Stack
              direction={{ xs: 'column', sm: 'row' }}
              spacing={1.25}
              justifyContent="space-between"
              alignItems={{ xs: 'stretch', sm: 'center' }}
            >
              <Box sx={{ minWidth: 0 }}>
                <Stack direction="row" spacing={0.75} alignItems="center" flexWrap="wrap" useFlexGap>
                  <PulseIcon color="success" fontSize="small" />
                  <Typography variant="subtitle2" fontWeight={800}>
                    {t('groupHub.title')}
                  </Typography>
                  <Chip
                    size="small"
                    variant="outlined"
                    color="success"
                    label={t('groupHub.rhythmChip', { count: utilization.recentGamesCount })}
                  />
                  {utilization.avgOccupancy !== null && (
                    <Chip
                      size="small"
                      variant="outlined"
                      color="primary"
                      label={t('groupHub.occupancyChip', { percent: utilization.avgOccupancy })}
                    />
                  )}
                </Stack>
                <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.25 }}>
                  {nextGame
                    ? t('groupHub.nextGameSummary', {
                      date: formatGameDateShort(nextGame),
                      time: nextGame.time || '',
                      confirmed: nextGame.playersCount,
                      max: nextGame.maxPlayers,
                    })
                    : t('groupHub.noNextGameHint')}
                </Typography>
              </Box>

              <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                <Button
                  variant="contained"
                  color="success"
                  size="small"
                  startIcon={<WhatsAppIcon />}
                  onClick={() => openModalWithMode(nextGame ? 'game_summon' : 'invite')}
                  aria-label={t('groupHub.whatsappButtonAria')}
                >
                  {t('groupHub.whatsappButton')}
                </Button>
                {nextGame ? (
                  <Button
                    variant="outlined"
                    size="small"
                    startIcon={<SoccerIcon />}
                    onClick={() => onOpenGame(nextGame.id)}
                  >
                    {nextGameSpotsLeft !== null && nextGameSpotsLeft > 0
                      ? t('groupHub.spotsLeftCta', { count: nextGameSpotsLeft })
                      : t('groupHub.openNextGame')}
                  </Button>
                ) : canCreateGame ? (
                  <Button
                    variant="outlined"
                    size="small"
                    startIcon={<SoccerIcon />}
                    onClick={onCreateGame}
                  >
                    {t('groupHub.scheduleGame')}
                  </Button>
                ) : null}
              </Stack>
            </Stack>

            {nextGame && nextGameOccupancy !== null && (
              <Box>
                <LinearProgress
                  variant="determinate"
                  value={nextGameOccupancy}
                  color={nextGameOccupancy >= 85 ? 'success' : 'primary'}
                  sx={{ height: 6, borderRadius: 3 }}
                />
              </Box>
            )}

            <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
              <Chip
                size="small"
                clickable
                icon={<ResenhaIcon fontSize="small" />}
                label={t('groupHub.shortcutResenha')}
                onClick={() => onSelectTab(0)}
                variant="outlined"
              />
              <Chip
                size="small"
                clickable
                icon={<PollIcon fontSize="small" />}
                label={t('groupHub.shortcutPolls')}
                onClick={() => onSelectTab(5)}
                variant="outlined"
              />
              <Chip
                size="small"
                clickable
                icon={<CashboxIcon fontSize="small" />}
                label={t('groupHub.shortcutCashbox', {
                  balance: formatBrl(balanceCents / 100),
                })}
                onClick={onOpenCashbox}
                color={balanceCents >= 0 ? 'success' : 'error'}
                variant="outlined"
              />
              <Chip
                size="small"
                clickable
                icon={<LastCallIcon fontSize="small" />}
                label={t('groupHub.shortcutLastCall')}
                onClick={() => openModalWithMode('last_call')}
                variant="outlined"
              />
              <Chip
                size="small"
                clickable
                icon={<InviteIcon fontSize="small" />}
                label={t('groupHub.shortcutInvite')}
                onClick={() => openModalWithMode('invite')}
                variant="outlined"
              />
            </Stack>
          </Stack>
        </CardContent>
      </Card>

      <Dialog
        open={dialogOpen}
        onClose={() => setDialogOpen(false)}
        fullScreen={isMobile}
        fullWidth
        maxWidth="sm"
      >
        <DialogTitle>
          <Stack direction="row" spacing={1} alignItems="center">
            <WhatsAppIcon color="success" />
            <Typography variant="h6" fontWeight={700}>
              {t('groupHub.modalTitle')}
            </Typography>
          </Stack>
        </DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 0.5 }}>
            <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap>
              <Chip
                clickable
                size="small"
                icon={<SoccerIcon fontSize="small" />}
                color={mode === 'game_summon' ? 'success' : 'default'}
                variant={mode === 'game_summon' ? 'filled' : 'outlined'}
                label={t('groupHub.modeGameSummon')}
                onClick={() => setMode('game_summon')}
              />
              <Chip
                clickable
                size="small"
                icon={<LastCallIcon fontSize="small" />}
                color={mode === 'last_call' ? 'warning' : 'default'}
                variant={mode === 'last_call' ? 'filled' : 'outlined'}
                label={t('groupHub.modeLastCall')}
                onClick={() => setMode('last_call')}
              />
              <Chip
                clickable
                size="small"
                icon={<InviteIcon fontSize="small" />}
                color={mode === 'invite' ? 'primary' : 'default'}
                variant={mode === 'invite' ? 'filled' : 'outlined'}
                label={t('groupHub.modeInvite')}
                onClick={() => setMode('invite')}
              />
              <Chip
                clickable
                size="small"
                icon={<CashboxIcon fontSize="small" />}
                color={mode === 'cashbox' ? 'info' : 'default'}
                variant={mode === 'cashbox' ? 'filled' : 'outlined'}
                label={t('groupHub.modeCashbox')}
                onClick={() => setMode('cashbox')}
              />
            </Stack>

            <TextField
              multiline
              minRows={8}
              maxRows={14}
              fullWidth
              label={t('groupHub.messagePreviewLabel')}
              value={draftMessage}
              onChange={(e) => setDraftMessage(e.target.value)}
              helperText={t('groupHub.messagePreviewHint')}
            />
          </Stack>
        </DialogContent>
        <DialogActions sx={{ px: 3, pb: 2, flexWrap: 'wrap', gap: 1 }}>
          <Button onClick={() => setDialogOpen(false)}>
            {t('common.close')}
          </Button>
          <Button
            variant="outlined"
            startIcon={<CopyIcon />}
            onClick={() => void handleCopyMessage()}
            disabled={!draftMessage.trim()}
          >
            {t('groupHub.copyButton')}
          </Button>
          <Button
            variant="contained"
            color="success"
            startIcon={<WhatsAppIcon />}
            onClick={handleOpenWhatsApp}
            disabled={!draftMessage.trim()}
          >
            {t('groupHub.openWhatsAppButton')}
          </Button>
        </DialogActions>
      </Dialog>
    </>
  );
};

import React from 'react';
import { useTranslation } from 'react-i18next';
import {
  Alert,
  Box,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Tab,
  Tabs,
  List,
  ListItem,
  ListItemAvatar,
  ListItemText,
  Typography,
} from '@mui/material';
import { useTheme } from '@mui/material/styles';
import PeopleIcon from '@mui/icons-material/People';
import SoccerIcon from '@mui/icons-material/SportsSoccer';
import { PlayerAvatar, StatusChip } from '../../components/common/GameCard';
import { EmptyState } from '../../components/common/EmptyState';
import { TeamBadge } from '../../components/team/TeamBadge';
import { PAYMENT_STATUS_CONFIG } from '../../types/game';
import type { Game, GameConfirmation } from '../../types/game';

interface TabPanelProps {
  children?: React.ReactNode;
  index: number;
  value: number;
}

const TabPanel: React.FC<TabPanelProps> = ({ children, value, index }) => (
  <Box
    role="tabpanel"
    id={`game-players-tabpanel-${index}`}
    aria-labelledby={`game-players-tab-${index}`}
    hidden={value !== index}
    sx={{ py: 1.5 }}
  >
    {value === index && children}
  </Box>
);

interface GamePlayersSectionProps {
  game: Game;
  confirmedPlayers: GameConfirmation[];
  goalkeepers: GameConfirmation[];
  waitlist: Array<{
    id: string;
    userName: string;
    userPhoto?: string;
    favoriteTeam?: string;
    position?: string | null;
    queuePosition?: number;
  }>;
  waitlistLoading: boolean;
  waitlistError: string | null;
  waitlistAction?: React.ReactNode;
  confirmations: GameConfirmation[];
  tabValue: number;
  onTabChange: (value: number) => void;
  canManage?: boolean;
  currentUserId?: string;
  isAdmin?: boolean;
  manualPresenceLoadingUserId?: string | null;
  onToggleManualPresence?: (player: GameConfirmation) => void;
}

export const GamePlayersSection: React.FC<GamePlayersSectionProps> = ({
  game,
  confirmedPlayers,
  goalkeepers,
  waitlist,
  waitlistLoading,
  waitlistError,
  waitlistAction,
  confirmations,
  tabValue,
  onTabChange,
  canManage = false,
  currentUserId,
  isAdmin = false,
  manualPresenceLoadingUserId = null,
  onToggleManualPresence,
}) => {
  const { t } = useTranslation();
  const theme = useTheme();
  const canToggleManualPresenceInGame =
    canManage &&
    Boolean(onToggleManualPresence) &&
    (game.status === 'CONFIRMED' || game.status === 'LIVE');

  const renderPlayerSecondaryActions = (player: GameConfirmation) => {
    const canTogglePlayerPresence =
      canToggleManualPresenceInGame &&
      !player.checkedIn &&
      (isAdmin || player.userId !== currentUserId);
    const isUpdatingPresence = manualPresenceLoadingUserId === player.userId;

    return (
      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75, flexWrap: 'wrap', justifyContent: 'flex-end' }}>
        {player.checkedIn ? (
          <Chip
            size="small"
            color="success"
            variant="outlined"
            label={t('games.detail.checkedInBadge')}
            sx={{ fontWeight: 700 }}
          />
        ) : canTogglePlayerPresence ? (
          <Chip
            size="small"
            clickable
            onClick={() => onToggleManualPresence?.(player)}
            disabled={Boolean(manualPresenceLoadingUserId)}
            aria-label={t('a11y.toggleManualPresence', { name: player.userName })}
            color={player.wasPresent ? 'success' : 'default'}
            variant={player.wasPresent ? 'filled' : 'outlined'}
            icon={isUpdatingPresence ? <CircularProgress size={12} color="inherit" /> : undefined}
            label={
              player.wasPresent
                ? t('games.detail.manualPresenceMarked')
                : t('games.detail.manualPresenceMark')
            }
            sx={{ fontWeight: 600 }}
          />
        ) : player.wasPresent ? (
          <Chip
            size="small"
            color="success"
            variant="outlined"
            label={t('games.detail.manualPresenceMarked')}
            sx={{ fontWeight: 600 }}
          />
        ) : null}
        <StatusChip status={player.paymentStatus} config={PAYMENT_STATUS_CONFIG} />
      </Box>
    );
  };

  return (
    <>
      <Card sx={{ mb: 2, borderRadius: 3.5, overflow: 'hidden' }}>
        <Tabs
          value={tabValue}
          onChange={(_, v) => onTabChange(v)}
          variant="scrollable"
          scrollButtons="auto"
          allowScrollButtonsMobile
          aria-label={t('a11y.playerLists')}
          sx={{ borderBottom: `1px solid ${theme.palette.divider}`, px: 1 }}
        >
          <Tab id="game-players-tab-0" aria-controls="game-players-tabpanel-0" label={`Confirmados (${confirmedPlayers.length})`} sx={{ fontWeight: 700 }} />
          <Tab id="game-players-tab-1" aria-controls="game-players-tabpanel-1" label={`Goleiros (${goalkeepers.length})`} sx={{ fontWeight: 700 }} />
          <Tab id="game-players-tab-2" aria-controls="game-players-tabpanel-2" label={`Espera (${waitlist.length})`} sx={{ fontWeight: 700 }} />
        </Tabs>

        <TabPanel value={tabValue} index={0}>
          {confirmedPlayers.length === 0 ? (
            <EmptyState
              arte="banco_vazio"
              icon={<PeopleIcon sx={{ fontSize: 48, color: 'text.disabled' }} />}
              title={t('empty.noConfirmedPlayers')}
              description={t('empty.noConfirmedPlayersDesc')}
            />
          ) : (
            <List disablePadding aria-label={t('a11y.confirmedPlayers')}>
              {confirmedPlayers.map((player, index) => (
                <ListItem
                  key={player.id}
                  divider={index < confirmedPlayers.length - 1}
                  secondaryAction={renderPlayerSecondaryActions(player)}
                >
                  <ListItemAvatar>
                    <PlayerAvatar
                      name={player.userName}
                      photoUrl={player.userPhoto}
                      size={44}
                    />
                  </ListItemAvatar>
                  <ListItemText
                    primary={
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75, flexWrap: 'wrap' }}>
                        <Typography variant="subtitle2" fontWeight={700}>{player.userName}</Typography>
                        <TeamBadge teamId={player.favoriteTeam} size={18} />
                        {player.position === 'GOALKEEPER' && (
                          <Chip label="GK" size="small" color="primary" sx={{ height: 20, fontWeight: 700 }} />
                        )}
                      </Box>
                    }
                    secondary={`#${player.confirmationOrder ?? (index + 1)}`}
                  />
                </ListItem>
              ))}
            </List>
          )}
        </TabPanel>

        <TabPanel value={tabValue} index={1}>
          {goalkeepers.length === 0 ? (
            <EmptyState
              arte="banco_vazio"
              icon={<PeopleIcon sx={{ fontSize: 48, color: 'text.disabled' }} />}
              title={t('empty.noGoalkeeper')}
              description={t('empty.noGoalkeeperConfirmed')}
            />
          ) : (
            <List disablePadding>
              {goalkeepers.map((player, index) => (
                <ListItem
                  key={player.id}
                  divider={index < goalkeepers.length - 1}
                  secondaryAction={renderPlayerSecondaryActions(player)}
                >
                  <ListItemAvatar>
                    <PlayerAvatar name={player.userName} photoUrl={player.userPhoto} size={44} />
                  </ListItemAvatar>
                  <ListItemText
                    primary={
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75 }}>
                        <Typography variant="subtitle2" fontWeight={700}>{player.userName}</Typography>
                        <TeamBadge teamId={player.favoriteTeam} size={18} />
                      </Box>
                    }
                    secondary={`#${player.confirmationOrder ?? (index + 1)}`}
                  />
                </ListItem>
              ))}
            </List>
          )}
        </TabPanel>

        <TabPanel value={tabValue} index={2}>
          {waitlistAction && !waitlistLoading && !waitlistError && (
            <Box sx={{ px: 2, pb: 2 }}>{waitlistAction}</Box>
          )}
          {waitlistLoading ? (
            <Box sx={{ display: 'flex', justifyContent: 'center', py: 3 }}>
              <CircularProgress size={28} />
            </Box>
          ) : waitlistError ? (
            <Alert severity="error" sx={{ mx: 2 }}>{waitlistError}</Alert>
          ) : waitlist.length === 0 ? (
            <EmptyState
              arte="banco_vazio"
              icon={<PeopleIcon sx={{ fontSize: 48, color: 'text.disabled' }} />}
              title={t('empty.noWaitlist')}
              description={t('empty.noWaitlistDesc')}
            />
          ) : (
            <List disablePadding>
              {waitlist.map((player, index) => (
                <ListItem key={player.id} divider={index < waitlist.length - 1}>
                  <ListItemAvatar>
                    <PlayerAvatar name={player.userName} photoUrl={player.userPhoto} size={44} />
                  </ListItemAvatar>
                  <ListItemText
                    primary={
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.75 }}>
                        <Typography variant="subtitle2" fontWeight={700}>{player.userName}</Typography>
                        <TeamBadge teamId={player.favoriteTeam} size={18} />
                        {player.position === 'GOALKEEPER' && (
                          <Chip label="GK" size="small" color="primary" variant="outlined" sx={{ height: 20, fontWeight: 700 }} />
                        )}
                      </Box>
                    }
                    secondary={player.queuePosition ? `#${player.queuePosition}` : undefined}
                  />
                </ListItem>
              ))}
            </List>
          )}
        </TabPanel>
      </Card>

      {game.rules && (
        <Card sx={{ mb: 2, borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
            <Typography variant="subtitle1" fontWeight={700} gutterBottom>
              Regras do Jogo
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ whiteSpace: 'pre-wrap' }}>
              {game.rules}
            </Typography>
          </CardContent>
        </Card>
      )}

      {game.status === 'FINISHED' && (game.team1Score !== undefined || game.team2Score !== undefined) && (
        <Card sx={{ mb: 2, borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
            <Typography variant="subtitle1" fontWeight={700} gutterBottom textAlign="center">
              Resultado Final
            </Typography>
            <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 2 }}>
              <Box sx={{ textAlign: 'center', flex: 1 }}>
                <Typography variant="h4" fontWeight={800} sx={{ fontVariantNumeric: 'tabular-nums' }}>
                  {game.team1Score}
                </Typography>
                <Typography variant="body2" color="text.secondary" fontWeight={600}>
                  {game.team1Name || 'Time 1'}
                </Typography>
              </Box>
              <Typography variant="h5" color="text.secondary" fontWeight={700}>
                X
              </Typography>
              <Box sx={{ textAlign: 'center', flex: 1 }}>
                <Typography variant="h4" fontWeight={800} sx={{ fontVariantNumeric: 'tabular-nums' }}>
                  {game.team2Score}
                </Typography>
                <Typography variant="body2" color="text.secondary" fontWeight={600}>
                  {game.team2Name || 'Time 2'}
                </Typography>
              </Box>
            </Box>
            {game.mvpId && (
              <Box sx={{ mt: 2, textAlign: 'center' }}>
                <Chip
                  icon={<SoccerIcon />}
                  label={`MVP: ${confirmations.find((c) => c.userId === game.mvpId)?.userName ?? game.mvpId}`}
                  color="primary"
                  variant="outlined"
                  sx={{ fontWeight: 700, borderRadius: 999 }}
                />
              </Box>
            )}
          </CardContent>
        </Card>
      )}
    </>
  );
};

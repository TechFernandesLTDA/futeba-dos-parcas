import React, {useState} from 'react';
import {
  Alert,
  Box,
  Card,
  CardContent,
  Typography,
  List,
  ListItem,
  ListItemIcon,
  ListItemText,
  Button,
  CircularProgress,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogContentText,
  DialogActions,
  Chip,
  alpha,
} from '@mui/material';
import {
  Google as GoogleIcon,
  Lock as LockIcon,
  Phone as PhoneIcon,
  LinkOutlined as LinkIcon,
  LinkOff as LinkOffIcon,
} from '@mui/icons-material';
import {AppleIcon} from '../common/AppleIcon';
import {useAuth} from '../../contexts/AuthContext';
import {useToast} from '../../contexts/ToastContext';
import {useTranslation} from 'react-i18next';
import {createLogger} from '../../utils/logger';
import {getAuthErrorMessage} from '../../utils/firebaseErrors';

const logger = createLogger('ConnectedAccounts');
const GOOGLE_PROVIDER_ID = 'google.com';
const APPLE_PROVIDER_ID = 'apple.com';
const PASSWORD_PROVIDER_ID = 'password';
const PRIMARY_PROVIDER_IDS = new Set([PASSWORD_PROVIDER_ID, GOOGLE_PROVIDER_ID, APPLE_PROVIDER_ID]);

type FederatedProviderId = typeof GOOGLE_PROVIDER_ID | typeof APPLE_PROVIDER_ID;

// #3189 + Multi-provider: provedores de login que sabemos exibir (senha, Google, Apple, telefone).
const PROVIDER_META: Record<string, {labelKey: string; Icon: React.ElementType}> = {
  password: {labelKey: 'settings.connectedAccounts.providerPassword', Icon: LockIcon},
  'google.com': {labelKey: 'settings.connectedAccounts.providerGoogle', Icon: GoogleIcon},
  'apple.com': {labelKey: 'settings.connectedAccounts.providerApple', Icon: AppleIcon},
  phone: {labelKey: 'settings.connectedAccounts.providerPhone', Icon: PhoneIcon},
};

/**
 * #3189 + Multi-provider: Seção "Contas conectadas" — lista os provedores de login
 * vinculados à conta atual e permite vincular/desvincular Google e Apple. Desvincular
 * um provedor só é permitido se restar outro método primário (senha, Google ou Apple);
 * telefone não conta como primário.
 */
export const ConnectedAccounts: React.FC = () => {
  const {t} = useTranslation();
  const {
    firebaseUser,
    linkGoogleAccount,
    unlinkGoogleAccount,
    linkAppleAccount,
    unlinkAppleAccount,
  } = useAuth();
  const {showSuccess, showError} = useToast();
  const [busyProvider, setBusyProvider] = useState<string | null>(null);
  const [confirmUnlinkProvider, setConfirmUnlinkProvider] = useState<FederatedProviderId | null>(null);

  const providers = firebaseUser?.providerData ?? [];
  // Igualdade exata de identificador de provedor. Estes valores não são URLs;
  // evitar busca por substring também impede provedores com nomes parecidos.
  const hasGoogle = providers.some(({providerId}) => providerId === GOOGLE_PROVIDER_ID);
  const hasApple = providers.some(({providerId}) => providerId === APPLE_PROVIDER_ID);
  const primaryProviderCount = providers.filter(({providerId}) =>
    PRIMARY_PROVIDER_IDS.has(providerId),
  ).length;
  // Guard: só permite desvincular se restar ao menos 1 outro método primário.
  const canUnlinkGoogle = hasGoogle && primaryProviderCount > 1;
  const canUnlinkApple = hasApple && primaryProviderCount > 1;
  const isBusy = busyProvider !== null;

  const handleLink = async (providerId: FederatedProviderId) => {
    setBusyProvider(`link:${providerId}`);
    try {
      if (providerId === APPLE_PROVIDER_ID) {
        await linkAppleAccount();
        showSuccess(t('settings.connectedAccounts.linkAppleSuccess'));
      } else {
        await linkGoogleAccount();
        showSuccess(t('settings.connectedAccounts.linkSuccess'));
      }
    } catch (err) {
      logger.error(`link (${providerId}) falhou:`, err);
      showError(
        getAuthErrorMessage(
          err,
          providerId === APPLE_PROVIDER_ID
            ? t('settings.connectedAccounts.linkAppleError')
            : t('settings.connectedAccounts.linkError'),
        ),
      );
    } finally {
      setBusyProvider(null);
    }
  };

  const handleUnlinkConfirm = async () => {
    const providerId = confirmUnlinkProvider;
    if (!providerId || busyProvider) return;
    setConfirmUnlinkProvider(null);
    setBusyProvider(`unlink:${providerId}`);
    try {
      if (providerId === APPLE_PROVIDER_ID) {
        await unlinkAppleAccount();
        showSuccess(t('settings.connectedAccounts.unlinkAppleSuccess'));
      } else {
        await unlinkGoogleAccount();
        showSuccess(t('settings.connectedAccounts.unlinkSuccess'));
      }
    } catch (err) {
      logger.error(`unlink (${providerId}) falhou:`, err);
      const message = (err as Error)?.message || '';
      // Guard local de método primário — mensagem específica
      if (message === 'app/require-primary-method') {
        showError(t('settings.connectedAccounts.cannotUnlinkWithoutPrimary'));
      } else {
        showError(
          getAuthErrorMessage(
            err,
            providerId === APPLE_PROVIDER_ID
              ? t('settings.connectedAccounts.unlinkAppleError')
              : t('settings.connectedAccounts.unlinkError'),
          ),
        );
      }
    } finally {
      setBusyProvider(null);
    }
  };

  const isAppleUnlinkDialog = confirmUnlinkProvider === APPLE_PROVIDER_ID;

  return (
    <Card sx={{ mb: 2, borderRadius: 3.5 }}>
      <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 1.25 }}>
          <Box
            aria-hidden="true"
            sx={(theme) => ({
              width: 36,
              height: 36,
              borderRadius: 2.5,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              bgcolor: alpha(
                theme.palette.primary.main,
                theme.palette.mode === 'dark' ? 0.14 : 0.1,
              ),
              color: 'primary.main',
              flexShrink: 0,
            })}
          >
            <LinkIcon fontSize="small" />
          </Box>
          <Box sx={{ minWidth: 0 }}>
            <Typography variant="subtitle1" fontWeight={700} sx={{ lineHeight: 1.2 }}>
              {t('settings.connectedAccounts.title')}
            </Typography>
            <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.25 }}>
              {t('settings.connectedAccounts.subtitle')}
            </Typography>
          </Box>
        </Box>
        <Alert severity="info" variant="outlined" role="note" sx={{ mb: 2, py: 0.5, borderRadius: 2.5 }}>
          <Typography variant="caption">
            {t('settings.connectedAccounts.crossPlatformSyncNote')}
          </Typography>
        </Alert>

        <List disablePadding aria-label={t('settings.connectedAccounts.title')}>
          {providers.map((provider) => {
            const meta = PROVIDER_META[provider.providerId];
            const Icon = meta?.Icon ?? LinkIcon;
            const label = meta ? t(meta.labelKey) : provider.providerId;
            return (
              <ListItem
                key={provider.providerId}
                disableGutters
                secondaryAction={
                  <Chip
                    size="small"
                    color="success"
                    variant="outlined"
                    label={t('settings.connectedAccounts.connected')}
                    sx={{ fontWeight: 600 }}
                  />
                }
              >
                <ListItemIcon sx={{ minWidth: 36 }}>
                  <Icon fontSize="small" />
                </ListItemIcon>
                <ListItemText
                  primary={label}
                  primaryTypographyProps={{ fontWeight: 600, fontSize: '0.92rem' }}
                  secondary={provider.email || provider.phoneNumber || undefined}
                />
              </ListItem>
            );
          })}
        </List>

        <Box sx={{ mt: 2, display: 'flex', gap: 1, flexWrap: 'wrap' }}>
          {!hasGoogle && (
            <Button
              variant="outlined"
              size="small"
              startIcon={busyProvider === `link:${GOOGLE_PROVIDER_ID}` ? <CircularProgress size={16} /> : <GoogleIcon />}
              onClick={() => void handleLink(GOOGLE_PROVIDER_ID)}
              disabled={isBusy}
              sx={{ minHeight: 40, borderRadius: 999, px: 2, fontWeight: 600 }}
            >
              {busyProvider === `link:${GOOGLE_PROVIDER_ID}`
                ? t('common.loading')
                : t('settings.connectedAccounts.linkGoogle')}
            </Button>
          )}
          {hasGoogle && (
            <Button
              variant="outlined"
              size="small"
              color="error"
              startIcon={busyProvider === `unlink:${GOOGLE_PROVIDER_ID}` ? <CircularProgress size={16} /> : <LinkOffIcon />}
              onClick={() => setConfirmUnlinkProvider(GOOGLE_PROVIDER_ID)}
              disabled={isBusy || !canUnlinkGoogle}
              title={
                !canUnlinkGoogle
                  ? t('settings.connectedAccounts.cannotUnlinkWithoutPrimary')
                  : undefined
              }
              sx={{ minHeight: 40, borderRadius: 999, px: 2, fontWeight: 600 }}
            >
              {busyProvider === `unlink:${GOOGLE_PROVIDER_ID}`
                ? t('common.loading')
                : t('settings.connectedAccounts.unlinkGoogle')}
            </Button>
          )}

          {!hasApple && (
            <Button
              variant="outlined"
              size="small"
              startIcon={busyProvider === `link:${APPLE_PROVIDER_ID}` ? <CircularProgress size={16} /> : <AppleIcon />}
              onClick={() => void handleLink(APPLE_PROVIDER_ID)}
              disabled={isBusy}
              sx={{ minHeight: 40, borderRadius: 999, px: 2, fontWeight: 600 }}
            >
              {busyProvider === `link:${APPLE_PROVIDER_ID}`
                ? t('common.loading')
                : t('settings.connectedAccounts.linkApple')}
            </Button>
          )}
          {hasApple && (
            <Button
              variant="outlined"
              size="small"
              color="error"
              startIcon={busyProvider === `unlink:${APPLE_PROVIDER_ID}` ? <CircularProgress size={16} /> : <LinkOffIcon />}
              onClick={() => setConfirmUnlinkProvider(APPLE_PROVIDER_ID)}
              disabled={isBusy || !canUnlinkApple}
              title={
                !canUnlinkApple
                  ? t('settings.connectedAccounts.cannotUnlinkWithoutPrimary')
                  : undefined
              }
              sx={{ minHeight: 40, borderRadius: 999, px: 2, fontWeight: 600 }}
            >
              {busyProvider === `unlink:${APPLE_PROVIDER_ID}`
                ? t('common.loading')
                : t('settings.connectedAccounts.unlinkApple')}
            </Button>
          )}

          {((hasGoogle && !canUnlinkGoogle) || (hasApple && !canUnlinkApple)) && (
            <Typography variant="caption" color="text.secondary" sx={{alignSelf: 'center', width: '100%'}}>
              {t('settings.connectedAccounts.cannotUnlinkWithoutPrimary')}
            </Typography>
          )}
        </Box>
      </CardContent>

      <Dialog
        open={confirmUnlinkProvider !== null}
        onClose={() => { if (!busyProvider) setConfirmUnlinkProvider(null); }}
        fullWidth
        maxWidth="xs"
        role="alertdialog"
        aria-labelledby="unlink-provider-title"
        aria-describedby="unlink-provider-desc"
      >
        <DialogTitle id="unlink-provider-title">
          {isAppleUnlinkDialog
            ? t('settings.connectedAccounts.unlinkAppleConfirmTitle')
            : t('settings.connectedAccounts.unlinkConfirmTitle')}
        </DialogTitle>
        <DialogContent>
          <DialogContentText id="unlink-provider-desc">
            {isAppleUnlinkDialog
              ? t('settings.connectedAccounts.unlinkAppleConfirmDesc')
              : t('settings.connectedAccounts.unlinkConfirmDesc')}
          </DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setConfirmUnlinkProvider(null)} disabled={Boolean(busyProvider)} autoFocus>
            {t('common.cancel')}
          </Button>
          <Button onClick={handleUnlinkConfirm} disabled={Boolean(busyProvider)} color="error" variant="contained" startIcon={<LinkOffIcon />}>
            {isAppleUnlinkDialog
              ? t('settings.connectedAccounts.unlinkApple')
              : t('settings.connectedAccounts.unlinkGoogle')}
          </Button>
        </DialogActions>
      </Dialog>
    </Card>
  );
};

export default ConnectedAccounts;

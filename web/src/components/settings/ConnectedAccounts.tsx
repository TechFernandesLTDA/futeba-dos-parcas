import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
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
  TextField,
  IconButton,
  InputAdornment,
  Stack,
  alpha,
} from '@mui/material';
import {
  Google as GoogleIcon,
  Lock as LockIcon,
  Phone as PhoneIcon,
  LinkOutlined as LinkIcon,
  LinkOff as LinkOffIcon,
  Visibility as VisibilityIcon,
  VisibilityOff as VisibilityOffIcon,
  MergeType as MergeIcon,
  Security as SecurityIcon,
  VerifiedUser as VerifiedUserIcon,
} from '@mui/icons-material';
import type { AuthCredential } from 'firebase/auth';
import type { FirebaseError } from 'firebase/app';
import { AppleIcon } from '../common/AppleIcon';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { useTranslation } from 'react-i18next';
import { createLogger } from '../../utils/logger';
import { getAuthErrorMessage, resolveFunctionsErrorMessage } from '../../utils/firebaseErrors';
import { savePendingAccountMerge } from '../../utils/accountMergeSession';

const logger = createLogger('ConnectedAccounts');
const GOOGLE_PROVIDER_ID = 'google.com';
const APPLE_PROVIDER_ID = 'apple.com';
const PASSWORD_PROVIDER_ID = 'password';
const PRIMARY_PROVIDER_IDS = new Set([PASSWORD_PROVIDER_ID, GOOGLE_PROVIDER_ID, APPLE_PROVIDER_ID]);

type FederatedProviderId = typeof GOOGLE_PROVIDER_ID | typeof APPLE_PROVIDER_ID;

const PROVIDER_META: Record<string, { labelKey: string; Icon: React.ElementType }> = {
  password: { labelKey: 'settings.connectedAccounts.providerPassword', Icon: LockIcon },
  'google.com': { labelKey: 'settings.connectedAccounts.providerGoogle', Icon: GoogleIcon },
  'apple.com': { labelKey: 'settings.connectedAccounts.providerApple', Icon: AppleIcon },
  phone: { labelKey: 'settings.connectedAccounts.providerPhone', Icon: PhoneIcon },
};

interface DuplicateCollisionState {
  providerId: FederatedProviderId;
  credential: AuthCredential | null;
  isTargetVerified: boolean;
}

function isCredentialCollisionError(err: unknown): boolean {
  const code = (err as { code?: string })?.code || '';
  if (
    code === 'auth/credential-already-in-use' ||
    code === 'auth/email-already-in-use' ||
    code === 'auth/account-exists-with-different-credential'
  ) {
    return true;
  }
  const message = err instanceof Error ? err.message : '';
  return (
    message === 'auth/credential-already-in-use' ||
    message === 'auth/email-already-in-use'
  );
}

async function extractCollisionCredential(
  err: unknown,
  providerId: FederatedProviderId,
): Promise<AuthCredential | null> {
  const directCred = (err as { credential?: AuthCredential | null })?.credential;
  if (directCred) return directCred;
  try {
    const firebaseAuth = await import('firebase/auth');
    if (
      providerId === GOOGLE_PROVIDER_ID &&
      typeof firebaseAuth.GoogleAuthProvider?.credentialFromError === 'function'
    ) {
      const googleCred = firebaseAuth.GoogleAuthProvider.credentialFromError(err as FirebaseError);
      if (googleCred) return googleCred;
    }
    if (typeof firebaseAuth.OAuthProvider?.credentialFromError === 'function') {
      return firebaseAuth.OAuthProvider.credentialFromError(err as FirebaseError) ?? null;
    }
  } catch (extractErr) {
    logger.debug('Não foi possível extrair OAuthCredential do erro de vínculo:', extractErr);
  }
  return null;
}

/**
 * #3189 + Multi-provider + Unificação Self-Service:
 * Seção "Contas conectadas" — lista provedores vinculados em tempo real via
 * `linkedProviders` (sem clonar `FirebaseUser`), permite definir senha para contas
 * sociais (Google/Apple) e conduz a unificação self-service quando uma conta
 * Google/Apple já existe em outro perfil duplicado.
 */
export const ConnectedAccounts: React.FC = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const {
    firebaseUser,
    user,
    linkedProviders,
    linkGoogleAccount,
    unlinkGoogleAccount,
    linkAppleAccount,
    unlinkAppleAccount,
    linkEmailPassword,
    refreshUser,
    refreshClaims,
  } = useAuth();
  const { showSuccess, showError } = useToast();

  const [busyProvider, setBusyProvider] = useState<string | null>(null);
  const [confirmUnlinkProvider, setConfirmUnlinkProvider] = useState<FederatedProviderId | null>(null);

  // Modal de definição de senha para contas sociais
  const [passwordDialogOpen, setPasswordDialogOpen] = useState(false);
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [passwordTouched, setPasswordTouched] = useState(false);

  // Modal de unificação self-service quando `auth/credential-already-in-use`
  const [duplicateCollision, setDuplicateCollision] = useState<DuplicateCollisionState | null>(null);
  const [mergingAccounts, setMergingAccounts] = useState(false);

  const providers = linkedProviders ?? firebaseUser?.providerData ?? [];
  const hasGoogle = providers.some(({ providerId }) => providerId === GOOGLE_PROVIDER_ID);
  const hasApple = providers.some(({ providerId }) => providerId === APPLE_PROVIDER_ID);
  const hasPassword = providers.some(({ providerId }) => providerId === PASSWORD_PROVIDER_ID);
  const primaryProviderCount = providers.filter(({ providerId }) =>
    PRIMARY_PROVIDER_IDS.has(providerId),
  ).length;
  const canUnlinkGoogle = hasGoogle && primaryProviderCount > 1;
  const canUnlinkApple = hasApple && primaryProviderCount > 1;
  const isBusy = busyProvider !== null || mergingAccounts;

  const accountEmail =
    firebaseUser?.email?.trim() ||
    providers.find((p) => Boolean(p.email))?.email?.trim() ||
    user?.email?.trim() ||
    '';
  const isApplePrivateRelayEmail = accountEmail.toLowerCase().endsWith('@privaterelay.appleid.com');

  const checkTargetVerified = async (): Promise<boolean> => {
    const hasPhone =
      Boolean(firebaseUser?.phoneNumber) ||
      providers.some((p) => p.providerId === 'phone');
    if (!hasPhone) return false;
    if (typeof firebaseUser?.getIdTokenResult === 'function') {
      try {
        const tokenResult = await firebaseUser.getIdTokenResult(false);
        if (
          tokenResult?.claims?.verified === true ||
          tokenResult?.claims?.profileComplete === true
        ) {
          return true;
        }
      } catch (err) {
        logger.debug('Falha ao inspecionar claims para unificação self-service:', err);
      }
    }
    return Boolean((user as { isVerified?: boolean } | null)?.isVerified);
  };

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
      if (isCredentialCollisionError(err)) {
        const [credential, isTargetVerified] = await Promise.all([
          extractCollisionCredential(err, providerId),
          checkTargetVerified(),
        ]);
        setDuplicateCollision({
          providerId,
          credential,
          isTargetVerified,
        });
        return;
      }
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

  const openPasswordDialog = () => {
    setNewPassword('');
    setConfirmPassword('');
    setShowPassword(false);
    setPasswordTouched(false);
    setPasswordDialogOpen(true);
  };

  const closePasswordDialog = () => {
    if (busyProvider === 'link:password') return;
    setPasswordDialogOpen(false);
  };

  const passwordTooShort = newPassword.length < 8;
  const passwordsMismatch = confirmPassword.length > 0 && newPassword !== confirmPassword;
  const isPasswordFormValid = !passwordTooShort && newPassword === confirmPassword && Boolean(accountEmail);

  const handleSetPassword = async () => {
    setPasswordTouched(true);
    if (!accountEmail) {
      showError(t('settings.connectedAccounts.passwordMissingEmail'));
      return;
    }
    if (passwordTooShort) {
      showError(t('settings.connectedAccounts.passwordMinLengthError'));
      return;
    }
    if (newPassword !== confirmPassword) {
      showError(t('settings.connectedAccounts.passwordMismatchError'));
      return;
    }
    if (typeof linkEmailPassword !== 'function') return;

    setBusyProvider('link:password');
    try {
      await linkEmailPassword(newPassword);
      setPasswordDialogOpen(false);
      setNewPassword('');
      setConfirmPassword('');
      showSuccess(t('settings.connectedAccounts.setPasswordSuccess'));
    } catch (err) {
      logger.error('linkEmailPassword falhou:', err);
      showError(getAuthErrorMessage(err, t('settings.connectedAccounts.setPasswordError')));
    } finally {
      setBusyProvider(null);
    }
  };

  const handleExecuteSelfServiceMerge = async () => {
    if (!duplicateCollision || mergingAccounts) return;
    const { providerId, credential } = duplicateCollision;
    setMergingAccounts(true);
    try {
      if (typeof firebaseUser?.getIdToken === 'function') {
        await firebaseUser.getIdToken(true);
      }

      const [
        firebaseAppMod,
        firebaseAuthMod,
        firebaseServiceMod,
        cloudFunctionsMod,
      ] = await Promise.all([
        import('firebase/app'),
        import('firebase/auth'),
        import('../../services/firebase'),
        import('../../services/cloudFunctions'),
      ]);

      const tempAppName = `merge-source-temp-${Date.now()}`;
      const tempApp = firebaseAppMod.initializeApp(firebaseServiceMod.app.options, tempAppName);
      let sourceIdToken = '';

      try {
        const tempAuth = firebaseAuthMod.initializeAuth(tempApp, {
          persistence: firebaseAuthMod.inMemoryPersistence,
          popupRedirectResolver: firebaseAuthMod.browserPopupRedirectResolver,
        });
        const sourceResult = credential
          ? await firebaseAuthMod.signInWithCredential(tempAuth, credential)
          : await firebaseAuthMod.signInWithPopup(
              tempAuth,
              providerId === APPLE_PROVIDER_ID
                ? firebaseServiceMod.appleProvider
                : firebaseServiceMod.googleProvider,
              firebaseAuthMod.browserPopupRedirectResolver,
            );
        sourceIdToken = await sourceResult.user.getIdToken(true);
      } finally {
        await firebaseAppMod.deleteApp(tempApp).catch(() => undefined);
      }

      const mergeReq = await cloudFunctionsMod.requestAccountMerge({ sourceIdToken });
      if (mergeReq.data.status === 'pending_cpf') {
        savePendingAccountMerge(mergeReq.data);
        setDuplicateCollision(null);
        navigate('/onboarding/cpf');
        return;
      }

      await cloudFunctionsMod.completeAccountMerge({ requestId: mergeReq.data.requestId });

      // Conta duplicada unificada e liberada — vincula imediatamente ao perfil principal em 1 fluxo contínuo.
      try {
        if (providerId === APPLE_PROVIDER_ID) {
          await linkAppleAccount();
        } else {
          await linkGoogleAccount();
        }
        await refreshClaims?.();
        await refreshUser?.();
        setDuplicateCollision(null);
        showSuccess(t('settings.connectedAccounts.mergeAndLinkSuccess'));
      } catch (relinkErr) {
        logger.warn('Unificação concluída, mas o vínculo final precisará de nova confirmação:', relinkErr);
        await refreshClaims?.();
        await refreshUser?.();
        setDuplicateCollision(null);
        showSuccess(t('settings.connectedAccounts.mergeCompletedRelinkPending'));
      }
    } catch (err) {
      logger.error('Unificação self-service falhou:', err);
      showError(
        resolveFunctionsErrorMessage(
          err,
          'completeAccountMerge',
          t('settings.connectedAccounts.mergeAccountsError'),
        ),
      );
    } finally {
      setMergingAccounts(false);
    }
  };

  const isAppleUnlinkDialog = confirmUnlinkProvider === APPLE_PROVIDER_ID;
  const isAppleDuplicateDialog = duplicateCollision?.providerId === APPLE_PROVIDER_ID;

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

          {!hasPassword && (
            <ListItem
              disableGutters
              secondaryAction={
                <Chip
                  size="small"
                  variant="outlined"
                  label={t('settings.connectedAccounts.passwordNotSet')}
                  sx={{ fontWeight: 600 }}
                />
              }
            >
              <ListItemIcon sx={{ minWidth: 36 }}>
                <LockIcon fontSize="small" />
              </ListItemIcon>
              <ListItemText
                primary={t('settings.connectedAccounts.providerPassword')}
                primaryTypographyProps={{ fontWeight: 600, fontSize: '0.92rem' }}
                secondary={accountEmail || undefined}
              />
            </ListItem>
          )}
        </List>

        <Box sx={{ mt: 2, display: 'flex', gap: 1, flexWrap: 'wrap' }}>
          {!hasPassword && Boolean(accountEmail) && typeof linkEmailPassword === 'function' && (
            <Button
              variant="outlined"
              size="small"
              startIcon={busyProvider === 'link:password' ? <CircularProgress size={16} /> : <LockIcon />}
              onClick={openPasswordDialog}
              disabled={isBusy}
              sx={{ minHeight: 40, borderRadius: 999, px: 2, fontWeight: 600 }}
            >
              {t('settings.connectedAccounts.setPassword')}
            </Button>
          )}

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
            <Typography variant="caption" color="text.secondary" sx={{ alignSelf: 'center', width: '100%' }}>
              {t('settings.connectedAccounts.cannotUnlinkWithoutPrimary')}
            </Typography>
          )}
        </Box>

        <Box sx={{ mt: 2, pt: 1.5, borderTop: 1, borderColor: 'divider' }}>
          <Button
            variant="text"
            size="small"
            startIcon={<SecurityIcon fontSize="small" />}
            onClick={() => navigate('/settings/security')}
            sx={{ minHeight: 40, borderRadius: 999, px: 1.5, fontWeight: 700 }}
          >
            {t('settings.connectedAccounts.securityCenterLink')}
          </Button>
        </Box>
      </CardContent>

      {/* Dialog: Desvincular Google / Apple */}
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
          <Button
            onClick={handleUnlinkConfirm}
            disabled={Boolean(busyProvider)}
            color="error"
            variant="contained"
            startIcon={<LinkOffIcon />}
          >
            {isAppleUnlinkDialog
              ? t('settings.connectedAccounts.unlinkApple')
              : t('settings.connectedAccounts.unlinkGoogle')}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Dialog: Definir Senha para Contas Sociais */}
      <Dialog
        open={passwordDialogOpen}
        onClose={closePasswordDialog}
        fullWidth
        maxWidth="xs"
        aria-labelledby="set-password-dialog-title"
      >
        <DialogTitle id="set-password-dialog-title">
          {t('settings.connectedAccounts.setPasswordTitle')}
        </DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 0.5 }}>
            <DialogContentText>
              {t('settings.connectedAccounts.setPasswordDesc', { email: accountEmail })}
            </DialogContentText>
            {isApplePrivateRelayEmail && (
              <Alert severity="warning" variant="outlined">
                <Typography variant="caption">
                  {t('settings.connectedAccounts.appleRelayPasswordNotice')}
                </Typography>
              </Alert>
            )}
            <TextField
              label={t('settings.connectedAccounts.newPasswordLabel')}
              type={showPassword ? 'text' : 'password'}
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              onBlur={() => setPasswordTouched(true)}
              error={passwordTouched && passwordTooShort}
              helperText={
                passwordTouched && passwordTooShort
                  ? t('settings.connectedAccounts.passwordMinLengthError')
                  : undefined
              }
              fullWidth
              autoComplete="new-password"
              disabled={busyProvider === 'link:password'}
              InputProps={{
                endAdornment: (
                  <InputAdornment position="end">
                    <IconButton
                      size="small"
                      onClick={() => setShowPassword((prev) => !prev)}
                      aria-label={t('a11y.togglePasswordVisibility')}
                    >
                      {showPassword ? <VisibilityOffIcon fontSize="small" /> : <VisibilityIcon fontSize="small" />}
                    </IconButton>
                  </InputAdornment>
                ),
              }}
            />
            <TextField
              label={t('settings.connectedAccounts.confirmPasswordLabel')}
              type={showPassword ? 'text' : 'password'}
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
              error={passwordsMismatch}
              helperText={
                passwordsMismatch
                  ? t('settings.connectedAccounts.passwordMismatchError')
                  : undefined
              }
              fullWidth
              autoComplete="new-password"
              disabled={busyProvider === 'link:password'}
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={closePasswordDialog} disabled={busyProvider === 'link:password'}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            onClick={() => void handleSetPassword()}
            disabled={!isPasswordFormValid || busyProvider === 'link:password'}
            startIcon={busyProvider === 'link:password' ? <CircularProgress size={16} color="inherit" /> : <LockIcon />}
          >
            {t('settings.connectedAccounts.setPassword')}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Dialog: Unificação Multi-Account Self-Service quando `auth/credential-already-in-use` */}
      <Dialog
        open={duplicateCollision !== null}
        onClose={() => { if (!mergingAccounts) setDuplicateCollision(null); }}
        fullWidth
        maxWidth="sm"
        aria-labelledby="duplicate-account-merge-title"
      >
        <DialogTitle id="duplicate-account-merge-title">
          {isAppleDuplicateDialog
            ? t('settings.connectedAccounts.duplicateDialogTitleApple')
            : t('settings.connectedAccounts.duplicateDialogTitleGoogle')}
        </DialogTitle>
        <DialogContent>
          <DialogContentText>
            {duplicateCollision?.isTargetVerified
              ? t('settings.connectedAccounts.duplicateVerifiedDesc')
              : t('settings.connectedAccounts.duplicateUnverifiedDesc')}
          </DialogContentText>
        </DialogContent>
        <DialogActions sx={{ px: 3, pb: 2, flexWrap: 'wrap', gap: 1 }}>
          <Button
            onClick={() => setDuplicateCollision(null)}
            disabled={mergingAccounts}
          >
            {t('common.cancel')}
          </Button>
          {duplicateCollision?.isTargetVerified ? (
            <Button
              variant="contained"
              onClick={() => void handleExecuteSelfServiceMerge()}
              disabled={mergingAccounts}
              startIcon={mergingAccounts ? <CircularProgress size={16} color="inherit" /> : <MergeIcon />}
            >
              {mergingAccounts
                ? t('settings.connectedAccounts.mergingAccounts')
                : t('settings.connectedAccounts.mergeAccountsNow')}
            </Button>
          ) : (
            <Button
              variant="contained"
              onClick={() => {
                setDuplicateCollision(null);
                navigate(firebaseUser?.phoneNumber ? '/onboarding/cpf' : '/onboarding/phone');
              }}
              startIcon={<VerifiedUserIcon />}
            >
              {t('settings.connectedAccounts.completeVerificationToMerge')}
            </Button>
          )}
        </DialogActions>
      </Dialog>
    </Card>
  );
};

export default ConnectedAccounts;

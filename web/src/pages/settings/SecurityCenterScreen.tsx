import React, { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  Divider,
  LinearProgress,
  List,
  ListItem,
  ListItemIcon,
  ListItemText,
  Skeleton,
  Stack,
  TextField,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  CheckCircle as CheckCircleIcon,
  ContentCopy as CopyIcon,
  DeleteOutline as DeleteIcon,
  Devices as DevicesIcon,
  Download as DownloadIcon,
  ErrorOutline as ErrorOutlineIcon,
  Fingerprint as FingerprintIcon,
  History as HistoryIcon,
  Key as KeyIcon,
  Logout as LogoutIcon,
  PhonelinkLock as PhonelinkLockIcon,
  QrCode2 as QrCodeIcon,
  Security as SecurityIcon,
  Shield as ShieldIcon,
  VerifiedUser as VerifiedUserIcon,
} from '@mui/icons-material';
import { useTranslation } from 'react-i18next';
import { PageContainer } from '../../components/common/PageContainer';
import { ScreenHeader } from '../../components/common/ScreenHeader';
import { ErrorState } from '../../components/common/ErrorState';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import {
  confirmTotpMfa,
  disableTotpMfa,
  enrollTotpMfa,
  getSecurityCenterState,
  regenerateRecoveryCodes,
  revokeAllOtherSessions,
  revokeUserPasskey,
  type PasskeySummary,
  type SecurityAuditEvent,
  type SecurityCenterStateResponse,
} from '../../services/cloudFunctions';
import {
  isPasskeySupported,
  registerPasskeyOnWeb,
} from '../../services/passkeyService';
import { verifyMlDsa65SignatureLocal } from '../../utils/pqcClient';
import { resolveFunctionsErrorMessage } from '../../utils/firebaseErrors';
import { createLogger } from '../../utils/logger';

const logger = createLogger('SecurityCenterScreen');

type LocalVerifyStatus = 'verifying' | 'valid' | 'invalid';

function formatIsoDate(value: string, locale: string): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '—';
  return date.toLocaleString(locale, {
    dateStyle: 'short',
    timeStyle: 'short',
  });
}

function downloadRecoveryCodesTxt(codes: string[]): void {
  const content = [
    'Futeba dos Parças — Códigos de recuperação 2FA (TOTP)',
    'Guarde este arquivo em local seguro. Cada código só pode ser usado uma vez.',
    '',
    ...codes,
    '',
  ].join('\n');
  const blob = new Blob([content], { type: 'text/plain;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = 'futeba-dos-parcas-codigos-recuperacao-2fa.txt';
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  URL.revokeObjectURL(url);
}

export const SecurityCenterScreen: React.FC = () => {
  const { t, i18n } = useTranslation();
  const theme = useTheme();
  const goBack = useNavigateBack();
  const { user } = useAuth();
  const { showSuccess, showError } = useToast();
  useDocumentTitle(t('page.title.securityCenter'));

  const [state, setState] = useState<SecurityCenterStateResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  // Passkeys
  const passkeySupported = isPasskeySupported();
  const [deviceName, setDeviceName] = useState('');
  const [registeringPasskey, setRegisteringPasskey] = useState(false);
  const [passkeyToRevoke, setPasskeyToRevoke] = useState<PasskeySummary | null>(null);
  const [revokingPasskey, setRevokingPasskey] = useState(false);

  // 2FA TOTP
  const [enrollingTotp, setEnrollingTotp] = useState(false);
  const [enrollData, setEnrollData] = useState<{
    otpauthUri: string;
    manualSecret: string;
    qrDataUrl: string;
  } | null>(null);
  const [confirmCode, setConfirmCode] = useState('');
  const [confirmingTotp, setConfirmingTotp] = useState(false);
  const [recoveryCodesDialog, setRecoveryCodesDialog] = useState<string[] | null>(null);

  const [regenDialogOpen, setRegenDialogOpen] = useState(false);
  const [regenCode, setRegenCode] = useState('');
  const [regeneratingCodes, setRegeneratingCodes] = useState(false);

  const [disableDialogOpen, setDisableDialogOpen] = useState(false);
  const [disableCode, setDisableCode] = useState('');
  const [disablingTotp, setDisablingTotp] = useState(false);

  // Sessões
  const [revokeSessionsDialogOpen, setRevokeSessionsDialogOpen] = useState(false);
  const [revokingSessions, setRevokingSessions] = useState(false);

  // Verificação local ML-DSA-65
  const [verifyStatuses, setVerifyStatuses] = useState<Record<string, LocalVerifyStatus>>({});

  const loadState = useCallback(async () => {
    setError(null);
    setLoading(true);
    try {
      const res = await getSecurityCenterState();
      setState(res.data);
    } catch (err) {
      logger.error('Erro ao carregar Central de Segurança:', err);
      setError(
        resolveFunctionsErrorMessage(err, 'getSecurityCenterState', t('securityCenter.loadError')),
      );
    } finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    if (!user) return;
    let cancelled = false;
    (async () => {
      try {
        const res = await getSecurityCenterState();
        if (!cancelled) {
          setState(res.data);
          setError(null);
        }
      } catch (err) {
        if (!cancelled) {
          logger.error('Erro ao carregar Central de Segurança:', err);
          setError(
            resolveFunctionsErrorMessage(
              err,
              'getSecurityCenterState',
              t('securityCenter.loadError'),
            ),
          );
        }
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [user, t]);

  const handleRegisterPasskey = async () => {
    if (!passkeySupported || registeringPasskey) return;
    setRegisteringPasskey(true);
    try {
      const label = deviceName.trim() || 'Navegador Web';
      await registerPasskeyOnWeb(label);
      setDeviceName('');
      showSuccess(t('securityCenter.passkeyRegisterSuccess'));
      await loadState();
    } catch (err) {
      logger.error('Erro ao cadastrar passkey:', err);
      showError(
        resolveFunctionsErrorMessage(
          err,
          'verifyPasskeyRegistration',
          t('securityCenter.passkeyRegisterError'),
        ),
      );
    } finally {
      setRegisteringPasskey(false);
    }
  };

  const handleConfirmRevokePasskey = async () => {
    if (!passkeyToRevoke || revokingPasskey) return;
    setRevokingPasskey(true);
    try {
      await revokeUserPasskey({ credentialId: passkeyToRevoke.credentialId });
      setPasskeyToRevoke(null);
      showSuccess(t('securityCenter.passkeyRevokeSuccess'));
      await loadState();
    } catch (err) {
      logger.error('Erro ao revogar passkey:', err);
      showError(
        resolveFunctionsErrorMessage(
          err,
          'revokeUserPasskey',
          t('securityCenter.passkeyRevokeError'),
        ),
      );
    } finally {
      setRevokingPasskey(false);
    }
  };

  const handleStartTotpEnroll = async () => {
    if (enrollingTotp) return;
    setEnrollingTotp(true);
    try {
      const res = await enrollTotpMfa();
      const { otpauthUri, manualSecret } = res.data;
      let qrDataUrl = '';
      try {
        const QRCode = await import('qrcode');
        qrDataUrl = await QRCode.toDataURL(otpauthUri, {
          width: 220,
          margin: 2,
          errorCorrectionLevel: 'M',
        });
      } catch (qrErr) {
        logger.warn('Falha ao gerar QR code localmente:', qrErr);
      }
      setConfirmCode('');
      setEnrollData({ otpauthUri, manualSecret, qrDataUrl });
    } catch (err) {
      logger.error('Erro ao iniciar 2FA TOTP:', err);
      showError(
        resolveFunctionsErrorMessage(err, 'enrollTotpMfa', t('securityCenter.totpEnrollError')),
      );
    } finally {
      setEnrollingTotp(false);
    }
  };

  const handleConfirmTotp = async () => {
    const cleaned = confirmCode.replace(/\s+/g, '');
    if (cleaned.length !== 6 || confirmingTotp) return;
    setConfirmingTotp(true);
    try {
      const res = await confirmTotpMfa({ code: cleaned });
      setEnrollData(null);
      setConfirmCode('');
      setRecoveryCodesDialog(res.data.recoveryCodes);
      showSuccess(t('securityCenter.totpConfirmSuccess'));
      await loadState();
    } catch (err) {
      logger.error('Erro ao confirmar 2FA TOTP:', err);
      showError(
        resolveFunctionsErrorMessage(err, 'confirmTotpMfa', t('securityCenter.totpConfirmError')),
      );
    } finally {
      setConfirmingTotp(false);
    }
  };

  const handleRegenerateCodes = async () => {
    const cleaned = regenCode.replace(/\s+/g, '');
    if (cleaned.length !== 6 || regeneratingCodes) return;
    setRegeneratingCodes(true);
    try {
      const res = await regenerateRecoveryCodes({ code: cleaned });
      setRegenDialogOpen(false);
      setRegenCode('');
      setRecoveryCodesDialog(res.data.recoveryCodes);
      showSuccess(t('securityCenter.totpRegenerateSuccess'));
      await loadState();
    } catch (err) {
      logger.error('Erro ao regenerar códigos:', err);
      showError(
        resolveFunctionsErrorMessage(
          err,
          'regenerateRecoveryCodes',
          t('securityCenter.totpRegenerateError'),
        ),
      );
    } finally {
      setRegeneratingCodes(false);
    }
  };

  const handleDisableTotp = async () => {
    const cleaned = disableCode.trim();
    if (!cleaned || disablingTotp) return;
    setDisablingTotp(true);
    try {
      await disableTotpMfa({ code: cleaned });
      setDisableDialogOpen(false);
      setDisableCode('');
      showSuccess(t('securityCenter.totpDisableSuccess'));
      await loadState();
    } catch (err) {
      logger.error('Erro ao desativar 2FA:', err);
      showError(
        resolveFunctionsErrorMessage(err, 'disableTotpMfa', t('securityCenter.totpDisableError')),
      );
    } finally {
      setDisablingTotp(false);
    }
  };

  const handleRevokeAllOtherSessions = async () => {
    if (revokingSessions) return;
    setRevokingSessions(true);
    try {
      const res = await revokeAllOtherSessions();
      setRevokeSessionsDialogOpen(false);
      showSuccess(t('securityCenter.sessionsRevokeSuccess', { count: res.data.revokedCount }));
      await loadState();
    } catch (err) {
      logger.error('Erro ao encerrar sessões:', err);
      showError(
        resolveFunctionsErrorMessage(
          err,
          'revokeAllOtherSessions',
          t('securityCenter.sessionsRevokeError'),
        ),
      );
    } finally {
      setRevokingSessions(false);
    }
  };

  const handleCopyText = async (value: string, successKey: string) => {
    try {
      await navigator.clipboard.writeText(value);
      showSuccess(t(successKey));
    } catch {
      showError(t('common.error'));
    }
  };

  const handleVerifyEventLocal = async (event: SecurityAuditEvent) => {
    const pubKey = state?.pqcPosture.publicKeys.mlDsa65PublicKey;
    const sig = event.signature?.mlDsa65Sig;
    if (!pubKey || !sig || !event.canonicalPayload) {
      setVerifyStatuses((prev) => ({ ...prev, [event.id]: 'invalid' }));
      return;
    }

    setVerifyStatuses((prev) => ({ ...prev, [event.id]: 'verifying' }));
    const valid = await verifyMlDsa65SignatureLocal(event.canonicalPayload, sig, pubKey);
    setVerifyStatuses((prev) => ({ ...prev, [event.id]: valid ? 'valid' : 'invalid' }));
  };

  const renderSectionIcon = (icon: React.ReactNode, color: string) => (
    <Box
      aria-hidden="true"
      sx={{
        width: 38,
        height: 38,
        borderRadius: 2.25,
        display: 'grid',
        placeItems: 'center',
        bgcolor: alpha(color, theme.palette.mode === 'dark' ? 0.18 : 0.12),
        color,
        flexShrink: 0,
      }}
    >
      {icon}
    </Box>
  );

  const score = state?.securityScore ?? 0;
  const scoreColor =
    score >= 80
      ? theme.palette.success.main
      : score >= 50
        ? theme.palette.warning.main
        : theme.palette.error.main;
  const scoreMuiColor: 'success' | 'warning' | 'error' =
    score >= 80 ? 'success' : score >= 50 ? 'warning' : 'error';
  const scoreLevelLabel =
    score >= 80
      ? t('securityCenter.scoreLevelHigh')
      : score >= 50
        ? t('securityCenter.scoreLevelMedium')
        : t('securityCenter.scoreLevelLow');

  return (
    <Box sx={{ pb: 4 }}>
      <ScreenHeader
        title={t('securityCenter.title')}
        maxWidth="form"
        onBack={goBack}
        backAriaLabel={t('common.back')}
      />

      <PageContainer maxWidth="form" sx={{ pt: { xs: 2, md: 3 } }}>
        {error ? (
          <ErrorState message={error} onRetry={() => void loadState()} />
        ) : loading || !state ? (
          <Stack spacing={2}>
            <Skeleton variant="rectangular" height={132} sx={{ borderRadius: 3.5 }} />
            <Skeleton variant="rectangular" height={116} sx={{ borderRadius: 3.5 }} />
            <Skeleton variant="rectangular" height={200} sx={{ borderRadius: 3.5 }} />
          </Stack>
        ) : (
          <Stack spacing={2.5}>
            {/* Score de Segurança */}
            <Card sx={{ borderRadius: 3.5 }}>
              <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
                <Box
                  sx={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: 2,
                    mb: 1.5,
                  }}
                >
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
                    {renderSectionIcon(<ShieldIcon fontSize="small" />, scoreColor)}
                    <Box>
                      <Typography variant="subtitle1" fontWeight={700}>
                        {t('securityCenter.scoreTitle')}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {scoreLevelLabel}
                      </Typography>
                    </Box>
                  </Box>
                  <Typography
                    variant="h4"
                    fontWeight={800}
                    sx={{ color: scoreColor }}
                    aria-label={`${score} / 100`}
                  >
                    {score}
                    <Typography component="span" variant="body2" color="text.secondary">
                      /100
                    </Typography>
                  </Typography>
                </Box>
                <LinearProgress
                  variant="determinate"
                  value={score}
                  color={scoreMuiColor}
                  sx={{ height: 10, borderRadius: 999, mb: 2 }}
                />
                <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1 }}>
                  {(
                    [
                      ['pqcActive', state.breakdown.pqcActive],
                      ['passkey', state.breakdown.passkey],
                      ['mfaEnabled', state.breakdown.mfaEnabled],
                      ['multipleProviders', state.breakdown.multipleProviders],
                      ['emailVerified', state.breakdown.emailVerified],
                      ['cpfVerified', state.breakdown.cpfVerified],
                    ] as const
                  ).map(([key, active]) => (
                    <Chip
                      key={key}
                      size="small"
                      icon={active ? <CheckCircleIcon /> : undefined}
                      label={t(`securityCenter.scoreItems.${key}`)}
                      color={active ? 'success' : 'default'}
                      variant={active ? 'filled' : 'outlined'}
                      sx={{ fontWeight: 600 }}
                    />
                  ))}
                </Box>
              </CardContent>
            </Card>

            {/* Selo Pós-Quântico Ativo */}
            <Card
              sx={{
                borderRadius: 3.5,
                border: 1,
                borderColor: alpha(theme.palette.primary.main, 0.35),
                bgcolor: alpha(
                  theme.palette.primary.main,
                  theme.palette.mode === 'dark' ? 0.1 : 0.04,
                ),
              }}
            >
              <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 1.25 }}>
                  {renderSectionIcon(<VerifiedUserIcon fontSize="small" />, theme.palette.primary.main)}
                  <Box>
                    <Typography variant="subtitle1" fontWeight={700}>
                      {t('securityCenter.pqcTitle')}
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {t('securityCenter.pqcDesc')}
                    </Typography>
                  </Box>
                </Box>
                <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1, mt: 1 }}>
                  <Chip
                    size="small"
                    color="primary"
                    variant="outlined"
                    label="NIST FIPS 203 (ML-KEM-768)"
                    sx={{ fontWeight: 600 }}
                  />
                  <Chip
                    size="small"
                    color="primary"
                    variant="outlined"
                    label="NIST FIPS 204 (ML-DSA-65)"
                    sx={{ fontWeight: 600 }}
                  />
                  <Chip
                    size="small"
                    color="secondary"
                    variant="outlined"
                    label="X25519/Ed25519"
                    sx={{ fontWeight: 600 }}
                  />
                </Box>
                <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 1.25 }}>
                  {t('securityCenter.pqcKeyId', { keyId: state.pqcPosture.publicKeys.keyId })}
                </Typography>
              </CardContent>
            </Card>

            {/* Passkeys (WebAuthn) */}
            <Card sx={{ borderRadius: 3.5 }}>
              <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 1.5 }}>
                  {renderSectionIcon(<FingerprintIcon fontSize="small" />, theme.palette.info.main)}
                  <Box>
                    <Typography variant="subtitle1" fontWeight={700}>
                      {t('securityCenter.passkeysTitle')}
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {t('securityCenter.passkeysDesc')}
                    </Typography>
                  </Box>
                </Box>

                {!passkeySupported && (
                  <Alert severity="info" sx={{ mb: 2, borderRadius: 2 }}>
                    {t('securityCenter.passkeysUnsupported')}
                  </Alert>
                )}

                <Box
                  sx={{
                    display: 'flex',
                    flexDirection: { xs: 'column', sm: 'row' },
                    gap: 1.25,
                    mb: 2,
                  }}
                >
                  <TextField
                    size="small"
                    fullWidth
                    label={t('securityCenter.passkeyDeviceLabel')}
                    placeholder={t('securityCenter.passkeyDevicePlaceholder')}
                    value={deviceName}
                    onChange={(e) => setDeviceName(e.target.value)}
                    disabled={!passkeySupported || registeringPasskey}
                    inputProps={{ maxLength: 64 }}
                  />
                  <Button
                    variant="contained"
                    onClick={() => void handleRegisterPasskey()}
                    disabled={!passkeySupported || registeringPasskey}
                    startIcon={
                      registeringPasskey ? (
                        <CircularProgress size={16} color="inherit" />
                      ) : (
                        <KeyIcon />
                      )
                    }
                    sx={{ minHeight: 40, borderRadius: 999, px: 2.5, whiteSpace: 'nowrap' }}
                  >
                    {t('securityCenter.passkeyRegister')}
                  </Button>
                </Box>

                {state.passkeys.length === 0 ? (
                  <Typography variant="body2" color="text.secondary">
                    {t('securityCenter.passkeyEmpty')}
                  </Typography>
                ) : (
                  <List disablePadding>
                    {state.passkeys.map((pk, idx) => (
                      <React.Fragment key={pk.credentialId}>
                        {idx > 0 && <Divider component="li" />}
                        <ListItem
                          disableGutters
                          secondaryAction={
                            <Button
                              size="small"
                              color="error"
                              startIcon={<DeleteIcon fontSize="small" />}
                              onClick={() => setPasskeyToRevoke(pk)}
                            >
                              {t('securityCenter.passkeyRevoke')}
                            </Button>
                          }
                        >
                          <ListItemIcon sx={{ minWidth: 36 }}>
                            <KeyIcon fontSize="small" color="action" />
                          </ListItemIcon>
                          <ListItemText
                            primary={
                              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                                <Typography variant="body2" fontWeight={600}>
                                  {pk.deviceName}
                                </Typography>
                                <Chip size="small" label={pk.platform.toUpperCase()} variant="outlined" />
                                <Chip
                                  size="small"
                                  color={pk.backedUp ? 'success' : 'default'}
                                  variant="outlined"
                                  label={
                                    pk.backedUp
                                      ? t('securityCenter.passkeyBackedUp')
                                      : t('securityCenter.passkeyDeviceOnly')
                                  }
                                />
                              </Box>
                            }
                            secondary={t('securityCenter.passkeyLastUsed', {
                              date: formatIsoDate(pk.lastUsedAt || pk.createdAt, i18n.language),
                            })}
                          />
                        </ListItem>
                      </React.Fragment>
                    ))}
                  </List>
                )}
              </CardContent>
            </Card>

            {/* 2FA TOTP */}
            <Card sx={{ borderRadius: 3.5 }}>
              <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
                <Box
                  sx={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: 1.5,
                    flexWrap: 'wrap',
                    mb: 1.5,
                  }}
                >
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
                    {renderSectionIcon(
                      <PhonelinkLockIcon fontSize="small" />,
                      state.mfaEnabled ? theme.palette.success.main : theme.palette.warning.main,
                    )}
                    <Box>
                      <Typography variant="subtitle1" fontWeight={700}>
                        {t('securityCenter.totpTitle')}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {t('securityCenter.totpDesc')}
                      </Typography>
                    </Box>
                  </Box>
                  <Chip
                    size="small"
                    color={state.mfaEnabled ? 'success' : 'default'}
                    label={
                      state.mfaEnabled
                        ? t('securityCenter.totpEnabled')
                        : t('securityCenter.totpDisabled')
                    }
                    sx={{ fontWeight: 700 }}
                  />
                </Box>

                {state.mfaEnabled ? (
                  <Stack spacing={1.5}>
                    <Typography variant="body2" color="text.secondary">
                      {t('securityCenter.totpCodesRemaining', {
                        count: state.recoveryCodesRemaining,
                      })}
                    </Typography>
                    <Box sx={{ display: 'flex', gap: 1.25, flexWrap: 'wrap' }}>
                      <Button
                        variant="outlined"
                        size="small"
                        onClick={() => {
                          setRegenCode('');
                          setRegenDialogOpen(true);
                        }}
                        sx={{ borderRadius: 999, minHeight: 40 }}
                      >
                        {t('securityCenter.totpRegenerate')}
                      </Button>
                      <Button
                        variant="outlined"
                        color="error"
                        size="small"
                        onClick={() => {
                          setDisableCode('');
                          setDisableDialogOpen(true);
                        }}
                        sx={{ borderRadius: 999, minHeight: 40 }}
                      >
                        {t('securityCenter.totpDisable')}
                      </Button>
                    </Box>
                  </Stack>
                ) : !enrollData ? (
                  <Button
                    variant="contained"
                    startIcon={
                      enrollingTotp ? (
                        <CircularProgress size={16} color="inherit" />
                      ) : (
                        <QrCodeIcon />
                      )
                    }
                    onClick={() => void handleStartTotpEnroll()}
                    disabled={enrollingTotp}
                    sx={{ borderRadius: 999, minHeight: 44 }}
                  >
                    {t('securityCenter.totpStart')}
                  </Button>
                ) : (
                  <Stack spacing={2}>
                    <Typography variant="body2" color="text.secondary">
                      {t('securityCenter.totpScanQr')}
                    </Typography>
                    {enrollData.qrDataUrl && (
                      <Box
                        sx={{
                          display: 'inline-flex',
                          p: 1.5,
                          borderRadius: 2.5,
                          bgcolor: theme.palette.common.white,
                          border: 1,
                          borderColor: 'divider',
                          alignSelf: 'flex-start',
                        }}
                      >
                        <Box
                          component="img"
                          src={enrollData.qrDataUrl}
                          alt="QR Code 2FA TOTP"
                          sx={{ width: 200, height: 200, display: 'block' }}
                        />
                      </Box>
                    )}
                    <Box sx={{ display: 'flex', gap: 1, alignItems: 'center', flexWrap: 'wrap' }}>
                      <TextField
                        size="small"
                        label={t('securityCenter.totpManualKey')}
                        value={enrollData.manualSecret}
                        InputProps={{ readOnly: true }}
                        sx={{ minWidth: { xs: '100%', sm: 280 } }}
                      />
                      <Button
                        variant="outlined"
                        startIcon={<CopyIcon fontSize="small" />}
                        onClick={() =>
                          void handleCopyText(enrollData.manualSecret, 'securityCenter.totpKeyCopied')
                        }
                        sx={{ borderRadius: 999, minHeight: 40 }}
                      >
                        {t('securityCenter.totpCopyKey')}
                      </Button>
                    </Box>
                    <Box sx={{ display: 'flex', gap: 1.25, flexWrap: 'wrap', alignItems: 'center' }}>
                      <TextField
                        size="small"
                        label={t('securityCenter.totpCodeLabel')}
                        value={confirmCode}
                        onChange={(e) => setConfirmCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                        inputProps={{ inputMode: 'numeric', maxLength: 6 }}
                        disabled={confirmingTotp}
                        sx={{ width: 180 }}
                      />
                      <Button
                        variant="contained"
                        onClick={() => void handleConfirmTotp()}
                        disabled={confirmCode.length !== 6 || confirmingTotp}
                        startIcon={
                          confirmingTotp ? <CircularProgress size={16} color="inherit" /> : undefined
                        }
                        sx={{ borderRadius: 999, minHeight: 40 }}
                      >
                        {t('securityCenter.totpConfirm')}
                      </Button>
                      <Button
                        variant="text"
                        onClick={() => setEnrollData(null)}
                        disabled={confirmingTotp}
                      >
                        {t('common.cancel')}
                      </Button>
                    </Box>
                  </Stack>
                )}
              </CardContent>
            </Card>

            {/* Sessões Ativas */}
            <Card sx={{ borderRadius: 3.5 }}>
              <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
                <Box
                  sx={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: 1.5,
                    flexWrap: 'wrap',
                    mb: 1.5,
                  }}
                >
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
                    {renderSectionIcon(<DevicesIcon fontSize="small" />, theme.palette.secondary.main)}
                    <Box>
                      <Typography variant="subtitle1" fontWeight={700}>
                        {t('securityCenter.sessionsTitle')}
                      </Typography>
                      <Typography variant="caption" color="text.secondary">
                        {t('securityCenter.sessionsDesc')}
                      </Typography>
                    </Box>
                  </Box>
                  <Button
                    variant="outlined"
                    color="error"
                    size="small"
                    startIcon={<LogoutIcon fontSize="small" />}
                    onClick={() => setRevokeSessionsDialogOpen(true)}
                    disabled={state.activeSessions.length === 0}
                    sx={{ borderRadius: 999, minHeight: 40 }}
                  >
                    {t('securityCenter.sessionsRevokeAll')}
                  </Button>
                </Box>

                {state.activeSessions.length === 0 ? (
                  <Typography variant="body2" color="text.secondary">
                    {t('securityCenter.sessionsEmpty')}
                  </Typography>
                ) : (
                  <List disablePadding>
                    {state.activeSessions.map((session, idx) => (
                      <React.Fragment key={session.sessionId}>
                        {idx > 0 && <Divider component="li" />}
                        <ListItem disableGutters>
                          <ListItemIcon sx={{ minWidth: 36 }}>
                            <DevicesIcon fontSize="small" color="action" />
                          </ListItemIcon>
                          <ListItemText
                            primary={
                              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                                <Typography variant="body2" fontWeight={600}>
                                  {session.deviceLabel}
                                </Typography>
                                <Chip size="small" label={session.platform.toUpperCase()} variant="outlined" />
                                <Chip size="small" label={session.authMethod} variant="outlined" />
                              </Box>
                            }
                            secondary={formatIsoDate(session.lastSeenAt, i18n.language)}
                          />
                        </ListItem>
                      </React.Fragment>
                    ))}
                  </List>
                )}
              </CardContent>
            </Card>

            {/* Log de Auditoria Pós-Quântico */}
            <Card sx={{ borderRadius: 3.5 }}>
              <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 1.5 }}>
                  {renderSectionIcon(<HistoryIcon fontSize="small" />, theme.palette.primary.main)}
                  <Box>
                    <Typography variant="subtitle1" fontWeight={700}>
                      {t('securityCenter.auditTitle')}
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {t('securityCenter.auditDesc')}
                    </Typography>
                  </Box>
                </Box>

                {state.recentEvents.length === 0 ? (
                  <Typography variant="body2" color="text.secondary">
                    {t('securityCenter.auditEmpty')}
                  </Typography>
                ) : (
                  <List disablePadding>
                    {state.recentEvents.map((event, idx) => {
                      const status = verifyStatuses[event.id];
                      const hasSig = Boolean(event.signature?.mlDsa65Sig);
                      return (
                        <React.Fragment key={event.id}>
                          {idx > 0 && <Divider component="li" />}
                          <ListItem
                            disableGutters
                            sx={{
                              flexDirection: { xs: 'column', sm: 'row' },
                              alignItems: { xs: 'flex-start', sm: 'center' },
                              gap: 1,
                              py: 1.25,
                            }}
                          >
                            <ListItemText
                              primary={
                                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                                  <Typography variant="body2" fontWeight={700}>
                                    {event.eventType}
                                  </Typography>
                                  {status === 'valid' && (
                                    <Chip
                                      size="small"
                                      color="success"
                                      icon={<CheckCircleIcon />}
                                      label={t('securityCenter.auditVerified')}
                                    />
                                  )}
                                  {status === 'invalid' && (
                                    <Chip
                                      size="small"
                                      color="error"
                                      icon={<ErrorOutlineIcon />}
                                      label={t('securityCenter.auditInvalid')}
                                    />
                                  )}
                                </Box>
                              }
                              secondary={`${formatIsoDate(event.occurredAt, i18n.language)}${
                                event.signature?.keyId ? ` · ${event.signature.keyId}` : ''
                              }`}
                            />
                            {hasSig ? (
                              <Button
                                size="small"
                                variant="outlined"
                                onClick={() => void handleVerifyEventLocal(event)}
                                disabled={status === 'verifying'}
                                startIcon={
                                  status === 'verifying' ? (
                                    <CircularProgress size={14} />
                                  ) : (
                                    <SecurityIcon fontSize="small" />
                                  )
                                }
                                sx={{ borderRadius: 999, whiteSpace: 'nowrap', flexShrink: 0 }}
                              >
                                {status === 'verifying'
                                  ? t('securityCenter.auditVerifying')
                                  : t('securityCenter.auditVerifyLocal')}
                              </Button>
                            ) : (
                              <Chip size="small" variant="outlined" label={t('securityCenter.auditNoSignature')} />
                            )}
                          </ListItem>
                        </React.Fragment>
                      );
                    })}
                  </List>
                )}
              </CardContent>
            </Card>
          </Stack>
        )}
      </PageContainer>

      {/* Dialog: Revogar passkey */}
      <Dialog
        open={Boolean(passkeyToRevoke)}
        onClose={() => !revokingPasskey && setPasskeyToRevoke(null)}
        fullWidth
        maxWidth="xs"
      >
        <DialogTitle>{t('securityCenter.passkeyRevokeTitle')}</DialogTitle>
        <DialogContent>
          <DialogContentText>
            {t('securityCenter.passkeyRevokeDesc', {
              name: passkeyToRevoke?.deviceName ?? '',
            })}
          </DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setPasskeyToRevoke(null)} disabled={revokingPasskey}>
            {t('common.cancel')}
          </Button>
          <Button
            color="error"
            variant="contained"
            onClick={() => void handleConfirmRevokePasskey()}
            disabled={revokingPasskey}
            startIcon={revokingPasskey ? <CircularProgress size={16} color="inherit" /> : undefined}
          >
            {t('securityCenter.passkeyRevoke')}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Dialog: Códigos de recuperação (exibidos uma única vez) */}
      <Dialog
        open={Boolean(recoveryCodesDialog)}
        onClose={() => setRecoveryCodesDialog(null)}
        fullWidth
        maxWidth="xs"
      >
        <DialogTitle>{t('securityCenter.recoveryTitle')}</DialogTitle>
        <DialogContent>
          <Alert severity="warning" sx={{ mb: 2 }}>
            {t('securityCenter.recoveryWarning')}
          </Alert>
          <Box
            sx={{
              display: 'grid',
              gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
              gap: 1,
              p: 1.5,
              borderRadius: 2,
              bgcolor: 'action.hover',
              fontFamily: 'monospace',
            }}
          >
            {recoveryCodesDialog?.map((code) => (
              <Typography key={code} variant="body2" fontWeight={700} sx={{ fontFamily: 'monospace', textAlign: 'center' }}>
                {code}
              </Typography>
            ))}
          </Box>
        </DialogContent>
        <DialogActions sx={{ flexWrap: 'wrap', gap: 1, px: 3, pb: 2 }}>
          <Button
            startIcon={<CopyIcon fontSize="small" />}
            onClick={() =>
              void handleCopyText(
                (recoveryCodesDialog ?? []).join('\n'),
                'securityCenter.recoveryCopied',
              )
            }
          >
            {t('securityCenter.recoveryCopy')}
          </Button>
          <Button
            startIcon={<DownloadIcon fontSize="small" />}
            onClick={() => downloadRecoveryCodesTxt(recoveryCodesDialog ?? [])}
          >
            {t('securityCenter.recoveryDownload')}
          </Button>
          <Button variant="contained" onClick={() => setRecoveryCodesDialog(null)}>
            {t('securityCenter.recoveryDone')}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Dialog: Regenerar códigos de recuperação */}
      <Dialog
        open={regenDialogOpen}
        onClose={() => !regeneratingCodes && setRegenDialogOpen(false)}
        fullWidth
        maxWidth="xs"
      >
        <DialogTitle>{t('securityCenter.totpRegenerateTitle')}</DialogTitle>
        <DialogContent>
          <DialogContentText sx={{ mb: 2 }}>
            {t('securityCenter.totpRegenerateDesc')}
          </DialogContentText>
          <TextField
            autoFocus
            fullWidth
            label={t('securityCenter.totpCodeLabel')}
            value={regenCode}
            onChange={(e) => setRegenCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
            inputProps={{ inputMode: 'numeric', maxLength: 6 }}
            disabled={regeneratingCodes}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRegenDialogOpen(false)} disabled={regeneratingCodes}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            onClick={() => void handleRegenerateCodes()}
            disabled={regenCode.length !== 6 || regeneratingCodes}
            startIcon={
              regeneratingCodes ? <CircularProgress size={16} color="inherit" /> : undefined
            }
          >
            {t('securityCenter.totpRegenerate')}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Dialog: Desativar 2FA */}
      <Dialog
        open={disableDialogOpen}
        onClose={() => !disablingTotp && setDisableDialogOpen(false)}
        fullWidth
        maxWidth="xs"
      >
        <DialogTitle>{t('securityCenter.totpDisableTitle')}</DialogTitle>
        <DialogContent>
          <DialogContentText sx={{ mb: 2 }}>
            {t('securityCenter.totpDisableDesc')}
          </DialogContentText>
          <TextField
            autoFocus
            fullWidth
            label={t('securityCenter.totpDisableInputLabel')}
            value={disableCode}
            onChange={(e) => setDisableCode(e.target.value)}
            disabled={disablingTotp}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDisableDialogOpen(false)} disabled={disablingTotp}>
            {t('common.cancel')}
          </Button>
          <Button
            color="error"
            variant="contained"
            onClick={() => void handleDisableTotp()}
            disabled={!disableCode.trim() || disablingTotp}
            startIcon={disablingTotp ? <CircularProgress size={16} color="inherit" /> : undefined}
          >
            {t('securityCenter.totpDisable')}
          </Button>
        </DialogActions>
      </Dialog>

      {/* Dialog: Encerrar todas as outras sessões */}
      <Dialog
        open={revokeSessionsDialogOpen}
        onClose={() => !revokingSessions && setRevokeSessionsDialogOpen(false)}
        fullWidth
        maxWidth="xs"
      >
        <DialogTitle>{t('securityCenter.sessionsRevokeTitle')}</DialogTitle>
        <DialogContent>
          <DialogContentText>{t('securityCenter.sessionsRevokeDesc')}</DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setRevokeSessionsDialogOpen(false)} disabled={revokingSessions}>
            {t('common.cancel')}
          </Button>
          <Button
            color="error"
            variant="contained"
            onClick={() => void handleRevokeAllOtherSessions()}
            disabled={revokingSessions}
            startIcon={
              revokingSessions ? <CircularProgress size={16} color="inherit" /> : undefined
            }
          >
            {t('securityCenter.sessionsRevokeAll')}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
};

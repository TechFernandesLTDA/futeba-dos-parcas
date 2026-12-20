import { PageContainer } from '../../components/common/PageContainer';
import { VerificationGraceBanner } from '../../components/common/VerificationGraceBanner';
import React, { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';

import {
  Box,
  Button,
  Card,
  CardContent,
  TextField,
  Typography,
  Alert,
  CircularProgress,
  Stepper,
  Step,
  StepLabel,
  Fade,
} from '@mui/material';
import {
  Badge as BadgeIcon,
  CheckCircle as CheckCircleIcon,
  ShieldOutlined as ShieldIcon,
} from '@mui/icons-material';
import { isValidCpf, formatCpf, stripCpf } from '../../utils/cpfValidator';
import {
  completeAccountMerge,
  verifyCpf,
  setUserVerified,
  recomputeMyProfileClaim,
  logVerificationFailure,
} from '../../services/cloudFunctions';
import { mapCpfVerificationFailureReason } from '../../utils/onboardingSecurity';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { createLogger } from '../../utils/logger';
import { iconSizes } from '../../theme/iconSizes';
import { useTranslation } from 'react-i18next';
import {
  clearPendingAccountMerge,
  readPendingAccountMerge,
} from '../../utils/accountMergeSession';

const logger = createLogger('CpfVerification');

/**
 * Etapa 2/2 do onboarding obrigatorio: verificacao de CPF.
 * Spec: SPEC_FEATURE_PHONE_CPF_VERIFICATION.md (R3, R6, polish 2026-05-05)
 */
export const CpfVerificationScreen: React.FC = () => {
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.cpfVerification'));
  const navigate = useNavigate();
  const { firebaseUser, linkGoogleAccount, linkAppleAccount } = useAuth();
  const { showSuccess, showError } = useToast();

  // FIX 2026-05-20: iOS Safari Private Mode/ITP frequentemente bloqueia
  // reCAPTCHA Enterprise → App Check token vazio → functions/unauthenticated.
  // Mensagem genérica antiga ("desabilite AdBlock") confunde no iOS Safari
  // (não há AdBlock nesse contexto). Detecta UA pra dar dica acionável.
  const isIosSafari =
    typeof navigator !== 'undefined' &&
    /iP(hone|ad|od)/.test(navigator.userAgent) &&
    /Safari/.test(navigator.userAgent) &&
    !/CriOS|FxiOS|EdgiOS/.test(navigator.userAgent);

  const [cpf, setCpf] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState(false);
  const [successNextPath, setSuccessNextPath] = useState('/profile/setup');
  const [providersToRelink, setProvidersToRelink] = useState<string[]>([]);
  const [relinkingGoogle, setRelinkingGoogle] = useState(false);
  const [relinkingApple, setRelinkingApple] = useState(false);
  const [pendingMerge] = useState(() => readPendingAccountMerge());
  const mergeReady = pendingMerge?.status === 'ready';

  useEffect(() => {
    if (firebaseUser && !firebaseUser.phoneNumber) {
      navigate('/onboarding/phone', { replace: true });
    }
  }, [firebaseUser, navigate]);

  useEffect(() => {
    if (!firebaseUser) return;
    let cancelled = false;

    firebaseUser
      .getIdTokenResult()
      .then((tokenResult) => {
        if (
          cancelled ||
          tokenResult.claims.verified !== true ||
          pendingMerge
        ) return;
        const nextPath = tokenResult.claims.profileComplete === false ? '/profile/setup' : '/';
        navigate(nextPath, { replace: true });
      })
      .catch((err) => {
        logger.warn('Failed to inspect verified claim on CPF screen:', err);
      });

    return () => {
      cancelled = true;
    };
  }, [firebaseUser, navigate, pendingMerge]);

  const handleChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const digits = stripCpf(e.target.value).slice(0, 11);
    if (digits.length === 11) {
      setCpf(formatCpf(digits));
    } else if (digits.length >= 9) {
      setCpf(
        `${digits.substring(0, 3)}.${digits.substring(3, 6)}.${digits.substring(6, 9)}${
          digits.length > 9 ? '-' + digits.substring(9) : ''
        }`,
      );
    } else if (digits.length >= 6) {
      setCpf(
        `${digits.substring(0, 3)}.${digits.substring(3, 6)}${
          digits.length > 6 ? '.' + digits.substring(6) : ''
        }`,
      );
    } else if (digits.length >= 3) {
      setCpf(
        `${digits.substring(0, 3)}${digits.length > 3 ? '.' + digits.substring(3) : ''}`,
      );
    } else {
      setCpf(digits);
    }
    setError(null);
  };

  const handleSubmit = async () => {
    setError(null);

    if (!mergeReady && !isValidCpf(cpf)) {
      setError(t('onboarding.errorInvalidCpf'));
      return;
    }
    if (!firebaseUser) {
      setError(t('onboarding.errorSessionExpired'));
      return;
    }

    setLoading(true);
    try {
      // FIX 2026-05-11: força refresh do ID token ANTES de chamar verifyCpf.
      // Sintoma reportado (user Gustavo): "Sessão deslogado" = functions/unauthenticated.
      // Causa raiz provável: ID token expirou entre login+phone-verify e click no CPF;
      // App Check + auth token desync. getIdToken(true) renova token + força App Check
      // refresh ANTES da callable, eliminando a janela onde token está expirando.
      //
      // FIX 2026-05-15: se o refresh FALHAR, ABORTA aqui. Antes apenas logava +
      // toast e SEGUIA chamando verifyCpf com token stale → a callable rejeitava
      // com functions/unauthenticated, mostrando "Não foi possível validar sua
      // sessão" (erro reportado, duplicado em Alert + toast). Falhar cedo com
      // mensagem acionável evita o estado confuso.
      // FIX 2026-05-17: refresh com retry. getIdToken(true) faz round-trip ao
      // secure-token service + (com App Check) exige token reCAPTCHA fresco —
      // falha transitória (blip de rede, App Check ainda mintando) é comum e
      // antes abortava na 1ª tentativa ("Não foi possível renovar sua sessão"
      // recorrente reportado). Retry com backoff resolve o transitório; só
      // aborta se TODAS falharem (mantém o fail-fast do #1285: nunca chama
      // verifyCpf com token stale).
      let tokenRefreshed = false;
      let lastRefreshErr: unknown;
      for (let attempt = 1; attempt <= 3; attempt++) {
        try {
          // 2026-05-31: timeout no getIdToken — com App Check enforced, se o
          // reCAPTCHA Enterprise nao mintar token (ex.: CSP/rede/adblock), o
          // getIdToken(true) NUNCA resolve nem rejeita -> spinner infinito
          // (nunca chega ao finally). Promise.race garante rejeicao em <=12s
          // por tentativa -> apos 3 falhas mostra erro acionavel.
          await Promise.race([
            firebaseUser.getIdToken(true),
            new Promise<never>((_, reject) =>
              setTimeout(() => reject(new Error('token-refresh-timeout')), 12000),
            ),
          ]);
          tokenRefreshed = true;
          break;
        } catch (refreshErr) {
          lastRefreshErr = refreshErr;
          logger.warn(
            `getIdToken(true) tentativa ${attempt}/3 falhou antes de verifyCpf`,
            refreshErr,
          );
          if (attempt < 3) {
            await new Promise((resolve) => setTimeout(resolve, attempt * 600));
          }
        }
      }
      if (!tokenRefreshed) {
        logger.error(
          'Failed to refresh ID token before verifyCpf (3 tentativas):',
          lastRefreshErr,
        );
        // FIX 2026-05-20: usar somente Alert (setError) — antes duplicava
        // Alert + Toast com a mesma mensagem (ver screenshot bug 2026-05-20).
        setError(t('onboarding.errorRenewSession'));
        return;
      }

      let mergeNeedsUserAction = false;
      let mergeProviders: string[] = [];

      // Quando o servidor já reconciliou um CPF válido em uma das contas,
      // concluir primeiro transfere o índice para o UID canônico. Chamar
      // verifyCpf antes disso colide com o próprio CPF da conta de origem.
      if (mergeReady && pendingMerge) {
        const mergeResult = await completeAccountMerge({
          requestId: pendingMerge.requestId,
        });
        mergeProviders = mergeResult.data.providersToRelink;
        clearPendingAccountMerge();
        showSuccess(t('feedback.phoneVerification.mergeCompleted'));
      } else {
        logger.info('Calling verifyCpf', {
          uid: firebaseUser.uid,
          cpfMasked: '***.' + stripCpf(cpf).slice(-4),
        });
        const verifyResult = await verifyCpf({ cpf: stripCpf(cpf) });
        if (!verifyResult.data.success) {
          // #3187: erro com código próprio — antes era message-only (code undefined),
          // caía no errorGeneric e era auditado como invalid_format (razão errada).
          const verifyFailure = new Error(t('onboarding.verifyFailed')) as Error & {
            code?: string;
          };
          verifyFailure.code = 'app/cpf-verification-failed';
          throw verifyFailure;
        }
        await setUserVerified({});

        if (pendingMerge) {
          const mergeResult = await completeAccountMerge({
            requestId: pendingMerge.requestId,
          });
          mergeProviders = mergeResult.data.providersToRelink;
          clearPendingAccountMerge();
          showSuccess(t('feedback.phoneVerification.mergeCompleted'));
        }
      }
      setProvidersToRelink(mergeProviders);
      mergeNeedsUserAction = mergeProviders.length > 0;

      // #1485: recompute profileComplete claim para ProfileGate
      let profileCompleteAfterRecompute: boolean | null = null;
      try {
        const recomputeResult = await recomputeMyProfileClaim();
        profileCompleteAfterRecompute = recomputeResult.data.profileComplete;
      } catch (recomputeErr) {
        logger.warn('recomputeMyProfileClaim failed (non-fatal):', recomputeErr);
      }
      const nextPath = '/profile/setup';
      if (profileCompleteAfterRecompute === false) {
        logger.info('Profile setup still pending after CPF verification');
      }
      setSuccessNextPath(nextPath);

      // Retry getIdTokenResult(true) up to 3x with 500ms backoff to confirm
      // the `verified` claim is set before redirecting. This avoids a loop where
      // ProfileGate sends the user back to the CPF screen because the token
      // hasn't refreshed yet after setCustomUserClaims().
      let claimOk = false;
      for (let attempt = 1; attempt <= 3; attempt++) {
        try {
          const tokenResult = await firebaseUser.getIdTokenResult(true);
          if (tokenResult.claims.verified === true) {
            claimOk = true;
            break;
          }
        } catch (refreshErr) {
          logger.warn(
            `Post-verify getIdTokenResult(true) tentativa ${attempt}/3 falhou`,
            refreshErr,
          );
        }
        if (attempt < 3) {
          await new Promise((resolve) => setTimeout(resolve, attempt * 500));
        }
      }

      showSuccess(t('onboarding.accountVerifiedToast'));

      if (claimOk && !mergeNeedsUserAction) {
        navigate(nextPath, { replace: true });
      } else {
        setSuccess(true);
      }
    } catch (err) {
      const code = (err as { code?: string }).code;
      const message = (err as { message?: string }).message || '';
      // Log detalhado pra debug: code + message + appCheckRejected flag se houver
      logger.error(mergeReady ? 'account merge failed' : 'verifyCpf failed', {
        code,
        message,
        details: (err as { details?: unknown }).details,
        uid: firebaseUser?.uid,
      });

      let userMsg = t('onboarding.errorGeneric');

      if (code === 'app/cpf-verification-failed') {
        // #3187: verifyCpf respondeu success:false — mensagem específica
        userMsg = t('onboarding.verifyFailed');
      } else if (code === 'functions/already-exists') {
        userMsg = t('onboarding.errorCpfInUse');
      } else if (code === 'functions/invalid-argument') {
        userMsg = t('onboarding.errorInvalidCpf');
      } else if (code === 'functions/permission-denied') {
        userMsg = t('onboarding.errorCompletePhoneFirst');
      } else if (code === 'functions/unauthenticated') {
        // Mensagem mais informativa: pode ser App Check rejection (web em modo
        // privado, AdBlock bloqueando reCAPTCHA, etc.) ou token expirado.
        // FIX 2026-05-20: iOS Safari Private Mode é o caso mais comum em mobile
        // — mensagem direcionada evita confundir usuário ("não tenho AdBlock").
        userMsg = isIosSafari
          ? t('onboarding.errorValidateSessionIos')
          : t('onboarding.errorValidateSession');
      } else if (code === 'functions/failed-precondition') {
        userMsg = t('onboarding.errorConcludePhoneFirst');
      }

      // FIX 2026-05-20: somente Alert no card (setError) — antes duplicava
      // com Toast (showError) exibindo a mesma mensagem na base da tela.
      setError(userMsg);

      // Anti-abuse: log failure for audit (fire-and-forget)
      // #2290: registra falha do log de auditoria em vez de engolir silenciosamente.
      logVerificationFailure({
        reason: mapCpfVerificationFailureReason(code),
        stage: 'cpf',
      }).catch((e) => {
        logger.error('Falha ao registrar tentativa de verificação:', e);
      });
    } finally {
      setLoading(false);
    }
  };

  const handleRelinkGoogle = async () => {
    setRelinkingGoogle(true);
    try {
      await linkGoogleAccount();
      setProvidersToRelink((current) => current.filter((id) => id !== 'google.com'));
      showSuccess(t('feedback.phoneVerification.googleRelinked'));
    } catch (err) {
      logger.error('Google relink after account merge failed:', err);
      showError(t('feedback.phoneVerification.googleRelinkError'));
    } finally {
      setRelinkingGoogle(false);
    }
  };

  const handleRelinkApple = async () => {
    setRelinkingApple(true);
    try {
      await linkAppleAccount();
      setProvidersToRelink((current) => current.filter((id) => id !== 'apple.com'));
      showSuccess(t('feedback.phoneVerification.appleRelinked'));
    } catch (err) {
      logger.error('Apple relink after account merge failed:', err);
      showError(t('feedback.phoneVerification.appleRelinkError'));
    } finally {
      setRelinkingApple(false);
    }
  };

  const ProgressHeader = () => (
    <Box sx={{ mb: 3 }}>
      <Stepper activeStep={1} alternativeLabel sx={{ mb: 1 }}>
        <Step completed>
          <StepLabel>{t('onboarding.stepPhone')}</StepLabel>
        </Step>
        <Step completed={success}>
          <StepLabel>{t('onboarding.stepCpf')}</StepLabel>
        </Step>
      </Stepper>
    </Box>
  );

  const SuccessState = () => {
    const relinkProviders = new Set(providersToRelink);
    return (
    <Fade in timeout={400}>
      <Box sx={{ textAlign: 'center', py: 6 }}>
        <CheckCircleIcon sx={{ fontSize: iconSizes.hero, color: 'success.main', mb: 2 }} />
        <Typography variant="h5" fontWeight={700} gutterBottom>
          {t('onboarding.allSet')}
        </Typography>
        <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
          {t('onboarding.accountVerified')}
        </Typography>
        <Typography variant="caption" color="text.secondary">
          {t('onboarding.letsPlay')}
        </Typography>
        {relinkProviders.has('google.com') && (
          <Button
            variant="outlined"
            size="large"
            fullWidth
            sx={{ mt: 3, borderRadius: 2 }}
            onClick={handleRelinkGoogle}
            disabled={relinkingGoogle || relinkingApple}
            startIcon={relinkingGoogle ? <CircularProgress size={20} /> : undefined}
          >
            {relinkingGoogle
              ? t('feedback.phoneVerification.googleRelinking')
              : t('feedback.phoneVerification.googleRelink')}
          </Button>
        )}
        {relinkProviders.has('apple.com') && (
          <Button
            variant="outlined"
            size="large"
            fullWidth
            sx={{ mt: relinkProviders.has('google.com') ? 1.5 : 3, borderRadius: 2 }}
            onClick={handleRelinkApple}
            disabled={relinkingApple || relinkingGoogle}
            startIcon={relinkingApple ? <CircularProgress size={20} /> : undefined}
          >
            {relinkingApple
              ? t('feedback.phoneVerification.appleRelinking')
              : t('feedback.phoneVerification.appleRelink')}
          </Button>
        )}
        <Button
          variant="contained"
          size="large"
          fullWidth
          sx={{ mt: providersToRelink.length > 0 ? 1.5 : 3, borderRadius: 2 }}
          onClick={() => navigate(successNextPath, { replace: true })}
        >
          Continuar
        </Button>
      </Box>
    </Fade>
    );
  };

  return (
    <Box
      sx={{
        minHeight: '100dvh',
        display: 'flex',
        alignItems: 'center',
        bgcolor: 'background.default',
        py: 3,
      }}
    >
      <PageContainer maxWidth="focused">
        <VerificationGraceBanner />
        <Card elevation={3}>
          <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
            <ProgressHeader />

            {success ? (
              <SuccessState />
            ) : (
              <>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 1 }}>
                  <Box
                    sx={{
                      width: 48,
                      height: 48,
                      borderRadius: 2,
                      bgcolor: 'primary.main',
                      color: 'primary.contrastText',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                    }}
                  >
                    <BadgeIcon />
                  </Box>
                  <Box>
                    <Typography component="h1" variant="h6" fontWeight={700}>
                      {t('onboarding.almostThere')}
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {t('onboarding.stepNofN')}
                    </Typography>
                  </Box>
                </Box>

                <Typography variant="body2" color="text.secondary" sx={{ mb: 3 }}>
                  {mergeReady
                    ? t('feedback.phoneVerification.mergeReady')
                    : t('onboarding.cpfReason')}
                </Typography>

                <Fade in={!!error} timeout={250} unmountOnExit>
                  <Alert severity="error" sx={{ mb: 2 }}>
                    {error}
                  </Alert>
                </Fade>

                {!mergeReady && (
                  <TextField
                    fullWidth
                    label={t('onboarding.cpfFieldLabel')}
                    placeholder="999.999.999-99"
                    value={cpf}
                    onChange={handleChange}
                    disabled={loading}
                    autoFocus
                    sx={{
                      mb: 2,
                      '& input': {
                        fontSize: '1.2rem',
                        letterSpacing: '0.05em',
                        textAlign: 'center',
                        fontWeight: 600,
                      },
                    }}
                    helperText={t('onboarding.cpfHelper')}
                    inputProps={{
                      inputMode: 'numeric',
                      maxLength: 14,
                      'aria-label': t('onboarding.cpfAria'),
                    }}
                  />
                )}

                <Button
                  fullWidth
                  variant="contained"
                  size="large"
                  onClick={handleSubmit}
                  disabled={loading || (!mergeReady && !isValidCpf(cpf))}
                  sx={{ py: 1.5, borderRadius: 2 }}
                  startIcon={loading ? <CircularProgress size={20} color="inherit" /> : null}
                >
                  {loading
                    ? t('onboarding.verifying')
                    : mergeReady
                      ? t('onboarding.finishAccountMerge')
                      : t('onboarding.finishVerification')}
                </Button>

                <Box
                  sx={{
                    mt: 3,
                    p: 2,
                    bgcolor: 'action.hover',
                    borderRadius: 2,
                    display: 'flex',
                    gap: 1.5,
                  }}
                >
                  <ShieldIcon fontSize="small" color="action" />
                  <Box>
                    <Typography variant="caption" color="text.secondary" sx={{ display: 'block' }}>
                      <strong>{t('onboarding.howWeProtect')}</strong>
                    </Typography>
                    <Typography variant="caption" color="text.secondary">
                      {t('onboarding.protectDesc')}
                    </Typography>
                  </Box>
                </Box>

                <Typography
                  variant="caption"
                  color="text.secondary"
                  sx={{ display: 'block', mt: 2, textAlign: 'center' }}
                >
                  {t('onboarding.termsPrefix')}{' '}
                  <a href="/privacy_policy.html" target="_blank" rel="noopener noreferrer">
                    {t('onboarding.privacyPolicy')}
                  </a>{' '}
                  {t('onboarding.termsConnector')}{' '}
                  <a href="/terms_of_service.html" target="_blank" rel="noopener noreferrer">
                    {t('onboarding.termsOfUse')}
                  </a>
                  .
                </Typography>
              </>
            )}
          </CardContent>
        </Card>
      </PageContainer>
    </Box>
  );
};

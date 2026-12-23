import React, { useState } from 'react';
import {
  useNavigate,
  useLocation,
  useSearchParams,
  Link as RouterLink,
} from 'react-router-dom';
import {
  Box,
  Card,
  CardContent,
  TextField,
  Button,
  Typography,
  Divider,
  Alert,
  CircularProgress,
  InputAdornment,
  IconButton,
  Link,
} from '@mui/material';
import {
  Email,
  Lock,
  Visibility,
  VisibilityOff,
  Google,
  Fingerprint,
} from '@mui/icons-material';
import { useTheme, useMediaQuery, alpha } from '@mui/material';
import { getAuth } from 'firebase/auth';
import { useAuth } from '../../contexts/AuthContext';
import { getAuthErrorMessage } from '../../utils/firebaseErrors';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { useTranslation } from 'react-i18next';
import { AppLogo } from '../../components/common/AppLogo';
import { AppleIcon } from '../../components/common/AppleIcon';
import { InstallAppPrompt } from '../../components/common/InstallAppPrompt';
import { sxPresets } from '../../theme/sxPresets';
import { pageSpacing } from '../../theme/pageTokens';
import { isPasskeySupported } from '../../services/passkeyService';

export function LoginScreen() {
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.login'));
  const theme = useTheme();
  const isMd = useMediaQuery(theme.breakpoints.up('md'));
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const { signIn, signInWithGoogle, signInWithApple } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();
  const passkeySupported = isPasskeySupported();

  const registerSessionBestEffort = (authMethod: string) => {
    void (async () => {
      try {
        const { registerCurrentSession } = await import('../../services/cloudFunctions');
        await registerCurrentSession({
          platform: 'web',
          authMethod,
          deviceLabel: navigator.platform || 'Navegador Web',
          userAgent: navigator.userAgent?.slice(0, 160),
        });
      } catch {
        // Fire-and-forget: nunca bloqueia fluxo de login.
      }
    })();
  };

  /**
   * Resolve destino pós-login com proteção anti open-redirect.
   *
   * Prioridade:
   * 1. `location.state.from.pathname` — set pelo ProtectedRoute quando user
   *    bate em rota protegida não-logado (deep link).
   * 2. `?redirect=` — set pelo JoinByInviteScreen e outras telas pós-login.
   * 3. `/` — fallback default.
   *
   * Anti open-redirect: aceita apenas paths internos (`/...`), rejeita
   * `//evil.com` (URLs protocol-relative) e qualquer URL absoluta.
   *
   * FIX #574 (regression #514): antes hardcoded `/`, descartava deep links e
   * convites por link.
   */
  const resolveRedirect = (): string => {
    // #2225: ProtectedRoute guarda o location COMPLETO em state.from. Antes lia
    // só pathname, descartando search/hash (deep links com query — ex.: ?tab=2
    // ou filtros — voltavam quebrados). Reconstrói pathname + search + hash.
    const from = (location.state as {
      from?: { pathname?: string; search?: string; hash?: string };
    } | null)?.from;
    const fromState = from?.pathname
      ? `${from.pathname}${from.search ?? ''}${from.hash ?? ''}`
      : undefined;
    const fromQuery = searchParams.get('redirect');
    const candidate = fromState || fromQuery || '/';
    // Apenas paths internos. Rejeita protocol-relative (`//`) e URLs absolutas.
    return candidate.startsWith('/') && !candidate.startsWith('//')
      ? candidate
      : '/';
  };

  const buildRegisterLink = (): string => {
    const redirect = resolveRedirect();
    const params = new URLSearchParams();
    const inviteMatch = redirect.match(/^\/join\/([^/?#]+)/);

    if (inviteMatch?.[1]) {
      params.set('invite', inviteMatch[1].toUpperCase());
    }
    if (redirect !== '/') {
      params.set('redirect', redirect);
    }

    const queryString = params.toString();
    return queryString ? `/register?${queryString}` : '/register';
  };

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    // #1339: normaliza email (trim + lowercase) — evita mismatch de auth por
    // espaços/caixa. Validação de FORMATO fica com o Firebase Auth
    // (getAuthErrorMessage traduz auth/invalid-email); sem regex divergente aqui.
    const normalizedEmail = email.trim().toLowerCase();
    if (normalizedEmail !== email) setEmail(normalizedEmail);
    if (!normalizedEmail || !password) {
      setError(t('common.fillAllFields'));
      return;
    }

    setLoading(true);
    setError('');

    try {
      await signIn(normalizedEmail, password);
      registerSessionBestEffort('password');
      navigate(resolveRedirect(), { replace: true });
    } catch (err) {
      setError(getAuthErrorMessage(err, t('auth.loginFailed')));
    } finally {
      setLoading(false);
    }
  };

  const handleGoogleLogin = async () => {
    setLoading(true);
    setError('');

    try {
      await signInWithGoogle();
      // #3192: no fluxo redirect (fallback de popup), a página navega para o
      // Google antes de haver um currentUser. signInWithGoogle retorna sem
      // erro, mas ainda não há sessão — não navegamos. Após o retorno do
      // redirect, a página recarrega, getRedirectResult processa o resultado,
      // onAuthStateChanged dispara, e o PublicRoute redireciona para '/'.
      if (!getAuth().currentUser) return;
      registerSessionBestEffort('google');
      navigate(resolveRedirect(), { replace: true });
    } catch (err) {
      setError(getAuthErrorMessage(err, t('auth.googleLoginFailed')));
    } finally {
      setLoading(false);
    }
  };

  const handleAppleLogin = async () => {
    setLoading(true);
    setError('');

    try {
      await signInWithApple();
      if (!getAuth().currentUser) return;
      registerSessionBestEffort('apple');
      navigate(resolveRedirect(), { replace: true });
    } catch (err) {
      setError(getAuthErrorMessage(err, t('auth.appleLoginFailed')));
    } finally {
      setLoading(false);
    }
  };

  const handlePasskeyLogin = async () => {
    setLoading(true);
    setError('');

    try {
      const { authenticateWithPasskeyOnWeb } = await import('../../services/passkeyService');
      await authenticateWithPasskeyOnWeb(email.trim().toLowerCase() || undefined);
      registerSessionBestEffort('passkey');
      navigate(resolveRedirect(), { replace: true });
    } catch (err) {
      setError(getAuthErrorMessage(err, t('auth.passkeyLoginFailed')));
    } finally {
      setLoading(false);
    }
  };

  return (
    <Box
      sx={{
        minHeight: '100dvh',
        display: 'flex',
        flexDirection: { xs: 'column', md: 'row' },
      }}
    >
      {isMd && (
        <Box
          sx={{
            flex: 1,
            ...sxPresets.gradientHero(theme),
            border: 'none',
            boxShadow: 'none',
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            justifyContent: 'center',
            p: 5,
          }}
        >
          <AppLogo
            size="large"
            shape="circle"
            alt={t('alt.logo')}
            sx={{ mb: 2.5, boxShadow: `0 12px 32px ${alpha(theme.palette.common.black, 0.25)}` }}
          />
          <Typography component="h1" variant="h4" fontWeight={800} color="primary.contrastText" sx={{ letterSpacing: '-0.02em' }}>
            {t('common.appName')}
          </Typography>
          <Typography variant="body1" color="primary.contrastText" sx={{ mt: 0.75, textAlign: 'center', maxWidth: 340 }}>
            {t('auth.tagline')}
          </Typography>
        </Box>
      )}
      <Box
        sx={{
          flex: 1,
          display: 'flex',
          alignItems: { xs: 'flex-start', md: 'center' },
          justifyContent: 'center',
          p: { xs: 1.5, sm: 3 },
          ...(isMd
            ? { bgcolor: theme.palette.mode === 'dark' ? 'background.default' : theme.palette.surfaceContainerLow }
            : {
                ...sxPresets.gradientHero(theme),
                border: 'none',
                boxShadow: 'none',
                minHeight: '100dvh',
              }),
        }}
      >
      <Card
        sx={{
          maxWidth: 440,
          width: '100%',
          borderRadius: 3,
          boxShadow: isMd ? theme.shadows[2] : (t) => t.shadows[16],
        }}
      >
        <CardContent sx={{ p: { xs: 2.25, sm: 4 } }}>
          {!isMd && (
          <Box sx={{ textAlign: 'center', mb: { xs: 2.25, sm: 4 } }}>
            <AppLogo
              size="large"
              shape="circle"
              alt={t('alt.logo')}
              sx={{
                width: { xs: 96, sm: 120 },
                height: { xs: 96, sm: 120 },
                mx: 'auto',
                mb: { xs: 1.5, sm: 2 },
                boxShadow: `0 4px 12px ${alpha(theme.palette.primary.main, 0.4)}`,
              }}
            />
              <Typography
                component="h1"
                variant="h4"
                fontWeight="bold"
                color="primary"
                sx={{ fontSize: { xs: '1.8rem', sm: '2.125rem' } }}
              >
                {t('common.appName')}
              </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mt: 0.25 }}>
              {t('auth.tagline')}
            </Typography>
          </Box>
          )}

          <Box sx={{ mb: 2 }}>
            <InstallAppPrompt />
          </Box>

          {error && (
            <Alert severity="error" sx={{ mb: 2, borderRadius: 2 }} role="alert" aria-live="assertive">
              {error}
            </Alert>
          )}

          <form onSubmit={handleLogin} aria-label={t('auth.login')}>
            <TextField
              fullWidth
              label={t('auth.email')}
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              disabled={loading}
              inputProps={{
                maxLength: 254,
                spellCheck: false,
                autoCapitalize: 'none',
                enterKeyHint: 'next',
              }}
              autoComplete="username"
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <Email color="action" />
                  </InputAdornment>
                ),
              }}
              sx={{ mb: 2 }}
            />

            <TextField
              fullWidth
              label={t('auth.password')}
              type={showPassword ? 'text' : 'password'}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              disabled={loading}
              inputProps={{ maxLength: 128, enterKeyHint: 'done' }}
              autoComplete="current-password"
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <Lock color="action" />
                  </InputAdornment>
                ),
                endAdornment: (
                  <InputAdornment position="end">
                    <IconButton
                      onClick={() => setShowPassword(!showPassword)}
                      edge="end"
                      disabled={loading}
                      aria-label={showPassword ? t('auth.hidePassword') : t('auth.showPassword')}
                    >
                      {showPassword ? <VisibilityOff /> : <Visibility />}
                    </IconButton>
                  </InputAdornment>
                ),
              }}
              sx={{ mb: 3 }}
            />

            <Button
              fullWidth
              type="submit"
              variant="contained"
              size="large"
              disabled={loading}
              sx={[
                sxPresets.gradientPrimary,
                {
                  py: 1.4,
                  fontSize: '1rem',
                  fontWeight: 700,
                  borderRadius: 999,
                  '&:hover': {
                    background: `linear-gradient(135deg, ${theme.palette.primary.dark}, ${theme.palette.primary.dark})`,
                  },
                },
              ]}
            >
              {loading ? <CircularProgress size={24} sx={{ color: theme.palette.common.white }} /> : t('auth.login')}
            </Button>
          </form>

          <Box sx={{ textAlign: 'right', mt: 1 }}>
            <Link
              component={RouterLink}
              to="/forgot-password"
              variant="body2"
              underline="hover"
              // Alvo de toque >= 48px (WCAG 2.5.8 / Material) sem mudar o visual
              sx={{ display: 'inline-flex', alignItems: 'center', minHeight: 48, px: 1 }}
            >
              {t('auth.forgotPassword')}
            </Link>
          </Box>

          <Divider sx={{ my: pageSpacing.sectionSpacing }}>{t('common.or')}</Divider>

          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.5 }}>
            <Button
              fullWidth
              variant="outlined"
              size="large"
              startIcon={loading ? <CircularProgress size={20} /> : <Google />}
              onClick={handleGoogleLogin}
              disabled={loading}
              sx={{
                minHeight: 48,
                py: 1.35,
                px: { xs: 1.25, sm: 2 },
                fontSize: { xs: '0.95rem', sm: '1rem' },
                fontWeight: 600,
                borderRadius: 999,
                whiteSpace: 'nowrap',
                borderColor: theme.palette.info.main,
                color: theme.palette.info.main,
                '& .MuiButton-startIcon': { mr: { xs: 1, sm: 1.25 } },
                '&:hover': {
                  borderColor: theme.palette.mode === 'dark' ? theme.palette.info.light : theme.palette.info.dark,
                  backgroundColor: alpha(theme.palette.info.main, 0.04),
                },
              }}
            >
              {t('auth.continueWithGoogle')}
            </Button>

            <Button
              fullWidth
              variant="contained"
              size="large"
              startIcon={loading ? <CircularProgress size={20} color="inherit" /> : <AppleIcon />}
              onClick={handleAppleLogin}
              disabled={loading}
              sx={{
                minHeight: 48,
                py: 1.35,
                px: { xs: 1.25, sm: 2 },
                fontSize: { xs: '0.95rem', sm: '1rem' },
                fontWeight: 600,
                borderRadius: 999,
                whiteSpace: 'nowrap',
                bgcolor: theme.palette.mode === 'dark'
                  ? theme.palette.common.white
                  : theme.palette.common.black,
                color: theme.palette.mode === 'dark'
                  ? theme.palette.common.black
                  : theme.palette.common.white,
                boxShadow: 'none',
                '& .MuiButton-startIcon': { mr: { xs: 1, sm: 1.25 } },
                '&:hover': {
                  bgcolor: theme.palette.mode === 'dark'
                    ? alpha(theme.palette.common.white, 0.88)
                    : alpha(theme.palette.common.black, 0.86),
                  boxShadow: 'none',
                },
              }}
            >
              {t('auth.continueWithApple')}
            </Button>

            {passkeySupported && (
              <Button
                fullWidth
                variant="outlined"
                size="large"
                startIcon={loading ? <CircularProgress size={20} color="inherit" /> : <Fingerprint />}
                onClick={handlePasskeyLogin}
                disabled={loading}
                sx={{
                  minHeight: 48,
                  py: 1.35,
                  px: { xs: 1.25, sm: 2 },
                  fontSize: { xs: '0.95rem', sm: '1rem' },
                  fontWeight: 600,
                  borderRadius: 999,
                  whiteSpace: 'nowrap',
                  borderColor: theme.palette.primary.main,
                  color: theme.palette.primary.main,
                  '& .MuiButton-startIcon': { mr: { xs: 1, sm: 1.25 } },
                  '&:hover': {
                    borderColor: theme.palette.primary.dark,
                    backgroundColor: alpha(theme.palette.primary.main, 0.06),
                  },
                }}
              >
                {t('auth.signInWithPasskey')}
              </Button>
            )}
          </Box>

          <Box sx={{ textAlign: 'center', mt: 3 }}>
            <Typography variant="body2" color="text.secondary">
              {t('auth.noAccount')}{' '}
              <Link component={RouterLink} to={buildRegisterLink()} underline="hover" sx={{ whiteSpace: 'nowrap', display: 'inline-flex', alignItems: 'center', minHeight: 48, px: 0.5 }}>
                {t('auth.createAccount')}
              </Link>
            </Typography>
          </Box>
        </CardContent>
      </Card>
      </Box>
    </Box>
  );
}

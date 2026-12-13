import React, { useEffect, useState } from 'react';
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
  Person,
  Email,
  Lock,
  Visibility,
  VisibilityOff,
  Google,
  ArrowBack,
  Key,
} from '@mui/icons-material';
import { useTheme, useMediaQuery, alpha } from '@mui/material';
import { getAuth } from 'firebase/auth';
import { useAuth } from '../../contexts/AuthContext';
import { getAuthErrorMessage } from '../../utils/firebaseErrors';
import { validateName } from '../../utils/validation';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { useTranslation } from 'react-i18next';
import { AppLogo } from '../../components/common/AppLogo';
import { AppleIcon } from '../../components/common/AppleIcon';
import { sxPresets } from '../../theme/sxPresets';
import { pageSpacing } from '../../theme/pageTokens';
import { createLogger } from '../../utils/logger';

const logger = createLogger('RegisterScreen');

export function RegisterScreen() {
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.register'));
  const theme = useTheme();
  const isMd = useMediaQuery(theme.breakpoints.up('md'));
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [inviteCode, setInviteCode] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  // #1339: erros por campo (highlight + helperText) em vez de um único Alert genérico
  const [fieldErrors, setFieldErrors] = useState<{
    name?: string;
    email?: string;
    password?: string;
    confirmPassword?: string;
    inviteCode?: string;
  }>({});

  const { signUp, signInWithGoogle, signInWithApple } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();

  useEffect(() => {
    const queryInvite = searchParams.get('invite');
    if (queryInvite) {
      setInviteCode(queryInvite);
      try {
        sessionStorage.setItem('inviteCode', queryInvite);
      } catch (error) {
        logger.warn('Failed to persist invite code from URL:', error);
      }
      return;
    }

    try {
      const storedInviteCode = sessionStorage.getItem('inviteCode');
      if (storedInviteCode) setInviteCode(storedInviteCode);
    } catch (error) {
      logger.warn('Failed to read invite code from sessionStorage:', error);
    }
  }, [searchParams]);

  /**
   * Resolve destino pós-cadastro (mesma lógica do LoginScreen).
   * Anti open-redirect: aceita apenas paths internos.
   * FIX #574: antes hardcoded `/`.
   */
  const resolveRedirect = (): string => {
    // #2225: preserva search/hash do deep link (vide LoginScreen).
    const from = (location.state as {
      from?: { pathname?: string; search?: string; hash?: string };
    } | null)?.from;
    const fromState = from?.pathname
      ? `${from.pathname}${from.search ?? ''}${from.hash ?? ''}`
      : undefined;
    const fromQuery = searchParams.get('redirect');
    const candidate = fromState || fromQuery || '/';
    return candidate.startsWith('/') && !candidate.startsWith('//')
      ? candidate
      : '/';
  };

  const normalizeInviteCode = (value: string) => value.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');

  const validateInviteOnly = (inviteCodeVal: string) => {
    const errs: typeof fieldErrors = {};
    if (!inviteCodeVal) errs.inviteCode = t('auth.errorInviteRequired');
    else if (!/^[A-Z0-9]{6,10}$/.test(inviteCodeVal)) errs.inviteCode = t('auth.errorInviteInvalidFormat');

    setFieldErrors((prev) => ({ ...prev, inviteCode: errs.inviteCode }));
    return !errs.inviteCode;
  };

  const validate = (emailVal: string, inviteCodeVal: string) => {
    const errs: typeof fieldErrors = {};
    if (!inviteCodeVal) errs.inviteCode = t('auth.errorInviteRequired');
    else if (!/^[A-Z0-9]{6,10}$/.test(inviteCodeVal)) errs.inviteCode = t('auth.errorInviteInvalidFormat');

    // #3187: validateName (utils/validation.ts) é a fonte única de verdade
    // do tamanho mínimo (2) — antes divergia (3 aqui vs 2 no util).
    if (!name.trim()) errs.name = t('auth.errorEnterName');
    else if (!validateName(name).valid) errs.name = t('auth.errorNameMinLength');

    if (!emailVal) errs.email = t('auth.errorEnterEmail');
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(emailVal)) errs.email = t('auth.errorInvalidEmail');

    if (!password) errs.password = t('auth.errorEnterPassword');
    else if (password.length < 6) errs.password = t('auth.errorPasswordMinLength');

    if (password !== confirmPassword) errs.confirmPassword = t('auth.errorPasswordMismatch');

    setFieldErrors(errs);
    return Object.keys(errs).length === 0;
  };

  const handleRegister = async (e: React.FormEvent) => {
    e.preventDefault();
    // #1339: normaliza email (trim + lowercase) antes de validar e enviar,
    // evitando mismatch de autenticação por espaços/caixa (ex: " User@X.com ").
    const normalizedEmail = email.trim().toLowerCase();
    const normalizedInviteCode = normalizeInviteCode(inviteCode);
    if (normalizedEmail !== email) setEmail(normalizedEmail);
    if (normalizedInviteCode !== inviteCode) setInviteCode(normalizedInviteCode);
    if (!validate(normalizedEmail, normalizedInviteCode)) return;

    setLoading(true);
    setError('');

    try {
      try {
        sessionStorage.removeItem('inviteCode');
      } catch (error) {
        logger.warn('Failed to remove invite code from sessionStorage:', error);
      }
      await signUp(normalizedEmail, password, name.trim(), normalizedInviteCode);
      navigate(resolveRedirect(), { replace: true });
    } catch (err) {
      setError(getAuthErrorMessage(err, t('auth.registerFailed')));
    } finally {
      setLoading(false);
    }
  };

  const handleGoogleLogin = async () => {
    const normalizedInviteCode = normalizeInviteCode(inviteCode);
    if (normalizedInviteCode !== inviteCode) setInviteCode(normalizedInviteCode);
    if (!validateInviteOnly(normalizedInviteCode)) return;

    setLoading(true);
    setError('');

    try {
      await signInWithGoogle(normalizedInviteCode);
      // #3192: no fluxo redirect (fallback de popup), a página navega para o
      // Google antes de haver um currentUser. signInWithGoogle retorna sem
      // erro, mas ainda não há sessão — não navegamos. Após o retorno do
      // redirect, a página recarrega, getRedirectResult processa o resultado,
      // onAuthStateChanged dispara, e o PublicRoute redireciona para '/'.
      if (!getAuth().currentUser) return;
      navigate(resolveRedirect(), { replace: true });
    } catch (err) {
      setError(getAuthErrorMessage(err, t('auth.googleLoginFailed')));
    } finally {
      setLoading(false);
    }
  };

  const handleAppleLogin = async () => {
    const normalizedInviteCode = normalizeInviteCode(inviteCode);
    if (normalizedInviteCode !== inviteCode) setInviteCode(normalizedInviteCode);
    if (!validateInviteOnly(normalizedInviteCode)) return;

    setLoading(true);
    setError('');

    try {
      await signInWithApple(normalizedInviteCode);
      if (!getAuth().currentUser) return;
      navigate(resolveRedirect(), { replace: true });
    } catch (err) {
      setError(getAuthErrorMessage(err, t('auth.appleLoginFailed')));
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
            {t('auth.createAccountTitle')}
          </Typography>
          <Typography variant="body1" color="primary.contrastText" sx={{ mt: 0.75, textAlign: 'center', maxWidth: 340 }}>
            {t('auth.joinTagline')}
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
                background: `linear-gradient(135deg, ${theme.palette.primary.main} 0%, ${theme.palette.secondary.main} 100%)`,
                minHeight: '100dvh',
              }),
        }}
      >
      <Card
        sx={{
          maxWidth: 440,
          width: '100%',
          borderRadius: 4,
          boxShadow: isMd ? theme.shadows[2] : (t) => t.shadows[16],
          position: 'relative',
        }}
      >
        <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
          {!isMd && (
          <Box sx={{ textAlign: 'center', mb: { xs: 2.5, sm: 3 } }}>
            <IconButton
              onClick={() => navigate('/login')}
              sx={{ position: 'absolute', left: 16, top: 16 }}
              aria-label={t('auth.backToLogin')}
            >
              <ArrowBack />
            </IconButton>
            
            <AppLogo
              size="medium"
              shape="circle"
              alt={t('alt.logo')}
              sx={{ mx: 'auto', mb: 2 }}
            />
            <Typography component="h1" variant="h5" fontWeight={800} color="primary">
              {t('auth.createAccountTitle')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mt: 0.25 }}>
              {t('auth.joinTagline')}
            </Typography>
          </Box>
          )}

          {error && (
            <Alert severity="error" sx={{ mb: 2, borderRadius: 2.5 }} role="alert" aria-live="assertive">
              {error}
            </Alert>
          )}

          <Alert severity="info" sx={{ mb: 2.5, borderRadius: 2.5 }}>
            {t('auth.inviteOnlyNotice')}
          </Alert>

          <form onSubmit={handleRegister} aria-label={t('auth.createAccountTitle')}>
            <TextField
              fullWidth
              label={t('auth.inviteCode')}
              value={inviteCode}
              onChange={(e) => {
                setInviteCode(e.target.value.toUpperCase());
                if (fieldErrors.inviteCode) setFieldErrors((p) => ({ ...p, inviteCode: undefined }));
              }}
              error={!!fieldErrors.inviteCode}
              helperText={fieldErrors.inviteCode || t('auth.inviteCodeHelper')}
              disabled={loading}
              inputProps={{ autoComplete: 'one-time-code', maxLength: 10 }}
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <Key color="action" />
                  </InputAdornment>
                ),
              }}
              sx={{ mb: 2 }}
            />

            <TextField
              fullWidth
              label={t('auth.fullName')}
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                if (fieldErrors.name) setFieldErrors((p) => ({ ...p, name: undefined }));
              }}
              error={!!fieldErrors.name}
              helperText={fieldErrors.name}
              disabled={loading}
              inputProps={{ autoComplete: 'name', maxLength: 50 }}
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <Person color="action" />
                  </InputAdornment>
                ),
              }}
              sx={{ mb: 2 }}
            />

            <TextField
              fullWidth
              label={t('auth.email')}
              type="email"
              value={email}
              onChange={(e) => {
                setEmail(e.target.value);
                if (fieldErrors.email) setFieldErrors((p) => ({ ...p, email: undefined }));
              }}
              error={!!fieldErrors.email}
              helperText={fieldErrors.email}
              disabled={loading}
              inputProps={{
                autoComplete: 'email',
                maxLength: 254,
                spellCheck: false,
                autoCapitalize: 'none',
                enterKeyHint: 'next',
              }}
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
              onChange={(e) => {
                setPassword(e.target.value);
                if (fieldErrors.password) setFieldErrors((p) => ({ ...p, password: undefined }));
              }}
              error={!!fieldErrors.password}
              helperText={fieldErrors.password}
              disabled={loading}
              inputProps={{ autoComplete: 'new-password', maxLength: 128, enterKeyHint: 'next' }}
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
              sx={{ mb: 2 }}
            />

            <TextField
              fullWidth
              label={t('auth.confirmPasswordField')}
              type={showPassword ? 'text' : 'password'}
              value={confirmPassword}
              onChange={(e) => {
                setConfirmPassword(e.target.value);
                if (fieldErrors.confirmPassword)
                  setFieldErrors((p) => ({ ...p, confirmPassword: undefined }));
              }}
              error={!!fieldErrors.confirmPassword}
              helperText={fieldErrors.confirmPassword}
              disabled={loading}
              inputProps={{ autoComplete: 'new-password', maxLength: 128, enterKeyHint: 'next' }}
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <Lock color="action" />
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
              {loading ? <CircularProgress size={24} sx={{ color: theme.palette.common.white }} /> : t('auth.createAccount')}
            </Button>
          </form>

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
          </Box>

          <Box sx={{ textAlign: 'center', mt: 3 }}>
            <Typography variant="body2" color="text.secondary">
              {t('auth.alreadyHaveAccount')}{' '}
              <Link
                component={RouterLink}
                to="/login"
                underline="hover"
                sx={{ whiteSpace: 'nowrap', display: 'inline-flex', alignItems: 'center', minHeight: 48, px: 0.5 }}
              >
                {t('auth.login')}
              </Link>
            </Typography>
          </Box>
        </CardContent>
      </Card>
      </Box>
    </Box>
  );
}

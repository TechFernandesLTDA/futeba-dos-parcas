import React, { useState } from 'react';
import { useNavigate, Link as RouterLink } from 'react-router-dom';
import {
  Box,
  Card,
  CardContent,
  TextField,
  Button,
  Typography,
  Alert,
  CircularProgress,
  InputAdornment,
  IconButton,
  Link,
} from '@mui/material';
import {
  Email,
  ArrowBack,
} from '@mui/icons-material';
import { useTheme, useMediaQuery, alpha } from '@mui/material';
import { useTranslation } from 'react-i18next';
import { useAuth } from '../../contexts/AuthContext';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { AppLogo } from '../../components/common/AppLogo';
import { sxPresets } from '../../theme/sxPresets';

export function ForgotPasswordScreen() {
  const { t } = useTranslation();
  useDocumentTitle(t('auth.forgotPasswordTitle'));
  const theme = useTheme();
  const isMd = useMediaQuery(theme.breakpoints.up('md'));
  const [email, setEmail] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState(false);

  const { resetPassword } = useAuth();
  const navigate = useNavigate();

  const handleReset = async (e: React.FormEvent) => {
    e.preventDefault();
    const normalizedEmail = email.trim().toLowerCase();
    if (!normalizedEmail) {
      setError(t('auth.forgotPasswordFillEmail'));
      return;
    }

    setLoading(true);
    setError('');

    try {
      await resetPassword(normalizedEmail);
    } catch (err) {
      // FIX #930: Não distinguir auth/user-not-found — previne enumeração de email.
      // auth/invalid-email lança exceção antes do Firebase tentar enviar, então
      // é seguro exibir. Qualquer outro erro é tratado genericamente.
      const code = (err as { code?: string })?.code;
      if (code === 'auth/invalid-email') {
        setError(t('auth.forgotPasswordInvalidEmail'));
        setLoading(false);
        return;
      }
      // Para user-not-found e todos os outros erros: sempre exibir sucesso genérico.
      // Isso previne que um atacante enumere quais emails estão cadastrados.
    } finally {
      setLoading(false);
    }
    // Sempre exibir mensagem de sucesso, independente de o email existir ou não
    setSuccess(true);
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
          <Typography component="h1" variant="h4" fontWeight={800} color="primary.contrastText" sx={{ letterSpacing: '-0.02em', textAlign: 'center' }}>
            {t('auth.forgotPasswordTitle')}
          </Typography>
          {/* #4069: sem alpha — garante contraste AA em todo o gradiente */}
          <Typography variant="body1" color="primary.contrastText" sx={{ mt: 0.75, textAlign: 'center', maxWidth: 340 }}>
            {t('auth.forgotPasswordSubtitle')}
          </Typography>
        </Box>
      )}
      <Box
        sx={{
          flex: 1,
          display: 'flex',
          alignItems: 'center',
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
          borderRadius: 4,
          boxShadow: isMd ? theme.shadows[2] : (t) => t.shadows[16],
        }}
      >
        <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
          {!isMd && (
          <>
          <Box sx={{ mb: 2 }}>
            <IconButton onClick={() => navigate('/login')} sx={{ ml: -1 }} aria-label={t('auth.forgotPasswordBackAriaLabel')}>
              <ArrowBack />
            </IconButton>
          </Box>

          <Box sx={{ textAlign: 'center', mb: 4 }}>
            {/* Logo padronizada — AppLogo (PNG canônico do app) */}
            <AppLogo
              size="large"
              shape="circle"
              alt={t('alt.logo')}
              sx={{ mx: 'auto', mb: 2 }}
            />
            <Typography component="h1" variant="h5" fontWeight={800} color="primary">
              {t('auth.forgotPasswordTitle')}
            </Typography>
            <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>
              {t('auth.forgotPasswordSubtitle')}
            </Typography>
          </Box>
          </>
          )}

          {error && (
            <Alert severity="error" sx={{ mb: 2, borderRadius: 2 }} role="alert" aria-live="assertive">
              {error}
            </Alert>
          )}

          {success ? (
            <Box sx={{ textAlign: 'center' }}>
              <Alert severity="success" sx={{ mb: 3, borderRadius: 2 }} aria-live="polite">
                {t('auth.forgotPasswordEmailSent')}
              </Alert>
              <Button
                variant="contained"
                fullWidth
                size="large"
                onClick={() => navigate('/login')}
                sx={{ py: 1.4, borderRadius: 999, fontWeight: 700 }}
              >
                {t('auth.forgotPasswordBackToLogin')}
              </Button>
            </Box>
          ) : (
            <form onSubmit={handleReset} aria-label={t('auth.forgotPasswordFormAriaLabel')}>
              <TextField
                fullWidth
                label={t('auth.forgotPasswordEmailLabel')}
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                disabled={loading}
                inputProps={{ autoComplete: 'email', maxLength: 254 }}
                InputProps={{
                  startAdornment: (
                    <InputAdornment position="start">
                      <Email color="action" />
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
                  },
                ]}
              >
                {loading ? <CircularProgress size={24} sx={{ color: theme.palette.common.white }} /> : t('auth.forgotPasswordSendLink')}
              </Button>
            </form>
          )}

          <Box sx={{ textAlign: 'center', mt: 3 }}>
            <Typography variant="body2" color="text.secondary">
              {t('auth.forgotPasswordRememberPassword')}{' '}
              <Link
                component={RouterLink}
                to="/login"
                underline="hover"
                sx={{ whiteSpace: 'nowrap', display: 'inline-flex', alignItems: 'center', minHeight: 48, px: 0.5 }}
              >
                {t('auth.forgotPasswordSignIn')}
              </Link>
            </Typography>
          </Box>
        </CardContent>
      </Card>
      </Box>
    </Box>
  );
}

import { PageContainer } from '../../components/common/PageContainer';
import React, { useEffect, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import {
  Alert,
  Avatar,
  Box,
  Button,
  Card,
  CardContent,
  CircularProgress,
  Stack,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  Group as GroupIcon,
  CheckCircle as CheckIcon,
  Error as ErrorIcon,
  Login as LoginIcon,
  SportsSoccer as GameIcon,
} from '@mui/icons-material';
import { doc, getDoc } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { useInvitePlayers } from '../../hooks/useGroups';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { createLogger } from '../../utils/logger';
import { useTranslation } from 'react-i18next';

const logger = createLogger('JoinByInviteScreen');

interface InvitePreview {
  type: 'GROUP' | 'GAME';
  groupId: string;
  groupName: string;
  gameId?: string;
  gameName?: string;
  inviterName: string;
  expired: boolean;
  used: boolean;
}

/**
 * Tela de aceitar convite via link compartilhado /join/:code.
 *
 * Fluxo:
 * 1. Lookup do code na collection invites
 * 2. Mostra preview do grupo + inviter
 * 3. Botao "Entrar no grupo" chama joinByInviteCode
 * 4. Sucesso: navega pra /group/:groupId
 *
 * Issue #514.
 */
export const JoinByInviteScreen: React.FC = () => {
  const { t } = useTranslation();
  const theme = useTheme();
  useDocumentTitle(t('page.title.acceptInvite'));
  const { code } = useParams<{ code: string }>();
  const navigate = useNavigate();
  const { firebaseUser } = useAuth();
  const { showError } = useToast();
  const { joinByInviteCode, loading: joining } = useInvitePlayers();

  const [preview, setPreview] = useState<InvitePreview | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;

    async function lookup() {
      if (!code) {
        setError(t('feedback.invite.codeNotInformed'));
        setLoading(false);
        return;
      }
      try {
        const upperCode = code.toUpperCase();
        // #2351: lookup por doc-id == code (get), nao where('code') (LIST).
        const inviteSnap = await getDoc(doc(db, 'invites', upperCode));
        if (cancelled) return;

        if (!inviteSnap.exists()) {
          setError(t('feedback.invite.notFound'));
          setLoading(false);
          return;
        }

        const data = inviteSnap.data();
        const expiresAt = data.expires_at?.toDate?.() ?? null;
        const expired = expiresAt ? expiresAt.getTime() < Date.now() : true;
        const used = data.used === true;

        setPreview({
          type: data.game_id ? 'GAME' : (data.type || 'GROUP'),
          groupId: data.group_id || '',
          groupName: data.group_name || 'Grupo',
          gameId: data.game_id || undefined,
          gameName: data.game_name || undefined,
          inviterName: data.inviter_name || 'Organizador',
          expired,
          used,
        });
        setLoading(false);
      } catch (err) {
        if (cancelled) return;
        logger.error('Erro ao buscar convite:', err);
        showError(t('feedback.invite.loadError'));
        setError(t('feedback.invite.loadError'));
        setLoading(false);
      }
    }

    lookup();
    return () => {
      cancelled = true;
    };
  }, [code, showError, t]);

  const handleJoin = async () => {
    if (!code || !preview) return;
    if (preview.expired) {
      showError(t('feedback.invite.expired'));
      return;
    }
    if (preview.used) {
      showError(t('feedback.invite.alreadyUsed'));
      return;
    }

    if (preview.type === 'GAME' && preview.gameId) {
      navigate(`/game/${preview.gameId}`, { replace: true });
      return;
    }

    try {
      await joinByInviteCode(code);
      navigate(`/group/${preview.groupId}`, { replace: true });
    } catch {
      // useInvitePlayers já registra o erro e mostra o motivo (código usado,
      // expirado, já é membro, bloqueado). Um segundo aviso genérico aqui
      // escondia esse motivo.
    }
  };

  if (!firebaseUser) {
    // ProtectedRoute geralmente cuida disso, mas garantia extra
    return (
      <PageContainer maxWidth="focused">
        <Card sx={{ borderRadius: 3.5, overflow: 'hidden' }}>
          <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
            <Stack alignItems="center" spacing={2}>
              <Box
                sx={{
                  width: 72,
                  height: 72,
                  borderRadius: 3,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  bgcolor: alpha(theme.palette.primary.main, 0.12),
                  color: 'primary.main',
                }}
              >
                <LoginIcon sx={{ fontSize: 40 }} aria-hidden="true" />
              </Box>
              <Typography variant="h6" fontWeight={700} textAlign="center">
                Faça login para aceitar o convite
              </Typography>
              <Button
                variant="contained"
                size="large"
                fullWidth
                onClick={() =>
                  navigate(`/login?redirect=${encodeURIComponent(`/join/${code}`)}`)
                }
              >
                Entrar
              </Button>
            </Stack>
          </CardContent>
        </Card>
      </PageContainer>
    );
  }

  if (loading) {
    return (
      <PageContainer maxWidth="focused">
        <Card sx={{ borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
            <Stack alignItems="center" spacing={2}>
              <CircularProgress />
              <Typography color="text.secondary">Carregando convite…</Typography>
            </Stack>
          </CardContent>
        </Card>
      </PageContainer>
    );
  }

  if (error || !preview) {
    return (
      <PageContainer maxWidth="focused">
        <Card sx={{ borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
            <Stack alignItems="center" spacing={2}>
              <Box
                sx={{
                  width: 72,
                  height: 72,
                  borderRadius: 3,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  bgcolor: alpha(theme.palette.error.main, 0.12),
                  color: 'error.main',
                }}
              >
                <ErrorIcon sx={{ fontSize: 40 }} aria-hidden="true" />
              </Box>
              <Typography variant="h6" fontWeight={700}>Convite inválido</Typography>
              <Typography color="text.secondary" textAlign="center">
                {error || 'Este convite não existe.'}
              </Typography>
              <Button variant="outlined" fullWidth onClick={() => navigate('/')}>
                Voltar
              </Button>
            </Stack>
          </CardContent>
        </Card>
      </PageContainer>
    );
  }

  if (preview.expired || preview.used) {
    return (
      <PageContainer maxWidth="focused">
        <Card sx={{ borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
            <Stack alignItems="center" spacing={2}>
              <Box
                sx={{
                  width: 72,
                  height: 72,
                  borderRadius: 3,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  bgcolor: alpha(theme.palette.warning.main, 0.14),
                  color: 'warning.main',
                }}
              >
                <ErrorIcon sx={{ fontSize: 40 }} aria-hidden="true" />
              </Box>
              <Typography variant="h6" fontWeight={700}>
                {preview.used ? 'Convite já usado' : 'Convite expirado'}
              </Typography>
              <Alert severity="warning" sx={{ width: '100%' }}>
                {preview.used
                  ? 'Este convite já foi utilizado. Peça um novo ao organizador.'
                  : 'Este convite expirou. Peça um novo ao organizador.'}
              </Alert>
              <Button variant="outlined" fullWidth onClick={() => navigate('/')}>
                Voltar
              </Button>
            </Stack>
          </CardContent>
        </Card>
      </PageContainer>
    );
  }

  const isGameInvite = preview.type === 'GAME' && preview.gameId;

  return (
    <PageContainer maxWidth="focused">
      <Card sx={{ borderRadius: 3.5, overflow: 'hidden' }}>
        <Box
          sx={{
            height: 6,
            background: `linear-gradient(90deg, ${theme.palette.primary.main}, ${theme.palette.success.main})`,
          }}
        />
        <CardContent sx={{ p: { xs: 3, sm: 4 } }}>
          <Stack alignItems="center" spacing={3}>
            <Avatar
              sx={{
                bgcolor: isGameInvite ? 'success.main' : 'primary.main',
                width: 72,
                height: 72,
                boxShadow: `0 8px 24px ${alpha(theme.palette.primary.main, 0.25)}`,
              }}
            >
              {isGameInvite ? <GameIcon sx={{ fontSize: 40 }} aria-hidden="true" /> : <GroupIcon sx={{ fontSize: 40 }} aria-hidden="true" />}
            </Avatar>

            <Stack alignItems="center" spacing={1}>
              <Typography variant="caption" color="text.secondary" fontWeight={600}>
                {preview.inviterName} convidou você para
              </Typography>
              <Typography variant="h5" textAlign="center" fontWeight={800}>
                {isGameInvite ? (preview.gameName || 'Jogo') : preview.groupName}
              </Typography>
              {isGameInvite && preview.groupName && (
                <Typography variant="body2" color="text.secondary">
                  Grupo: {preview.groupName}
                </Typography>
              )}
            </Stack>

            <Alert severity="info" sx={{ width: '100%', borderRadius: 2 }}>
              {isGameInvite
                ? 'Ao aceitar, você será direcionado para os detalhes do jogo e poderá confirmar sua presença.'
                : 'Ao aceitar, você se torna membro deste grupo e pode participar dos jogos.'}
            </Alert>

            <Box sx={{ width: '100%', display: 'flex', gap: 1.5 }}>
              <Button
                fullWidth
                size="large"
                variant="outlined"
                onClick={() => navigate('/')}
                disabled={joining}
              >
                Recusar
              </Button>
              <Button
                fullWidth
                size="large"
                variant="contained"
                startIcon={joining ? <CircularProgress size={16} aria-hidden="true" /> : <CheckIcon aria-hidden="true" />}
                onClick={handleJoin}
                disabled={joining}
              >
                {joining ? 'Entrando…' : (isGameInvite ? 'Ver jogo' : 'Aceitar e entrar')}
              </Button>
            </Box>
          </Stack>
        </CardContent>
      </Card>
    </PageContainer>
  );
};

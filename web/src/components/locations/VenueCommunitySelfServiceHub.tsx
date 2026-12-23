import React, { useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Alert,
  Avatar,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Divider,
  FormControl,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Stack,
  Tab,
  Tabs,
  TextField,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  AddAPhoto as AddPhotoIcon,
  CheckCircle as ApprovedIcon,
  ContentCopy as CopyIcon,
  FlagOutlined as FlagIcon,
  Forum as ForumIcon,
  GroupAdd as GroupAddIcon,
  HourglassTop as PendingIcon,
  PhotoLibrary as PhotosIcon,
  Send as SendIcon,
  Share as ShareIcon,
  ThumbDownOffAlt as ThumbDownIcon,
  ThumbUp as ThumbUpFilledIcon,
  ThumbUpOffAlt as ThumbUpIcon,
  VerifiedUser as CheckinIcon,
  WhatsApp as WhatsAppIcon,
} from '@mui/icons-material';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import {
  CommunityPhotoCategory,
  PHOTO_MAX_BYTES,
  VenueCommunityPostType,
  useVenueSelfService,
} from '../../hooks/useVenueSelfService';
import { readLocationIntelligence } from '../../hooks/useCommunityVenueIntelligence';
import { Location } from '../../types/location';

interface VenueCommunitySelfServiceHubProps {
  location: Location;
}

const PHOTO_CATEGORY_LABELS: Record<CommunityPhotoCategory, string> = {
  PITCH: 'Gramado / Quadra',
  EXTERIOR: 'Fachada',
  LIGHTING: 'Iluminação',
  LOCKER_ROOM: 'Vestiário',
  PARKING: 'Estacionamento',
  PRICE_BOARD: 'Tabela de preços',
  OTHER: 'Outro',
};

const POST_TYPE_LABELS: Record<VenueCommunityPostType, string> = {
  RESENHA: 'Resenha',
  VAGA_ABERTA: 'Vaga aberta',
  ALERTA_QUADRA: 'Alerta',
  CONVITE_GRUPO: 'Convite de grupo',
};

export const VenueCommunitySelfServiceHub: React.FC<VenueCommunitySelfServiceHubProps> = ({
  location,
}) => {
  const theme = useTheme();
  const navigate = useNavigate();
  const { user } = useAuth();
  const { showSuccess, showError } = useToast();
  const fileInputRef = useRef<HTMLInputElement>(null);

  const {
    photos,
    posts,
    loading,
    error,
    uploadingPhoto,
    postingMessage,
    busyId,
    uploadCommunityPhoto,
    votePhoto,
    postMessage,
    reactMessage,
  } = useVenueSelfService(location.id);

  const [tab, setTab] = useState(0);
  const [photoCategory, setPhotoCategory] = useState<CommunityPhotoCategory>('PITCH');
  const [photoCaption, setPhotoCaption] = useState('');
  const [postFilter, setPostFilter] = useState<VenueCommunityPostType | 'ALL'>('ALL');
  const [postType, setPostType] = useState<VenueCommunityPostType>('RESENHA');
  const [messageDraft, setMessageDraft] = useState('');

  const filteredPosts = useMemo(() => {
    if (postFilter === 'ALL') return posts;
    return posts.filter((p) => p.type === postFilter);
  }, [posts, postFilter]);

  const shareUrl =
    typeof window !== 'undefined'
      ? `${window.location.origin}/locations/${location.id}`
      : `https://futebadosparcas.com.br/locations/${location.id}`;

  const medianHourly = useMemo(
    () => readLocationIntelligence(location).communityPricing?.medianHourly ?? null,
    [location],
  );

  const whatsappText = useMemo(() => {
    const parts = [
      `Bora jogar em *${location.name}*!`,
      location.address ? `Endereço: ${location.address}` : null,
      typeof medianHourly === 'number'
        ? `Preço médio informado pela comunidade: R$ ${medianHourly.toFixed(0)}/h`
        : null,
      `Veja fotos, resenha, preços e crie seu grupo aqui: ${shareUrl}`,
    ].filter(Boolean);
    return parts.join('\n');
  }, [location.name, location.address, medianHourly, shareUrl]);

  const handlePhotoFileSelected = async (event: React.ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    if (file.size > PHOTO_MAX_BYTES) {
      showError('A foto deve ter no máximo 5 MB.');
      return;
    }
    try {
      const result = await uploadCommunityPhoto(file, photoCategory, photoCaption, !location.photoUrl);
      setPhotoCaption('');
      if (result.status === 'APPROVED') {
        showSuccess(`Foto publicada direto na galeria! (+${result.pointsAwarded} pts)`);
      } else {
        showSuccess(`Foto enviada para validação da comunidade! (+${result.pointsAwarded} pts)`);
      }
    } catch (err) {
      showError(err instanceof Error ? err.message : 'Erro ao enviar foto da quadra.');
    }
  };

  const handleVotePhoto = async (photoId: string, vote: 'CONFIRM' | 'REJECT') => {
    try {
      const res = await votePhoto(photoId, vote);
      if (!res) return;
      if (res.status === 'APPROVED') {
        showSuccess('Foto confirmada e promovida para a galeria da quadra!');
      } else if (res.status === 'REJECTED') {
        showSuccess('Foto removida pelo consenso da comunidade.');
      } else {
        showSuccess(vote === 'CONFIRM' ? 'Confirmação registrada (+5 pts).' : 'Report registrado (+5 pts).');
      }
    } catch (err) {
      showError(err instanceof Error ? err.message : 'Não foi possível votar nesta foto.');
    }
  };

  const handleSubmitPost = async () => {
    const trimmed = messageDraft.trim();
    if (trimmed.length < 5) {
      showError('Escreva pelo menos 5 caracteres para publicar.');
      return;
    }
    try {
      const res = await postMessage(postType, trimmed);
      setMessageDraft('');
      showSuccess(`Publicado na resenha da quadra! (+${res?.pointsAwarded ?? 5} pts)`);
    } catch (err) {
      showError(err instanceof Error ? err.message : 'Erro ao publicar mensagem.');
    }
  };

  const handleReactPost = async (postId: string, action: 'LIKE' | 'FLAG') => {
    try {
      const res = await reactMessage(postId, action);
      if (!res) return;
      if (action === 'FLAG') {
        showSuccess(
          res.status === 'HIDDEN_BY_COMMUNITY'
            ? 'Mensagem ocultada automaticamente pela comunidade.'
            : 'Sinalização registrada. Obrigado por ajudar a moderar!',
        );
      }
    } catch (err) {
      showError(err instanceof Error ? err.message : 'Não foi possível registrar sua ação.');
    }
  };

  const handleCopyLink = async () => {
    try {
      await navigator.clipboard.writeText(shareUrl);
      showSuccess('Link da quadra copiado!');
    } catch {
      showError('Não foi possível copiar o link.');
    }
  };

  const handleCreateGroupAtVenue = () => {
    const params = new URLSearchParams();
    params.set('locationName', location.name);
    if (location.city) params.set('city', location.city);
    navigate(`/group/create?${params.toString()}`);
  };

  const handleOpenWhatsApp = () => {
    window.open(
      `https://wa.me/?text=${encodeURIComponent(whatsappText)}`,
      '_blank',
      'noopener,noreferrer',
    );
  };

  return (
    <Card
      variant="outlined"
      sx={{
        mb: 3,
        borderRadius: 3,
        borderColor: alpha(theme.palette.primary.main, 0.25),
      }}
    >
      <CardContent sx={{ p: { xs: 2, sm: 3 } }}>
        <Stack direction="row" justifyContent="space-between" alignItems="flex-start" spacing={2} sx={{ mb: 2 }}>
          <Box>
            <Typography variant="h6" fontWeight={700}>
              Comunidade Autossuficiente
            </Typography>
            <Typography variant="body2" color="text.secondary">
              Envie e valide fotos, converse na resenha, convide a galera ou crie um grupo direto desta quadra.
            </Typography>
          </Box>
          <Chip
            size="small"
            color="primary"
            variant="outlined"
            label={`${photos.length} fotos • ${posts.length} recados`}
          />
        </Stack>

        <Tabs
          value={tab}
          onChange={(_e, next) => setTab(next)}
          variant="scrollable"
          scrollButtons="auto"
          sx={{ mb: 2, borderBottom: 1, borderColor: 'divider' }}
        >
          <Tab icon={<PhotosIcon fontSize="small" />} iconPosition="start" label="Fotos da Comunidade" />
          <Tab icon={<ForumIcon fontSize="small" />} iconPosition="start" label="Resenha da Quadra" />
          <Tab icon={<ShareIcon fontSize="small" />} iconPosition="start" label="Convidar & Criar Grupo" />
        </Tabs>

        {error && (
          <Alert severity="error" sx={{ mb: 2 }}>
            {error}
          </Alert>
        )}

        {loading && (
          <Box sx={{ display: 'flex', justifyContent: 'center', py: 3 }}>
            <CircularProgress size={28} />
          </Box>
        )}

        {!loading && tab === 0 && (
          <Stack spacing={2}>
            <Paper
              variant="outlined"
              sx={{
                p: 2,
                borderRadius: 2,
                bgcolor: alpha(theme.palette.primary.main, 0.03),
              }}
            >
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5} alignItems={{ sm: 'center' }}>
                <FormControl size="small" sx={{ minWidth: 165 }}>
                  <InputLabel id="venue-photo-cat-label">Categoria</InputLabel>
                  <Select
                    labelId="venue-photo-cat-label"
                    label="Categoria"
                    value={photoCategory}
                    onChange={(e) => setPhotoCategory(e.target.value as CommunityPhotoCategory)}
                  >
                    {(Object.keys(PHOTO_CATEGORY_LABELS) as CommunityPhotoCategory[]).map((key) => (
                      <MenuItem key={key} value={key}>
                        {PHOTO_CATEGORY_LABELS[key]}
                      </MenuItem>
                    ))}
                  </Select>
                </FormControl>
                <TextField
                  size="small"
                  fullWidth
                  label="Legenda (opcional)"
                  placeholder="Ex.: Gramado reformado, ótima iluminação"
                  value={photoCaption}
                  onChange={(e) => setPhotoCaption(e.target.value)}
                  inputProps={{ maxLength: 200 }}
                />
                <input
                  ref={fileInputRef}
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  hidden
                  onChange={handlePhotoFileSelected}
                />
                <Button
                  variant="contained"
                  startIcon={uploadingPhoto ? <CircularProgress size={16} color="inherit" /> : <AddPhotoIcon />}
                  disabled={uploadingPhoto || !user?.id}
                  onClick={() => fileInputRef.current?.click()}
                  sx={{ minHeight: 40, whiteSpace: 'nowrap' }}
                >
                  {uploadingPhoto ? 'Enviando...' : 'Enviar foto'}
                </Button>
              </Stack>
              <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 1 }}>
                JPG, PNG ou WebP (máx. 5 MB). Quem já fez check-in ou é Curador publica na hora; demais entram por consenso (3 pontos).
              </Typography>
            </Paper>

            {photos.length === 0 ? (
              <Paper variant="outlined" sx={{ p: 3, textAlign: 'center', borderRadius: 2 }}>
                <PhotosIcon sx={{ fontSize: 36, color: 'text.disabled', mb: 1 }} />
                <Typography variant="body2" color="text.secondary">
                  Ainda não há fotos enviadas pela comunidade. Seja o primeiro a mostrar como está a quadra!
                </Typography>
              </Paper>
            ) : (
              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)', md: 'repeat(3, 1fr)' },
                  gap: 2,
                }}
              >
                {photos.map((photo) => {
                  const isOwn = user?.id === photo.uploaderUid;
                  const myVote = user?.id ? photo.voters[user.id]?.vote : undefined;
                  const isBusy = busyId === photo.id;

                  return (
                    <Paper key={photo.id} variant="outlined" sx={{ borderRadius: 2, overflow: 'hidden' }}>
                      <Box
                        component="img"
                        src={photo.photoUrl}
                        alt={photo.caption || PHOTO_CATEGORY_LABELS[photo.category]}
                        sx={{
                          width: '100%',
                          height: 160,
                          objectFit: 'cover',
                          display: 'block',
                          bgcolor: theme.palette.action.hover,
                        }}
                      />
                      <Box sx={{ p: 1.5 }}>
                        <Stack direction="row" spacing={0.5} flexWrap="wrap" useFlexGap sx={{ mb: 0.75 }}>
                          <Chip
                            size="small"
                            label={PHOTO_CATEGORY_LABELS[photo.category]}
                            variant="outlined"
                          />
                          <Chip
                            size="small"
                            icon={photo.status === 'APPROVED' ? <ApprovedIcon /> : <PendingIcon />}
                            color={photo.status === 'APPROVED' ? 'success' : 'warning'}
                            label={photo.status === 'APPROVED' ? 'Aprovada' : 'Em validação'}
                          />
                          {photo.hasCheckinEvidence && (
                            <Chip size="small" icon={<CheckinIcon />} color="info" label="Check-in GPS" />
                          )}
                        </Stack>
                        {photo.caption && (
                          <Typography variant="body2" sx={{ mb: 0.5 }}>
                            {photo.caption}
                          </Typography>
                        )}
                        <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mb: 1 }}>
                          Por {photo.uploaderName} • 👍 {photo.confirmWeight} / 👎 {photo.rejectWeight}
                        </Typography>
                        {!isOwn && user?.id && (
                          <Stack direction="row" spacing={1}>
                            <Button
                              size="small"
                              variant={myVote === 'CONFIRM' ? 'contained' : 'outlined'}
                              color="success"
                              startIcon={isBusy ? <CircularProgress size={14} /> : <ThumbUpIcon />}
                              disabled={isBusy}
                              onClick={() => handleVotePhoto(photo.id, 'CONFIRM')}
                              fullWidth
                            >
                              Confirmar
                            </Button>
                            <Button
                              size="small"
                              variant={myVote === 'REJECT' ? 'contained' : 'outlined'}
                              color="error"
                              startIcon={<ThumbDownIcon />}
                              disabled={isBusy}
                              onClick={() => handleVotePhoto(photo.id, 'REJECT')}
                              fullWidth
                            >
                              Reportar
                            </Button>
                          </Stack>
                        )}
                      </Box>
                    </Paper>
                  );
                })}
              </Box>
            )}
          </Stack>
        )}

        {!loading && tab === 1 && (
          <Stack spacing={2}>
            <Paper variant="outlined" sx={{ p: 2, borderRadius: 2 }}>
              <Stack spacing={1.5}>
                <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                  {(Object.keys(POST_TYPE_LABELS) as VenueCommunityPostType[]).map((key) => (
                    <Chip
                      key={key}
                      label={POST_TYPE_LABELS[key]}
                      color={postType === key ? 'primary' : 'default'}
                      variant={postType === key ? 'filled' : 'outlined'}
                      onClick={() => setPostType(key)}
                    />
                  ))}
                </Stack>
                <TextField
                  multiline
                  minRows={2}
                  maxRows={4}
                  fullWidth
                  label="Deixe seu recado para a comunidade"
                  placeholder="Ex.: Tem vaga para goleiro hoje às 20h, ou avise sobre chuva/reforma..."
                  value={messageDraft}
                  onChange={(e) => setMessageDraft(e.target.value)}
                  inputProps={{ maxLength: 600 }}
                />
                <Stack direction="row" justifyContent="space-between" alignItems="center">
                  <Typography variant="caption" color="text.secondary">
                    {messageDraft.length}/600 • 3 sinalizações ocultam automaticamente
                  </Typography>
                  <Button
                    variant="contained"
                    endIcon={postingMessage ? <CircularProgress size={16} color="inherit" /> : <SendIcon />}
                    disabled={postingMessage || !user?.id || messageDraft.trim().length < 5}
                    onClick={handleSubmitPost}
                  >
                    {postingMessage ? 'Publicando...' : 'Publicar'}
                  </Button>
                </Stack>
              </Stack>
            </Paper>

            <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
              <Chip
                size="small"
                label="Todas"
                color={postFilter === 'ALL' ? 'primary' : 'default'}
                onClick={() => setPostFilter('ALL')}
              />
              {(Object.keys(POST_TYPE_LABELS) as VenueCommunityPostType[]).map((key) => (
                <Chip
                  key={key}
                  size="small"
                  label={POST_TYPE_LABELS[key]}
                  color={postFilter === key ? 'primary' : 'default'}
                  onClick={() => setPostFilter(key)}
                />
              ))}
            </Stack>

            {filteredPosts.length === 0 ? (
              <Paper variant="outlined" sx={{ p: 3, textAlign: 'center', borderRadius: 2 }}>
                <ForumIcon sx={{ fontSize: 36, color: 'text.disabled', mb: 1 }} />
                <Typography variant="body2" color="text.secondary">
                  Nenhuma mensagem nesta categoria ainda. Puxe a resenha da quadra!
                </Typography>
              </Paper>
            ) : (
              <Stack divider={<Divider flexItem />} spacing={1.5}>
                {filteredPosts.map((post) => {
                  const isOwn = user?.id === post.authorUid;
                  const liked = user?.id ? post.likedBy.includes(user.id) : false;
                  const flagged = user?.id ? post.flaggedBy.includes(user.id) : false;
                  const isBusy = busyId === post.id;

                  return (
                    <Box key={post.id} sx={{ pt: 1 }}>
                      <Stack direction="row" spacing={1.5} alignItems="flex-start">
                        <Avatar src={post.authorPhotoUrl || undefined} sx={{ width: 34, height: 34 }}>
                          {post.authorName.charAt(0).toUpperCase()}
                        </Avatar>
                        <Box sx={{ flex: 1, minWidth: 0 }}>
                          <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap" useFlexGap>
                            <Typography variant="subtitle2" fontWeight={700}>
                              {post.authorName}
                            </Typography>
                            <Chip
                              size="small"
                              label={POST_TYPE_LABELS[post.type]}
                              color={
                                post.type === 'ALERTA_QUADRA'
                                  ? 'warning'
                                  : post.type === 'VAGA_ABERTA'
                                    ? 'success'
                                    : post.type === 'CONVITE_GRUPO'
                                      ? 'info'
                                      : 'default'
                              }
                              variant="outlined"
                            />
                          </Stack>
                          <Typography variant="body2" sx={{ mt: 0.5, whiteSpace: 'pre-wrap' }}>
                            {post.message}
                          </Typography>
                          <Stack direction="row" spacing={1} sx={{ mt: 1 }}>
                            <Button
                              size="small"
                              color={liked ? 'primary' : 'inherit'}
                              startIcon={liked ? <ThumbUpFilledIcon fontSize="small" /> : <ThumbUpIcon fontSize="small" />}
                              disabled={isBusy || !user?.id}
                              onClick={() => handleReactPost(post.id, 'LIKE')}
                            >
                              {post.likesCount > 0 ? `Curtir (${post.likesCount})` : 'Curtir'}
                            </Button>
                            {!isOwn && (
                              <Button
                                size="small"
                                color={flagged ? 'error' : 'inherit'}
                                startIcon={<FlagIcon fontSize="small" />}
                                disabled={isBusy || flagged || !user?.id}
                                onClick={() => handleReactPost(post.id, 'FLAG')}
                              >
                                {flagged ? 'Sinalizado' : 'Sinalizar'}
                              </Button>
                            )}
                          </Stack>
                        </Box>
                      </Stack>
                    </Box>
                  );
                })}
              </Stack>
            )}
          </Stack>
        )}

        {!loading && tab === 2 && (
          <Stack spacing={2}>
            <Alert severity="info">
              Traga sua turma! Você pode criar um grupo já vinculado a esta quadra, chamar no WhatsApp ou compartilhar o link direto com preços e fotos da comunidade.
            </Alert>
            <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
              <Button
                variant="contained"
                startIcon={<GroupAddIcon />}
                onClick={handleCreateGroupAtVenue}
                fullWidth
                sx={{ minHeight: 44 }}
              >
                Criar grupo nesta quadra
              </Button>
              <Button
                variant="contained"
                color="success"
                startIcon={<WhatsAppIcon />}
                onClick={handleOpenWhatsApp}
                fullWidth
                sx={{ minHeight: 44 }}
              >
                Convidar no WhatsApp
              </Button>
              <Button
                variant="outlined"
                startIcon={<CopyIcon />}
                onClick={handleCopyLink}
                fullWidth
                sx={{ minHeight: 44 }}
              >
                Copiar link da quadra
              </Button>
            </Stack>
          </Stack>
        )}
      </CardContent>
    </Card>
  );
};

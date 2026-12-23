import React, { useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import {
  Alert,
  Avatar,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  FormControl,
  IconButton,
  InputLabel,
  LinearProgress,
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
  AutoAwesome as SparkleIcon,
  CheckCircle as ApprovedIcon,
  Close as CloseIcon,
  ContentCopy as CopyIcon,
  FlagOutlined as FlagIcon,
  Forum as ForumIcon,
  GroupAdd as GroupAddIcon,
  HourglassTop as PendingIcon,
  PhotoLibrary as PhotosIcon,
  Security as PrivacyIcon,
  Send as SendIcon,
  Share as ShareIcon,
  SportsSoccer as CreateGameIcon,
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
  CommunityVenuePhoto,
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

const TIER_LABELS: Record<string, string> = {
  OLHEIRO: 'Olheiro',
  BOLEIRO_VERIFICADO: 'Boleiro Verificado',
  CURADOR: 'Curador',
  EMBAIXADOR: 'Embaixador',
};

const QUICK_MESSAGE_TEMPLATES: Array<{
  type: VenueCommunityPostType;
  label: string;
  text: string;
}> = [
  { type: 'VAGA_ABERTA', label: 'Preciso de goleiro hoje', text: 'Preciso de goleiro hoje aqui na quadra! Alguém disponível?' },
  { type: 'VAGA_ABERTA', label: 'Tem vaga aberta', text: 'Temos vaga aberta na nossa pelada. Chama aqui na resenha!' },
  { type: 'ALERTA_QUADRA', label: 'Quadra coberta / sem chuva', text: 'Confirmando agora: quadra seca e pronta para jogo!' },
  { type: 'RESENHA', label: 'Iluminação excelente', text: 'Joguei à noite e a iluminação da quadra está excelente.' },
];

const CONSENSUS_TARGET = 3;

function formatRelativeTime(date: Date | null): string {
  if (!date) return 'agora';
  const diffSec = Math.max(0, Math.floor((Date.now() - date.getTime()) / 1000));
  if (diffSec < 60) return 'agora';
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `há ${diffMin} min`;
  const diffHours = Math.floor(diffMin / 60);
  if (diffHours < 24) return `há ${diffHours} h`;
  const diffDays = Math.floor(diffHours / 24);
  return `há ${diffDays} d`;
}

export const VenueCommunitySelfServiceHub: React.FC<VenueCommunitySelfServiceHubProps> = ({
  location,
}) => {
  const { t } = useTranslation();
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
  const [lightboxPhoto, setLightboxPhoto] = useState<CommunityVenuePhoto | null>(null);
  const [postFilter, setPostFilter] = useState<VenueCommunityPostType | 'ALL'>('ALL');
  const [postType, setPostType] = useState<VenueCommunityPostType>('RESENHA');
  const [messageDraft, setMessageDraft] = useState('');

  const filteredPosts = useMemo(() => {
    if (postFilter === 'ALL') return posts;
    return posts.filter((p) => p.type === postFilter);
  }, [posts, postFilter]);

  const approvedCount = useMemo(
    () => photos.filter((p) => p.status === 'APPROVED').length,
    [photos],
  );

  const pendingPhotosCount = useMemo(
    () => photos.filter((p) => p.status === 'PENDING').length,
    [photos],
  );

  const medianHourly = useMemo(
    () => readLocationIntelligence(location).communityPricing?.medianHourly ?? null,
    [location],
  );

  const intelligenceScore = useMemo(
    () => readLocationIntelligence(location).communityIntelligenceScore ?? 100,
    [location],
  );

  const contributionHint = useMemo(() => {
    if (pendingPhotosCount > 0) {
      return {
        message: `${pendingPhotosCount} ${pendingPhotosCount === 1 ? 'foto aguardando' : 'fotos aguardando'} validação cruzada da comunidade.`,
        cta: 'Validar fotos (+5 XP)',
        targetTab: 0,
      };
    }
    if (approvedCount < 3) {
      return {
        message: 'Esta quadra ainda tem poucas fotos. Ajude mostrando o gramado, iluminação ou fachada.',
        cta: 'Enviar foto (+15 XP)',
        targetTab: 0,
      };
    }
    if (medianHourly === null || intelligenceScore < 70) {
      return {
        message: 'Dados incompletos nesta quadra. Atualize preço, estrutura ou deixe um aviso útil na resenha.',
        cta: 'Contribuir na resenha (+5 XP)',
        targetTab: 1,
      };
    }
    return null;
  }, [pendingPhotosCount, approvedCount, medianHourly, intelligenceScore]);

  const shareUrl =
    typeof window !== 'undefined'
      ? `${window.location.origin}/locations/${location.id}`
      : `https://futebadosparcas.com.br/locations/${location.id}`;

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

  const getPostAccentColor = (type: VenueCommunityPostType): string => {
    switch (type) {
      case 'VAGA_ABERTA':
        return theme.palette.success.main;
      case 'ALERTA_QUADRA':
        return theme.palette.warning.main;
      case 'CONVITE_GRUPO':
        return theme.palette.info.main;
      default:
        return theme.palette.primary.main;
    }
  };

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
      const xpNote =
        typeof result.xp_awarded === 'number' && result.xp_awarded > 0
          ? ` +${result.xp_awarded} XP`
          : result.daily_cap_reached
            ? ' (teto diário de 150 XP atingido)'
            : ` +${result.pointsAwarded} pts`;
      if (result.status === 'APPROVED') {
        showSuccess(`Foto publicada direto na galeria! (${xpNote.trim()})`);
      } else {
        showSuccess(`Foto enviada para validação da comunidade! (${xpNote.trim()})`);
      }
    } catch (err) {
      showError(err instanceof Error ? err.message : 'Erro ao enviar foto da quadra.');
    }
  };

  const handleVotePhoto = async (photoId: string, vote: 'CONFIRM' | 'REJECT') => {
    try {
      const res = await votePhoto(photoId, vote);
      if (!res) return;
      const xpNote =
        typeof res.xp_awarded === 'number' && res.xp_awarded > 0
          ? ` +${res.xp_awarded} XP`
          : res.daily_cap_reached
            ? ' (teto diário atingido)'
            : ' +5 XP';
      if (res.status === 'APPROVED') {
        showSuccess(`Foto confirmada e promovida para a galeria da quadra! (${xpNote.trim()})`);
      } else if (res.status === 'REJECTED') {
        showSuccess(`Foto removida pelo consenso da comunidade. (${xpNote.trim()})`);
        setLightboxPhoto(null);
      } else {
        showSuccess(vote === 'CONFIRM' ? `Confirmação registrada (${xpNote.trim()}).` : `Report registrado (${xpNote.trim()}).`);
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
      const xpNote =
        typeof res?.xp_awarded === 'number' && res.xp_awarded > 0
          ? ` +${res.xp_awarded} XP`
          : res?.daily_cap_reached
            ? ' (teto diário de 150 XP atingido)'
            : ` +${res?.pointsAwarded ?? 5} XP`;
      showSuccess(`Publicado na resenha da quadra! (${xpNote.trim()})`);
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

  const handleCreateGameAtVenue = () => {
    const params = new URLSearchParams();
    params.set('locationId', location.id);
    params.set('locationName', location.name);
    navigate(`/games/create?${params.toString()}`);
  };

  const handleOpenWhatsApp = () => {
    window.open(
      `https://wa.me/?text=${encodeURIComponent(whatsappText)}`,
      '_blank',
      'noopener,noreferrer',
    );
  };

  const activeLightbox = lightboxPhoto
    ? photos.find((p) => p.id === lightboxPhoto.id) ?? lightboxPhoto
    : null;

  return (
    <Card
      variant="outlined"
      sx={{
        mb: 3,
        borderRadius: 3,
        overflow: 'hidden',
        borderColor: alpha(theme.palette.primary.main, 0.22),
        bgcolor: 'background.paper',
      }}
    >
      <Box
        sx={{
          px: { xs: 2, sm: 3 },
          pt: { xs: 2, sm: 2.5 },
          pb: 1.5,
          background: `linear-gradient(135deg, ${alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.16 : 0.07)} 0%, ${alpha(theme.palette.secondary.main, theme.palette.mode === 'dark' ? 0.08 : 0.03)} 100%)`,
          borderBottom: `1px solid ${alpha(theme.palette.divider, 0.7)}`,
        }}
      >
        <Stack direction={{ xs: 'column', sm: 'row' }} justifyContent="space-between" alignItems={{ sm: 'center' }} spacing={1.5}>
          <Stack direction="row" spacing={1.25} alignItems="center">
            <Avatar
              sx={{
                width: 40,
                height: 40,
                bgcolor: alpha(theme.palette.primary.main, 0.14),
                color: 'primary.main',
              }}
            >
              <SparkleIcon fontSize="small" />
            </Avatar>
            <Box>
              <Typography variant="h6" fontWeight={700} lineHeight={1.2}>
                Comunidade Autossuficiente
              </Typography>
              <Typography variant="body2" color="text.secondary">
                Envie e valide fotos, converse na resenha, convide a galera ou crie grupo e jogo direto daqui.
              </Typography>
            </Box>
          </Stack>
          <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap>
            <Chip
              size="small"
              color="primary"
              variant="outlined"
              label={`${photos.length} fotos (${approvedCount} ok)`}
              sx={{ fontVariantNumeric: 'tabular-nums' }}
            />
            <Chip
              size="small"
              variant="outlined"
              label={`${posts.length} recados`}
              sx={{ fontVariantNumeric: 'tabular-nums' }}
            />
          </Stack>
        </Stack>
      </Box>

      <CardContent sx={{ p: { xs: 2, sm: 3 }, pt: 1.5 }}>
        {contributionHint && (
          <Alert
            severity="info"
            variant="outlined"
            sx={{ mb: 2, borderRadius: 2, alignItems: 'center' }}
            action={
              <Button
                color="primary"
                size="small"
                variant="contained"
                onClick={() => setTab(contributionHint.targetTab)}
                sx={{ whiteSpace: 'nowrap' }}
              >
                {contributionHint.cta}
              </Button>
            }
          >
            <Typography variant="body2" fontWeight={500}>
              {contributionHint.message}
            </Typography>
          </Alert>
        )}

        <Tabs
          value={tab}
          onChange={(_e, next) => setTab(next)}
          variant="scrollable"
          scrollButtons="auto"
          sx={{ mb: 2.5, borderBottom: 1, borderColor: 'divider' }}
        >
          <Tab icon={<PhotosIcon fontSize="small" />} iconPosition="start" label="Fotos da Comunidade" />
          <Tab icon={<ForumIcon fontSize="small" />} iconPosition="start" label="Resenha da Quadra" />
          <Tab icon={<ShareIcon fontSize="small" />} iconPosition="start" label="Convidar & Criar Grupo" />
        </Tabs>

        {error && (
          <Alert severity="error" sx={{ mb: 2, borderRadius: 2 }}>
            {error}
          </Alert>
        )}

        {loading && (
          <Box sx={{ display: 'flex', justifyContent: 'center', py: 3 }}>
            <CircularProgress size={28} />
          </Box>
        )}

        {!loading && tab === 0 && (
          <Stack spacing={2.5}>
            <Paper
              variant="outlined"
              sx={{
                p: 2,
                borderRadius: 2.5,
                borderStyle: 'dashed',
                borderColor: alpha(theme.palette.primary.main, 0.4),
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
                  sx={{ minHeight: 44, whiteSpace: 'nowrap', px: 2.5 }}
                >
                  {uploadingPhoto ? 'Enviando...' : 'Enviar foto (+15 XP)'}
                </Button>
              </Stack>
              <Stack direction="row" spacing={0.75} alignItems="center" sx={{ mt: 1 }}>
                <PrivacyIcon sx={{ fontSize: 15, color: 'text.secondary' }} />
                <Typography variant="caption" color="text.secondary">
                  EXIF removido automaticamente • JPG/PNG/WebP até 5 MB • Check-in ou Curador publica na hora; demais entram com 3 pontos.
                </Typography>
              </Stack>
            </Paper>

            {photos.length === 0 ? (
              <Paper variant="outlined" sx={{ p: 4, textAlign: 'center', borderRadius: 2.5 }}>
                <PhotosIcon sx={{ fontSize: 40, color: 'text.disabled', mb: 1 }} />
                <Typography variant="subtitle2" fontWeight={600}>
                  Nenhuma foto comunitária ainda
                </Typography>
                <Typography variant="body2" color="text.secondary">
                  Seja o primeiro a mostrar como está o gramado, a iluminação ou o estacionamento!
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
                  const consensusPct = Math.min(100, Math.round((photo.confirmWeight / CONSENSUS_TARGET) * 100));

                  return (
                    <Paper
                      key={photo.id}
                      variant="outlined"
                      sx={{
                        borderRadius: 2.5,
                        overflow: 'hidden',
                        transition: 'transform 180ms ease, box-shadow 180ms ease',
                        '&:hover': {
                          transform: 'translateY(-2px)',
                          boxShadow: theme.shadows[3],
                        },
                      }}
                    >
                      <Box
                        component="button"
                        type="button"
                        onClick={() => setLightboxPhoto(photo)}
                        aria-label={`Ampliar foto: ${photo.caption || PHOTO_CATEGORY_LABELS[photo.category]}`}
                        sx={{
                          display: 'block',
                          width: '100%',
                          p: 0,
                          m: 0,
                          border: 0,
                          cursor: 'pointer',
                          bgcolor: theme.palette.action.hover,
                        }}
                      >
                        <Box
                          component="img"
                          src={photo.photoUrl}
                          alt={photo.caption || PHOTO_CATEGORY_LABELS[photo.category]}
                          sx={{
                            width: '100%',
                            height: 168,
                            objectFit: 'cover',
                            display: 'block',
                          }}
                        />
                      </Box>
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
                        <Typography
                          variant="caption"
                          color="text.secondary"
                          sx={{ display: 'block', mb: photo.status === 'PENDING' ? 0.5 : 1, fontVariantNumeric: 'tabular-nums' }}
                        >
                          {photo.uploaderName} ({TIER_LABELS[photo.uploaderTier] || photo.uploaderTier}) • {formatRelativeTime(photo.createdAt)}
                        </Typography>
                        {photo.status === 'PENDING' && (
                          <Box sx={{ mb: 1 }}>
                            <Stack direction="row" justifyContent="space-between" sx={{ mb: 0.25 }}>
                              <Typography variant="caption" color="text.secondary">
                                Consenso para publicar
                              </Typography>
                              <Typography variant="caption" fontWeight={700} sx={{ fontVariantNumeric: 'tabular-nums' }}>
                                {photo.confirmWeight}/{CONSENSUS_TARGET}
                              </Typography>
                            </Stack>
                            <LinearProgress
                              variant="determinate"
                              value={consensusPct}
                              color="success"
                              sx={{ height: 6, borderRadius: 3 }}
                            />
                          </Box>
                        )}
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
                              sx={{ minHeight: 38 }}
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
                              sx={{ minHeight: 38 }}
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
            <Paper variant="outlined" sx={{ p: 2, borderRadius: 2.5 }}>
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
                <Box>
                  <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mb: 0.75 }}>
                    Atalhos rápidos:
                  </Typography>
                  <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap>
                    {QUICK_MESSAGE_TEMPLATES.map((tpl) => (
                      <Chip
                        key={tpl.label}
                        size="small"
                        variant="outlined"
                        label={tpl.label}
                        onClick={() => {
                          setPostType(tpl.type);
                          setMessageDraft(tpl.text);
                        }}
                      />
                    ))}
                  </Stack>
                </Box>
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
                  <Typography variant="caption" color="text.secondary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                    {messageDraft.length}/600 • 3 sinalizações ocultam automaticamente
                  </Typography>
                  <Button
                    variant="contained"
                    endIcon={postingMessage ? <CircularProgress size={16} color="inherit" /> : <SendIcon />}
                    disabled={postingMessage || !user?.id || messageDraft.trim().length < 5}
                    onClick={handleSubmitPost}
                    sx={{ minHeight: 40 }}
                  >
                    {postingMessage ? 'Publicando...' : 'Publicar (+5 XP)'}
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
              <Paper variant="outlined" sx={{ p: 4, textAlign: 'center', borderRadius: 2.5 }}>
                <ForumIcon sx={{ fontSize: 40, color: 'text.disabled', mb: 1 }} />
                <Typography variant="body2" color="text.secondary">
                  Nenhuma mensagem nesta categoria ainda. Puxe a resenha da quadra!
                </Typography>
              </Paper>
            ) : (
              <Stack divider={<Divider flexItem />} spacing={1.25}>
                {filteredPosts.map((post) => {
                  const isOwn = user?.id === post.authorUid;
                  const liked = user?.id ? post.likedBy.includes(user.id) : false;
                  const flagged = user?.id ? post.flaggedBy.includes(user.id) : false;
                  const isBusy = busyId === post.id;
                  const accent = getPostAccentColor(post.type);

                  return (
                    <Box
                      key={post.id}
                      sx={{
                        pl: 1.5,
                        py: 1,
                        borderLeft: `3px solid ${accent}`,
                        borderRadius: '0 8px 8px 0',
                        bgcolor: alpha(accent, theme.palette.mode === 'dark' ? 0.06 : 0.03),
                      }}
                    >
                      <Stack direction="row" spacing={1.5} alignItems="flex-start">
                        <Avatar src={post.authorPhotoUrl || undefined} sx={{ width: 34, height: 34 }}>
                          {post.authorName.charAt(0).toUpperCase()}
                        </Avatar>
                        <Box sx={{ flex: 1, minWidth: 0 }}>
                          <Stack direction="row" spacing={0.75} alignItems="center" flexWrap="wrap" useFlexGap>
                            <Typography variant="subtitle2" fontWeight={700}>
                              {post.authorName}
                            </Typography>
                            <Chip
                              size="small"
                              label={TIER_LABELS[post.authorTier] || post.authorTier}
                              variant="outlined"
                              sx={{ height: 20, fontSize: '0.68rem' }}
                            />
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
                            <Typography variant="caption" color="text.secondary">
                              {formatRelativeTime(post.createdAt)}
                            </Typography>
                          </Stack>
                          <Typography variant="body2" sx={{ mt: 0.5, whiteSpace: 'pre-wrap' }}>
                            {post.message}
                          </Typography>
                          <Stack direction="row" spacing={1} sx={{ mt: 0.75 }}>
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
            <Alert severity="info" sx={{ borderRadius: 2 }}>
              Traga sua turma! Crie um grupo ou marque um jogo já vinculado a esta quadra, convide pelo WhatsApp ou copie o link direto com preços e fotos da comunidade.
            </Alert>
            <Box
              sx={{
                display: 'grid',
                gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)' },
                gap: 1.5,
              }}
            >
              <Button
                variant="contained"
                startIcon={<GroupAddIcon />}
                onClick={handleCreateGroupAtVenue}
                sx={{ minHeight: 48, borderRadius: 2 }}
              >
                Criar grupo nesta quadra
              </Button>
              <Button
                variant="contained"
                color="secondary"
                startIcon={<CreateGameIcon />}
                onClick={handleCreateGameAtVenue}
                sx={{ minHeight: 48, borderRadius: 2 }}
              >
                Criar jogo nesta quadra
              </Button>
              <Button
                variant="contained"
                color="success"
                startIcon={<WhatsAppIcon />}
                onClick={handleOpenWhatsApp}
                sx={{ minHeight: 48, borderRadius: 2 }}
              >
                Convidar no WhatsApp
              </Button>
              <Button
                variant="outlined"
                startIcon={<CopyIcon />}
                onClick={handleCopyLink}
                sx={{ minHeight: 48, borderRadius: 2 }}
              >
                Copiar link da quadra
              </Button>
            </Box>
          </Stack>
        )}
      </CardContent>

      <Dialog
        open={Boolean(activeLightbox)}
        onClose={() => setLightboxPhoto(null)}
        maxWidth="md"
        fullWidth
      >
        {activeLightbox && (
          <>
            <DialogTitle sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap" useFlexGap>
                <Typography variant="subtitle1" fontWeight={700}>
                  {PHOTO_CATEGORY_LABELS[activeLightbox.category]}
                </Typography>
                {activeLightbox.hasCheckinEvidence && (
                  <Chip size="small" icon={<CheckinIcon />} color="info" label="Check-in GPS" />
                )}
              </Stack>
              <IconButton aria-label={t('common.close')} onClick={() => setLightboxPhoto(null)}>
                <CloseIcon />
              </IconButton>
            </DialogTitle>
            <DialogContent dividers>
              <Box
                component="img"
                src={activeLightbox.photoUrl}
                alt={activeLightbox.caption || PHOTO_CATEGORY_LABELS[activeLightbox.category]}
                sx={{
                  width: '100%',
                  maxHeight: '62vh',
                  objectFit: 'contain',
                  borderRadius: 2,
                  bgcolor: theme.palette.action.hover,
                  mb: 1.5,
                }}
              />
              {activeLightbox.caption && (
                <Typography variant="body1" sx={{ mb: 1 }}>
                  {activeLightbox.caption}
                </Typography>
              )}
              <Typography variant="caption" color="text.secondary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                Enviada por {activeLightbox.uploaderName} ({TIER_LABELS[activeLightbox.uploaderTier] || activeLightbox.uploaderTier}) •{' '}
                👍 {activeLightbox.confirmWeight} / 👎 {activeLightbox.rejectWeight}
              </Typography>
            </DialogContent>
            <DialogActions>
              {user?.id && user.id !== activeLightbox.uploaderUid && (
                <>
                  <Button
                    color="error"
                    startIcon={<ThumbDownIcon />}
                    disabled={busyId === activeLightbox.id}
                    onClick={() => handleVotePhoto(activeLightbox.id, 'REJECT')}
                  >
                    Reportar
                  </Button>
                  <Button
                    variant="contained"
                    color="success"
                    startIcon={<ThumbUpIcon />}
                    disabled={busyId === activeLightbox.id}
                    onClick={() => handleVotePhoto(activeLightbox.id, 'CONFIRM')}
                  >
                    Confirmar foto
                  </Button>
                </>
              )}
              <Button onClick={() => setLightboxPhoto(null)}>Fechar</Button>
            </DialogActions>
          </>
        )}
      </Dialog>
    </Card>
  );
};

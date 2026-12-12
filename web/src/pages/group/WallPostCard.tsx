import React, { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Card,
  CardContent,
  Typography,
  IconButton,
  Menu,
  MenuItem,
  Box,
  Stack,
  Chip,
  useTheme,
  useMediaQuery,
  alpha,
  Dialog,
  Alert,
  Button,
  Skeleton,
} from '@mui/material';
import {
  MoreVert as MoreIcon,
  PushPin as PinIcon,
  Delete as DeleteIcon,
  Edit as EditIcon,
  Groups as GroupsIcon,
  Flag as ReportIcon,
  VisibilityOff as HideIcon,
  OpenInFull as OpenInFullIcon,
  Close as CloseIcon,
  WhatsApp as WhatsAppIcon,
} from '@mui/icons-material';
import { PlayerAvatar } from '../../components/common/GameCard';
import { ReactionBar } from '../../components/reactions/ReactionBar';
import { WallPost } from '../../hooks/useGroupWall';
import { formatRelativeTime } from '../../utils/dateUtils';
import { isWallPostVideo } from '../../utils/wallMedia';
import { WallPostVideoPlayer } from './WallPostVideoPlayer';
import { resolveWallPostStorageUrl } from '../../utils/wallMediaStorage';

interface WallPostCardProps {
  post: WallPost;
  isOwn: boolean;
  canManage: boolean;
  onEdit?: (post: WallPost) => void;
  onDelete?: (post: WallPost) => void;
  onTogglePin?: (postId: string, pinned: boolean) => void;
  originLabel?: string;
  onOpenOrigin?: () => void;
  onHide?: (post: WallPost) => void;
  onReport?: (post: WallPost) => void;
  onShareWhatsApp?: (post: WallPost) => void;
  resolveStorageUrl?: (path: string) => Promise<string>;
}

export const WallPostCard: React.FC<WallPostCardProps> = ({
  post,
  isOwn,
  canManage,
  onEdit,
  onDelete,
  onTogglePin,
  originLabel,
  onOpenOrigin,
  onHide,
  onReport,
  onShareWhatsApp,
  resolveStorageUrl,
}) => {
  const { t, i18n } = useTranslation();
  const theme = useTheme();
  const isMobile = useMediaQuery(theme.breakpoints.down('md'));
  const isVideo = isWallPostVideo(post.mediaType, post.mediaUrl, post.mediaPath);
  const [anchorEl, setAnchorEl] = useState<null | HTMLElement>(null);
  const [lightboxOpen, setLightboxOpen] = useState(false);
  const [mediaLoading, setMediaLoading] = useState(Boolean(post.mediaUrl));
  const [mediaFailed, setMediaFailed] = useState(false);
  const [mediaRetry, setMediaRetry] = useState(0);
  const [activeImageUrl, setActiveImageUrl] = useState(post.mediaUrl ?? '');
  const imageRecoveryAttemptedRef = useRef(false);
  const imageRecoveryGenerationRef = useRef(0);
  const menuOpen = Boolean(anchorEl);
  const exactDateTime = post.createdAt
    ? new Intl.DateTimeFormat(i18n.resolvedLanguage || i18n.language || 'pt-BR', {
      dateStyle: 'short',
      timeStyle: 'short',
    }).format(post.createdAt)
    : '';

  useEffect(() => {
    imageRecoveryGenerationRef.current += 1;
    imageRecoveryAttemptedRef.current = false;
    setActiveImageUrl(post.mediaUrl ?? '');
    setMediaLoading(Boolean(post.mediaUrl));
    setMediaFailed(false);
    setLightboxOpen(false);
    setMediaRetry(0);
  }, [post.mediaPath, post.mediaUrl, post.thumbnailUrl]);

  const handleRetryMedia = () => {
    imageRecoveryAttemptedRef.current = false;
    setActiveImageUrl(post.mediaUrl ?? '');
    setMediaFailed(false);
    setMediaLoading(true);
    setMediaRetry((current) => current + 1);
  };

  const handleImageError = async () => {
    if (!post.mediaPath || imageRecoveryAttemptedRef.current) {
      setMediaLoading(false);
      setMediaFailed(true);
      return;
    }
    imageRecoveryAttemptedRef.current = true;
    const generation = imageRecoveryGenerationRef.current;
    try {
      const freshUrl = await (resolveStorageUrl ?? resolveWallPostStorageUrl)(post.mediaPath);
      if (generation !== imageRecoveryGenerationRef.current) return;
      setActiveImageUrl(freshUrl);
      setMediaRetry((current) => current + 1);
    } catch {
      if (generation !== imageRecoveryGenerationRef.current) return;
      setMediaLoading(false);
      setMediaFailed(true);
    }
  };

  const handleOpenMenu = (event: React.MouseEvent<HTMLElement>) => {
    setAnchorEl(event.currentTarget);
  };

  const handleCloseMenu = () => {
    setAnchorEl(null);
  };

  return (
    <>
      <Card
        variant="outlined"
        sx={{
          opacity: post.deletedAt ? 0.6 : 1,
          borderColor: post.pinned ? alpha(theme.palette.primary.main, 0.4) : undefined,
          bgcolor: post.pinned ? alpha(theme.palette.primary.main, 0.03) : undefined,
        }}
      >
        <CardContent>
          <Stack spacing={1.5}>
            <Box sx={{ display: 'flex', alignItems: 'flex-start', gap: 1.5 }}>
              <PlayerAvatar
                name={post.authorName}
                photoUrl={post.authorPhotoUrl ?? undefined}
                size={40}
              />
              <Box sx={{ flex: 1, minWidth: 0 }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                  <Typography variant="subtitle2" fontWeight={600} noWrap>
                    {post.authorName}
                  </Typography>
                  {post.pinned && (
                    <Chip
                      icon={<PinIcon fontSize="small" />}
                      label={t('groupWall.pinned')}
                      size="small"
                      color="primary"
                      variant="outlined"
                    />
                  )}
                  {originLabel && (
                    <Chip
                      icon={<GroupsIcon fontSize="small" />}
                      label={originLabel}
                      size="small"
                      variant="outlined"
                      clickable={Boolean(onOpenOrigin)}
                      onClick={onOpenOrigin}
                    />
                  )}
                  <Typography
                    component="time"
                    dateTime={post.createdAt?.toISOString()}
                    variant="caption"
                    color="text.secondary"
                    title={exactDateTime}
                  >
                    {formatRelativeTime(post.createdAt)}{exactDateTime ? ` · ${exactDateTime}` : ''}
                  </Typography>
                  {post.editedAt && (
                    <Typography variant="caption" color="text.secondary">
                      ({t('groupWall.edited')})
                    </Typography>
                  )}
                </Box>
              </Box>
              {(isOwn || canManage || onHide || onReport) && (
                <IconButton
                  size="small"
                  onClick={handleOpenMenu}
                  aria-label={t('groupWall.postOptions')}
                  sx={{ ml: 'auto' }}
                >
                  <MoreIcon fontSize="small" />
                </IconButton>
              )}
            </Box>

            {post.text && (
              <Typography
                variant="body1"
                sx={{
                  whiteSpace: 'pre-wrap',
                  wordBreak: 'break-word',
                  color: post.deletedAt ? 'text.secondary' : 'text.primary',
                }}
              >
                {post.text}
              </Typography>
            )}

            {post.mediaUrl && isVideo && (
              <Box sx={{ position: 'relative' }}>
                <WallPostVideoPlayer
                  src={post.mediaUrl}
                  poster={post.thumbnailUrl}
                  mediaPath={post.mediaPath}
                  posterPath={post.thumbnailPath}
                  authorName={post.authorName}
                  resolveStorageUrl={resolveStorageUrl}
                />
                <IconButton
                  size="small"
                  onClick={() => setLightboxOpen(true)}
                  aria-label={t('groupWall.openVideoFullscreen', { name: post.authorName })}
                  disabled={Boolean(post.deletedAt)}
                  sx={{
                    position: 'absolute',
                    bottom: 8,
                    left: 8,
                    color: theme.palette.common.white,
                    bgcolor: alpha(theme.palette.common.black, 0.55),
                    '&:hover': { bgcolor: alpha(theme.palette.common.black, 0.72) },
                  }}
                >
                  <OpenInFullIcon fontSize="small" />
                </IconButton>
              </Box>
            )}

            {post.mediaUrl && !isVideo && (
              <Box
                sx={{
                  position: 'relative',
                  overflow: 'hidden',
                  borderRadius: 2,
                  bgcolor: theme.palette.action.hover,
                  minHeight: mediaLoading ? 180 : 0,
                }}
              >
                {mediaLoading && !mediaFailed && (
                  <Skeleton
                    variant="rectangular"
                    height={280}
                    animation="wave"
                    aria-label={t('common.loading')}
                    sx={{ position: 'absolute', inset: 0, zIndex: 1 }}
                  />
                )}
                {!mediaFailed && (
                  <Box
                    key={mediaRetry}
                    component="button"
                    type="button"
                    onClick={() => setLightboxOpen(true)}
                    aria-label={t('groupWall.openPhoto', { name: post.authorName })}
                    sx={{
                      position: 'relative',
                      display: 'block',
                      width: '100%',
                      p: 0,
                      border: 0,
                      cursor: 'pointer',
                      bgcolor: 'transparent',
                      '&:focus-visible': {
                        outline: `3px solid ${theme.palette.primary.main}`,
                        outlineOffset: -3,
                      },
                    }}
                  >
                    <Box
                      component="img"
                      src={activeImageUrl}
                      alt={t('groupWall.imageAlt', { name: post.authorName })}
                      loading="lazy"
                      onLoad={() => setMediaLoading(false)}
                      onError={() => void handleImageError()}
                      sx={{
                        display: 'block',
                        width: '100%',
                        maxHeight: 420,
                        objectFit: 'cover',
                        opacity: mediaLoading ? 0 : 1,
                      }}
                    />
                  </Box>
                )}
                {mediaFailed && (
                  <Alert
                    severity="warning"
                    action={(
                      <Button color="inherit" size="small" onClick={handleRetryMedia}>
                        {t('groupWall.retryImage')}
                      </Button>
                    )}
                    sx={{ borderRadius: 0 }}
                  >
                    {t('groupWall.imageLoadError')}
                  </Alert>
                )}
              </Box>
            )}

            {!post.deletedAt && (
              <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap' }}>
                <ReactionBar
                  targetPath={`groups/${post.groupId}/wall_posts/${post.id}`}
                  reactions={post.reactions ?? undefined}
                />
                {onShareWhatsApp && post.text && (
                  <Button
                    size="small"
                    color="success"
                    variant="text"
                    startIcon={<WhatsAppIcon fontSize="small" />}
                    onClick={() => onShareWhatsApp(post)}
                    aria-label={t('groupWall.shareWhatsAppAria')}
                    sx={{ ml: 'auto', minHeight: 36 }}
                  >
                    {t('groupWall.shareWhatsApp')}
                  </Button>
                )}
              </Box>
            )}
          </Stack>
        </CardContent>
      </Card>

      <Menu
        anchorEl={anchorEl}
        open={menuOpen}
        onClose={handleCloseMenu}
        anchorOrigin={{ vertical: 'bottom', horizontal: 'right' }}
        transformOrigin={{ vertical: 'top', horizontal: 'right' }}
      >
        {canManage && onTogglePin && (
          <MenuItem
            onClick={() => {
              onTogglePin(post.id, !post.pinned);
              handleCloseMenu();
            }}
          >
            <PinIcon fontSize="small" sx={{ mr: 1 }} />
            {post.pinned ? t('groupWall.unpin') : t('groupWall.pin')}
          </MenuItem>
        )}
        {isOwn && onEdit && (
          <MenuItem
            onClick={() => {
              onEdit(post);
              handleCloseMenu();
            }}
          >
            <EditIcon fontSize="small" sx={{ mr: 1 }} />
            {t('common.edit')}
          </MenuItem>
        )}
        {(isOwn || canManage) && onDelete && (
          <MenuItem
            onClick={() => {
              onDelete(post);
              handleCloseMenu();
            }}
            sx={{ color: theme.palette.error.main }}
          >
            <DeleteIcon fontSize="small" sx={{ mr: 1 }} />
            {t('common.delete')}
          </MenuItem>
        )}
        {onHide && (
          <MenuItem
            onClick={() => {
              onHide(post);
              handleCloseMenu();
            }}
          >
            <HideIcon fontSize="small" sx={{ mr: 1 }} />
            {t('socialFeed.hidePost')}
          </MenuItem>
        )}
        {onReport && (
          <MenuItem
            onClick={() => {
              onReport(post);
              handleCloseMenu();
            }}
            sx={{ color: theme.palette.warning.main }}
          >
            <ReportIcon fontSize="small" sx={{ mr: 1 }} />
            {t('socialFeed.reportPost')}
          </MenuItem>
        )}
      </Menu>

      <Dialog
        open={lightboxOpen}
        onClose={() => setLightboxOpen(false)}
        fullScreen={isMobile}
        maxWidth={isMobile ? false : 'lg'}
        fullWidth={!isMobile}
        PaperProps={{
          sx: { bgcolor: theme.palette.common.black, backgroundImage: 'none' },
        }}
      >
        {post.mediaUrl && isVideo && (
          <Box sx={{
            position: isMobile ? 'fixed' : 'relative',
            inset: isMobile ? 0 : 'auto',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            minHeight: isMobile ? '100dvh' : 'auto',
            bgcolor: theme.palette.common.black,
          }}>
            {isMobile && (
              <IconButton
                onClick={() => setLightboxOpen(false)}
                aria-label={t('common.close')}
                sx={{
                  position: 'absolute',
                  top: 8,
                  left: 8,
                  zIndex: 2,
                  color: theme.palette.common.white,
                  bgcolor: alpha(theme.palette.common.black, 0.6),
                }}
              >
                <CloseIcon />
              </IconButton>
            )}
            <WallPostVideoPlayer
              src={post.mediaUrl}
              poster={post.thumbnailUrl}
              mediaPath={post.mediaPath}
              posterPath={post.thumbnailPath}
              authorName={post.authorName}
              resolveStorageUrl={resolveStorageUrl}
              maxHeight={isMobile ? '100dvh' : '90vh'}
              autoActivate
            />
          </Box>
        )}
        {post.mediaUrl && !isVideo && (
          <Box
            component="img"
            src={activeImageUrl}
            alt={t('groupWall.imageAlt', { name: post.authorName })}
            sx={{
              width: '100%',
              maxHeight: '90dvh',
              objectFit: 'contain',
            }}
          />
        )}
      </Dialog>
    </>
  );
};

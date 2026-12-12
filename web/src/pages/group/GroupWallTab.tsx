import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Box,
  Stack,
  Button,
  Alert,
  Dialog,
  DialogTitle,
  DialogContent,
  Divider,
  Chip,
  CircularProgress,
  InputAdornment,
  TextField,
  Typography,
  useTheme,
  useMediaQuery,
  alpha,
} from '@mui/material';
import {
  Chat as WallIcon,
  PermMedia as MediaIcon,
  PushPin as PinIcon,
  Refresh as RefreshIcon,
  Search as SearchIcon,
} from '@mui/icons-material';
import { ShimmerLoading } from '../../components/common/GameCard';
import { EmptyState } from '../../components/common/EmptyState';
import { iconSizes } from '../../theme/iconSizes';
import { useGroupWall, useCreateWallPost, useDeleteWallPost, WallPost } from '../../hooks/useGroupWall';
import { buildWallPostShareMessage, buildWhatsAppShareUrl } from '../../utils/groupWhatsApp';
import { WallPostCard } from './WallPostCard';
import { WallPostComposer } from './WallPostComposer';

type WallFilter = 'ALL' | 'PINNED' | 'MEDIA';

interface GroupWallTabProps {
  groupId: string;
  groupName?: string;
  isMember: boolean;
  isAdmin: boolean;
}

export const GroupWallTab: React.FC<GroupWallTabProps> = ({
  groupId,
  groupName = 'Futeba dos Parças',
  isMember,
  isAdmin,
}) => {
  const { t, i18n } = useTranslation();
  const theme = useTheme();
  const isMobile = useMediaQuery(theme.breakpoints.down('sm'));
  const {
    posts,
    loading,
    error,
    hasMore,
    loadingMore,
    loadMore,
    retry,
    editPost,
    togglePin,
    currentUserId,
  } = useGroupWall(groupId);
  const {
    create,
    sending,
    uploadProgress,
    mediaPhase,
    restoredMediaDraft,
    discardRestoredMediaDraft,
  } = useCreateWallPost(groupId);
  const { remove, deleting } = useDeleteWallPost(groupId);
  const [editingPost, setEditingPost] = useState<WallPost | null>(null);
  const [showNewPosts, setShowNewPosts] = useState(false);
  const [wallFilter, setWallFilter] = useState<WallFilter>('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const timelineStartRef = useRef<HTMLDivElement | null>(null);
  const loadMoreSentinelRef = useRef<HTMLDivElement | null>(null);
  const latestVisibleRef = useRef(true);
  const supportsIntersectionObserver = typeof window !== 'undefined' && 'IntersectionObserver' in window;

  const canPost = isMember || isAdmin;
  const sortedPosts = useMemo(
    () => [...posts].sort((a, b) => (b.createdAt?.getTime() ?? 0) - (a.createdAt?.getTime() ?? 0)),
    [posts],
  );
  const pinnedPosts = useMemo(
    () => sortedPosts.filter((p) => p.pinned && !p.deletedAt),
    [sortedPosts],
  );
  const timelinePosts = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return sortedPosts.filter((post) => {
      if (wallFilter === 'PINNED' && !post.pinned) return false;
      if (wallFilter === 'MEDIA' && !post.mediaUrl) return false;
      if (!q) return true;
      const hay = `${post.authorName || ''} ${post.text || ''}`.toLowerCase();
      return hay.includes(q);
    });
  }, [sortedPosts, wallFilter, searchQuery]);

  const handleSharePostWhatsApp = (post: WallPost) => {
    const text = buildWallPostShareMessage({
      groupId,
      groupName,
      authorName: post.authorName,
      text: post.text || '',
    });
    window.open(buildWhatsAppShareUrl(text), '_blank', 'noopener,noreferrer');
  };

  const latestPostId = timelinePosts[0]?.id ?? null;
  const previousLatestPostRef = useRef<string | null>(null);

  useEffect(() => {
    const marker = timelineStartRef.current;
    if (!marker || !supportsIntersectionObserver) return undefined;
    const observer = new IntersectionObserver(
      ([entry]) => {
        latestVisibleRef.current = entry.isIntersecting;
        if (entry.isIntersecting) setShowNewPosts(false);
      },
      { rootMargin: '160px 0px 0px 0px' },
    );
    observer.observe(marker);
    return () => observer.disconnect();
  }, [supportsIntersectionObserver, timelinePosts.length]);

  useEffect(() => {
    if (previousLatestPostRef.current && latestPostId && previousLatestPostRef.current !== latestPostId) {
      if (!latestVisibleRef.current) {
        setShowNewPosts(true);
      }
    }
    previousLatestPostRef.current = latestPostId;
  }, [latestPostId]);

  useEffect(() => {
    const sentinel = loadMoreSentinelRef.current;
    if (!sentinel || !hasMore || loadingMore || deleting || !supportsIntersectionObserver) return undefined;
    let requested = false;
    const observer = new IntersectionObserver(
      ([entry]) => {
        if (!entry.isIntersecting || requested) return;
        requested = true;
        void loadMore();
      },
      { rootMargin: '600px 0px' },
    );
    observer.observe(sentinel);
    return () => observer.disconnect();
  }, [deleting, hasMore, loadMore, loadingMore, supportsIntersectionObserver, timelinePosts.length]);

  const formatDay = (date: Date | undefined) => {
    if (!date) return t('groupWall.timelineLatest');
    return new Intl.DateTimeFormat(i18n.resolvedLanguage || i18n.language || 'pt-BR', {
      weekday: 'long',
      day: '2-digit',
      month: 'long',
      year: 'numeric',
    }).format(date);
  };

  const dayKey = (date: Date | undefined) => date ? date.toLocaleDateString('en-CA') : 'unknown';

  const scrollToLatest = () => {
    setShowNewPosts(false);
    const start = timelineStartRef.current;
    if (start && typeof start.scrollIntoView === 'function') {
      start.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  };

  const handleCreate = async (text: string, mediaFile?: File) => {
    await create(text, { mediaFile });
  };

  const handleEdit = async (text: string) => {
    if (!editingPost) return;
    await editPost(editingPost.id, text);
    setEditingPost(null);
  };

  return (
    <Box sx={{ p: { xs: 1, sm: 2 } }}>
      <Stack spacing={2}>
        {canPost && (
          <Box>
            <WallPostComposer
              sending={sending}
              uploadProgress={uploadProgress}
              mediaPhase={mediaPhase}
              restoredDraft={restoredMediaDraft}
              onDiscardRestoredDraft={discardRestoredMediaDraft}
              onSubmit={handleCreate}
              showQuickTemplates
            />
          </Box>
        )}

        {!loading && !error && posts.length > 0 && (
          <Stack
            direction={{ xs: 'column', sm: 'row' }}
            spacing={1}
            alignItems={{ xs: 'stretch', sm: 'center' }}
            justifyContent="space-between"
          >
            <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap aria-label={t('groupWall.filtersAria')}>
              <Chip
                size="small"
                clickable
                color={wallFilter === 'ALL' ? 'primary' : 'default'}
                variant={wallFilter === 'ALL' ? 'filled' : 'outlined'}
                label={t('groupWall.filterAll', { count: sortedPosts.length })}
                onClick={() => setWallFilter('ALL')}
              />
              <Chip
                size="small"
                clickable
                icon={<PinIcon fontSize="small" />}
                color={wallFilter === 'PINNED' ? 'primary' : 'default'}
                variant={wallFilter === 'PINNED' ? 'filled' : 'outlined'}
                label={t('groupWall.filterPinned', { count: pinnedPosts.length })}
                onClick={() => setWallFilter('PINNED')}
              />
              <Chip
                size="small"
                clickable
                icon={<MediaIcon fontSize="small" />}
                color={wallFilter === 'MEDIA' ? 'primary' : 'default'}
                variant={wallFilter === 'MEDIA' ? 'filled' : 'outlined'}
                label={t('groupWall.filterMedia')}
                onClick={() => setWallFilter('MEDIA')}
              />
            </Stack>
            <TextField
              size="small"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder={t('groupWall.searchPlaceholder')}
              aria-label={t('groupWall.searchAria')}
              sx={{ minWidth: { xs: '100%', sm: 220 } }}
              InputProps={{
                startAdornment: (
                  <InputAdornment position="start">
                    <SearchIcon fontSize="small" color="action" />
                  </InputAdornment>
                ),
              }}
            />
          </Stack>
        )}

        {!loading && !error && wallFilter === 'ALL' && !searchQuery.trim() && pinnedPosts.length > 0 && (
          <Box
            sx={{
              p: 1.25,
              borderRadius: 2,
              border: `1px solid ${alpha(theme.palette.primary.main, 0.3)}`,
              bgcolor: alpha(theme.palette.primary.main, 0.04),
            }}
          >
            <Stack
              direction="row"
              spacing={1}
              alignItems="center"
              justifyContent="space-between"
              sx={{ mb: 0.75 }}
            >
              <Stack direction="row" spacing={0.75} alignItems="center">
                <PinIcon fontSize="small" color="primary" />
                <Typography variant="subtitle2" fontWeight={700} color="primary">
                  {t('groupWall.pinnedHighlightTitle', { count: pinnedPosts.length })}
                </Typography>
              </Stack>
              <Button size="small" onClick={() => setWallFilter('PINNED')}>
                {t('groupWall.filterPinned', { count: pinnedPosts.length })}
              </Button>
            </Stack>
            <Stack spacing={0.5}>
              {pinnedPosts.slice(0, 2).map((pinned) => (
                <Typography
                  key={`pinned-summary-${pinned.id}`}
                  variant="body2"
                  color="text.secondary"
                  noWrap
                >
                  <Box component="strong" sx={{ color: 'text.primary' }}>
                    {pinned.authorName}:
                  </Box>{' '}
                  {pinned.text}
                </Typography>
              ))}
            </Stack>
          </Box>
        )}

        {loading && <ShimmerLoading count={3} type="card" />}

        {!loading && error && (
          <Alert severity="error" action={
            <Button onClick={retry} startIcon={<RefreshIcon />}>
              {t('common.retry')}
            </Button>
          }>
            {error}
          </Alert>
        )}

        {!loading && !error && posts.length === 0 && (
          <EmptyState
            icon={<WallIcon sx={{ fontSize: iconSizes.xxl, color: 'text.disabled' }} />}
            title={t('groupWall.emptyTitle')}
            description={t('groupWall.emptyDesc')}
          />
        )}

        {!loading && !error && posts.length > 0 && timelinePosts.length === 0 && (
          <EmptyState
            icon={<SearchIcon sx={{ fontSize: iconSizes.xl, color: 'text.disabled' }} />}
            title={t('groupWall.noFilterResultsTitle')}
            description={t('groupWall.noFilterResultsDesc')}
          />
        )}

        {timelinePosts.length > 0 && (
          <Box id={`group-wall-timeline-${groupId}`} ref={timelineStartRef}>
            <Stack direction="row" alignItems="center" spacing={1} sx={{ px: 0.5, mb: 1 }}>
              <Typography variant="overline" color="text.secondary">
                {t('groupWall.timelineTitle')}
              </Typography>
              <Divider sx={{ flex: 1 }} />
              <Chip size="small" label={t('groupWall.timelineLatest')} variant="outlined" />
            </Stack>

            {showNewPosts && (
              <Box sx={{ display: 'flex', justifyContent: 'center', mb: 1.5 }}>
                <Button size="small" variant="contained" onClick={scrollToLatest}>
                  {t('groupWall.timelineNewPosts')}
                </Button>
              </Box>
            )}

            <Stack spacing={1.5}>
              {timelinePosts.map((post, index) => {
                const previousPost = timelinePosts[index - 1];
                const showDayDivider = index === 0 || dayKey(previousPost?.createdAt) !== dayKey(post.createdAt);
                return (
                  <React.Fragment key={post.id}>
                    {showDayDivider && (
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, pt: index === 0 ? 0 : 1 }}>
                        <Divider sx={{ flex: 1 }} />
                        <Typography variant="caption" color="text.secondary" sx={{ textTransform: 'capitalize' }}>
                          {formatDay(post.createdAt)}
                        </Typography>
                        <Divider sx={{ flex: 1 }} />
                      </Box>
                    )}
                    <WallPostCard
                      post={post}
                      isOwn={post.authorId === currentUserId}
                      canManage={isAdmin || post.authorId === currentUserId}
                      onEdit={post.authorId === currentUserId ? setEditingPost : undefined}
                      onDelete={post.authorId === currentUserId || isAdmin ? remove : undefined}
                      onTogglePin={isAdmin ? togglePin : undefined}
                      onShareWhatsApp={handleSharePostWhatsApp}
                    />
                  </React.Fragment>
                );
              })}
            </Stack>
          </Box>
        )}

        {hasMore && (
          <Box
            ref={loadMoreSentinelRef}
            role={loadingMore ? 'status' : undefined}
            aria-label={loadingMore ? t('groupWall.timelineLoadingOlder') : undefined}
            sx={{
              minHeight: 64,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              mt: 1,
            }}
          >
            {loadingMore && <CircularProgress size={24} />}
            {!supportsIntersectionObserver && (
              <Button
                onClick={loadMore}
                disabled={loadingMore || deleting}
                variant="outlined"
                size="small"
              >
                {loadingMore ? t('common.loading') : t('groupWall.timelineOlder')}
              </Button>
            )}
          </Box>
        )}
      </Stack>

      <Dialog
        open={editingPost !== null}
        onClose={() => setEditingPost(null)}
        fullScreen={isMobile}
        fullWidth
        maxWidth="sm"
      >
        <DialogTitle>{t('groupWall.editPost')}</DialogTitle>
        <DialogContent>
          {editingPost && (
            <WallPostComposer
              initialText={editingPost.text}
              sending={sending}
              onSubmit={handleEdit}
              onCancel={() => setEditingPost(null)}
            />
          )}
        </DialogContent>
      </Dialog>
    </Box>
  );
};

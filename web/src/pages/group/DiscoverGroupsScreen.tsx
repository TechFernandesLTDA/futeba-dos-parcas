import { PageContainer } from '../../components/common/PageContainer';
import { ScreenHeader } from '../../components/common/ScreenHeader';
import React, { useMemo, useState } from 'react';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import {
  Alert,
  Avatar,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  IconButton,
  InputAdornment,
  LinearProgress,
  Skeleton,
  Stack,
  Tab,
  Tabs,
  TextField,
  Typography,
} from '@mui/material';
import Grid from '@mui/material/Unstable_Grid2';
import {
  Search as SearchIcon,
  Group as GroupIcon,
  Public as PublicIcon,
  Refresh as RefreshIcon,
  LocationOn as LocationIcon,
  CalendarToday as CalendarIcon,
  SportsSoccer as SoccerIcon,
  EmojiPeople as AgeIcon,
  Wc as GenderIcon,
} from '@mui/icons-material';
import { useOfficialGroups, useJoinOfficialGroup, useIsInOfficialGroup } from '../../hooks/useOfficialGroups';
import { ErrorState } from '../../components/common/ErrorState';
import { EmptyState } from '../../components/common/EmptyState';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { OfficialGroup, OfficialGroupCategory } from '../../types/group';
import { useTranslation } from 'react-i18next';
import {
  rankOfficialGroupsForMatchmaking,
  type GroupMatchSuggestion,
  type GroupMatchmakingLabels,
} from '../../utils/groupMatchmaking';

const CATEGORY_ICONS: Record<OfficialGroupCategory, React.ReactElement> = {
  REGIAO: <LocationIcon />,
  DIA_SEMANA: <CalendarIcon />,
  TIPO_CAMPO: <SoccerIcon />,
  FAIXA_ETARIA: <AgeIcon />,
  GENERO: <GenderIcon />,
};

export const DiscoverGroupsScreen: React.FC = () => {
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.discoverGroups'));
  const goBack = useNavigateBack('/?tab=2');
  const {
    data: officialGroups = [],
    isLoading: officialLoading,
    error: officialError,
    refetch: refetchOfficial,
  } = useOfficialGroups();
  const joinOfficial = useJoinOfficialGroup();

  const [searchQuery, setSearchQuery] = useState('');
  const [regionQuery, setRegionQuery] = useState('');
  const [scheduleQuery, setScheduleQuery] = useState('');
  const [tab, setTab] = useState(0);
  const [joiningId, setJoiningId] = useState<string | null>(null);

  const filtered = useMemo(() => {
    if (!searchQuery.trim()) return officialGroups;
    const q = searchQuery.toLowerCase().trim();
    return officialGroups.filter(
      (g: OfficialGroup) =>
        g.name.toLowerCase().includes(q) ||
        g.description?.toLowerCase().includes(q),
    );
  }, [officialGroups, searchQuery]);

  const suggestions = useMemo(
    () => {
      const labels: GroupMatchmakingLabels = {
        officialSuggestion: t('groups.matchmaking.officialSuggestion'),
        regionMatch: t('groups.matchmaking.regionMatch'),
        scheduleMatch: t('groups.matchmaking.scheduleMatch'),
        regionCategory: t('groups.matchmaking.regionCategory'),
        scheduleCategory: t('groups.matchmaking.scheduleCategory'),
        activeCommunity: t('groups.matchmaking.activeCommunity'),
      };

      return rankOfficialGroupsForMatchmaking(
        filtered,
        { region: regionQuery, schedule: scheduleQuery },
        labels
      );
    },
    [filtered, regionQuery, scheduleQuery, t]
  );

  const filteredByTab = useMemo(() => {
    if (tab === 0) return suggestions;
    const catKeys: OfficialGroupCategory[] = ['REGIAO', 'DIA_SEMANA', 'TIPO_CAMPO', 'FAIXA_ETARIA', 'GENERO'];
    const selectedCategory = catKeys[tab - 1];
    return suggestions.filter((suggestion) => suggestion.group.category === selectedCategory);
  }, [suggestions, tab]);

  const handleJoin = async (group: OfficialGroup) => {
    setJoiningId(group.id);
    try {
      await joinOfficial.mutateAsync(group);
    } finally {
      setJoiningId(null);
    }
  };

  return (
    <Box sx={{ pb: 4 }}>
      <ScreenHeader
        title={t('groups.discoverGroupsBtn')}
        maxWidth="list"
        onBack={goBack}
        backAriaLabel={t('a11y.back')}
        actions={
          <IconButton onClick={() => refetchOfficial()} aria-label={t('a11y.refresh')}>
            <RefreshIcon />
          </IconButton>
        }
      />

      <PageContainer maxWidth="list">
        <Alert severity="info" icon={<PublicIcon />} sx={{ mb: 2, borderRadius: 3 }}>
          {t('groups.matchmaking.hero')}
        </Alert>

        <Card role="search" sx={{ display: 'block', mb: 2, borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 1.75, sm: 2.25 } }}>
            <Stack spacing={1.5}>
              <TextField
                fullWidth
                size="small"
                placeholder={t('placeholder.searchNameOrDescription')}
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                inputProps={{ maxLength: 200, type: 'search' }}
                InputProps={{
                  startAdornment: (
                    <InputAdornment position="start">
                      <SearchIcon color="action" />
                    </InputAdornment>
                  ),
                }}
              />
              <Box>
                <Typography variant="subtitle2" fontWeight={700}>
                  {t('groups.matchmaking.title')}
                </Typography>
                <Typography variant="caption" color="text.secondary">
                  {t('groups.matchmaking.subtitle')}
                </Typography>
              </Box>
              <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
                <TextField
                  fullWidth
                  size="small"
                  label={t('groups.matchmaking.regionLabel')}
                  placeholder={t('groups.matchmaking.regionPlaceholder')}
                  value={regionQuery}
                  onChange={(e) => setRegionQuery(e.target.value)}
                  inputProps={{ maxLength: 120 }}
                />
                <TextField
                  fullWidth
                  size="small"
                  label={t('groups.matchmaking.scheduleLabel')}
                  placeholder={t('groups.matchmaking.schedulePlaceholder')}
                  value={scheduleQuery}
                  onChange={(e) => setScheduleQuery(e.target.value)}
                  inputProps={{ maxLength: 120 }}
                />
              </Stack>
            </Stack>
          </CardContent>
        </Card>

        <Tabs
          value={tab}
          onChange={(_, v) => setTab(v)}
          variant="scrollable"
          scrollButtons="auto"
          sx={{ mb: 2.5 }}
        >
          <Tab label={t('groups.matchmaking.allCategories')} sx={{ fontWeight: 700 }} />
          {(['REGIAO', 'DIA_SEMANA', 'TIPO_CAMPO', 'FAIXA_ETARIA', 'GENERO'] as OfficialGroupCategory[]).map((cat) => (
            <Tab key={cat} label={t(`groups.matchmaking.categories.${cat}`)} sx={{ fontWeight: 700 }} />
          ))}
        </Tabs>

        {officialLoading && (
          <Grid container spacing={2} aria-busy="true">
            {Array.from({ length: 6 }).map((_, i) => (
              <Grid key={i} xs={12} md={6}>
                <Card sx={{ borderRadius: 3.5 }}>
                  <CardContent>
                    <Stack direction="row" spacing={2} alignItems="center">
                      <Skeleton variant="circular" width={56} height={56} />
                      <Box flex={1} minWidth={0}>
                        <Skeleton variant="text" width="60%" height={28} />
                        <Skeleton variant="text" width="90%" />
                        <Stack direction="row" spacing={1} mt={1}>
                          <Skeleton variant="rounded" width={80} height={24} />
                          <Skeleton variant="rounded" width={100} height={24} />
                        </Stack>
                      </Box>
                    </Stack>
                  </CardContent>
                </Card>
              </Grid>
            ))}
          </Grid>
        )}

        {!officialLoading && officialError && (
          <ErrorState
            message={t('groups.matchmaking.errorLoading')}
            onRetry={() => refetchOfficial()}
          />
        )}

        {!officialLoading && !officialError && filteredByTab.length === 0 && (
          <EmptyState
            arte="lupa"
            icon={<GroupIcon />}
            title={searchQuery
              ? t('groups.matchmaking.emptySearch')
              : t('groups.matchmaking.emptyOfficial')}
          />
        )}

        {!officialLoading && !officialError && filteredByTab.length > 0 && (
          <Grid container spacing={2}>
            {filteredByTab.map((suggestion) => (
              <Grid key={suggestion.group.id} xs={12} md={6}>
                <OfficialGroupCard
                  suggestion={suggestion}
                  onJoin={handleJoin}
                  joiningId={joiningId}
                />
              </Grid>
            ))}
          </Grid>
        )}
      </PageContainer>
    </Box>
  );
};

function OfficialGroupCard({
  suggestion,
  onJoin,
  joiningId,
}: {
  suggestion: GroupMatchSuggestion;
  onJoin: (g: OfficialGroup) => void;
  joiningId: string | null;
}) {
  const group = suggestion.group;
  const { data: isMember, isLoading: memberLoading } = useIsInOfficialGroup(group.id);
  const { t } = useTranslation();
  const isJoining = joiningId === group.id;
  const loading = memberLoading || isJoining;

  return (
    <Card sx={{ height: '100%', borderRadius: 3.5 }}>
      <CardContent sx={{ p: 2.25, height: '100%', display: 'flex', flexDirection: 'column' }}>
        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} alignItems={{ xs: 'stretch', sm: 'flex-start' }} sx={{ flex: 1 }}>
          <Stack direction="row" spacing={1.75} alignItems="flex-start" sx={{ flex: 1, minWidth: 0 }}>
            <Avatar sx={{ bgcolor: 'primary.main', width: 52, height: 52, flexShrink: 0 }}>
              {CATEGORY_ICONS[group.category] ?? <GroupIcon />}
            </Avatar>
            <Box flex={1} minWidth={0}>
              <Typography variant="h6" fontWeight={800} sx={{ lineHeight: 1.25, overflowWrap: 'anywhere' }}>
                {group.name}
              </Typography>
              {group.description && (
                <Typography
                  variant="body2"
                  color="text.secondary"
                  sx={{
                    mt: 0.5,
                    display: '-webkit-box',
                    WebkitLineClamp: 2,
                    WebkitBoxOrient: 'vertical',
                    overflow: 'hidden',
                  }}
                >
                  {group.description}
                </Typography>
              )}
              <Stack direction="row" spacing={0.75} mt={1.25} alignItems="center" flexWrap="wrap" useFlexGap>
                <Chip
                  label={t('groups.matchmaking.score', { score: suggestion.score })}
                  size="small"
                  color={suggestion.score >= 75 ? 'success' : 'default'}
                  sx={{ fontWeight: 700 }}
                />
                <Chip
                  label={t(`groups.matchmaking.categories.${group.category}`)}
                  size="small"
                  color="primary"
                  variant="outlined"
                  sx={{ fontWeight: 600 }}
                />
                <Chip
                  label={t('groups.membersCount', { count: group.memberCount ?? 0 })}
                  size="small"
                  variant="outlined"
                />
              </Stack>
              <LinearProgress
                variant="determinate"
                value={suggestion.score}
                color={suggestion.score >= 75 ? 'success' : 'primary'}
                sx={{ mt: 1.25, maxWidth: 280, height: 6, borderRadius: 999 }}
              />
              {suggestion.reasons.length > 0 && (
                <Stack direction="row" spacing={0.75} mt={1} flexWrap="wrap" useFlexGap>
                  {suggestion.reasons.map((reason) => (
                    <Chip key={reason} label={reason} size="small" variant="outlined" />
                  ))}
                </Stack>
              )}
            </Box>
          </Stack>
          <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: { xs: 'stretch', sm: 'flex-end' }, flexShrink: 0 }}>
            {isMember ? (
              <Chip label={t('groups.matchmaking.member')} color="success" size="small" sx={{ fontWeight: 700 }} />
            ) : (
              <Button
                variant="contained"
                size="small"
                disabled={loading}
                onClick={() => onJoin(group)}
                sx={{ width: { xs: '100%', sm: 'auto' }, minWidth: 112, minHeight: 40, borderRadius: 999, px: 2, fontWeight: 700 }}
              >
                {loading ? <CircularProgress size={18} color="inherit" /> : t('groups.matchmaking.joinGuided')}
              </Button>
            )}
          </Box>
        </Stack>
      </CardContent>
    </Card>
  );
}

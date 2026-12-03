import React, { useMemo } from "react";
import { useNavigate } from "react-router-dom";
import { useNavigateBack } from "../../hooks/useNavigateBack";
import {
  Avatar,
  Box,
  Card,
  CardActionArea,
  CardContent,
  Chip,
  Skeleton,
  Stack,
  Typography,
  useTheme,
  alpha,
} from "@mui/material";
import {
  EmojiEvents as TrophyIcon,
  SportsSoccer as SoccerIcon,
  DirectionsRun as AssistIcon,
  Star as StarIcon,
} from "@mui/icons-material";
import { useWeeklyRanking } from "../../hooks/useWeeklyRanking";
import { useGamificationColors } from "../../hooks/useGamificationColors";
import { PageContainer } from "../../components/common/PageContainer";
import { ScreenHeader } from "../../components/common/ScreenHeader";
import { EmptyState } from "../../components/common/EmptyState";
import { ErrorState } from "../../components/common/ErrorState";
import { useDocumentTitle } from "../../hooks/useDocumentTitle";
import { useTranslation } from "react-i18next";

export const WeeklyRankingScreen: React.FC = () => {
  const { t } = useTranslation();
  useDocumentTitle(t("ranking.weekly.title"));
  const navigate = useNavigate();
  const goBack = useNavigateBack();
  const theme = useTheme();
  const gColors = useGamificationColors();
  const { data, isLoading, error, refetch } = useWeeklyRanking();

  const MEDAL_COLORS = useMemo(
    () => [gColors.gold, gColors.silver, gColors.bronze],
    [gColors.gold, gColors.silver, gColors.bronze],
  );

  return (
    <PageContainer maxWidth="list">
      {/* #4051: migrado para ScreenHeader — o header manual não-sticky empilhava
          com a MobileTopBar global no mobile (2 botões "Voltar", 2 títulos). */}
      <ScreenHeader
        title={t("ranking.weekly.title")}
        onBack={goBack}
        backAriaLabel={t('a11y.back')}
        actions={
          data ? (
            <Chip
              label={t("home.round", { week: data.weekKey })}
              size="small"
              color="primary"
              variant="outlined"
            />
          ) : undefined
        }
      />

      {isLoading && (
        <Stack spacing={1}>
          {Array.from({ length: 10 }).map((_, i) => (
            <Skeleton key={i} variant="rounded" height={64} />
          ))}
        </Stack>
      )}

      {!isLoading && error && !data && (
        <ErrorState
          message={error instanceof Error ? error.message : t("common.error")}
          onRetry={() => refetch()}
        />
      )}

      {!isLoading && !error && (!data || !data.rankings || data.rankings.length === 0) && (
        <EmptyState
          arte="podio"
          icon={<TrophyIcon />}
          title={t("ranking.weekly.empty")}
          description={t("ranking.weekly.emptyDesc")}
        />
      )}

      {!isLoading && data && data.rankings.length > 0 && (
        <Stack spacing={1}>
          {data.rankings.map((player, index) => (
            <Card
              key={player.userId}
              sx={{
                bgcolor:
                  index === 0
                    ? alpha(theme.palette.warning.main, 0.08)
                    : "background.paper",
                borderLeft: index < 3 ? `3px solid ${theme.palette.warning.main}` : "none",
              }}
            >
              <CardActionArea
                onClick={() => navigate(`/profile/${player.userId}`)}
                aria-label={t('ranking.weekly.viewProfile', { name: player.userName })}
                sx={{
                  '&.Mui-focusVisible': {
                    outline: `2px solid ${theme.palette.primary.main}`,
                    outlineOffset: 2,
                  },
                }}
              >
              <CardContent sx={{ py: 1.5 }}>
                <Stack
                  direction="row"
                  spacing={2}
                  alignItems="center"
                >
                  <Box sx={{ width: 36, display: "flex", justifyContent: "center" }}>
                    {index < 3 ? (
                      <Box
                        aria-hidden="true"
                        data-ranking-medal={index + 1}
                        sx={{
                          width: 32,
                          height: 32,
                          borderRadius: '50%',
                          display: 'inline-flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          bgcolor: MEDAL_COLORS[index],
                          color: theme.palette.getContrastText(MEDAL_COLORS[index]),
                          boxShadow: `0 0 0 1px ${alpha(theme.palette.getContrastText(MEDAL_COLORS[index]), 0.24)} inset`,
                        }}
                      >
                        <TrophyIcon sx={{ fontSize: 20 }} />
                      </Box>
                    ) : (
                      <Typography variant="h6" fontWeight="bold">
                        {index + 1}
                      </Typography>
                    )}
                  </Box>

                  <Avatar
                    src={player.userPhoto}
                    alt={player.userName}
                    sx={{ width: 40, height: 40 }}
                  >
                    {player.userName?.charAt(0) || "?"}
                  </Avatar>

                  <Box flex={1} minWidth={0}>
                    <Typography variant="subtitle1" fontWeight="bold" noWrap>
                      {player.userName}
                    </Typography>
                    <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                      {player.goals > 0 && (
                        <Stack direction="row" spacing={0.25} alignItems="center">
                          <SoccerIcon sx={{ fontSize: 14, color: "text.secondary" }} />
                          <Typography variant="caption" color="text.secondary">
                            {player.goals}
                          </Typography>
                        </Stack>
                      )}
                      {player.assists > 0 && (
                        <Stack direction="row" spacing={0.25} alignItems="center">
                          <AssistIcon sx={{ fontSize: 14, color: "text.secondary" }} />
                          <Typography variant="caption" color="text.secondary">
                            {player.assists}
                          </Typography>
                        </Stack>
                      )}
                      {player.mvp > 0 && (
                        <Stack direction="row" spacing={0.25} alignItems="center">
                          <StarIcon sx={{ fontSize: 14, color: "text.secondary" }} />
                          <Typography variant="caption" color="text.secondary">
                            {player.mvp}
                          </Typography>
                        </Stack>
                      )}
                      {player.wins > 0 && (
                        <Stack direction="row" spacing={0.25} alignItems="center">
                          <TrophyIcon sx={{ fontSize: 14, color: "text.secondary" }} />
                          <Typography variant="caption" color="text.secondary">
                            {player.wins}V
                          </Typography>
                        </Stack>
                      )}
                      {player.bolaMurcha > 0 && (
                        <Typography variant="caption" color="error">
                          💨{player.bolaMurcha}
                        </Typography>
                      )}
                    </Stack>
                  </Box>

                  <Typography variant="h6" fontWeight="bold" color="primary">
                    {player.points}
                  </Typography>
                </Stack>
              </CardContent>
              </CardActionArea>
            </Card>
          ))}
        </Stack>
      )}
    </PageContainer>
  );
};

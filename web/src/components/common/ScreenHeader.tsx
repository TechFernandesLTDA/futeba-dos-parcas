import React, { ReactNode } from 'react';
import {
  Box,
  Container,
  IconButton,
  Typography,
  alpha,
  type SxProps,
  type Theme,
} from '@mui/material';
import { ArrowBack as BackIcon } from '@mui/icons-material';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';
import { pageSpacing } from '../../theme/pageTokens';
import { getNavigationGlassStyles } from '../../theme/navigationGlass';
import type { PageWidth } from './PageContainer';

export interface ScreenHeaderProps {
  title: string;
  subtitle?: string;
  onBack?: () => void;
  backAriaLabel?: string;
  actions?: ReactNode;
  component?: React.ElementType;
  sticky?: boolean;
  /** Alinha o conteúdo interno ao mesmo envelope do PageContainer da tela. */
  maxWidth?: PageWidth;
  sx?: SxProps<Theme>;
  headerSx?: SxProps<Theme>;
}

/**
 * Cabeçalho padronizado padrão 2027 (Liquid Glass + alinhamento ao PageContainer).
 */
export const ScreenHeader = React.memo(function ScreenHeader({
  title,
  subtitle,
  onBack,
  backAriaLabel = 'Voltar',
  actions,
  component = 'h1',
  sticky = true,
  maxWidth,
  sx,
  headerSx,
}: ScreenHeaderProps) {
  useHideMobileTopBar();

  const resolvedMaxWidth = maxWidth ? pageSpacing.containerMaxWidth[maxWidth] : undefined;
  const isWideTier = maxWidth === 'list' || maxWidth === 'detail' || maxWidth === 'dashboard';

  const row = (
    <Box
      sx={{
        display: 'flex',
        alignItems: 'center',
        minHeight: pageSpacing.headerHeight,
        py: subtitle ? 1 : 0.75,
        px: maxWidth ? 0 : { xs: 1.5, sm: 2, md: 2.5, lg: 3 },
        gap: 1.25,
        minWidth: 0,
        ...headerSx,
      }}
    >
      {onBack && (
        <IconButton
          onClick={onBack}
          aria-label={backAriaLabel}
          edge="start"
          sx={(theme) => ({
            bgcolor: alpha(theme.palette.text.primary, theme.palette.mode === 'dark' ? 0.08 : 0.05),
            '&:hover': {
              bgcolor: alpha(theme.palette.primary.main, 0.12),
              color: 'primary.main',
            },
          })}
        >
          <BackIcon fontSize="small" />
        </IconButton>
      )}
      <Box sx={{ flex: 1, minWidth: 0 }}>
        <Typography
          variant="h6"
          component={component}
          noWrap
          sx={{
            fontWeight: 700,
            fontSize: { xs: '1.125rem', md: '1.25rem' },
            letterSpacing: '-0.015em',
            lineHeight: 1.25,
          }}
        >
          {title}
        </Typography>
        {subtitle && (
          <Typography variant="caption" color="text.secondary" noWrap sx={{ display: 'block', mt: 0.125 }}>
            {subtitle}
          </Typography>
        )}
      </Box>
      {actions && (
        <Box sx={{ flexShrink: 0, display: 'flex', alignItems: 'center', gap: 1 }}>
          {actions}
        </Box>
      )}
    </Box>
  );

  const inner = maxWidth ? (
    <Box sx={{ px: pageSpacing.pagePadding, width: '100%' }}>
      <Container
        maxWidth={resolvedMaxWidth}
        disableGutters
        sx={{
          ...(isWideTier && {
            maxWidth: {
              lg: 'min(100%, 1320px)',
              xl: 'min(100%, 1500px)',
            },
          }),
        }}
      >
        {row}
      </Container>
    </Box>
  ) : row;

  if (!sticky) {
    return inner;
  }

  return (
    <Box
      sx={[
        (theme: Theme) => ({
          position: 'sticky',
          top: 0,
          ...getNavigationGlassStyles(theme, 'desktop'),
          zIndex: 10,
          borderBottom: 1,
          borderColor: alpha(theme.palette.divider, 0.8),
          minHeight: pageSpacing.headerHeight,
        }),
        ...(Array.isArray(sx) ? sx : sx ? [sx] : []),
      ]}
    >
      {inner}
    </Box>
  );
});

export default ScreenHeader;

import {
  AppBar,
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  IconButton,
  Toolbar,
  Typography,
  useMediaQuery,
} from '@mui/material';
import {
  ArrowBack as ArrowBackIcon,
  Close as CloseIcon,
} from '@mui/icons-material';
import { useTheme, alpha } from '@mui/material/styles';
import { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useDirtyGuard } from '../../hooks/useDirtyGuard';
import { useKeyboardInset } from '../../hooks/useKeyboardInset';
import { useHideMobileTopBar } from '../../hooks/useMobileTopBarVisibility';
import { useNavigateBack } from '../../hooks/useNavigateBack';
import { pageSpacing } from '../../theme/pageTokens';
import { getNavigationGlassStyles } from '../../theme/navigationGlass';

interface FormScaffoldProps {
  /** Título mostrado no header */
  title: string;
  /** Destino fallback quando usuário fecha o formulário sem histórico (deep-link). Com histórico, usa navigate(-1). */
  closeDestination: string;
  /** Variante visual do botão de fechar */
  closeVariant?: 'X' | 'back';
  /** Marcador de mudanças não salvas (ativa dirty guard) */
  isDirty?: boolean;
  /** Conteúdo do formulário */
  children: ReactNode;
  /** Botões do footer (geralmente Cancel + Save) */
  footer?: ReactNode;
  /** Loading state pra desabilitar interações */
  loading?: boolean;
  /** Largura máxima do container de conteúdo (default: pageSpacing.contentMaxWidth) */
  contentMaxWidth?: number | string | Record<string, number | string>;
  /** Callback ref exposta para botões "Cancelar" passarem pelo mesmo dirty guard */
  requestCloseRef?: React.MutableRefObject<(() => void) | null>;
}

/**
 * Scaffold padronizado para telas de formulário.
 *
 * Resolve:
 * - Botão X/back: navigate(-1) volta pra origem (com fallback p/ closeDestination
 *   quando não há histórico, evitando blank-screen em deep-links)
 * - Dirty guard via Dialog MUI (não window.confirm)
 * - Header consistente com title + close button
 * - Footer fixo com ações (cancel/save)
 */
export function FormScaffold({
  title,
  closeDestination,
  closeVariant = 'X',
  isDirty = false,
  children,
  footer,
  loading = false,
  contentMaxWidth = pageSpacing.contentMaxWidth,
  requestCloseRef,
}: FormScaffoldProps) {
  const theme = useTheme();
  const { t } = useTranslation();
  const isDesktop = useMediaQuery(theme.breakpoints.up('md'));
  useHideMobileTopBar(!isDesktop);
  const { isBlocked, attemptClose, proceed, cancel } = useDirtyGuard(isDirty);
  const kbdInset = useKeyboardInset();
  // Fechar volta pra origem (navigate(-1)). Sem histórico cai em closeDestination.
  // Antes: navigate(closeDestination) hardcoded, levava a /games ou /group/X
  // mesmo quando user veio de outra tela — surfava como "página de erro" se
  // o destino fixo não tinha permissão (ex.: grupo deletado/removido).
  const goBack = useNavigateBack(closeDestination);

  const handleClose = () => {
    attemptClose(goBack);
  };

  if (requestCloseRef) {
    requestCloseRef.current = handleClose;
  }

  const CloseIconComponent = closeVariant === 'X' ? CloseIcon : ArrowBackIcon;

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', height: { xs: '100dvh', md: '100%' }, minHeight: 0 }}>
      <AppBar
        position="sticky"
        color="default"
        elevation={0}
        sx={(t) => ({
          borderBottom: 1,
          borderColor: alpha(t.palette.divider, 0.8),
          ...getNavigationGlassStyles(t, 'desktop'),
          color: 'text.primary',
        })}
      >
        <Toolbar sx={{ gap: 1 }}>
          <IconButton
            edge="start"
            onClick={handleClose}
            disabled={loading}
            aria-label={closeVariant === 'X' ? t('common.close') : t('common.back')}
            sx={(t) => ({
              bgcolor: alpha(t.palette.text.primary, t.palette.mode === 'dark' ? 0.08 : 0.05),
              '&:hover': {
                bgcolor: alpha(t.palette.primary.main, 0.12),
                color: 'primary.main',
              },
            })}
          >
            <CloseIconComponent aria-hidden="true" fontSize="small" />
          </IconButton>
          <Typography
            variant="h6"
            component="h1"
            id="form-scaffold-title"
            sx={{ flex: 1, fontWeight: 700, letterSpacing: '-0.015em', fontSize: { xs: '1.1rem', md: '1.2rem' } }}
            noWrap
          >
            {title}
          </Typography>
        </Toolbar>
      </AppBar>

      <Box
        sx={{
          flex: 1,
          overflowY: 'auto',
          maxWidth: contentMaxWidth,
          width: '100%',
          mx: 'auto',
          px: { xs: 2, md: 3 },
          pt: { xs: 2, md: 2.5 },
          pb: footer
            ? { xs: 'calc(112px + env(safe-area-inset-bottom, 0px))', md: 3 }
            : { xs: 'calc(96px + env(safe-area-inset-bottom, 0px))', md: 3 },
        }}
      >
        {children}
      </Box>

      {footer && (
        <Box
          sx={(t) => ({
            position: 'sticky',
            bottom: {
              xs: `calc(${pageSpacing.bottomBarHeight}px + env(safe-area-inset-bottom, 0px))`,
              md: 0,
            },
            borderTop: 1,
            borderColor: alpha(t.palette.divider, 0.8),
            ...getNavigationGlassStyles(t, 'desktop'),
            px: { xs: 2, md: 3 },
            py: 1.5,
            display: 'flex',
            justifyContent: { xs: 'stretch', md: 'flex-end' },
            gap: 1.25,
            // Safe-area + keyboard inset dinâmico (visualViewport API, iOS Safari)
            pb: { xs: `calc(${kbdInset}px + 12px)`, md: 1.5 },
          })}
        >
          {footer}
        </Box>
      )}

      <Dialog
        open={isBlocked}
        onClose={cancel}
        aria-labelledby="dirty-guard-title"
        aria-describedby="dirty-guard-description"
        fullWidth={!isDesktop}
        maxWidth="xs"
      >
        <DialogTitle id="dirty-guard-title">{t('adaptiveFormSheet.discardTitle')}</DialogTitle>
        <DialogContent>
          <DialogContentText id="dirty-guard-description">
            {t('adaptiveFormSheet.discardMessage')}
          </DialogContentText>
        </DialogContent>
        <DialogActions>
          <Button onClick={cancel} autoFocus>
            {t('adaptiveFormSheet.keepEditing')}
          </Button>
          <Button onClick={proceed} color="error">
            {t('adaptiveFormSheet.discard')}
          </Button>
        </DialogActions>
      </Dialog>
    </Box>
  );
}

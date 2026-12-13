import {
  alpha,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
  Drawer,
  useMediaQuery,
} from '@mui/material';
import { useTheme } from '@mui/material/styles';
import { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useDirtyGuard } from '../../hooks/useDirtyGuard';
import { useNavigateBack } from '../../hooks/useNavigateBack';

interface AdaptiveFormSheetProps {
  /**
   * Conteúdo do formulário — normalmente um <FormScaffold> completo.
   * Renderizado diretamente em mobile (xs/sm) ou dentro de um Drawer em desktop (md+).
   */
  children: ReactNode;
  /**
   * Destino fallback ao fechar o sheet (backdrop, ESC) sem histórico (deep-link).
   * Com histórico, usa navigate(-1) — mesma semântica do FormScaffold interno.
   */
  closeDestination: string;
  /**
   * Marcador de mudanças não salvas — quando true, fechar via Esc/backdrop em
   * desktop dispara o dialog "Descartar mudanças?" antes de navegar.
   *
   * FIX #574: antes o Drawer.onClose chamava navigate direto, descartando dados
   * silenciosamente em desktop quando user pressionava Esc ou clicava backdrop.
   * Agora replica o pattern do FormScaffold (useDirtyGuard.attemptClose).
   *
   * Em mobile o Drawer não é renderizado — comportamento intacto (FormScaffold
   * cuida do close button do header).
   */
  isDirty?: boolean;
}

/**
 * Wrapper adaptativo para telas de formulário.
 *
 * Comportamento:
 * - Mobile (xs/sm): renderiza children diretamente, sem alteração (fullscreen).
 *   FormScaffold é responsável pelo close button + dirty guard interno.
 * - Desktop (md+): envolve children em um Drawer anchor="right" de 600-720px,
 *   modal com backdrop semitransparente. ESC e click no backdrop disparam
 *   dirty guard se `isDirty=true`, ou navegam direto se `isDirty=false`.
 *
 * Convive com FormScaffold sem substituí-lo — FormScaffold permanece responsável
 * por header com título, botão de fechar e footer fixo. Quando ambos têm
 * `isDirty=true`, dois dialogs distintos protegem caminhos diferentes:
 * - FormScaffold dialog: dispara ao clicar no X do header.
 * - AdaptiveFormSheet dialog: dispara ao Esc / click backdrop.
 *
 * Deep-link direto para /game/create em desktop abre corretamente como sheet
 * sobre o AppLayout (sidebar visível ao fundo do backdrop).
 */
export function AdaptiveFormSheet({
  children,
  closeDestination,
  isDirty = false,
}: AdaptiveFormSheetProps) {
  const { t } = useTranslation();
  const theme = useTheme();
  const isDesktop = useMediaQuery(theme.breakpoints.up('md'));
  const goBack = useNavigateBack(closeDestination);
  const { isBlocked, attemptClose, proceed, cancel } = useDirtyGuard(isDirty);

  // Mobile: renderiza sem wrapper — comportamento fullscreen atual preservado.
  // FormScaffold cuida do close button + dirty guard nesse caminho.
  if (!isDesktop) {
    return <>{children}</>;
  }

  // Desktop: Drawer modal anchor=right.
  // open=true sempre — o componente só existe enquanto a rota estiver ativa.
  // Fechar (Esc/backdrop) = attemptClose (dirty guard intercepta se isDirty).
  // navigate(-1) volta pra origem; closeDestination é fallback p/ deep-link.
  const handleClose = () => {
    attemptClose(goBack);
  };

  return (
    <>
      <Drawer
        anchor="right"
        open={true}
        variant="temporary"
        onClose={handleClose}
        aria-labelledby="form-scaffold-title"
        ModalProps={{
          // keepMounted=false garante unmount ao navegar — sem vazamento de estado
          keepMounted: false,
          role: 'dialog',
          'aria-modal': true,
          BackdropProps: {
            sx: (t) => ({
              bgcolor: alpha(t.palette.common.black, t.palette.mode === 'dark' ? 0.62 : 0.32),
              backdropFilter: 'blur(8px)',
              WebkitBackdropFilter: 'blur(8px)',
              '@media (prefers-reduced-transparency: reduce)': {
                backdropFilter: 'none',
                WebkitBackdropFilter: 'none',
              },
            }),
          },
        }}
        PaperProps={{
          sx: (t) => ({
            width: { md: 640, lg: 760 },
            maxWidth: 'calc(100vw - 32px)',
            height: 'calc(100dvh - 32px)',
            m: 2,
            borderRadius: 4,
            border: 1,
            borderColor: alpha(t.palette.divider, 0.9),
            bgcolor: t.palette.mode === 'light' ? t.palette.surfaceContainerLow : t.palette.background.default,
            boxShadow: t.shadowsCustom?.modal ?? t.shadows[24],
            overflow: 'hidden',
            // Previne rubber-band scroll no body em iOS Safari (H5 fix)
            overscrollBehavior: 'contain',
          }),
        }}
        // Elevação padrão do Drawer; backdrop cobre o layout atrás
        sx={{
          zIndex: (t) => t.zIndex.drawer + 1,
        }}
      >
        {children}
      </Drawer>

      <Dialog
        open={isBlocked}
        onClose={cancel}
        aria-labelledby="adaptive-sheet-dirty-title"
        aria-describedby="adaptive-sheet-dirty-description"
        maxWidth="xs"
      >
        <DialogTitle id="adaptive-sheet-dirty-title">{t('adaptiveFormSheet.discardTitle')}</DialogTitle>
        <DialogContent>
          <DialogContentText id="adaptive-sheet-dirty-description">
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
    </>
  );
}

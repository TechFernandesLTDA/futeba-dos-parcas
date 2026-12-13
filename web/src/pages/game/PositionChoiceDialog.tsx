import { useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Alert,
  Box,
  Button,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Typography,
  alpha,
} from '@mui/material';
import {
  SportsSoccer as FieldIcon,
  SportsHandball as GoalkeeperIcon,
} from '@mui/icons-material';

type Position = 'GOALKEEPER' | 'FIELD';

interface PositionChoiceDialogProps {
  open: boolean;
  fullScreen: boolean;
  loading: boolean;
  expectedPayment: number;
  totalCost: number;
  playersFull: boolean;
  goalkeepersFull: boolean;
  onClose: () => void;
  onConfirm: (position: Position) => Promise<void>;
}

const currencyFormatter = new Intl.NumberFormat('pt-BR', {
  style: 'currency',
  currency: 'BRL',
});

export function PositionChoiceDialog({
  open,
  fullScreen,
  loading,
  expectedPayment,
  totalCost,
  playersFull,
  goalkeepersFull,
  onClose,
  onConfirm,
}: PositionChoiceDialogProps) {
  const { t } = useTranslation();
  const [submittingPosition, setSubmittingPosition] = useState<Position | null>(null);
  const submittingRef = useRef(false);
  const busy = loading || submittingPosition !== null;

  const handleClose = () => {
    if (!busy) onClose();
  };

  const handleConfirm = async (position: Position) => {
    if (busy || submittingRef.current) return;
    submittingRef.current = true;
    setSubmittingPosition(position);
    try {
      await onConfirm(position);
    } finally {
      submittingRef.current = false;
      setSubmittingPosition(null);
    }
  };

  return (
    <Dialog
      open={open}
      onClose={handleClose}
      fullWidth
      maxWidth="xs"
      aria-labelledby="position-dialog-title"
      PaperProps={{
        sx: fullScreen
          ? {
              position: 'fixed',
              bottom: 0,
              m: 0,
              width: '100%',
              borderRadius: '22px 22px 0 0',
              pb: 'env(safe-area-inset-bottom, 8px)',
            }
          : { borderRadius: 3.5 },
      }}
    >
      {fullScreen && (
        <Box sx={{ display: 'flex', justifyContent: 'center', pt: 1.25 }}>
          <Box sx={{ width: 36, height: 4, borderRadius: 999, bgcolor: 'divider' }} />
        </Box>
      )}
      <DialogTitle id="position-dialog-title" sx={{ fontWeight: 800, pb: 1 }}>
        {t('games.detail.choosePosition')}
      </DialogTitle>
      <DialogContent>
        <Alert severity="info" sx={{ mb: 2, borderRadius: 2.5 }}>
          <Typography variant="body2" fontWeight={700}>
            {t('games.detail.confirmationPrice', {
              value: currencyFormatter.format(expectedPayment),
            })}
          </Typography>
          {totalCost > 0 && (
            <Typography variant="caption" color="text.secondary">
              {t('games.detail.totalCostDescription', {
                value: currencyFormatter.format(totalCost),
              })}
            </Typography>
          )}
        </Alert>
        <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 1.5, pt: 0.5 }}>
          <Button
            variant="outlined"
            fullWidth
            onClick={() => handleConfirm('FIELD')}
            disabled={busy || playersFull}
            startIcon={submittingPosition === 'FIELD' ? <CircularProgress size={16} color="inherit" /> : <FieldIcon />}
            sx={(theme) => ({
              minHeight: 56,
              borderRadius: 3,
              fontWeight: 700,
              borderWidth: 1.5,
              '&:hover': {
                borderWidth: 1.5,
                bgcolor: alpha(theme.palette.primary.main, 0.08),
              },
            })}
          >
            {t('games.detail.fieldPlayer')}
          </Button>
          <Button
            variant="outlined"
            fullWidth
            onClick={() => handleConfirm('GOALKEEPER')}
            disabled={busy || playersFull || goalkeepersFull}
            startIcon={submittingPosition === 'GOALKEEPER' ? <CircularProgress size={16} color="inherit" /> : <GoalkeeperIcon />}
            sx={(theme) => ({
              minHeight: 56,
              borderRadius: 3,
              fontWeight: 700,
              borderWidth: 1.5,
              '&:hover': {
                borderWidth: 1.5,
                bgcolor: alpha(theme.palette.primary.main, 0.08),
              },
            })}
          >
            {t('profile.goalkeeper')}
          </Button>
        </Box>
      </DialogContent>
      <DialogActions sx={{ px: 3, pb: 2.5 }}>
        <Button onClick={handleClose} disabled={busy} sx={{ borderRadius: 999, minHeight: 42 }}>
          {t('common.cancel')}
        </Button>
      </DialogActions>
    </Dialog>
  );
}

import React, { useState } from 'react';
import {
  Alert,
  Box,
  Button,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  MenuItem,
  Paper,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import {
  Block as BlackoutIcon,
  Insights as DemandIcon,
  QrCode2 as QrCodeIcon,
} from '@mui/icons-material';
import { useTranslation } from 'react-i18next';
import { useToast } from '../../contexts/ToastContext';
import {
  getLocationCheckinQrPayload,
  getLocationLocalDemand,
  LocationLocalDemandResponse,
  manageLocationBlackout,
} from '../../services/cloudFunctions';
import { Field, Location } from '../../types/location';

interface OwnerLocationToolsPanelProps {
  location: Pick<Location, 'id' | 'name'> & { city?: string };
  fields: Field[];
}

export const OwnerLocationToolsPanel: React.FC<OwnerLocationToolsPanelProps> = ({
  location,
  fields,
}) => {
  const { t } = useTranslation();
  const { showSuccess, showError } = useToast();

  const [blackoutOpen, setBlackoutOpen] = useState(false);
  const [fieldId, setFieldId] = useState(fields[0]?.id || '');
  const [date, setDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [startTime, setStartTime] = useState('18:00');
  const [endTime, setEndTime] = useState('20:00');
  const [reason, setReason] = useState('Manutenção');
  const [savingBlackout, setSavingBlackout] = useState(false);

  const [demandOpen, setDemandOpen] = useState(false);
  const [demandLoading, setDemandLoading] = useState(false);
  const [demand, setDemand] = useState<LocationLocalDemandResponse | null>(null);

  const [qrOpen, setQrOpen] = useState(false);
  const [qrLoading, setQrLoading] = useState(false);
  const [qrData, setQrData] = useState<{
    locationName: string;
    qrPayload: string;
    webUrl: string;
  } | null>(null);

  const handleOpenBlackout = () => {
    setFieldId(fields[0]?.id || '');
    setBlackoutOpen(true);
  };

  const handleCreateBlackout = async () => {
    if (!fieldId) {
      showError(t('locations.enhancements.blackoutSelectField'));
      return;
    }
    setSavingBlackout(true);
    try {
      await manageLocationBlackout({
        action: 'CREATE',
        locationId: location.id,
        fieldId,
        date,
        startTime,
        endTime,
        reason: reason.trim() || undefined,
      });
      showSuccess(t('locations.enhancements.blackoutCreated'));
      setBlackoutOpen(false);
    } catch {
      showError(t('locations.enhancements.blackoutError'));
    } finally {
      setSavingBlackout(false);
    }
  };

  const handleOpenDemand = async () => {
    setDemandOpen(true);
    setDemandLoading(true);
    try {
      const res = await getLocationLocalDemand({ locationId: location.id, windowDays: 30 });
      setDemand(res.data);
    } catch {
      showError(t('locations.enhancements.demandError'));
    } finally {
      setDemandLoading(false);
    }
  };

  const handleOpenQr = async () => {
    setQrOpen(true);
    setQrLoading(true);
    try {
      const res = await getLocationCheckinQrPayload({ locationId: location.id });
      setQrData(res.data);
    } catch {
      showError(t('locations.enhancements.qrError'));
    } finally {
      setQrLoading(false);
    }
  };

  return (
    <>
      <Paper variant="outlined" sx={{ p: 1.5, borderRadius: 3 }}>
        <Stack spacing={1}>
          <Typography variant="subtitle2" fontWeight={700}>
            {t('locations.enhancements.ownerToolsTitle')}
          </Typography>
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1}>
            <Button
              size="small"
              variant="outlined"
              startIcon={<BlackoutIcon />}
              onClick={handleOpenBlackout}
              disabled={fields.length === 0}
              sx={{ minHeight: 44 }}
            >
              {t('locations.enhancements.blackoutButton')}
            </Button>
            <Button
              size="small"
              variant="outlined"
              startIcon={<DemandIcon />}
              onClick={handleOpenDemand}
              sx={{ minHeight: 44 }}
            >
              {t('locations.enhancements.demandButton')}
            </Button>
            <Button
              size="small"
              variant="outlined"
              startIcon={<QrCodeIcon />}
              onClick={handleOpenQr}
              sx={{ minHeight: 44 }}
            >
              {t('locations.enhancements.qrButton')}
            </Button>
          </Stack>
        </Stack>
      </Paper>

      <Dialog open={blackoutOpen} onClose={() => !savingBlackout && setBlackoutOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>{t('locations.enhancements.blackoutDialogTitle')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ pt: 1 }}>
            <TextField
              select
              label={t('locations.enhancements.fieldLabel')}
              value={fieldId}
              onChange={(e) => setFieldId(e.target.value)}
              fullWidth
            >
              {fields.map((f) => (
                <MenuItem key={f.id} value={f.id}>
                  {f.name}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              label={t('locations.enhancements.dateLabel')}
              type="date"
              value={date}
              onChange={(e) => setDate(e.target.value)}
              InputLabelProps={{ shrink: true }}
              fullWidth
            />
            <Stack direction="row" spacing={1.5}>
              <TextField
                label={t('locations.enhancements.startTimeLabel')}
                type="time"
                value={startTime}
                onChange={(e) => setStartTime(e.target.value)}
                InputLabelProps={{ shrink: true }}
                fullWidth
              />
              <TextField
                label={t('locations.enhancements.endTimeLabel')}
                type="time"
                value={endTime}
                onChange={(e) => setEndTime(e.target.value)}
                InputLabelProps={{ shrink: true }}
                fullWidth
              />
            </Stack>
            <TextField
              label={t('locations.enhancements.reasonLabel')}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              fullWidth
            />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setBlackoutOpen(false)} disabled={savingBlackout}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            onClick={handleCreateBlackout}
            disabled={savingBlackout}
            startIcon={savingBlackout ? <CircularProgress size={16} /> : null}
          >
            {t('common.save')}
          </Button>
        </DialogActions>
      </Dialog>

      <Dialog open={demandOpen} onClose={() => setDemandOpen(false)} fullWidth maxWidth="sm">
        <DialogTitle>{t('locations.enhancements.demandDialogTitle')}</DialogTitle>
        <DialogContent>
          {demandLoading ? (
            <Box sx={{ display: 'flex', justifyContent: 'center', py: 3 }}>
              <CircularProgress />
            </Box>
          ) : demand ? (
            <Stack spacing={2} sx={{ pt: 1 }}>
              <Alert severity="info">
                {t('locations.enhancements.demandSummary', {
                  gamesAtLocation: demand.gamesAtLocation,
                  totalCity: demand.totalGamesInCity,
                  city: demand.city || location.city,
                  repeatPct: Math.round(demand.repeatGroupsRate * 100),
                })}
              </Alert>
              <Typography variant="subtitle2" fontWeight={700}>
                {t('locations.enhancements.peakHoursTitle')}
              </Typography>
              <Stack direction="row" spacing={1} useFlexGap flexWrap="wrap">
                {Object.entries(demand.peakHours).map(([hour, count]) => (
                  <Paper key={hour} variant="outlined" sx={{ px: 1.5, py: 0.75 }}>
                    <Typography variant="caption" display="block" color="text.secondary">
                      {hour}
                    </Typography>
                    <Typography variant="body2" fontWeight={700}>
                      {count} jogos
                    </Typography>
                  </Paper>
                ))}
              </Stack>
            </Stack>
          ) : null}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setDemandOpen(false)}>{t('common.close')}</Button>
        </DialogActions>
      </Dialog>

      <Dialog open={qrOpen} onClose={() => setQrOpen(false)} fullWidth maxWidth="xs">
        <DialogTitle>{t('locations.enhancements.qrDialogTitle')}</DialogTitle>
        <DialogContent>
          {qrLoading ? (
            <Box sx={{ display: 'flex', justifyContent: 'center', py: 3 }}>
              <CircularProgress />
            </Box>
          ) : qrData ? (
            <Stack spacing={1.5} sx={{ pt: 1 }}>
              <Typography variant="subtitle1" fontWeight={700}>
                {qrData.locationName}
              </Typography>
              <Alert severity="info">{t('locations.enhancements.qrInstructions')}</Alert>
              <TextField
                label="Payload Check-in App"
                value={qrData.qrPayload}
                InputProps={{ readOnly: true }}
                fullWidth
                size="small"
              />
              <TextField
                label="URL Web"
                value={qrData.webUrl}
                InputProps={{ readOnly: true }}
                fullWidth
                size="small"
              />
            </Stack>
          ) : null}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setQrOpen(false)}>{t('common.close')}</Button>
        </DialogActions>
      </Dialog>
    </>
  );
};

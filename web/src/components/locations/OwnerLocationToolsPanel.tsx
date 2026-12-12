import React, { useCallback, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  IconButton,
  InputAdornment,
  List,
  ListItem,
  ListItemText,
  MenuItem,
  Paper,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import {
  Block as BlackoutIcon,
  ContentCopy as CopyIcon,
  DeleteOutline as DeleteIcon,
  Insights as DemandIcon,
  QrCode2 as QrCodeIcon,
} from '@mui/icons-material';
import { collection, getDocs, limit, orderBy, query, where } from 'firebase/firestore';
import { useTranslation } from 'react-i18next';
import { useToast } from '../../contexts/ToastContext';
import { db } from '../../services/firebase';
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

interface ExistingBlackoutItem {
  id: string;
  fieldId: string;
  date: string;
  startTime: string;
  endTime: string;
  reason?: string;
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
  const [blackoutsLoading, setBlackoutsLoading] = useState(false);
  const [deletingBlackoutId, setDeletingBlackoutId] = useState<string | null>(null);
  const [blackouts, setBlackouts] = useState<ExistingBlackoutItem[]>([]);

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

  const loadUpcomingBlackouts = useCallback(async () => {
    setBlackoutsLoading(true);
    try {
      const todayIso = new Date().toISOString().slice(0, 10);
      const snap = await getDocs(
        query(
          collection(db, 'locations', location.id, 'blackouts'),
          where('date', '>=', todayIso),
          orderBy('date', 'asc'),
          limit(20),
        ),
      );
      setBlackouts(
        snap.docs.map((d) => {
          const data = d.data();
          return {
            id: d.id,
            fieldId: String(data.field_id ?? data.fieldId ?? ''),
            date: String(data.date ?? ''),
            startTime: String(data.start_time ?? data.startTime ?? ''),
            endTime: String(data.end_time ?? data.endTime ?? ''),
            reason: typeof data.reason === 'string' ? data.reason : undefined,
          };
        }),
      );
    } catch {
      setBlackouts([]);
    } finally {
      setBlackoutsLoading(false);
    }
  }, [location.id]);

  const handleOpenBlackout = () => {
    setFieldId(fields[0]?.id || '');
    setBlackoutOpen(true);
    void loadUpcomingBlackouts();
  };

  const handleCreateBlackout = async () => {
    if (!fieldId) {
      showError(t('locations.enhancements.blackoutSelectField'));
      return;
    }
    if (startTime >= endTime) {
      showError(t('locations.enhancements.blackoutInvalidRange'));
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
      await loadUpcomingBlackouts();
    } catch {
      showError(t('locations.enhancements.blackoutError'));
    } finally {
      setSavingBlackout(false);
    }
  };

  const handleDeleteBlackout = async (blackoutId: string) => {
    setDeletingBlackoutId(blackoutId);
    try {
      await manageLocationBlackout({
        action: 'DELETE',
        locationId: location.id,
        blackoutId,
      });
      setBlackouts((prev) => prev.filter((item) => item.id !== blackoutId));
      showSuccess(t('locations.enhancements.blackoutDeleted'));
    } catch {
      showError(t('locations.enhancements.blackoutDeleteError'));
    } finally {
      setDeletingBlackoutId(null);
    }
  };

  const handleCopyText = async (value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      showSuccess(t('locations.enhancements.copiedSuccess'));
    } catch {
      showError(t('locations.enhancements.copiedError'));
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

  const fieldNameById = (id: string) =>
    fields.find((f) => f.id === id)?.name || id;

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

            <Divider />
            <Box>
              <Typography variant="caption" color="text.secondary" fontWeight={700}>
                {t('locations.enhancements.upcomingBlackoutsTitle')}
              </Typography>
              {blackoutsLoading ? (
                <Box sx={{ display: 'flex', justifyContent: 'center', py: 1.5 }}>
                  <CircularProgress size={20} />
                </Box>
              ) : blackouts.length === 0 ? (
                <Typography variant="caption" color="text.secondary" display="block" sx={{ mt: 0.5 }}>
                  {t('locations.enhancements.upcomingBlackoutsEmpty')}
                </Typography>
              ) : (
                <List dense disablePadding sx={{ mt: 0.5 }}>
                  {blackouts.map((item) => (
                    <ListItem
                      key={item.id}
                      disableGutters
                      secondaryAction={
                        <IconButton
                          edge="end"
                          size="small"
                          color="error"
                          aria-label={t('locations.enhancements.deleteBlackoutAria')}
                          disabled={deletingBlackoutId === item.id}
                          onClick={() => handleDeleteBlackout(item.id)}
                        >
                          {deletingBlackoutId === item.id ? (
                            <CircularProgress size={16} />
                          ) : (
                            <DeleteIcon fontSize="small" />
                          )}
                        </IconButton>
                      }
                    >
                      <ListItemText
                        primary={`${item.date} · ${item.startTime}–${item.endTime}`}
                        secondary={`${fieldNameById(item.fieldId)}${item.reason ? ` · ${item.reason}` : ''}`}
                      />
                    </ListItem>
                  ))}
                </List>
              )}
            </Box>
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setBlackoutOpen(false)} disabled={savingBlackout}>
            {t('common.close')}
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
                {Object.entries(demand.peakHours)
                  .sort(([a], [b]) => a.localeCompare(b))
                  .map(([hour, count]) => (
                    <Paper key={hour} variant="outlined" sx={{ px: 1.5, py: 0.75 }}>
                      <Typography variant="caption" display="block" color="text.secondary">
                        {hour}
                      </Typography>
                      <Typography variant="body2" fontWeight={700}>
                        {t('locations.enhancements.gamesCount', { count })}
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
                label={t('locations.enhancements.qrPayloadLabel')}
                value={qrData.qrPayload}
                InputProps={{
                  readOnly: true,
                  endAdornment: (
                    <InputAdornment position="end">
                      <IconButton
                        edge="end"
                        size="small"
                        aria-label={t('locations.enhancements.copyQrPayloadAria')}
                        onClick={() => handleCopyText(qrData.qrPayload)}
                      >
                        <CopyIcon fontSize="small" />
                      </IconButton>
                    </InputAdornment>
                  ),
                }}
                fullWidth
                size="small"
              />
              <TextField
                label={t('locations.enhancements.qrWebUrlLabel')}
                value={qrData.webUrl}
                InputProps={{
                  readOnly: true,
                  endAdornment: (
                    <InputAdornment position="end">
                      <IconButton
                        edge="end"
                        size="small"
                        aria-label={t('locations.enhancements.copyQrUrlAria')}
                        onClick={() => handleCopyText(qrData.webUrl)}
                      >
                        <CopyIcon fontSize="small" />
                      </IconButton>
                    </InputAdornment>
                  ),
                }}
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

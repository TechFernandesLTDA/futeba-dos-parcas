import { useState, useEffect, useRef, useMemo } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  Box,
  Typography,
  Card,
  IconButton,
  List,
  ListItem,
  ListItemText,
  Switch,
  Chip,
  Divider,
  Button,
  CircularProgress,
  useTheme,
  useMediaQuery,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogActions,
  TextField,
  Alert,
  Stack,
  alpha,
} from '@mui/material';
import {
  Add as AddIcon,
  Delete as DeleteIcon,
  Edit as EditIcon,
  Schedule as ScheduleIcon,
  Place as PlaceIcon,
} from '@mui/icons-material';
import { collection, query, where, orderBy, onSnapshot, addDoc, updateDoc, deleteDoc, doc, getDoc, getDocs, serverTimestamp } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { useToast } from '../../contexts/ToastContext';
import { LoadingState } from '../../components/common/GameCard';
import { EmptyState } from '../../components/common/EmptyState';
import { PageContainer } from '../../components/common/PageContainer';
import { ConfirmDialog } from '../../components/common/ConfirmDialog';
import { ScreenHeader } from '../../components/common/ScreenHeader';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { useTranslation } from 'react-i18next';
import { createLogger } from '../../utils/logger';
import { getFirestoreErrorMessage } from '../../utils/firebaseErrors';
import { hasDuplicateScheduleSlot } from '../../utils/gameScheduleValidation';
import { useAuth } from '../../contexts/AuthContext';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';

const logger = createLogger('SchedulesScreen');
const TIME_PRESETS = ['18:00', '19:00', '20:00', '21:00'];

interface Schedule {
  id: string;
  groupId: string;
  name: string;
  dayOfWeek: number;
  time: string;
  locationName?: string;
  maxPlayers: number;
  isActive: boolean;
}

export const SchedulesScreen: React.FC = () => {
  const navigate = useNavigate();
  const theme = useTheme();
  const isMobile = useMediaQuery(theme.breakpoints.down('sm'));
  const { groupId } = useParams<{ groupId: string }>();
  const { showError, showSuccess } = useToast();
  const { firebaseUser } = useAuth();
  const currentUserId = firebaseUser?.uid;
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;
  const { t } = useTranslation();
  useDocumentTitle(t('schedule.title'));

  const daysOfWeek = useMemo(() => [0, 1, 2, 3, 4, 5, 6].map((i) => t(`schedule.day${i}`)), [t]);

  const [schedules, setSchedules] = useState<Schedule[]>([]);
  const [loading, setLoading] = useState(true);
  const [dialogOpen, setDialogOpen] = useState(false);
  const [editingSchedule, setEditingSchedule] = useState<Schedule | null>(null);
  const [discardConfirmOpen, setDiscardConfirmOpen] = useState(false);
  const [deleteDialogOpen, setDeleteDialogOpen] = useState(false);
  const [deletingSchedule, setDeletingSchedule] = useState<Schedule | null>(null);
  const [actionLoading, setActionLoading] = useState(false);
  const [togglingId, setTogglingId] = useState<string | null>(null);

  const [scheduleName, setScheduleName] = useState('');
  const [scheduleDay, setScheduleDay] = useState(3);
  const [scheduleTime, setScheduleTime] = useState('20:00');
  const [scheduleLocationName, setScheduleLocationName] = useState('');
  const [scheduleMaxPlayers, setScheduleMaxPlayers] = useState(14);
  const [scheduleNameTouched, setScheduleNameTouched] = useState(false);
  const [scheduleTimeTouched, setScheduleTimeTouched] = useState(false);

  const [error, setError] = useState<string | null>(null);
  const [retryCount, setRetryCount] = useState(0);
  const [canManage, setCanManage] = useState(false);

  const isDialogDirty = useMemo(() => {
    if (!dialogOpen) return false;
    if (editingSchedule) {
      return (
        scheduleName.trim() !== editingSchedule.name ||
        scheduleDay !== editingSchedule.dayOfWeek ||
        scheduleTime !== editingSchedule.time ||
        scheduleLocationName.trim() !== (editingSchedule.locationName || '') ||
        scheduleMaxPlayers !== editingSchedule.maxPlayers
      );
    }
    return scheduleName.trim().length > 0 || scheduleLocationName.trim().length > 0;
  }, [dialogOpen, editingSchedule, scheduleDay, scheduleLocationName, scheduleMaxPlayers, scheduleName, scheduleTime]);

  const resetDialogFields = () => {
    setEditingSchedule(null);
    setScheduleName('');
    setScheduleDay(3);
    setScheduleTime('20:00');
    setScheduleLocationName('');
    setScheduleMaxPlayers(14);
    setScheduleNameTouched(false);
    setScheduleTimeTouched(false);
  };

  const openCreateDialog = () => {
    resetDialogFields();
    setDialogOpen(true);
  };

  const openEditDialog = (schedule: Schedule) => {
    setEditingSchedule(schedule);
    setScheduleName(schedule.name);
    setScheduleDay(schedule.dayOfWeek);
    setScheduleTime(schedule.time);
    setScheduleLocationName(schedule.locationName || '');
    setScheduleMaxPlayers(schedule.maxPlayers);
    setScheduleNameTouched(false);
    setScheduleTimeTouched(false);
    setDialogOpen(true);
  };

  const requestCloseDialog = () => {
    if (actionLoading) return;
    if (isDialogDirty) {
      setDiscardConfirmOpen(true);
      return;
    }
    setDialogOpen(false);
    resetDialogFields();
  };

  const handleRetry = () => {
    setError(null);
    setLoading(true);
    setRetryCount((n) => n + 1);
  };

  useEffect(() => {
    if (!groupId) return;

    const schedulesRef = collection(db, 'schedules');
    const q = query(schedulesRef, where('group_id', '==', groupId), orderBy('day_of_week'));

    const unsubscribe = onSnapshot(
      q,
      (snapshot) => {
        const data = snapshot.docs.map((d) => ({
          ...snakeToCamel<Schedule>(d.data()),
          id: d.id,
        }));
        setSchedules(data);
        setLoading(false);
      },
      (err) => {
        logger.error('Error in schedules listener:', err);
        setError(t('feedback.schedules.loadError'));
        showErrorRef.current(t('feedback.schedules.loadError'));
        setLoading(false);
      }
    );

    return () => unsubscribe();
  }, [groupId, retryCount, t]);

  useEffect(() => {
    if (!groupId || !currentUserId) {
      setCanManage(false);
      return;
    }
    let cancelled = false;
    void Promise.all([
      getDoc(doc(db, 'groups', groupId)),
      getDoc(doc(db, 'groups', groupId, 'members', currentUserId)),
    ]).then(([groupSnapshot, memberSnapshot]) => {
      if (cancelled) return;
      const group = groupSnapshot.data();
      const member = memberSnapshot.data();
      const identityMatches = member?.user_id === currentUserId;
      setCanManage(
        group?.owner_id === currentUserId ||
        (identityMatches && member?.status === 'ACTIVE' &&
          (member?.role === 'OWNER' || member?.role === 'ADMIN'))
      );
    }).catch((cause) => {
      if (cancelled) return;
      logger.error('Error checking schedule permissions:', cause);
      setCanManage(false);
      showErrorRef.current(t('feedback.schedules.loadError'));
    });
    return () => {
      cancelled = true;
    };
  }, [currentUserId, groupId, retryCount, t]);

  const handleToggleActive = async (schedule: Schedule) => {
    if (!canManage || togglingId === schedule.id) return;
    setTogglingId(schedule.id);
    try {
      await updateDoc(doc(db, 'schedules', schedule.id), {
        is_active: !schedule.isActive,
      });
    } catch (err: unknown) {
      showError(getFirestoreErrorMessage(err, t('feedback.schedules.toggleError')));
    } finally {
      setTogglingId(null);
    }
  };

  const handleDeleteClick = (schedule: Schedule) => {
    setDeletingSchedule(schedule);
    setDeleteDialogOpen(true);
  };

  const handleDelete = async () => {
    if (!deletingSchedule || !canManage) return;
    setActionLoading(true);
    try {
      await deleteDoc(doc(db, 'schedules', deletingSchedule.id));
      showSuccess(t('feedback.schedules.deleteSuccess'));
      setDeleteDialogOpen(false);
      setDeletingSchedule(null);
    } catch (err: unknown) {
      showError(getFirestoreErrorMessage(err, t('feedback.schedules.deleteError')));
    } finally {
      setActionLoading(false);
    }
  };

  const handleSaveSchedule = async () => {
    setScheduleNameTouched(true);
    setScheduleTimeTouched(true);
    if (!groupId || !currentUserId || !canManage || !scheduleName.trim() || !scheduleTime) return;

    setActionLoading(true);
    try {
      const existingSnapshot = await getDocs(
        query(collection(db, 'schedules'), where('group_id', '==', groupId)),
      );
      const existingSlots = existingSnapshot.docs
        .filter((d) => !editingSchedule || d.id !== editingSchedule.id)
        .map((scheduleDoc) => {
          const data = scheduleDoc.data();
          return {
            dayOfWeek: Number(data.day_of_week),
            time: String(data.time ?? ''),
            isActive: data.is_active !== false,
          };
        });

      if (hasDuplicateScheduleSlot(existingSlots, scheduleDay, scheduleTime)) {
        showError(t('feedback.schedules.duplicateSlot'));
        return;
      }

      const payload = {
        name: scheduleName.trim(),
        day_of_week: scheduleDay,
        time: scheduleTime,
        location_name: scheduleLocationName.trim() || null,
        max_players: scheduleMaxPlayers,
      };

      if (editingSchedule) {
        await updateDoc(doc(db, 'schedules', editingSchedule.id), {
          ...payload,
          updated_at: serverTimestamp(),
        });
        showSuccess(t('feedback.schedules.createSuccess'));
      } else {
        await addDoc(collection(db, 'schedules'), {
          ...payload,
          owner_id: currentUserId,
          group_id: groupId,
          is_active: true,
          created_at: serverTimestamp(),
        });
        showSuccess(t('feedback.schedules.createSuccess'));
      }

      setDialogOpen(false);
      resetDialogFields();
    } catch (err: unknown) {
      showError(getFirestoreErrorMessage(err, t('feedback.schedules.createError')));
    } finally {
      setActionLoading(false);
    }
  };

  return (
    <Box sx={{ pb: 4 }}>
      <ScreenHeader
        title={t('schedule.title')}
        maxWidth="list"
        onBack={() => navigate(groupId ? `/group/${groupId}` : '/?tab=2')}
        backAriaLabel={t('common.back')}
        actions={canManage ? (
          <Button
            variant="contained"
            size="small"
            startIcon={<AddIcon />}
            onClick={openCreateDialog}
            aria-label={t('a11y.createSchedule')}
            sx={{ borderRadius: 999, px: 2, minHeight: 38, fontWeight: 700 }}
          >
            {t('schedule.newTitle')}
          </Button>
        ) : undefined}
      />

      <PageContainer maxWidth="list">
        {error ? (
          <Alert
            severity="error"
            sx={{ borderRadius: 3 }}
            action={(
              <Button color="inherit" size="small" onClick={handleRetry}>
                {t('common.retry')}
              </Button>
            )}
          >
            {error}
          </Alert>
        ) : loading ? (
          <LoadingState shimmerCount={4} itemType="CARD" />
        ) : schedules.length === 0 ? (
          <EmptyState
            icon={<ScheduleIcon />}
            title={t('schedule.emptyTitle')}
            description={t('schedule.emptyDesc')}
            actionLabel={canManage ? t('schedule.createFirst') : undefined}
            onAction={canManage ? openCreateDialog : undefined}
          />
        ) : (
          <Card sx={{ borderRadius: 3.5, overflow: 'hidden' }}>
            <List disablePadding aria-label={t('a11y.scheduleList')}>
              {schedules.map((schedule, index) => (
                <Box key={schedule.id}>
                  {index > 0 && <Divider />}
                  <ListItem
                    sx={{ py: 1.5, px: { xs: 2, sm: 2.5 } }}
                    secondaryAction={canManage ? (
                      <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                        <Switch
                          checked={schedule.isActive}
                          onChange={() => handleToggleActive(schedule)}
                          disabled={togglingId === schedule.id}
                          size="small"
                          inputProps={{
                            'aria-label': schedule.isActive
                              ? t('schedule.deactivate', { name: schedule.name })
                              : t('schedule.activate', { name: schedule.name }),
                          }}
                        />
                        <IconButton
                          onClick={() => openEditDialog(schedule)}
                          aria-label={t('common.edit')}
                          size="small"
                          sx={{ minWidth: 40, minHeight: 40 }}
                        >
                          <EditIcon fontSize="small" />
                        </IconButton>
                        <IconButton
                          onClick={() => handleDeleteClick(schedule)}
                          aria-label={t('schedule.deleteAria', { name: schedule.name })}
                          size="small"
                          sx={{ minWidth: 40, minHeight: 40 }}
                        >
                          <DeleteIcon fontSize="small" color="error" />
                        </IconButton>
                      </Box>
                    ) : undefined}
                  >
                    <Box
                      aria-hidden="true"
                      sx={{
                        width: 48,
                        height: 48,
                        borderRadius: 2.5,
                        mr: 1.75,
                        flexShrink: 0,
                        display: 'flex',
                        flexDirection: 'column',
                        alignItems: 'center',
                        justifyContent: 'center',
                        bgcolor: schedule.isActive
                          ? alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.18 : 0.1)
                          : theme.palette.action.hover,
                        color: schedule.isActive ? 'primary.main' : 'text.disabled',
                      }}
                    >
                      <Typography variant="caption" fontWeight={800} sx={{ lineHeight: 1, textTransform: 'uppercase', fontSize: '0.68rem' }}>
                        {(daysOfWeek[schedule.dayOfWeek] || '').slice(0, 3)}
                      </Typography>
                      <Typography variant="caption" fontWeight={700} sx={{ lineHeight: 1.2, fontVariantNumeric: 'tabular-nums' }}>
                        {schedule.time}
                      </Typography>
                    </Box>
                    <ListItemText
                      sx={{ pr: canManage ? 13 : 0 }}
                      secondaryTypographyProps={{ component: 'div' }}
                      primary={
                        <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                          <Typography variant="subtitle2" fontWeight={700}>
                            {schedule.name}
                          </Typography>
                          {!schedule.isActive && (
                            <Chip label={t('schedule.inactive')} size="small" color="default" />
                          )}
                        </Box>
                      }
                      secondary={
                        <Stack spacing={0.25} sx={{ mt: 0.25 }}>
                          <Typography variant="caption" color="text.secondary">
                            {t('schedule.itemDescription', {
                              day: daysOfWeek[schedule.dayOfWeek],
                              time: schedule.time,
                              players: schedule.maxPlayers,
                            })}
                          </Typography>
                          {schedule.locationName && (
                            <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
                              <PlaceIcon sx={{ fontSize: 13, color: 'text.secondary' }} />
                              <Typography variant="caption" color="text.secondary" noWrap>
                                {schedule.locationName}
                              </Typography>
                            </Box>
                          )}
                        </Stack>
                      }
                    />
                  </ListItem>
                </Box>
              ))}
            </List>
          </Card>
        )}
      </PageContainer>

      <Dialog
        open={canManage && dialogOpen}
        onClose={requestCloseDialog}
        fullWidth
        maxWidth="sm"
        aria-labelledby="new-schedule-dialog-title"
        PaperProps={{
          sx: isMobile
            ? {
                position: 'fixed',
                bottom: 0,
                m: 0,
                width: '100%',
                borderRadius: '20px 20px 0 0',
              }
            : { borderRadius: 3.5 },
        }}
      >
        <DialogTitle id="new-schedule-dialog-title" sx={{ fontWeight: 800 }}>
          {editingSchedule ? t('common.edit') : t('schedule.newTitle')}
        </DialogTitle>
        <DialogContent>
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2, pt: 1 }}>
            <TextField
              autoFocus
              label={t('schedule.nameLabel')}
              value={scheduleName}
              onChange={(e) => setScheduleName(e.target.value)}
              onBlur={() => setScheduleNameTouched(true)}
              error={scheduleNameTouched && !scheduleName.trim()}
              helperText={scheduleNameTouched && !scheduleName.trim() ? t('validation.required') : ' '}
              fullWidth
              required
              placeholder={t('placeholder.enterScheduleName')}
              inputProps={{ maxLength: 100 }}
            />

            <Box>
              <Typography variant="caption" color="text.secondary" fontWeight={700} sx={{ display: 'block', mb: 0.75 }}>
                {t('schedule.dayOfWeekLabel')}
              </Typography>
              <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap' }}>
                {daysOfWeek.map((day, idx) => {
                  const selected = scheduleDay === idx;
                  return (
                    <Chip
                      key={idx}
                      label={day.slice(0, 3)}
                      clickable
                      onClick={() => setScheduleDay(idx)}
                      color={selected ? 'primary' : 'default'}
                      variant={selected ? 'filled' : 'outlined'}
                      aria-label={day}
                      aria-pressed={selected}
                      sx={{ minHeight: 38, borderRadius: 999, fontWeight: selected ? 700 : 500 }}
                    />
                  );
                })}
              </Box>
            </Box>

            <Box>
              <TextField
                label={t('schedule.timeLabel')}
                type="time"
                value={scheduleTime}
                onChange={(e) => setScheduleTime(e.target.value)}
                onBlur={() => setScheduleTimeTouched(true)}
                error={scheduleTimeTouched && !scheduleTime}
                helperText={scheduleTimeTouched && !scheduleTime ? t('validation.required') : ' '}
                fullWidth
                required
                InputLabelProps={{ shrink: true }}
              />
              <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap', mt: 0.5 }}>
                {TIME_PRESETS.map((preset) => (
                  <Chip
                    key={preset}
                    size="small"
                    label={preset}
                    clickable
                    color={scheduleTime === preset ? 'primary' : 'default'}
                    variant={scheduleTime === preset ? 'filled' : 'outlined'}
                    onClick={() => setScheduleTime(preset)}
                    sx={{ borderRadius: 999, fontWeight: 600 }}
                  />
                ))}
              </Box>
            </Box>

            <TextField
              label={t('locations.title')}
              value={scheduleLocationName}
              onChange={(e) => setScheduleLocationName(e.target.value)}
              fullWidth
              inputProps={{ maxLength: 120 }}
            />

            <TextField
              label={t('games.create.maxPlayers')}
              type="number"
              value={scheduleMaxPlayers}
              onChange={(e) => {
                const v = parseInt(e.target.value, 10);
                setScheduleMaxPlayers(Number.isNaN(v) ? 14 : v);
              }}
              fullWidth
              inputProps={{ min: 2, max: 50, inputMode: 'numeric' }}
            />
          </Box>
        </DialogContent>
        <DialogActions sx={{ px: 3, pb: 2.5, gap: 1 }}>
          <Button onClick={requestCloseDialog} disabled={actionLoading} sx={{ borderRadius: 999, minHeight: 42 }}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="contained"
            onClick={handleSaveSchedule}
            disabled={actionLoading}
            startIcon={actionLoading ? <CircularProgress size={16} color="inherit" /> : undefined}
            sx={{ borderRadius: 999, px: 3, minHeight: 42, fontWeight: 700 }}
          >
            {actionLoading ? t('schedule.creating') : t('common.save')}
          </Button>
        </DialogActions>
      </Dialog>

      <ConfirmDialog
        open={discardConfirmOpen}
        title={t('adaptiveFormSheet.discardTitle')}
        message={t('adaptiveFormSheet.discardMessage')}
        confirmLabel={t('adaptiveFormSheet.discard')}
        cancelLabel={t('adaptiveFormSheet.keepEditing')}
        onConfirm={() => {
          setDiscardConfirmOpen(false);
          setDialogOpen(false);
          resetDialogFields();
        }}
        onCancel={() => setDiscardConfirmOpen(false)}
      />

      <ConfirmDialog
        open={canManage && deleteDialogOpen}
        title={t('schedule.deleteTitle')}
        message={t('schedule.deleteConfirm', { name: deletingSchedule?.name })}
        confirmLabel={t('common.delete')}
        cancelLabel={t('common.cancel')}
        loading={actionLoading}
        loadingLabel={t('common.deleting')}
        onConfirm={handleDelete}
        onCancel={() => setDeleteDialogOpen(false)}
      />
    </Box>
  );
};

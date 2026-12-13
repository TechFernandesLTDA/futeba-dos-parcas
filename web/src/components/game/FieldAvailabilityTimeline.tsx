import React, { useMemo, useState } from 'react';
import {
  Box,
  Typography,
  Alert,
  Skeleton,
  Paper,
  Button,
  Chip,
  Collapse,
  ToggleButton,
  ToggleButtonGroup,
  useMediaQuery,
  useTheme,
  alpha,
} from '@mui/material';
import { format, addDays, isSameDay } from 'date-fns';
import { ptBR } from 'date-fns/locale';
import { useTranslation } from 'react-i18next';
import { useFieldGames } from '../../hooks/useFieldGames';

const DEFAULT_GAME_DURATION_MINUTES = 60;
const HOUR_START = 6;
const HOUR_END = 23;

type TimePeriod = 'all' | 'morning' | 'afternoon' | 'night';

const parseTime = (t: string) => {
  const [h, m] = t.split(':').map(Number);
  return h * 60 + m;
};

const formatTimeLabel = (minutes: number) => {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
};

interface FieldAvailabilityTimelineProps {
  fieldId: string;
  selectedDate: string;
  selectedTime: string;
  onSlotSelect: (date: string, time: string) => void;
  openingTime?: string;
  closingTime?: string;
}

export const FieldAvailabilityTimeline: React.FC<FieldAvailabilityTimelineProps> = ({
  fieldId,
  selectedDate,
  selectedTime,
  onSlotSelect,
  openingTime,
  closingTime,
}) => {
  const theme = useTheme();
  const { t } = useTranslation();
  const { data, loading, error } = useFieldGames(fieldId, 7, { openingTime, closingTime });
  const { byDate } = data;
  const isMobile = useMediaQuery(theme.breakpoints.down('sm'));
  const [expanded, setExpanded] = useState(false);
  const [period, setPeriod] = useState<TimePeriod>('all');

  const days = useMemo(() => Array.from({ length: 7 }, (_, i) => addDays(new Date(), i)), []);
  const selectedMinutes = selectedTime ? parseTime(selectedTime) : null;

  const isSlotOccupied = (day: string, slotStart: number, slotEnd: number) => {
    const slots = byDate.get(day) || [];
    return slots.some((s) => s.startMinutes < slotEnd && s.endMinutes > slotStart);
  };

  const isSelectedSlot = (day: string, slotStart: number) => {
    return day === selectedDate && selectedMinutes === slotStart;
  };

  const dayStart = openingTime ? parseTime(openingTime) : HOUR_START * 60;
  const rawDayEnd = closingTime ? parseTime(closingTime) : HOUR_END * 60;
  const dayEnd = rawDayEnd > dayStart ? rawDayEnd : HOUR_END * 60;
  const allSlots = useMemo(
    () =>
      Array.from(
        { length: Math.max(0, Math.floor((dayEnd - dayStart) / 30)) },
        (_, i) => dayStart + i * 30,
      ),
    [dayStart, dayEnd],
  );

  const visibleSlots = useMemo(() => {
    if (period === 'morning') return allSlots.filter((m) => m < 12 * 60);
    if (period === 'afternoon') return allSlots.filter((m) => m >= 12 * 60 && m < 18 * 60);
    if (period === 'night') return allSlots.filter((m) => m >= 18 * 60);
    return allSlots;
  }, [allSlots, period]);

  const selectedDay = selectedDate || format(new Date(), 'yyyy-MM-dd');
  // No mobile, prioriza horários noturnos/populares (18h+) antes dos da madrugada
  const quickFreeSlots = useMemo(() => {
    const free = allSlots.filter(
      (slotStart) => !isSlotOccupied(selectedDay, slotStart, slotStart + DEFAULT_GAME_DURATION_MINUTES),
    );
    const evening = free.filter((m) => m >= 18 * 60 && m % 60 === 0);
    const afternoon = free.filter((m) => m >= 14 * 60 && m < 18 * 60 && m % 60 === 0);
    const prioritized = [...evening, ...afternoon, ...free];
    const unique: number[] = [];
    for (const slot of prioritized) {
      if (!unique.includes(slot)) unique.push(slot);
      if (unique.length >= 8) break;
    }
    return unique.sort((a, b) => a - b).map(formatTimeLabel);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [allSlots, selectedDay, byDate]);

  if (!fieldId) {
    return null;
  }

  if (loading) {
    return (
      <Box>
        <Typography variant="caption" color="text.secondary" gutterBottom sx={{ display: 'block' }}>
          Disponibilidade do campo
        </Typography>
        <Skeleton variant="rounded" height={isMobile ? 104 : 200} sx={{ borderRadius: 2.5 }} />
      </Box>
    );
  }

  if (error) {
    return (
      <Box>
        <Typography variant="caption" color="text.secondary" gutterBottom sx={{ display: 'block' }}>
          Disponibilidade do campo
        </Typography>
        <Alert severity="error" icon={false} sx={{ borderRadius: 2 }}>
          {error}
        </Alert>
      </Box>
    );
  }

  const renderTimelineGrid = () => (
    <>
      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 1, mb: 1 }}>
        <ToggleButtonGroup
          size="small"
          exclusive
          value={period}
          onChange={(_, next: TimePeriod | null) => {
            if (next) setPeriod(next);
          }}
          aria-label={t('a11y.filterAvailabilityPeriod')}
          sx={{
            '& .MuiToggleButton-root': {
              textTransform: 'none',
              px: 1.25,
              py: 0.35,
              fontSize: '0.75rem',
              fontWeight: 600,
            },
          }}
        >
          <ToggleButton value="all">Todos</ToggleButton>
          <ToggleButton value="night">Noite (18h+)</ToggleButton>
          <ToggleButton value="afternoon">Tarde</ToggleButton>
          <ToggleButton value="morning">Manhã</ToggleButton>
        </ToggleButtonGroup>

        <Box sx={{ display: 'flex', gap: 1.25, flexWrap: 'wrap' }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <Box sx={{ width: 10, height: 10, borderRadius: '50%', bgcolor: 'success.main' }} />
            <Typography variant="caption" color="text.secondary">Livre</Typography>
          </Box>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <Box sx={{ width: 10, height: 10, borderRadius: '50%', bgcolor: 'error.main', opacity: 0.65 }} />
            <Typography variant="caption" color="text.secondary">Ocupado</Typography>
          </Box>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <Box sx={{ width: 10, height: 10, borderRadius: '50%', bgcolor: 'primary.main' }} />
            <Typography variant="caption" color="text.secondary">Selecionado</Typography>
          </Box>
        </Box>
      </Box>

      <Box
        sx={{
          overflowX: 'auto',
          overflowY: 'auto',
          maxHeight: 320,
          pb: 0.5,
          pr: 0.5,
          WebkitOverflowScrolling: 'touch',
        }}
      >
        <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(7, minmax(92px, 1fr))', gap: 1, minWidth: 670 }}>
          {days.map((day) => {
            const dayStr = format(day, 'yyyy-MM-dd');
            const isToday = isSameDay(day, new Date());
            const isDaySelected = dayStr === selectedDate;
            const dayName = format(day, 'EEE', { locale: ptBR });
            const dayNum = format(day, 'dd/MM');

            return (
              <Paper
                key={dayStr}
                variant="outlined"
                sx={{
                  px: 0.75,
                  py: 0.75,
                  borderRadius: 2.5,
                  borderColor: isDaySelected ? 'primary.main' : 'divider',
                  bgcolor: isDaySelected
                    ? alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.14 : 0.06)
                    : isToday
                      ? alpha(theme.palette.primary.main, 0.03)
                      : 'background.paper',
                }}
              >
                <Typography
                  variant="caption"
                  fontWeight={isDaySelected || isToday ? 800 : 600}
                  color={isDaySelected ? 'primary.main' : 'text.primary'}
                  align="center"
                  display="block"
                  noWrap
                  sx={{ textTransform: 'capitalize', pb: 0.5, borderBottom: 1, borderColor: 'divider', mb: 0.75 }}
                >
                  {dayName} {dayNum}
                </Typography>
                <Box sx={{ display: 'flex', flexDirection: 'column', gap: 0.5 }}>
                  {visibleSlots.map((slotStart) => {
                    const slotEnd = slotStart + DEFAULT_GAME_DURATION_MINUTES;
                    const occupied = isSlotOccupied(dayStr, slotStart, slotEnd);
                    const selected = isSelectedSlot(dayStr, slotStart);
                    const label = formatTimeLabel(slotStart);

                    return (
                      <Box
                        key={slotStart}
                        component="button"
                        type="button"
                        disabled={occupied}
                        aria-pressed={selected}
                        aria-label={occupied ? `Ocupado ${label}` : `Livre ${label}`}
                        title={occupied ? `Ocupado ${label}` : `Livre ${label}`}
                        onClick={() => {
                          if (!occupied) {
                            onSlotSelect(dayStr, label);
                          }
                        }}
                        sx={{
                          minHeight: 30,
                          width: '100%',
                          px: 0.75,
                          py: 0.25,
                          borderRadius: 1.5,
                          border: 1,
                          fontFamily: 'inherit',
                          fontSize: '0.74rem',
                          fontWeight: selected ? 800 : 600,
                          fontVariantNumeric: 'tabular-nums',
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          cursor: occupied ? 'not-allowed' : 'pointer',
                          transition: 'all 0.15s ease',
                          ...(selected
                            ? {
                                bgcolor: 'primary.main',
                                color: 'primary.contrastText',
                                borderColor: 'primary.dark',
                              }
                            : occupied
                              ? {
                                  bgcolor: alpha(theme.palette.error.main, theme.palette.mode === 'dark' ? 0.16 : 0.08),
                                  color: 'text.disabled',
                                  borderColor: alpha(theme.palette.error.main, 0.25),
                                  textDecoration: 'line-through',
                                }
                              : {
                                  bgcolor: alpha(theme.palette.success.main, theme.palette.mode === 'dark' ? 0.14 : 0.08),
                                  color: theme.palette.mode === 'dark' ? 'success.light' : 'success.dark',
                                  borderColor: alpha(theme.palette.success.main, 0.28),
                                  '&:hover': {
                                    bgcolor: alpha(theme.palette.success.main, 0.18),
                                    borderColor: 'success.main',
                                  },
                                }),
                        }}
                      >
                        {label}
                      </Box>
                    );
                  })}
                </Box>
              </Paper>
            );
          })}
        </Box>
      </Box>
    </>
  );

  if (isMobile) {
    const selectedDayLabel = selectedDate
      ? format(new Date(`${selectedDate}T12:00:00`), 'EEE dd/MM', { locale: ptBR })
      : 'hoje';

    return (
      <Paper
        variant="outlined"
        sx={{
          p: 1.5,
          borderRadius: 3,
          borderColor: 'divider',
          bgcolor: theme.palette.mode === 'dark' ? alpha(theme.palette.common.white, 0.03) : theme.palette.surfaceContainerLow,
        }}
      >
        <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 1, alignItems: 'center' }}>
          <Box>
            <Typography variant="caption" color="text.secondary" sx={{ display: 'block', lineHeight: 1.2 }}>
              Agenda da quadra
            </Typography>
            <Typography variant="body2" fontWeight={700} sx={{ textTransform: 'capitalize' }}>
              Livres em {selectedDayLabel}
            </Typography>
          </Box>
          <Button
            size="small"
            variant="outlined"
            onClick={() => setExpanded((prev) => !prev)}
            sx={{ whiteSpace: 'nowrap', borderRadius: 999, minHeight: 34 }}
          >
            {expanded ? 'Ocultar' : '7 dias'}
          </Button>
        </Box>

        {/* Seletor rápido de dia no mobile */}
        <Box sx={{ display: 'flex', gap: 0.5, overflowX: 'auto', pt: 1, pb: 0.5, WebkitOverflowScrolling: 'touch' }}>
          {days.map((day) => {
            const dayStr = format(day, 'yyyy-MM-dd');
            const active = dayStr === selectedDay;
            return (
              <Chip
                key={dayStr}
                size="small"
                label={`${format(day, 'EEE', { locale: ptBR })} ${format(day, 'dd')}`}
                color={active ? 'primary' : 'default'}
                variant={active ? 'filled' : 'outlined'}
                onClick={() => onSlotSelect(dayStr, selectedTime || quickFreeSlots[0] || '19:00')}
                sx={{ flex: '0 0 auto', textTransform: 'capitalize', fontWeight: active ? 700 : 500 }}
              />
            );
          })}
        </Box>

        {quickFreeSlots.length > 0 ? (
          <Box sx={{ display: 'flex', gap: 0.75, overflowX: 'auto', pt: 0.75, pb: 0.25, WebkitOverflowScrolling: 'touch' }}>
            {quickFreeSlots.map((time) => {
              const active = selectedDate === selectedDay && selectedTime === time;
              return (
                <Chip
                  key={time}
                  size="small"
                  label={time}
                  color={active ? 'primary' : 'success'}
                  variant={active ? 'filled' : 'outlined'}
                  onClick={() => onSlotSelect(selectedDay, time)}
                  sx={{ flex: '0 0 auto', fontWeight: 700, fontVariantNumeric: 'tabular-nums' }}
                />
              );
            })}
          </Box>
        ) : (
          <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 1 }}>
            Sem janelas livres rápidas neste dia. Abra o mapa de 7 dias para procurar outro horário.
          </Typography>
        )}

        <Collapse in={expanded} unmountOnExit>
          <Box sx={{ mt: 1.5 }}>
            {renderTimelineGrid()}
          </Box>
        </Collapse>
      </Paper>
    );
  }

  return (
    <Box>
      <Typography variant="caption" color="text.secondary" fontWeight={600} gutterBottom sx={{ display: 'block' }}>
        Disponibilidade do campo (próximos 7 dias)
      </Typography>
      {renderTimelineGrid()}
    </Box>
  );
};

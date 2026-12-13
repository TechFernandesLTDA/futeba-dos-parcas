import React from 'react';
import {
  Box,
  ButtonBase,
  Card,
  CardContent,
  CircularProgress,
  Divider,
  Typography,
} from '@mui/material';
import { alpha } from '@mui/material/styles';
import {
  CheckCircle as CheckCircleIcon,
  EventAvailable as EventAvailableIcon,
  Groups as GroupsIcon,
  Paid as PaidIcon,
  Place as PlaceIcon,
  RadioButtonUnchecked as RadioButtonUncheckedIcon,
  SportsSoccer as SportsSoccerIcon,
  Tune as TuneIcon,
} from '@mui/icons-material';
import { currencyFormatter, GameFormData } from './createGameTypes';

export interface RequiredChecklistItem {
  id?: string;
  label: string;
  done: boolean;
}

export interface CreateGameSummaryProps {
  formData: GameFormData;
  selectedDateLabel: string;
  selectedTimeLabel: string;
  recurrenceLabel: string;
  requiredChecklist: RequiredChecklistItem[];
  completedRequired: number;
  completionPercent: number;
  onJumpToSection?: (sectionId: string) => void;
}

export const CreateGameSummary: React.FC<CreateGameSummaryProps> = ({
  formData,
  selectedDateLabel,
  selectedTimeLabel,
  recurrenceLabel,
  requiredChecklist,
  completedRequired,
  completionPercent,
  onJumpToSection,
}) => {
  return (
    <Card
      variant="outlined"
      sx={(theme) => ({
        position: { lg: 'sticky' },
        top: { lg: 84 },
        borderRadius: 3.5,
        borderColor: alpha(theme.palette.primary.main, 0.22),
        boxShadow: theme.shadowsCustom?.cardPremium ?? theme.shadows[2],
        overflow: 'hidden',
      })}
    >
      <CardContent sx={{ p: { xs: 2, md: 2.5 } }}>
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 2 }}>
          <Box
            sx={(theme) => ({
              width: 44,
              height: 44,
              borderRadius: 2.5,
              display: 'grid',
              placeItems: 'center',
              color: 'primary.main',
              bgcolor: alpha(theme.palette.primary.main, 0.12),
              flexShrink: 0,
            })}
          >
            <SportsSoccerIcon />
          </Box>
          <Box sx={{ flex: 1, minWidth: 0 }}>
            <Typography variant="subtitle1" fontWeight={800}>
              Resumo do jogo
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {completedRequired}/{requiredChecklist.length} essenciais prontos
            </Typography>
          </Box>
          <Box sx={{ position: 'relative', display: 'inline-flex', alignItems: 'center', justifyContent: 'center' }}>
            <CircularProgress
              variant="determinate"
              value={completionPercent}
              size={48}
              thickness={5}
              color={completionPercent === 100 ? 'success' : 'primary'}
              aria-label={`Progresso do formulário: ${completionPercent}%`}
            />
            <Typography
              variant="caption"
              fontWeight={800}
              sx={{ position: 'absolute', fontSize: '0.68rem', fontVariantNumeric: 'tabular-nums' }}
            >
              {completionPercent}%
            </Typography>
          </Box>
        </Box>

        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.25 }}>
          {[
            { icon: <GroupsIcon fontSize="small" />, label: 'Grupo', value: formData.groupName || 'Selecione o grupo' },
            { icon: <PlaceIcon fontSize="small" />, label: 'Local', value: formData.fieldName || formData.locationName || 'Ainda não definido' },
            { icon: <EventAvailableIcon fontSize="small" />, label: 'Agenda', value: `${selectedDateLabel} · ${selectedTimeLabel}` },
            { icon: <SportsSoccerIcon fontSize="small" />, label: 'Elenco', value: `${formData.maxPlayers} jogadores · ${formData.maxGoalkeepers} goleiros` },
            { icon: <PaidIcon fontSize="small" />, label: 'Valor', value: formData.totalCost > 0 ? `${currencyFormatter.format(formData.dailyPrice)} por jogador` : 'Sem cobrança definida' },
            { icon: <TuneIcon fontSize="small" />, label: 'Ritmo', value: recurrenceLabel },
          ].map((row) => (
            <Box key={row.label} sx={{ display: 'flex', gap: 1, alignItems: 'flex-start' }}>
              <Box sx={{ color: 'text.secondary', mt: 0.25, flexShrink: 0 }}>{row.icon}</Box>
              <Box sx={{ minWidth: 0 }}>
                <Typography variant="caption" color="text.secondary" sx={{ display: 'block', lineHeight: 1.2 }}>
                  {row.label}
                </Typography>
                <Typography variant="body2" fontWeight={700} noWrap>
                  {row.value}
                </Typography>
              </Box>
            </Box>
          ))}
        </Box>

        <Divider sx={{ my: 2 }} />

        <Typography variant="caption" color="text.secondary" fontWeight={600} sx={{ display: 'block', mb: 1 }}>
          Checklist antes de chamar a galera
        </Typography>
        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 0.5 }}>
          {requiredChecklist.map((item) => {
            const content = (
              <>
                {item.done ? (
                  <CheckCircleIcon color="success" fontSize="small" />
                ) : (
                  <RadioButtonUncheckedIcon color="warning" fontSize="small" />
                )}
                <Typography
                  variant="body2"
                  fontWeight={item.done ? 500 : 600}
                  color={item.done ? 'text.primary' : 'text.secondary'}
                >
                  {item.label}
                </Typography>
              </>
            );

            if (item.id && onJumpToSection) {
              return (
                <ButtonBase
                  key={item.label}
                  onClick={() => onJumpToSection(item.id!)}
                  sx={(theme) => ({
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'flex-start',
                    gap: 1,
                    width: '100%',
                    px: 1,
                    py: 0.5,
                    borderRadius: 2,
                    textAlign: 'left',
                    '&:hover': { bgcolor: alpha(theme.palette.primary.main, 0.06) },
                  })}
                >
                  {content}
                </ButtonBase>
              );
            }

            return (
              <Box key={item.label} sx={{ display: 'flex', alignItems: 'center', gap: 1, py: 0.35 }}>
                {content}
              </Box>
            );
          })}
        </Box>
      </CardContent>
    </Card>
  );
};

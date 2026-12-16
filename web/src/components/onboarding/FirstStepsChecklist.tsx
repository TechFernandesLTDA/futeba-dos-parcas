/**
 * FirstStepsChecklist — Card de Primeiros Passos exibido na HomeTab.
 *
 * Os passos são derivados de dados de domínio existentes — NÃO são checkboxes manuais.
 * Spec: feat-2026-05-16-modern-onboarding-tour §2.3
 *
 * Acessibilidade: aria-labels, contraste adequado, links semânticos.
 */
import React, { useMemo, useState } from 'react';
import {
  Box,
  Card,
  CardContent,
  Collapse,
  IconButton,
  LinearProgress,
  Stack,
  Typography,
  Button,
  alpha,
  useTheme,
} from '@mui/material';
import {
  CheckCircle as CheckCircleIcon,
  RadioButtonUnchecked as UncheckedIcon,
  Close as CloseIcon,
  ExpandMore as ExpandMoreIcon,
  ExpandLess as ExpandLessIcon,
} from '@mui/icons-material';
import { useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';

export type OnboardingStepId =
  | 'complete_profile'
  | 'join_or_create_group'
  | 'confirm_presence'
  | 'play_first_game'
  | 'configure_group'
  | 'invite_players'
  | 'reach_min_members'
  | 'create_first_game'
  | 'open_cashbox';

export interface ChecklistStep {
  id: OnboardingStepId;
  label: string;
  subtitle: string;
  actionLabel: string;
  navigateTo: string;
  onAction?: () => void;
  completed: boolean;
}

interface FirstStepsChecklistProps {
  steps: ChecklistStep[];
  visible: boolean;
  onDismiss: () => void;
  title?: string;
  progressLabel?: string;
  /** Max incomplete items shown before truncation (default: all). */
  maxIncomplete?: number;
  /** Max TOTAL items shown (completed + pending). Default: no total cap. */
  maxVisible?: number;
}

export const FirstStepsChecklist = React.memo(function FirstStepsChecklist({
  steps,
  visible,
  onDismiss,
  title,
  progressLabel,
  maxIncomplete,
  maxVisible,
}: FirstStepsChecklistProps) {
  const { t } = useTranslation();
  const theme = useTheme();
  const navigate = useNavigate();
  const [expanded, setExpanded] = useState(false);

  const { completedCount, progress, nextStepId, visibleSteps, hiddenSteps, truncated } = useMemo(() => {
    const incomplete: ChecklistStep[] = [];
    const completed: ChecklistStep[] = [];
    for (const s of steps) {
      if (s.completed) completed.push(s);
      else incomplete.push(s);
    }

    const doneCount = completed.length;
    const ratio = steps.length > 0 ? doneCount / steps.length : 0;
    const nextId = incomplete[0]?.id;

    const incompleteLimit = maxIncomplete ?? steps.length;
    const totalLimit = maxVisible !== undefined ? Math.max(0, maxVisible) : Number.POSITIVE_INFINITY;

    const visibleIncompleteLimit = Math.min(incompleteLimit, totalLimit);
    const visibleIncomplete = incomplete.slice(0, visibleIncompleteLimit);
    const hiddenSteps = incomplete.slice(visibleIncompleteLimit);

    // Fill remaining budget with the most recently completed steps (tail of the array)
    const remainingBudget = Number.isFinite(totalLimit)
      ? Math.max(0, totalLimit - visibleIncomplete.length)
      : completed.length;
    const visibleCompleted = remainingBudget > 0 ? completed.slice(-remainingBudget) : [];

    const visibleSet = new Set<ChecklistStep>([...visibleIncomplete, ...visibleCompleted]);
    return {
      completedCount: doneCount,
      progress: ratio,
      nextStepId: nextId,
      visibleSteps: steps.filter((step) => visibleSet.has(step)),
      hiddenSteps,
      truncated: hiddenSteps.length > 0,
    };
  }, [maxIncomplete, maxVisible, steps]);

  const handleStepAction = (step: ChecklistStep) => {
    if (step.onAction) {
      step.onAction();
      return;
    }
    navigate(step.navigateTo);
  };

  return (
    <Collapse in={visible} unmountOnExit>
      <Card
        sx={{
          mb: 3,
          bgcolor: alpha(theme.palette.primary.main, 0.06),
          border: `1px solid ${alpha(theme.palette.primary.main, 0.2)}`,
          borderRadius: 3,
        }}
      >
        <CardContent>
          {/* Cabeçalho */}
          <Stack direction="row" justifyContent="space-between" alignItems="flex-start" mb={1}>
            <Box>
              <Typography variant="subtitle1" fontWeight={700}>
                {title || t('onboarding.firstStepsTitle')}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                {progressLabel || t('onboarding.checklistProgress', { completed: completedCount, total: steps.length })}
              </Typography>
            </Box>
            <IconButton
              size="small"
              onClick={onDismiss}
              aria-label={t('a11y.closeFirstStepsChecklist')}
              sx={{ mt: -0.5, mr: -0.5 }}
            >
              <CloseIcon fontSize="small" />
            </IconButton>
          </Stack>

          {/* Barra de progresso */}
          <LinearProgress
            variant="determinate"
            value={progress * 100}
            aria-label={`${completedCount} de ${steps.length} passos concluídos`}
            sx={{
              mb: 2,
              height: 6,
              borderRadius: 3,
              bgcolor: alpha(theme.palette.primary.main, 0.12),
              '& .MuiLinearProgress-bar': {
                borderRadius: 3,
              },
            }}
          />

          {/* Lista de passos */}
          <Stack spacing={1.5}>
            {visibleSteps.map(step => (
              <Stack
                key={step.id}
                direction="row"
                alignItems="center"
                spacing={1.5}
                sx={{
                  p: 1.25,
                  borderRadius: 2,
                  border: '1px solid',
                  borderColor: step.id === nextStepId ? 'primary.main' : 'divider',
                  bgcolor: step.id === nextStepId
                    ? alpha(theme.palette.primary.main, 0.08)
                    : 'background.paper',
                }}
              >
                {step.completed ? (
                  <CheckCircleIcon
                    fontSize="small"
                    sx={{ color: 'primary.main', flexShrink: 0 }}
                    aria-label={t('a11y.completed')}
                  />
                ) : (
                  <UncheckedIcon
                    fontSize="small"
                    sx={{ color: 'text.disabled', flexShrink: 0 }}
                    aria-label={t('a11y.pending')}
                  />
                )}

                <Box sx={{ flex: 1, minWidth: 0 }}>
                  <Typography
                    variant="body2"
                    sx={{
                      fontWeight: step.completed ? 400 : 600,
                      color: step.completed ? 'text.disabled' : 'text.primary',
                      textDecoration: step.completed ? 'line-through' : 'none',
                    }}
                  >
                    {step.label}
                  </Typography>
                  {!step.completed && (
                    <Typography variant="caption" color="text.secondary">
                      {step.subtitle}
                    </Typography>
                  )}
                </Box>

                {!step.completed && (
                  <Button
                    size="small"
                    variant={step.id === nextStepId ? 'contained' : 'outlined'}
                    onClick={() => handleStepAction(step)}
                    aria-label={step.actionLabel}
                    sx={{ flexShrink: 0, minHeight: 36 }}
                  >
                    {step.actionLabel}
                  </Button>
                )}
              </Stack>
            ))}

            {truncated && (
              <>
                <Collapse in={expanded}>
                  <Stack spacing={1.5}>
                    {hiddenSteps.map(step => (
                      <Stack
                        key={step.id}
                        direction="row"
                        alignItems="center"
                        spacing={1.5}
                        sx={{
                          p: 1.25,
                          borderRadius: 2,
                          border: '1px solid',
                          borderColor: 'divider',
                          bgcolor: 'background.paper',
                        }}
                      >
                        <UncheckedIcon
                          fontSize="small"
                          sx={{ color: 'text.disabled', flexShrink: 0 }}
                          aria-label={t('a11y.pending')}
                        />
                        <Box sx={{ flex: 1, minWidth: 0 }}>
                          <Typography variant="body2" fontWeight={600}>
                            {step.label}
                          </Typography>
                          <Typography variant="caption" color="text.secondary">
                            {step.subtitle}
                          </Typography>
                        </Box>
                        <Button
                          size="small"
                          variant="outlined"
                          onClick={() => handleStepAction(step)}
                          aria-label={step.actionLabel}
                          sx={{ flexShrink: 0, minHeight: 36 }}
                        >
                          {step.actionLabel}
                        </Button>
                      </Stack>
                    ))}
                  </Stack>
                </Collapse>
                <Button
                  size="small"
                  variant="text"
                  onClick={() => setExpanded(!expanded)}
                  endIcon={expanded ? <ExpandLessIcon fontSize="small" /> : <ExpandMoreIcon fontSize="small" />}
                  sx={{ alignSelf: 'center', fontSize: '0.75rem' }}
                >
                  {expanded ? t('onboarding.showLess') : t('onboarding.showAllSteps', { count: hiddenSteps.length })}
                </Button>
              </>
            )}
          </Stack>
        </CardContent>
      </Card>
    </Collapse>
  );
});

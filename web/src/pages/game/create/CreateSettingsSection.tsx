import React from 'react';
import {
  Box,
  Card,
  Checkbox,
  Chip,
  FormControl,
  FormControlLabel,
  FormHelperText,
  FormLabel,
  Radio,
  RadioGroup,
  Switch,
  TextField,
  Typography,
  alpha,
} from '@mui/material';
import { useTranslation } from 'react-i18next';
import {
  FieldType,
  GameGender,
  GameVisibility,
  GAME_GENDER_LABELS,
  FIELD_TYPE_LABELS,
} from '../../../types/game';
import { GAME_VALIDATION } from '../../../utils/validationConstants';
import {
  GameFormData,
  NumericField,
  RECURRENCE_HARD_CAP,
} from './createGameTypes';

export interface CreateSettingsSectionProps {
  formData: GameFormData;
  formErrors: Record<string, string>;
  numericDrafts: Record<NumericField, string>;
  activeNumericFieldRef: React.MutableRefObject<NumericField | null>;
  handleInputChange: (field: string, val: unknown) => void;
  handleNumericDraftChange: (field: NumericField, raw: string, parser: (v: string) => number | null) => void;
  handleNumericDraftBlur: (field: NumericField) => void;
  parseIntegerDraft: (v: string) => number | null;
}

const FREQUENCY_OPTIONS: Array<{ value: 'weekly' | 'biweekly' | 'monthly'; labelKey: string }> = [
  { value: 'weekly', labelKey: 'games.create.frequencyWeekly' },
  { value: 'biweekly', labelKey: 'games.create.frequencyBiweekly' },
  { value: 'monthly', labelKey: 'games.create.frequencyMonthly' },
];

export const CreateSettingsSection: React.FC<CreateSettingsSectionProps> = ({
  formData,
  formErrors,
  numericDrafts,
  activeNumericFieldRef,
  handleInputChange,
  handleNumericDraftChange,
  handleNumericDraftBlur,
  parseIntegerDraft,
}) => {
  const { t } = useTranslation();

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
      {/* Tipo de campo — seleção visual rápida (2–5 opções visíveis, zero-click scanning) */}
      <FormControl component="fieldset">
        <FormLabel component="legend" sx={{ fontSize: '0.8rem', fontWeight: 700, mb: 1 }}>
          {t('games.create.fieldTypeLabel')}
        </FormLabel>
        <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap' }}>
          {(Object.entries(FIELD_TYPE_LABELS) as [FieldType, string][]).map(([value, label]) => {
            const selected = formData.fieldType === value;
            return (
              <Chip
                key={value}
                label={label}
                clickable
                onClick={() => handleInputChange('fieldType', value)}
                color={selected ? 'primary' : 'default'}
                variant={selected ? 'filled' : 'outlined'}
                aria-pressed={selected}
                sx={{
                  minHeight: 38,
                  borderRadius: 999,
                  fontWeight: selected ? 700 : 500,
                  px: 0.5,
                }}
              />
            );
          })}
        </Box>
      </FormControl>

      {/* Gênero — seleção visual rápida */}
      <FormControl component="fieldset">
        <FormLabel component="legend" sx={{ fontSize: '0.8rem', fontWeight: 700, mb: 1 }}>
          {t('games.create.gender')}
        </FormLabel>
        <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap' }}>
          {(Object.entries(GAME_GENDER_LABELS) as [GameGender, string][]).map(([value, label]) => {
            const selected = formData.gender === value;
            return (
              <Chip
                key={value}
                label={label}
                clickable
                onClick={() => handleInputChange('gender', value)}
                color={selected ? 'primary' : 'default'}
                variant={selected ? 'filled' : 'outlined'}
                aria-pressed={selected}
                sx={{
                  minHeight: 38,
                  borderRadius: 999,
                  fontWeight: selected ? 700 : 500,
                  px: 0.5,
                }}
              />
            );
          })}
        </Box>
      </FormControl>

      {/* Jogadores, Goleiros e Times em grade responsiva */}
      <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr 1fr', sm: 'repeat(3, minmax(0, 1fr))' }, gap: 1.5 }}>
        <TextField
          label={t('games.create.maxPlayers')}
          type="number"
          value={numericDrafts.maxPlayers}
          onFocus={() => { activeNumericFieldRef.current = 'maxPlayers'; }}
          onBlur={() => handleNumericDraftBlur('maxPlayers')}
          onChange={(e) => handleNumericDraftChange('maxPlayers', e.target.value, parseIntegerDraft)}
          error={!!formErrors.maxPlayers}
          helperText={formErrors.maxPlayers || t('games.create.maxPlayersHelp', {
            min: GAME_VALIDATION.MIN_PLAYERS,
            max: GAME_VALIDATION.MAX_PLAYERS,
          })}
          fullWidth
          placeholder="14"
          inputProps={{ min: GAME_VALIDATION.MIN_PLAYERS, max: GAME_VALIDATION.MAX_PLAYERS, inputMode: 'numeric' }}
        />
        <TextField
          label={t('games.create.maxGoalkeepers')}
          type="number"
          value={numericDrafts.maxGoalkeepers}
          onFocus={() => { activeNumericFieldRef.current = 'maxGoalkeepers'; }}
          onBlur={() => handleNumericDraftBlur('maxGoalkeepers')}
          onChange={(e) => handleNumericDraftChange('maxGoalkeepers', e.target.value, parseIntegerDraft)}
          error={!!formErrors.maxGoalkeepers}
          helperText={formErrors.maxGoalkeepers || t('games.create.maxGoalkeepersHelp', {
            min: GAME_VALIDATION.MIN_GOALKEEPERS,
            max: GAME_VALIDATION.MAX_GOALKEEPERS,
          })}
          fullWidth
          placeholder="2"
          inputProps={{ min: GAME_VALIDATION.MIN_GOALKEEPERS, max: GAME_VALIDATION.MAX_GOALKEEPERS, inputMode: 'numeric' }}
        />
        <TextField
          label={t('games.create.numberOfTeams')}
          type="number"
          value={numericDrafts.numberOfTeams}
          onFocus={() => { activeNumericFieldRef.current = 'numberOfTeams'; }}
          onBlur={() => handleNumericDraftBlur('numberOfTeams')}
          onChange={(e) => handleNumericDraftChange('numberOfTeams', e.target.value, parseIntegerDraft)}
          error={!!formErrors.numberOfTeams}
          helperText={formErrors.numberOfTeams || t('games.create.numberOfTeamsHelp', {
            min: GAME_VALIDATION.MIN_TEAMS,
            max: GAME_VALIDATION.MAX_TEAMS,
          })}
          fullWidth
          placeholder="2"
          inputProps={{ min: GAME_VALIDATION.MIN_TEAMS, max: GAME_VALIDATION.MAX_TEAMS, inputMode: 'numeric' }}
          sx={{ gridColumn: { xs: 'span 2', sm: 'auto' } }}
        />
      </Box>

      {/* Visibilidade */}
      <FormControl component="fieldset" error={!!formErrors.visibility}>
        <FormLabel component="legend" sx={{ fontSize: '0.8rem', fontWeight: 700, mb: 0.75 }}>
          {t('games.create.visibility')}
        </FormLabel>
        <RadioGroup
          value={formData.visibility}
          onChange={(e) => handleInputChange('visibility', e.target.value as GameVisibility)}
          sx={{ gap: 0.75 }}
        >
          {[
            { value: 'GROUP_ONLY', label: t('games.create.visibilityGroupOnly') },
            { value: 'PUBLIC_CLOSED', label: t('games.create.visibilityPublicClosed') },
            { value: 'PUBLIC_OPEN', label: t('games.create.visibilityPublicOpen') },
          ].map((option) => {
            const active = formData.visibility === option.value;
            return (
              <Box
                key={option.value}
                sx={(theme) => ({
                  borderRadius: 2.5,
                  border: 1,
                  borderColor: active ? 'primary.main' : alpha(theme.palette.divider, 0.9),
                  bgcolor: active
                    ? alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.14 : 0.06)
                    : 'transparent',
                  px: 1.5,
                  py: 0.25,
                })}
              >
                <FormControlLabel
                  value={option.value}
                  control={<Radio size="small" />}
                  label={<Typography variant="body2" fontWeight={active ? 600 : 400}>{option.label}</Typography>}
                  sx={{ width: '100%', m: 0, minHeight: 44 }}
                />
              </Box>
            );
          })}
        </RadioGroup>
        {formErrors.visibility && <FormHelperText>{formErrors.visibility}</FormHelperText>}
      </FormControl>

      {/* Recorrência */}
      <Card
        variant="outlined"
        sx={(theme) => ({
          p: 2,
          borderRadius: 3,
          bgcolor: theme.palette.mode === 'dark' ? alpha(theme.palette.common.white, 0.03) : theme.palette.surfaceContainerLow,
        })}
      >
        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 1.5 }}>
          <Box>
            <Typography variant="body2" fontWeight={700}>{t('games.create.recurrence')}</Typography>
            <Typography variant="caption" color="text.secondary">{t('games.create.recurrenceDesc')}</Typography>
          </Box>
          <Switch
            checked={formData.recurrenceEnabled}
            onChange={(e) => handleInputChange('recurrenceEnabled', e.target.checked)}
            inputProps={{ 'aria-label': t('games.create.recurrence') }}
          />
        </Box>
        {formData.recurrenceEnabled && (
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2, mt: 2 }}>
            <FormControl component="fieldset">
              <FormLabel component="legend" sx={{ fontSize: '0.8rem', fontWeight: 600, mb: 0.75 }}>
                {t('games.create.frequency')}
              </FormLabel>
              <Box sx={{ display: 'flex', gap: 0.75, flexWrap: 'wrap' }}>
                {FREQUENCY_OPTIONS.map((opt) => {
                  const selected = formData.recurrenceType === opt.value;
                  return (
                    <Chip
                      key={opt.value}
                      label={t(opt.labelKey)}
                      clickable
                      onClick={() => handleInputChange('recurrenceType', opt.value)}
                      color={selected ? 'primary' : 'default'}
                      variant={selected ? 'filled' : 'outlined'}
                      aria-pressed={selected}
                      sx={{ minHeight: 36, borderRadius: 999, fontWeight: selected ? 700 : 500 }}
                    />
                  );
                })}
              </Box>
            </FormControl>

            <FormControl component="fieldset">
              <FormLabel component="legend" sx={{ fontSize: '0.8rem', fontWeight: 600 }}>
                {t('games.create.recurrenceEnd')}
              </FormLabel>
              <RadioGroup
                value={formData.recurrenceEndMode}
                onChange={(e) => handleInputChange('recurrenceEndMode', e.target.value as 'forever' | 'count' | 'until')}
              >
                <FormControlLabel value="forever" control={<Radio size="small" />} label={t('games.create.recurrenceEndForever')} />
                <FormControlLabel value="count" control={<Radio size="small" />} label={t('games.create.recurrenceEndCount')} />
                <FormControlLabel value="until" control={<Radio size="small" />} label={t('games.create.recurrenceEndUntil')} />
              </RadioGroup>
            </FormControl>

            {formData.recurrenceEndMode === 'count' && (
              <TextField
                type="number"
                size="small"
                label={t('games.create.recurrenceCountLabel')}
                value={numericDrafts.recurrenceCount}
                onFocus={() => { activeNumericFieldRef.current = 'recurrenceCount'; }}
                onBlur={() => handleNumericDraftBlur('recurrenceCount')}
                onChange={(e) => handleNumericDraftChange('recurrenceCount', e.target.value, parseIntegerDraft)}
                error={!!formErrors.recurrenceCount}
                inputProps={{ min: 2, max: RECURRENCE_HARD_CAP, inputMode: 'numeric' }}
                placeholder="10"
                helperText={formErrors.recurrenceCount || t('games.create.recurrenceCountHelp')}
                fullWidth
              />
            )}

            {formData.recurrenceEndMode === 'until' && (
              <TextField
                type="date"
                size="small"
                label={t('games.create.recurrenceUntilLabel')}
                value={formData.recurrenceEndDate}
                onChange={(e) => handleInputChange('recurrenceEndDate', e.target.value)}
                InputLabelProps={{ shrink: true }}
                inputProps={{ min: formData.date || undefined }}
                fullWidth
              />
            )}
          </Box>
        )}
      </Card>

      {/* Convite automático + Transmissão ao vivo opcional */}
      {formData.groupId && (
        <FormControlLabel
          control={
            <Checkbox
              checked={formData.autoInviteMembers}
              onChange={(e) => handleInputChange('autoInviteMembers', e.target.checked)}
            />
          }
          label={t('games.create.autoInviteMembers') || 'Convidar todos os membros do grupo'}
        />
      )}

      <TextField
        label="URL da Live Stream (YouTube/Twitch)"
        value={formData.streamUrl}
        onChange={(e) => handleInputChange('streamUrl', e.target.value)}
        fullWidth
        size="small"
        placeholder={t('placeholder.enterYoutubeUrl')}
        helperText="Opcional. Cole uma URL do YouTube ou Twitch para transmitir ao vivo."
        inputProps={{ maxLength: 2048, inputMode: 'url', autoCapitalize: 'none', spellCheck: false }}
      />
    </Box>
  );
};

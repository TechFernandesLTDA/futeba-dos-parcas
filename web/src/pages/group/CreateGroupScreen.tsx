import React, { useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  Box,
  Typography,
  TextField,
  Button,
  Card,
  CardContent,
  FormControlLabel,
  Switch,
  Alert,
  CircularProgress,
  IconButton,
  Avatar,
  alpha,
} from '@mui/material';
import {
  Add as AddIcon,
  PhotoCamera as CameraIcon,
  Close as CloseIcon,
} from '@mui/icons-material';
import MenuItem from '@mui/material/MenuItem';
import { FormScaffold, AdaptiveFormSheet } from '../../components/layout';
import { useCreateGroup } from '../../hooks/useGroups';
import { GameGender } from '../../types/game';
import { useToast } from '../../contexts/ToastContext';
import { createLogger } from '../../utils/logger';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { validateGroupForm } from '../../utils/groupValidation';
import { useTranslation } from 'react-i18next';

const logger = createLogger('CreateGroupScreen');

const GROUP_PHOTO_MAX_BYTES = 2 * 1024 * 1024;
const GROUP_PHOTO_ACCEPTED_TYPES = ['image/jpeg', 'image/png', 'image/webp'];

export const CreateGroupScreen: React.FC = () => {
  const { t } = useTranslation();
  useDocumentTitle(t('page.title.createGroup'));
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const prefillLocationName = searchParams.get('locationName')?.trim() || '';
  const prefillCity = searchParams.get('city')?.trim() || '';

  const { createGroup, loading, error } = useCreateGroup();
  const { showError } = useToast();

  const [formData, setFormData] = useState<{
    name: string;
    description: string;
    isPublic: boolean;
    defaultGender?: GameGender;
  }>({
    name: prefillLocationName ? `Pelada — ${prefillLocationName}` : '',
    description: prefillLocationName
      ? `Grupo da comunidade na quadra ${prefillLocationName}${prefillCity ? ` (${prefillCity})` : ''}.`
      : '',
    isPublic: false,
    defaultGender: undefined,
  });
  const fileInputRef = useRef<HTMLInputElement>(null);
  const requestCloseRef = useRef<(() => void) | null>(null);
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);
  const [formErrors, setFormErrors] = useState<Record<string, string>>({});
  const isDirty = !!formData.name || !!formData.description || formData.isPublic || !!selectedFile;

  const handleInputChange = <K extends keyof typeof formData>(field: K, value: typeof formData[K]) => {
    setFormData((prev) => ({ ...prev, [field]: value }));
    if (formErrors[field]) {
      setFormErrors((prev) => ({ ...prev, [field]: '' }));
    }
  };

  const validate = (): boolean => {
    const errors = validateGroupForm(formData);
    setFormErrors(errors);
    return Object.keys(errors).length === 0;
  };

  const handlePhotoClick = () => fileInputRef.current?.click();

  const handleClearPhoto = () => {
    if (previewUrl && previewUrl.startsWith('blob:')) {
      URL.revokeObjectURL(previewUrl);
    }
    setSelectedFile(null);
    setPreviewUrl(null);
    if (fileInputRef.current) fileInputRef.current.value = '';
  };

  const handleFileChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;

    if (!GROUP_PHOTO_ACCEPTED_TYPES.includes(file.type)) {
      showError(t('groups.photoInvalidType'));
      return;
    }

    if (file.size > GROUP_PHOTO_MAX_BYTES) {
      showError(t('groups.photoTooLarge'));
      return;
    }

    if (previewUrl && previewUrl.startsWith('blob:')) {
      URL.revokeObjectURL(previewUrl);
    }

    const objectUrl = URL.createObjectURL(file);
    setSelectedFile(file);
    setPreviewUrl(objectUrl);
  };

  useEffect(() => {
    return () => {
      if (previewUrl && previewUrl.startsWith('blob:')) {
        URL.revokeObjectURL(previewUrl);
      }
    };
  }, [previewUrl]);

  const handleSubmit = async () => {
    if (!validate()) return;

    try {
      const groupId = await createGroup(formData, selectedFile);
      navigate(`/group/${groupId}`);
    } catch (err) {
      logger.error('Error creating group:', err);
      showError(t('groups.createError'));
    }
  };

  const handleCancel = () => {
    if (requestCloseRef.current) {
      requestCloseRef.current();
    } else {
      navigate('/?tab=2');
    }
  };

  return (
    <AdaptiveFormSheet closeDestination="/?tab=2" isDirty={isDirty}>
      <FormScaffold
        title={t('groups.createGroup')}
        closeDestination="/?tab=2"
        closeVariant="X"
        isDirty={isDirty}
        loading={loading}
        requestCloseRef={requestCloseRef}
        footer={(
          <>
            <Button
              variant="outlined"
              onClick={handleCancel}
              disabled={loading}
              sx={{ flex: { xs: 1, md: 'none' }, minWidth: { md: 120 }, minHeight: 44, borderRadius: 999, fontWeight: 600 }}
            >
              {t('common.cancel')}
            </Button>
            <Button
              variant="contained"
              onClick={handleSubmit}
              disabled={loading}
              startIcon={loading ? <CircularProgress size={18} color="inherit" /> : <AddIcon />}
              sx={{ flex: { xs: 1, md: 'none' }, minWidth: { md: 170 }, minHeight: 44, borderRadius: 999, px: 3, fontWeight: 700 }}
            >
              {t('groups.createGroup')}
            </Button>
          </>
        )}
      >
        {error && (
          <Alert severity="error" sx={{ mb: 2, borderRadius: 2.5 }} role="alert">
            {error}
          </Alert>
        )}

        <Card sx={{ borderRadius: 3.5 }}>
          <CardContent sx={{ p: { xs: 2, sm: 3 } }}>
            <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
              {/* Identidade & Foto do Grupo */}
              <Box
                sx={(theme) => ({
                  display: 'flex',
                  flexDirection: 'column',
                  alignItems: 'center',
                  gap: 1.25,
                  p: 2.5,
                  borderRadius: 3,
                  bgcolor: theme.palette.mode === 'dark' ? alpha(theme.palette.common.white, 0.03) : theme.palette.surfaceContainerLow,
                })}
              >
                <Box sx={{ position: 'relative' }}>
                  <input
                    type="file"
                    accept={GROUP_PHOTO_ACCEPTED_TYPES.join(',')}
                    ref={fileInputRef}
                    hidden
                    aria-label={t('groups.changePhotoAria')}
                    onChange={handleFileChange}
                  />
                  <Avatar
                    src={previewUrl || undefined}
                    alt={formData.name}
                    sx={{
                      width: 96,
                      height: 96,
                      bgcolor: 'primary.main',
                      fontSize: '2.4rem',
                      fontWeight: 800,
                    }}
                  >
                    {formData.name.charAt(0).toUpperCase() || 'G'}
                  </Avatar>
                  <IconButton
                    sx={{
                      position: 'absolute',
                      bottom: -2,
                      right: -2,
                      bgcolor: 'background.paper',
                      boxShadow: 2,
                      '&:hover': { bgcolor: 'background.paper' },
                    }}
                    size="small"
                    aria-label={t('groups.changePhotoAria')}
                    onClick={handlePhotoClick}
                    disabled={loading}
                  >
                    <CameraIcon fontSize="small" />
                  </IconButton>
                  {previewUrl && (
                    <IconButton
                      sx={{
                        position: 'absolute',
                        top: -4,
                        right: -4,
                        bgcolor: 'background.paper',
                        boxShadow: 1,
                        '&:hover': { bgcolor: 'background.paper' },
                      }}
                      size="small"
                      aria-label={t('common.clear')}
                      onClick={handleClearPhoto}
                      disabled={loading}
                    >
                      <CloseIcon fontSize="small" />
                    </IconButton>
                  )}
                </Box>
                <Typography variant="subtitle1" fontWeight={800} sx={{ textAlign: 'center' }}>
                  {formData.name.trim() || t('groups.groupNamePlaceholder')}
                </Typography>
              </Box>

              <TextField
                label={t('groups.groupNameRequired')}
                value={formData.name}
                onChange={(e) => handleInputChange('name', e.target.value)}
                error={!!formErrors.name}
                helperText={formErrors.name || t('common.charCount', { current: formData.name.length, max: 50 })}
                fullWidth
                required
                placeholder={t('groups.groupNamePlaceholder')}
                inputProps={{ maxLength: 50 }}
              />

              <TextField
                label={t('groups.description')}
                value={formData.description}
                onChange={(e) => handleInputChange('description', e.target.value)}
                error={!!formErrors.description}
                helperText={formErrors.description || t('common.charCount', { current: formData.description.length, max: 500 })}
                fullWidth
                multiline
                rows={4}
                placeholder={t('groups.descriptionPlaceholder')}
                inputProps={{ maxLength: 500 }}
              />

              <Box
                sx={(theme) => ({
                  p: 1.75,
                  borderRadius: 3,
                  border: 1,
                  borderColor: formData.isPublic ? 'primary.main' : alpha(theme.palette.divider, 0.9),
                  bgcolor: formData.isPublic
                    ? alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.14 : 0.05)
                    : 'transparent',
                })}
              >
                <FormControlLabel
                  control={
                    <Switch
                      checked={formData.isPublic}
                      onChange={(e) => handleInputChange('isPublic', e.target.checked)}
                    />
                  }
                  label={
                    <Box>
                      <Typography variant="body1" fontWeight={600}>{t('groups.publicGroup')}</Typography>
                      <Typography variant="caption" color="text.secondary">
                        {t('groups.publicGroupDesc')}
                      </Typography>
                    </Box>
                  }
                  sx={{ m: 0, width: '100%', alignItems: 'flex-start', gap: 1 }}
                />
              </Box>

              <TextField
                select
                label={t('groups.defaultGender')}
                value={formData.defaultGender || ''}
                onChange={(e) =>
                  handleInputChange('defaultGender', (e.target.value as GameGender) || undefined)
                }
                fullWidth
              >
                <MenuItem value="">
                  <em>{t('groups.defaultGenderNone')}</em>
                </MenuItem>
                <MenuItem value="MALE">{t('games.genderFilter.male')}</MenuItem>
                <MenuItem value="FEMALE">{t('games.genderFilter.female')}</MenuItem>
                <MenuItem value="MIXED">{t('games.genderFilter.mixed')}</MenuItem>
              </TextField>

              <Alert severity="info" sx={{ borderRadius: 2.5 }}>
                <Typography variant="body2">
                  {t('groups.ownerInfo')}
                </Typography>
              </Alert>
            </Box>
          </CardContent>
        </Card>
      </FormScaffold>
    </AdaptiveFormSheet>
  );
};

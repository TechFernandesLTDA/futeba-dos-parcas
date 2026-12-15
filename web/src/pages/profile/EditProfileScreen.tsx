import React, { useState, useEffect, useCallback, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Box,
  Typography,
  TextField,
  Button,
  Card,
  CardContent,
  Avatar,
  IconButton,
  MenuItem,
  Alert,
  CircularProgress,
  Slider,
  Tooltip,
  Divider,
  Chip,
  alpha,
  useTheme,
} from '@mui/material';
import {
  PhotoCamera as CameraIcon,
  Info as InfoIcon,
} from '@mui/icons-material';
import { FormScaffold, AdaptiveFormSheet } from '../../components/layout';
import { PageContainer } from '../../components/common/PageContainer';
import { TeamSelector } from '../../components/team/TeamSelector';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import { doc, updateDoc, getDoc } from 'firebase/firestore';
import { db } from '../../services/firebase';
import { updateUserPii } from '../../services/cloudFunctions';
import { snakeToCamel } from '../../utils/firestoreHelpers';
import { useDocumentTitle } from '../../hooks/useDocumentTitle';
import { PreferredPosition, UserGender } from '../../types/user';
import { getFirestoreErrorMessage } from '../../utils/firebaseErrors';
import { createLogger } from '../../utils/logger';
import { useTranslation } from 'react-i18next';
import {
  getProfileAvatarUploadErrorKey,
  uploadProfileAvatar,
  validateProfileAvatar,
} from '../../utils/profileAvatar';
import { STORAGE_IMAGE_ACCEPT } from '../../utils/storageImage';
import { buildPublicProfileUpdate } from './editProfilePayload';

const logger = createLogger('EditProfileScreen');

// Opções de gênero do perfil — alinhadas com enum Android User.Gender
const USER_GENDER_VALUES: UserGender[] = ['MALE', 'FEMALE', 'OTHER', 'NOT_INFORMED'];

const RATING_RATE_LIMIT_MS = 60_000;
const RATING_RATE_LIMIT_KEY = 'rating_last_changed_at';

const POSITION_VALUES: PreferredPosition[] = [
  'GOLEIRO',
  'ZAGUEIRO',
  'LATERAL',
  'VOLANTE',
  'MEIA',
  'ATACANTE',
];

interface UserProfile {
  name: string;
  nickname: string;
  phone: string;
  preferredPosition?: PreferredPosition;
  bio: string;
  favoriteTeam?: string | null;
  strikerRating: number;
  midRating: number;
  defenderRating: number;
  gkRating: number;
  autoStrikerRating: number;
  autoMidRating: number;
  autoDefenderRating: number;
  autoGkRating: number;
  autoRatingSamples: number;
}

// #2276: interface tipada para o doc users lido (substitui Record<string, any>).
// Inclui spellings snake_case acessados como fallback defensivo.
interface RawEditProfileDoc {
  name?: string;
  nickname?: string;
  phone?: string;
  preferredPosition?: PreferredPosition;
  bio?: string;
  favoriteTeam?: string | null;
  strikerRating?: number; striker_rating?: number;
  midRating?: number; mid_rating?: number;
  defenderRating?: number; defender_rating?: number;
  gkRating?: number; gk_rating?: number;
  autoStrikerRating?: number; auto_striker_rating?: number;
  autoMidRating?: number; auto_mid_rating?: number;
  autoDefenderRating?: number; auto_defender_rating?: number;
  autoGkRating?: number; auto_gk_rating?: number;
  autoRatingSamples?: number; auto_rating_samples?: number;
}

export const EditProfileScreen: React.FC = () => {
  const { t } = useTranslation();
  const theme = useTheme();
  useDocumentTitle(t('profile.editTitle'));
  const navigate = useNavigate();
  const { currentUser, updateUserProfile } = useAuth();
  const { showError } = useToast();
  const [initialData, setInitialData] = useState<UserProfile | null>(null);

  // Posições traduzidas — derivadas dentro do componente para usar t()
  const POSITION_LABELS: Record<PreferredPosition, string> = {
    GOLEIRO: t('profile.positionGoalkeeper'),
    ZAGUEIRO: t('profile.positionDefender'),
    LATERAL: t('profile.positionFullback'),
    VOLANTE: t('profile.positionDefMidfielder'),
    MEIA: t('profile.positionMidfielder'),
    ATACANTE: t('profile.positionForward'),
  };

  // Gêneros traduzidos — derivadas dentro do componente para usar t()
  const USER_GENDER_LABELS: Record<UserGender, string> = {
    MALE: t('profile.genderMale'),
    FEMALE: t('profile.genderFemale'),
    OTHER: t('profile.genderOther'),
    NOT_INFORMED: t('profile.genderNotInformed'),
  };


  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState(false);

  const [formData, setFormData] = useState<UserProfile>({
    name: '',
    nickname: '',
    phone: '',
    preferredPosition: undefined,
    bio: '',
    favoriteTeam: null,
    strikerRating: 0,
    midRating: 0,
    defenderRating: 0,
    gkRating: 0,
    autoStrikerRating: 0,
    autoMidRating: 0,
    autoDefenderRating: 0,
    autoGkRating: 0,
    autoRatingSamples: 0,
  });

  const [formErrors, setFormErrors] = useState<Record<string, string>>({});
  // Gênero é PII → lido/escrito em users_private/{uid} separadamente
  const [gender, setGender] = useState<UserGender | ''>('');
  // Snapshot inicial do gênero para o dirty-check (gênero fica fora de
  // initialData/formData por ser PII em coleção separada).
  const [initialGender, setInitialGender] = useState<UserGender | ''>('');
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);
  const previewUrlRef = useRef<string | null>(null);
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const saveLockRef = useRef(false);

  // Sync ref for cleanup (avoids stale closure in unmount effect)
  previewUrlRef.current = previewUrl;

  const handlePhotoClick = () => fileInputRef.current?.click();

  const handleFileChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;

    const validationError = validateProfileAvatar(file);
    if (validationError === 'invalid-type') {
      showError(t('profile.avatarInvalidType'));
      return;
    }
    if (validationError === 'too-large') {
      showError(t('profile.avatarTooLarge'));
      return;
    }

    // Revoga URL anterior pra evitar memory leak
    if (previewUrl && previewUrl.startsWith('blob:')) {
      URL.revokeObjectURL(previewUrl);
    }

    const url = URL.createObjectURL(file);
    setPreviewUrl(url);
    setSelectedFile(file);
  };

  // Cleanup de blob URL ao desmontar
  useEffect(() => {
    return () => {
      const url = previewUrlRef.current;
      if (url && url.startsWith('blob:')) {
        URL.revokeObjectURL(url);
      }
    };
  }, []);

  const loadProfile = useCallback(async (isCancelled?: () => boolean) => {
    if (!currentUser) return;

    setLoading(true);
    try {
      const userDoc = await getDoc(doc(db, 'users', currentUser.uid));
      if (isCancelled?.()) return;
      if (userDoc.exists()) {
        const data = snakeToCamel<RawEditProfileDoc>(userDoc.data());
        const loaded: UserProfile = {
          name: data.name || currentUser.displayName || '',
          nickname: data.nickname || '',
          phone: data.phone || '',
          preferredPosition: data.preferredPosition,
          bio: data.bio || '',
          favoriteTeam: data.favoriteTeam || null,
          strikerRating: data.strikerRating ?? data.striker_rating ?? 0,
          midRating: data.midRating ?? data.mid_rating ?? 0,
          defenderRating: data.defenderRating ?? data.defender_rating ?? 0,
          gkRating: data.gkRating ?? data.gk_rating ?? 0,
          autoStrikerRating: data.autoStrikerRating ?? data.auto_striker_rating ?? 0,
          autoMidRating: data.autoMidRating ?? data.auto_mid_rating ?? 0,
          autoDefenderRating: data.autoDefenderRating ?? data.auto_defender_rating ?? 0,
          autoGkRating: data.autoGkRating ?? data.auto_gk_rating ?? 0,
          autoRatingSamples: data.autoRatingSamples ?? data.auto_rating_samples ?? 0,
        };
        setFormData(loaded);
        setInitialData(loaded);
      }

      // Lê gênero de users_private/{uid} (PII — sem bloquear a tela em caso de negação)
      try {
        const privateDoc = await getDoc(doc(db, 'users_private', currentUser.uid));
        if (isCancelled?.()) return;
        if (privateDoc.exists()) {
          const privateData = snakeToCamel<{ gender?: UserGender }>(privateDoc.data());
          if (privateData.gender) {
            setGender(privateData.gender);
            setInitialGender(privateData.gender);
          }
        }
      } catch (privateErr) {
        logger.debug('users_private leitura negada (não-crítico):', privateErr);
      }
    } catch (err) {
      if (!isCancelled?.()) {
        setError(getFirestoreErrorMessage(err));
      }
    } finally {
      if (!isCancelled?.()) {
        setLoading(false);
      }
    }
  }, [currentUser]);

  useEffect(() => {
    if (!currentUser) return;
    let cancelled = false;
    void loadProfile(() => cancelled);
    return () => {
      cancelled = true;
    };
  }, [currentUser, loadProfile]);

  const handleInputChange = (field: keyof UserProfile, value: unknown) => {
    setFormData((prev) => ({ ...prev, [field]: value }));
    if (formErrors[field]) {
      setFormErrors((prev) => ({ ...prev, [field]: '' }));
    }
  };

  const validate = (): boolean => {
    const errors: Record<string, string> = {};

    if (!formData.name.trim()) {
      errors.name = t('profile.errorNameRequired');
    } else if (formData.name.length < 2) {
      errors.name = t('profile.errorNameMinLength');
    }

    if (formData.nickname && formData.nickname.length > 20) {
      errors.nickname = t('profile.errorNicknameMaxLength');
    }

    setFormErrors(errors);
    return Object.keys(errors).length === 0;
  };

  const handleSave = async () => {
    if (saveLockRef.current || !currentUser) return;
    if (!validate()) return;

    saveLockRef.current = true;
    setSaving(true);
    setError(null);

    const releaseSaveLock = () => {
      saveLockRef.current = false;
      setSaving(false);
    };

    const ratingsChanged =
      initialData &&
      (formData.strikerRating !== initialData.strikerRating ||
        formData.midRating !== initialData.midRating ||
        formData.defenderRating !== initialData.defenderRating ||
        formData.gkRating !== initialData.gkRating);

    if (ratingsChanged) {
      let lastChanged = 0;
      try {
        lastChanged = Number(localStorage.getItem(RATING_RATE_LIMIT_KEY) || 0);
      } catch (error) {
        logger.warn('Failed to read rating rate limit from localStorage:', error);
      }
      if (Date.now() - lastChanged < RATING_RATE_LIMIT_MS) {
        releaseSaveLock();
        showError(t('feedback.profile.ratingCooldown'));
        return;
      }
      try {
        localStorage.setItem(RATING_RATE_LIMIT_KEY, String(Date.now()));
      } catch (error) {
        logger.warn('Failed to save rating rate limit to localStorage:', error);
      }
    }

    // 1) Upload do avatar (se houver arquivo selecionado)
    let uploadedPhotoUrl: string | null = null;
    if (selectedFile) {
      setUploadingAvatar(true);
      try {
        uploadedPhotoUrl = await uploadProfileAvatar(selectedFile, currentUser);
      } catch (err) {
        logger.error('Falha ao enviar foto de perfil:', err);
        const errorMessage = t(getProfileAvatarUploadErrorKey(err));
        setError(errorMessage);
        showError(errorMessage);
        setUploadingAvatar(false);
        releaseSaveLock();
        return;
      }
      setUploadingAvatar(false);
    }

    // 2) Persiste demais campos do perfil no Firestore
    const trimmedName = formData.name.trim();
    if (!trimmedName) {
      showError(t('feedback.profile.nameRequired'));
      releaseSaveLock();
      return;
    }

    try {
      // #2172: Auth primeiro via AuthContext.updateUserProfile (que já tem
      // rollback Auth↔Firestore para name/photo). Antes o Firestore era
      // escrito antes do Auth, sem rollback — Auth falhar deixava inconsistente.
      const profileUpdate: { displayName?: string; photoURL?: string } = {};
      if (trimmedName !== currentUser.displayName) {
        profileUpdate.displayName = trimmedName;
      }
      if (uploadedPhotoUrl) {
        profileUpdate.photoURL = uploadedPhotoUrl;
      }
      if (Object.keys(profileUpdate).length > 0) {
        await updateUserProfile?.(profileUpdate);
      }

      // 3) Persiste demais campos do perfil (somente Firestore) — só executa se
      // o passo de Auth acima teve sucesso, mantendo a consistência.
      await updateDoc(
        doc(db, 'users', currentUser.uid),
        buildPublicProfileUpdate(formData, trimmedName),
      );

      // O perfil público já foi persistido. Se a gravação de PII falhar abaixo,
      // mantemos o dirty guard alinhado com o que realmente ficou salvo.
      setSelectedFile(null);
      setInitialData(formData);

      // Persiste gênero via callable, porque users_private é read-only para
      // clientes nas regras Firestore. Valor vazio limpa o campo no doc privado.
      if (gender !== initialGender) {
        try {
          await updateUserPii({ gender: gender || null });
        } catch (privateErr) {
          logger.error('Falha ao salvar gênero via updateUserPii:', privateErr);
          setError(t('profile.genderSaveError'));
          showError(t('profile.genderSaveError'));
          return;
        }
      }

      setSuccess(true);
      setInitialGender(gender); // idem para o gênero (PII, fora de formData)
      navigate('/?tab=4');
    } catch (err) {
      // FIX 2026-05-20: usar somente Alert (setError) — antes duplicava
      // Alert + Toast com a mesma mensagem (mesmo pattern do #1420).
      logger.error('Falha ao salvar perfil:', err);
      setError(getFirestoreErrorMessage(err, t('profile.editProfileError')));
    } finally {
      releaseSaveLock();
    }
  };

  const handleCancel = () => {
    navigate('/?tab=4');
  };

  if (loading) {
    return (
      <AdaptiveFormSheet closeDestination="/?tab=4" isDirty={false}>
        <FormScaffold
          title={t('profile.editProfile')}
          closeDestination="/?tab=4"
          closeVariant="X"
          loading
        >
          <PageContainer maxWidth="form" sx={{ textAlign: 'center', py: 6 }}>
            <CircularProgress aria-label={t('a11y.loadingEditProfile')} />
            <Typography variant="body2" color="text.secondary" sx={{ mt: 2 }}>
              {t('a11y.loadingEditProfile')}
            </Typography>
          </PageContainer>
        </FormScaffold>
      </AdaptiveFormSheet>
    );
  }

  const isDirty =
    initialData !== null &&
    (formData.name !== initialData.name ||
      formData.nickname !== initialData.nickname ||
      formData.preferredPosition !== initialData.preferredPosition ||
      formData.bio !== initialData.bio ||
      formData.favoriteTeam !== initialData.favoriteTeam ||
      formData.strikerRating !== initialData.strikerRating ||
      formData.midRating !== initialData.midRating ||
      formData.defenderRating !== initialData.defenderRating ||
      formData.gkRating !== initialData.gkRating ||
      gender !== initialGender ||
      selectedFile !== null);

  return (
    <AdaptiveFormSheet closeDestination="/?tab=4" isDirty={isDirty}>
      <FormScaffold
        title={t('profile.editProfile')}
        closeDestination="/?tab=4"
        closeVariant="X"
        isDirty={isDirty}
        loading={saving || uploadingAvatar}
        footer={
          <>
            <Button
              variant="outlined"
              onClick={handleCancel}
              disabled={saving || uploadingAvatar}
              sx={{ minWidth: 112, borderRadius: 999, flex: { xs: 1, md: 'none' } }}
            >
              {t('common.cancel')}
            </Button>
            <Button
              variant="contained"
              onClick={handleSave}
              disabled={saving || uploadingAvatar}
              sx={{ minWidth: 132, borderRadius: 999, flex: { xs: 1, md: 'none' } }}
            >
              {saving || uploadingAvatar ? t('common.saving') : t('common.save')}
            </Button>
          </>
        }
      >
        <Box sx={{ pb: 1 }}>
          {error && (
            <Alert severity="error" sx={{ mb: 2, borderRadius: 2.5 }}>
              {error}
            </Alert>
          )}
          {success && (
            <Alert severity="success" sx={{ mb: 2, borderRadius: 2.5 }} aria-live="polite">
              {t('profile.updatedSuccess')}
            </Alert>
          )}

          {/* Hero de identidade do jogador */}
          <Card
            sx={{
              mb: 2.5,
              borderRadius: 3.5,
              background: theme.palette.mode === 'dark'
                ? `linear-gradient(135deg, ${alpha(theme.palette.primary.main, 0.16)}, ${theme.palette.background.paper})`
                : `linear-gradient(135deg, ${alpha(theme.palette.primary.main, 0.08)}, ${theme.palette.background.paper} 65%)`,
            }}
          >
            <CardContent
              sx={{
                p: { xs: 2, sm: 2.5 },
                display: 'flex',
                flexDirection: { xs: 'column', sm: 'row' },
                alignItems: 'center',
                gap: 2.5,
              }}
            >
              <Box sx={{ position: 'relative', flexShrink: 0 }}>
                <input
                  type="file"
                  accept={STORAGE_IMAGE_ACCEPT}
                  ref={fileInputRef}
                  hidden
                  aria-label={t('profile.selectPhotoAria')}
                  onChange={handleFileChange}
                />
                <Avatar
                  src={previewUrl || currentUser?.photoURL || undefined}
                  alt={formData.name || ''}
                  sx={{
                    width: 88,
                    height: 88,
                    bgcolor: 'primary.main',
                    fontSize: '2.2rem',
                    border: `3px solid ${alpha(theme.palette.primary.main, 0.35)}`,
                    boxShadow: `0 6px 20px ${alpha(theme.palette.primary.main, 0.18)}`,
                  }}
                >
                  {formData.name?.charAt(0)?.toUpperCase() || '?'}
                </Avatar>
                <IconButton
                  onClick={handlePhotoClick}
                  sx={{
                    position: 'absolute',
                    bottom: -4,
                    right: -4,
                    bgcolor: 'primary.main',
                    color: 'primary.contrastText',
                    border: `2px solid ${theme.palette.background.paper}`,
                    boxShadow: 2,
                    width: 36,
                    height: 36,
                    minWidth: 36,
                    minHeight: 36,
                    '&:hover': { bgcolor: 'primary.dark' },
                  }}
                  size="small"
                  aria-label={t('profile.changePhotoAria')}
                >
                  <CameraIcon sx={{ fontSize: 18 }} />
                </IconButton>
              </Box>

              <Box sx={{ flex: 1, minWidth: 0, textAlign: { xs: 'center', sm: 'left' } }}>
                <Typography variant="h6" fontWeight={700} noWrap sx={{ letterSpacing: '-0.015em' }}>
                  {formData.name || currentUser?.displayName || t('profile.defaultPlayerName')}
                </Typography>
                {formData.nickname && (
                  <Typography variant="body2" color="text.secondary" noWrap>
                    “{formData.nickname}”
                  </Typography>
                )}
                <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mt: 0.5 }}>
                  {t('profile.tapToChangePhoto')}
                </Typography>
              </Box>
            </CardContent>
          </Card>

          {/* Dados pessoais & em campo — Grid 2 colunas no desktop, 1 coluna no mobile */}
          <Card sx={{ mb: 2.5, borderRadius: 3.5 }}>
            <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, minmax(0, 1fr))' },
                  gap: 2.25,
                }}
              >
                <TextField
                  label={t('profile.fullNameLabel')}
                  value={formData.name}
                  onChange={(e) => handleInputChange('name', e.target.value)}
                  error={!!formErrors.name}
                  helperText={formErrors.name}
                  fullWidth
                  required
                  autoComplete="name"
                  inputProps={{ maxLength: 100 }}
                />

                <TextField
                  label={t('profile.nicknameLabel')}
                  value={formData.nickname}
                  onChange={(e) => handleInputChange('nickname', e.target.value)}
                  error={!!formErrors.nickname}
                  helperText={formErrors.nickname || t('profile.nicknameHelper')}
                  fullWidth
                  inputProps={{ maxLength: 20 }}
                />

                <TextField
                  label={t('profile.phoneLabel')}
                  value={formData.phone}
                  disabled
                  error={!!formErrors.phone}
                  helperText={formErrors.phone || t('onboarding.phonePrivacy')}
                  fullWidth
                  type="tel"
                  autoComplete="tel"
                  placeholder={t('profile.phonePlaceholder')}
                  inputProps={{ maxLength: 20, inputMode: 'tel' }}
                />

                <TextField
                  select
                  label={t('profile.gender')}
                  value={gender}
                  onChange={(e) => setGender(e.target.value as UserGender | '')}
                  fullWidth
                >
                  <MenuItem value="">
                    <em>{t('profile.genderNone')}</em>
                  </MenuItem>
                  {USER_GENDER_VALUES.map((g) => (
                    <MenuItem key={g} value={g}>
                      {USER_GENDER_LABELS[g]}
                    </MenuItem>
                  ))}
                </TextField>

                <TextField
                  select
                  label={t('profile.preferredPosition')}
                  value={formData.preferredPosition || ''}
                  onChange={(e) => handleInputChange('preferredPosition', e.target.value || undefined)}
                  fullWidth
                >
                  <MenuItem value="">
                    <em>{t('profile.positionNone')}</em>
                  </MenuItem>
                  {POSITION_VALUES.map((pos) => (
                    <MenuItem key={pos} value={pos}>
                      {POSITION_LABELS[pos]}
                    </MenuItem>
                  ))}
                </TextField>

                <TeamSelector
                  value={formData.favoriteTeam || null}
                  onChange={(teamId) => handleInputChange('favoriteTeam', teamId)}
                  optional
                />

                <Box sx={{ gridColumn: { sm: '1 / -1' } }}>
                  <TextField
                    label={t('profile.bioLabel')}
                    value={formData.bio}
                    onChange={(e) => handleInputChange('bio', e.target.value)}
                    fullWidth
                    multiline
                    rows={3}
                    placeholder={t('profile.bioPlaceholder')}
                    inputProps={{ maxLength: 500 }}
                  />
                </Box>
              </Box>
            </CardContent>
          </Card>

          {/* Habilidades por posição — Grid 2x2 no desktop */}
          <Card sx={{ mb: 1, borderRadius: 3.5 }}>
            <CardContent sx={{ p: { xs: 2, sm: 2.5 } }}>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, mb: 2 }}>
                <Typography variant="subtitle1" fontWeight={700} sx={{ letterSpacing: '-0.01em' }}>
                  {t('profile.skillsByPosition')}
                </Typography>
                <Tooltip title={t('profile.skillsHint')}>
                  <InfoIcon fontSize="small" color="action" />
                </Tooltip>
              </Box>
              <Box
                sx={{
                  display: 'grid',
                  gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, minmax(0, 1fr))' },
                  gap: 1.75,
                }}
              >
                {[
                  { key: 'strikerRating' as const, label: t('profile.positionForward'), autoKey: 'autoStrikerRating' as const },
                  { key: 'midRating' as const, label: t('profile.midfield'), autoKey: 'autoMidRating' as const },
                  { key: 'defenderRating' as const, label: t('profile.positionDefender'), autoKey: 'autoDefenderRating' as const },
                  { key: 'gkRating' as const, label: t('profile.positionGoalkeeper'), autoKey: 'autoGkRating' as const },
                ].map(({ key, label, autoKey }) => (
                  <Box
                    key={key}
                    sx={{
                      p: 1.75,
                      borderRadius: 2.5,
                      bgcolor: theme.palette.mode === 'light' ? theme.palette.surfaceContainerLow : 'action.hover',
                      border: 1,
                      borderColor: 'divider',
                    }}
                  >
                    <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', mb: 0.75, gap: 1 }}>
                      <Typography variant="body2" fontWeight={600}>
                        {label}
                      </Typography>
                      <Chip
                        label={(formData[key] || 0).toFixed(1)}
                        size="small"
                        color="primary"
                        variant="outlined"
                        sx={{ fontWeight: 700, fontVariantNumeric: 'tabular-nums', height: 24 }}
                      />
                    </Box>
                    {formData[autoKey] > 0 && (
                      <Typography variant="caption" color="text.secondary" sx={{ display: 'block', mb: 0.5 }}>
                        {t('profile.autoRatingPrefix')}: {formData[autoKey].toFixed(1)}
                      </Typography>
                    )}
                    <Slider
                      value={Math.round((formData[key] || 0) * 20)}
                      onChange={(_, v) => handleInputChange(key, Number(v) / 20)}
                      min={0}
                      max={100}
                      step={1}
                      marks={[
                        { value: 0, label: '0' },
                        { value: 50, label: '2.5' },
                        { value: 100, label: '5' },
                      ]}
                      valueLabelFormat={(value) => (value / 20).toFixed(1)}
                      valueLabelDisplay="auto"
                    />
                  </Box>
                ))}
              </Box>
              <Divider sx={{ my: 2 }} />
              <Typography variant="caption" color="text.secondary">
                {t('profile.autoRatingNote')}
              </Typography>
            </CardContent>
          </Card>
        </Box>
      </FormScaffold>
    </AdaptiveFormSheet>
  );
};

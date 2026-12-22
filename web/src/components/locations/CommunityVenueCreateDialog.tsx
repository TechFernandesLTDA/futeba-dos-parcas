import React, { useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Checkbox,
  Chip,
  CircularProgress,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Divider,
  FormControlLabel,
  Grid,
  InputAdornment,
  MenuItem,
  Paper,
  Stack,
  TextField,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  AddLocationAlt as AddLocationIcon,
  OpenInNew as OpenInNewIcon,
  WarningAmber as WarningIcon,
} from '@mui/icons-material';
import { useNavigate } from 'react-router-dom';
import { useToast } from '../../contexts/ToastContext';
import {
  DuplicateVenueCandidate,
  VENUE_MODALITY_LABELS,
  VenueModality,
  useCommunityVenueIntelligence,
} from '../../hooks/useCommunityVenueIntelligence';

const BRAZIL_STATES = [
  'AC', 'AL', 'AP', 'AM', 'BA', 'CE', 'DF', 'ES', 'GO', 'MA',
  'MT', 'MS', 'MG', 'PA', 'PB', 'PR', 'PE', 'PI', 'RJ', 'RN',
  'RS', 'RO', 'RR', 'SC', 'SP', 'SE', 'TO',
] as const;

const MODALITY_OPTIONS: VenueModality[] = ['SOCIETY', 'FUTSAL', 'CAMPO', 'AREIA', 'OUTROS'];

export interface CommunityVenueCreateDialogProps {
  open: boolean;
  onClose: () => void;
  onCreated?: (locationId: string) => void;
}

interface FormErrors {
  name?: string;
  city?: string;
  state?: string;
  modalities?: string;
  initialHourlyPrice?: string;
  latitude?: string;
  longitude?: string;
  whatsapp?: string;
}

export const CommunityVenueCreateDialog: React.FC<CommunityVenueCreateDialogProps> = ({
  open,
  onClose,
  onCreated,
}) => {
  const theme = useTheme();
  const navigate = useNavigate();
  const { showSuccess, showError } = useToast();
  const { createCommunityLocation, actionLoading, error, clearError } = useCommunityVenueIntelligence();

  const [name, setName] = useState('');
  const [city, setCity] = useState('');
  const [stateUf, setStateUf] = useState('');
  const [address, setAddress] = useState('');
  const [neighborhood, setNeighborhood] = useState('');
  const [modalities, setModalities] = useState<VenueModality[]>(['SOCIETY']);
  const [latitude, setLatitude] = useState('');
  const [longitude, setLongitude] = useState('');
  const [initialHourlyPrice, setInitialHourlyPrice] = useState('');
  const [hasLighting, setHasLighting] = useState(false);
  const [hasCover, setHasCover] = useState(false);
  const [hasParking, setHasParking] = useState(false);
  const [hasShowers, setHasShowers] = useState(false);
  const [whatsapp, setWhatsapp] = useState('');
  const [notes, setNotes] = useState('');
  const [errors, setErrors] = useState<FormErrors>({});
  const [duplicateCandidates, setDuplicateCandidates] = useState<DuplicateVenueCandidate[]>([]);

  const submitting = actionLoading.createLocation;

  const resetForm = () => {
    setName('');
    setCity('');
    setStateUf('');
    setAddress('');
    setNeighborhood('');
    setModalities(['SOCIETY']);
    setLatitude('');
    setLongitude('');
    setInitialHourlyPrice('');
    setHasLighting(false);
    setHasCover(false);
    setHasParking(false);
    setHasShowers(false);
    setWhatsapp('');
    setNotes('');
    setErrors({});
    setDuplicateCandidates([]);
    clearError();
  };

  const handleClose = () => {
    if (submitting) return;
    resetForm();
    onClose();
  };

  const toggleModality = (modality: VenueModality) => {
    setModalities((prev) =>
      prev.includes(modality) ? prev.filter((item) => item !== modality) : [...prev, modality],
    );
    setErrors((prev) => ({ ...prev, modalities: undefined }));
  };

  const validate = (): boolean => {
    const next: FormErrors = {};
    if (!name.trim()) next.name = 'Informe o nome da quadra.';
    if (!city.trim()) next.city = 'Informe a cidade.';
    if (!stateUf.trim()) next.state = 'Selecione o estado (UF).';
    if (modalities.length === 0) next.modalities = 'Escolha pelo menos uma modalidade.';

    if (initialHourlyPrice.trim()) {
      const priceValue = Number(initialHourlyPrice.replace(',', '.'));
      if (!Number.isFinite(priceValue) || priceValue <= 0) {
        next.initialHourlyPrice = 'Informe um valor por hora maior que zero.';
      }
    }

    if (latitude.trim()) {
      const lat = Number(latitude.replace(',', '.'));
      if (!Number.isFinite(lat) || lat < -90 || lat > 90) {
        next.latitude = 'Latitude deve estar entre -90 e 90.';
      }
    }

    if (longitude.trim()) {
      const lng = Number(longitude.replace(',', '.'));
      if (!Number.isFinite(lng) || lng < -180 || lng > 180) {
        next.longitude = 'Longitude deve estar entre -180 e 180.';
      }
    }

    if (whatsapp.trim()) {
      const digits = whatsapp.replace(/\D/g, '');
      if (digits.length < 10 || digits.length > 13) {
        next.whatsapp = 'Informe um WhatsApp válido com DDD.';
      }
    }

    setErrors(next);
    if (Object.keys(next).length > 0) {
      showError('Revise os campos destacados antes de cadastrar a quadra.');
      return false;
    }
    return true;
  };

  const submitVenue = async (confirmNotDuplicate: boolean) => {
    if (!validate()) return;

    const priceNum = initialHourlyPrice.trim()
      ? Number(initialHourlyPrice.replace(',', '.'))
      : undefined;
    const latNum = latitude.trim() ? Number(latitude.replace(',', '.')) : undefined;
    const lngNum = longitude.trim() ? Number(longitude.replace(',', '.')) : undefined;

    const res = await createCommunityLocation({
      name: name.trim(),
      city: city.trim(),
      state: stateUf.trim().toUpperCase(),
      address: address.trim() || undefined,
      neighborhood: neighborhood.trim() || undefined,
      modalities,
      latitude: latNum,
      longitude: lngNum,
      initialHourlyPrice: priceNum,
      hasLighting,
      hasCover,
      hasParking,
      hasShowers,
      whatsapp: whatsapp.trim() || undefined,
      notes: notes.trim() || undefined,
      confirmNotDuplicate,
    });

    if (!res) return;

    if (res.duplicateFound && res.duplicateCandidates.length > 0 && !res.created) {
      setDuplicateCandidates(res.duplicateCandidates);
      return;
    }

    if (res.created && res.locationId) {
      showSuccess('Boa! Quadra enviada como rascunho comunitário para validação da galera.');
      const createdId = res.locationId;
      resetForm();
      onClose();
      onCreated?.(createdId);
    }
  };

  const handleOpenExisting = (locationId: string) => {
    resetForm();
    onClose();
    navigate(`/location/${locationId}`);
  };

  return (
    <Dialog
      open={open}
      onClose={handleClose}
      fullWidth
      maxWidth="sm"
      aria-labelledby="community-venue-create-title"
    >
      <DialogTitle id="community-venue-create-title">
        <Stack direction="row" spacing={1} alignItems="center">
          <AddLocationIcon color="primary" />
          <Typography variant="h6" fontWeight={700}>
            Cadastrar nova quadra
          </Typography>
        </Stack>
        <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
          Ajude a comunidade a mapear a quadra do seu racha. Ela nasce como rascunho comunitário e sobe para verificada conforme a galera confirma.
        </Typography>
      </DialogTitle>

      <DialogContent dividers>
        <Stack spacing={2}>
          {error && (
            <Alert severity="error" onClose={clearError}>
              {error}
            </Alert>
          )}

          {duplicateCandidates.length > 0 && (
            <Alert
              severity="warning"
              icon={<WarningIcon />}
              sx={{
                bgcolor: alpha(theme.palette.warning.main, theme.palette.mode === 'dark' ? 0.16 : 0.1),
                border: `1px solid ${alpha(theme.palette.warning.main, 0.4)}`,
              }}
            >
              <Typography variant="subtitle2" fontWeight={700} gutterBottom>
                Encontramos quadras parecidas por perto
              </Typography>
              <Typography variant="body2" sx={{ mb: 1.5 }}>
                Confira se a sua quadra já está cadastrada antes de criar uma nova:
              </Typography>
              <Stack spacing={1}>
                {duplicateCandidates.map((candidate) => (
                  <Paper
                    key={candidate.locationId}
                    variant="outlined"
                    sx={{ p: 1.25, bgcolor: 'background.paper' }}
                  >
                    <Stack direction="row" spacing={1} justifyContent="space-between" alignItems="center">
                      <Box sx={{ minWidth: 0 }}>
                        <Typography variant="body2" fontWeight={700} noWrap>
                          {candidate.name}
                        </Typography>
                        <Typography variant="caption" color="text.secondary" display="block">
                          {[candidate.address, `${candidate.city} - ${candidate.state}`].filter(Boolean).join(' · ')}
                        </Typography>
                        <Typography variant="caption" color="text.secondary">
                          {candidate.reason}
                          {typeof candidate.distanceMeters === 'number'
                            ? ` · ${candidate.distanceMeters < 1000
                              ? `${Math.round(candidate.distanceMeters)} m`
                              : `${(candidate.distanceMeters / 1000).toFixed(1)} km`}`
                            : ''}
                        </Typography>
                      </Box>
                      <Button
                        size="small"
                        variant="outlined"
                        endIcon={<OpenInNewIcon fontSize="small" />}
                        onClick={() => handleOpenExisting(candidate.locationId)}
                        sx={{ flexShrink: 0 }}
                      >
                        Abrir
                      </Button>
                    </Stack>
                  </Paper>
                ))}
              </Stack>
              <Button
                sx={{ mt: 1.5 }}
                size="small"
                variant="contained"
                color="warning"
                disabled={submitting}
                onClick={() => submitVenue(true)}
                startIcon={submitting ? <CircularProgress size={16} color="inherit" /> : undefined}
              >
                Não é duplicada, cadastrar mesmo assim
              </Button>
            </Alert>
          )}

          <TextField
            label="Nome da quadra"
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              setErrors((prev) => ({ ...prev, name: undefined }));
              if (duplicateCandidates.length > 0) setDuplicateCandidates([]);
            }}
            error={Boolean(errors.name)}
            helperText={errors.name}
            placeholder="Ex.: Arena dos Parças"
            fullWidth
            required
            inputProps={{ maxLength: 100 }}
          />

          <Grid container spacing={1.5}>
            <Grid item xs={12} sm={8}>
              <TextField
                label="Cidade"
                value={city}
                onChange={(e) => {
                  setCity(e.target.value);
                  setErrors((prev) => ({ ...prev, city: undefined }));
                  if (duplicateCandidates.length > 0) setDuplicateCandidates([]);
                }}
                error={Boolean(errors.city)}
                helperText={errors.city}
                fullWidth
                required
                inputProps={{ maxLength: 80 }}
              />
            </Grid>
            <Grid item xs={12} sm={4}>
              <TextField
                select
                label="UF"
                value={stateUf}
                onChange={(e) => {
                  setStateUf(e.target.value);
                  setErrors((prev) => ({ ...prev, state: undefined }));
                  if (duplicateCandidates.length > 0) setDuplicateCandidates([]);
                }}
                error={Boolean(errors.state)}
                helperText={errors.state}
                fullWidth
                required
              >
                {BRAZIL_STATES.map((uf) => (
                  <MenuItem key={uf} value={uf}>
                    {uf}
                  </MenuItem>
                ))}
              </TextField>
            </Grid>
          </Grid>

          <Grid container spacing={1.5}>
            <Grid item xs={12} sm={7}>
              <TextField
                label="Endereço"
                value={address}
                onChange={(e) => setAddress(e.target.value)}
                placeholder="Rua, número"
                fullWidth
                inputProps={{ maxLength: 160 }}
              />
            </Grid>
            <Grid item xs={12} sm={5}>
              <TextField
                label="Bairro"
                value={neighborhood}
                onChange={(e) => setNeighborhood(e.target.value)}
                fullWidth
                inputProps={{ maxLength: 80 }}
              />
            </Grid>
          </Grid>

          <Box>
            <Typography variant="subtitle2" fontWeight={600} sx={{ mb: 1 }}>
              Modalidades disponíveis *
            </Typography>
            <Stack direction="row" spacing={1} useFlexGap flexWrap="wrap">
              {MODALITY_OPTIONS.map((modality) => {
                const selected = modalities.includes(modality);
                return (
                  <Chip
                    key={modality}
                    label={VENUE_MODALITY_LABELS[modality]}
                    color={selected ? 'primary' : 'default'}
                    variant={selected ? 'filled' : 'outlined'}
                    onClick={() => toggleModality(modality)}
                    clickable
                  />
                );
              })}
            </Stack>
            {errors.modalities && (
              <Typography variant="caption" color="error" sx={{ mt: 0.5, display: 'block' }}>
                {errors.modalities}
              </Typography>
            )}
          </Box>

          <Grid container spacing={1.5}>
            <Grid item xs={12} sm={6}>
              <TextField
                label="Preço médio por hora (opcional)"
                value={initialHourlyPrice}
                onChange={(e) => {
                  setInitialHourlyPrice(e.target.value);
                  setErrors((prev) => ({ ...prev, initialHourlyPrice: undefined }));
                }}
                error={Boolean(errors.initialHourlyPrice)}
                helperText={errors.initialHourlyPrice}
                placeholder="Ex.: 180"
                fullWidth
                inputMode="decimal"
                InputProps={{
                  startAdornment: <InputAdornment position="start">R$</InputAdornment>,
                }}
              />
            </Grid>
            <Grid item xs={12} sm={6}>
              <TextField
                label="WhatsApp da quadra (opcional)"
                value={whatsapp}
                onChange={(e) => {
                  setWhatsapp(e.target.value);
                  setErrors((prev) => ({ ...prev, whatsapp: undefined }));
                }}
                error={Boolean(errors.whatsapp)}
                helperText={errors.whatsapp}
                placeholder="(41) 99999-9999"
                fullWidth
                inputProps={{ maxLength: 20 }}
              />
            </Grid>
          </Grid>

          <Divider />

          <Box>
            <Typography variant="subtitle2" fontWeight={600} sx={{ mb: 0.5 }}>
              Estrutura rápida
            </Typography>
            <Grid container>
              <Grid item xs={6}>
                <FormControlLabel
                  control={<Checkbox checked={hasLighting} onChange={(e) => setHasLighting(e.target.checked)} />}
                  label="Iluminação"
                />
              </Grid>
              <Grid item xs={6}>
                <FormControlLabel
                  control={<Checkbox checked={hasCover} onChange={(e) => setHasCover(e.target.checked)} />}
                  label="Cobertura"
                />
              </Grid>
              <Grid item xs={6}>
                <FormControlLabel
                  control={<Checkbox checked={hasParking} onChange={(e) => setHasParking(e.target.checked)} />}
                  label="Estacionamento"
                />
              </Grid>
              <Grid item xs={6}>
                <FormControlLabel
                  control={<Checkbox checked={hasShowers} onChange={(e) => setHasShowers(e.target.checked)} />}
                  label="Vestiário / Chuveiro"
                />
              </Grid>
            </Grid>
          </Box>

          <Grid container spacing={1.5}>
            <Grid item xs={6}>
              <TextField
                label="Latitude (opcional)"
                value={latitude}
                onChange={(e) => {
                  setLatitude(e.target.value);
                  setErrors((prev) => ({ ...prev, latitude: undefined }));
                }}
                error={Boolean(errors.latitude)}
                helperText={errors.latitude}
                placeholder="-25.4284"
                fullWidth
                inputMode="decimal"
              />
            </Grid>
            <Grid item xs={6}>
              <TextField
                label="Longitude (opcional)"
                value={longitude}
                onChange={(e) => {
                  setLongitude(e.target.value);
                  setErrors((prev) => ({ ...prev, longitude: undefined }));
                }}
                error={Boolean(errors.longitude)}
                helperText={errors.longitude}
                placeholder="-49.2733"
                fullWidth
                inputMode="decimal"
              />
            </Grid>
          </Grid>

          <TextField
            label="Observações (opcional)"
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            placeholder="Tipo de grama, referência de entrada, melhor horário..."
            multiline
            minRows={2}
            fullWidth
            inputProps={{ maxLength: 400 }}
          />
        </Stack>
      </DialogContent>

      <DialogActions sx={{ px: 3, py: 2 }}>
        <Button onClick={handleClose} disabled={submitting}>
          Cancelar
        </Button>
        <Button
          variant="contained"
          onClick={() => submitVenue(false)}
          disabled={submitting}
          startIcon={submitting ? <CircularProgress size={16} color="inherit" /> : <AddLocationIcon />}
        >
          Cadastrar quadra
        </Button>
      </DialogActions>
    </Dialog>
  );
};

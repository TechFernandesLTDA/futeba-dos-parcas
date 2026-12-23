import React, { useMemo, useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  CircularProgress,
  Collapse,
  Grid,
  MenuItem,
  Paper,
  Stack,
  TextField,
  Typography,
  alpha,
  useTheme,
} from '@mui/material';
import {
  Email as EmailIcon,
  Storefront as OwnerIcon,
  VerifiedUser as ClaimIcon,
  WhatsApp as WhatsAppIcon,
} from '@mui/icons-material';
import { useAuth } from '../../contexts/AuthContext';
import { useToast } from '../../contexts/ToastContext';
import {
  COMMUNITY_SUPPORT_EMAIL,
  OWNERSHIP_CLAIM_ROLE_LABELS,
  OwnershipClaimRole,
  OwnershipTractionSnapshot,
  SubmitLocationOwnershipClaimResponse,
  buildOwnerClaimMailtoUrl,
  buildOwnerClaimWhatsappUrl,
  readLocationIntelligence,
  useCommunityVenueIntelligence,
} from '../../hooks/useCommunityVenueIntelligence';
import type { Location } from '../../types/location';

const ROLE_OPTIONS: OwnershipClaimRole[] = [
  'OWNER',
  'MANAGER',
  'PARTNER',
  'AUTHORIZED_REPRESENTATIVE',
];

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export interface OwnerClaimBannerProps {
  location: Location;
  gamesCountOverride?: number;
  reviewsCountOverride?: number;
}

interface ClaimFormErrors {
  ownerName?: string;
  phone?: string;
  email?: string;
}

export const OwnerClaimBanner: React.FC<OwnerClaimBannerProps> = ({
  location,
  gamesCountOverride,
  reviewsCountOverride,
}) => {
  const theme = useTheme();
  const { user } = useAuth();
  const { showSuccess, showError } = useToast();
  const { submitLocationOwnershipClaim, actionLoading, error, clearError } = useCommunityVenueIntelligence();

  const intelligence = useMemo(() => readLocationIntelligence(location), [location]);

  const traction: OwnershipTractionSnapshot = useMemo(() => ({
    gamesCount: gamesCountOverride ?? location.gamesCount ?? 0,
    reviewsCount: reviewsCountOverride ?? location.reviewCount ?? location.ratingCount ?? 0,
    contributorsCount: intelligence.communityContributorsCount,
    intelligenceScore: intelligence.communityIntelligenceScore,
  }), [gamesCountOverride, reviewsCountOverride, location.gamesCount, location.reviewCount, location.ratingCount, intelligence]);

  const [formOpen, setFormOpen] = useState(false);
  const [ownerName, setOwnerName] = useState('');
  const [role, setRole] = useState<OwnershipClaimRole>('OWNER');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState(user?.email || '');
  const [cnpj, setCnpj] = useState('');
  const [proofNote, setProofNote] = useState('');
  const [formErrors, setFormErrors] = useState<ClaimFormErrors>({});
  const [submittedClaim, setSubmittedClaim] = useState<SubmitLocationOwnershipClaimResponse | null>(null);

  const mailtoUrl = submittedClaim?.mailtoUrl || buildOwnerClaimMailtoUrl({
    locationName: location.name,
    locationId: location.id,
    traction,
    ownerName,
    phone,
  });

  const whatsappUrl = submittedClaim?.whatsappUrl || buildOwnerClaimWhatsappUrl({
    locationName: location.name,
    locationId: location.id,
    traction,
    ownerName,
    phone,
  });

  const validate = (): boolean => {
    const next: ClaimFormErrors = {};
    if (!ownerName.trim()) next.ownerName = 'Informe seu nome completo.';
    const digits = phone.replace(/\D/g, '');
    if (digits.length < 10 || digits.length > 13) {
      next.phone = 'Informe um telefone/WhatsApp válido com DDD.';
    }
    if (!email.trim() || !EMAIL_PATTERN.test(email.trim())) {
      next.email = 'Informe um e-mail válido.';
    }
    setFormErrors(next);
    if (Object.keys(next).length > 0) {
      showError('Confira os dados obrigatórios antes de enviar a reivindicação.');
      return false;
    }
    return true;
  };

  const handleSubmit = async () => {
    if (!user) {
      showError('Faça login para enviar a solicitação de propriedade pelo app.');
      return;
    }
    if (!validate()) return;

    const res = await submitLocationOwnershipClaim({
      locationId: location.id,
      ownerName: ownerName.trim(),
      role,
      phone: phone.trim(),
      email: email.trim(),
      cnpj: cnpj.trim() || undefined,
      proofNote: proofNote.trim() || undefined,
    });
    if (!res) return;

    setSubmittedClaim(res);
    setFormOpen(false);
    showSuccess('Solicitação recebida! Nossa equipe vai entrar em contato em breve.');
  };

  return (
    <Card
      variant="outlined"
      sx={{
        mb: 2,
        borderColor: alpha(theme.palette.secondary.main, 0.35),
        background: `linear-gradient(135deg, ${alpha(theme.palette.secondary.main, theme.palette.mode === 'dark' ? 0.14 : 0.08)} 0%, ${theme.palette.background.paper} 65%)`,
      }}
    >
      <CardContent>
        <Stack
          direction={{ xs: 'column', sm: 'row' }}
          spacing={1.5}
          justifyContent="space-between"
          alignItems={{ xs: 'flex-start', sm: 'center' }}
          sx={{ mb: 2 }}
        >
          <Stack direction="row" spacing={1.25} alignItems="center">
            <OwnerIcon color="secondary" fontSize="large" />
            <Box>
              <Typography variant="subtitle1" fontWeight={800}>
                É dono desta quadra?
              </Typography>
              <Typography variant="body2" color="text.secondary">
                Assuma o perfil oficial, atualize agenda e preços e apareça com destaque para os boleiros.
              </Typography>
            </Box>
          </Stack>
          {(intelligence.hasActiveOwnershipClaim || submittedClaim) && (
            <Chip
              size="small"
              color="info"
              icon={<ClaimIcon fontSize="small" />}
              label="Solicitação em análise"
            />
          )}
        </Stack>

        <Grid container spacing={1.25} sx={{ mb: 2 }}>
          <Grid item xs={6} sm={3}>
            <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center', borderRadius: 3, bgcolor: 'background.paper', borderColor: alpha(theme.palette.secondary.main, 0.25) }}>
              <Typography variant="h6" fontWeight={800} color="secondary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                {traction.gamesCount}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                Jogos
              </Typography>
            </Paper>
          </Grid>
          <Grid item xs={6} sm={3}>
            <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center', borderRadius: 3, bgcolor: 'background.paper', borderColor: alpha(theme.palette.secondary.main, 0.25) }}>
              <Typography variant="h6" fontWeight={800} color="secondary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                {traction.reviewsCount}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                Notas
              </Typography>
            </Paper>
          </Grid>
          <Grid item xs={6} sm={3}>
            <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center', borderRadius: 3, bgcolor: 'background.paper', borderColor: alpha(theme.palette.secondary.main, 0.25) }}>
              <Typography variant="h6" fontWeight={800} color="secondary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                {traction.contributorsCount}
              </Typography>
              <Typography variant="caption" color="text.secondary">
                Contribuidores
              </Typography>
            </Paper>
          </Grid>
          <Grid item xs={6} sm={3}>
            <Paper variant="outlined" sx={{ p: 1.5, textAlign: 'center', borderRadius: 3, bgcolor: alpha(theme.palette.primary.main, theme.palette.mode === 'dark' ? 0.12 : 0.05), borderColor: alpha(theme.palette.primary.main, 0.3) }}>
              <Typography variant="h6" fontWeight={800} color="primary" sx={{ fontVariantNumeric: 'tabular-nums' }}>
                {traction.intelligenceScore}/100
              </Typography>
              <Typography variant="caption" color="text.secondary">
                Score inteligência
              </Typography>
            </Paper>
          </Grid>
        </Grid>

        {error && (
          <Alert severity="error" sx={{ mb: 2 }} onClose={clearError}>
            {error}
          </Alert>
        )}

        {submittedClaim && (
          <Alert severity="success" sx={{ mb: 2 }}>
            Reivindicação enviada com sucesso! Se preferir agilizar, use os botões abaixo para falar direto com a equipe ({submittedClaim.supportEmail || COMMUNITY_SUPPORT_EMAIL}).
          </Alert>
        )}

        <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} useFlexGap flexWrap="wrap">
          {user && !submittedClaim && (
            <Button
              variant="contained"
              color="secondary"
              size="small"
              startIcon={<ClaimIcon />}
              onClick={() => setFormOpen((prev) => !prev)}
            >
              {formOpen ? 'Fechar formulário' : 'Reivindicar pelo app'}
            </Button>
          )}
          <Button
            variant="outlined"
            size="small"
            component="a"
            href={mailtoUrl}
            startIcon={<EmailIcon />}
          >
            E-mail ({COMMUNITY_SUPPORT_EMAIL})
          </Button>
          <Button
            variant="outlined"
            color="success"
            size="small"
            component="a"
            href={whatsappUrl}
            target="_blank"
            rel="noopener noreferrer"
            startIcon={<WhatsAppIcon />}
          >
            WhatsApp
          </Button>
        </Stack>

        <Collapse in={formOpen && Boolean(user)}>
          <Paper variant="outlined" sx={{ p: 2, mt: 2, bgcolor: 'background.paper' }}>
            <Stack spacing={1.5}>
              <Typography variant="subtitle2" fontWeight={700}>
                Solicitar gestão oficial da quadra
              </Typography>
              <Grid container spacing={1.5}>
                <Grid item xs={12} sm={6}>
                  <TextField
                    size="small"
                    label="Seu nome completo"
                    value={ownerName}
                    onChange={(e) => {
                      setOwnerName(e.target.value);
                      setFormErrors((prev) => ({ ...prev, ownerName: undefined }));
                    }}
                    error={Boolean(formErrors.ownerName)}
                    helperText={formErrors.ownerName}
                    fullWidth
                    required
                    inputProps={{ maxLength: 100 }}
                  />
                </Grid>
                <Grid item xs={12} sm={6}>
                  <TextField
                    select
                    size="small"
                    label="Seu vínculo com a quadra"
                    value={role}
                    onChange={(e) => setRole(e.target.value as OwnershipClaimRole)}
                    fullWidth
                  >
                    {ROLE_OPTIONS.map((opt) => (
                      <MenuItem key={opt} value={opt}>
                        {OWNERSHIP_CLAIM_ROLE_LABELS[opt]}
                      </MenuItem>
                    ))}
                  </TextField>
                </Grid>
                <Grid item xs={12} sm={6}>
                  <TextField
                    size="small"
                    label="Telefone / WhatsApp"
                    value={phone}
                    onChange={(e) => {
                      setPhone(e.target.value);
                      setFormErrors((prev) => ({ ...prev, phone: undefined }));
                    }}
                    error={Boolean(formErrors.phone)}
                    helperText={formErrors.phone}
                    placeholder="(41) 99999-9999"
                    fullWidth
                    required
                    inputProps={{ maxLength: 20 }}
                  />
                </Grid>
                <Grid item xs={12} sm={6}>
                  <TextField
                    size="small"
                    label="E-mail de contato"
                    type="email"
                    value={email}
                    onChange={(e) => {
                      setEmail(e.target.value);
                      setFormErrors((prev) => ({ ...prev, email: undefined }));
                    }}
                    error={Boolean(formErrors.email)}
                    helperText={formErrors.email}
                    fullWidth
                    required
                    inputProps={{ maxLength: 120 }}
                  />
                </Grid>
                <Grid item xs={12} sm={6}>
                  <TextField
                    size="small"
                    label="CNPJ (opcional)"
                    value={cnpj}
                    onChange={(e) => setCnpj(e.target.value)}
                    placeholder="00.000.000/0000-00"
                    fullWidth
                    inputProps={{ maxLength: 20 }}
                  />
                </Grid>
                <Grid item xs={12} sm={6}>
                  <TextField
                    size="small"
                    label="Como podemos comprovar? (opcional)"
                    value={proofNote}
                    onChange={(e) => setProofNote(e.target.value)}
                    placeholder="Instagram oficial, contrato, conta..."
                    fullWidth
                    inputProps={{ maxLength: 300 }}
                  />
                </Grid>
              </Grid>
              <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
                <Button
                  variant="contained"
                  color="secondary"
                  size="small"
                  disabled={actionLoading.submitClaim}
                  onClick={handleSubmit}
                  startIcon={
                    actionLoading.submitClaim
                      ? <CircularProgress size={16} color="inherit" />
                      : <ClaimIcon />
                  }
                >
                  Enviar solicitação
                </Button>
              </Box>
            </Stack>
          </Paper>
        </Collapse>
      </CardContent>
    </Card>
  );
};

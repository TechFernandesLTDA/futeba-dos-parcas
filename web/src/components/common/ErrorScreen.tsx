import React from 'react';
import { Box, Button } from '@mui/material';
import { ArrowBack as BackIcon } from '@mui/icons-material';
import { ErrorState } from './ErrorState';
import { PageContainer, type PageWidth } from './PageContainer';

interface ErrorScreenProps {
  /** Mensagem descritiva do erro. */
  message?: string;
  /** Handler para tentar novamente (opcional). */
  onRetry?: () => void;
  /** Handler para o botão "Voltar" (opcional). */
  onBack?: () => void;
  /** Tier de largura máxima do PageContainer (default 'focused'). */
  maxWidth?: PageWidth;
  /** Label do botão Voltar (default 'Voltar'). */
  backLabel?: string;
}

/**
 * #2178: tela de erro padronizada com botão Voltar.
 *
 * Encapsula o padrão repetido em ≥5 telas (GameDetailScreen, GroupDetailScreen,
 * ProfileScreen, ...):
 * `PageContainer maxWidth="focused" py:2 > ErrorState(message, onRetry) + botão Voltar`.
 *
 * Reutiliza o ErrorState existente internamente — não duplica a lógica.
 */
export const ErrorScreen: React.FC<ErrorScreenProps> = ({
  message,
  onRetry,
  onBack,
  maxWidth = 'focused',
  backLabel = 'Voltar',
}) => {
  return (
    <PageContainer maxWidth={maxWidth} sx={{ py: 2 }}>
      <ErrorState message={message} onRetry={onRetry} />
      {onBack && (
        <Box sx={{ mt: 2, textAlign: 'center' }}>
          <Button startIcon={<BackIcon />} onClick={onBack}>
            {backLabel}
          </Button>
        </Box>
      )}
    </PageContainer>
  );
};

export default ErrorScreen;

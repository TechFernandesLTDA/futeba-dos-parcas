/**
 * Tradutor canônico (Web) de erros do Firestore/rede para mensagens acionáveis em PT-BR.
 * Espelha `FirestoreErrorMapper.kt` do KMP (`:shared`).
 */
export function mapFirestoreErrorMessage(
  error: unknown,
  actionContext?: string,
): string {
  const code =
    typeof error === 'object' && error !== null && 'code' in error
      ? String((error as { code?: unknown }).code ?? '').trim()
      : '';
  const rawMessage =
    error instanceof Error
      ? error.message
      : typeof error === 'string'
        ? error
        : typeof error === 'object' && error !== null && 'message' in error
          ? String((error as { message?: unknown }).message ?? '')
          : '';

  const combinedUpper = `${code} ${rawMessage}`.toUpperCase();
  const ctx = actionContext?.trim();

  if (
    combinedUpper.includes('PERMISSION_DENIED') ||
    combinedUpper.includes('PERMISSION-DENIED') ||
    combinedUpper.includes('INSUFFICIENT PERMISSIONS')
  ) {
    return ctx
      ? `Sem permissão para ${ctx}. Verifique se o seu perfil está completo (telefone e CPF), se você é dono ou administrador do grupo ativo e se a quadra está disponível.`
      : 'Você não tem permissão para realizar esta ação. Confira seu perfil, grupo e disponibilidade do local.';
  }

  if (combinedUpper.includes('UNAUTHENTICATED')) {
    return 'Sua sessão expirou. Faça login novamente e tente de novo.';
  }

  if (
    combinedUpper.includes('UNAVAILABLE') ||
    combinedUpper.includes('DEADLINE_EXCEEDED') ||
    combinedUpper.includes('DEADLINE-EXCEEDED') ||
    combinedUpper.includes('NETWORK') ||
    combinedUpper.includes('TIMEOUT')
  ) {
    return 'Sem conexão estável com o servidor no momento. Verifique sua internet e tente novamente.';
  }

  if (combinedUpper.includes('NOT_FOUND') || combinedUpper.includes('NOT-FOUND')) {
    return ctx
      ? `Não foi possível encontrar os dados necessários para ${ctx}.`
      : 'Registro não encontrado ou já removido.';
  }

  if (
    combinedUpper.includes('FAILED_PRECONDITION') ||
    combinedUpper.includes('FAILED-PRECONDITION')
  ) {
    return ctx
      ? `Não foi possível ${ctx} no estado atual. Atualize a página e tente novamente.`
      : 'Esta operação não pode ser concluída no estado atual.';
  }

  if (combinedUpper.includes('ALREADY_EXISTS') || combinedUpper.includes('ALREADY-EXISTS')) {
    return 'Este registro já foi criado anteriormente.';
  }

  if (
    combinedUpper.includes('RESOURCE_EXHAUSTED') ||
    combinedUpper.includes('RESOURCE-EXHAUSTED')
  ) {
    return 'Muitas tentativas em sequência. Aguarde alguns instantes e tente novamente.';
  }

  const trimmed = rawMessage.trim();
  const looksTechnical = ['FIREBASE', 'FIRESTORE', 'EXCEPTION', 'GRPC', 'CODE='].some(
    (marker) => combinedUpper.includes(marker),
  );
  if (trimmed && !looksTechnical) {
    return trimmed;
  }

  return ctx
    ? `Não foi possível ${ctx}. Tente novamente em instantes.`
    : 'Não foi possível concluir a operação. Tente novamente em instantes.';
}

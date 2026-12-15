/**
 * Mapeia códigos de erro do Firebase Auth para mensagens em PT-BR.
 * Centraliza o tratamento de erros evitando duplicação nos componentes.
 * Erros críticos (permission-denied, unauthenticated, etc.) são também
 * persistidos via logError para debug posterior.
 */

import { logError } from './errorLogger';

/**
 * Códigos de erro de auth do PRÓPRIO app (não são do Firebase).
 * #3187: erros de convite lançados pelo AuthContext precisam de `.code`
 * para que as telas consigam mapeá-los em mensagens acionáveis —
 * antes eram Error message-only e caíam no fallback genérico.
 */
export const APP_AUTH_ERROR_CODES = {
  inviteRequired: 'app/invite-required',
  inviteInvalid: 'app/invite-invalid',
} as const;

/**
 * Erro de auth do app com `.code` mapeável por getAuthErrorMessage.
 * A `message` já é a string PT-BR exibida ao usuário (passada no constructor
 * pelo AuthContext) — getAuthErrorMessage a retorna diretamente, sem acoplar
 * este util ao singleton i18n (que quebraria testes que mockam react-i18next
 * sem initReactI18next).
 */
export class AppAuthError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'AppAuthError';
    this.code = code;
  }
}

const FIREBASE_AUTH_ERRORS: Record<string, string> = {
  'auth/invalid-credential': 'Email ou senha inválidos',
  'auth/invalid-email': 'Email inválido',
  'auth/user-disabled': 'Esta conta foi desativada',
  // FIX #930: user-not-found e wrong-password mapeados para a mesma mensagem genérica
  // para prevenir enumeração de email (atacante não consegue distinguir "email existe" vs "senha errada")
  'auth/user-not-found': 'Email ou senha inválidos',
  'auth/wrong-password': 'Email ou senha inválidos',
  'auth/email-already-in-use': 'Este email já está em uso',
  'auth/weak-password': 'Senha muito fraca. Use pelo menos 6 caracteres',
  'auth/too-many-requests': 'Muitas tentativas. Tente novamente mais tarde',
  'auth/network-request-failed': 'Erro de conexão. Verifique sua internet',
  'auth/popup-closed-by-user': 'Login cancelado',
  'auth/popup-blocked': 'Pop-up bloqueado pelo navegador. Permita pop-ups e tente novamente',
  'auth/account-exists-with-different-credential': 'Já existe uma conta com este email usando outro método (Google, Apple ou senha). Entre com seu método original e vincule o novo provedor em Configurações > Contas conectadas.',
  // #3189: provedor federado (Google/Apple) já vinculado a outra conta — orientação de recovery
  'auth/credential-already-in-use': 'Esta conta Google ou Apple já está vinculada a outro perfil. Entre com seu login original e gerencie o vínculo em Configurações > Contas conectadas.',
  'auth/requires-recent-login': 'Sessão expirada. Faça login novamente',
  'auth/operation-not-allowed': 'Método de login não habilitado no servidor',
  // Domain migration: domínio não autorizado no Firebase Console (Authorized Domains)
  'auth/unauthorized-domain': 'Login social não está disponível neste domínio. Tente novamente mais tarde.',
};

const FIREBASE_FIRESTORE_ERRORS: Record<string, string> = {
  'permission-denied': 'Sem permissão para realizar esta ação',
  'not-found': 'Dado não encontrado',
  'already-exists': 'Este registro já existe',
  'resource-exhausted': 'Limite de operações excedido. Tente novamente em alguns minutos',
  'unavailable': 'Serviço temporariamente indisponível. Tente novamente',
  'deadline-exceeded': 'A operação demorou demais. Tente novamente',
  'cancelled': 'Operação cancelada',
  'unauthenticated': 'Sessão expirada. Faça login novamente',
  'failed-precondition': 'Operação não permitida no estado atual',
};

/**
 * Códigos de erro Firestore/Functions que devem ser persistidos para debug —
 * indicam problemas de permissão ou infra que o user precisa reportar.
 */
const LOG_WORTHY_CODES = new Set([
  'permission-denied',
  'unauthenticated',
  'failed-precondition',
  'unavailable',
]);

/**
 * Retorna mensagem de erro em PT-BR para um erro do Firebase Auth.
 */
export function getAuthErrorMessage(error: unknown, fallback?: string): string {
  const code = (error as { code?: string })?.code || '';
  // AppAuthError já carrega a mensagem PT-BR no constructor (ex.: convite
  // obrigatório/inválido). Retorná-la diretamente evita importar o singleton
  // i18n neste util — quebra testes que mockam react-i18next parcialmente.
  if (code.startsWith('app/') && error instanceof AppAuthError && error.message) {
    return error.message;
  }
  return FIREBASE_AUTH_ERRORS[code] || fallback || 'Erro inesperado. Tente novamente';
}

/**
 * Retorna mensagem de erro em PT-BR para um erro do Firestore.
 * Erros críticos são automaticamente registrados via logError.
 */
export function getFirestoreErrorMessage(error: unknown, fallback?: string): string {
  const code = (error as { code?: string })?.code || '';

  // Persiste erros críticos de permissão/infra para investigação posterior
  if (code && LOG_WORTHY_CODES.has(code)) {
    logError(
      error instanceof Error ? error : new Error(`Firestore error: ${code}`),
      { kind: 'firebase', extra: { code } }
    );
  }

  return FIREBASE_FIRESTORE_ERRORS[code] || fallback || 'Erro ao acessar dados. Tente novamente';
}

/**
 * Mapa de códigos HttpsError do Firebase Functions para mensagens PT-BR.
 * Códigos seguem a convenção `functions/<code>` retornada pelo SDK.
 */
const FIREBASE_FUNCTIONS_ERRORS: Record<string, string> = {
  'functions/permission-denied': 'Você não tem permissão para esta ação.',
  'functions/unauthenticated': 'Faça login para continuar.',
  'functions/failed-precondition': 'Operação temporariamente indisponível. Recarregue a página e tente novamente.',
  'functions/resource-exhausted': 'Limite atingido. Aguarde alguns minutos.',
  'functions/unavailable': 'Servidor temporariamente indisponível. Recarregue a página e tente novamente.',
  'functions/internal': 'Ocorreu um erro inesperado no servidor.',
  'functions/not-found': 'Recurso não encontrado.',
  'functions/invalid-argument': 'Dados inválidos enviados.',
  // Códigos sem prefixo (alguns SDKs omitem o prefixo functions/)
  'permission-denied': 'Você não tem permissão para esta ação.',
  'unauthenticated': 'Faça login para continuar.',
  'failed-precondition': 'Operação temporariamente indisponível. Recarregue a página e tente novamente.',
  'resource-exhausted': 'Limite atingido. Aguarde alguns minutos.',
  'unavailable': 'Servidor temporariamente indisponível. Recarregue a página e tente novamente.',
  'internal': 'Ocorreu um erro inesperado no servidor.',
  'not-found': 'Recurso não encontrado.',
  'invalid-argument': 'Dados inválidos enviados.',
};

/**
 * Retorna mensagem de erro em PT-BR para um erro de Cloud Function (HttpsError).
 * Erros críticos são automaticamente registrados via logError.
 */
export function getFunctionErrorMessage(
  error: unknown,
  functionName: string,
  fallback?: string
): string {
  const code = (error as { code?: string })?.code || '';

  // Persiste erros relevantes de Functions para debug
  if (code && LOG_WORTHY_CODES.has(code.replace('functions/', ''))) {
    logError(
      error instanceof Error ? error : new Error(`Function error [${functionName}]: ${code}`),
      { kind: 'firebase', functionName, extra: { code } }
    );
  }

  return (
    FIREBASE_FUNCTIONS_ERRORS[code] ||
    fallback ||
    'Não foi possível completar a operação.'
  );
}

/**
 * Alias com `s` para consistência com a convenção `getFunctionsErrorMessage`.
 * @see getFunctionErrorMessage
 */
export const getFunctionsErrorMessage = getFunctionErrorMessage;

const RAW_FIREBASE_MESSAGE_REGEX =
  /^(?:(?:functions\/)?(?:cancelled|unknown|invalid-argument|deadline-exceeded|not-found|already-exists|permission-denied|resource-exhausted|failed-precondition|aborted|out-of-range|unimplemented|internal|unavailable|data-loss|unauthenticated)|(?:INVALID_ARGUMENT|DEADLINE_EXCEEDED|NOT_FOUND|ALREADY_EXISTS|PERMISSION_DENIED|RESOURCE_EXHAUSTED|FAILED_PRECONDITION|OUT_OF_RANGE|DATA_LOSS)|An unexpected error occurred\.?|Internal error\.?|Missing or insufficient permissions\.?|Response is not valid JSON\.?|Failed to fetch|Network request failed|NetworkError.*|Firebase(?:Error)?:.*|FunctionsError:.*|(?:TypeError|ReferenceError|SyntaxError):.*)$/i;

/**
 * Verifica se o erro possui código estruturado do Firebase SDK (`FirestoreError`, `AuthError`, `FunctionsError`).
 */
export function hasFirebaseErrorCode(error: unknown): error is { code: string; message?: string } {
  return (
    typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    typeof (error as { code?: unknown }).code === 'string' &&
    (error as { code: string }).code.trim().length > 0
  );
}

function extractRawErrorMessage(error: unknown): string {
  if (error instanceof Error) {
    return error.message.trim();
  }
  if (
    typeof error === 'object' &&
    error !== null &&
    'message' in error &&
    typeof (error as { message?: unknown }).message === 'string'
  ) {
    return (error as { message: string }).message.trim();
  }
  return '';
}

/**
 * Resolve mensagem amigável para erros do Firestore: mapeia erros com `.code` do SDK
 * e preserva mensagens de validação locais (sem `.code`).
 */
export function resolveFirestoreErrorMessage(error: unknown, fallback?: string): string {
  if (hasFirebaseErrorCode(error)) {
    return getFirestoreErrorMessage(error, fallback);
  }
  const rawMessage = extractRawErrorMessage(error);
  if (rawMessage && !RAW_FIREBASE_MESSAGE_REGEX.test(rawMessage)) {
    return rawMessage;
  }
  if (error instanceof Error && rawMessage) {
    return rawMessage;
  }
  return getFirestoreErrorMessage(error, fallback);
}

/**
 * Resolve mensagem amigável para erros de Cloud Functions: preserva mensagens específicas
 * de negócio em PT-BR vindas de `HttpsError`, mas mapeia códigos/erros técnicos do SDK.
 */
export function resolveFunctionsErrorMessage(
  error: unknown,
  functionName: string,
  fallback?: string,
): string {
  const rawMessage = extractRawErrorMessage(error);
  const rawCode = hasFirebaseErrorCode(error) ? error.code.trim() : '';
  const unprefixedCode = rawCode.replace(/^functions\//, '');

  const isRawTechnical =
    !rawMessage ||
    (rawCode !== '' &&
      (rawMessage.toLowerCase() === rawCode.toLowerCase() ||
        rawMessage.toLowerCase() === unprefixedCode.toLowerCase())) ||
    RAW_FIREBASE_MESSAGE_REGEX.test(rawMessage);

  if (!isRawTechnical) {
    return rawMessage;
  }

  return getFunctionErrorMessage(error, functionName, fallback);
}

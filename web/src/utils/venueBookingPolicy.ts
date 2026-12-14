/**
 * Política canônica de elegibilidade de quadras/locais para agendamento de jogos na Web.
 * Espelha `firestore.rules` (`isLocationAvailableForGame`) e KMP `VenueBookingPolicy`.
 */

const BLOCKED_PUBLICATION_STATUSES = new Set(['SUSPENDED', 'BLOCKED', 'REJECTED']);

export function isVenueSelectableForGame(params: {
  isActive?: boolean | null;
  publicationStatus?: string | null;
  deletedAt?: unknown;
}): boolean {
  if (params.isActive === false || Boolean(params.deletedAt)) return false;
  const normalized = params.publicationStatus?.trim().toUpperCase();
  if (!normalized) return true;
  return !BLOCKED_PUBLICATION_STATUSES.has(normalized);
}

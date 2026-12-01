/**
 * Utilitários compartilhados para conversão segura de timestamps.
 */

/**
 * Converte valores temporais (Firestore Timestamp, objeto serializado com
 * seconds/_seconds, objeto com toMillis/toDate, Date, string ISO ou número
 * finito) para milissegundos Unix.
 *
 * @param {unknown} value - Valor temporal bruto.
 * @return {number | null} Timestamp em milissegundos, ou null se inválido.
 */
export function toMillis(value: unknown): number | null {
  if (value === null || value === undefined) return null;

  if (typeof value === "number") {
    return Number.isFinite(value) ? value : null;
  }

  if (value instanceof Date) {
    const ms = value.getTime();
    return Number.isFinite(ms) ? ms : null;
  }

  if (typeof value === "string") {
    if (value.trim().length === 0) return null;
    const parsed = Date.parse(value);
    return Number.isFinite(parsed) ? parsed : null;
  }

  if (typeof value !== "object") return null;

  const candidate = value as {
    toMillis?: unknown;
    toDate?: unknown;
    seconds?: unknown;
    _seconds?: unknown;
    nanoseconds?: unknown;
    _nanoseconds?: unknown;
  };

  if (typeof candidate.toMillis === "function") {
    const ms = (candidate.toMillis as () => unknown)();
    return typeof ms === "number" && Number.isFinite(ms) ? ms : null;
  }

  if (typeof candidate.toDate === "function") {
    const date = (candidate.toDate as () => unknown)();
    if (date instanceof Date) {
      const ms = date.getTime();
      return Number.isFinite(ms) ? ms : null;
    }
    return null;
  }

  const rawSeconds = candidate.seconds !== undefined ?
    candidate.seconds :
    candidate._seconds;
  if (typeof rawSeconds === "number" && Number.isFinite(rawSeconds)) {
    const rawNanos = candidate.nanoseconds !== undefined ?
      candidate.nanoseconds :
      candidate._nanoseconds;
    const nanos = typeof rawNanos === "number" && Number.isFinite(rawNanos) ?
      rawNanos :
      0;
    const ms = rawSeconds * 1000 + Math.floor(nanos / 1_000_000);
    return Number.isFinite(ms) ? ms : null;
  }

  return null;
}

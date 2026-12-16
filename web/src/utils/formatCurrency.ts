/**
 * Valor em reais no formato brasileiro ("R$ 15,71"), em vez de
 * `R$ ${valor.toFixed(2)}`, que sai com ponto ("R$ 15.71").
 */
const brlFormatters = new Map<string, Intl.NumberFormat>();

function getBrlFormatter(locale = 'pt-BR'): Intl.NumberFormat {
  const key = locale || 'pt-BR';
  let formatter = brlFormatters.get(key);
  if (!formatter) {
    formatter = new Intl.NumberFormat(key, { style: 'currency', currency: 'BRL' });
    brlFormatters.set(key, formatter);
  }
  return formatter;
}

export function formatBRL(value: number, locale = 'pt-BR'): string {
  return getBrlFormatter(locale).format(Number.isFinite(value) ? value : 0);
}

export function formatBrlCents(cents: number | null | undefined, locale = 'pt-BR'): string {
  const safeCents = typeof cents === 'number' && Number.isFinite(cents) ? cents : 0;
  return formatBRL(safeCents / 100, locale);
}

import { describe, expect, it } from 'vitest';
import { formatBRL, formatBrlCents } from './formatCurrency';

describe('formatBRL', () => {
  it('usa vírgula decimal, não ponto', () => {
    expect(formatBRL(15.71)).toMatch(/^R\$\s15,71$/);
  });

  it('separa milhar com ponto', () => {
    expect(formatBRL(1234.5)).toMatch(/^R\$\s1\.234,50$/);
  });

  it('trata valor inválido como zero', () => {
    expect(formatBRL(Number.NaN)).toMatch(/^R\$\s0,00$/);
  });
});

describe('formatBrlCents', () => {
  it('converte centavos positivos e negativos para moeda brasileira', () => {
    expect(formatBrlCents(2550)).toMatch(/^R\$\s25,50$/);
    expect(formatBrlCents(-100)).toMatch(/^-R\$\s1,00$/);
  });

  it('trata null, undefined e NaN como zero', () => {
    expect(formatBrlCents(null)).toMatch(/^R\$\s0,00$/);
    expect(formatBrlCents(undefined)).toMatch(/^R\$\s0,00$/);
    expect(formatBrlCents(Number.NaN)).toMatch(/^R\$\s0,00$/);
  });
});

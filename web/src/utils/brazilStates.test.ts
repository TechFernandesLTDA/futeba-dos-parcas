import { describe, it, expect } from 'vitest';
import { BRAZIL_STATES, normalizeUf, getStateName } from './brazilStates';

describe('brazilStates', () => {
  it('contém todas as 27 unidades federativas únicas', () => {
    expect(BRAZIL_STATES).toHaveLength(27);
    const ufs = new Set(BRAZIL_STATES.map((s) => s.uf));
    expect(ufs.size).toBe(27);
    expect(ufs.has('SP')).toBe(true);
    expect(ufs.has('DF')).toBe(true);
  });

  describe('normalizeUf', () => {
    it('retorna string vazia para entradas vazias ou nulas', () => {
      expect(normalizeUf()).toBe('');
      expect(normalizeUf(null)).toBe('');
      expect(normalizeUf('   ')).toBe('');
    });

    it('normaliza sigla com caixa mista e espaços', () => {
      expect(normalizeUf('pr')).toBe('PR');
      expect(normalizeUf(' sp ')).toBe('SP');
      expect(normalizeUf('RJ')).toBe('RJ');
    });

    it('converte nomes completos com e sem acentos para UF canônica', () => {
      expect(normalizeUf('Paraná')).toBe('PR');
      expect(normalizeUf('parana')).toBe('PR');
      expect(normalizeUf('São Paulo')).toBe('SP');
      expect(normalizeUf('sao paulo')).toBe('SP');
      expect(normalizeUf('Distrito Federal')).toBe('DF');
      expect(normalizeUf('Espírito Santo')).toBe('ES');
    });

    it('preserva valores desconhecidos em maiúsculas', () => {
      expect(normalizeUf('  xx ')).toBe('XX');
    });
  });

  describe('getStateName', () => {
    it('retorna o nome completo a partir da UF ou do nome', () => {
      expect(getStateName('pr')).toBe('Paraná');
      expect(getStateName('SP')).toBe('São Paulo');
      expect(getStateName('rio grande do sul')).toBe('Rio Grande do Sul');
    });

    it('faz fallback para valor normalizado quando UF não é reconhecida', () => {
      expect(getStateName('zz')).toBe('ZZ');
      expect(getStateName(null)).toBe('');
    });
  });
});

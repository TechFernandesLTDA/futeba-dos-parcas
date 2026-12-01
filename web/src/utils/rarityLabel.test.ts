import { describe, it, expect } from 'vitest';
import { rarityLabel } from './rarityLabel';

describe('rarityLabel', () => {
  it('retorna rótulos acentuados para raridades conhecidas', () => {
    expect(rarityLabel('COMUM')).toBe('Comum');
    expect(rarityLabel('INCOMUM')).toBe('Incomum');
    expect(rarityLabel('RARO')).toBe('Raro');
    expect(rarityLabel('EPICO')).toBe('Épico');
    expect(rarityLabel('LENDARIO')).toBe('Lendário');
  });

  it('aceita entradas em minúsculas ou mistas', () => {
    expect(rarityLabel('epico')).toBe('Épico');
    expect(rarityLabel('Lendario')).toBe('Lendário');
  });

  it('faz fallback para Comum quando valor é nulo, undefined ou vazio', () => {
    expect(rarityLabel(null)).toBe('Comum');
    expect(rarityLabel(undefined)).toBe('Comum');
    expect(rarityLabel('')).toBe('Comum');
  });

  it('preserva valores desconhecidos como vieram', () => {
    expect(rarityLabel('MYTHIC')).toBe('MYTHIC');
  });
});

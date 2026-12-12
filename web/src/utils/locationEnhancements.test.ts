import { describe, expect, it } from 'vitest';
import { Location } from '../types/location';
import {
  buildWhatsAppVenueUrl,
  computeLocationCompletenessClient,
  getSurfaceLabel,
  isLocationOpenNowEnhanced,
  isPartnerVerifiedLocation,
} from './locationEnhancements';

function makeBaseLocation(overrides: Partial<Location> = {}): Location {
  return {
    id: 'loc_1',
    name: 'Arena Teste',
    address: 'Rua A, 100',
    cep: '',
    street: 'Rua A',
    number: '100',
    complement: '',
    district: 'Centro',
    city: 'Curitiba',
    state: 'PR',
    country: 'Brasil',
    neighborhood: 'Centro',
    region: 'Sul',
    description: '',
    ownerId: 'owner_1',
    managers: [],
    isVerified: false,
    isActive: true,
    rating: 4.5,
    ratingCount: 10,
    amenities: ['parking'],
    openingTime: '08:00',
    closingTime: '23:00',
    operatingDays: [1, 2, 3, 4, 5, 6, 7],
    minGameDurationMinutes: 60,
    fieldCount: 1,
    hasActiveFields: true,
    ...overrides,
  };
}

describe('locationEnhancements utilities', () => {
  it('evaluates isLocationOpenNowEnhanced with openingHoursByDay and closed flag', () => {
    const mondayMorning = new Date('2026-12-07T14:00:00Z'); // 11:00 BRT Monday
    const sundayMorning = new Date('2026-12-06T14:00:00Z'); // 11:00 BRT Sunday
    const loc = makeBaseLocation({
      timeZone: 'America/Sao_Paulo',
      openingHoursByDay: {
        mon: { open: '09:00', close: '22:00', closed: false },
        sun: { open: '09:00', close: '18:00', closed: true },
      },
    });
    expect(isLocationOpenNowEnhanced(loc, mondayMorning)).toBe(true);
    expect(isLocationOpenNowEnhanced(loc, sundayMorning)).toBe(false);
  });

  it('computes client completeness score and partner badge', () => {
    const complete = makeBaseLocation({
      description: 'Arena moderna com iluminacao de LED e vestiarios.',
      cep: '80000-000',
      latitude: -25.42,
      longitude: -49.27,
      whatsapp: '41999990000',
      photoUrl: 'https://example.com/a.jpg',
      minHourlyPriceCents: 18000,
      isVerified: true,
    });
    const res = computeLocationCompletenessClient(complete);
    expect(res.score).toBe(100);
    expect(res.missingKeys).toEqual([]);
    expect(isPartnerVerifiedLocation(complete)).toBe(true);

    const incomplete = makeBaseLocation({
      isVerified: true,
      description: '',
      address: '',
      city: '',
      state: '',
      amenities: [],
      hasActiveFields: false,
      fieldCount: 0,
      openingTime: '08:00',
      closingTime: '23:59',
    });
    expect(computeLocationCompletenessClient(incomplete).score).toBeLessThan(85);
    expect(isPartnerVerifiedLocation(incomplete)).toBe(false);
  });

  it('builds pre-filled Brazilian WhatsApp URLs cleanly including trunk 0 and +55', () => {
    expect(buildWhatsAppVenueUrl('(41) 99999-1234', 'Arena Sul')).toBe(
      'https://wa.me/5541999991234?text=Ol%C3%A1!%20Vi%20a%20quadra%20Arena%20Sul%20no%20Futeba%20dos%20Par%C3%A7as%20e%20gostaria%20de%20consultar%20hor%C3%A1rios%20dispon%C3%ADveis.',
    );
    expect(buildWhatsAppVenueUrl('041 99999-1234', 'Arena Sul')).toBe(
      'https://wa.me/5541999991234?text=Ol%C3%A1!%20Vi%20a%20quadra%20Arena%20Sul%20no%20Futeba%20dos%20Par%C3%A7as%20e%20gostaria%20de%20consultar%20hor%C3%A1rios%20dispon%C3%ADveis.',
    );
    expect(buildWhatsAppVenueUrl('+55 (41) 99999-1234', 'Arena Sul')).toBe(
      'https://wa.me/5541999991234?text=Ol%C3%A1!%20Vi%20a%20quadra%20Arena%20Sul%20no%20Futeba%20dos%20Par%C3%A7as%20e%20gostaria%20de%20consultar%20hor%C3%A1rios%20dispon%C3%ADveis.',
    );
    expect(buildWhatsAppVenueUrl('123', 'Arena Sul')).toBeNull();
  });

  it('formats normalized surface labels in PT-BR', () => {
    expect(getSurfaceLabel('synthetic_grass')).toBe('Grama Sintética');
    expect(getSurfaceLabel('wood')).toBe('Piso Madeira / Taco');
  });
});

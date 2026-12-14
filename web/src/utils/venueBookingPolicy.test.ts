import { describe, expect, it } from 'vitest';
import { isVenueSelectableForGame } from './venueBookingPolicy';

describe('venueBookingPolicy', () => {
  it('permite quadras ativas publicadas ou em rascunho de catalogo mesmo sem verificacao comercial', () => {
    expect(isVenueSelectableForGame({ isActive: true, publicationStatus: 'PUBLISHED' })).toBe(true);
    expect(isVenueSelectableForGame({ isActive: true, publicationStatus: 'DRAFT' })).toBe(true);
    expect(isVenueSelectableForGame({ isActive: true, publicationStatus: 'PENDING_REVIEW' })).toBe(true);
    expect(isVenueSelectableForGame({ isActive: undefined, publicationStatus: undefined })).toBe(true);
  });

  it('bloqueia quadras inativas, deletadas, suspensas, bloqueadas ou rejeitadas', () => {
    expect(isVenueSelectableForGame({ isActive: false, publicationStatus: 'PUBLISHED' })).toBe(false);
    expect(isVenueSelectableForGame({ isActive: true, publicationStatus: 'SUSPENDED' })).toBe(false);
    expect(isVenueSelectableForGame({ isActive: true, publicationStatus: ' blocked ' })).toBe(false);
    expect(isVenueSelectableForGame({ isActive: true, publicationStatus: 'REJECTED' })).toBe(false);
    expect(
      isVenueSelectableForGame({
        isActive: true,
        publicationStatus: 'PUBLISHED',
        deletedAt: new Date(),
      }),
    ).toBe(false);
  });
});

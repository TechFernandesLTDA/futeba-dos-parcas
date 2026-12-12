import {
  AllowedFootwear,
  Location,
  OpeningHoursByDay,
  RainPolicy,
  WeekdayKey,
} from '../types/location';

export interface CompletenessEvaluation {
  score: number;
  missingKeys: string[];
}

const WEEKDAY_MAP: Record<string, WeekdayKey> = {
  Sun: 'sun',
  Mon: 'mon',
  Tue: 'tue',
  Wed: 'wed',
  Thu: 'thu',
  Fri: 'fri',
  Sat: 'sat',
};

const ISO_DAY_MAP: Record<WeekdayKey, number> = {
  mon: 1,
  tue: 2,
  wed: 3,
  thu: 4,
  fri: 5,
  sat: 6,
  sun: 7,
};

function parseHm(value: unknown): number | null {
  if (typeof value !== 'string') return null;
  const match = /^([01]\d|2[0-3]):([0-5]\d)$/.exec(value.trim());
  if (!match) return null;
  return Number(match[1]) * 60 + Number(match[2]);
}

const openNowFormatters = new Map<string, Intl.DateTimeFormat | null>();

function getOpenNowFormatter(timeZone: string): Intl.DateTimeFormat | null {
  if (openNowFormatters.has(timeZone)) {
    return openNowFormatters.get(timeZone) ?? null;
  }
  try {
    const formatter = new Intl.DateTimeFormat('en-US-u-ca-gregory-nu-latn', {
      timeZone,
      weekday: 'short',
      hour: '2-digit',
      minute: '2-digit',
      hourCycle: 'h23',
    });
    formatter.format(new Date(0));
    openNowFormatters.set(timeZone, formatter);
    return formatter;
  } catch {
    openNowFormatters.set(timeZone, null);
    return null;
  }
}

export function isLocationOpenNowEnhanced(
  location: Pick<
    Location,
    'isActive' | 'openingTime' | 'closingTime' | 'operatingDays' | 'timeZone' | 'openingHoursByDay'
  >,
  now: Date = new Date(),
): boolean {
  if (location.isActive === false) return false;
  const tz = location.timeZone?.trim() || 'America/Sao_Paulo';
  const formatter = getOpenNowFormatter(tz);
  if (!formatter) return false;

  const parts = formatter.formatToParts(now);
  const weekday = parts.find((p) => p.type === 'weekday')?.value || 'Mon';
  const hour = Number(parts.find((p) => p.type === 'hour')?.value || 0);
  const minute = Number(parts.find((p) => p.type === 'minute')?.value || 0);

  const key = WEEKDAY_MAP[weekday] || 'mon';
  const nowMinutes = (hour % 24) * 60 + minute;

  const byDay: OpeningHoursByDay | undefined = location.openingHoursByDay;
  let openStr: unknown = location.openingTime;
  let closeStr: unknown = location.closingTime;

  if (byDay && typeof byDay === 'object' && key in byDay) {
    const cfg = byDay[key];
    if (!cfg || cfg.closed === true) return false;
    openStr = cfg.open;
    closeStr = cfg.close;
  } else if (Array.isArray(location.operatingDays) && location.operatingDays.length > 0) {
    if (!location.operatingDays.includes(ISO_DAY_MAP[key])) return false;
  }

  const openMin = parseHm(openStr);
  const closeMin = parseHm(closeStr);
  if (openMin === null || closeMin === null || openMin === closeMin) return false;
  if (closeMin < openMin) {
    return nowMinutes >= openMin || nowMinutes < closeMin;
  }
  return nowMinutes >= openMin && nowMinutes < closeMin;
}

export function computeLocationCompletenessClient(location: Location): CompletenessEvaluation {
  if (
    typeof location.profileCompletenessScore === 'number' &&
    Array.isArray(location.profileCompletenessMissing)
  ) {
    return {
      score: Math.min(100, Math.max(0, Math.round(location.profileCompletenessScore))),
      missingKeys: location.profileCompletenessMissing,
    };
  }

  const cleanCep = (location.cep || '').replace(/\D/g, '');
  const hasContact = Boolean(
    location.phone?.trim() ||
    location.whatsapp?.trim() ||
    location.website?.trim() ||
    location.instagram?.trim(),
  );
  const hasHours = Boolean(
    (location.openingHoursByDay && Object.keys(location.openingHoursByDay).length > 0) ||
    (location.openingTime?.trim() &&
      location.closingTime?.trim() &&
      !(location.openingTime === '08:00' && location.closingTime === '23:59')),
  );
  const hasPhotos = Boolean(
    location.photoUrl?.trim() ||
    (Array.isArray(location.photos) && location.photos.length > 0),
  );
  const hasAmenities = Boolean(
    (Array.isArray(location.amenities) && location.amenities.length > 0) ||
    (Array.isArray(location.amenitiesNormalized) && location.amenitiesNormalized.length > 0) ||
    location.hasParking ||
    location.hasShowers ||
    location.hasLighting,
  );

  const checks: Array<{ key: string; weight: number; ok: boolean }> = [
    { key: 'name', weight: 8, ok: (location.name || '').trim().length >= 3 },
    { key: 'description', weight: 8, ok: (location.description || '').trim().length >= 15 },
    {
      key: 'address',
      weight: 10,
      ok: Boolean(location.address?.trim() && location.city?.trim() && location.state?.trim()),
    },
    { key: 'cep', weight: 6, ok: cleanCep.length === 8 },
    {
      key: 'geolocation',
      weight: 12,
      ok: Number.isFinite(location.latitude) && Number.isFinite(location.longitude),
    },
    { key: 'contact', weight: 10, ok: hasContact },
    { key: 'hours', weight: 10, ok: hasHours },
    { key: 'photos', weight: 10, ok: hasPhotos },
    { key: 'amenities', weight: 8, ok: hasAmenities },
    { key: 'fields', weight: 12, ok: location.hasActiveFields === true || (location.fieldCount ?? 0) > 0 },
    {
      key: 'pricing',
      weight: 6,
      ok: (location.minHourlyPriceCents ?? 0) > 0 || (location.minPricingRuleCents ?? 0) > 0,
    },
  ];

  let score = 0;
  const missingKeys: string[] = [];
  for (const c of checks) {
    if (c.ok) score += c.weight;
    else missingKeys.push(c.key);
  }
  return { score: Math.min(100, Math.max(0, score)), missingKeys };
}

export function buildWhatsAppVenueUrl(
  rawPhone: string | undefined | null,
  venueName: string,
  extraMessage?: string,
): string | null {
  if (!rawPhone) return null;
  let digits = rawPhone.replace(/\D/g, '');
  if (digits.startsWith('0') && (digits.length === 11 || digits.length === 12)) {
    digits = digits.slice(1);
  }
  if (digits.length < 10) return null;
  if (!digits.startsWith('55') && digits.length <= 11) {
    digits = `55${digits}`;
  }
  const message = extraMessage?.trim() ||
    `Olá! Vi a quadra ${venueName} no Futeba dos Parças e gostaria de consultar horários disponíveis.`;
  return `https://wa.me/${digits}?text=${encodeURIComponent(message)}`;
}

export const RAIN_POLICY_LABELS: Record<RainPolicy, string> = {
  COVERED: 'Quadra coberta (não cancela por chuva)',
  FREE_RESCHEDULE: 'Reagendamento gratuito em caso de chuva',
  CREDIT: 'Crédito integral para nova data em caso de chuva',
  NO_REFUND: 'Sem reembolso automático (consulte o local)',
};

export const FOOTWEAR_LABELS: Record<AllowedFootwear, string> = {
  SOCIETY: 'Chuteira Society (cravos baixos)',
  FUTSAL: 'Tênis Futsal (solado liso)',
  CLEATS: 'Travas altas (campo)',
  BAREFOOT: 'Descalço / Areia',
  ANY: 'Qualquer calçado esportivo',
};

export const SURFACE_LABELS: Record<string, string> = {
  synthetic_grass: 'Grama Sintética',
  natural_grass: 'Grama Natural',
  wood: 'Piso Madeira / Taco',
  sand: 'Areia',
  concrete: 'Cimento / Concreto',
  multisport: 'Poliesportivo',
};

export function getSurfaceLabel(surfaceKey: string): string {
  return SURFACE_LABELS[surfaceKey] || surfaceKey.replace(/_/g, ' ');
}

export function isPartnerVerifiedLocation(location: Location): boolean {
  if (location.isPartnerVerified === true) return true;
  const completeness = computeLocationCompletenessClient(location).score;
  return location.isVerified === true && location.isActive !== false && completeness >= 85;
}

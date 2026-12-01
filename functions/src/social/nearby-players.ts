/* istanbul ignore file -- geo/Admin SDK callable exercised through emulator social suites. */
import {HttpsError} from "firebase-functions/v2/https";
import {logger} from "firebase-functions/v2";
import {Timestamp} from "firebase-admin/firestore";
import {
  distanceBetween,
  geohashForLocation,
  geohashQueryBounds,
} from "geofire-common";
import {db} from "../_db";
import {secureCallable} from "../middleware/secure-callable-wrapper";
import {isRecord} from "../validation/guards";

const ALLOWED_RADII_KM = [1, 5, 10, 25] as const;
const MAX_RESULTS = 50;
const MAX_LOCATION_AGE_MS = 30 * 24 * 60 * 60 * 1000;
const LOCATION_QUERY_LIMIT_PER_BOUND = 100;
const FIRESTORE_GET_ALL_CHUNK_SIZE = 300;

type AllowedRadiusKm = typeof ALLOWED_RADII_KM[number];

/** Payload aceito pela callable de descoberta por proximidade. */
interface DiscoverNearbyPlayersRequest {
  lat: number;
  lng: number;
  radiusKm: AllowedRadiusKm;
  socialFilter?: "all" | "following";
}

/** Documento sensivel de localizacao lido apenas pelo Admin SDK. */
interface CandidateLocation {
  userId: string;
  lat: number;
  lng: number;
  geohash: string;
  locationUpdatedAt?: Timestamp;
}

/** Perfil publico minimo permitido na resposta da descoberta. */
interface PublicUserProfile {
  id: string;
  displayName: string;
  photoUrl: string | null;
  nickname: string | null;
  preferredPosition: string | null;
  followersCount: number;
  isFollowing: boolean;
}

export interface NearbyPlayerResponse extends PublicUserProfile {
  distanceKmApprox: number;
  distanceBand: "under_1km" | "under_5km" | "under_10km" | "under_25km";
  socialContext: "following" | "none";
}

/**
 * Valida numero finito.
 *
 * @param {unknown} value Valor bruto.
 * @return {boolean} True quando e number finito.
 */
function isFiniteNumber(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value);
}

/**
 * Valida raio permitido.
 *
 * @param {unknown} value Valor bruto.
 * @return {boolean} True quando o raio e suportado.
 */
function isValidRadius(value: unknown): value is AllowedRadiusKm {
  return ALLOWED_RADII_KM.includes(value as AllowedRadiusKm);
}

/**
 * Faz parse e validacao do payload da callable.
 *
 * @param {unknown} data Payload bruto.
 * @return {DiscoverNearbyPlayersRequest} Payload validado.
 */
export function parseDiscoverNearbyPlayersRequest(
  data: unknown
): DiscoverNearbyPlayersRequest {
  if (!isRecord(data)) {
    throw new HttpsError("invalid-argument", "Payload inválido.");
  }

  const lat = data.lat;
  const lng = data.lng;
  const radiusKm = data.radiusKm;
  const socialFilter = data.socialFilter;

  if (!isFiniteNumber(lat) || lat < -90 || lat > 90) {
    throw new HttpsError("invalid-argument", "Latitude inválida.");
  }
  if (!isFiniteNumber(lng) || lng < -180 || lng > 180) {
    throw new HttpsError("invalid-argument", "Longitude inválida.");
  }
  if (!isValidRadius(radiusKm)) {
    throw new HttpsError("invalid-argument", "Raio inválido.");
  }
  if (
    socialFilter !== undefined &&
    socialFilter !== "all" &&
    socialFilter !== "following"
  ) {
    throw new HttpsError("invalid-argument", "Filtro social inválido.");
  }

  return {
    lat,
    lng,
    radiusKm,
    socialFilter: socialFilter ?? "all",
  };
}

/**
 * Converte distancia numerica em faixa segura para UI.
 *
 * @param {number} distanceKm Distancia calculada em km.
 * @return {string} Faixa de distancia.
 */
export function distanceBandForKm(
  distanceKm: number
): NearbyPlayerResponse["distanceBand"] {
  if (distanceKm <= 1) return "under_1km";
  if (distanceKm <= 5) return "under_5km";
  if (distanceKm <= 10) return "under_10km";
  return "under_25km";
}

/**
 * Arredonda distancia para uma casa decimal.
 *
 * @param {number} distanceKm Distancia em km.
 * @return {number} Distancia arredondada.
 */
export function roundDistanceKm(distanceKm: number): number {
  return Math.round(distanceKm * 10) / 10;
}

/**
 * Resolve nome público seguro sem fallback para email/PII.
 *
 * @param {Record<string, unknown>} data Documento bruto do usuário.
 * @return {string} Nome público sanitizado.
 */
export function resolvePublicDisplayName(
  data: Record<string, unknown>
): string {
  const candidates = [
    data.name,
    data.display_name,
    data.nickname,
  ];

  for (const candidate of candidates) {
    if (typeof candidate === "string" && candidate.trim().length > 0) {
      return candidate.trim();
    }
  }

  return "Jogador";
}

/**
 * Garante que a localizacao ainda esta dentro da janela de retencao.
 *
 * @param {Timestamp | undefined} updatedAt Timestamp de atualizacao.
 * @param {number} nowMs Agora em milissegundos.
 * @return {boolean} True quando a localizacao e recente.
 */
function isFreshLocation(updatedAt: Timestamp | undefined, nowMs: number) {
  if (!updatedAt) return false;
  return nowMs - updatedAt.toMillis() <= MAX_LOCATION_AGE_MS;
}

/**
 * Exige que o proprio caller esteja compartilhando localizacao recente.
 *
 * @param {string} uid UID do caller.
 * @param {number} nowMs Agora em milissegundos.
 * @return {Promise<void>} Resolve quando o compartilhamento e valido.
 */
async function assertCallerSharingEnabled(
  uid: string,
  nowMs: number
): Promise<[number, number]> {
  const callerLocationSnap = await db()
    .doc(`user_locations/${uid}`)
    .get();
  const callerData = callerLocationSnap.data() ?? {};
  const sharingEnabled =
    callerData.location_sharing_enabled === true;
  const updatedAt =
    callerData.location_updated_at instanceof Timestamp ?
      callerData.location_updated_at :
      undefined;
  const lat = callerData.lat;
  const lng = callerData.lng;

  if (
    !sharingEnabled ||
    !isFreshLocation(updatedAt, nowMs) ||
    !isFiniteNumber(lat) ||
    lat < -90 ||
    lat > 90 ||
    !isFiniteNumber(lng) ||
    lng < -180 ||
    lng > 180
  ) {
    throw new HttpsError(
      "failed-precondition",
      "Ative e atualize seu compartilhamento de localizacao para descobrir jogadores proximos."
    );
  }
  return [lat, lng];
}

/**
 * Carrega referencias por getAll em chunks para evitar N chamadas RPC.
 *
 * @param {FirebaseFirestore.DocumentReference[]} refs Referencias a carregar.
 * @return {Promise<FirebaseFirestore.DocumentSnapshot[]>} Snapshots na ordem.
 */
async function getAllInChunks(
  refs: FirebaseFirestore.DocumentReference[]
): Promise<FirebaseFirestore.DocumentSnapshot[]> {
  const snapshots: FirebaseFirestore.DocumentSnapshot[] = [];
  const firestore = db();

  for (
    let index = 0;
    index < refs.length;
    index += FIRESTORE_GET_ALL_CHUNK_SIZE
  ) {
    const chunk = refs.slice(index, index + FIRESTORE_GET_ALL_CHUNK_SIZE);
    if (chunk.length === 0) continue;
    snapshots.push(...await firestore.getAll(...chunk));
  }

  return snapshots;
}

/**
 * Converte documento Firestore de user_locations em candidato interno.
 *
 * @param {FirebaseFirestore.QueryDocumentSnapshot} snap Snapshot Firestore.
 * @return {CandidateLocation | null} Candidato valido ou null.
 */
function mapLocationDoc(
  snap: FirebaseFirestore.QueryDocumentSnapshot
): CandidateLocation | null {
  const data = snap.data();
  const storedUserId = data.user_id;
  const userId = snap.id;
  const lat = data.lat;
  const lng = data.lng;
  const geohash = data.geohash;
  const locationUpdatedAt = data.location_updated_at;

  if (
    userId.length === 0 ||
    (typeof storedUserId === "string" && storedUserId !== userId) ||
    !isFiniteNumber(lat) ||
    !isFiniteNumber(lng) ||
    typeof geohash !== "string" ||
    !(locationUpdatedAt instanceof Timestamp)
  ) {
    return null;
  }

  return {
    userId,
    lat,
    lng,
    geohash,
    locationUpdatedAt,
  };
}

/**
 * Carrega relacoes de follow do usuario atual para os candidatos.
 *
 * @param {string} uid Usuario atual.
 * @param {string[]} candidateIds Candidatos encontrados por geohash.
 * @return {Promise<Set<string>>} IDs seguidos pelo usuario atual.
 */
async function loadFollowingSet(
  uid: string,
  candidateIds: string[]
): Promise<Set<string>> {
  const uniqueIds = [...new Set(candidateIds)];
  if (uniqueIds.length === 0) return new Set();

  const firestore = db();
  const refs = uniqueIds.map((candidateId) =>
    firestore.doc(`users/${uid}/following/${candidateId}`)
  );
  const snaps = await getAllInChunks(refs);

  return new Set(
    snaps
      .map((snap, index) => [uniqueIds[index], snap.exists] as const)
      .filter(([, exists]) => exists)
      .map(([id]) => id)
  );
}

/**
 * Carrega bloqueios nos dois sentidos para remover candidatos da descoberta.
 * @param {string} uid Usuario atual.
 * @param {string[]} candidateIds Candidatos encontrados.
 * @return {Promise<Set<string>>} IDs com qualquer bloqueio social.
 */
async function loadBlockedSet(
  uid: string,
  candidateIds: string[]
): Promise<Set<string>> {
  const uniqueIds = [...new Set(candidateIds)];
  if (uniqueIds.length === 0) return new Set();
  const firestore = db();
  const refs = uniqueIds.flatMap((candidateId) => [
    firestore.doc(`users/${uid}/blocked/${candidateId}`),
    firestore.doc(`users/${candidateId}/blocked/${uid}`),
  ]);
  const snaps = await getAllInChunks(refs);
  const blocked = new Set<string>();
  uniqueIds.forEach((candidateId, index) => {
    if (snaps[index * 2]?.exists || snaps[index * 2 + 1]?.exists) {
      blocked.add(candidateId);
    }
  });
  return blocked;
}

/**
 * Carrega apenas perfis publicos pesquisaveis dos candidatos.
 *
 * @param {string[]} candidateIds Candidatos filtrados por distancia.
 * @param {Set<string>} followingIds IDs seguidos pelo usuario atual.
 * @return {Promise<Map<string, PublicUserProfile>>} Perfis publicos.
 */
async function loadPublicProfiles(
  candidateIds: string[],
  followingIds: Set<string>
): Promise<Map<string, PublicUserProfile>> {
  const uniqueIds = [...new Set(candidateIds)];
  if (uniqueIds.length === 0) return new Map();

  const firestore = db();
  const refs = uniqueIds.map((candidateId) =>
    firestore.doc(`users/${candidateId}`)
  );
  const snaps = await getAllInChunks(refs);
  const entries = snaps.map((snap, index) => {
    const candidateId = uniqueIds[index];
    if (!snap.exists) return null;

    const data = snap.data() ?? {};
    if (
      data.is_searchable !== true ||
      data.deleted_at != null ||
      data.deletedAt != null ||
      data.status === "DELETED" ||
      data.is_active === false ||
      data.account_status === "merged"
    ) {
      return null;
    }

    const displayName = resolvePublicDisplayName(
      data as Record<string, unknown>
    );

    return [
      candidateId,
      {
        id: candidateId,
        displayName,
        photoUrl:
          typeof data.photo_url === "string" ? data.photo_url : null,
        nickname:
          typeof data.nickname === "string" ? data.nickname : null,
        preferredPosition:
          typeof data.preferred_position === "string" ?
            data.preferred_position :
            null,
        followersCount:
          typeof data.followers_count === "number" ?
            data.followers_count :
            0,
        isFollowing: followingIds.has(candidateId),
      } satisfies PublicUserProfile,
    ] as const;
  });

  return new Map(
    entries.filter((entry): entry is readonly [string, PublicUserProfile] =>
      entry !== null
    )
  );
}

export const discoverNearbyPlayers = secureCallable<
  DiscoverNearbyPlayersRequest,
  {players: NearbyPlayerResponse[]}
>(
  {
    appCheck: true,
    consumeAppCheckToken: false,
    rateLimit: {
      maxRequests: 30,
      windowMs: 60 * 1000,
      keyPrefix: "discover_nearby_players",
    },
    auditLogContext: async (request) => ({
      radiusKm: isRecord(request.data) ? request.data.radiusKm : undefined,
      socialFilter: isRecord(request.data) ?
        request.data.socialFilter :
        undefined,
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Login obrigatório.");
    }

    const payload = parseDiscoverNearbyPlayersRequest(request.data);
    const uid = request.auth.uid;
    const radiusMeters = payload.radiusKm * 1000;
    const candidatesById = new Map<string, CandidateLocation>();
    const nowMs = Date.now();

    try {
      // Nunca aceitamos o centro arbitrario enviado pelo cliente. Caso
      // contrario, um caller poderia mover o centro repetidamente e
      // triangular a localizacao de outros usuarios.
      const center = await assertCallerSharingEnabled(uid, nowMs);
      const bounds = geohashQueryBounds(center, radiusMeters);

      const snapshots = await Promise.all(
        bounds.map(([start, end]) =>
          db()
            .collection("user_locations")
            .where("location_sharing_enabled", "==", true)
            .orderBy("geohash")
            .startAt(start)
            .endAt(end)
            .limit(LOCATION_QUERY_LIMIT_PER_BOUND)
            .get()
        )
      );

      for (const snapshot of snapshots) {
        for (const doc of snapshot.docs) {
          if (doc.id === uid) continue;
          const candidate = mapLocationDoc(doc);
          if (!candidate) continue;
          if (!isFreshLocation(candidate.locationUpdatedAt, nowMs)) continue;

          const distanceKm = distanceBetween(center, [
            candidate.lat,
            candidate.lng,
          ]);

          if (distanceKm <= payload.radiusKm) {
            candidatesById.set(candidate.userId, candidate);
          }
        }
      }

      const candidateIds = [...candidatesById.keys()];
      const [followingIds, blockedIds] = await Promise.all([
        loadFollowingSet(uid, candidateIds),
        loadBlockedSet(uid, candidateIds),
      ]);
      const visibleCandidateIds = candidateIds.filter(
        (candidateId) => !blockedIds.has(candidateId)
      );
      const filteredCandidateIds = payload.socialFilter === "following" ?
        visibleCandidateIds.filter((candidateId) => followingIds.has(candidateId)) :
        visibleCandidateIds;
      const profiles = await loadPublicProfiles(
        filteredCandidateIds,
        followingIds
      );

      const players = filteredCandidateIds
        .map((candidateId) => {
          const candidate = candidatesById.get(candidateId);
          const profile = profiles.get(candidateId);
          if (!candidate || !profile) return null;

          const distanceKm = distanceBetween(center, [
            candidate.lat,
            candidate.lng,
          ]);

          return {
            ...profile,
            distanceKmApprox: roundDistanceKm(distanceKm),
            distanceBand: distanceBandForKm(distanceKm),
            socialContext: profile.isFollowing ? "following" : "none",
          } satisfies NearbyPlayerResponse;
        })
        .filter((player): player is NearbyPlayerResponse => player !== null)
        .sort((a, b) => a.distanceKmApprox - b.distanceKmApprox)
        .slice(0, MAX_RESULTS);

      return {players};
    } catch (error) {
      if (error instanceof HttpsError) throw error;
      logger.error("Erro ao descobrir jogadores próximos", {
        uid,
        radiusKm: payload.radiusKm,
        socialFilter: payload.socialFilter,
        error,
      });
      throw new HttpsError(
        "internal",
        "Não foi possível buscar jogadores próximos."
      );
    }
  }
);

export const __testing = {
  assertCallerSharingEnabled,
  getAllInChunks,
  mapLocationDoc,
  loadFollowingSet,
  loadBlockedSet,
  loadPublicProfiles,
};

// ==========================================
// FIX #4123: updateMyLocation — ÚNICO caminho de escrita de posição
// ==========================================

/**
 * Cooldown por uid entre atualizações de posição (triangulação exige
 * centros em sequência rápida; 10 min mata as 3 sondagens do repro).
 */
export const LOCATION_UPDATE_COOLDOWN_MS = 10 * 60 * 1000;

/**
 * Velocidade implausível para descartar teletransporte (m/s). Avião
 * comercial ~250 m/s; acima disso o salto não é deslocamento real.
 */
const MAX_PLAUSIBLE_SPEED_MPS = 300;

interface UpdateMyLocationRequest {
  lat: number;
  lng: number;
}

/**
 * Callable server-owner para gravar a posição do caller.
 *
 * FIX #4123: as rules de user_locations passam a bloquear lat/lng do
 * cliente — a posição só entra por aqui, com:
 * - App Check + auth (secureCallable);
 * - cooldown de 10 min por uid (idempotente dentro do cooldown);
 * - checagem de plausibilidade contra a posição anterior (teletransporte
 *   rejeitado);
 * - geohash calculado NO SERVIDOR.
 */
export const updateMyLocation = secureCallable<
  UpdateMyLocationRequest,
  {
    lat: number;
    lng: number;
    geohash: string;
    throttled: boolean;
  }
>(
  {
    appCheck: true,
    consumeAppCheckToken: false,
    rateLimit: {
      maxRequests: 10,
      windowMs: 60 * 1000,
      keyPrefix: "update_my_location",
    },
    auditLogContext: async (request) => ({
      hasLat: isRecord(request.data) && isFiniteNumber(request.data.lat),
      hasLng: isRecord(request.data) && isFiniteNumber(request.data.lng),
    }),
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Login obrigatório.");
    }

    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }
    const lat = request.data.lat;
    const lng = request.data.lng;
    if (
      !isFiniteNumber(lat) || lat < -90 || lat > 90 ||
      !isFiniteNumber(lng) || lng < -180 || lng > 180
    ) {
      throw new HttpsError("invalid-argument", "Coordenadas inválidas.");
    }

    const uid = request.auth.uid;
    const nowMs = Date.now();
    const locationRef = db().doc(`user_locations/${uid}`);
    const currentSnap = await locationRef.get();
    const current = currentSnap.data() ?? {};

    // Cooldown: dentro da janela devolve a posição já gravada sem escrever
    // (o caller tem o mesmo resultado — sondagens repetidas não mudam nada).
    const lastUpdate = current.location_updated_at instanceof Timestamp ?
      current.location_updated_at.toMillis() :
      null;
    if (lastUpdate !== null && nowMs - lastUpdate < LOCATION_UPDATE_COOLDOWN_MS) {
      const storedLat = current.lat;
      const storedLng = current.lng;
      if (
        isFiniteNumber(storedLat) && isFiniteNumber(storedLng) &&
        typeof current.geohash === "string" && current.geohash.length > 0
      ) {
        return {
          lat: storedLat,
          lng: storedLng,
          geohash: current.geohash,
          throttled: true,
        };
      }
      // Doc incompleto: segue para a escrita abaixo.
    }

    // Plausibilidade: teletransporte em relação à posição anterior.
    const prevLat = current.lat;
    const prevLng = current.lng;
    if (
      isFiniteNumber(prevLat) && isFiniteNumber(prevLng) &&
      lastUpdate !== null
    ) {
      const elapsedSeconds = Math.max(
        1,
        (nowMs - lastUpdate) / 1000
      );
      const meters = distanceBetween(
        [prevLat, prevLng],
        [lat, lng]
      ) * 1000;
      if (meters / elapsedSeconds > MAX_PLAUSIBLE_SPEED_MPS) {
        logger.warn("[NEARBY] Posição implausível rejeitada", {
          uid,
          meters,
          elapsedSeconds,
        });
        throw new HttpsError(
          "failed-precondition",
          "Movimento implausível detectado. Tente novamente mais tarde."
        );
      }
    }

    const geohash = geohashForLocation([lat, lng]);
    const payload: Record<string, unknown> = {
      user_id: uid,
      location_sharing_enabled: true,
      lat,
      lng,
      geohash,
      location_updated_at: Timestamp.fromMillis(nowMs),
    };
    if (current.location_consent_at === undefined) {
      payload.location_consent_at = Timestamp.fromMillis(nowMs);
    }

    await locationRef.set(payload, {merge: true});

    return {lat, lng, geohash, throttled: false};
  }
);

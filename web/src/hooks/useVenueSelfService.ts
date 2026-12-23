import { useCallback, useEffect, useState } from 'react';
import {
  collection,
  limit,
  onSnapshot,
  orderBy,
  query,
  where,
} from 'firebase/firestore';
import { getDownloadURL, ref as storageRef, uploadBytes } from 'firebase/storage';
import { useAuth } from '../contexts/AuthContext';
import { getCallable } from '../services/cloudFunctions';
import { db } from '../services/firebase';
import { storage } from '../services/firebaseStorage';
import { createLogger } from '../utils/logger';

const logger = createLogger('useVenueSelfService');

export type CommunityPhotoCategory =
  | 'EXTERIOR'
  | 'PITCH'
  | 'LIGHTING'
  | 'LOCKER_ROOM'
  | 'PARKING'
  | 'PRICE_BOARD'
  | 'OTHER';

export type CommunityPhotoStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export type VenueCommunityPostType =
  | 'RESENHA'
  | 'VAGA_ABERTA'
  | 'ALERTA_QUADRA'
  | 'CONVITE_GRUPO';

export interface CommunityVenuePhoto {
  id: string;
  locationId: string;
  uploaderUid: string;
  uploaderName: string;
  uploaderPhotoUrl: string | null;
  uploaderTier: string;
  photoUrl: string;
  category: CommunityPhotoCategory;
  caption: string | null;
  hasCheckinEvidence: boolean;
  status: CommunityPhotoStatus;
  confirmWeight: number;
  rejectWeight: number;
  confirmCount: number;
  rejectCount: number;
  voters: Record<string, { vote: 'CONFIRM' | 'REJECT'; weight: number }>;
  createdAt: Date | null;
}

export interface VenueCommunityPost {
  id: string;
  locationId: string;
  authorUid: string;
  authorName: string;
  authorPhotoUrl: string | null;
  authorTier: string;
  type: VenueCommunityPostType;
  message: string;
  linkedGroupId: string | null;
  linkedGroupName: string | null;
  likedBy: string[];
  likesCount: number;
  flaggedBy: string[];
  flagsCount: number;
  createdAt: Date | null;
}

export const PHOTO_MAX_BYTES = 5 * 1024 * 1024;
export const PHOTO_ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/webp'] as const;

function mimeToExt(mime: string): string {
  if (mime === 'image/png') return 'png';
  if (mime === 'image/webp') return 'webp';
  return 'jpg';
}

function toDateSafe(value: unknown): Date | null {
  if (!value) return null;
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value;
  if (
    typeof value === 'object' &&
    'toDate' in value &&
    typeof (value as { toDate?: unknown }).toDate === 'function'
  ) {
    const parsed = (value as { toDate: () => Date }).toDate();
    return parsed instanceof Date && !Number.isNaN(parsed.getTime()) ? parsed : null;
  }
  return null;
}

function mapPhotoDoc(id: string, locationId: string, raw: Record<string, unknown>): CommunityVenuePhoto {
  const rawVoters =
    raw.voters && typeof raw.voters === 'object'
      ? (raw.voters as Record<string, { vote?: string; weight?: number }>)
      : {};
  const voters: CommunityVenuePhoto['voters'] = {};
  for (const [uid, entry] of Object.entries(rawVoters)) {
    if (entry && (entry.vote === 'CONFIRM' || entry.vote === 'REJECT')) {
      voters[uid] = {
        vote: entry.vote,
        weight: typeof entry.weight === 'number' ? entry.weight : 1,
      };
    }
  }
  return {
    id,
    locationId,
    uploaderUid: String(raw.uploader_uid || ''),
    uploaderName: String(raw.uploader_name || 'Boleiro'),
    uploaderPhotoUrl: typeof raw.uploader_photo_url === 'string' ? raw.uploader_photo_url : null,
    uploaderTier: String(raw.uploader_tier || 'OLHEIRO'),
    photoUrl: String(raw.photo_url || ''),
    category: (String(raw.category || 'PITCH') as CommunityPhotoCategory),
    caption: typeof raw.caption === 'string' ? raw.caption : null,
    hasCheckinEvidence: raw.has_checkin_evidence === true,
    status: (String(raw.status || 'PENDING') as CommunityPhotoStatus),
    confirmWeight: typeof raw.confirm_weight === 'number' ? raw.confirm_weight : 0,
    rejectWeight: typeof raw.reject_weight === 'number' ? raw.reject_weight : 0,
    confirmCount: typeof raw.confirm_count === 'number' ? raw.confirm_count : 0,
    rejectCount: typeof raw.reject_count === 'number' ? raw.reject_count : 0,
    voters,
    createdAt: toDateSafe(raw.created_at),
  };
}

function mapPostDoc(id: string, locationId: string, raw: Record<string, unknown>): VenueCommunityPost {
  const likedBy = Array.isArray(raw.liked_by)
    ? raw.liked_by.filter((x): x is string => typeof x === 'string')
    : [];
  const flaggedBy = Array.isArray(raw.flagged_by)
    ? raw.flagged_by.filter((x): x is string => typeof x === 'string')
    : [];
  return {
    id,
    locationId,
    authorUid: String(raw.author_uid || ''),
    authorName: String(raw.author_name || 'Boleiro'),
    authorPhotoUrl: typeof raw.author_photo_url === 'string' ? raw.author_photo_url : null,
    authorTier: String(raw.author_tier || 'OLHEIRO'),
    type: (String(raw.type || 'RESENHA') as VenueCommunityPostType),
    message: String(raw.message || ''),
    linkedGroupId: typeof raw.linked_group_id === 'string' ? raw.linked_group_id : null,
    linkedGroupName: typeof raw.linked_group_name === 'string' ? raw.linked_group_name : null,
    likedBy,
    likesCount: typeof raw.likes_count === 'number' ? raw.likes_count : likedBy.length,
    flaggedBy,
    flagsCount: typeof raw.flags_count === 'number' ? raw.flags_count : flaggedBy.length,
    createdAt: toDateSafe(raw.created_at),
  };
}

const PHOTO_MAX_DIMENSION = 1600;
const PHOTO_COMPRESS_QUALITY = 0.85;

/**
 * Strips EXIF metadata via Canvas re-encoding, caps max edge at 1600px,
 * and computes SHA-256 hex digest for server-side duplicate protection.
 */
async function normalizeCommunityPhotoFile(
  file: File,
): Promise<{ blob: Blob; contentType: string; contentHash: string | null }> {
  let blob: Blob = file;
  let contentType = file.type;

  try {
    if (
      typeof document !== 'undefined' &&
      typeof createImageBitmap === 'function'
    ) {
      const bitmap = await createImageBitmap(file);
      const scale = Math.min(1, PHOTO_MAX_DIMENSION / Math.max(bitmap.width, bitmap.height));
      const targetW = Math.max(1, Math.round(bitmap.width * scale));
      const targetH = Math.max(1, Math.round(bitmap.height * scale));
      const canvas = document.createElement('canvas');
      canvas.width = targetW;
      canvas.height = targetH;
      const ctx = canvas.getContext('2d');
      if (ctx) {
        ctx.drawImage(bitmap, 0, 0, targetW, targetH);
        const encoded = await new Promise<Blob | null>((resolve) =>
          canvas.toBlob(resolve, 'image/webp', PHOTO_COMPRESS_QUALITY),
        );
        if (encoded && encoded.size > 0 && encoded.size <= PHOTO_MAX_BYTES) {
          blob = encoded;
          contentType = 'image/webp';
        }
      }
      if (typeof bitmap.close === 'function') bitmap.close();
    }
  } catch (err) {
    logger.warn('Fallback sem re-encode de imagem', err);
  }

  let contentHash: string | null = null;
  try {
    if (typeof crypto !== 'undefined' && crypto.subtle && typeof blob.arrayBuffer === 'function') {
      const buffer = await blob.arrayBuffer();
      const digest = await crypto.subtle.digest('SHA-256', buffer);
      contentHash = Array.from(new Uint8Array(digest))
        .map((b) => b.toString(16).padStart(2, '0'))
        .join('');
    }
  } catch (err) {
    logger.warn('Fallback sem hash SHA-256', err);
  }

  return { blob, contentType, contentHash };
}

const submitPhotoCallable = getCallable<
  {
    locationId: string;
    photoUrl: string;
    storagePath: string;
    contentHash?: string;
    category: CommunityPhotoCategory;
    caption?: string;
    isCoverCandidate?: boolean;
  },
  {
    photoId: string;
    status: CommunityPhotoStatus;
    promotedToGallery: boolean;
    hasCheckinEvidence: boolean;
    pointsAwarded: number;
    xp_awarded?: number;
    daily_cap_reached?: boolean;
  }
>('submitCommunityVenuePhoto');

const votePhotoCallable = getCallable<
  { locationId: string; photoId: string; vote: 'CONFIRM' | 'REJECT' },
  {
    photoId: string;
    status: CommunityPhotoStatus;
    confirmWeight: number;
    rejectWeight: number;
    xp_awarded?: number;
    daily_cap_reached?: boolean;
  }
>('voteCommunityVenuePhoto');

const postMessageCallable = getCallable<
  {
    locationId: string;
    type: VenueCommunityPostType;
    message: string;
    linkedGroupId?: string;
    linkedGroupName?: string;
  },
  {
    postId: string;
    status: string;
    pointsAwarded: number;
    xp_awarded?: number;
    daily_cap_reached?: boolean;
  }
>('postVenueCommunityMessage');

const reactMessageCallable = getCallable<
  { locationId: string; postId: string; action: 'LIKE' | 'FLAG' },
  { postId: string; status: string; likesCount: number; flagsCount: number; likedByMe: boolean }
>('reactVenueCommunityMessage');

export function useVenueSelfService(locationId: string | undefined) {
  const { user } = useAuth();
  const [photos, setPhotos] = useState<CommunityVenuePhoto[]>([]);
  const [posts, setPosts] = useState<VenueCommunityPost[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [uploadingPhoto, setUploadingPhoto] = useState(false);
  const [postingMessage, setPostingMessage] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);

  useEffect(() => {
    if (!locationId || !user?.id) {
      setPhotos([]);
      setPosts([]);
      setLoading(false);
      setError(null);
      return;
    }

    setLoading(true);
    setError(null);
    let photosLoaded = false;
    let postsLoaded = false;
    const markDone = () => {
      if (photosLoaded && postsLoaded) setLoading(false);
    };

    const photosQuery = query(
      collection(db, 'locations', locationId, 'community_photos'),
      where('status', 'in', ['APPROVED', 'PENDING']),
      orderBy('created_at', 'desc'),
      limit(24),
    );

    const postsQuery = query(
      collection(db, 'locations', locationId, 'community_posts'),
      where('status', '==', 'ACTIVE'),
      orderBy('created_at', 'desc'),
      limit(30),
    );

    const unsubPhotos = onSnapshot(
      photosQuery,
      (snap) => {
        setPhotos(
          snap.docs.map((docSnap) =>
            mapPhotoDoc(docSnap.id, locationId, docSnap.data() as Record<string, unknown>),
          ),
        );
        photosLoaded = true;
        markDone();
      },
      (err) => {
        logger.error('Erro ao ouvir fotos comunitárias', err);
        setError('Não foi possível carregar as fotos da comunidade.');
        photosLoaded = true;
        markDone();
      },
    );

    const unsubPosts = onSnapshot(
      postsQuery,
      (snap) => {
        setPosts(
          snap.docs.map((docSnap) =>
            mapPostDoc(docSnap.id, locationId, docSnap.data() as Record<string, unknown>),
          ),
        );
        postsLoaded = true;
        markDone();
      },
      (err) => {
        logger.error('Erro ao ouvir resenha da quadra', err);
        setError('Não foi possível carregar a resenha da quadra.');
        postsLoaded = true;
        markDone();
      },
    );

    return () => {
      unsubPhotos();
      unsubPosts();
    };
  }, [locationId, user?.id]);

  const uploadCommunityPhoto = useCallback(
    async (
      file: File,
      category: CommunityPhotoCategory,
      caption?: string,
      isCoverCandidate?: boolean,
    ) => {
      if (!locationId || !user?.id) {
        throw new Error('Entre na sua conta para enviar fotos da quadra.');
      }
      if (!PHOTO_ALLOWED_TYPES.includes(file.type as (typeof PHOTO_ALLOWED_TYPES)[number])) {
        throw new Error('Envie uma imagem JPG, PNG ou WebP.');
      }
      if (file.size > PHOTO_MAX_BYTES) {
        throw new Error('A foto deve ter no máximo 5 MB.');
      }

      setUploadingPhoto(true);
      try {
        const normalized = await normalizeCommunityPhotoFile(file);
        const ext = mimeToExt(normalized.contentType);
        const storagePath = `locations/${locationId}/community_photos/${user.id}/${Date.now()}.${ext}`;
        const fileRef = storageRef(storage, storagePath);
        await uploadBytes(fileRef, normalized.blob, { contentType: normalized.contentType });
        const photoUrl = await getDownloadURL(fileRef);

        const res = await submitPhotoCallable({
          locationId,
          photoUrl,
          storagePath,
          contentHash: normalized.contentHash || undefined,
          category,
          caption: caption?.trim() || undefined,
          isCoverCandidate: isCoverCandidate === true,
        });
        return res.data;
      } finally {
        setUploadingPhoto(false);
      }
    },
    [locationId, user?.id],
  );

  const votePhoto = useCallback(
    async (photoId: string, vote: 'CONFIRM' | 'REJECT') => {
      if (!locationId) return null;
      setBusyId(photoId);
      try {
        const res = await votePhotoCallable({ locationId, photoId, vote });
        return res.data;
      } finally {
        setBusyId(null);
      }
    },
    [locationId],
  );

  const postMessage = useCallback(
    async (type: VenueCommunityPostType, message: string) => {
      if (!locationId) return null;
      const trimmed = message.trim();
      if (trimmed.length < 5) {
        throw new Error('Escreva ao menos 5 caracteres.');
      }
      setPostingMessage(true);
      try {
        const res = await postMessageCallable({
          locationId,
          type,
          message: trimmed,
        });
        return res.data;
      } finally {
        setPostingMessage(false);
      }
    },
    [locationId],
  );

  const reactMessage = useCallback(
    async (postId: string, action: 'LIKE' | 'FLAG') => {
      if (!locationId) return null;
      setBusyId(postId);
      try {
        const res = await reactMessageCallable({ locationId, postId, action });
        return res.data;
      } finally {
        setBusyId(null);
      }
    },
    [locationId],
  );

  return {
    photos,
    posts,
    loading,
    error,
    uploadingPhoto,
    postingMessage,
    busyId,
    uploadCommunityPhoto,
    votePhoto,
    postMessage,
    reactMessage,
  };
}

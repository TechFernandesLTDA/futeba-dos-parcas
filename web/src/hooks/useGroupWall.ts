import { useState, useEffect, useCallback, useRef } from 'react';
import {
  collection,
  doc,
  onSnapshot,
  query,
  orderBy,
  limit,
  startAfter,
  getDoc,
  getDocFromServer,
  getDocs,
  addDoc,
  updateDoc,
  serverTimestamp,
  DocumentData,
  QueryDocumentSnapshot,
  writeBatch,
} from 'firebase/firestore';
import { deleteObject, getMetadata, ref as storageRef } from 'firebase/storage';
import { useAuth } from '../contexts/AuthContext';
import { useToast } from '../contexts/ToastContext';
import { db } from '../services/firebase';
import { storage } from '../services/firebaseStorage';
import { getFirestoreErrorMessage, getFunctionErrorMessage } from '../utils/firebaseErrors';
import { snakeToCamel, toDate } from '../utils/firestoreHelpers';
import { createLogger } from '../utils/logger';
import {
  refreshFirebaseUploadCredentials,
  uploadImageWithStorageAuthRetry,
} from '../utils/storageUpload';
import { useTranslation } from 'react-i18next';
import { mergeRealtimePageById } from './realtimePageMerge';
import { getWallMediaType } from '../utils/wallMedia';
import { createGroupWallMediaDraft } from '../services/groupWallMediaService';
import {
  createGroupWallMediaOutboxFingerprint,
  GroupWallMediaOutbox,
  type GroupWallMediaOutboxEntry,
} from '../utils/groupWallMediaOutbox';

const logger = createLogger('useGroupWall');

const POST_PAGE_SIZE = 20;
const MAX_TEXT_LENGTH = 500;
const MAX_IMAGE_SIZE_BYTES = 10 * 1024 * 1024;
const MAX_VIDEO_SIZE_BYTES = 25 * 1024 * 1024;
const MEDIA_PROCESSING_TIMEOUT_MS = 180_000;
const MEDIA_UPLOAD_RECONCILE_DELAYS_MS = [0, 500, 1500] as const;

let wallMediaOutbox: GroupWallMediaOutbox | null = null;

function getWallMediaOutbox() {
  wallMediaOutbox ??= new GroupWallMediaOutbox();
  return wallMediaOutbox;
}

async function removeWallMediaOutboxEntry(ownerUid: string, groupId: string) {
  try {
    await getWallMediaOutbox().remove(ownerUid, groupId);
  } catch (error) {
    // IndexedDB is a resilience layer. Quota/private-mode failures must never
    // turn a successful server publication into a visible error.
    logger.warn('Não foi possível remover a intenção local do Mural', error);
  }
}

type WallMediaDraftStatus = 'AWAITING_UPLOAD' | 'PROCESSING' | 'READY' | 'REJECTED' | 'EXPIRED';

function createWallMediaRequestId() {
  if (typeof globalThis.crypto?.randomUUID === 'function') return globalThis.crypto.randomUUID();
  const bytes = new Uint8Array(16);
  if (typeof globalThis.crypto?.getRandomValues === 'function') {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let index = 0; index < bytes.length; index += 1) {
      bytes[index] = Math.floor(Math.random() * 256);
    }
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = [...bytes].map((value) => value.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

interface CreateWallPostOptions {
  imageFile?: File;
  mediaFile?: File;
  highlightRef?: { gameId: string; highlightId: string };
}

export interface RestoredWallMediaDraft {
  text: string;
  mediaFile: File;
  highlightRef: { gameId: string; highlightId: string } | null;
  fingerprint: string;
  expiresAt: number;
}

export interface WallPost {
  id: string;
  groupId: string;
  authorId: string;
  authorName: string;
  authorPhotoUrl: string | null;
  text: string;
  mediaUrl: string | null;
  mediaPath: string | null;
  mediaType: string | null;
  thumbnailPath: string | null;
  thumbnailUrl?: string | null;
  highlightRef: { gameId: string; highlightId: string } | null;
  pinned: boolean;
  pinnedBy: string | null;
  createdAt?: Date;
  updatedAt?: Date;
  editedAt?: Date;
  deletedBy: string | null;
  deletedAt: Date | null;
  reactions: Record<string, string[]> | null;
  commentsCount: number;
}

export function mapPost(docSnap: QueryDocumentSnapshot<DocumentData>): WallPost {
  const raw = docSnap.data() as Record<string, unknown>;
  const converted = snakeToCamel<Record<string, unknown>>(raw);
  return {
    id: docSnap.id,
    groupId: (converted.groupId as string) ?? (raw.group_id as string) ?? '',
    authorId: (converted.authorId as string) ?? (raw.author_id as string) ?? '',
    authorName: (converted.authorName as string) ?? (raw.author_name as string) ?? 'Jogador',
    authorPhotoUrl: (converted.authorPhotoUrl as string | null) ?? (raw.author_photo_url as string | null) ?? null,
    text: (converted.text as string) ?? (raw.text as string) ?? '',
    mediaUrl: (converted.mediaUrl as string | null) ?? (raw.media_url as string | null) ?? null,
    mediaPath: (converted.mediaPath as string | null) ?? (raw.media_path as string | null) ?? null,
    mediaType: (converted.mediaType as string | null) ?? (raw.media_type as string | null) ?? null,
    thumbnailPath: (converted.thumbnailPath as string | null) ?? (raw.thumbnail_path as string | null) ?? null,
    thumbnailUrl: (converted.thumbnailUrl as string | null) ?? (raw.thumbnail_url as string | null) ?? null,
    highlightRef: (converted.highlightRef as { gameId: string; highlightId: string } | null) ??
      ((raw.highlight_ref as { game_id?: unknown; highlight_id?: unknown } | undefined)
        ? {
            gameId: String((raw.highlight_ref as { game_id?: unknown }).game_id),
            highlightId: String((raw.highlight_ref as { highlight_id?: unknown }).highlight_id),
          }
        : null) ??
      null,
    pinned: (converted.pinned as boolean) ?? (raw.pinned as boolean) ?? false,
    pinnedBy: (converted.pinnedBy as string | null) ?? (raw.pinned_by as string | null) ?? null,
    createdAt: toDate(raw.created_at as never) ?? (docSnap.metadata?.hasPendingWrites ? new Date() : undefined),
    updatedAt: toDate(raw.updated_at as never),
    editedAt: toDate(raw.edited_at as never),
    deletedBy: (converted.deletedBy as string | null) ?? (raw.deleted_by as string | null) ?? null,
    deletedAt: toDate(raw.deleted_at as never) ?? null,
    reactions: (converted.reactions as Record<string, string[]> | null) ?? (raw.reactions as Record<string, string[]> | null) ?? null,
    commentsCount: (converted.commentsCount as number) ?? (raw.comments_count as number) ?? 0,
  };
}

function wallMediaDraftErrorMessage(status: WallMediaDraftStatus, data: Record<string, unknown>) {
  if (typeof data.error_message === 'string' && data.error_message.trim()) return data.error_message;
  return status === 'EXPIRED'
    ? 'O envio expirou. Tente novamente.'
    : 'A mídia não é compatível. Use MP4 com vídeo H.264 e áudio AAC.';
}

function wallMediaDraftTerminalError(status: 'REJECTED' | 'EXPIRED', data: Record<string, unknown>) {
  const error = new Error(wallMediaDraftErrorMessage(status, data)) as Error & { code: string };
  error.code = `wall-media/${status.toLowerCase()}`;
  return error;
}

function wallMediaDraftMissingError() {
  const error = new Error('O envio de mídia não foi encontrado. Tente novamente.') as Error & { code: string };
  error.code = 'wall-media/draft-not-found';
  return error;
}

function wallMediaDraftStatus(data: Record<string, unknown>): WallMediaDraftStatus | null {
  const status = typeof data.status === 'string' ? data.status : '';
  return ['AWAITING_UPLOAD', 'PROCESSING', 'READY', 'REJECTED', 'EXPIRED'].includes(status)
    ? status as WallMediaDraftStatus
    : null;
}

export type WallMediaUploadReconciliation =
  | { kind: 'accepted'; status: 'READY' | 'PROCESSING' | 'OBJECT_PRESENT' }
  | { kind: 'retry' }
  | { kind: 'terminal'; error: Error }
  | { kind: 'inconclusive' };

function storageErrorCode(error: unknown) {
  return typeof error === 'object' && error !== null && 'code' in error
    ? String((error as { code?: unknown }).code)
    : '';
}

/**
 * Confirms the server-side draft and Storage object before a failed resumable
 * upload is allowed to fall back. Retry is returned only after stable,
 * repeated AWAITING_UPLOAD + object-not-found observations.
 */
export async function reconcileWallMediaUpload(
  groupId: string,
  postId: string,
  uploadPath: string,
): Promise<WallMediaUploadReconciliation> {
  for (const delayMs of MEDIA_UPLOAD_RECONCILE_DELAYS_MS) {
    if (delayMs > 0) await new Promise((resolve) => setTimeout(resolve, delayMs));

    let draftSnapshot;
    try {
      draftSnapshot = await getDocFromServer(doc(db, 'groups', groupId, 'wall_post_drafts', postId));
    } catch (error) {
      logger.warn('Não foi possível consultar o draft no servidor durante a reconciliação', error);
      return { kind: 'inconclusive' };
    }

    if (!draftSnapshot.exists()) {
      return { kind: 'terminal', error: wallMediaDraftMissingError() };
    }

    const draftData = draftSnapshot.data() as Record<string, unknown>;
    const status = wallMediaDraftStatus(draftData);
    if (status === 'READY' || status === 'PROCESSING') {
      return { kind: 'accepted', status };
    }
    if (status === 'REJECTED' || status === 'EXPIRED') {
      return { kind: 'terminal', error: wallMediaDraftTerminalError(status, draftData) };
    }
    if (status !== 'AWAITING_UPLOAD') {
      return { kind: 'inconclusive' };
    }

    try {
      await getMetadata(storageRef(storage, uploadPath));
      return { kind: 'accepted', status: 'OBJECT_PRESENT' };
    } catch (error) {
      if (storageErrorCode(error) !== 'storage/object-not-found') {
        logger.warn('Não foi possível consultar os metadados do upload durante a reconciliação', error);
        return { kind: 'inconclusive' };
      }
    }
  }

  return { kind: 'retry' };
}

async function waitForWallMediaDraft(
  groupId: string,
  postId: string,
  onProcessing?: () => void,
): Promise<void> {
  await new Promise<void>((resolve, reject) => {
    let unsubscribe: () => void = () => undefined;
    let settled = false;
    const finish = (callback: () => void) => {
      if (settled) return;
      settled = true;
      clearTimeout(timeoutId);
      unsubscribe();
      callback();
    };
    const timeoutId = setTimeout(() => {
      finish(() => reject(new Error('A mídia continua em processamento. Ela aparecerá no mural assim que estiver pronta.')));
    }, MEDIA_PROCESSING_TIMEOUT_MS);

    unsubscribe = onSnapshot(
      doc(db, 'groups', groupId, 'wall_post_drafts', postId),
      (snapshot) => {
        if (!snapshot.exists()) {
          // A primeira emissão pode vir apenas do cache local, que ainda não conhece
          // o draft criado pela callable. Só trate como ausente após confirmação do servidor.
          if (snapshot.metadata.fromCache) return;
          finish(() => reject(wallMediaDraftMissingError()));
          return;
        }
        const data = snapshot.data() as Record<string, unknown>;
        const status = wallMediaDraftStatus(data);
        if (status === 'PROCESSING') onProcessing?.();
        if (status === 'READY') finish(resolve);
        if (status === 'REJECTED' || status === 'EXPIRED') {
          finish(() => reject(wallMediaDraftTerminalError(status, data)));
        }
      },
      (error) => finish(() => reject(error)),
    );
  });
}

async function deleteWallMediaPaths(paths: Array<string | null | undefined>) {
  const uniquePaths = [...new Set(paths.filter((path): path is string => Boolean(path)))];

  await Promise.all(
    uniquePaths.map(async (path) => {
      try {
        await deleteObject(storageRef(storage, path));
      } catch (err) {
        const code = typeof err === 'object' && err && 'code' in err ? String(err.code) : '';
        if (code !== 'storage/object-not-found') {
          logger.warn('Erro ao deletar mídia do mural:', err);
        }
      }
    }),
  );
}

export async function createWallPostDocument(params: {
  groupId: string;
  currentUserUid: string;
  authorName: string;
  authorPhotoUrl: string | null;
  text: string;
  options?: CreateWallPostOptions;
  refreshCredentials?: () => Promise<void>;
  onUploadProgress?: (percentage: number) => void;
  onUploadRetrying?: () => void;
  onUploading?: () => void;
  onProcessing?: () => void;
  clientRequestId?: string;
}) {
  const {
    groupId,
    currentUserUid,
    authorName,
    authorPhotoUrl,
    text,
    options,
    refreshCredentials,
    onUploadProgress,
    onUploadRetrying,
    onUploading,
    onProcessing,
    clientRequestId,
  } = params;
  const cleanText = text.trim();
  const mediaFile = options?.mediaFile ?? options?.imageFile;

  if (cleanText.length === 0 && !mediaFile) {
    throw new Error('Adicione uma mensagem, foto ou vídeo.');
  }
  if (cleanText.length > MAX_TEXT_LENGTH) {
    throw new Error(`Máximo ${MAX_TEXT_LENGTH} caracteres.`);
  }

  if (mediaFile) {
    const mediaType = getWallMediaType(mediaFile);
    const isVideo = mediaType === 'video/mp4';
    if (!mediaType) throw new Error('Formato inválido. Use JPG, PNG, WebP ou vídeo MP4.');
    const maxSize = isVideo ? MAX_VIDEO_SIZE_BYTES : MAX_IMAGE_SIZE_BYTES;
    if (mediaFile.size >= maxSize) {
      throw new Error(isVideo ? 'Vídeo muito grande. O limite é 25MB.' : 'Imagem muito grande. O limite é 10MB.');
    }
    if (!clientRequestId) throw new Error('Não foi possível identificar este envio. Tente novamente.');

    const draft = await createGroupWallMediaDraft({
      groupId,
      text: cleanText,
      declaredContentType: mediaType,
      sizeBytes: mediaFile.size,
      fileName: mediaFile.name,
      clientRequestId,
      highlightRef: options?.highlightRef ?? null,
    });
    if (mediaFile.size >= draft.maxBytes) {
      throw new Error('A mídia excede o limite permitido pelo servidor.');
    }
    if (draft.uploadPath.split('/')[4] !== currentUserUid) {
      throw new Error('O servidor retornou um caminho de mídia inválido.');
    }
    if (draft.duplicate) {
      const existingDraft = await getDoc(doc(db, 'groups', groupId, 'wall_post_drafts', draft.postId));
      if (!existingDraft.exists()) {
        throw new Error('Não foi possível recuperar este envio. Tente novamente.');
      }
      const data = existingDraft.data() as Record<string, unknown>;
      const status = wallMediaDraftStatus(data);
      if (status === 'READY') {
        return { postId: draft.postId, pipelineVersion: draft.pipelineVersion };
      }
      if (status === 'PROCESSING') {
        onProcessing?.();
        await waitForWallMediaDraft(groupId, draft.postId, onProcessing);
        return { postId: draft.postId, pipelineVersion: draft.pipelineVersion };
      }
      if (status === 'REJECTED' || status === 'EXPIRED') {
        throw wallMediaDraftTerminalError(status, data);
      }
      if (status !== 'AWAITING_UPLOAD') {
        throw new Error('O estado deste envio é inválido. Tente novamente.');
      }
    }
    onUploading?.();
    const reconciliationState: { last: WallMediaUploadReconciliation | null } = { last: null };
    try {
      await uploadImageWithStorageAuthRetry(storageRef(storage, draft.uploadPath), mediaFile, {
        ...(refreshCredentials ? { refreshCredentials } : {}),
        ...(onUploadProgress ? { onProgress: onUploadProgress } : {}),
        ...(onUploadRetrying ? { onRetrying: onUploadRetrying } : {}),
        contentType: mediaType,
        shouldRetryAfterError: async () => {
          reconciliationState.last = await reconcileWallMediaUpload(groupId, draft.postId, draft.uploadPath);
          if (reconciliationState.last.kind === 'terminal') throw reconciliationState.last.error;
          return reconciliationState.last.kind === 'retry';
        },
      });
    } catch (uploadError) {
      // A perda de uma resposta não prova que o upload falhou. Reutiliza uma
      // decisão autoritativa feita pelo gate ou consulta draft + metadata agora.
      const recovered = reconciliationState.last && reconciliationState.last.kind !== 'retry'
        ? reconciliationState.last
        : await reconcileWallMediaUpload(groupId, draft.postId, draft.uploadPath);
      if (recovered?.kind === 'accepted' && recovered.status === 'READY') {
        return { postId: draft.postId, pipelineVersion: draft.pipelineVersion };
      }
      if (recovered?.kind === 'accepted') {
        onProcessing?.();
        await waitForWallMediaDraft(groupId, draft.postId, onProcessing);
        return { postId: draft.postId, pipelineVersion: draft.pipelineVersion };
      }
      if (recovered?.kind === 'terminal') throw recovered.error;
      throw uploadError;
    }
    onProcessing?.();
    await waitForWallMediaDraft(groupId, draft.postId, onProcessing);
    return { postId: draft.postId, pipelineVersion: draft.pipelineVersion };
  }

  const created = await addDoc(collection(db, 'groups', groupId, 'wall_posts'), {
      group_id: groupId,
      author_id: currentUserUid,
      author_name: authorName,
      author_photo_url: authorPhotoUrl,
      text: cleanText,
      media_url: null,
      media_path: null,
      media_type: null,
      thumbnail_path: null,
      highlight_ref: options?.highlightRef ?? null,
      pinned: false,
      pinned_by: null,
      pinned_at: null,
      reactions: {},
      comments_count: 0,
      created_at: serverTimestamp(),
      updated_at: serverTimestamp(),
      edited_at: null,
      deleted_by: null,
      deleted_at: null,
    });
  return { postId: created.id, pipelineVersion: 0 };
}

async function softDeleteWallPost(groupId: string, currentUserUid: string, post: WallPost) {
  const batch = writeBatch(db);
  const postRef = doc(db, 'groups', groupId, 'wall_posts', post.id);
  batch.update(postRef, {
    deleted_by: currentUserUid,
    deleted_at: serverTimestamp(),
    updated_at: serverTimestamp(),
  });

  await batch.commit();
  await deleteWallMediaPaths([post.mediaPath, post.thumbnailPath]);
}

export function useGroupWall(groupId?: string) {
  const { currentUser, user } = useAuth();
  const { showError } = useToast();
  const [posts, setPosts] = useState<WallPost[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [retryCount, setRetryCount] = useState(0);
  const newestDocRef = useRef<QueryDocumentSnapshot<DocumentData> | null>(null);
  const oldestDocRef = useRef<QueryDocumentSnapshot<DocumentData> | null>(null);
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;

  const retry = useCallback(() => {
    setRetryCount((current) => current + 1);
  }, []);

  useEffect(() => {
    if (!groupId) {
      setPosts([]);
      setError(null);
      setHasMore(false);
      newestDocRef.current = null;
      oldestDocRef.current = null;
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    setPosts([]);
    newestDocRef.current = null;
    oldestDocRef.current = null;

    const q = query(
      collection(db, 'groups', groupId, 'wall_posts'),
      orderBy('created_at', 'desc'),
      limit(POST_PAGE_SIZE),
    );

    const unsubscribe = onSnapshot(
      q,
      (snapshot) => {
        const snapshotIds = snapshot.docs.map((docSnap) => docSnap.id);
        const data = snapshot.docs.map(mapPost).filter((post) => post.deletedAt === null);
        setPosts((prev) => mergeRealtimePageById(prev, data, snapshotIds, 'prepend'));
        setHasMore(snapshot.size === POST_PAGE_SIZE);
        if (snapshot.docs.length > 0) {
          newestDocRef.current = snapshot.docs[0];
          oldestDocRef.current = snapshot.docs[snapshot.docs.length - 1];
        }
        setLoading(false);
      },
      (err) => {
        logger.error('Erro no listener do mural do grupo:', err);
        const message = getFirestoreErrorMessage(err);
        setError(message);
        setLoading(false);
        showErrorRef.current(message);
      },
    );

    return () => unsubscribe();
  }, [groupId, retryCount]);

  const loadMore = useCallback(async () => {
    if (!groupId || !oldestDocRef.current || loadingMore || !hasMore) return;
    setLoadingMore(true);
    try {
      const q = query(
        collection(db, 'groups', groupId, 'wall_posts'),
        orderBy('created_at', 'desc'),
        startAfter(oldestDocRef.current),
        limit(POST_PAGE_SIZE),
      );
      const snap = await getDocs(q);
      const older = snap.docs.map(mapPost).filter((post) => post.deletedAt === null);
      if (snap.docs.length > 0) {
        oldestDocRef.current = snap.docs[snap.docs.length - 1];
      }
      setHasMore(snap.size === POST_PAGE_SIZE);
      setPosts((prev) => mergeRealtimePageById(
        prev,
        older,
        snap.docs.map((docSnap) => docSnap.id),
        'append',
      ));
    } catch (err) {
      logger.error('Erro ao paginar posts antigos:', err);
      const message = getFirestoreErrorMessage(err);
      setError(message);
      showErrorRef.current(message);
    } finally {
      setLoadingMore(false);
    }
  }, [groupId, loadingMore, hasMore]);

  const createPost = useCallback(
    async (text: string, options?: CreateWallPostOptions) => {
      if (!groupId || !currentUser?.uid) throw new Error('Grupo não encontrado.');
      await createWallPostDocument({
        groupId,
        currentUserUid: currentUser.uid,
        authorName: user?.name || currentUser.displayName || 'Jogador',
        authorPhotoUrl: user?.photoUrl ?? currentUser.photoURL ?? null,
        text,
        options,
        refreshCredentials: () => refreshFirebaseUploadCredentials(currentUser),
      });
    },
    [groupId, currentUser, user],
  );

  const editPost = useCallback(
    async (postId: string, text: string) => {
      if (!groupId || !currentUser?.uid) throw new Error('Grupo não encontrado.');
      const cleanText = text.trim();
      if (cleanText.length < 1 || cleanText.length > MAX_TEXT_LENGTH) {
        throw new Error(`O texto deve ter entre 1 e ${MAX_TEXT_LENGTH} caracteres.`);
      }
      await updateDoc(doc(db, 'groups', groupId, 'wall_posts', postId), {
        text: cleanText,
        edited_at: serverTimestamp(),
        updated_at: serverTimestamp(),
      });
    },
    [groupId, currentUser],
  );

  const togglePin = useCallback(
    async (postId: string, pinned: boolean) => {
      if (!groupId || !currentUser?.uid) throw new Error('Grupo não encontrado.');
      await updateDoc(doc(db, 'groups', groupId, 'wall_posts', postId), {
        pinned,
        pinned_by: pinned ? currentUser.uid : null,
        pinned_at: pinned ? serverTimestamp() : null,
        updated_at: serverTimestamp(),
      });
    },
    [groupId, currentUser],
  );

  const deletePost = useCallback(
    async (post: WallPost) => {
      if (!groupId || !currentUser?.uid) throw new Error('Grupo não encontrado.');
      await softDeleteWallPost(groupId, currentUser.uid, post);
    },
    [groupId, currentUser],
  );

  return {
    posts,
    loading,
    error,
    hasMore,
    loadingMore,
    loadMore,
    retry,
    createPost,
    editPost,
    togglePin,
    deletePost,
    currentUserId: currentUser?.uid,
  };
}

export function useCreateWallPost(groupId?: string) {
  const { currentUser, user } = useAuth();
  const { showError, showSuccess } = useToast();
  const { t } = useTranslation();
  const [sending, setSending] = useState(false);
  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [mediaPhase, setMediaPhase] = useState<'preparing' | 'uploading' | 'processing' | null>(null);
  const [restoredMediaDraft, setRestoredMediaDraft] = useState<RestoredWallMediaDraft | null>(null);
  const createOperationRef = useRef(0);
  const pendingMediaIntentRef = useRef<{ fingerprint: string; requestId: string } | null>(null);

  const applyRestoredOutboxEntry = useCallback((entry: GroupWallMediaOutboxEntry) => {
    pendingMediaIntentRef.current = {
      fingerprint: entry.fingerprint,
      requestId: entry.clientRequestId,
    };
    setRestoredMediaDraft({
      text: entry.text,
      mediaFile: entry.file,
      highlightRef: entry.highlightRef,
      fingerprint: entry.fingerprint,
      expiresAt: entry.expiresAt,
    });
  }, []);

  useEffect(() => {
    const ownerUid = currentUser?.uid;
    if (!groupId || !ownerUid) {
      createOperationRef.current += 1;
      pendingMediaIntentRef.current = null;
      setRestoredMediaDraft(null);
      setSending(false);
      setUploadProgress(null);
      setMediaPhase(null);
      return undefined;
    }

    // Invalida callbacks do grupo/usuário anterior antes de restaurar a nova
    // chave da outbox. A operação antiga pode terminar no servidor, mas não
    // pode limpar nem notificar o composer atual.
    createOperationRef.current += 1;
    pendingMediaIntentRef.current = null;
    setRestoredMediaDraft(null);
    setSending(false);
    setUploadProgress(null);
    setMediaPhase(null);
    let cancelled = false;
    const operationAtRestoreStart = createOperationRef.current;
    void getWallMediaOutbox().restore(ownerUid, groupId).then((entry) => {
      if (cancelled || !entry || createOperationRef.current !== operationAtRestoreStart) return;
      applyRestoredOutboxEntry(entry);
    }).catch((error) => {
      logger.warn('A outbox local do Mural não pôde ser restaurada', error);
    });
    return () => {
      cancelled = true;
    };
  }, [applyRestoredOutboxEntry, currentUser?.uid, groupId]);

  const discardRestoredMediaDraft = useCallback(async () => {
    const ownerUid = currentUser?.uid;
    pendingMediaIntentRef.current = null;
    setRestoredMediaDraft(null);
    if (ownerUid && groupId) await removeWallMediaOutboxEntry(ownerUid, groupId);
  }, [currentUser?.uid, groupId]);

  const create = useCallback(
    async (text: string, options?: CreateWallPostOptions) => {
      const cleanText = text.trim();
      if (!groupId || !currentUser?.uid) {
        const error = new Error('Grupo não encontrado.');
        showError(error.message);
        throw error;
      }
      if (cleanText.length === 0 && !(options?.mediaFile ?? options?.imageFile)) {
        const error = new Error(t('groupWall.textRequired'));
        showError(error.message);
        throw error;
      }

      const mediaFile = options?.mediaFile ?? options?.imageFile;
      const mediaFingerprint = mediaFile
        ? createGroupWallMediaOutboxFingerprint({
            groupId,
            text: cleanText,
            file: mediaFile,
            mediaType: getWallMediaType(mediaFile),
            highlightRef: options?.highlightRef ?? null,
          })
        : null;
      if (mediaFingerprint && pendingMediaIntentRef.current?.fingerprint !== mediaFingerprint) {
        pendingMediaIntentRef.current = { fingerprint: mediaFingerprint, requestId: createWallMediaRequestId() };
      }
      const mediaRequestId = mediaFile ? pendingMediaIntentRef.current?.requestId : undefined;
      const operationId = createOperationRef.current + 1;
      createOperationRef.current = operationId;
      setSending(true);
      setUploadProgress(mediaFile ? 0 : null);
      setMediaPhase(mediaFile ? 'preparing' : null);
      try {
        if (mediaFile && mediaFingerprint && mediaRequestId) {
          try {
            const persisted = await getWallMediaOutbox().put({
              ownerUid: currentUser.uid,
              groupId,
              text: cleanText,
              file: mediaFile,
              fingerprint: mediaFingerprint,
              clientRequestId: mediaRequestId,
              highlightRef: options?.highlightRef ?? null,
              ...(restoredMediaDraft?.fingerprint === mediaFingerprint
                ? { expiresAt: restoredMediaDraft.expiresAt }
                : {}),
            });
            if (createOperationRef.current === operationId) {
              applyRestoredOutboxEntry(persisted);
            }
          } catch (outboxError) {
            logger.warn('Não foi possível persistir a intenção de mídia do Mural', outboxError);
          }
        }
        await createWallPostDocument({
          groupId,
          currentUserUid: currentUser.uid,
          authorName: user?.name || currentUser.displayName || 'Jogador',
          authorPhotoUrl: user?.photoUrl ?? currentUser.photoURL ?? null,
          text: cleanText,
          options,
          refreshCredentials: () => refreshFirebaseUploadCredentials(currentUser),
          onUploadProgress: mediaFile
            ? (percentage) => {
                if (createOperationRef.current === operationId) {
                  setUploadProgress(percentage);
                }
              }
            : undefined,
          onUploadRetrying: mediaFile ? () => {
            if (createOperationRef.current === operationId) {
              setUploadProgress(0);
              setMediaPhase('uploading');
            }
          } : undefined,
          onUploading: mediaFile ? () => {
            if (createOperationRef.current === operationId) setMediaPhase('uploading');
          } : undefined,
          onProcessing: mediaFile ? () => {
            if (createOperationRef.current === operationId) setMediaPhase('processing');
          } : undefined,
          clientRequestId: mediaRequestId,
        });
        if (mediaFile) await removeWallMediaOutboxEntry(currentUser.uid, groupId);
        if (createOperationRef.current === operationId) {
          pendingMediaIntentRef.current = null;
          setRestoredMediaDraft(null);
          showSuccess('Publicado no mural.');
        }
      } catch (err) {
        const code = typeof err === 'object' && err !== null && 'code' in err
          ? String((err as { code?: unknown }).code)
          : '';
        if (code.startsWith('wall-media/')) {
          if (mediaFile) await removeWallMediaOutboxEntry(currentUser.uid, groupId);
          if (createOperationRef.current === operationId) {
            pendingMediaIntentRef.current = null;
            setRestoredMediaDraft(null);
          }
        }
        const message = code.startsWith('storage/')
          ? t('groupWall.mediaUploadError')
          : code.startsWith('functions/')
            ? getFunctionErrorMessage(err, 'createGroupWallMediaDraft', t('groupWall.publishError'))
            : code.startsWith('wall-media/') && err instanceof Error
              ? err.message
          : err instanceof Error && !code
            ? err.message
            : getFirestoreErrorMessage(err, t('groupWall.publishError'));
        if (createOperationRef.current === operationId) showError(message);
        throw err;
      } finally {
        if (createOperationRef.current === operationId) {
          setSending(false);
          setUploadProgress(null);
          setMediaPhase(null);
        }
      }
    },
    [
      applyRestoredOutboxEntry,
      groupId,
      currentUser,
      user,
      showError,
      showSuccess,
      t,
      restoredMediaDraft,
    ],
  );

  return {
    create,
    sending,
    uploadProgress,
    mediaPhase,
    restoredMediaDraft,
    discardRestoredMediaDraft,
  };
}

export function useDeleteWallPost(groupId?: string) {
  const { currentUser } = useAuth();
  // FIX #4148: exclusão de post do mural passa a exigir confirmação.
  const { showError, showWithAction } = useToast();
  const { t } = useTranslation();
  const [deleting, setDeleting] = useState(false);

  const executeRemove = useCallback(
    async (post: WallPost) => {
      if (!groupId || !currentUser?.uid) {
        const error = new Error('Grupo não encontrado.');
        showError(error.message);
        throw error;
      }

      setDeleting(true);
      try {
        await softDeleteWallPost(groupId, currentUser.uid, post);
      } catch (err) {
        showError(err instanceof Error && !('code' in err) ? err.message : getFirestoreErrorMessage(err));
        throw err;
      } finally {
        setDeleting(false);
      }
    },
    [groupId, currentUser, showError],
  );

  const remove = useCallback(
    async (post: WallPost) => {
      showWithAction(
        t('groupWall.deleteConfirm'),
        {
          label: t('common.confirm'),
          onClick: () => {
            void executeRemove(post).catch(() => undefined);
          },
        },
        'warning',
      );
    },
    [executeRemove, showWithAction, t],
  );

  return { remove, deleting };
}

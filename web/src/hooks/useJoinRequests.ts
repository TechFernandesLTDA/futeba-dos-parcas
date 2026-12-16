import { useEffect, useState, useCallback } from 'react';
import {

  collection,
  doc,
  setDoc,
  deleteDoc,
  onSnapshot,
  query,
  where,
  limit,
  serverTimestamp,
  runTransaction,
} from 'firebase/firestore';
import { db } from '../services/firebase';
import { useAuth } from '../contexts/AuthContext';
import { useToast } from '../contexts/ToastContext';
import { resolveFirestoreErrorMessage } from '../utils/firebaseErrors';
import { createLogger } from '../utils/logger';
import { useTranslation } from 'react-i18next';

const logger = createLogger('useJoinRequests');

export type JoinRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

/**
 * Estados do vínculo que impedem pedir para entrar (#4629 item 22): a regra de
 * create de join_requests só aceita quem nunca foi membro ou saiu (INACTIVE).
 */
const NO_REQUEST_MEMBER_STATUSES = new Set(['REMOVED', 'BLOCKED', 'BANNED']);

export interface JoinRequest {
  id: string;
  userId: string;
  userName: string;
  userPhoto?: string | null;
  status: JoinRequestStatus;
  requestedAt?: Date;
  respondedAt?: Date | null;
  respondedBy?: string | null;
}

/**
 * Hook para gerenciar o request de entrada do USUARIO ATUAL em um grupo
 * publico (issue #517 Phase 2).
 *
 * Estados:
 *  - status: PENDING/APPROVED/REJECTED ou null se nao tem request
 *  - memberStatus: status do proprio documento de membro (null se nao existe)
 *  - canRequest: pode pedir agora (sem pedido, recusado ou aprovado e depois
 *    saiu do grupo, com vinculo INACTIVE), a menos que o vinculo seja
 *    REMOVED/BLOCKED/BANNED
 *  - loading: carregando estado inicial
 *  - submitting: ação em curso (criar/cancelar)
 *
 * Operações:
 *  - request(): cria novo request com status PENDING (apaga antes o pedido
 *    antigo recusado ou aprovado, porque a regra nao deixa o dono do pedido
 *    atualizar o documento)
 *  - cancel(): deleta proprio request (so funciona se PENDING)
 */
export function useMyJoinRequest(groupId: string | undefined) {
  const { t } = useTranslation();
  const { user, firebaseUser } = useAuth();
  const { showSuccess, showError } = useToast();
  const uid = firebaseUser?.uid || user?.id;

  const [request, setRequest] = useState<JoinRequest | null>(null);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [memberStatus, setMemberStatus] = useState<string | null>(null);

  // #4629 item 22: o proprio documento de membro diz se a pessoa saiu
  // (INACTIVE, pode pedir de novo) ou foi removida (nao pode).
  useEffect(() => {
    if (!groupId || !uid) {
      setMemberStatus(null);
      return;
    }
    const unsub = onSnapshot(
      doc(db, `groups/${groupId}/members/${uid}`),
      (snap) => {
        // Documento sem status conta como ativo, como no onMemberWritten.
        setMemberStatus(snap.exists() ? (snap.data().status as string | undefined) ?? 'ACTIVE' : null);
      },
      (err) => {
        // Sem o status, o botao continua; se a regra recusar, requestJoin avisa.
        logger.error('useMyJoinRequest member snapshot error', err);
        setMemberStatus(null);
      }
    );
    return () => unsub();
  }, [groupId, uid]);

  useEffect(() => {
    if (!groupId || !uid) {
      setLoading(false);
      return;
    }

    setLoading(true);
    const ref = doc(db, `groups/${groupId}/join_requests/${uid}`);
    const unsub = onSnapshot(
      ref,
      (snap) => {
        if (!snap.exists()) {
          setRequest(null);
        } else {
          const data = snap.data();
          setRequest({
            id: snap.id,
            userId: data.user_id,
            userName: data.user_name,
            userPhoto: data.user_photo ?? null,
            status: data.status,
            requestedAt: data.requested_at?.toDate(),
            respondedAt: data.responded_at?.toDate() ?? null,
            respondedBy: data.responded_by ?? null,
          });
        }
        setLoading(false);
      },
      (err) => {
        logger.error('useMyJoinRequest snapshot error', err);
        setError(resolveFirestoreErrorMessage(err));
        setLoading(false);
      }
    );

    return () => unsub();
  }, [groupId, uid]);

  const requestJoin = useCallback(async () => {
    if (!groupId || !uid || !user) return;
    setSubmitting(true);
    setError(null);
    try {
      const ref = doc(db, `groups/${groupId}/join_requests/${uid}`);
      // A regra so deixa o dono ou admin do grupo atualizar o pedido. Para
      // pedir de novo depois de recusado ou de sair, o pedido antigo e apagado
      // e um novo e criado, em duas escritas separadas.
      if (request && request.status !== 'PENDING') {
        await deleteDoc(ref);
      }
      await setDoc(ref, {
        user_id: uid,
        user_name: user.name || user.email || 'Anonimo',
        user_photo: user.photoUrl ?? null,
        status: 'PENDING',
        requested_at: serverTimestamp(),
      });
      showSuccess(t('feedback.joinRequests.sendSuccess'));
    } catch (e) {
      logger.error('requestJoin failed', e);
      setError(resolveFirestoreErrorMessage(e, t('feedback.joinRequests.sendError')));
      showError(t('feedback.joinRequests.sendError'));
    } finally {
      setSubmitting(false);
    }
  }, [groupId, uid, user, request, showSuccess, showError, t]);

  const cancelRequest = useCallback(async () => {
    if (!groupId || !uid) return;
    setSubmitting(true);
    setError(null);
    try {
      await deleteDoc(doc(db, `groups/${groupId}/join_requests/${uid}`));
      showSuccess(t('feedback.joinRequests.cancelSuccess'));
    } catch (e) {
      logger.error('cancelRequest failed', e);
      setError(resolveFirestoreErrorMessage(e, t('feedback.joinRequests.cancelError')));
      showError(t('feedback.joinRequests.cancelError'));
    } finally {
      setSubmitting(false);
    }
  }, [groupId, uid, showSuccess, showError, t]);

  const blockedFromRequest = memberStatus !== null && NO_REQUEST_MEMBER_STATUSES.has(memberStatus);
  // Aprovado sem vinculo ainda: o onJoinRequestApproved esta criando o membro.
  // Pedir de novo nessa hora apagaria a aprovacao, entao so INACTIVE (saiu depois) pede.
  const canRequest =
    !blockedFromRequest &&
    memberStatus !== 'ACTIVE' &&
    (request === null ||
      request.status === 'REJECTED' ||
      (request.status === 'APPROVED' && memberStatus === 'INACTIVE'));

  return {
    request,
    loading,
    submitting,
    error,
    memberStatus,
    blockedFromRequest,
    canRequest,
    requestJoin,
    cancelRequest,
  };
}

/**
 * Hook para owner/admin gerenciar requests pendentes de UM grupo.
 *
 * Estados:
 *  - requests: lista de requests com status PENDING
 *  - loading: carregando snapshot inicial
 *
 * Operações:
 *  - approve(requesterId): muda status -> APPROVED. Cloud Function
 *    onJoinRequestApproved cria o member automaticamente.
 *  - reject(requesterId): muda status -> REJECTED.
 */
export function usePendingJoinRequests(groupId: string | undefined) {
  const { t } = useTranslation();
  const { user, firebaseUser } = useAuth();
  const { showError } = useToast();
  const uid = firebaseUser?.uid || user?.id;

  const [requests, setRequests] = useState<JoinRequest[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!groupId || !uid) {
      setRequests([]);
      setError(null);
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    const q = query(
      collection(db, `groups/${groupId}/join_requests`),
      where('status', '==', 'PENDING'),
      limit(100)
    );
    const unsub = onSnapshot(
      q,
      (snap) => {
        const items: JoinRequest[] = snap.docs.map((d) => {
          const data = d.data();
          return {
            id: d.id,
            userId: data.user_id,
            userName: data.user_name,
            userPhoto: data.user_photo ?? null,
            status: data.status,
            requestedAt: data.requested_at?.toDate(),
          };
        });
        // Ordenar por requested_at ASC (mais antigos primeiro)
        items.sort((a, b) => {
          const aTs = a.requestedAt?.getTime() ?? 0;
          const bTs = b.requestedAt?.getTime() ?? 0;
          return aTs - bTs;
        });
        setRequests(items);
        setLoading(false);
      },
      (err) => {
        logger.error('usePendingJoinRequests snapshot error', err);
        setError(resolveFirestoreErrorMessage(err));
        setLoading(false);
      }
    );

    return () => unsub();
  }, [groupId, uid]);

  const approve = useCallback(
    async (requesterId: string) => {
      if (!groupId || !uid) return;
      try {
        const requestRef = doc(db, `groups/${groupId}/join_requests/${requesterId}`);
        await runTransaction(db, async (transaction) => {
          const requestSnap = await transaction.get(requestRef);
          if (!requestSnap.exists()) {
            throw new Error('Solicitação não encontrada.');
          }

          const currentStatus = requestSnap.data()?.status;
          if (currentStatus !== 'PENDING') {
            throw new Error('Esta solicitação já foi respondida.');
          }

          transaction.update(requestRef, {
            status: 'APPROVED',
            responded_at: serverTimestamp(),
            responded_by: uid,
          });
        });
      } catch (e) {
        logger.error('approve failed', e);
        setError(resolveFirestoreErrorMessage(e, t('feedback.joinRequests.approveError')));
        showError(t('feedback.joinRequests.approveError'));
      }
    },
    [groupId, uid, showError, t]
  );

  const reject = useCallback(
    async (requesterId: string) => {
      if (!groupId || !uid) return;
      try {
        const requestRef = doc(db, `groups/${groupId}/join_requests/${requesterId}`);
        await runTransaction(db, async (transaction) => {
          const requestSnap = await transaction.get(requestRef);
          if (!requestSnap.exists()) {
            throw new Error('Solicitação não encontrada.');
          }

          const currentStatus = requestSnap.data()?.status;
          if (currentStatus !== 'PENDING') {
            throw new Error('Esta solicitação já foi respondida.');
          }

          transaction.update(requestRef, {
            status: 'REJECTED',
            responded_at: serverTimestamp(),
            responded_by: uid,
          });
        });
      } catch (e) {
        logger.error('reject failed', e);
        setError(resolveFirestoreErrorMessage(e, t('feedback.joinRequests.rejectError')));
        showError(t('feedback.joinRequests.rejectError'));
      }
    },
    [groupId, uid, showError, t]
  );

  return { requests, loading, error, approve, reject };
}

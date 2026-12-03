import { useEffect } from 'react';
import { useAuth } from '../contexts/AuthContext';
import { queryClient } from '../services/queryClient';
import {
  collection,
  query,
  where,
  orderBy,
  limit,
  getDocs,
  doc,
  getDoc,
  Timestamp,
} from 'firebase/firestore';
import { db } from '../services/firebase';
import { createLogger } from '../utils/logger';

const logger = createLogger('usePrefetchHome');

/**
 * Prefetch de dados críticos da HomeScreen após autenticação.
 * Executa em paralelo para reduzir tempo de carregamento percebido.
 * 
 * Queries prefetchadas:
 * - Próximo jogo (limit 1, scheduled/confirmed/live)
 * - Grupos do usuário (subcoleção + follow-up)
 * - Mini ranking (limit 3)
 * - Atividades recentes (limit 5)
 */
export function usePrefetchHome() {
  const { user } = useAuth();

  useEffect(() => {
    if (!user?.id) return;

    const uid = user.id;
    // #2265/#2278: flag de cancelamento para não logar/prefetch após unmount.
    let cancelled = false;

    // Prefetch próximo jogo (apenas 1, otimizado para HomeTab)
    const prefetchNextGame = async () => {
      try {
        const gamesRef = collection(db, 'games');
        // FIX #4126: escopo do dono — o prefetch existe para pré-buscar a
        // confirmação do USUÁRIO no próximo jogo dele; query sem vínculo
        // deixou de ser permitida pelas rules de LIST (whitelist).
        const q = query(
          gamesRef,
          where('owner_id', '==', uid),
          where('status', 'in', ['SCHEDULED', 'CONFIRMED', 'LIVE']),
          where('dateTime', '>=', Timestamp.fromDate(new Date())),
          orderBy('dateTime', 'asc'),
          limit(1)
        );
        const snapshot = await getDocs(q);
        
        if (!snapshot.empty && !cancelled) {
          const gameDoc = snapshot.docs[0];
          // Prefetch confirmação do usuário para este jogo
          const confDocId = `${gameDoc.id}_${uid}`;
          queryClient.prefetchQuery({
            queryKey: ['confirmation', gameDoc.id, uid],
            queryFn: async () => {
              const confSnap = await getDoc(doc(db, 'confirmations', confDocId));
              return confSnap.exists() ? confSnap.data() : null;
            },
            staleTime: 30_000,
          });
        }
      } catch (err) {
        logger.warn('Prefetch next game failed:', err);
      }
    };

    // Prefetch grupos recentes (hidrata cache quando setQueryData estiver disponível)
    const prefetchGroups = async () => {
      try {
        const userGroupsRef = collection(db, 'users', uid, 'groups');
        const q = query(userGroupsRef, orderBy('joined_at', 'desc'), limit(20));
        const snap = await getDocs(q);
        if (!cancelled && typeof (queryClient as { setQueryData?: unknown }).setQueryData === 'function') {
          queryClient.setQueryData(
            ['user-group-ids', uid],
            snap.docs.map((d) => d.id),
          );
        }
      } catch (err) {
        logger.warn('Prefetch groups failed:', err);
      }
    };

    // Prefetch atividades recentes
    const prefetchActivities = async () => {
      try {
        const notificationsRef = collection(db, 'notifications');
        const q = query(
          notificationsRef,
          where('user_id', '==', uid),
          orderBy('created_at', 'desc'),
          limit(5)
        );
        const snap = await getDocs(q);
        if (!cancelled && typeof (queryClient as { setQueryData?: unknown }).setQueryData === 'function') {
          queryClient.setQueryData(
            ['recent-notifications', uid],
            snap.docs.map((d) => ({ id: d.id, ...d.data() })),
          );
        }
      } catch (err) {
        logger.warn('Prefetch activities failed:', err);
      }
    };

    // Executar todos em paralelo
    Promise.all([
      prefetchNextGame(),
      prefetchGroups(),
      prefetchActivities(),
    ]).then(() => {
      if (!cancelled) logger.info('Home prefetch complete');
    });

    return () => {
      cancelled = true;
    };
  }, [user?.id]);
}

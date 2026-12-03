import { useState, useEffect, useCallback, useRef } from 'react';
import { collection, doc, getDoc, getDocs, limit, query, where } from 'firebase/firestore';
import { db } from '../services/firebase';
import { snakeToCamel } from '../utils/firestoreHelpers';
import { UserStats } from '../types/user';
import { createLogger } from '../utils/logger';
import { useTranslation } from 'react-i18next';
import { normalizePlayerStats } from '../utils/playerStats';

const logger = createLogger('useStatistics');

interface UseStatisticsResult {
  stats: UserStats | null;
  loading: boolean;
  error: string | null;
  retry: () => void;
}

export function useStatistics(userId: string | undefined): UseStatisticsResult {
  const { t } = useTranslation();
  const tRef = useRef(t);
  tRef.current = t;
  const [stats, setStats] = useState<UserStats | null>(null);
  const [loading, setLoading] = useState(Boolean(userId));
  const [error, setError] = useState<string | null>(null);
  const cancelledRef = useRef(false);

  const fetchStats = useCallback(async () => {
    if (!userId) {
      setStats(null);
      setError(null);
      setLoading(false);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const [userSnap, statsSnap, streakSnap] = await Promise.all([
        getDoc(doc(db, 'users', userId)),
        getDoc(doc(db, 'statistics', userId)),
        getDocs(query(collection(db, 'user_streaks'), where('user_id', '==', userId), limit(1))),
      ]);
      if (cancelledRef.current) return;
      if (userSnap.exists() || statsSnap.exists()) {
        const userRaw = userSnap.exists() ? userSnap.data() : {};
        const userData = snakeToCamel<Record<string, unknown>>(userRaw);
        const statsRaw = statsSnap.exists() ? statsSnap.data() : undefined;
        const streakRaw = streakSnap.docs[0]?.data();
        const mergedRaw = statsRaw && streakRaw
          ? { ...statsRaw, ...streakRaw }
          : (statsRaw ?? streakRaw ?? {});
        const normalized = normalizePlayerStats(
          mergedRaw,
          userRaw,
          userId,
        );

        setStats({
          ...normalized,
          level: (userData.level as number) ?? normalized.level,
          experiencePoints: (userData.experiencePoints as number) ?? normalized.experiencePoints,
        } as UserStats);
      } else {
        setStats(null);
      }
    } catch (err) {
      if (cancelledRef.current) return;
      logger.error('Error loading stats:', err);
      setError(tRef.current('feedback.statistics.loadError'));
    } finally {
      if (!cancelledRef.current) {
        setLoading(false);
      }
    }
  }, [userId]);

  useEffect(() => {
    cancelledRef.current = false;
    fetchStats();
    return () => {
      cancelledRef.current = true;
    };
  }, [fetchStats]);

  const retry = useCallback(() => {
    fetchStats();
  }, [fetchStats]);

  return { stats, loading, error, retry };
}

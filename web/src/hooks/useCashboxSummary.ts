import { useEffect, useState } from 'react';
import { doc, onSnapshot } from 'firebase/firestore';
import { db } from '../services/firebase';
import { getFirestoreErrorMessage } from '../utils/firebaseErrors';
import { createLogger } from '../utils/logger';

const logger = createLogger('useCashboxSummary');

export function useCashboxSummary(groupId: string | undefined) {
  const [entryCount, setEntryCount] = useState(0);
  const [balanceCents, setBalanceCents] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!groupId) {
      setEntryCount(0);
      setBalanceCents(0);
      setError(null);
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);
    const summaryRef = doc(db, 'groups', groupId, 'cashbox_summary', 'current');

    const unsubscribe = onSnapshot(
      summaryRef,
      (snapshot) => {
        if (!snapshot.exists()) {
          setEntryCount(0);
          setBalanceCents(0);
        } else {
          const raw = snapshot.data();
          setEntryCount(Number(raw.entry_count) || 0);
          setBalanceCents(
            Number.isSafeInteger(raw.balance_cents)
              ? (raw.balance_cents as number)
              : 0,
          );
        }
        setError(null);
        setLoading(false);
      },
      (err) => {
        logger.error('Erro no listener de resumo do caixa:', err);
        setError(getFirestoreErrorMessage(err));
        setLoading(false);
      },
    );

    return () => unsubscribe();
  }, [groupId]);

  return { entryCount, balanceCents, loading, error };
}

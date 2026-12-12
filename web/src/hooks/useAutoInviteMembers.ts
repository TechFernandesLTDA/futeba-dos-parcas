import { useCallback, useRef } from 'react';
import {
  collection,
  doc,
  getDoc,
  getDocs,
  limit,
  query,
  writeBatch,
  serverTimestamp,
} from 'firebase/firestore';
import { db } from '../services/firebase';
import { confirmGamePresence } from '../services/cloudFunctions';
import { useAuth } from '../contexts/AuthContext';
import { useToast } from '../contexts/ToastContext';
import { createLogger } from '../utils/logger';
import { useTranslation } from 'react-i18next';
import { getActiveMembersToInvite } from '../utils/autoInviteMembers';
import { getUsersByIds } from '../utils/userBatch';

const logger = createLogger('useAutoInviteMembers');
const GENERIC_MEMBER_NAME = 'membro';

function usableMemberName(value: unknown): string | null {
  if (typeof value !== 'string') return null;
  const normalized = value.trim();
  if (!normalized || normalized.toLocaleLowerCase('pt-BR') === GENERIC_MEMBER_NAME) {
    return null;
  }
  return normalized;
}

export function useAutoInviteMembers() {
  const { t } = useTranslation();
  const { firebaseUser, user } = useAuth();
  const { showError } = useToast();
  const tRef = useRef(t);
  tRef.current = t;
  const showErrorRef = useRef(showError);
  showErrorRef.current = showError;

  const autoInvite = useCallback(
    async (gameId: string, groupId: string): Promise<number> => {
      const uid = firebaseUser?.uid || user?.id;
      if (!uid || !groupId || !gameId) return 0;

      try {
        const membersRef = collection(db, 'groups', groupId, 'members');
        const snapshot = await getDocs(query(membersRef, limit(200)));

        const membersToInvite = getActiveMembersToInvite(snapshot.docs, uid);
        if (membersToInvite.length === 0) return 0;

        const usersById = await getUsersByIds(
          membersToInvite.map((memberDoc) => memberDoc.id),
          groupId,
        );

        const confirmationRefs = membersToInvite.map((memberDoc) =>
          doc(db, 'confirmations', `${gameId}_${memberDoc.id}`),
        );
        const confirmationSnaps = await Promise.all(
          confirmationRefs.map((confirmationRef) => getDoc(confirmationRef)),
        );

        const pendingInvites: Array<{
          ref: ReturnType<typeof doc>;
          memberId: string;
          memberName: string;
        }> = [];

        // Criar PENDING para os membros do grupo que ainda não têm confirmação
        membersToInvite.forEach((memberDoc, index) => {
          if (confirmationSnaps[index]?.exists()) return;
          const memberData = memberDoc.data();
          const memberId = memberDoc.id;
          const memberName = usableMemberName(memberData.display_name)
            || usableMemberName(memberData.name)
            || usableMemberName(usersById.get(memberId)?.name)
            || 'Jogador';

          pendingInvites.push({
            ref: confirmationRefs[index],
            memberId,
            memberName,
          });
        });

        const inviteCount = pendingInvites.length;
        if (inviteCount === 0) return 0;

        const BATCH_LIMIT = 450;
        for (let i = 0; i < inviteCount; i += BATCH_LIMIT) {
          const batch = writeBatch(db);
          const chunk = pendingInvites.slice(i, i + BATCH_LIMIT);
          for (const item of chunk) {
            batch.set(item.ref, {
              game_id: gameId,
              user_id: item.memberId,
              user_name: item.memberName,
              status: 'PENDING',
              position: 'FIELD',
              is_casual_player: false,
              created_at: serverTimestamp(),
            });
          }
          await batch.commit();
        }

        // Confirmar presenca do owner via callable transacional (#3501):
        // regras Firestore bloqueiam client writes com status CONFIRMED.
        try {
          await confirmGamePresence({
            gameId,
            position: 'FIELD',
            isCasualPlayer: false,
          });
          // eslint-disable-next-line no-restricted-syntax
        } catch (confirmErr) {
          logger.error('Owner auto-confirm failed (members still invited):', confirmErr);
        }

        return inviteCount;
      } catch (err) {
        logger.error('Error auto-inviting members:', err);
        showErrorRef.current(tRef.current('feedback.groups.autoInviteError'));
        return 0;
      }
    },
    [firebaseUser, user],
  );

  return { autoInvite };
}

/**
 * NOTIFICAÇÕES DE PRESENÇA E GRUPO
 * Triggers para confirmações de jogo, convites de
 * grupo, membros entrando/saindo, e caixa.
 */

import {logger} from "firebase-functions/v2";
import * as admin from "firebase-admin";
import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {randomUUID} from "crypto";
import {
  onDocumentCreated,
  onDocumentUpdated,
  onDocumentDeleted,
} from "firebase-functions/v2/firestore";
import {onSchedule} from "firebase-functions/v2/scheduler";
import {
  FUNCTION_REGION,
} from "../constants";
import {
  NotificationType,
  sendNotificationToUsers,
  sendAndSaveNotification,
} from "./helpers";
import {PRESENCE_NOTIFICATIONS} from "./notification-messages";
import {isSafeDocId} from "../validation/guards";

// Lazy initialization para evitar erro de initializeApp
const getDb = () => admin.firestore();

// Tempo de expiração de convites de grupo (48h em ms)
const INVITE_EXPIRATION_MS = 48 * 60 * 60 * 1000;
const EXPIRED_INVITES_PAGE_SIZE = 250;
const EXPIRED_INVITES_TIME_BUDGET_MS = 45 * 1000;
const NOTIFICATION_DEDUP_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const NOTIFICATION_CLAIM_LEASE_MS = 5 * 60 * 1000;

interface NotificationClaim {
  eventId: string;
  ownerId: string;
}

/**
 * Converte Timestamp/Date de lease em epoch millis.
 * @param {unknown} value Data persistida no documento de dedup.
 * @return {number} Epoch millis ou zero quando inválida.
 */
function claimExpiryMillis(value: unknown): number {
  if (value instanceof Date) return value.getTime();
  if (value && typeof value === "object") {
    const timestamp = value as {toMillis?: () => number; toDate?: () => Date};
    if (typeof timestamp.toMillis === "function") return timestamp.toMillis();
    if (typeof timestamp.toDate === "function") return timestamp.toDate().getTime();
  }
  return 0;
}

/**
 * Lê um campo string aceitando schema snake_case ou camelCase.
 *
 * @param {Record<string, unknown>} data Dados de origem.
 * @param {string} snakeKey Nome snake_case.
 * @param {string} camelKey Nome camelCase.
 * @param {string} fallback Valor padrão.
 * @return {string} Valor string normalizado.
 */
function getStringField(
  data: Record<string, unknown>,
  snakeKey: string,
  camelKey: string,
  fallback = ""
): string {
  const value = data[snakeKey] ?? data[camelKey];
  return typeof value === "string" ? value : fallback;
}

/**
 * Aceita apenas memberships ACTIVE cuja identidade bate com o doc id.
 *
 * @param {admin.firestore.QueryDocumentSnapshot} doc Snapshot do member.
 * @return {boolean}
 */
function isActiveMembershipDoc(
  doc: admin.firestore.QueryDocumentSnapshot
): boolean {
  const membership = doc.data() as Record<string, unknown>;
  const userId = getStringField(
    membership,
    "user_id",
    "userId"
  );
  return (
    membership.status === "ACTIVE" &&
    userId === doc.id
  );
}

/**
 * Materializa membership quando um convite direto de grupo é aceito.
 *
 * @param {string} inviteId ID do convite.
 * @param {Record<string, unknown>} invite Dados do convite.
 * @return {Promise<boolean>} true quando o vínculo existe ou foi criado.
 */
async function createMembershipForAcceptedGroupInvite(
  inviteId: string,
  invite: Record<string, unknown>
): Promise<boolean> {
  const groupId = getStringField(invite, "group_id", "groupId");
  const invitedUserId = getStringField(
    invite,
    "invited_user_id",
    "invitedUserId"
  );

  if (!groupId || !invitedUserId) {
    logger.warn(
      "[GROUP_INVITE_RESPONSE] Convite aceito sem group_id/invited_user_id",
      {inviteId}
    );
    return false;
  }

  const db = getDb();
  const groupRef = db.collection("groups").doc(groupId);
  const memberRef = groupRef.collection("members").doc(invitedUserId);
  const blockedRef = groupRef.collection("blocked_players").doc(invitedUserId);
  const userRef = db.collection("users").doc(invitedUserId);
  const userGroupRef = userRef.collection("groups").doc(groupId);

  return db.runTransaction(async (tx) => {
    const [groupSnap, userSnap, memberSnap, blockedSnap] = await Promise.all([
      tx.get(groupRef),
      tx.get(userRef),
      tx.get(memberRef),
      tx.get(blockedRef),
    ]);

    if (!groupSnap.exists) {
      logger.warn("[GROUP_INVITE_RESPONSE] Grupo inexistente", {inviteId, groupId});
      return false;
    }

    const group = groupSnap.data() ?? {};
    const user = userSnap.data() ?? {};
    const groupStatus = typeof group.status === "string" ?
      group.status :
      "ACTIVE";
    const groupUnavailable =
      group.deleted_at != null ||
      group.deletedAt != null ||
      groupStatus !== "ACTIVE" ||
      group.is_active === false;
    if (groupUnavailable) {
      logger.warn("[GROUP_INVITE_RESPONSE] Grupo indisponivel", {inviteId, groupId});
      return false;
    }
    if (
      !userSnap.exists ||
      user.deleted_at != null ||
      user.deletedAt != null ||
      user.status === "DELETED"
    ) {
      logger.warn("[GROUP_INVITE_RESPONSE] Usuario indisponivel", {
        inviteId,
        invitedUserId,
      });
      return false;
    }
    if (blockedSnap.exists) {
      logger.warn("[GROUP_INVITE_RESPONSE] Usuario bloqueado no grupo", {
        inviteId,
        groupId,
        invitedUserId,
      });
      return false;
    }
    const userName =
      getStringField(invite, "invited_user_name", "invitedUserName") ||
      getStringField(user, "name", "name", "Jogador");
    const userPhoto =
      getStringField(invite, "invited_user_photo", "invitedUserPhoto") ||
      getStringField(user, "photo_url", "photoUrl");
    const groupName =
      getStringField(invite, "group_name", "groupName") ||
      getStringField(group, "name", "name", "Grupo");
    const groupPhoto =
      getStringField(invite, "group_photo", "groupPhoto") ||
      getStringField(group, "photo_url", "photoUrl");
    const existingMember = memberSnap.data();
    const existingStatus = existingMember ?
      getStringField(existingMember, "status", "status") :
      "";
    if (
      memberSnap.exists &&
      existingStatus !== "REMOVED" &&
      existingStatus !== "INACTIVE"
    ) {
      logger.warn(
        "[GROUP_INVITE_RESPONSE] Convite aceito para membro existente; " +
        "membership preservada",
        {inviteId, groupId, invitedUserId, existingStatus}
      );
      return existingStatus !== "BANNED" && existingStatus !== "SUSPENDED";
    }

    tx.set(memberRef, {
      user_id: invitedUserId,
      user_name: userName,
      user_photo_url: userPhoto || null,
      role: "MEMBER",
      status: "ACTIVE",
      joined_at: FieldValue.serverTimestamp(),
      total_games:
        typeof existingMember?.total_games === "number" ?
          existingMember.total_games :
          0,
      level: typeof user.level === "number" ? user.level : 0,
    }, {merge: true});

    tx.set(userGroupRef, {
      group_id: groupId,
      group_name: groupName,
      group_photo: groupPhoto || null,
      role: "MEMBER",
      joined_at: FieldValue.serverTimestamp(),
    }, {merge: true});
    return true;
  });
}

// ==========================================
// IDEMPOTÊNCIA: guard contra reentrega at-least-once
// ==========================================

const MAX_ADMIN_RECIPIENTS_QUERY = 100;

/**
 * Adquire lease transacional. Claims PROCESSING vencidos podem ser retomados;
 * COMPLETED nunca é reenviado. Uma concorrência ainda ativa lança erro para o
 * runtime tentar novamente, em vez de confirmar silenciosamente o CloudEvent.
 *
 * @param {string} eventId - ID único do CloudEvent (estável em reentregas).
 * @return {Promise<NotificationClaim|null>} Lease ou null se concluído.
 */
async function claimOnce(eventId: string): Promise<NotificationClaim | null> {
  const ownerId = randomUUID();
  const nowMs = Date.now();
  const ref = getDb().collection("notif_dedup").doc(eventId);
  return getDb().runTransaction(async (tx) => {
    const snapshot = await tx.get(ref);
    const existing = snapshot.data() ?? {};
    if (existing.status === "COMPLETED") {
      logger.info(`[NOTIF_DEDUP] Evento concluído, ignorando: ${eventId}`);
      return null;
    }
    if (
      existing.status === "PROCESSING" &&
      claimExpiryMillis(existing.lease_expires_at) > nowMs
    ) {
      throw new Error(`[NOTIF_DEDUP] Evento ainda em processamento: ${eventId}`);
    }
    tx.set(ref, {
      status: "PROCESSING",
      lease_owner: ownerId,
      claimed_at: existing.claimed_at ?? FieldValue.serverTimestamp(),
      lease_expires_at: Timestamp.fromMillis(
        nowMs + NOTIFICATION_CLAIM_LEASE_MS
      ),
      expires_at: new Date(nowMs + NOTIFICATION_DEDUP_TTL_MS),
      completed_at: FieldValue.delete(),
      failed_at: FieldValue.delete(),
    }, {merge: true});
    return {eventId, ownerId};
  });
}

/**
 * Marca a claim concluída somente se a execução ainda possui o lease.
 * @param {NotificationClaim} claim Lease atual.
 */
async function completeClaim(claim: NotificationClaim): Promise<void> {
  const ref = getDb().collection("notif_dedup").doc(claim.eventId);
  await getDb().runTransaction(async (tx) => {
    const snapshot = await tx.get(ref);
    if (snapshot.data()?.lease_owner !== claim.ownerId) {
      throw new Error(`[NOTIF_DEDUP] Lease perdido: ${claim.eventId}`);
    }
    tx.set(ref, {
      status: "COMPLETED",
      completed_at: FieldValue.serverTimestamp(),
      lease_owner: FieldValue.delete(),
      lease_expires_at: FieldValue.delete(),
    }, {merge: true});
  });
}

/**
 * Libera somente o lease da execução que falhou, preservando uma retomada nova.
 * @param {NotificationClaim} claim Lease atual.
 */
async function releaseClaim(claim: NotificationClaim): Promise<void> {
  const ref = getDb().collection("notif_dedup").doc(claim.eventId);
  await getDb().runTransaction(async (tx) => {
    const snapshot = await tx.get(ref);
    if (snapshot.data()?.lease_owner !== claim.ownerId) return;
    tx.set(ref, {
      status: "FAILED",
      failed_at: FieldValue.serverTimestamp(),
      lease_owner: FieldValue.delete(),
      lease_expires_at: FieldValue.delete(),
    }, {merge: true});
  });
}

// ==========================================
// GAME CONFIRMED (player confirmed presence)
// ==========================================

/**
 * Trigger: Quando uma confirmação é criada.
 * Notifica o dono do jogo sobre nova confirmação.
 */
export const onGameConfirmed = onDocumentCreated(
  {
    document: "confirmations/{confirmationId}",
    region: FUNCTION_REGION,
    retry: true,
  },
  async (event) => {
    const confirmation = event.data?.data();
    const confirmationId = event.params.confirmationId;
    if (
      !confirmation ||
      confirmation.status !== "CONFIRMED" ||
      confirmation.merged_from_alias === true
    ) {
      return;
    }

    const rawGameId =
      confirmation.game_id || confirmation.gameId;
    const rawUserId =
      confirmation.user_id || confirmation.userId;

    if (!isSafeDocId(rawGameId) || !isSafeDocId(rawUserId)) {
      logger.warn(
        "[NOTIFICATIONS] onGameConfirmed sem IDs validos",
        {
          hasGameId: Boolean(rawGameId),
          hasUserId: Boolean(rawUserId),
        }
      );
      return;
    }

    // Guard de idempotência: pula reentregas at-least-once
    const claim = await claimOnce(event.id);
    if (!claim) return;

    const gameId = rawGameId.trim();
    const userId = rawUserId.trim();

    try {
      const gameDoc = await getDb()
        .collection("games")
        .doc(gameId)
        .get();
      if (!gameDoc.exists) {
        await completeClaim(claim);
        return;
      }

      const game = gameDoc.data();
      if (!game) {
        await completeClaim(claim);
        return;
      }

      if (game.owner_id !== userId) {
        const userDoc = await getDb()
          .collection("users")
          .doc(userId)
          .get();
        const userName = userDoc.exists ?
          (userDoc.data()?.name ||
            userDoc.data()?.nickname ||
            "Um jogador") :
          "Um jogador";

        // FIX #2527: usar sendAndSaveNotification com docId
        // determinístico (confirmationId) para idempotência em
        // retries at-least-once do Firestore
        await sendAndSaveNotification(
          game.owner_id,
          {
            userId: game.owner_id,
            title: PRESENCE_NOTIFICATIONS.GAME_CONFIRMED.title["pt-BR"](),
            body: PRESENCE_NOTIFICATIONS.GAME_CONFIRMED.body["pt-BR"]({
              userName,
            }),
            type: NotificationType.GAME_CONFIRMED,
            gameId: gameId,
            action: "game/" + gameId,
          },
          `game_cnfmd_${confirmationId}`
        );
      }
      await completeClaim(claim);
    } catch (e) {
      logger.error(
        "Erro ao notificar confirmacao:",
        e
      );
      await releaseClaim(claim);
      throw e;
    }
  }
);

// ==========================================
// GROUP INVITE CREATED
// ==========================================

/**
 * Trigger que envia notificação push FCM quando
 * um convite de grupo é criado.
 */
export const onGroupInviteCreated =
  onDocumentCreated(
    {
      document: "group_invites/{inviteId}",
      region: FUNCTION_REGION,
      retry: true,
    },
    async (event) => {
      const invite = event.data?.data();
      if (!invite) return;

      const inviteId = event.params.inviteId;
      const invitedUserId =
        invite.invited_user_id ||
        invite.invitedUserId;
      const groupId =
        invite.group_id || invite.groupId;
      const groupName =
        invite.group_name ||
        invite.groupName ||
        "um grupo";
      const invitedByName =
        invite.invited_by_name ||
        invite.invitedByName ||
        "Alguem";

      // Validar campos obrigatórios antes de adquirir lease de dedup
      if (!isSafeDocId(invitedUserId)) {
        logger.error(
          "[GROUP_INVITE] Convite" +
          ` ${inviteId} sem invited_user_id`
        );
        return;
      }

      if (!isSafeDocId(groupId)) {
        logger.error(
          "[GROUP_INVITE] Convite" +
          ` ${inviteId} sem group_id`
        );
        return;
      }

      // Guard de idempotência: pula reentregas at-least-once
      const claim = await claimOnce(event.id);
      if (!claim) return;

      logger.info(
        "[GROUP_INVITE] Enviando notificacao" +
        ` para ${invitedUserId} - Convite` +
        ` para ${groupName}` +
        ` por ${invitedByName}`
      );

      try {
        const senderId =
          invite.invited_by_id ||
          invite.invitedById ||
          null;

        // FIX #2527: docId determinístico (inviteId) para
        // idempotência em retries at-least-once
        await sendAndSaveNotification(
          invitedUserId,
          {
            userId: invitedUserId,
            title: PRESENCE_NOTIFICATIONS.GROUP_INVITE.title["pt-BR"](),
            body: PRESENCE_NOTIFICATIONS.GROUP_INVITE.body["pt-BR"]({
              invitedByName,
              groupName,
            }),
            type: NotificationType.GROUP_INVITE,
            groupId: groupId,
            senderId: senderId,
            senderName: invitedByName,
            action:
              "group_invite/" + inviteId,
          },
          `group_inv_${inviteId}`
        );

        logger.info(
          "[GROUP_INVITE] Notificacao enviada" +
          ` com sucesso para ${invitedUserId}`
        );
        await completeClaim(claim);
      } catch (e) {
        logger.error(
          "[GROUP_INVITE] Erro ao enviar" +
          ` notificacao para ${invitedUserId}:`,
          e
        );
        await releaseClaim(claim);
        throw e;
      }
    }
  );

// ==========================================
// CLEANUP EXPIRED INVITES
// ==========================================

/**
 * Função agendada para limpar convites expirados
 * (mais de 48 horas). Executa diariamente para
 * marcar convites pendentes antigos como EXPIRED.
 */
export const cleanupExpiredInvites = onSchedule(
  {
    schedule: "every 24 hours",
    region: FUNCTION_REGION,
    timeoutSeconds: 300,
  },
  async () => {
    logger.info(
      "[CLEANUP] Iniciando limpeza de" +
      " convites expirados..."
    );

    try {
      // Calcular timestamp de expiração (48h)
      const expirationTime = new Date(
        Date.now() - INVITE_EXPIRATION_MS
      );

      const startedAt = Date.now();
      let lastDoc:
        admin.firestore.QueryDocumentSnapshot |
        undefined;
      let totalUpdated = 0;
      let pageCount = 0;

      while (
        Date.now() - startedAt <
        EXPIRED_INVITES_TIME_BUDGET_MS
      ) {
        let query = getDb()
          .collection("group_invites")
          .where("status", "==", "PENDING")
          .where(
            "created_at",
            "<",
            expirationTime
          )
          .orderBy("created_at", "asc")
          .limit(EXPIRED_INVITES_PAGE_SIZE);

        if (lastDoc) {
          query = query.startAfter(lastDoc);
        }

        const expiredInvitesSnap = await query.get();
        if (expiredInvitesSnap.empty) {
          if (totalUpdated === 0) {
            logger.info(
              "[CLEANUP] Nenhum convite" +
              " expirado encontrado"
            );
          }
          break;
        }

        pageCount++;
        const batch = getDb().batch();

        for (const doc of expiredInvitesSnap.docs) {
          batch.update(doc.ref, {
            status: "EXPIRED",
            expired_at:
              FieldValue
                .serverTimestamp(),
          });
        }

        await batch.commit();
        totalUpdated += expiredInvitesSnap.docs.length;

        if (
          expiredInvitesSnap.size <
          EXPIRED_INVITES_PAGE_SIZE
        ) {
          break;
        }

        lastDoc =
          expiredInvitesSnap.docs[
            expiredInvitesSnap.docs.length - 1
          ];
      }

      logger.info(
        `[CLEANUP] ${totalUpdated}` +
        " convites marcados como EXPIRED" +
        ` em ${pageCount} página(s)`
      );
    } catch (e) {
      logger.error(
        "[CLEANUP] Erro ao limpar" +
        " convites expirados:",
        e
      );
      throw e;
    }
  }
);

// ==========================================
// GROUP INVITE RESPONSE
// ==========================================

/**
 * Trigger quando um convite de grupo é aceito ou
 * recusado. Notifica quem enviou o convite.
 */
export const onGroupInviteResponse =
  onDocumentUpdated(
    {
      document: "group_invites/{inviteId}",
      region: FUNCTION_REGION,
      retry: true,
    },
    async (event) => {
      const before = event.data?.before.data();
      const after = event.data?.after.data();
      if (!before || !after) return;

      const inviteId = event.params.inviteId;
      const beforeStatus = before.status;
      const afterStatus = after.status;

      // Só notifica se mudou de PENDING
      if (beforeStatus !== "PENDING") return;
      if (
        afterStatus !== "ACCEPTED" &&
        afterStatus !== "DECLINED"
      ) {
        return;
      }

      const invitedById =
        after.invited_by_id || after.invitedById;
      const invitedUserName =
        after.invited_user_name ||
        after.invitedUserName ||
        "Um jogador";
      const groupName =
        after.group_name ||
        after.groupName ||
        "seu grupo";

      if (!isSafeDocId(invitedById)) {
        logger.info(
          "[GROUP_INVITE_RESPONSE] Convite" +
          ` ${inviteId} sem invited_by_id`
        );
        return;
      }

      logger.info(
        "[GROUP_INVITE_RESPONSE] Convite" +
        ` ${inviteId}: ${beforeStatus}` +
        ` -> ${afterStatus}`
      );

      if (afterStatus === "ACCEPTED") {
        const membershipReady = await createMembershipForAcceptedGroupInvite(
          inviteId,
          after
        );
        if (!membershipReady) return;
      }

      // Guard de idempotência: só marca processado depois da membership crítica.
      const claim = await claimOnce(event.id);
      if (!claim) return;

      try {
        if (afterStatus === "ACCEPTED") {
          const grpId =
            after.group_id || after.groupId;
          // FIX #2527: docId determinístico p/ idempotência
          await sendAndSaveNotification(
            invitedById,
            {
              userId: invitedById,
              title: PRESENCE_NOTIFICATIONS.GROUP_INVITE_ACCEPTED.title["pt-BR"](),
              body: PRESENCE_NOTIFICATIONS.GROUP_INVITE_ACCEPTED.body["pt-BR"]({
                invitedUserName,
                groupName,
              }),
              type: NotificationType
                .GROUP_INVITE_ACCEPTED,
              groupId: grpId,
              action:
                "group_detail/" + grpId,
            },
            `inv_resp_${inviteId}_ACCEPTED`
          );
        } else {
          // FIX #2527: docId determinístico p/ idempotência
          await sendAndSaveNotification(
            invitedById,
            {
              userId: invitedById,
              title: PRESENCE_NOTIFICATIONS.GROUP_INVITE_DECLINED.title["pt-BR"](),
              body: PRESENCE_NOTIFICATIONS.GROUP_INVITE_DECLINED.body["pt-BR"]({
                invitedUserName,
                groupName,
              }),
              type: NotificationType
                .GROUP_INVITE_DECLINED,
              groupId:
                after.group_id ||
                after.groupId,
            },
            `inv_resp_${inviteId}_DECLINED`
          );
        }

        logger.info(
          "[GROUP_INVITE_RESPONSE]" +
          " Notificacao enviada" +
          ` para ${invitedById}`
        );
        await completeClaim(claim);
      } catch (e) {
        logger.error(
          "[GROUP_INVITE_RESPONSE] Erro ao" +
          ` notificar ${invitedById}:`,
          e
        );
        await releaseClaim(claim);
        throw e;
      }
    }
  );

// ==========================================
// MEMBER JOINED/LEFT GROUP
// ==========================================

/**
 * Trigger quando um membro entra em um grupo.
 * Notifica admins/owners do grupo.
 */
export const onMemberJoined = onDocumentCreated(
  {
    document: "groups/{groupId}/members/{memberId}",
    region: FUNCTION_REGION,
    retry: true,
  },
  async (event) => {
    const member = event.data?.data();
    if (!member) return;
    // Account merge move o vínculo para o UID canônico; não é uma entrada
    // real no grupo e não deve notificar admins como "novo membro".
    if (member.merged_from_alias === true) return;

    const groupId = event.params.groupId;
    const memberId = event.params.memberId;
    if (!isSafeDocId(groupId) || !isSafeDocId(memberId)) return;

    // Não notifica se é o owner
    const role = member.role || member.memberRole;
    if (role === "OWNER") return;

    // Guard de idempotência: pula reentregas at-least-once
    const claim = await claimOnce(event.id);
    if (!claim) return;

    logger.info(
      `[MEMBER_JOINED] Member ${memberId}` +
      ` joined group ${groupId}`
    );

    try {
      // Buscar dados do grupo e do novo membro
      const [groupDoc, memberUserDoc] =
        await Promise.all([
          getDb()
            .collection("groups")
            .doc(groupId)
            .get(),
          getDb()
            .collection("users")
            .doc(memberId)
            .get(),
        ]);

      if (!groupDoc.exists) {
        await completeClaim(claim);
        return;
      }

      const group = groupDoc.data();
      const memberUser = memberUserDoc.exists ?
        memberUserDoc.data() :
        null;
      const memberName =
        memberUser?.name ||
        memberUser?.nickname ||
        "Um jogador";
      const groupName =
        group?.name || "o grupo";

      // Buscar admins e owners
      const adminsSnap = await getDb()
        .collection("groups")
        .doc(groupId)
        .collection("members")
        .where("status", "==", "ACTIVE")
        .where(
          "role",
          "in",
          ["ADMIN", "OWNER"]
        )
        .limit(MAX_ADMIN_RECIPIENTS_QUERY)
        .get();

      type DocSnap =
        admin.firestore.QueryDocumentSnapshot;
      const adminIds = adminsSnap.docs
        .filter((doc: DocSnap) => isActiveMembershipDoc(doc))
        .map((doc: DocSnap) => doc.id)
        .filter(
          (id: string) => id !== memberId
        );

      if (adminIds.length > 0) {
        await sendNotificationToUsers(
          adminIds,
          {
            title: PRESENCE_NOTIFICATIONS.MEMBER_JOINED.title["pt-BR"](),
            body: PRESENCE_NOTIFICATIONS.MEMBER_JOINED.body["pt-BR"]({
              memberName,
              groupName,
            }),
            type:
              NotificationType.MEMBER_JOINED,
            data: {
              groupId: groupId,
              memberId: memberId,
              action:
                "group_detail/" + groupId,
            },
          }
        );

        logger.info(
          "[MEMBER_JOINED] Notificacao" +
          " enviada para " +
          `${adminIds.length} admins`
        );
      }
      await completeClaim(claim);
    } catch (e) {
      logger.error(
        "[MEMBER_JOINED] Erro ao processar:",
        e
      );
      await releaseClaim(claim);
      throw e;
    }
  }
);

/**
 * Trigger quando um membro sai de um grupo.
 * Notifica admins/owners do grupo.
 */
export const onMemberLeft = onDocumentDeleted(
  {
    document: "groups/{groupId}/members/{memberId}",
    region: FUNCTION_REGION,
    retry: true,
  },
  async (event) => {
    const groupId = event.params.groupId;
    const memberId = event.params.memberId;
    if (!isSafeDocId(groupId) || !isSafeDocId(memberId)) return;

    // Guard de idempotência: pula reentregas at-least-once
    const claim = await claimOnce(event.id);
    if (!claim) return;

    logger.info(
      `[MEMBER_LEFT] Member ${memberId}` +
      ` left group ${groupId}`
    );

    try {
      // Buscar dados do grupo e do membro
      const [groupDoc, memberUserDoc] =
        await Promise.all([
          getDb()
            .collection("groups")
            .doc(groupId)
            .get(),
          getDb()
            .collection("users")
            .doc(memberId)
            .get(),
        ]);

      if (!groupDoc.exists) {
        await completeClaim(claim);
        return;
      }

      const group = groupDoc.data();
      const memberUser = memberUserDoc.exists ?
        memberUserDoc.data() :
        null;
      const memberName =
        memberUser?.name ||
        memberUser?.nickname ||
        "Um jogador";
      const groupName =
        group?.name || "o grupo";

      // Buscar admins e owners
      const adminsSnap = await getDb()
        .collection("groups")
        .doc(groupId)
        .collection("members")
        .where("status", "==", "ACTIVE")
        .where(
          "role",
          "in",
          ["ADMIN", "OWNER"]
        )
        .limit(MAX_ADMIN_RECIPIENTS_QUERY)
        .get();

      type DocSnap =
        admin.firestore.QueryDocumentSnapshot;
      const adminIds = adminsSnap.docs
        .filter((doc: DocSnap) => isActiveMembershipDoc(doc))
        .map((doc: DocSnap) => doc.id);

      if (adminIds.length > 0) {
        await sendNotificationToUsers(
          adminIds,
          {
            title: PRESENCE_NOTIFICATIONS.MEMBER_LEFT.title["pt-BR"](),
            body: PRESENCE_NOTIFICATIONS.MEMBER_LEFT.body["pt-BR"]({
              memberName,
              groupName,
            }),
            type:
              NotificationType.MEMBER_LEFT,
            data: {
              groupId: groupId,
              memberId: memberId,
              action:
                "group_detail/" + groupId,
            },
          }
        );

        logger.info(
          "[MEMBER_LEFT] Notificacao" +
          " enviada para " +
          `${adminIds.length} admins`
        );
      }
      await completeClaim(claim);
    } catch (e) {
      logger.error(
        "[MEMBER_LEFT] Erro ao processar:",
        e
      );
      await releaseClaim(claim);
      throw e;
    }
  }
);

// ==========================================
// CASHBOX NOTIFICATIONS
// ==========================================

/**
 * Trigger quando uma transação de caixa é criada.
 * Notifica admins do grupo sobre entradas e saídas.
 */
export const onCashboxTransaction =
  onDocumentCreated(
    {
      document: "groups/{groupId}/cashbox/{transactionId}",
      region: FUNCTION_REGION,
      retry: true,
    },
    async (event) => {
      const transaction = event.data?.data();
      if (!transaction) return;

      const groupId = event.params.groupId;
      const transactionId =
        event.params.transactionId;
      if (!isSafeDocId(groupId) || !isSafeDocId(transactionId)) return;

      const txType =
        transaction.type ||
        transaction.transactionType;
      const rawAmount = transaction.amount;
      const parsedAmount =
        typeof rawAmount === "number" ?
          rawAmount :
          typeof rawAmount === "string" && rawAmount.trim() !== "" ?
            Number(rawAmount) :
            0;
      const amount = Number.isFinite(parsedAmount) ? parsedAmount : 0;
      const description =
        transaction.description || "";
      const createdById =
        transaction.created_by_id ||
        transaction.createdById;

      // Guard de idempotência: pula reentregas at-least-once
      const claim = await claimOnce(event.id);
      if (!claim) return;

      logger.info(
        `[CASHBOX] Transaction ${transactionId}` +
        ` in group ${groupId}:` +
        ` ${txType} R$${amount}`
      );

      try {
        // Buscar dados do grupo e admins/owners em paralelo
        const [groupDoc, adminsSnap] = await Promise.all([
          getDb()
            .collection("groups")
            .doc(groupId)
            .get(),
          getDb()
            .collection("groups")
            .doc(groupId)
            .collection("members")
            .where("status", "==", "ACTIVE")
            .where(
              "role",
              "in",
              ["ADMIN", "OWNER"]
            )
            .limit(MAX_ADMIN_RECIPIENTS_QUERY)
            .get(),
        ]);
        if (!groupDoc.exists) {
          await completeClaim(claim);
          return;
        }

        type DocSnap =
          admin.firestore.QueryDocumentSnapshot;
        const adminIds = adminsSnap.docs
          .filter((doc: DocSnap) => isActiveMembershipDoc(doc))
          .map((doc: DocSnap) => doc.id)
          .filter(
            (id: string) => id !== createdById
          );

        if (adminIds.length === 0) {
          await completeClaim(claim);
          return;
        }

        const isEntry =
          txType === "ENTRY" ||
          txType === "INCOME" ||
          txType === "RECEITA";
        const notificationType = isEntry ?
          NotificationType.CASHBOX_ENTRY :
          NotificationType.CASHBOX_EXIT;

        const title = isEntry ?
          PRESENCE_NOTIFICATIONS.CASHBOX_ENTRY.title["pt-BR"]() :
          PRESENCE_NOTIFICATIONS.CASHBOX_EXIT.title["pt-BR"]();
        const amountStr = amount.toFixed(2);
        const verb = isEntry ?
          "adicionado" :
          "retirado";
        const descPart = description ?
          ` - ${description}` :
          "";
        const body =
          `R$${amountStr} ${verb}${descPart}`;

        await sendNotificationToUsers(
          adminIds,
          {
            title,
            body,
            type: notificationType,
            data: {
              groupId: groupId,
              transactionId: transactionId,
              action:
                "group_cashbox/" + groupId,
            },
          }
        );

        logger.info(
          "[CASHBOX] Notificacao enviada" +
          ` para ${adminIds.length} admins`
        );
        await completeClaim(claim);
      } catch (e) {
        logger.error(
          "[CASHBOX] Erro ao processar" +
          " transacao:",
          e
        );
        await releaseClaim(claim);
        throw e;
      }
    }
  );

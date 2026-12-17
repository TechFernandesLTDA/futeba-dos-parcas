import {onCall, HttpsError} from "firebase-functions/v2/https";
import {logger} from "firebase-functions/v2";
import {FieldValue} from "firebase-admin/firestore";
import {randomUUID} from "node:crypto";
import {FUNCTION_REGION} from "../constants";
import {db} from "../_db";
import {isRecord, isSafeDocId} from "../validation/guards";
import {checkRateLimit} from "../middleware/rate-limiter";

export interface SetManualPlayerPresenceRequest {
  gameId: string;
  userId: string;
  wasPresent: boolean;
  notes?: string;
}

export interface SetManualPlayerPresenceResult {
  success: true;
  gameId: string;
  userId: string;
  wasPresent: boolean;
}

export const MAX_MANUAL_PRESENCES_WITHOUT_CHECKIN = 2;

export const SET_MANUAL_PRESENCE_RATE_LIMIT = {
  maxRequests: 30,
  windowMs: 60 * 1000,
  keyPrefix: "set_manual_player_presence",
};

const MANUAL_PRESENCE_LIMIT_MESSAGE =
  "Limite de 2 presenças manuais sem check-in por jogo atingido. " +
  "Oriente os demais jogadores a fazerem check-in por GPS ou QR Code.";

/**
 * Valida e normaliza o payload da callable setManualPlayerPresence.
 *
 * @param {unknown} data Payload bruto recebido na chamada.
 * @return {SetManualPlayerPresenceRequest} Payload validado.
 */
function parseManualPresenceRequest(
  data: unknown
): SetManualPlayerPresenceRequest {
  if (!isRecord(data) || !isSafeDocId(data.gameId)) {
    throw new HttpsError("invalid-argument", "gameId obrigatório.");
  }
  if (!isSafeDocId(data.userId)) {
    throw new HttpsError("invalid-argument", "userId obrigatório.");
  }
  if (typeof data.wasPresent !== "boolean") {
    throw new HttpsError("invalid-argument", "wasPresent deve ser booleano.");
  }
  let notes: string | undefined;
  if (data.notes !== undefined && data.notes !== null) {
    if (typeof data.notes !== "string") {
      throw new HttpsError("invalid-argument", "notes inválido.");
    }
    const trimmed = data.notes.trim();
    if (trimmed.length > 280) {
      throw new HttpsError(
        "invalid-argument",
        "notes deve ter no máximo 280 caracteres."
      );
    }
    notes = trimmed;
  }

  return {
    gameId: data.gameId.trim(),
    userId: data.userId.trim(),
    wasPresent: data.wasPresent,
    notes,
  };
}

/**
 * Verifica permissão direta no documento do jogo (owner, co-organizador, ADMIN).
 *
 * @param {Record<string, unknown>} game Documento do jogo.
 * @param {string} uid UID do caller.
 * @param {boolean} isAdmin Flag de ADMIN global.
 * @return {boolean} Se já possui autorização direta.
 */
function isDirectGameManager(
  game: Record<string, unknown>,
  uid: string,
  isAdmin: boolean
): boolean {
  if (isAdmin) return true;
  if (game.owner_id === uid || game.ownerId === uid) return true;
  const coOrganizers = Array.isArray(game.co_organizers) ?
    game.co_organizers :
    [];
  return coOrganizers.includes(uid);
}

/**
 * Verifica permissão de gestor do jogo incluindo admin/owner ativo do grupo.
 *
 * @param {FirebaseFirestore.Transaction} tx Transação Firestore ativa.
 * @param {Record<string, unknown>} game Documento do jogo.
 * @param {string} uid UID do caller.
 * @param {boolean} isAdmin Flag de ADMIN global.
 * @return {Promise<boolean>} true quando autorizado a gerir a partida.
 */
export async function isAuthorizedGameOrGroupManager(
  tx: FirebaseFirestore.Transaction,
  game: Record<string, unknown>,
  uid: string,
  isAdmin: boolean
): Promise<boolean> {
  if (isDirectGameManager(game, uid, isAdmin)) {
    return true;
  }

  const rawGroupId = game.group_id ?? game.groupId;
  if (!isSafeDocId(rawGroupId)) {
    return false;
  }

  const groupRef = db().doc(`groups/${rawGroupId}`);
  const memberRef = db().doc(`groups/${rawGroupId}/members/${uid}`);
  const [groupSnap, memberSnap] = await Promise.all([
    tx.get(groupRef),
    tx.get(memberRef),
  ]);

  if (groupSnap.exists) {
    const groupData = groupSnap.data() ?? {};
    if (groupData.owner_id === uid || groupData.ownerId === uid) {
      return true;
    }
  }

  if (memberSnap.exists) {
    const memberData = memberSnap.data() ?? {};
    const status = String(memberData.status ?? "");
    const role = String(memberData.role ?? "");
    if (status === "ACTIVE" && (role === "OWNER" || role === "ADMIN")) {
      return true;
    }
  }

  return false;
}

/**
 * Marca ou desmarca presença manual auditada de um jogador confirmado.
 * Limitada a até 2 presenças manuais sem check-in por partida (exceto ADMIN).
 */
export const setManualPlayerPresence = onCall<SetManualPlayerPresenceRequest>(
  {
    region: FUNCTION_REGION,
    enforceAppCheck: process.env.FUNCTIONS_EMULATOR !== "true",
    consumeAppCheckToken: true,
  },
  async (request): Promise<SetManualPlayerPresenceResult> => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Login obrigatório.");
    }

    const callerUid = request.auth.uid;
    const isAdmin = request.auth.token?.role === "ADMIN";
    const payload = parseManualPresenceRequest(request.data);

    const rateLimit = await checkRateLimit(
      callerUid,
      SET_MANUAL_PRESENCE_RATE_LIMIT
    );
    if (!rateLimit.allowed) {
      const retryAfter = Math.max(
        1,
        Math.ceil((rateLimit.resetAt.getTime() - Date.now()) / 1000)
      );
      throw new HttpsError(
        "resource-exhausted",
        `Muitas tentativas. Tente novamente em ${retryAfter} segundos.`,
        {retryAfter}
      );
    }

    const gameRef = db().doc(`games/${payload.gameId}`);
    const confirmationId = `${payload.gameId}_${payload.userId}`;
    const targetConfRef = db().doc(`confirmations/${confirmationId}`);
    const confirmedQuery = db()
      .collection("confirmations")
      .where("game_id", "==", payload.gameId)
      .where("status", "==", "CONFIRMED");

    try {
      await db().runTransaction(async (tx) => {
        const [gameSnap, targetConfSnap, confirmedSnap] = await Promise.all([
          tx.get(gameRef),
          tx.get(targetConfRef),
          tx.get(confirmedQuery),
        ]);

        if (!gameSnap.exists) {
          throw new HttpsError("not-found", "Jogo não encontrado.");
        }
        const game = gameSnap.data() ?? {};
        const status = String(game.status ?? "");
        if (status !== "CONFIRMED" && status !== "LIVE") {
          throw new HttpsError(
            "failed-precondition",
            "Presença manual só é permitida em jogos CONFIRMED ou LIVE."
          );
        }

        const isManager = await isAuthorizedGameOrGroupManager(
          tx,
          game,
          callerUid,
          isAdmin
        );
        if (!isManager) {
          throw new HttpsError(
            "permission-denied",
            "Apenas gestores do jogo ou do grupo podem marcar presença manual."
          );
        }

        if (!targetConfSnap.exists) {
          throw new HttpsError(
            "not-found",
            "Confirmação do jogador não encontrada."
          );
        }
        const targetConf = targetConfSnap.data() ?? {};
        if (targetConf.status !== "CONFIRMED") {
          throw new HttpsError(
            "failed-precondition",
            "O jogador precisa estar confirmado na partida."
          );
        }

        const targetAlreadyCheckedIn = targetConf.checked_in === true;
        if (
          payload.userId === callerUid &&
          !isAdmin &&
          !targetAlreadyCheckedIn
        ) {
          throw new HttpsError(
            "permission-denied",
            "Não é permitido marcar a própria presença manualmente " +
              "sem check-in."
          );
        }

        if (payload.wasPresent && !isAdmin && !targetAlreadyCheckedIn) {
          const existingManualWithoutCheckin = confirmedSnap.docs.filter(
            (doc) => {
              if (doc.id === confirmationId) return false;
              const confData = doc.data() ?? {};
              return (
                confData.was_present === true &&
                confData.checked_in !== true
              );
            }
          ).length;

          if (
            existingManualWithoutCheckin + 1 >
            MAX_MANUAL_PRESENCES_WITHOUT_CHECKIN
          ) {
            throw new HttpsError(
              "resource-exhausted",
              MANUAL_PRESENCE_LIMIT_MESSAGE
            );
          }
        }

        const updateData: Record<string, unknown> = {
          was_present: payload.wasPresent,
          presence_method: payload.wasPresent ?
            "manual_manager" :
            FieldValue.delete(),
          manual_marked_by: callerUid,
          updated_at: FieldValue.serverTimestamp(),
        };
        if (payload.notes !== undefined) {
          updateData.manual_presence_notes = payload.notes ?
            payload.notes :
            FieldValue.delete();
        }

        tx.update(targetConfRef, updateData);
      });

      const suffix = randomUUID().slice(0, 8);
      const auditId =
        `manual_presence_${payload.gameId}_${payload.userId}_` +
        `${callerUid}_${suffix}`;
      await db().collection("audit_logs").doc(auditId).set({
        type: "SET_MANUAL_PLAYER_PRESENCE",
        game_id: payload.gameId,
        target_user_id: payload.userId,
        manager_uid: callerUid,
        is_admin: isAdmin,
        was_present: payload.wasPresent,
        notes: payload.notes ?? null,
        created_at: FieldValue.serverTimestamp(),
      });

      return {
        success: true,
        gameId: payload.gameId,
        userId: payload.userId,
        wasPresent: payload.wasPresent,
      };
    } catch (error) {
      if (error instanceof HttpsError) throw error;
      logger.error("setManualPlayerPresence failed", {
        error,
        gameId: payload.gameId,
        userId: payload.userId,
        callerUid,
      });
      throw new HttpsError(
        "internal",
        "Não foi possível atualizar a presença manual."
      );
    }
  }
);

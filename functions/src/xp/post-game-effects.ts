import {FieldValue} from "firebase-admin/firestore";
import {logger} from "firebase-functions/v2";
import {db} from "../_db";
import type {Game} from "../models";
import {
  NotificationType,
  sendAndSaveNotification,
} from "../notifications/helpers";
import type {PlayerXpTransactionResult} from "./player-xp-transaction";

interface NotificationModule {
  sendStreakNotificationIfMilestone: (
    userId: string,
    currentStreak: number,
    previousStreak?: number
  ) => Promise<boolean>;
}

let notificationPromise: Promise<NotificationModule> | null = null;

/**
 * Lazy load do módulo de notificações (cacheia a Promise para evitar
 * imports duplicados em cold start concorrente).
 * @return {Promise<NotificationModule>} Módulo de notificações.
 */
function getNotifications(): Promise<NotificationModule> {
  if (!notificationPromise) {
    notificationPromise = import("../notifications.js").catch((err) => {
      notificationPromise = null;
      throw err;
    });
  }
  return notificationPromise;
}

/**
 * Cria a promise de notificação de comeback e streak para um jogador
 * cujo XP foi processado na transação.
 *
 * @param {string} gameId ID do jogo.
 * @param {string} uid ID do jogador.
 * @param {PlayerXpTransactionResult} transactionResult Resultado da transação.
 * @return {Promise<void>} Promise de envio tratada sem propagar erro.
 */
export function buildPlayerPostGameNotificationTask(
  gameId: string,
  uid: string,
  transactionResult: PlayerXpTransactionResult
): Promise<void> {
  return (async () => {
    try {
      if (transactionResult.comebackXp > 0) {
        await sendAndSaveNotification(uid, {
          userId: uid,
          title: "Tá de volta! 🔙",
          body:
            `Você voltou pra pelada e ganhou +${transactionResult.comebackXp} XP.`,
          type: NotificationType.ACHIEVEMENT,
          action: "achievements",
        }, `xp_comeback_${gameId}_${uid}`);
      }
      const notifModule = await getNotifications();
      await notifModule.sendStreakNotificationIfMilestone(
        uid,
        transactionResult.streak,
        transactionResult.previousStreak
      );
    } catch (err) {
      logger.error(
        "[STREAK] Error sending " +
        "notification for " +
        `user ${uid}:`,
        err
      );
    }
  })();
}

/**
 * Marca o jogo como processado, aguarda notificações de streak e gera
 * a atividade consolidada de jogo finalizado.
 *
 * @param {object} params Parâmetros de finalização pós-jogo.
 * @return {Promise<void>} Conclusão dos efeitos pós-jogo.
 */
export async function finalizeGameXpAndSideEffects(params: {
  gameId: string;
  after: Game;
  afterRef: FirebaseFirestore.DocumentReference;
  activeSeason: string | null;
  now: FirebaseFirestore.FieldValue;
  streakNotificationPromises: Promise<void>[];
  lockToken?: string;
  failedUserIds?: string[];
}): Promise<void> {
  const {
    gameId,
    after,
    afterRef,
    activeSeason,
    now,
    streakNotificationPromises,
    lockToken,
    failedUserIds,
  } = params;

  const hasFailures = Boolean(failedUserIds && failedUserIds.length > 0);

  await db().runTransaction(async (tx) => {
    const freshSnap = await tx.get(afterRef);
    const fresh = freshSnap.data() as (Game & {xp_lock_token?: string}) | undefined;
    if (
      lockToken &&
      fresh?.xp_lock_token &&
      fresh.xp_lock_token !== lockToken
    ) {
      logger.warn(
        `[XP_LOCK] Game ${gameId}: fencing token mismatch on finalize — skipping.`
      );
      return;
    }

    tx.update(afterRef, {
      xp_processed: !hasFailures,
      xp_processing: false,
      ...(hasFailures ?
        {
          xp_processing_error:
            `Partial XP failure for users: ${failedUserIds!.join(", ")}`,
        } :
        {
          xp_processed_at: now,
          xp_reward_status: "PROCESSED",
          voting_xp_pending: false,
        }),
      xp_lock_token: FieldValue.delete(),
      xp_lock_expires_at: FieldValue.delete(),
      ...(activeSeason && !hasFailures ? {season_id: activeSeason} : {}),
    });
  });

  logger.info(
    `Game ${gameId} processing ` +
    "complete " +
    "(player transactions committed)."
  );

  if (streakNotificationPromises.length > 0) {
    await Promise.all(streakNotificationPromises);
    logger.info(
      "[STREAK] " +
      `${streakNotificationPromises.length} ` +
      "streak notification(s) processed"
    );
  }

  if ((after as Game & {activity_generated?: boolean}).activity_generated) {
    return;
  }

  try {
    const {
      generateGameFinishedActivityDirect,
    } = await import("../activities.js");
    await generateGameFinishedActivityDirect(
      gameId, after, db()
    );
  } catch (e) {
    logger.error(
      "[CONSOLIDATED] Erro ao gerar " +
      `atividade para game ${gameId}:`,
      e
    );
  }
}

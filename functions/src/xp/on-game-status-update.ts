import {FieldValue} from "firebase-admin/firestore";
import {logger} from "firebase-functions/v2";
import type {FirestoreEvent, Change, DocumentSnapshot} from "firebase-functions/v2/firestore";
import {db} from "../_db";
import {
  determineGameResults,
  getGameDate,
  getOpponentScore,
  getWeekKey,
  toGameConfirmation,
  toLiveScore,
  toTeam,
} from "../game/helpers";
import type {Game, Team} from "../models";
import {runWithConcurrency} from "../utils/firestore-batch";
import {isGameShape} from "../validation/guards";
import {
  buildDerivedEventStats,
  buildWaitlistMap,
  normalizeGamificationSettings,
} from "./bonus-rules";
import {
  acquireGameXpProcessingLockWithToken,
  filterAndClampConfirmations,
  validateFetchedGameAndSoftGate,
  validateGameSecurityAndShouldProcess,
} from "./game-validation-gate";
import {
  fetchXpIdempotencyState,
  processSinglePlayerXp,
} from "./player-xp-transaction";
import {
  buildPlayerPostGameNotificationTask,
  finalizeGameXpAndSideEffects,
} from "./post-game-effects";
import {brtDateKey} from "./streaks";
import {MAX_CONCURRENT_OPS, MIN_PLAYERS_FOR_XP} from "../constants";

const GAME_CONFIRMATIONS_QUERY_LIMIT = 200;
const GAME_TEAMS_QUERY_LIMIT = 100;
// #4629 item 8: piso central em shared/xp-constants.json (valor 6).
const MIN_PLAYERS = MIN_PLAYERS_FOR_XP;

/**
 * Handler principal do trigger `onGameStatusUpdate` (games/{gameId}).
 * Orquestra validação de segurança, lock transacional, gate anti-fraude,
 * cálculo/transação de XP por jogador e efeitos pós-jogo.
 *
 * @param {FirestoreEvent} event Evento de atualização do Firestore.
 * @return {Promise<void>} Conclusão do processamento.
 */
export async function handleGameStatusUpdate(
  event: FirestoreEvent<
    Change<DocumentSnapshot> | undefined,
    {gameId: string}
  >
): Promise<void> {
  if (!event.data) return;

  const gameId = event.params.gameId;

  const beforeRaw = event.data.before.data();
  const afterRaw = event.data.after.data();
  if (!isGameShape(beforeRaw) || !isGameShape(afterRaw)) {
    logger.error(
      `[GUARD] onGameStatusUpdate: Game ${gameId} malformado`,
      {hasBefore: !!beforeRaw, hasAfter: !!afterRaw}
    );
    return;
  }
  const before: Game = beforeRaw;
  const after: Game = afterRaw;

  const shouldProcess = await validateGameSecurityAndShouldProcess(
    gameId,
    before,
    after
  );
  if (!shouldProcess) return;

  const gameRef = event.data.after.ref;
  const lockResult = await acquireGameXpProcessingLockWithToken(
    gameId,
    gameRef
  );
  if (!lockResult.locked) return;
  const lockToken = lockResult.lockToken;

  logger.info(`Processing Game ${gameId} for XP...`);

  try {
    const gameDocRef = db().collection("games")
      .doc(gameId) as FirebaseFirestore.DocumentReference & {
        collection?: (
          name: string
        ) => FirebaseFirestore.CollectionReference;
      };
    const waitlistDocsPromise: Promise<
      FirebaseFirestore.QueryDocumentSnapshot[]
    > =
      typeof gameDocRef.collection === "function" ?
        gameDocRef.collection("waitlist")
          .limit(500)
          .get()
          .then((snap) => snap?.docs ?? []) :
        Promise.resolve([]);

    const [
      confirmationsSnap,
      teamsSnap,
      liveScoreDoc,
      settingsSnap,
      seasonSnap,
      gameSnap,
      gameEventsSnap,
      waitlistDocs,
    ] = await Promise.all([
      db().collection("confirmations")
        .where("game_id", "==", gameId)
        .where("status", "==", "CONFIRMED")
        .limit(GAME_CONFIRMATIONS_QUERY_LIMIT)
        .get(),
      db().collection("teams")
        .where("game_id", "==", gameId)
        .limit(GAME_TEAMS_QUERY_LIMIT)
        .get(),
      db().collection("live_scores")
        .doc(gameId)
        .get(),
      db().collection("app_settings")
        .doc("gamification")
        .get(),
      db().collection("seasons")
        .where("is_active", "==", true)
        .limit(1)
        .get(),
      lockResult.gameData ?
        Promise.resolve(null) :
        db().collection("games").doc(gameId).get(),
      db().collection("game_events")
        .where("game_id", "==", gameId)
        .limit(500)
        .get(),
      waitlistDocsPromise,
    ]);

    const confirmations = confirmationsSnap.docs
      .map((d) => toGameConfirmation(d.data()));

    const gameData = lockResult.gameData ??
      (gameSnap?.data() as Game | undefined);
    const gateCheck = await validateFetchedGameAndSoftGate({
      gameId,
      gameData,
      afterRef: event.data.after.ref,
      confirmationsDocs: confirmationsSnap.docs,
      liveScoreDoc,
      gameEventsSnap,
    });
    if (!gateCheck.ok || !gameData) return;

    const validConfirmations = filterAndClampConfirmations(
      gameId,
      confirmations
    );

    const teams = teamsSnap.docs.map(
      (d) => toTeam(d.id, d.data())
    );
    const liveScore = liveScoreDoc.exists ?
      toLiveScore(liveScoreDoc.data()) :
      null;
    const activeSeason = seasonSnap && !seasonSnap.empty ?
      seasonSnap.docs[0].id :
      null;

    const settings = normalizeGamificationSettings(
      settingsSnap.exists ? settingsSnap.data() : undefined,
    );
    const eventStats = buildDerivedEventStats(
      gameEventsSnap?.docs ?? [],
      settings,
      validConfirmations,
    );
    const waitlistEntriesByUser = buildWaitlistMap(
      waitlistDocs ?? [],
    );

    if (validConfirmations.length < MIN_PLAYERS) {
      logger.info(
        "Not enough players " +
        `(${validConfirmations.length}` +
        `/${MIN_PLAYERS}). ` +
        "Marking processed."
      );
      // #4629 item 8: status honesto (antes ficava ELIGIBLE e as telas
      // mostravam "liberadas"/"validado" para um jogo que nunca pagou).
      await event.data.after.ref.update({
        xp_processed: true,
        xp_processing: false,
        xp_processed_at: FieldValue.serverTimestamp(),
        xp_reward_status: "INELIGIBLE_MIN_PLAYERS",
        xp_reward_hold_reasons: ["MIN_PLAYERS"],
        xp_lock_token: FieldValue.delete(),
        xp_lock_expires_at: FieldValue.delete(),
      });
      return;
    }

    const teamResults = determineGameResults(teams, liveScore);
    const teamByUserId = new Map<string, Team>();
    const opponentScoreByTeamId = new Map<string, number>();
    for (const t of teams) {
      opponentScoreByTeamId.set(t.id, getOpponentScore(t, liveScore, teams));
      for (const pid of t.playerIds) {
        teamByUserId.set(pid, t);
      }
    }
    const confirmedUserIds = new Set(validConfirmations.map((c) => c.userId));

    const {
      alreadyProcessedUserIds,
      mvpVotingAlreadyPaid,
      worstVotingAlreadyPaid,
    } = await fetchXpIdempotencyState(
      gameId,
      after,
      validConfirmations
    );

    const now = FieldValue.serverTimestamp();
    const gameDate = getGameDate(gameData);
    const gameDateKey = brtDateKey(gameDate);
    const monthKey = gameDateKey.substring(0, 7);
    const weekKey = getWeekKey(gameDate);

    const pendingConfirmations = validConfirmations.filter(
      (c) => !alreadyProcessedUserIds.has(c.userId)
    );

    const settled = await runWithConcurrency(
      pendingConfirmations,
      MAX_CONCURRENT_OPS,
      (conf) => processSinglePlayerXp({
        gameId,
        conf,
        validConfirmations,
        teams,
        teamResults,
        liveScore,
        after,
        gameData,
        settings,
        eventStats,
        waitlistEntriesByUser,
        manualRewardApproval: gateCheck.manualRewardApproval,
        mvpVotingAlreadyPaid,
        worstVotingAlreadyPaid,
        activeSeason,
        gameDate,
        gameDateKey,
        monthKey,
        weekKey,
        now,
        teamByUserId,
        confirmedUserIds,
        opponentScoreByTeamId,
      })
    );

    const streakNotificationPromises: Promise<void>[] = [];
    const dlqPromises: Promise<unknown>[] = [];
    const permanentFailedUserIds: string[] = [];
    let firstTransientError: unknown = null;

    for (let i = 0; i < settled.length; i++) {
      const outcome = settled[i];
      const uid = pendingConfirmations[i].userId;
      if (outcome.status === "fulfilled") {
        const transactionResult = outcome.value;
        if (transactionResult.alreadyProcessed) {
          logger.info(
            "[XP_IDEMPOTENCY] Player " +
            `${uid} already processed for ` +
            `game ${gameId} inside transaction`
          );
        } else {
          streakNotificationPromises.push(
            buildPlayerPostGameNotificationTask(
              gameId,
              uid,
              transactionResult
            )
          );
        }
        continue;
      }

      const reason = outcome.reason;
      const errMsg = reason instanceof Error ? reason.message : String(reason);
      const isPermanentMissingUser = errMsg.includes("não encontrado");
      if (isPermanentMissingUser) {
        permanentFailedUserIds.push(uid);
        logger.error(
          `[XP_DLQ] Permanent player failure for game=${gameId}, uid=${uid}`,
          reason
        );
        dlqPromises.push(
          db().collection("dead_letter_queue")
            .doc(`xp_${gameId}_${uid}`)
            .set({
              type: "XP_PLAYER_PROCESSING",
              game_id: gameId,
              user_id: uid,
              reason: errMsg,
              resolved: false,
              created_at: FieldValue.serverTimestamp(),
            }, {merge: true})
            .catch((dlqErr) => logger.error("[XP_DLQ] Failed writing DLQ", dlqErr))
        );
      } else if (!firstTransientError) {
        firstTransientError = reason;
      }
    }

    if (dlqPromises.length > 0) {
      await Promise.all(dlqPromises);
    }

    if (firstTransientError) {
      throw firstTransientError;
    }

    await finalizeGameXpAndSideEffects({
      gameId,
      after,
      afterRef: event.data.after.ref,
      activeSeason,
      now,
      streakNotificationPromises,
      lockToken,
      failedUserIds: permanentFailedUserIds.length > 0 ?
        permanentFailedUserIds :
        undefined,
    });
  } catch (error) {
    logger.error(
      `Game ${gameId} processing failed.`,
      error
    );
    await event.data.after.ref.update({
      xp_processing: false,
      xp_processing_error:
        "Internal processing error. Reference: game_" + gameId,
      xp_lock_token: FieldValue.delete(),
      xp_lock_expires_at: FieldValue.delete(),
    });
    throw error;
  }
}

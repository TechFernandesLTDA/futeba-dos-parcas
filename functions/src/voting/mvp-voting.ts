/**
 * SISTEMA DE VOTAÇÃO MVP - P2 #39
 *
 * Implementa votação atômica usando Firestore
 * transactions para prevenir race conditions em
 * votações concorrentes.
 *
 * PROBLEMAS RESOLVIDOS:
 * - TOCTOU race condition em submissão de votos
 * - Contagem inconsistente de votos
 * - Proteção contra voto duplicado
 *   (mesmo usuário votando 2x)
 * - Tallying atômico
 *   (contagem + atualização de confirmações + game)
 *
 * GARANTIAS:
 * - Atomicidade: Leitura + escrita do voto
 *   dentro de transaction
 * - Idempotência: Document ID determinístico
 *   previne duplicatas
 * - Consistência: concludeVoting() lê e escreve
 *   atomicamente
 * - Retry automático: Firestore retenta
 *   transactions em conflito
 *
 * @see specs/P2_39_MVP_VOTING_RACE_CONDITION_FIX.md
 */

import {logger} from "firebase-functions/v2";
import * as admin from "firebase-admin";
import {FieldValue} from "firebase-admin/firestore";
import {
  onCall,
  HttpsError,
} from "firebase-functions/v2/https";
// SECURITY: Rate limiter para prevenir abuso
import {
  checkRateLimit,
} from "../middleware/rate-limiter";
import {
  requireProfileComplete,
} from "../middleware/require-profile-complete";
import {isRecord} from "../validation/guards";
import {
  MVP_VOTE_WINDOW_HOURS,
  XP_ACTIONS,
  MAX_XP_PER_GAME,
  MIN_XP_PER_GAME,
  MIN_PLAYERS_FOR_XP,
} from "../constants";

const HELD_VOTING_REWARD_STATUSES = new Set([
  "HELD_FOR_REVIEW",
  "REJECTED_BY_ADMIN",
  "INELIGIBLE_MIN_PLAYERS",
  "PENDING_VALIDATION",
]);
import {ERROR_MSGS} from "../error-messages";
import {
  checkMilestones,
  getLevelForXp,
} from "../xp/pipeline";
import {
  getGameDate,
  getWeekKey,
  isRawParticipationEligible,
  rawParticipationIneligibility,
  normalizeGameGender,
} from "../game/helpers";
import type {ParticipationIneligibility} from "../game/helpers";
import {Game, UserStatistics} from "../models";
import {isGameShape} from "../validation/guards";
import {
  buildMilestoneBadgeDoc,
  buildUserBadgeAggregateDoc,
} from "../badges/user-badge-docs";

import {db as getFirestore} from "../_db";
import {txGetAll} from "../utils/firestore-batch";
import {brtDateKey} from "../xp/streaks";

// ==========================================
// CONSTANTES
// ==========================================

/** Janela de votação (importada de constants.ts) */
const VOTE_WINDOW_HOURS = MVP_VOTE_WINDOW_HOURS;

/**
 * Mensagem para quem não pode votar, pelo motivo real (#4629, item 11).
 * @param {ParticipationIneligibility} reason Condição que falhou.
 * @return {string} Mensagem em pt-BR para o cliente.
 */
export function voterIneligibleMessage(
  reason: ParticipationIneligibility
): string {
  switch (reason) {
  case "SUSPICIOUS_OVERLAP":
    return ERROR_MSGS.VOTER_SUSPICIOUS_OVERLAP;
  case "NO_PRESENCE":
    return ERROR_MSGS.VOTER_NO_PRESENCE;
  default:
    return ERROR_MSGS.CONFIRMED_PLAYERS_ONLY;
  }
}

/**
 * Monta a entrada de milestones a partir do documento canônico já persistido
 * pela transação de conclusão da votação. Nenhum contador é recalculado aqui.
 *
 * @param {Record<string, unknown>} statsData Estatísticas persistidas.
 * @return {UserStatistics} Snapshot exato usado pela avaliação de milestones.
 */
export function buildCanonicalVotingMilestoneStatistics(
  statsData: Record<string, unknown>
): UserStatistics {
  return {
    totalGames: (statsData.totalGames as number) || 0,
    totalGoals: (statsData.totalGoals as number) || 0,
    totalAssists: (statsData.totalAssists as number) || 0,
    totalSaves: (statsData.totalSaves as number) || 0,
    totalYellowCards: (statsData.totalYellowCards as number) || 0,
    totalRedCards: (statsData.totalRedCards as number) || 0,
    gamesWon: (statsData.gamesWon as number) || 0,
    gamesLost: (statsData.gamesLost as number) || 0,
    gamesDraw: (statsData.gamesDraw as number) || 0,
    bestPlayerCount: (statsData.bestPlayerCount as number) || 0,
    worstPlayerCount: (statsData.worstPlayerCount as number) || 0,
    currentMvpStreak: (statsData.currentMvpStreak as number) || 0,
    bestMvpStreak: (statsData.bestMvpStreak as number) || 0,
  };
}

/** Categorias de votação permitidas */
const VALID_VOTE_CATEGORIES = [
  "MVP",
  "BEST_GOALKEEPER",
  "WORST",
] as const;
type VoteCategory =
  typeof VALID_VOTE_CATEGORIES[number];

const REQUIRED_VOTE_CATEGORIES = [
  "MVP",
  "WORST",
] as const;

const POSITIVE_VOTE_CATEGORIES = [
  "MVP",
  "BEST_GOALKEEPER",
] as const;

const CONTRADICTORY_BALLOT_MESSAGE =
  "O mesmo jogador não pode ser escolhido como destaque e Bola Murcha.";

/**
 * Retorna se o eleitor completou as categorias obrigatórias.
 *
 * @param {ReadonlySet<string>} categories Categorias já registradas.
 * @return {boolean} Verdadeiro quando o ballot obrigatório está completo.
 */
function isBallotComplete(
  categories: ReadonlySet<string>
): boolean {
  return REQUIRED_VOTE_CATEGORIES.every(
    (category) => categories.has(category)
  );
}

// ==========================================
// INTERFACES
// ==========================================

/**
 * Valida e normaliza IDs de documento usados na votacao MVP.
 *
 * @param {unknown} value Valor bruto recebido.
 * @param {string} emptyMessage Erro para valor ausente ou fora do limite.
 * @return {string} ID validado e sem espacos nas extremidades.
 */
function parseSafeVoteDocId(value: unknown, emptyMessage: string): string {
  if (typeof value !== "string") {
    throw new HttpsError("invalid-argument", emptyMessage);
  }
  const trimmed = value.trim();
  if (trimmed.length === 0 || trimmed.length > 128) {
    throw new HttpsError("invalid-argument", emptyMessage);
  }
  if (
    trimmed.includes("/") ||
    trimmed.includes("\\") ||
    trimmed === "." ||
    trimmed.includes("..")
  ) {
    throw new HttpsError("invalid-argument", ERROR_MSGS.ID_INVALID_CHARS);
  }
  return trimmed;
}

/** Dados de entrada para submissão de voto */
interface SubmitVoteRequest {
  gameId: string;
  votedPlayerId: string;
  category: VoteCategory;
}

/** Voto individual dentro de submissão em lote */
interface SubmitVoteBatchItem {
  votedPlayerId: string;
  category: VoteCategory;
}

/** Dados de entrada para submissão atômica de múltiplos votos */
interface SubmitVotesRequest {
  gameId: string;
  votes: SubmitVoteBatchItem[];
}

/** Dados de entrada para conclusão de votação */
interface ConcludeVotingRequest {
  gameId: string;
}

/** Resultado da contagem de votos */
interface VoteTally {
  playerId: string;
  count: number;
}

type BallotSelections = Partial<Record<VoteCategory, string>>;

/**
 * Detecta se a seleção negativa aponta para algum destaque positivo.
 * MVP e melhor goleiro podem apontar para o mesmo goleiro.
 *
 * @param {BallotSelections} selections Seleções efetivas do ballot.
 * @return {boolean} Verdadeiro quando há combinação contraditória.
 */
function hasContradictoryBallot(
  selections: BallotSelections
): boolean {
  const worstPlayerId = selections.WORST;
  return Boolean(
    worstPlayerId &&
    POSITIVE_VOTE_CATEGORIES.some(
      (category) => selections[category] === worstPlayerId
    )
  );
}

/**
 * Converte itens de voto em seleções por categoria.
 *
 * @param {SubmitVoteBatchItem[]} votes Itens do ballot.
 * @return {BallotSelections} Seleções indexadas por categoria.
 */
function selectionsFromVotes(
  votes: readonly SubmitVoteBatchItem[]
): BallotSelections {
  return votes.reduce<BallotSelections>(
    (selections, vote) => {
      selections[vote.category] = vote.votedPlayerId;
      return selections;
    },
    {}
  );
}

/** Lança erro público consistente para um ballot contraditório. */
function throwContradictoryBallot(): never {
  throw new HttpsError(
    "invalid-argument",
    CONTRADICTORY_BALLOT_MESSAGE
  );
}

// ==========================================
// CLOUD FUNCTION: submitMvpVote
// ==========================================

/**
 * Submete um voto de MVP usando Firestore
 * transaction.
 *
 * Garante atomicidade entre:
 * 1. Verificação de status do jogo
 * 2. Verificação de prazo de votação
 * 3. Detecção de voto duplicado
 * 4. Escrita do voto
 *
 * Em caso de conflito (2 clientes votando ao
 * mesmo tempo), Firestore retenta
 * automaticamente até 5 vezes.
 *
 * @param {string} gameId - ID do jogo
 * @param {string} votedPlayerId - ID do votado
 * @param {VoteCategory} category - Categoria
 * @return {object} Resultado do voto registrado
 */
export const submitMvpVote =
  onCall<SubmitVoteRequest>(
    {
      region: "southamerica-east1",
      memory: "256MiB",
      // SECURITY: App Check - apenas apps
      // verificados podem votar
      enforceAppCheck:
        process.env.FUNCTIONS_EMULATOR !== "true",
      consumeAppCheckToken: true,
    },
    async (request) => {
      if (!request.auth) {
        throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
      }

      requireProfileComplete(request);
      const voterId = request.auth.uid;

      // ======================================
      // 1.5. RATE LIMITING (20 votos/min)
      // ======================================
      const {
        allowed,
        remaining,
        resetAt,
      } = await checkRateLimit(voterId, {
        maxRequests: 20,
        windowMs: 60 * 1000,
        keyPrefix: "mvp_vote",
      });

      if (!allowed) {
        const resetInSeconds = Math.ceil(
          (resetAt.getTime() - Date.now()) / 1000
        );
        throw new HttpsError(
          "resource-exhausted",
           
          ERROR_MSGS.RATE_LIMIT_RETRY(resetInSeconds),
          {
            retryAfter: resetInSeconds,
            limit: 20,
            remaining,
          }
        );
      }

      if (!isRecord(request.data)) {
        throw new HttpsError("invalid-argument", "Payload inválido.");
      }

      const {
        gameId: rawGameId,
        votedPlayerId: rawVotedPlayerId,
        category,
      } = request.data;

      const gameId = parseSafeVoteDocId(
        rawGameId,
        ERROR_MSGS.GAME_ID_REQUIRED
      );
      const votedPlayerId = parseSafeVoteDocId(
        rawVotedPlayerId,
        ERROR_MSGS.FIELD_REQUIRED("votedPlayerId")
      );
      if (
        !category ||
        !VALID_VOTE_CATEGORIES.includes(category)
      ) {
        throw new HttpsError(
          "invalid-argument",
          ERROR_MSGS.ALLOWED_VALUES(
            "Categoria",
            VALID_VOTE_CATEGORIES as readonly string[]
          )
        );
      }

      if (voterId === votedPlayerId) {
        throw new HttpsError(
          "invalid-argument",
          ERROR_MSGS.CANNOT_VOTE_SELF
        );
      }

      const db = getFirestore();

      // ======================================
      // 3. TRANSACTION: Verificar + Escrever
      // ======================================
      try {
        const result = await db.runTransaction(
          async (transaction) => {
            const gameRef = db
              .collection("games")
              .doc(gameId);
            const gameSnap =
              await transaction.get(gameRef);

            if (!gameSnap.exists) {
              throw new HttpsError(
                "not-found",
                ERROR_MSGS.GAME_NOT_FOUND
              );
            }

            const gameData = gameSnap.data();
            if (!gameData) {
              throw new HttpsError(
                "not-found",
                "Dados do jogo indisponíveis"
              );
            }

            if (gameData.status !== "FINISHED") {
              throw new HttpsError(
                "failed-precondition",
                ERROR_MSGS.VOTING_NOT_STARTED
              );
            }

            if (
              gameData.voting_status ===
              "CONCLUDED"
            ) {
              throw new HttpsError(
                "failed-precondition",
                ERROR_MSGS.VOTING_CLOSED
              );
            }

            // 3.4: Validar janela de votação
            // (24h após fim do jogo)
            // FIX #648/B1: deadline = gameEndTime + 24h,
            // não gameStartTime + 24h. Usa duration_minutes
            // (default 90min) para calcular fim do jogo.
            const gameDateTime =
              gameData.dateTime;
            let deadline: Date;
            if (
              gameDateTime &&
              typeof gameDateTime.toDate ===
              "function"
            ) {
              const gameStartDate =
                gameDateTime.toDate();
              const rawDuration = gameData.duration_minutes;
              const durationMin =
                typeof rawDuration === "number" &&
                Number.isFinite(rawDuration) &&
                rawDuration > 0 ?
                  Math.min(rawDuration, 24 * 60) :
                  90;
              const gameEndMs =
                gameStartDate.getTime() +
                durationMin * 60 * 1000;
              deadline = new Date(
                gameEndMs +
                VOTE_WINDOW_HOURS *
                60 * 60 * 1000
              );
            } else {
              throw new HttpsError(
                "internal",
                "Dados do jogo incompletos: " +
                "sem data de realização"
              );
            }
            const now = new Date();
            if (now > deadline) {
              throw new HttpsError(
                "failed-precondition",
                ERROR_MSGS.VOTING_EXPIRED
              );
            }

            const voterConfId =
              `${gameId}_${voterId}`;
            const voterConfRef = db
              .collection("confirmations")
              .doc(voterConfId);
            const votedConfId =
              `${gameId}_${votedPlayerId}`;
            const votedConfRef = db
              .collection("confirmations")
              .doc(votedConfId);
            const ballotVoteRefs =
              VALID_VOTE_CATEGORIES.map(
                (ballotCategory) => db
                  .collection("mvp_votes")
                  .doc(
                    `${gameId}_${voterId}` +
                    `_${ballotCategory}`
                  )
              );

            const [
              voterConfSnap,
              votedConfSnap,
              ...ballotVoteSnaps
            ] = await txGetAll(transaction, [
              voterConfRef,
              votedConfRef,
              ...ballotVoteRefs,
            ]);

            if (!voterConfSnap.exists) {
              throw new HttpsError(
                "permission-denied",
                ERROR_MSGS.CONFIRMED_PLAYERS_ONLY
              );
            }

            const voterConfData =
              voterConfSnap.data();
            // A mensagem diz o motivo real: antifraude ou falta de
            // presença, não só "confirmados" (#4629, item 11).
            const voterIneligibility =
              rawParticipationIneligibility(voterConfData);
            if (voterIneligibility) {
              throw new HttpsError(
                "permission-denied",
                voterIneligibleMessage(voterIneligibility)
              );
            }

            if (
              !votedConfSnap.exists ||
              !isRawParticipationEligible(
                votedConfSnap.data()
              )
            ) {
              throw new HttpsError(
                "invalid-argument",
                ERROR_MSGS.PLAYER_NOT_IN_GAME
              );
            }

            const voteId =
              `${gameId}_${voterId}` +
              `_${category}`;
            const voteRef = db
              .collection("mvp_votes")
              .doc(voteId);
            const categoryIndex =
              VALID_VOTE_CATEGORIES.indexOf(category);
            const existingVote =
              ballotVoteSnaps[categoryIndex];

            if (existingVote.exists) {
              throw new HttpsError(
                "already-exists",
                 
                ERROR_MSGS.ALREADY_VOTED(category)
              );
            }

            const categoriesBefore = new Set<string>();
            const ballotSelections: BallotSelections = {};
            ballotVoteSnaps.forEach((snap, index) => {
              if (snap.exists) {
                const existingCategory =
                  VALID_VOTE_CATEGORIES[index];
                categoriesBefore.add(existingCategory);
                const existingData = snap.data();
                const existingPlayerId =
                  existingData?.voted_player_id ||
                  existingData?.votedPlayerId;
                if (existingPlayerId) {
                  ballotSelections[existingCategory] =
                    existingPlayerId;
                }
              }
            });
            ballotSelections[category] = votedPlayerId;
            if (hasContradictoryBallot(ballotSelections)) {
              throwContradictoryBallot();
            }
            const categoriesAfter =
              new Set(categoriesBefore);
            categoriesAfter.add(category);
            const completedNow =
              !isBallotComplete(categoriesBefore) &&
              isBallotComplete(categoriesAfter);

            // 3.8: Escrever voto
            // (DENTRO da transaction)
            transaction.set(voteRef, {
              id: voteId,
              game_id: gameId,
              voter_id: voterId,
              voted_player_id: votedPlayerId,
              category: category,
              voted_at:
                FieldValue
                  .serverTimestamp(),
              // Campo de rastreabilidade
              attempt_timestamp: Date.now(),
            });

            if (completedNow) {
              transaction.update(gameRef, {
                voting_status: "OPEN",
                voting_submitted_count:
                  FieldValue.increment(1),
                updated_at:
                  FieldValue.serverTimestamp(),
              });
            }

            return {
              voteId,
              category,
              votedPlayerId,
              ballotComplete:
                isBallotComplete(categoriesAfter),
            };
          }
        );

        logger.info(
          "[MVP_VOTE] Voto registrado: " +
          `${voterId} -> ` +
          `${result.votedPlayerId} ` +
          `(${result.category}) ` +
          `no jogo ${gameId}`
        );

        return {
          success: true,
          voteId: result.voteId,
          ballotComplete: result.ballotComplete,
          message: ERROR_MSGS.VOTE_REGISTERED,
        };
      } catch (error: unknown) {
        if (error instanceof HttpsError) {
          throw error;
        }

        const errMsg =
          error instanceof Error ?
            error.message :
            String(error);
        logger.error(
          "[MVP_VOTE] Erro ao registrar " +
          `voto: ${errMsg}`
        );
        throw new HttpsError(
          "internal",
          ERROR_MSGS.INTERNAL_ERROR
        );
      }
    }
  );

// ==========================================
// CLOUD FUNCTION: submitMvpVotes
// ==========================================

/**
 * Submete múltiplas categorias de voto em uma única
 * transaction. Mantém a tela Web atômica ao registrar
 * MVP, melhor goleiro e bola murcha juntos.
 *
 * @param {string} gameId - ID do jogo
 * @param {SubmitVoteBatchItem[]} votes - Votos por categoria
 * @return {object} Resultado dos votos registrados
 */
export const submitMvpVotes =
  onCall<SubmitVotesRequest>(
    {
      region: "southamerica-east1",
      memory: "256MiB",
      enforceAppCheck:
        process.env.FUNCTIONS_EMULATOR !== "true",
      consumeAppCheckToken: true,
    },
    async (request) => {
      if (!request.auth) {
        throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
      }

      requireProfileComplete(request);
      const voterId = request.auth.uid;

      const {
        allowed,
        remaining,
        resetAt,
      } = await checkRateLimit(voterId, {
        maxRequests: 10,
        windowMs: 60 * 1000,
        keyPrefix: "mvp_votes_batch",
      });

      if (!allowed) {
        const resetInSeconds = Math.ceil(
          (resetAt.getTime() - Date.now()) / 1000
        );
        throw new HttpsError(
          "resource-exhausted",
           
          ERROR_MSGS.RATE_LIMIT_RETRY(resetInSeconds),
          {
            retryAfter: resetInSeconds,
            limit: 10,
            remaining,
          }
        );
      }

      if (!isRecord(request.data)) {
        throw new HttpsError("invalid-argument", "Payload inválido.");
      }

      const {
        gameId: rawGameId,
        votes: rawVotes,
      } = request.data;

      const gameId = parseSafeVoteDocId(
        rawGameId,
        ERROR_MSGS.GAME_ID_REQUIRED
      );

      if (
        !Array.isArray(rawVotes) ||
        rawVotes.length < 1 ||
        rawVotes.length > VALID_VOTE_CATEGORIES.length
      ) {
        throw new HttpsError(
          "invalid-argument",
          "Informe entre 1 e 3 votos."
        );
      }

      const seenCategories = new Set<string>();
      const votes: SubmitVoteBatchItem[] = [];
      for (const vote of rawVotes) {
        if (!vote || typeof vote !== "object") {
          throw new HttpsError(
            "invalid-argument",
            ERROR_MSGS.FIELD_REQUIRED("votedPlayerId")
          );
        }

        const votedPlayerId = parseSafeVoteDocId(
          vote.votedPlayerId,
          ERROR_MSGS.FIELD_REQUIRED("votedPlayerId")
        );

        if (
          !vote.category ||
          !VALID_VOTE_CATEGORIES.includes(vote.category)
        ) {
          throw new HttpsError(
            "invalid-argument",
            ERROR_MSGS.ALLOWED_VALUES(
              "Categoria",
              VALID_VOTE_CATEGORIES as readonly string[]
            )
          );
        }

        if (seenCategories.has(vote.category)) {
          throw new HttpsError(
            "invalid-argument",
            "Categoria duplicada na votação."
          );
        }
        seenCategories.add(vote.category);

        if (voterId === votedPlayerId) {
          throw new HttpsError(
            "invalid-argument",
            ERROR_MSGS.CANNOT_VOTE_SELF
          );
        }

        votes.push({
          votedPlayerId,
          category: vote.category,
        });
      }

      if (hasContradictoryBallot(selectionsFromVotes(votes))) {
        throwContradictoryBallot();
      }

      const db = getFirestore();

      try {
        const result = await db.runTransaction(
          async (transaction) => {
            const gameRef = db
              .collection("games")
              .doc(gameId);
            const gameSnap =
              await transaction.get(gameRef);

            if (!gameSnap.exists) {
              throw new HttpsError(
                "not-found",
                ERROR_MSGS.GAME_NOT_FOUND
              );
            }

            const gameData = gameSnap.data();
            if (!gameData) {
              throw new HttpsError(
                "not-found",
                "Dados do jogo indisponíveis"
              );
            }

            if (gameData.status !== "FINISHED") {
              throw new HttpsError(
                "failed-precondition",
                ERROR_MSGS.VOTING_NOT_STARTED
              );
            }

            if (
              gameData.voting_status ===
              "CONCLUDED"
            ) {
              throw new HttpsError(
                "failed-precondition",
                ERROR_MSGS.VOTING_CLOSED
              );
            }

            const gameDateTime =
              gameData.dateTime;
            let deadline: Date;
            if (
              gameDateTime &&
              typeof gameDateTime.toDate ===
              "function"
            ) {
              const gameStartDate =
                gameDateTime.toDate();
              const rawDuration = gameData.duration_minutes;
              const durationMin =
                typeof rawDuration === "number" &&
                Number.isFinite(rawDuration) &&
                rawDuration > 0 ?
                  Math.min(rawDuration, 24 * 60) :
                  90;
              const gameEndMs =
                gameStartDate.getTime() +
                durationMin * 60 * 1000;
              deadline = new Date(
                gameEndMs +
                VOTE_WINDOW_HOURS *
                60 * 60 * 1000
              );
            } else {
              throw new HttpsError(
                "internal",
                "Dados do jogo incompletos: " +
                "sem data de realização"
              );
            }
            const now = new Date();
            if (now > deadline) {
              throw new HttpsError(
                "failed-precondition",
                ERROR_MSGS.VOTING_EXPIRED
              );
            }

            const voterConfId =
              `${gameId}_${voterId}`;
            const voterConfRef = db
              .collection("confirmations")
              .doc(voterConfId);

            const voteContexts = votes.map((vote) => {
              const voteId =
                `${gameId}_${voterId}` +
                `_${vote.category}`;
              return {
                vote,
                voteId,
                votedConfRef: db
                  .collection("confirmations")
                  .doc(`${gameId}_${vote.votedPlayerId}`),
                voteRef: db
                  .collection("mvp_votes")
                  .doc(voteId),
              };
            });
            // Deduplica leituras quando o mesmo goleiro recebe MVP e BEST_GOALKEEPER
            const uniqueVotedPlayerIds = Array.from(
              new Set(votes.map((v) => v.votedPlayerId))
            );
            const uniqueVotedConfRefs = uniqueVotedPlayerIds.map((pid) =>
              db.collection("confirmations").doc(`${gameId}_${pid}`)
            );
            const ballotVoteRefs =
              VALID_VOTE_CATEGORIES.map(
                (ballotCategory) => db
                  .collection("mvp_votes")
                  .doc(
                    `${gameId}_${voterId}` +
                    `_${ballotCategory}`
                  )
              );

            // Firestore exige todas as leituras antes da primeira escrita.
            const allSnaps = await txGetAll(transaction, [
              voterConfRef,
              ...uniqueVotedConfRefs,
              ...ballotVoteRefs,
            ]);
            const voterConfSnap = allSnaps[0];
            const votedConfByPlayerId = new Map<
              string,
              FirebaseFirestore.DocumentSnapshot
            >();
            uniqueVotedPlayerIds.forEach((pid, idx) => {
              votedConfByPlayerId.set(pid, allSnaps[1 + idx]);
            });
            const ballotVoteSnaps = allSnaps.slice(
              1 + uniqueVotedPlayerIds.length
            );

            if (!voterConfSnap.exists) {
              throw new HttpsError(
                "permission-denied",
                ERROR_MSGS.CONFIRMED_PLAYERS_ONLY
              );
            }

            const voterConfData =
              voterConfSnap.data();
            // A mensagem diz o motivo real: antifraude ou falta de
            // presença, não só "confirmados" (#4629, item 11).
            const voterIneligibility =
              rawParticipationIneligibility(voterConfData);
            if (voterIneligibility) {
              throw new HttpsError(
                "permission-denied",
                voterIneligibleMessage(voterIneligibility)
              );
            }

            voteContexts.forEach(({vote}) => {
              const votedConfSnap = votedConfByPlayerId.get(
                vote.votedPlayerId
              );
              if (
                !votedConfSnap ||
                !votedConfSnap.exists ||
                !isRawParticipationEligible(
                  votedConfSnap.data()
                )
              ) {
                throw new HttpsError(
                  "invalid-argument",
                  ERROR_MSGS.PLAYER_NOT_IN_GAME
                );
              }
              const categoryIndex =
                VALID_VOTE_CATEGORIES.indexOf(vote.category);
              if (ballotVoteSnaps[categoryIndex].exists) {
                throw new HttpsError(
                  "already-exists",
                   
                  ERROR_MSGS.ALREADY_VOTED(vote.category)
                );
              }
            });

            const categoriesBefore = new Set<string>();
            const ballotSelections: BallotSelections = {};
            ballotVoteSnaps.forEach((snap, index) => {
              if (snap.exists) {
                const existingCategory =
                  VALID_VOTE_CATEGORIES[index];
                categoriesBefore.add(existingCategory);
                const existingData = snap.data();
                const existingPlayerId =
                  existingData?.voted_player_id ||
                  existingData?.votedPlayerId;
                if (existingPlayerId) {
                  ballotSelections[existingCategory] =
                    existingPlayerId;
                }
              }
            });
            votes.forEach((vote) => {
              ballotSelections[vote.category] =
                vote.votedPlayerId;
            });
            if (hasContradictoryBallot(ballotSelections)) {
              throwContradictoryBallot();
            }
            const categoriesAfter =
              new Set(categoriesBefore);
            votes.forEach((vote) =>
              categoriesAfter.add(vote.category)
            );
            const completedNow =
              !isBallotComplete(categoriesBefore) &&
              isBallotComplete(categoriesAfter);

            voteContexts.forEach(({vote, voteId, voteRef}) => {
              transaction.set(voteRef, {
                id: voteId,
                game_id: gameId,
                voter_id: voterId,
                voted_player_id: vote.votedPlayerId,
                category: vote.category,
                voted_at:
                  FieldValue.serverTimestamp(),
                attempt_timestamp: Date.now(),
              });
            });
            if (completedNow) {
              transaction.update(gameRef, {
                voting_status: "OPEN",
                voting_submitted_count:
                  FieldValue.increment(1),
                updated_at:
                  FieldValue.serverTimestamp(),
              });
            }

            return {
              voteIds: voteContexts.map(({voteId}) => voteId),
              categories: votes.map(
                (vote) => vote.category
              ),
              ballotComplete:
                isBallotComplete(categoriesAfter),
            };
          }
        );

        logger.info(
          "[MVP_VOTE] Votos registrados em lote: " +
          `${voterId} (${result.categories.join(", ")}) ` +
          `no jogo ${gameId}`
        );

        return {
          success: true,
          voteIds: result.voteIds,
          ballotComplete: result.ballotComplete,
          message: ERROR_MSGS.VOTE_REGISTERED,
        };
      } catch (error: unknown) {
        if (error instanceof HttpsError) {
          throw error;
        }

        const errMsg =
          error instanceof Error ?
            error.message :
            String(error);
        logger.error(
          "[MVP_VOTE] Erro ao registrar " +
          `votos em lote: ${errMsg}`
        );
        throw new HttpsError(
          "internal",
          ERROR_MSGS.INTERNAL_ERROR
        );
      }
    }
  );

// ==========================================
// CLOUD FUNCTION: concludeMvpVoting
// ==========================================

/**
 * Conclui a votação de MVP de um jogo usando
 * Firestore transaction.
 *
 * Garante atomicidade entre:
 * 1. Leitura de todos os votos
 *    (snapshot consistente)
 * 2. Contagem de votos por categoria
 * 3. Resolução de empates (determinístico)
 * 4. Atualização de confirmações
 *    (is_mvp, is_best_gk, is_worst_player)
 * 5. Atualização do jogo
 *    (mvp_id, voting_status)
 *
 * @param {string} gameId - ID do jogo
 * @return {object} Resultado da votação
 */
export const concludeMvpVoting =
  onCall<ConcludeVotingRequest>(
    {
      region: "southamerica-east1",
      memory: "512MiB",
      // SECURITY: App Check - apenas apps
      // verificados podem concluir votacao
      enforceAppCheck:
        process.env.FUNCTIONS_EMULATOR !== "true",
      consumeAppCheckToken: true,
    },
    async (request) => {
      if (!request.auth) {
        throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
      }

      requireProfileComplete(request);
      const userId = request.auth.uid;

      // ======================================
      // 1.5. RATE LIMITING (5 conclusões/min)
      // ======================================
      const {
        allowed: rlAllowed,
        resetAt: rlResetAt,
      } = await checkRateLimit(userId, {
        maxRequests: 5,
        windowMs: 60 * 1000,
        keyPrefix: "mvp_conclude",
      });

      if (!rlAllowed) {
        const resetInSec = Math.ceil(
          (rlResetAt.getTime() - Date.now()) /
          1000
        );
        throw new HttpsError(
          "resource-exhausted",
           
          ERROR_MSGS.RATE_LIMIT_RETRY(resetInSec),
          {retryAfter: resetInSec, limit: 5}
        );
      }

      if (!isRecord(request.data)) {
        throw new HttpsError("invalid-argument", "Payload inválido.");
      }

      const {gameId: rawGameId} = request.data;
      const gameId = parseSafeVoteDocId(
        rawGameId,
        ERROR_MSGS.GAME_ID_REQUIRED
      );

      const db = getFirestore();

      try {
        // ====================================
        // 2. TRANSACTION: Verificar + Escrever
        // ====================================
        const result =
          await db.runTransaction(
            async (transaction) => {
              // 2.1: Buscar votos e documento do jogo em paralelo (1 round-trip)
              const gameRef = db
                .collection("games")
                .doc(gameId);
              const [votesSnap, gameSnap] = await Promise.all([
                transaction.get(
                  db.collection("mvp_votes")
                    .where("game_id", "==", gameId)
                ),
                transaction.get(gameRef),
              ]);
              const votes = votesSnap.docs.map(
                (doc) => doc.data()
              );

              if (!gameSnap.exists) {
                throw new HttpsError(
                  "not-found",
                  ERROR_MSGS.GAME_NOT_FOUND
                );
              }

              const gameData =
                gameSnap.data();
              if (!gameData) {
                throw new HttpsError(
                  "not-found",
                  "Dados do jogo " +
                  "indisponíveis"
                );
              }

              const coOrganizers =
                (gameData.co_organizers as string[]) ?? [];
              const isAdmin =
                request.auth?.token?.role ===
                "ADMIN";
              if (
                gameData.owner_id !== userId &&
                !coOrganizers.includes(userId) &&
                !isAdmin
              ) {
                throw new HttpsError(
                  "permission-denied",
                  "Apenas o dono do jogo, " +
                  "co-organizadores ou admin " +
                  "podem encerrar a votação"
                );
              }

              if (
                gameData.status !== "FINISHED"
              ) {
                throw new HttpsError(
                  "failed-precondition",
                  ERROR_MSGS.GAME_NOT_FINALIZED
                );
              }

              // 2.5: Idempotência - se já
              // concluída, retornar anterior
              if (
                gameData.voting_status ===
                "CONCLUDED"
              ) {
                logger.info(
                  "[MVP_CONCLUDE] Votação " +
                  `do jogo ${gameId} já ` +
                  "foi concluída"
                );
                return {
                  alreadyConcluded: true,
                  mvpId:
                    gameData.mvp_id || null,
                  bestGkId:
                    gameData.best_gk_id ||
                    null,
                  worstPlayerId:
                    gameData
                      .worst_player_id ||
                    null,
                  // #3940: repassa o status da recompensa para o caller
                  // decidir se aplica o XP de votação agora ou adia.
                  xpRewardStatus:
                    (gameData.xp_reward_status as string) ||
                    null,
                  votingXpHeld:
                    (typeof gameData.xp_reward_status === "string" &&
                      HELD_VOTING_REWARD_STATUSES.has(
                        gameData.xp_reward_status
                      )) ||
                    (typeof gameData.xp_reward_status === "string" &&
                      typeof gameData.eligible_voters_count === "number" &&
                      gameData.eligible_voters_count < MIN_PLAYERS_FOR_XP),
                };
              }

              // 2.6: Buscar confirmações elegíveis antes da apuração.
              const confirmationsRef = db
                .collection("confirmations")
                .where("game_id", "==", gameId)
                .where("status", "==", "CONFIRMED");
              const confirmationsSnap =
                await transaction.get(
                  confirmationsRef
                );
              const eligibleUserIds = new Set<string>();
              for (const confDoc of confirmationsSnap.docs) {
                const confData = confDoc.data();
                if (!isRawParticipationEligible(confData)) {
                  continue;
                }
                const confUserId =
                  confData.user_id ||
                  confData.userId;
                if (confUserId) {
                  eligibleUserIds.add(confUserId);
                }
              }

              const validVotes = votes.filter((vote) => {
                const voterId =
                  vote.voter_id || vote.voterId;
                const votedId =
                  vote.voted_player_id ||
                  vote.votedPlayerId;
                return eligibleUserIds.has(voterId) &&
                  eligibleUserIds.has(votedId);
              });

              if (validVotes.length !== votes.length) {
                logger.warn(
                  "[MVP_CONCLUDE] Ignoring " +
                  `${votes.length - validVotes.length} ` +
                  "vote(s) from ineligible players " +
                  `in game ${gameId}`
                );
              }

              // 2.8: Contar votos em passada única
              const {
                mvp: mvpCounts,
                bestGk: bestGkCounts,
                worst: worstCounts,
              } = tallyAllCategories(validVotes);

              // 2.9: Resolver vencedores
              // (determinístico em empate)
              const mvpId =
                resolveWinner(mvpCounts);
              const bestGkId =
                resolveWinner(bestGkCounts);
              const worstPlayerId =
                resolveWinnerWithoutTie(worstCounts);
              // tallies já está ordenado DESC — vencedor tem tallies[0].count
              const mvpWinnerVotes = mvpId ?
                (mvpCounts[0]?.count ?? 0) :
                0;
              const bestGkWinnerVotes = bestGkId ?
                (bestGkCounts[0]?.count ?? 0) :
                0;
              const worstWinnerVotes = worstPlayerId ?
                (worstCounts[0]?.count ?? 0) :
                0;
              const mvpTotalVotes = countTalliedVotes(mvpCounts);
              const bestGkTotalVotes = countTalliedVotes(bestGkCounts);
              const worstTotalVotes = countTalliedVotes(worstCounts);
              const rawTeam1Score = Number(gameData.team1_score ?? 0);
              const rawTeam2Score = Number(gameData.team2_score ?? 0);
              const team1Score =
                Number.isFinite(rawTeam1Score) ? rawTeam1Score : 0;
              const team2Score =
                Number.isFinite(rawTeam2Score) ? rawTeam2Score : 0;

              const xpRewardStatus =
                (gameData.xp_reward_status as string) || null;
              const hasInsufficientPlayersForXp =
                xpRewardStatus !== null &&
                eligibleUserIds.size < MIN_PLAYERS_FOR_XP;
              const votingXpHeld =
                (xpRewardStatus !== null &&
                  HELD_VOTING_REWARD_STATUSES.has(xpRewardStatus)) ||
                hasInsufficientPlayersForXp;

              // #3588/#3596: o resultado da votação só existe aqui, não no
              // trigger que move o jogo para FINISHED. Leia o streak do MVP
              // antes de qualquer write para atualizar todas as estatísticas
              // de forma atômica com a guarda voting_status=CONCLUDED.
              // Quando o jogo está retido/pendente/inelegível (votingXpHeld),
              // NÃO incrementamos estatísticas nem concedemos mvp_streak_3.
              let newMvpStreak = 0;
              let bestMvpStreak = 0;
              if (mvpId && !votingXpHeld) {
                const mvpStatsSnap = await transaction.get(
                  db.collection("statistics").doc(mvpId)
                );
                const mvpStats = mvpStatsSnap.data() || {};
                const prevStreak =
                  typeof mvpStats.currentMvpStreak === "number" &&
                  Number.isFinite(mvpStats.currentMvpStreak) ?
                    mvpStats.currentMvpStreak :
                    0;
                const prevBest =
                  typeof mvpStats.bestMvpStreak === "number" &&
                  Number.isFinite(mvpStats.bestMvpStreak) ?
                    mvpStats.bestMvpStreak :
                    0;
                newMvpStreak = prevStreak + 1;
                bestMvpStreak = Math.max(prevBest, newMvpStreak);
              }

              // 2.10: Atualizar confirmações
              for (
                const confDoc of
                confirmationsSnap.docs
              ) {
                const confData =
                  confDoc.data();
                const confUserId =
                  confData.user_id ||
                  confData.userId;
                if (!confUserId) continue;

                const confRef = confDoc.ref;

                transaction.update(
                  confRef,
                  {
                    is_mvp:
                      mvpId === confUserId,
                    is_best_gk:
                      bestGkId ===
                      confUserId,
                    is_worst_player:
                      worstPlayerId ===
                      confUserId,
                    voting_concluded_at:
                      FieldValue
                        .serverTimestamp(),
                  }
                );
              }

              // #3587/#3588/#3596: única fonte de verdade dos contadores
              // derivados da votação. Participantes que não venceram o MVP
              // são zerados somente agora, nunca na transição para FINISHED.
              if (!votingXpHeld) {
                const statsUpdatedAt = FieldValue.serverTimestamp();
                for (const eligibleUserId of eligibleUserIds) {
                  const isMvpWinner = eligibleUserId === mvpId;
                  const statsUpdate: Record<string, unknown> = {
                    currentMvpStreak: isMvpWinner ? newMvpStreak : 0,
                    updated_at: statsUpdatedAt,
                  };
                  if (isMvpWinner) {
                    statsUpdate.bestPlayerCount = FieldValue.increment(1);
                    statsUpdate.bestMvpStreak = bestMvpStreak;
                  }
                  if (eligibleUserId === worstPlayerId) {
                    statsUpdate.worstPlayerCount = FieldValue.increment(1);
                  }
                  transaction.set(
                    db.collection("statistics").doc(eligibleUserId),
                    statsUpdate,
                    {merge: true}
                  );
                }
                if (mvpId && newMvpStreak >= 3) {
                  transaction.set(
                    db.collection("user_badges")
                      .doc(`${mvpId}_mvp_streak_3`),
                    {
                      user_id: mvpId,
                      badge_id: "mvp_streak_3",
                      last_earned_at: statsUpdatedAt,
                      count: FieldValue.increment(1),
                    },
                    {merge: true}
                  );
                }
              }

              // 2.11: Atualizar jogo com resultados da votação
              const uniqueVoterIds = new Set<string>();
              for (const vote of validVotes) {
                const voterId = vote.voter_id || vote.voterId;
                if (typeof voterId === "string" && voterId) {
                  uniqueVoterIds.add(voterId);
                }
              }

              const gameUpdates:
                Record<string, unknown> = {
                  voting_status: "CONCLUDED",
                  voting_concluded: true,
                  voting_concluded_at:
                    FieldValue
                      .serverTimestamp(),
                  voting_concluded_by:
                    userId,
                  total_votes: validVotes.length,
                  eligible_voters_count: eligibleUserIds.size,
                  unique_voters_count: uniqueVoterIds.size,
                  ignored_votes:
                    votes.length - validVotes.length,
                  mvp_votes: mvpWinnerVotes,
                  mvp_total_votes: mvpTotalVotes,
                  best_gk_votes: bestGkWinnerVotes,
                  best_gk_total_votes: bestGkTotalVotes,
                  worst_player_votes:
                    worstWinnerVotes,
                  worst_player_total_votes: worstTotalVotes,
                  worst_player_id:
                    worstPlayerId,
                  winner_team:
                    team1Score > team2Score ?
                      "A" :
                      team2Score > team1Score ?
                        "B" :
                        "DRAW",
                  voting_xp_pending: votingXpHeld,
                };

              if (mvpId) {
                gameUpdates.mvp_id = mvpId;
              }
              if (bestGkId) {
                gameUpdates.best_gk_id =
                  bestGkId;
              }
              transaction.update(
                gameRef,
                gameUpdates
              );

              return {
                alreadyConcluded: false,
                mvpId,
                bestGkId,
                worstPlayerId,
                totalVotes: validVotes.length,
                mvpVotes: mvpTotalVotes,
                bestGkVotes: bestGkTotalVotes,
                worstVotes: worstTotalVotes,
                xpRewardStatus,
                votingXpHeld,
              };
            }
          );

        logger.info(
          "[MVP_CONCLUDE] Votação " +
          "concluída para jogo " +
          `${gameId}: ` +
          `MVP=${result.mvpId}, ` +
          `BestGK=${result.bestGkId}, ` +
          `Worst=${result.worstPlayerId}`
        );

        // FIX #579: aplicar XP delta MVP +50 / Bola Murcha -10.
        // Antes: onGameStatusUpdate fira em FINISHED (24h antes do
        // voting concluir), `mvp_id` e `is_worst_player` ainda não
        // foram escritos → bonus/penalty NUNCA aplicados.
        // Agora: aplicado aqui no callable após o voting concluir,
        // idempotente via xp_logs com doc id determinístico.
        // Best-effort: erros aqui não falham o concludeMvpVoting.
        //
        // FIX #618: guard !alreadyConcluded removido intencionalmente.
        // applyVotingXpDelta é idempotente via doc id determinístico
        // (mvp_${gameId}_${userId} / bola_murcha_${gameId}_${userId}
        // em xp_logs). Segunda chamada vê logDoc.exists e retorna no-op.
        // Antes: guard bloqueava retry após qualquer erro transient
        // (timeout, network blip) → MVP perdia +50 XP permanentemente
        // sem recovery automático.
        // Separado em dois try/catch independentes para que falha no MVP
        // não impeça aplicação do XP do Bola Murcha e vice-versa.
        //
        // FIX #3940: anti-fraud hold. Se xp_reward_status é HELD_FOR_REVIEW
        // ou REJECTED_BY_ADMIN, NÃO pagamos o XP de votação aqui. No fluxo
        // HELD a votação é apurada antes do pipeline principal, então pagar
        // agora duplicaria o crédito quando o admin aprovasse (e nunca seria
        // retido se rejeitasse). Adiamos: o onGameStatusUpdate paga tudo de
        // uma vez no release (APPROVE). voting_xp_pending já foi marcado na
        // transaction acima para auditoria.
        const votingXpHeld =
          result.votingXpHeld === true ||
          (result.xpRewardStatus !== null &&
            HELD_VOTING_REWARD_STATUSES.has(result.xpRewardStatus));

        if (votingXpHeld) {
          logger.info(
            "[VOTING_XP] Game " +
            `${gameId} xp_reward_status=` +
            `${result.xpRewardStatus} — deferring ` +
            "MVP/Bola Murcha XP to the main " +
            "pipeline on release (issue #3940)"
          );
        }

        let mvpXpApplied = false;
        let worstXpApplied = false;
        if (result.mvpId && !votingXpHeld) {
          try {
            await applyVotingXpDelta(
              db,
              gameId,
              result.mvpId as string,
              "MVP",
              XP_ACTIONS.MVP,
              {
                totalVotes: result.totalVotes,
                categoryVotes: result.mvpVotes,
              }
            );
            mvpXpApplied = true;
          } catch (xpError) {
            logger.error(
              "[VOTING_XP] MVP application failed " +
              "(will be retried on next call):",
              xpError
            );
          }
        }
        if (result.worstPlayerId && !votingXpHeld) {
          try {
            await applyVotingXpDelta(
              db,
              gameId,
              result.worstPlayerId as string,
              "BOLA_MURCHA",
              XP_ACTIONS.WORST_PLAYER,
              {
                totalVotes: result.totalVotes,
                categoryVotes: result.worstVotes,
              }
            );
            worstXpApplied = true;
          } catch (xpError) {
            logger.error(
              "[VOTING_XP] Bola Murcha application failed " +
              "(will be retried on next call):",
              xpError
            );
          }
        }

        // Quando o XP está deliberadamente adiado (hold/reject), consideramos
        // allOk=true: nenhum erro ocorreu, o pagamento foi só postergado.
        const xpAllOk = votingXpHeld ||
          ((!result.mvpId || mvpXpApplied) &&
           (!result.worstPlayerId || worstXpApplied));

        return {
          success: true,
          alreadyConcluded:
            result.alreadyConcluded,
          results: {
            mvpId: result.mvpId,
            bestGkId: result.bestGkId,
            worstPlayerId:
              result.worstPlayerId,
          },
          xpApplied: {
            mvp: mvpXpApplied,
            worst: worstXpApplied,
            allOk: xpAllOk,
            // #3940: sinaliza ao cliente que o XP de votação foi adiado
            // (não falhou) porque o jogo está sob revisão anti-fraude.
            deferred: votingXpHeld,
          },
          message:
            result.alreadyConcluded ?
              ERROR_MSGS.VOTE_ALREADY_CONCLUDED :
              "Votação encerrada " +
              "com sucesso",
        };
      } catch (error: unknown) {
        if (error instanceof HttpsError) {
          throw error;
        }

        const errMsg =
          error instanceof Error ?
            error.message :
            String(error);
        logger.error(
          "[MVP_CONCLUDE] Erro ao " +
          "concluir votação: " +
          errMsg
        );
        throw new HttpsError(
          "internal",
          ERROR_MSGS.INTERNAL_ERROR
        );
      }
    }
  );

// ==========================================
// FUNÇÕES AUXILIARES
// ==========================================

/**
 * Conta votos por categoria, retornando
 * array ordenado por contagem.
 *
 * @param {admin.firestore.DocumentData[]} votes
 *   Array de votos
 * @param {string} category - Categoria
 * @return {VoteTally[]} Array de playerId
 *   e count ordenado por count DESC
 */
function toSortedTallies(countMap: Map<string, number>): VoteTally[] {
  const tallies: VoteTally[] = [];
  for (const [playerId, count] of countMap) {
    tallies.push({playerId, count});
  }
  tallies.sort((a, b) => b.count - a.count);
  return tallies;
}

/**
 * Contabiliza votos das 3 categorias em uma única passada.
 * @param {admin.firestore.DocumentData[]} votes Votos elegíveis.
 * @return {object} Contagens ordenadas por categoria.
 */
function tallyAllCategories(
  votes: admin.firestore.DocumentData[]
): {mvp: VoteTally[]; bestGk: VoteTally[]; worst: VoteTally[]} {
  const mvpMap = new Map<string, number>();
  const bestGkMap = new Map<string, number>();
  const worstMap = new Map<string, number>();

  for (const vote of votes) {
    const playerId = vote.voted_player_id;
    if (!playerId) continue;
    const target =
      vote.category === "MVP" ?
        mvpMap :
        vote.category === "BEST_GOALKEEPER" ?
          bestGkMap :
          vote.category === "WORST" ?
            worstMap :
            null;
    if (target) {
      target.set(playerId, (target.get(playerId) || 0) + 1);
    }
  }

  return {
    mvp: toSortedTallies(mvpMap),
    bestGk: toSortedTallies(bestGkMap),
    worst: toSortedTallies(worstMap),
  };
}

/**
 * Soma votos contabilizados em uma categoria.
 *
 * @param {VoteTally[]} tallies - Contagem por jogador.
 * @return {number} Total de votos da categoria.
 */
function countTalliedVotes(tallies: VoteTally[]): number {
  return tallies.reduce((total, tally) => total + tally.count, 0);
}

/**
 * Resolve o vencedor a partir da contagem
 * de votos.
 *
 * Em caso de empate, usa ordenação
 * alfabética do playerId para garantir
 * resultado determinístico (mesmo resultado
 * independente da ordem de execução).
 *
 * @param {VoteTally[]} tallies - Array de
 *   playerId e count ordenado por count DESC
 * @return {string|null} playerId do
 *   vencedor, ou null se sem votos
 */
function resolveWinner(
  tallies: VoteTally[]
): string | null {
  if (tallies.length === 0) return null;

  const maxCount = tallies[0].count;

  // Filtrar todos os empatados no topo
  const tied = tallies.filter(
    (t) => t.count === maxCount
  );

  if (tied.length === 1) {
    return tied[0].playerId;
  }

  // Desempate determinístico: ordenação
  // alfabética do playerId. Garante que o
  // resultado é sempre o mesmo.
  tied.sort(
    (a, b) =>
      a.playerId.localeCompare(b.playerId)
  );

  logger.info(
    "[MVP_TIEBREAK] Empate com " +
    `${maxCount} votos entre ` +
    `${tied.length} jogadores. ` +
    `Vencedor: ${tied[0].playerId} ` +
    "(desempate alfabético)"
  );

  return tied[0].playerId;
}

/**
 * Resolve uma categoria que exige vencedor único. Empates exatos retornam
 * `null`, evitando transformar um critério técnico em penalidade de XP.
 *
 * @param {VoteTally[]} tallies Contagem por jogador.
 * @return {string|null} Jogador com vantagem real ou null em vazio/empate.
 */
function resolveWinnerWithoutTie(
  tallies: VoteTally[]
): string | null {
  if (tallies.length === 0) return null;

  const maxCount = tallies[0].count;
  const leaders = tallies.filter(
    (item) => item.count === maxCount
  );
  if (leaders.length !== 1) {
    logger.info(
      "[MVP_TIEBREAK] Empate em WORST: " +
      "nenhuma penalidade aplicada"
    );
    return null;
  }

  return leaders[0].playerId;
}

/**
 * FIX #579: aplica XP delta de MVP (+30) ou Bola Murcha (-10) ao
 * usuário, em transaction idempotente.
 *
 * Idempotência via doc id determinístico em `xp_logs`:
 * - `mvp_${gameId}_${userId}` (MVP)
 * - `bola_murcha_${gameId}_${userId}` (Bola Murcha)
 *
 * Se o log já existe (chamada repetida ou retry), no-op.
 *
 * FIX #3882: exportada para testes diretos (recebe `db` injetável) e
 * corrige season_final_standings quando a temporada já foi congelada.
 *
 * @param {admin.firestore.Firestore} db - instância do Firestore
 * @param {string} gameId - ID do jogo
 * @param {string} userId - ID do usuário (MVP ou worst player)
 * @param {"MVP" | "BOLA_MURCHA"} reason - tipo de delta
 * @param {number} xpDelta - +30 (MVP) ou -10 (Bola Murcha)
 * @param {object} audit - Metadados auditáveis da votação que gerou o XP
 * @return {Promise<void>}
 */
export async function applyVotingXpDelta(
  db: admin.firestore.Firestore,
  gameId: string,
  userId: string,
  reason: "MVP" | "BOLA_MURCHA",
  xpDelta: number,
  audit: Record<string, number | undefined> = {}
): Promise<void> {
  const logId =
    reason === "MVP" ?
      `mvp_${gameId}_${userId}` :
      `bola_murcha_${gameId}_${userId}`;
  const logRef = db
    .collection("xp_logs")
    .doc(logId);
  const mainXpLogRef = db
    .collection("xp_logs")
    .doc(`game_${gameId}_user_${userId}`);
  const userRef = db
    .collection("users")
    .doc(userId);

  try {
    await db.runTransaction(async (txn) => {
      // Leitura paralela dos marcadores de idempotência/dedup antes de ler o resto
      const [logDoc, mainXpLog] = await txGetAll(txn, [logRef, mainXpLogRef]);
      if (logDoc.exists) {
        logger.info(
          `[VOTING_XP] Skipping ${reason} XP ` +
          `for ${userId} in ${gameId} ` +
          "- log already exists (idempotent)"
        );
        return;
      }

      const mainXpLogData = mainXpLog.data();

      if (reason === "MVP") {
        if (mainXpLog.exists && (mainXpLogData?.xp_mvp as number) > 0) {
          logger.info(
            `[VOTING_XP] Skipping MVP XP for ${userId} in ${gameId} ` +
            "- main trigger already paid MVP XP (dedup)"
          );
          return;
        }
      }

      // #2992: guard simetrico ao de MVP.
      if (reason === "BOLA_MURCHA") {
        const mainXpPenalty =
          mainXpLogData?.xp_penalty as number | undefined;
        const mainWasWorstPlayer =
          mainXpLogData?.was_worst_player === true;
        if (
          mainXpLog.exists &&
          ((typeof mainXpPenalty === "number" &&
            mainXpPenalty < 0) ||
            mainWasWorstPlayer)
        ) {
          logger.info(
            `[VOTING_XP] Skipping BOLA_MURCHA XP for ${userId} in ` +
            `${gameId} - main trigger already applied penalty (dedup)`
          );
          return;
        }
      }

      let weekKey: string | null = null;
      let monthKey: string | null = null;
      let gameSeasonId: string | null = null;

      const gameSnap = await txn.get(
        db.collection("games").doc(gameId)
      );
      const rawGame =
        typeof gameSnap.data === "function" ?
          gameSnap.data() :
          {};
      const gameDoc: Game | undefined =
        isGameShape(rawGame) ? rawGame : undefined;
      const gameDate = getGameDate(gameDoc);
      monthKey = brtDateKey(gameDate).substring(0, 7);
      weekKey = getWeekKey(gameDate);
      const explicitSeasonId =
        typeof rawGame?.season_id === "string" ? rawGame.season_id.trim() : "";
      if (explicitSeasonId) {
        gameSeasonId = explicitSeasonId;
      } else {
        const activeSeasonSnap = await txn.get(
          db.collection("seasons")
            .where("is_active", "==", true)
            .limit(1)
        );
        gameSeasonId = activeSeasonSnap.empty === false &&
          Array.isArray(activeSeasonSnap.docs) &&
          activeSeasonSnap.docs[0]?.id ?
          activeSeasonSnap.docs[0].id : null;
      }

      // FIX #3882: voto concluído APÓS o congelamento da temporada
      let frozenStandingRef:
        admin.firestore.DocumentReference | null = null;
      if (reason === "MVP" && gameSeasonId) {
        const safeUserId = userId.replace(/\//g, "_");
        const candidateRef = db
          .collection("season_final_standings")
          .doc(`${gameSeasonId}_${safeUserId}`);
        const frozenSnap = await txn.get(candidateRef);
        if (frozenSnap.exists) {
          frozenStandingRef = candidateRef;
        }
      }

      if (xpDelta > 0 && reason !== "MVP") {
        const existingXpLogsSnap = await txn.get(
          db.collection("xp_logs")
            .where("user_id", "==", userId)
            .where("game_id", "==", gameId)
        );
        let totalExistingXp = 0;
        existingXpLogsSnap.forEach((doc) => {
          const earned = doc.data().xp_earned;
          if (typeof earned === "number" && Number.isFinite(earned)) {
            totalExistingXp += earned;
          }
        });
        if (
          totalExistingXp + xpDelta >
          MAX_XP_PER_GAME
        ) {
          const cappedDelta = Math.max(
            0,
            MAX_XP_PER_GAME - totalExistingXp
          );
          logger.warn(
            `[VOTING_XP] Capping ${reason} XP ` +
            `for ${userId} in ${gameId}: ` +
            `${totalExistingXp} + ${xpDelta} ` +
            "exceeds MAX_XP_PER_GAME " +
            `(${MAX_XP_PER_GAME}). ` +
            `Capped to ${cappedDelta}.`
          );
          if (cappedDelta <= 0) {
            return;
          }
          xpDelta = cappedDelta;
        }
      }

      const statsRef = db.collection("statistics").doc(userId);
      const [userDoc, statsDoc] = await txGetAll(
        txn,
        reason === "MVP" ? [userRef, statsRef] : [userRef]
      );
      if (!userDoc.exists) {
        logger.warn(
          `[VOTING_XP] User ${userId} not found, ` +
          `skipping ${reason} XP for ${gameId}`
        );
        return;
      }

      const rawXp = userDoc.data()?.experience_points;
      const currentXp =
        typeof rawXp === "number" && Number.isFinite(rawXp) ?
          rawXp :
          0;
      const rawLevel = userDoc.data()?.level;
      const currentLevel =
        typeof rawLevel === "number" && Number.isFinite(rawLevel) ?
          rawLevel :
          0;
      const safeXpDelta = Number.isFinite(xpDelta) ? xpDelta : 0;
      const clampedXpDelta =
        (currentXp + safeXpDelta < MIN_XP_PER_GAME) ?
          MIN_XP_PER_GAME - currentXp :
          safeXpDelta;
      const isMvp = reason === "MVP";
      const now = FieldValue.serverTimestamp();
      let milestoneXp = 0;
      let newMilestones: string[] = [];

      if (reason === "MVP") {
        const statsData = statsDoc?.data() || {};
        // #3588/#3596: concludeMvpVoting já persistiu contagem e streak na
        // transação canônica. Aqui os valores são somente entrada de milestone.
        const achievedMilestones = Array.isArray(
          userDoc.data()?.milestones_achieved
        ) ?
          userDoc.data()?.milestones_achieved as string[] :
          [];
        const milestoneResult = checkMilestones(
          buildCanonicalVotingMilestoneStatistics(statsData),
          achievedMilestones
        );
        newMilestones = milestoneResult.newMilestones;
        milestoneXp = milestoneResult.xp;
      }
      const totalGrantedXp =
        clampedXpDelta + milestoneXp;
      const newXp = Math.max(
        MIN_XP_PER_GAME,
        currentXp + totalGrantedXp
      );

      const newLevel = getLevelForXp(newXp);
      const sourceTotalVotes =
        typeof audit.totalVotes === "number" ? audit.totalVotes : null;
      const sourceCategoryVotes =
        typeof audit.categoryVotes === "number" ? audit.categoryVotes : null;
      const gameGroupId =
        typeof rawGame?.group_id === "string" && rawGame.group_id.trim() ?
          rawGame.group_id.trim() :
          null;

      // FIX #1990 + #3457: aplicar o delta na temporada do jogo.
      if (gameSeasonId) {
        const seasonPartId = `${gameSeasonId}_${userId}`;
        const gender = normalizeGameGender(
          (rawGame?.gender as string | undefined) ?? "MIXED"
        );
        const inc = FieldValue.increment;
        const genderUpdate: Record<string, unknown> = {
          total_xp: inc(totalGrantedXp),
        };
        const seasonPartUpdate: Record<string, unknown> = {
          user_id: userId,
          season_id: gameSeasonId,
          total_xp: inc(totalGrantedXp),
          points: inc(0),
          updated_at: now,
        };
        if (gameGroupId) {
          seasonPartUpdate.group_id = gameGroupId;
          seasonPartUpdate.group_ids = FieldValue.arrayUnion(gameGroupId);
        }
        if (isMvp) {
          seasonPartUpdate.mvp_count = inc(1);
          genderUpdate.mvp_count = inc(1);
        }
        seasonPartUpdate.by_gender = {[gender]: genderUpdate};
        txn.set(
          db.collection("season_participation").doc(seasonPartId),
          seasonPartUpdate,
          {merge: true}
        );

        // FIX #3882: temporada já congelada — corrige o mvp_count do
        // standing final na mesma transaction
        if (isMvp && frozenStandingRef) {
          txn.set(
            frozenStandingRef,
            {mvp_count: inc(1)},
            {merge: true}
          );
          logger.warn(
            `[VOTING_XP] Season ${gameSeasonId} already frozen when MVP ` +
            `vote for ${userId} in ${gameId} concluded — patched ` +
            "season_final_standings.mvp_count (+1) to keep frozen " +
            "standings consistent (issue #3882)"
          );
        }
      }

      if (weekKey && monthKey) {
        const weekDeltaId = `week_${weekKey}_${userId}`;
        const monthDeltaId = `month_${monthKey}_${userId}`;
        const baseRankingFields: Record<string, unknown> = {
          user_id: userId,
          xp_added: FieldValue.increment(totalGrantedXp),
          updated_at: now,
        };
        if (isMvp) {
          baseRankingFields.mvp_added =
            FieldValue.increment(1);
        }
        txn.set(
          db.collection("ranking_deltas").doc(weekDeltaId),
          {
            ...baseRankingFields,
            period: "week",
            period_key: weekKey,
          },
          {merge: true}
        );
        txn.set(
          db.collection("ranking_deltas").doc(monthDeltaId),
          {
            ...baseRankingFields,
            period: "month",
            period_key: monthKey,
          },
          {merge: true}
        );
      }

      txn.set(logRef, {
        user_id: userId,
        game_id: gameId,
        xp_earned: totalGrantedXp,
        xp_before: currentXp,
        xp_after: newXp,
        level_before: currentLevel,
        level_after: newLevel,
        xp_mvp: isMvp ? clampedXpDelta : 0,
        xp_milestones: milestoneXp,
        xp_penalty: isMvp ? 0 : clampedXpDelta,
        milestones_unlocked: newMilestones,
        game_status: "VOTING_AWARDED",
        was_mvp: isMvp,
        was_worst_player: reason === "BOLA_MURCHA",
        reason,
        transaction_id: logId,
        source: "mvp_voting_concluded",
        source_collection: "mvp_votes",
        source_event_id: gameId,
        source_vote_category: reason,
        source_total_votes: sourceTotalVotes,
        source_category_votes: sourceCategoryVotes,
        created_at: FieldValue
          .serverTimestamp(),
      });
      if (newMilestones.length > 0) {
        for (const milestoneName of newMilestones) {
          const badgeRef = db
            .collection("user_badges")
            .doc(`${userId}_${milestoneName}`);
          txn.set(
            badgeRef,
            buildUserBadgeAggregateDoc(
              userId,
              buildMilestoneBadgeDoc(
                milestoneName,
                now
              )
            ),
            {merge: true}
          );
        }
      }
      txn.update(userRef, {
        experience_points:
          FieldValue.increment(totalGrantedXp),
        level: newLevel,
        updated_at: FieldValue
          .serverTimestamp(),
        ...(newMilestones.length > 0 ? {
          milestones_achieved:
            FieldValue.arrayUnion(...newMilestones),
        } : {}),
      });
      if (mainXpLog.exists) {
        txn.set(mainXpLogRef, {
          was_mvp: isMvp ? true : mainXpLogData?.was_mvp === true,
          was_worst_player:
            reason === "BOLA_MURCHA" ?
              true :
              mainXpLogData?.was_worst_player === true,
          updated_at: now,
        }, {merge: true});
      }

      logger.info(
        `[VOTING_XP] Applied ${totalGrantedXp} XP ` +
        `to ${userId} for ${reason} ` +
        `in ${gameId} ` +
        `(${currentXp} → ${newXp}, ` +
        `level ${currentLevel} → ${newLevel})`
      );
    });
  } catch (error) {
    logger.error(
      `[VOTING_XP] Error applying ${reason} ` +
      `XP for ${userId} in ${gameId}:`,
      error
    );
    throw error;
  }
}

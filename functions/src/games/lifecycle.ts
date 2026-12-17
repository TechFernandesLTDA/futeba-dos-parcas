import {logger} from "firebase-functions/v2";
import {
  HttpsError,
  onCall,
} from "firebase-functions/v2/https";
import {FieldValue, Timestamp} from "firebase-admin/firestore";
import {randomUUID} from "node:crypto";
import {
  FUNCTION_REGION,
  MAX_ASSISTS_PER_GAME,
  MAX_GOALS_PER_GAME,
  MAX_SAVES_PER_GAME,
  clampStat,
} from "../constants";
import {ERROR_MSGS} from "../error-messages";
import {db} from "../_db";
import {checkRateLimit} from "../middleware/rate-limiter";
import {requireProfileComplete} from "../middleware/require-profile-complete";
import {toMillis} from "../utils/timestamp";
import {isRecord} from "../validation/guards";
import {
  isScoreConsistentFromEventStream,
  readScoresMap,
} from "./live-events";

const MAX_EARLY_START_WINDOW_MS = 2 * 60 * 60 * 1000;
const MAX_YELLOW_CARDS_PER_GAME = 2;
const MAX_RED_CARDS_PER_GAME = 1;

export const VALID_LIVE_CLOCK_ACTIONS = [
  "PAUSE",
  "RESUME",
  "SET_PERIOD",
  "ADD_STOPPAGE",
  "RESET_ROUND",
] as const;

export const VALID_LIVE_CLOCK_PERIODS = [
  "1ST_HALF",
  "HALFTIME",
  "2ND_HALF",
  "EXTRA",
] as const;

export type LiveClockAction = typeof VALID_LIVE_CLOCK_ACTIONS[number];
export type LiveClockPeriod = typeof VALID_LIVE_CLOCK_PERIODS[number];

export interface ControlLiveGameClockRequest {
  gameId: string;
  action: LiveClockAction;
  period?: LiveClockPeriod;
  stoppageMinutes?: number;
}

export interface ControlLiveGameClockResult {
  success: true;
  clockStatus: "RUNNING" | "PAUSED";
  period: LiveClockPeriod;
  accumulatedSeconds: number;
  stoppageMinutes: number;
  roundNumber: number;
  serverNowMs: number;
}

interface AggregatedPlayerStats {
  goals: number;
  assists: number;
  saves: number;
  yellow_cards: number;
  red_cards: number;
  own_goals: number;
}

const ZERO_PLAYER_STATS: AggregatedPlayerStats = {
  goals: 0,
  assists: 0,
  saves: 0,
  yellow_cards: 0,
  red_cards: 0,
  own_goals: 0,
};

interface GameLifecycleRequest {
  gameId: string;
}

interface TeamSnapshot {
  id: string;
  name: string;
}

/**
 * Valida e normaliza o ID do jogo recebido pelo callable.
 *
 * @param {unknown} gameId Valor bruto enviado pelo cliente.
 * @return {string} ID validado.
 */
function validateGameId(gameId: unknown): string {
  if (typeof gameId !== "string") {
    throw new HttpsError(
      "invalid-argument",
      ERROR_MSGS.GAME_ID_REQUIRED
    );
  }
  const trimmed = gameId.trim();
  if (
    trimmed.length === 0 ||
    trimmed.length > 128 ||
    trimmed.includes("/") ||
    trimmed.includes("\\") ||
    trimmed === "." ||
    trimmed.includes("..")
  ) {
    throw new HttpsError(
      "invalid-argument",
      ERROR_MSGS.GAME_ID_REQUIRED
    );
  }
  return trimmed;
}

/**
 * Verifica se o caller pode gerenciar o ciclo do jogo.
 *
 * @param {FirebaseFirestore.DocumentData} game Dados do jogo.
 * @param {string} uid UID autenticado.
 * @param {boolean} isAdmin Indica custom claim ADMIN.
 * @return {boolean} true quando o caller pode gerenciar.
 */
function isGameManager(
  game: FirebaseFirestore.DocumentData,
  uid: string,
  isAdmin: boolean
): boolean {
  const coOrganizers =
    Array.isArray(game.co_organizers) ?
      game.co_organizers :
      [];
  return (
    isAdmin ||
    game.owner_id === uid ||
    coOrganizers.includes(uid)
  );
}

/**
 * Normaliza os times lidos dentro da transaction de início.
 *
 * @param {FirebaseFirestore.QuerySnapshot} teamsSnap Snapshot atual dos times.
 * @return {TeamSnapshot[]} Times encontrados.
 */
function normalizeTeams(
  teamsSnap: FirebaseFirestore.QuerySnapshot
): TeamSnapshot[] {
  return teamsSnap.docs.map((doc) => {
    const data = doc.data();
    return {
      id: doc.id,
      name:
        typeof data.name === "string" && data.name.trim() ?
          data.name :
          doc.id,
    };
  });
}

/**
 * Lê uma lista de ids de jogador gravada no jogo (`team1_players` etc.).
 *
 * @param {unknown} value Valor do campo.
 * @return {string[]} Ids não vazios, sem repetição.
 */
function readPlayerIds(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  return [...new Set(
    value.filter((id): id is string => typeof id === "string" && id.trim() !== "")
  )];
}

/**
 * Times montados a partir de `team1_players`/`team2_players` do jogo.
 *
 * O web (TeamFormationScreen) grava os times só no próprio jogo, porque um
 * co-organizador pode formar times e a regra de `teams` só deixa o dono gravar.
 * Sem documentos em `teams`, o início do jogo era recusado. Spec
 * bugfix-2026-11-23-times-do-web-iniciam-jogo.
 *
 * Só entram jogadores com presença confirmada no jogo: o roster do jogo é
 * gravado pelo cliente, e `teams.player_ids` alimenta ranking e liga.
 *
 * @param {string} gameId Id do jogo.
 * @param {FirebaseFirestore.DocumentData} game Dados do jogo.
 * @param {Set<string>} confirmedIds Jogadores com confirmação CONFIRMED.
 * @return {Array<object>} Os dois times, ou lista vazia se faltar jogador.
 */
export function teamsFromGameRoster(
  gameId: string,
  game: FirebaseFirestore.DocumentData,
  confirmedIds: Set<string>
): Array<{id: string; name: string; playerIds: string[]}> {
  const team1 = readPlayerIds(game.team1_players).filter((id) => confirmedIds.has(id));
  const team2 = readPlayerIds(game.team2_players)
    .filter((id) => confirmedIds.has(id) && !team1.includes(id));
  if (team1.length === 0 || team2.length === 0) return [];
  const name = (value: unknown, fallback: string): string =>
    typeof value === "string" && value.trim() ? value.trim() : fallback;
  return [
    {id: `${gameId}_team1`, name: name(game.team1_name, "Time A"), playerIds: team1},
    {id: `${gameId}_team2`, name: name(game.team2_name, "Time B"), playerIds: team2},
  ];
}

/**
 * Placar final de cada documento de `teams` do jogo.
 *
 * Usa o mapa canônico de `live_scores` (#3942) e, para times fora dele, os ids
 * legados team1/team2. Sem nenhum id em `live_scores`, dois times recebem o
 * placar na ordem do id do documento, a mesma do início do jogo. Spec
 * bugfix-2026-11-23-placar-chega-aos-times.
 *
 * @param {string[]} teamIds Ids dos documentos de `teams` do jogo.
 * @param {Map<string, number>} scoresMap Placar por time de `live_scores`.
 * @param {object} legacy team1/team2 com id e placar.
 * @return {Map<string, number>} Placar por id de time (só os conhecidos).
 */
export function finalTeamScores(
  teamIds: string[],
  scoresMap: Map<string, number>,
  legacy: {team1Id: string; team2Id: string; team1Score: number; team2Score: number}
): Map<string, number> {
  const result = new Map<string, number>();
  const hasIds = Boolean(legacy.team1Id || legacy.team2Id || scoresMap.size > 0);
  if (!hasIds) {
    const sorted = [...teamIds].sort();
    if (sorted.length === 2) {
      result.set(sorted[0], legacy.team1Score);
      result.set(sorted[1], legacy.team2Score);
    }
    return result;
  }
  for (const teamId of teamIds) {
    if (scoresMap.has(teamId)) {
      result.set(teamId, scoresMap.get(teamId) ?? 0);
    } else if (teamId === legacy.team1Id) {
      result.set(teamId, legacy.team1Score);
    } else if (teamId === legacy.team2Id) {
      result.set(teamId, legacy.team2Score);
    }
  }
  return result;
}

/**
 * Agrega eventos oficiais por jogador antes de finalizar o jogo.
 *
 * @param {FirebaseFirestore.QueryDocumentSnapshot[]} docs Eventos do jogo.
 * @return {Map<string, object>} Estatísticas por jogador.
 */
function aggregateEvents(
  docs: FirebaseFirestore.QueryDocumentSnapshot[]
): Map<string, AggregatedPlayerStats> {
  const aggregated = new Map<string, AggregatedPlayerStats>();

  for (const eventDoc of docs) {
    const raw = eventDoc.data();
    const playerId =
      (raw.player_id ?? raw.playerId) as string | undefined;
    if (!playerId) continue;

    const type = (raw.type ?? raw.event_type ?? raw.eventType) as
      string | undefined;
    const current =
      aggregated.get(playerId) ?? {...ZERO_PLAYER_STATS};

    if (type === "GOAL") current.goals += 1;
    else if (type === "ASSIST") current.assists += 1;
    else if (type === "SAVE") current.saves += 1;
    else if (type === "YELLOW_CARD") current.yellow_cards += 1;
    else if (type === "RED_CARD") current.red_cards += 1;
    else if (type === "OWN_GOAL") current.own_goals += 1;

    aggregated.set(playerId, current);

    // O writer canônico registra a assistência no próprio evento GOAL.
    // Sem esta projeção, finalizar o jogo podia zerar a assistência de um
    // jogador que também tivesse qualquer outro evento na partida.
    const assistedById =
      typeof raw.assisted_by_id === "string" ?
        raw.assisted_by_id :
        typeof raw.assistedById === "string" ?
          raw.assistedById :
          "";
    if (type === "GOAL" && assistedById && assistedById !== playerId) {
      const assisted =
        aggregated.get(assistedById) ?? {...ZERO_PLAYER_STATS};
      assisted.assists += 1;
      aggregated.set(assistedById, assisted);
    }
  }

  for (const [playerId, stats] of aggregated) {
    aggregated.set(playerId, {
      goals: clampStat(stats.goals, MAX_GOALS_PER_GAME),
      assists: clampStat(stats.assists, MAX_ASSISTS_PER_GAME),
      saves: clampStat(stats.saves, MAX_SAVES_PER_GAME),
      yellow_cards: clampStat(
        stats.yellow_cards,
        MAX_YELLOW_CARDS_PER_GAME
      ),
      red_cards: clampStat(stats.red_cards, MAX_RED_CARDS_PER_GAME),
      own_goals: clampStat(stats.own_goals, MAX_GOALS_PER_GAME),
    });
  }

  return aggregated;
}

/**
 * Conta gols e gols contra no stream de eventos oficiais.
 *
 * @param {FirebaseFirestore.QueryDocumentSnapshot[]} docs Eventos do jogo.
 * @return {{goalCount: number, ownGoalCount: number}} Contadores de gols.
 */
function countScoringEvents(
  docs: FirebaseFirestore.QueryDocumentSnapshot[]
): {goalCount: number; ownGoalCount: number} {
  let goalCount = 0;
  let ownGoalCount = 0;
  for (const eventDoc of docs) {
    const raw = eventDoc.data() ?? {};
    const type = raw.event_type ?? raw.type;
    if (type === "GOAL") goalCount += 1;
    else if (type === "OWN_GOAL") ownGoalCount += 1;
  }
  return {goalCount, ownGoalCount};
}

/**
 * Deriva placar canônico por time a partir do ledger de eventos GOAL e OWN_GOAL
 * quando todos os eventos de placar possuem identificação explícita de time, ou
 * zera todos os times quando não há nenhum gol nem gol contra registrado.
 *
 * @param {FirebaseFirestore.QueryDocumentSnapshot[]} docs Eventos do jogo.
 * @param {Map<string, number>} baseScores Mapa de times em live_scores.
 * @return {Map<string, number> | null} Mapa reconciliado ou null se sem time.
 */
function deriveCanonicalScoresFromGoalEvents(
  docs: FirebaseFirestore.QueryDocumentSnapshot[],
  baseScores: Map<string, number>,
): Map<string, number> | null {
  if (baseScores.size === 0) return null;
  let scoringEventCount = 0;
  const derived = new Map<string, number>();
  for (const teamId of baseScores.keys()) {
    derived.set(teamId, 0);
  }
  for (const eventDoc of docs) {
    const raw = eventDoc.data() ?? {};
    const type = raw.event_type ?? raw.type;
    if (type !== "GOAL" && type !== "OWN_GOAL") continue;
    scoringEventCount += 1;
    const teamId = type === "OWN_GOAL" ?
      (typeof raw.score_team_id === "string" && raw.score_team_id ?
        raw.score_team_id :
        typeof raw.beneficiary_team_id === "string" &&
            raw.beneficiary_team_id ?
          raw.beneficiary_team_id :
          "") :
      (typeof raw.score_team_id === "string" && raw.score_team_id ?
        raw.score_team_id :
        typeof raw.team_id === "string" && raw.team_id ?
          raw.team_id :
          typeof raw.teamId === "string" && raw.teamId ?
            raw.teamId :
            "");
    if (!teamId || !derived.has(teamId)) {
      return null;
    }
    derived.set(teamId, (derived.get(teamId) ?? 0) + 1);
  }
  return scoringEventCount >= 0 ? derived : null;
}

/**
 * Aplica rate limit aos callables de lifecycle.
 *
 * @param {string} uid UID autenticado.
 * @param {string} keyPrefix Prefixo do bucket de rate limit.
 */
async function enforceLifecycleRateLimit(
  uid: string,
  keyPrefix: string
): Promise<void> {
  const {allowed, remaining, resetAt} = await checkRateLimit(uid, {
    maxRequests: 10,
    windowMs: 60 * 1000,
    keyPrefix,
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
}

export const startGameLifecycle = onCall<GameLifecycleRequest>(
  {
    region: FUNCTION_REGION,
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

    const uid = request.auth.uid;
    await enforceLifecycleRateLimit(uid, "game_lifecycle_start");

    const gameId = validateGameId(request.data?.gameId);
    const isAdmin = request.auth.token?.role === "ADMIN";
    const teamsQuery = db().collection("teams")
      .where("game_id", "==", gameId);

    const result = await db().runTransaction(async (tx) => {
      const gameRef = db().collection("games").doc(gameId);
      const [gameSnap, teamsSnap] = await Promise.all([
        tx.get(gameRef),
        tx.get(teamsQuery),
      ]);

      if (!gameSnap.exists) {
        throw new HttpsError("not-found", ERROR_MSGS.GAME_NOT_FOUND);
      }

      const game = gameSnap.data()!;
      if (!isGameManager(game, uid, isAdmin)) {
        throw new HttpsError(
          "permission-denied",
          ERROR_MSGS.OWNER_OR_ADMIN_ONLY
        );
      }

      if (game.status !== "CONFIRMED") {
        throw new HttpsError(
          "failed-precondition",
          "Jogo precisa estar CONFIRMED para iniciar."
        );
      }

      // Anti-jogo-falso: impede iniciar partidas agendadas muito no futuro
      // para farm imediato de estatísticas/XP (admins mantêm override operacional).
      const scheduledStartMs = toMillis(game.dateTime ?? game.date_time);
      if (
        scheduledStartMs !== null &&
        !isAdmin &&
        Date.now() < scheduledStartMs - MAX_EARLY_START_WINDOW_MS
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Não é possível iniciar a partida com mais de 2 horas de antecedência do horário agendado."
        );
      }

      let teams = normalizeTeams(teamsSnap);
      if (teams.length === 0) {
        // Times formados no web ficam só em team1_players/team2_players:
        // cria os documentos de `teams` aqui, no formato do app nativo.
        const confirmationsSnap = await tx.get(
          db().collection("confirmations")
            .where("game_id", "==", gameId)
            .where("status", "==", "CONFIRMED")
        );
        const confirmedIds = new Set(
          confirmationsSnap.docs
            .map((doc) => doc.data().user_id)
            .filter((id): id is string => typeof id === "string" && id !== "")
        );
        const fromRoster = teamsFromGameRoster(gameId, game, confirmedIds);
        for (const team of fromRoster) {
          tx.set(db().collection("teams").doc(team.id), {
            id: team.id,
            game_id: gameId,
            name: team.name,
            color: "",
            player_ids: team.playerIds,
            score: 0,
            created_at: FieldValue.serverTimestamp(),
            created_by: "startGameLifecycle",
          });
        }
        teams = fromRoster.map(({id, name}) => ({id, name}));
      }
      if (teams.length < 2) {
        throw new HttpsError(
          "failed-precondition",
          "O jogo precisa ter pelo menos dois times para iniciar."
        );
      }
      if (teamsSnap.docs.length > 0) {
        for (const existingTeamDoc of teamsSnap.docs) {
          const teamRef = existingTeamDoc.ref ??
            db().collection("teams").doc(existingTeamDoc.id);
          tx.update(teamRef, {
            score: 0,
            updated_at: FieldValue.serverTimestamp(),
          });
        }
      }

      const team1 = teams[0];
      const team2 = teams[1];
      const updates: Record<string, unknown> = {
        status: "LIVE",
        team1_score: 0,
        team2_score: 0,
        updated_at: FieldValue.serverTimestamp(),
        live_started_at: FieldValue.serverTimestamp(),
        lifecycle_updated_by: uid,
        lifecycle_update_source: "callable",
      };

      if (team1) updates.team1_name = team1.name;
      if (team2) updates.team2_name = team2.name;

      tx.update(gameRef, updates);

      // #3942: placar ao vivo por teamId (suporta 2-4 times). Mantém os
      // campos legados team1_id/team2_id/team1_score/team2_score em
      // dual-write para compatibilidade de leitores não atualizados.
      const initialScores: Record<string, number> = {};
      for (const team of teams) {
        initialScores[team.id] = 0;
      }
      const liveScoreRef =
        db().collection("live_scores").doc(gameId);
      const startedAtTs = FieldValue.serverTimestamp();
      tx.set(liveScoreRef, {
        game_id: gameId,
        owner_id: game.owner_id ?? game.ownerId ?? null,
        scores: initialScores,
        team1_id: team1?.id ?? "team1",
        team1_score: 0,
        team2_id: team2?.id ?? "team2",
        team2_score: 0,
        clock_status: "RUNNING",
        period: "1ST_HALF",
        accumulated_seconds: 0,
        period_started_at: startedAtTs,
        stoppage_minutes: 0,
        round_number: 1,
        started_at: startedAtTs,
        updated_at: startedAtTs,
      });

      return {
        status: "LIVE",
        team1Id: team1?.id ?? "team1",
        team2Id: team2?.id ?? "team2",
      };
    });

    logger.info("[GAME_LIFECYCLE_START]", {gameId, uid});
    return {success: true, ...result};
  }
);

export const finishGameLifecycle = onCall<GameLifecycleRequest>(
  {
    region: FUNCTION_REGION,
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

    const uid = request.auth.uid;
    await enforceLifecycleRateLimit(uid, "game_lifecycle_finish");

    const gameId = validateGameId(request.data?.gameId);
    const isAdmin = request.auth.token?.role === "ADMIN";

    const gameRef = db().collection("games").doc(gameId);
    const liveScoreRef = db().collection("live_scores").doc(gameId);
    const finalizationId = randomUUID();

    // Barreira serializável: qualquer transação de evento que já leu o jogo
    // precisa terminar antes deste update ou será repetida e verá o lock.
    // O status continua LIVE para não expor um enum transitório aos clientes.
    await db().runTransaction(async (tx) => {
      const gameSnap = await tx.get(gameRef);
      if (!gameSnap.exists) {
        throw new HttpsError("not-found", ERROR_MSGS.GAME_NOT_FOUND);
      }

      const game = gameSnap.data()!;
      if (!isGameManager(game, uid, isAdmin)) {
        throw new HttpsError(
          "permission-denied",
          ERROR_MSGS.OWNER_OR_ADMIN_ONLY
        );
      }
      const lockStartedAt = game.finalization_started_at;
      const lockStartedAtMs =
        lockStartedAt && typeof lockStartedAt.toMillis === "function" ?
          lockStartedAt.toMillis() :
          null;
      const hasActiveFinalization =
        typeof game.finalization_id === "string" &&
        (
          lockStartedAtMs === null ||
          Date.now() - lockStartedAtMs < 5 * 60 * 1000
        );
      if (
        game.status !== "LIVE" ||
        hasActiveFinalization
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Jogo precisa estar LIVE e sem finalização em andamento."
        );
      }

      tx.update(gameRef, {
        finalization_id: finalizationId,
        finalization_started_at: FieldValue.serverTimestamp(),
        updated_at: FieldValue.serverTimestamp(),
        lifecycle_updated_by: uid,
        lifecycle_update_source: "callable",
      });
    });

    let result: {
      status: string;
      team1Score: number;
      team2Score: number;
      aggregatedPlayers: number;
    };

    try {
      const [eventsSnap, liveScoreSnap, teamsSnap, confirmedSnap] =
        await Promise.all([
          db().collection("game_events")
            .where("game_id", "==", gameId)
            .limit(501)
            .get(),
          liveScoreRef.get(),
          db().collection("teams")
            .where("game_id", "==", gameId)
            .get(),
          db().collection("confirmations")
            .where("game_id", "==", gameId)
            .where("status", "==", "CONFIRMED")
            .get(),
        ]);
      if (eventsSnap.size > 500) {
        throw new HttpsError(
          "resource-exhausted",
          "Jogo excedeu o limite seguro de 500 eventos."
        );
      }

      const aggregated = aggregateEvents(eventsSnap.docs);
      const {goalCount, ownGoalCount} = countScoringEvents(eventsSnap.docs);
      const hasZeroScoringEvents = goalCount === 0 && ownGoalCount === 0;
      const liveScore = liveScoreSnap.exists ?
        liveScoreSnap.data() :
        undefined;
      // #3942: lê o mapa canônico de placares (com fallback legado) e deriva
      // os campos team1/team2 para persistir no doc final de games (cujas
      // rules continuam exigindo team1_score/team2_score).
      const scoresMap = readScoresMap(liveScore);
      const team1Id =
        typeof liveScore?.team1_id === "string" ? liveScore.team1_id : "";
      const team2Id =
        typeof liveScore?.team2_id === "string" ? liveScore.team2_id : "";

      // Auditoria e reconciliação anti-manipulação: quando o stream contém
      // eventos GOAL/OWN_GOAL com identificação de time e diverge de
      // live_scores, ou quando não há nenhum gol no stream e live_scores tinha
      // placar adulterado, o ledger imutável de game_events prevalece.
      let effectiveScoresMap = scoresMap;
      if (liveScore && scoresMap.size > 0) {
        const consistent = isScoreConsistentFromEventStream(
          eventsSnap.docs,
          scoresMap,
        );
        if (!consistent) {
          const reconciled = deriveCanonicalScoresFromGoalEvents(
            eventsSnap.docs,
            scoresMap,
          );
          if (reconciled) {
            effectiveScoresMap = reconciled;
            logger.warn("[GAME_LIFECYCLE_SCORE_RECONCILED]", {
              gameId,
              originalScores: Object.fromEntries(scoresMap),
              reconciledScores: Object.fromEntries(reconciled),
              eventCount: eventsSnap.size,
            });
          } else {
            logger.warn("[GAME_LIFECYCLE_SCORE_INCONSISTENT]", {
              gameId,
              eventCount: eventsSnap.size,
            });
          }
        }
      } else if (liveScoreSnap.exists && hasZeroScoringEvents) {
        const zeroed = new Map<string, number>();
        for (const doc of teamsSnap.docs) {
          zeroed.set(doc.id, 0);
        }
        effectiveScoresMap = zeroed;
      }

      const team1Score = (liveScoreSnap.exists && hasZeroScoringEvents) ?
        0 :
        (team1Id ?
          (effectiveScoresMap.get(team1Id) ??
            (typeof liveScore?.team1_score === "number" ?
              liveScore.team1_score : 0)) :
          (typeof liveScore?.team1_score === "number" ?
            liveScore.team1_score : 0));
      const team2Score = (liveScoreSnap.exists && hasZeroScoringEvents) ?
        0 :
        (team2Id ?
          (effectiveScoresMap.get(team2Id) ??
            (typeof liveScore?.team2_score === "number" ?
              liveScore.team2_score : 0)) :
          (typeof liveScore?.team2_score === "number" ?
            liveScore.team2_score : 0));

      // Placar também nos documentos de `teams`: ranking semanal, confronto
      // direto e o card do time no app leem `teams.score`.
      const teamScores = finalTeamScores(
        teamsSnap.docs.map((doc) => doc.id),
        effectiveScoresMap,
        {team1Id, team2Id, team1Score, team2Score},
      );
      const teamScoreEntries = [...teamScores.entries()].map(
        ([teamId, score]) => ({
          score,
          ref: db().collection("teams").doc(teamId),
        })
      );

      const confirmationReconcileByPath = new Map<
        string,
        {
          stats: AggregatedPlayerStats;
          ref: FirebaseFirestore.DocumentReference;
        }
      >();
      for (const [playerId, stats] of aggregated.entries()) {
        const ref = db()
          .collection("confirmations")
          .doc(`${gameId}_${playerId}`);
        confirmationReconcileByPath.set(ref.path, {stats, ref});
      }
      for (const confDoc of confirmedSnap?.docs ?? []) {
        const confData = confDoc.data() ?? {};
        if (confData.status !== "CONFIRMED") continue;
        const rawUserId =
          typeof confData.user_id === "string" && confData.user_id ?
            confData.user_id :
            typeof confData.userId === "string" && confData.userId ?
              confData.userId :
              "";
        if (rawUserId && aggregated.has(rawUserId)) continue;
        const resolvedConfId =
          typeof confDoc.id === "string" && confDoc.id ?
            confDoc.id :
            (rawUserId ? `${gameId}_${rawUserId}` : "");
        if (!resolvedConfId) continue;
        const ref = confDoc.ref ??
          db().collection("confirmations").doc(resolvedConfId);
        if (!confirmationReconcileByPath.has(ref.path)) {
          confirmationReconcileByPath.set(ref.path, {
            stats: {...ZERO_PLAYER_STATS},
            ref,
          });
        }
      }
      const aggregatedEntries = [...confirmationReconcileByPath.values()];

      result = await db().runTransaction(async (tx) => {
        const [gameSnap, ...otherSnaps] = await Promise.all([
          tx.get(gameRef),
          ...aggregatedEntries.map(({ref}) => tx.get(ref)),
          ...teamScoreEntries.map(({ref}) => tx.get(ref)),
        ]);
        const confirmationSnaps = otherSnaps.slice(0, aggregatedEntries.length);
        const teamSnaps = otherSnaps.slice(aggregatedEntries.length);
        const game = gameSnap.data();
        if (
          !gameSnap.exists ||
          game?.status !== "LIVE" ||
          game?.finalization_id !== finalizationId
        ) {
          throw new HttpsError(
            "aborted",
            "A finalização perdeu o lock do jogo. Tente novamente."
          );
        }

        for (let index = 0; index < aggregatedEntries.length; index += 1) {
          const confirmationSnap = confirmationSnaps[index];
          if (
            confirmationSnap?.exists &&
            confirmationSnap.data()?.status === "CONFIRMED"
          ) {
            const {ref, stats} = aggregatedEntries[index];
            tx.set(ref, stats, {merge: true});
          }
        }

        for (let index = 0; index < teamScoreEntries.length; index += 1) {
          if (teamSnaps[index]?.exists) {
            const {ref, score} = teamScoreEntries[index];
            tx.update(ref, {
              score,
              updated_at: FieldValue.serverTimestamp(),
            });
          }
        }

        const liveStartedMs = toMillis(
          game?.live_started_at ?? liveScore?.started_at,
        );
        const liveDurationSeconds = liveStartedMs !== null ?
          Math.max(0, Math.floor((Date.now() - liveStartedMs) / 1000)) :
          null;

        tx.update(gameRef, {
          status: "FINISHED",
          ...(game?.xp_reward_status == null ?
            {xp_reward_status: "PENDING_VALIDATION"} :
            {}),
          voting_status: "OPEN",
          voting_concluded: false,
          voting_submitted_count: 0,
          team1_score: team1Score,
          team2_score: team2Score,
          ...(liveDurationSeconds !== null ?
            {live_duration_seconds: liveDurationSeconds} :
            {}),
          updated_at: FieldValue.serverTimestamp(),
          finished_at: FieldValue.serverTimestamp(),
          finalization_id: FieldValue.delete(),
          finalization_started_at: FieldValue.delete(),
          lifecycle_updated_by: uid,
          lifecycle_update_source: "callable",
        });

        if (liveScoreSnap.exists) {
          tx.update(liveScoreRef, {
            ...(effectiveScoresMap.size > 0 ?
              {scores: Object.fromEntries(effectiveScoresMap)} :
              {}),
            team1_score: team1Score,
            team2_score: team2Score,
            finished_at: FieldValue.serverTimestamp(),
            updated_at: FieldValue.serverTimestamp(),
          });
        }

        return {
          status: "FINISHED",
          team1Score,
          team2Score,
          aggregatedPlayers: aggregated.size,
        };
      });
    } catch (error) {
      // Não deixa o jogo preso com lock se a agregação/finalização falhar.
      await db().runTransaction(async (tx) => {
        const gameSnap = await tx.get(gameRef);
        const game = gameSnap.data();
        if (
          gameSnap.exists &&
          game?.status === "LIVE" &&
          game?.finalization_id === finalizationId
        ) {
          tx.update(gameRef, {
            finalization_id: FieldValue.delete(),
            finalization_started_at: FieldValue.delete(),
            updated_at: FieldValue.serverTimestamp(),
          });
        }
      }).catch((rollbackError) => {
        logger.error("[GAME_LIFECYCLE_FINISH_ROLLBACK_FAILED]", {
          gameId,
          uid,
          rollbackError,
        });
      });
      throw error;
    }

    logger.info("[GAME_LIFECYCLE_FINISH]", {
      gameId,
      uid,
      aggregatedPlayers: result.aggregatedPlayers,
    });
    return {success: true, ...result};
  }
);

/**
 * Controla o cronômetro autoritativo de uma partida LIVE sem drift
 * (`PAUSE`, `RESUME`, `SET_PERIOD`, `ADD_STOPPAGE`, `RESET_ROUND`).
 */
export const controlLiveGameClock = onCall<ControlLiveGameClockRequest>(
  {
    region: FUNCTION_REGION,
    memory: "256MiB",
    enforceAppCheck:
      process.env.FUNCTIONS_EMULATOR !== "true",
    consumeAppCheckToken: true,
  },
  async (request): Promise<ControlLiveGameClockResult> => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", ERROR_MSGS.UNAUTHENTICATED);
    }
    requireProfileComplete(request);

    const uid = request.auth.uid;
    const isAdmin = request.auth.token?.role === "ADMIN";
    const clockLimit = await checkRateLimit(uid, {
      maxRequests: 30,
      windowMs: 60 * 1000,
      keyPrefix: "game_lifecycle_clock",
    });
    if (!clockLimit.allowed) {
      const resetInSeconds = Math.max(
        1,
        Math.ceil((clockLimit.resetAt.getTime() - Date.now()) / 1000)
      );
      throw new HttpsError(
        "resource-exhausted",
        ERROR_MSGS.RATE_LIMIT_RETRY(resetInSeconds),
        {retryAfter: resetInSeconds}
      );
    }

    if (!isRecord(request.data)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }
    const gameId = validateGameId(request.data.gameId);
    const rawAction = request.data.action;
    if (
      typeof rawAction !== "string" ||
      !VALID_LIVE_CLOCK_ACTIONS.includes(rawAction as LiveClockAction)
    ) {
      throw new HttpsError(
        "invalid-argument",
        ERROR_MSGS.ALLOWED_VALUES("action", VALID_LIVE_CLOCK_ACTIONS)
      );
    }
    const action = rawAction as LiveClockAction;

    let targetPeriod: LiveClockPeriod | undefined;
    if (action === "SET_PERIOD") {
      const rawPeriod = request.data.period;
      if (
        typeof rawPeriod !== "string" ||
        !VALID_LIVE_CLOCK_PERIODS.includes(rawPeriod as LiveClockPeriod)
      ) {
        throw new HttpsError(
          "invalid-argument",
          ERROR_MSGS.ALLOWED_VALUES("period", VALID_LIVE_CLOCK_PERIODS)
        );
      }
      targetPeriod = rawPeriod as LiveClockPeriod;
    }

    let clampedStoppage: number | undefined;
    if (action === "ADD_STOPPAGE") {
      const rawStoppage = request.data.stoppageMinutes;
      if (typeof rawStoppage !== "number" || !Number.isFinite(rawStoppage)) {
        throw new HttpsError(
          "invalid-argument",
          "stoppageMinutes deve ser numérico."
        );
      }
      clampedStoppage = Math.max(0, Math.min(30, Math.trunc(rawStoppage)));
    }

    const gameRef = db().collection("games").doc(gameId);
    const liveScoreRef = db().collection("live_scores").doc(gameId);

    return db().runTransaction(async (tx) => {
      const [gameSnap, liveScoreSnap] = await Promise.all([
        tx.get(gameRef),
        tx.get(liveScoreRef),
      ]);

      if (!gameSnap.exists) {
        throw new HttpsError("not-found", ERROR_MSGS.GAME_NOT_FOUND);
      }
      const game = gameSnap.data()!;
      if (!isGameManager(game, uid, isAdmin)) {
        throw new HttpsError(
          "permission-denied",
          ERROR_MSGS.OWNER_OR_ADMIN_ONLY
        );
      }
      if (game.status !== "LIVE" || typeof game.finalization_id === "string") {
        throw new HttpsError(
          "failed-precondition",
          "O cronômetro só pode ser controlado em jogos LIVE."
        );
      }

      const nowMs = Date.now();
      const existing = liveScoreSnap.exists ? (liveScoreSnap.data() ?? {}) : {};
      const prevAccumulated =
        typeof existing.accumulated_seconds === "number" &&
        Number.isFinite(existing.accumulated_seconds) &&
        existing.accumulated_seconds >= 0 ?
          Math.floor(existing.accumulated_seconds) :
          0;
      const prevClockStatus: "RUNNING" | "PAUSED" =
        existing.clock_status === "PAUSED" ? "PAUSED" : "RUNNING";
      const prevPeriod: LiveClockPeriod =
        typeof existing.period === "string" &&
        VALID_LIVE_CLOCK_PERIODS.includes(existing.period as LiveClockPeriod) ?
          (existing.period as LiveClockPeriod) :
          "1ST_HALF";
      const prevStoppage =
        typeof existing.stoppage_minutes === "number" &&
        Number.isFinite(existing.stoppage_minutes) ?
          Math.max(0, Math.min(30, Math.trunc(existing.stoppage_minutes))) :
          0;
      const prevRound =
        typeof existing.round_number === "number" &&
        Number.isFinite(existing.round_number) &&
        existing.round_number >= 1 ?
          Math.floor(existing.round_number) :
          1;

      const periodStartedAtMs = toMillis(
        existing.period_started_at ??
        existing.started_at ??
        game.live_started_at
      );
      const currentElapsed =
        prevAccumulated +
        (prevClockStatus !== "PAUSED" && periodStartedAtMs !== null ?
          Math.max(0, Math.floor((nowMs - periodStartedAtMs) / 1000)) :
          0);

      let clockStatus: "RUNNING" | "PAUSED" = prevClockStatus;
      let period: LiveClockPeriod = prevPeriod;
      let accumulatedSeconds = currentElapsed;
      let stoppageMinutes = prevStoppage;
      let roundNumber = prevRound;
      let periodStartedAt: Timestamp | null =
        prevClockStatus === "RUNNING" ? Timestamp.fromMillis(nowMs) : null;

      if (action === "PAUSE") {
        clockStatus = "PAUSED";
        accumulatedSeconds = currentElapsed;
        periodStartedAt = null;
      } else if (action === "RESUME") {
        clockStatus = "RUNNING";
        accumulatedSeconds = currentElapsed;
        periodStartedAt = Timestamp.fromMillis(nowMs);
        if (period === "HALFTIME") {
          period = "2ND_HALF";
        }
      } else if (action === "SET_PERIOD") {
        period = targetPeriod!;
        if (period === "HALFTIME") {
          clockStatus = "PAUSED";
          accumulatedSeconds = currentElapsed;
          periodStartedAt = null;
        } else {
          clockStatus = prevClockStatus;
          accumulatedSeconds = currentElapsed;
          periodStartedAt = clockStatus === "RUNNING" ?
            Timestamp.fromMillis(nowMs) :
            null;
        }
      } else if (action === "ADD_STOPPAGE") {
        stoppageMinutes = clampedStoppage!;
        clockStatus = prevClockStatus;
        period = prevPeriod;
        accumulatedSeconds = currentElapsed;
        periodStartedAt = clockStatus === "RUNNING" ?
          Timestamp.fromMillis(nowMs) :
          null;
      } else if (action === "RESET_ROUND") {
        accumulatedSeconds = 0;
        stoppageMinutes = 0;
        period = "1ST_HALF";
        clockStatus = "RUNNING";
        periodStartedAt = Timestamp.fromMillis(nowMs);
        roundNumber = prevRound + 1;
      }

      tx.set(
        liveScoreRef,
        {
          game_id: gameId,
          clock_status: clockStatus,
          period,
          accumulated_seconds: accumulatedSeconds,
          period_started_at: periodStartedAt,
          stoppage_minutes: stoppageMinutes,
          round_number: roundNumber,
          updated_at: FieldValue.serverTimestamp(),
        },
        {merge: true}
      );

      return {
        success: true,
        clockStatus,
        period,
        accumulatedSeconds,
        stoppageMinutes,
        roundNumber,
        serverNowMs: nowMs,
      };
    });
  }
);

/**
 * GAME HELPERS - Funções auxiliares de jogo
 *
 * Funções de conversão de dados Firestore,
 * cálculo de resultados, e busca em batch
 * de jogadores/estatísticas/streaks.
 */

import {logger} from "firebase-functions/v2";
import * as admin from "firebase-admin";
import {FieldValue, FieldPath} from "firebase-admin/firestore";
import {
  FIRESTORE_WHERE_IN_LIMIT,
  GAME_GENDERS,
  DEFAULT_GAME_GENDER,
  MAX_GOALS_PER_GAME,
  MAX_ASSISTS_PER_GAME,
  MAX_SAVES_PER_GAME,
  clampStat,
} from "../constants";
import {
  Game,
  GameConfirmation,
  Team,
  LiveGameScore,
  UserStatistics,
} from "../models";
import {db} from "../_db";
import {brtDateKey} from "../xp/streaks";


// ==========================================
// CONVERSORES FIRESTORE → TIPO
// ==========================================

/**
 * Normaliza campo numerico para finito, retornando 0 para NaN/Infinity.
 * @param {unknown} value Valor bruto do Firestore.
 * @return {number} Numero finito ou 0.
 */
function toFiniteStat(value: unknown): number {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num : 0;
}

/**
 * Filtra e deduplica IDs antes de montar queries whereIn.
 * @param {string[]} ids Lista de IDs candidatos.
 * @param {boolean} requireSafePath Se deve bloquear /, \\, . e ...
 * @return {string[]} IDs unicos validos.
 */
function filterQueryIds(
  ids: readonly unknown[],
  requireSafePath: boolean
): string[] {
  const seen = new Set<string>();
  const valid: string[] = [];
  for (const rawId of ids) {
    if (typeof rawId !== "string") continue;
    const id = rawId.trim();
    if (id.length === 0 || id.length > 128) continue;
    if (
      requireSafePath &&
      (
        id.includes("/") ||
        id.includes("\\") ||
        id === "." ||
        id.includes("..")
      )
    ) {
      continue;
    }
    if (!seen.has(id)) {
      seen.add(id);
      valid.push(id);
    }
  }
  return valid;
}

/**
 * Converte documento Firestore em
 * GameConfirmation.
 * @param {admin.firestore.DocumentData} raw
 *   Dados brutos do Firestore.
 * @return {GameConfirmation} Confirmação
 *   tipada.
 */
export function toGameConfirmation(
  raw: admin.firestore.DocumentData
): GameConfirmation {
  const hasPresenceSignal =
    "checked_in" in raw ||
    "checkedIn" in raw ||
    "was_present" in raw ||
    "wasPresent" in raw;
  const hasExplicitYellowCards =
    "yellow_cards" in raw ||
    "yellowCards" in raw;
  const hasExplicitRedCards =
    "red_cards" in raw ||
    "redCards" in raw;
  return {
    userId: raw.user_id ?? raw.userId ?? "",
    status: raw.status ?? "CONFIRMED",
    position: raw.position ?? "",
    goals: toFiniteStat(raw.goals),
    assists: toFiniteStat(raw.assists),
    saves: toFiniteStat(raw.saves),
    yellowCards: toFiniteStat(
      raw.yellow_cards ?? raw.yellowCards
    ),
    redCards: toFiniteStat(
      raw.red_cards ?? raw.redCards
    ),
    hasExplicitYellowCards,
    hasExplicitRedCards,
    game_id:
      raw.game_id ?? raw.gameId ?? "",
    is_worst_player:
      raw.is_worst_player ??
      raw.isWorstPlayer ??
      false,
    // SECFIX #430 / FIX #2797: lê flag de overlap temporal do Firestore.
    suspiciousOverlap: raw.suspicious_overlap === true,
    checkedIn: raw.checked_in === true || raw.checkedIn === true,
    wasPresent: raw.was_present === true || raw.wasPresent === true,
    hasPresenceSignal,
    confirmedAt: raw.confirmed_at ?? raw.confirmedAt ?? null,
    checkedInAt: raw.checked_in_at ?? raw.checkedInAt ?? null,
    lastMinuteSaverEligible:
      raw.last_minute_saver_eligible === true ||
      raw.lastMinuteSaverEligible === true,
    wasWaitlistPromoted:
      raw.was_waitlist_promoted === true ||
      raw.wasWaitlistPromoted === true,
    waitlistPromotedAt:
      raw.waitlist_promoted_at ??
      raw.waitlistPromotedAt ??
      null,
  };
}

/**
 * Define se uma confirmação pode gerar XP/estatística/voto.
 *
 * Jogos legados podem não ter campos de check-in. Nesse caso, `CONFIRMED`
 * continua elegível para não quebrar processamento histórico. Quando o doc
 * já possui sinal de presença (`checked_in`/`was_present`), presença real é
 * obrigatória.
 *
 * @param {GameConfirmation} confirmation Confirmação do jogador.
 * @return {boolean} true quando o jogador participou de fato.
 */
export function isParticipationEligible(
  confirmation: GameConfirmation
): boolean {
  if (confirmation.status !== "CONFIRMED") return false;
  if (confirmation.suspiciousOverlap === true) return false;
  if (confirmation.hasPresenceSignal) {
    return confirmation.checkedIn === true ||
      confirmation.wasPresent === true;
  }
  return true;
}

/**
 * Variante para docs brutos de confirmação usados em callables de votação.
 * @param {admin.firestore.DocumentData | undefined} raw Dados da confirmação.
 * @return {boolean} true quando o jogador pode votar/receber voto.
 */
export function isRawParticipationEligible(
  raw?: admin.firestore.DocumentData
): boolean {
  if (!raw) return false;
  return isParticipationEligible(toGameConfirmation(raw));
}

/** Motivo pelo qual uma confirmação não pode votar (#4629, item 11). */
export type ParticipationIneligibility =
  | "NOT_CONFIRMED"
  | "SUSPICIOUS_OVERLAP"
  | "NO_PRESENCE";

/**
 * Mesma regra de `isRawParticipationEligible`, mas diz qual condição falhou,
 * para a mensagem de erro explicar o motivo real a quem está confirmado.
 * @param {admin.firestore.DocumentData | undefined} raw Dados da confirmação.
 * @return {ParticipationIneligibility | null} null quando pode votar.
 */
export function rawParticipationIneligibility(
  raw?: admin.firestore.DocumentData
): ParticipationIneligibility | null {
  if (!raw) return "NOT_CONFIRMED";
  const confirmation = toGameConfirmation(raw);
  if (confirmation.status !== "CONFIRMED") return "NOT_CONFIRMED";
  if (confirmation.suspiciousOverlap === true) return "SUSPICIOUS_OVERLAP";
  if (
    confirmation.hasPresenceSignal &&
    confirmation.checkedIn !== true &&
    confirmation.wasPresent !== true
  ) {
    return "NO_PRESENCE";
  }
  return null;
}

/**
 * Limite máximo de placar por time.
 * (P0 #30: Score bounds validation)
 */
const MAX_SCORE = 100;

/**
 * Normaliza placar para o range válido
 * [0, MAX_SCORE].
 * @param {number} score Placar bruto.
 * @return {number} Placar normalizado.
 */
function clampScore(score: number): number {
  if (!Number.isFinite(score)) return 0;
  return Math.max(
    0, Math.min(MAX_SCORE, Math.round(score))
  );
}

/**
 * Converte documento Firestore em Team.
 * @param {string} id ID do documento.
 * @param {admin.firestore.DocumentData} raw
 *   Dados brutos do Firestore.
 * @return {Team} Time tipado.
 */
export function toTeam(
  id: string,
  raw: admin.firestore.DocumentData
): Team {
  const rawScore = Number(raw.score ?? 0);
  const rawPlayers = raw.player_ids ?? raw.playerIds;
  const playerIds = Array.isArray(rawPlayers) ?
    rawPlayers.filter(
      (playerId): playerId is string =>
        typeof playerId === "string" && playerId.length > 0
    ) :
    [];
  return {
    id: typeof raw.id === "string" && raw.id.length > 0 ? raw.id : id,
    playerIds,
    score: clampScore(rawScore),
  };
}

/**
 * Converte documento Firestore em
 * LiveGameScore.
 * @param {admin.firestore.DocumentData} raw
 *   Dados brutos do Firestore.
 * @return {LiveGameScore | null} Placar
 *   ao vivo tipado ou null.
 */
export function toLiveScore(
  raw?: admin.firestore.DocumentData | null
): LiveGameScore | null {
  if (!raw) return null;
  const rawTeam1Score = Number(
    raw.team1_score ?? raw.team1Score ?? 0
  );
  const rawTeam2Score = Number(
    raw.team2_score ?? raw.team2Score ?? 0
  );

  // P0 #30: Logar placares fora dos limites
  // para investigação
  if (
    rawTeam1Score > MAX_SCORE ||
    rawTeam2Score > MAX_SCORE
  ) {
    logger.warn(
      "[SCORE_BOUNDS] Placar fora dos " +
      "limites detectado: " +
      `T1=${rawTeam1Score}, ` +
      `T2=${rawTeam2Score} ` +
      `(max=${MAX_SCORE}). ` +
      "Valores serão normalizados."
    );
  }

  const team1Id = raw.team1_id ?? raw.team1Id ?? "";
  const team2Id = raw.team2_id ?? raw.team2Id ?? "";

  // #3942: lê o mapa canônico scores (2-4 times). Quando ausente, reconstitui
  // a partir de team1/team2 para que a determinação de resultado cubra todos
  // os times via liveScore.scores.
  const rawScores = raw.scores;
  let scores: Record<string, number> | undefined;
  if (
    rawScores &&
    typeof rawScores === "object" &&
    !Array.isArray(rawScores)
  ) {
    const normalized: Record<string, number> = {};
    for (const [teamId, value] of Object.entries(rawScores)) {
      if (typeof teamId === "string" && teamId.length > 0) {
        normalized[teamId] = clampScore(Number(value) || 0);
      }
    }
    if (Object.keys(normalized).length > 0) {
      scores = normalized;
    }
  }
  if (!scores) {
    // Fallback legado: mapa com apenas team1/team2.
    const legacy: Record<string, number> = {};
    if (team1Id) legacy[team1Id] = clampScore(rawTeam1Score);
    if (team2Id) legacy[team2Id] = clampScore(rawTeam2Score);
    if (Object.keys(legacy).length > 0) scores = legacy;
  }

  return {
    gameId:
      raw.game_id ?? raw.gameId ?? "",
    team1Id,
    team2Id,
    team1Score: clampScore(rawTeam1Score),
    team2Score: clampScore(rawTeam2Score),
    scores,
  };
}

/**
 * Obtém a data do jogo a partir do
 * documento.
 * @param {Pick<Game, "date" | "dateTime"> | Record<string, unknown>} game Documento do jogo.
 * @return {Date} Data do jogo.
 */
export function getGameDate(
  game?: Pick<Game, "date" | "dateTime"> | Record<string, unknown>
): Date {
  if (!game) return new Date();
  const rawDateTime = game.dateTime as {toDate?: unknown} | undefined;
  if (
    rawDateTime &&
    typeof rawDateTime === "object" &&
    typeof rawDateTime.toDate === "function"
  ) {
    return (rawDateTime as {toDate: () => Date}).toDate();
  }
  const rawDate = game.date;
  if (
    typeof rawDate === "string" ||
    typeof rawDate === "number" ||
    rawDate instanceof Date
  ) {
    const parsed = new Date(rawDate);
    if (!isNaN(parsed.getTime())) return parsed;
  }
  return new Date();
}

/**
 * Retorna a chave da semana no formato
 * yyyy-WNN, usando timezone America/Sao_Paulo.
 * @param {Date} d Data de referência.
 * @return {string} Chave da semana.
 */
export function getWeekKey(d: Date): string {
  // FIX #2619: usar America/Sao_Paulo para weekKey, mantendo
  // consistência com o cron (timeZone: "America/Sao_Paulo").
  // Evita off-by-one quando a data UTC já virou o dia/mês/ano
  // mas BRT ainda não (ex: 01:00 UTC de 01/Fev = 22:00 BRT 31/Jan).
  const brtStr = brtDateKey(d);
  const [yearStr, monthStr, dayStr] = brtStr.split("-");
  const year = parseInt(yearStr, 10);
  const month = parseInt(monthStr, 10) - 1;
  const day = parseInt(dayStr, 10);
  const brtDate = new Date(Date.UTC(year, month, day));
  const firstDayOfYear = new Date(Date.UTC(year, 0, 1));
  const pastDaysOfYear =
    (brtDate.getTime() - firstDayOfYear.getTime()) /
    86400000;
  const weekNumber = Math.ceil(
    (pastDaysOfYear +
      firstDayOfYear.getUTCDay() + 1) / 7
  );
  return `${year}-W${weekNumber
    .toString()
    .padStart(2, "0")}`;
}

// ==========================================
// DETERMINAÇÃO DE RESULTADOS
// ==========================================

/**
 * FIX #2526: resultado de um time pelo ranking de placar entre TODOS os times
 * do jogo (modelo "ranking por placar", espelho de group-league.ts #2494).
 * Maior placar = WIN, menor = LOSS, intermediários = DRAW; todos empatados =
 * DRAW. Com 2 times reduz exatamente ao modelo clássico (sem regressão).
 *
 * @param {number} score - Placar do time.
 * @param {number} maxScore - Maior placar do jogo.
 * @param {number} minScore - Menor placar do jogo.
 * @return {"WIN" | "DRAW" | "LOSS"} Resultado.
 */
function rankResultGlobal(
  score: number,
  maxScore: number,
  minScore: number
): "WIN" | "DRAW" | "LOSS" {
  if (maxScore === minScore) return "DRAW";
  if (score === maxScore) return "WIN";
  if (score === minScore) return "LOSS";
  return "DRAW";
}

/**
 * Determina o resultado de cada time no jogo.
 * FIX #2526: suporta N times (N >= 2) via modelo "ranking por placar",
 * espelhando a correção aplicada em group-league.ts (#2494).
 * Jogadores do 3º time em diante agora recebem WIN/DRAW/LOSS corretos
 * em vez de DRAW por fallback.
 * @param {Team[]} teams Times participantes.
 * @param {LiveGameScore | null} liveScore
 *   Placar ao vivo (apenas para times 1 e 2 no modo LIVE;
 *   demais times usam team.score).
 * @return {Record<string, string>} Mapa de
 *   resultados por time.
 */
export function determineGameResults(
  teams: Team[],
  liveScore: LiveGameScore | null
): Record<string, "WIN" | "LOSS" | "DRAW"> {
  const results: Record<
    string, "WIN" | "LOSS" | "DRAW"
  > = {};
  if (teams.length < 2) return results;

  // FIX #2526: modelo "ranking por placar" para N >= 2 times.
  // Maior placar = WIN, menor = LOSS, intermediários = DRAW.
  // Todos empatados = DRAW. Com 2 times reduz ao modelo clássico.
  // #3942: liveScore.scores (mapa por teamId) é consultado primeiro,
  // cobrindo times 3 e 4 que não cabem em team1/team2 (resolveTeamScore).
  // max/min calculados em 1 loop (sem spread/Math.max(...array)).
  const scores = new Array<number>(teams.length);
  let maxScore = -Infinity;
  let minScore = Infinity;
  for (let i = 0; i < teams.length; i++) {
    const sc = resolveTeamScore(teams[i], liveScore);
    scores[i] = sc;
    if (sc > maxScore) maxScore = sc;
    if (sc < minScore) minScore = sc;
  }

  for (let i = 0; i < teams.length; i++) {
    results[teams[i].id] = rankResultGlobal(
      scores[i], maxScore, minScore
    );
  }
  return results;
}

/**
 * Resolve o placar de um time: `liveScore.scores[teamId]` primeiro (cobre
 * times 3 e 4), depois team1/team2 do liveScore, por fim `team.score`.
 * @param {Team} team Time.
 * @param {LiveGameScore | null} liveScore Placar ao vivo (se houver).
 * @return {number} Placar resolvido do time.
 */
export function resolveTeamScore(
  team: Team,
  liveScore: LiveGameScore | null
): number {
  if (liveScore) {
    if (liveScore.scores && team.id in liveScore.scores) {
      return liveScore.scores[team.id];
    }
    if (team.id === liveScore.team1Id) return liveScore.team1Score;
    if (team.id === liveScore.team2Id) return liveScore.team2Score;
  }
  return team.score;
}

/**
 * FIX #2526: placar "do oponente" = média (arredondada) dos DEMAIS times,
 * espelhando opponentAverage() de group-league.ts (#2494).
 * Com 2 times = placar do único oponente (idêntico ao comportamento antigo,
 * sem regressão). Elimina o sentinela -1 para times 3+ em jogos LIVE.
 * @param {Team | undefined} team Time do jogador.
 * @param {LiveGameScore | null} liveScore
 *   Placar ao vivo (team1/team2 usam placar ao vivo; demais usam team.score).
 * @param {Team[]} teams Todos os times.
 * @return {number} Média dos placares dos demais times (0 se indefinido).
 */
export function getOpponentScore(
  team: Team | undefined,
  liveScore: LiveGameScore | null,
  teams: Team[]
): number {
  if (!team || teams.length < 2) return -1;

  // FIX #2526: para N >= 2 times, usar média (arredondada) dos
  // placares dos DEMAIS times. Com 2 times = placar do único
  // oponente (idêntico ao comportamento antigo).
  // #3942: liveScore.scores cobre times 3 e 4 também.
  let sum = 0;
  let count = 0;
  for (const t of teams) {
    if (t.id === team.id) continue;
    sum += resolveTeamScore(t, liveScore);
    count++;
  }
  if (count === 0) return -1;
  return Math.round(sum / count);
}

// ==========================================
// BUSCA EM BATCH (FIRESTORE)
// ==========================================

/**
 * Busca todos os usuários por IDs em chunks
 * de FIRESTORE_WHERE_IN_LIMIT.
 * @param {string[]} ids IDs dos usuários.
 * @return {Promise<Map>} Mapa de dados.
 */
export async function fetchAllUsers(
  ids: string[]
): Promise<
  Map<
    string,
    admin.firestore.DocumentData
  >
> {
  const result = new Map<
    string,
    admin.firestore.DocumentData
  >();
  const safeIds = filterQueryIds(ids, true);
  const chunks: string[][] = [];
  for (
    let i = 0;
    i < safeIds.length;
    i += FIRESTORE_WHERE_IN_LIMIT
  ) {
    chunks.push(safeIds.slice(
      i, i + FIRESTORE_WHERE_IN_LIMIT
    ));
  }
  const snaps = await Promise.all(
    chunks.map((chunk) =>
      db().collection("users")
        .where(
          FieldPath.documentId(),
          "in",
          chunk
        )
        .get()
    )
  );
  for (const snap of snaps) {
    for (const doc of snap.docs) {
      result.set(
        doc.id,
        doc.data() || {}
      );
    }
  }
  return result;
}

/**
 * Busca todas as estatísticas por IDs em
 * chunks de FIRESTORE_WHERE_IN_LIMIT.
 * @param {string[]} ids IDs dos usuários.
 * @return {Promise<Map>} Mapa de estatísticas.
 */
export async function fetchAllStats(
  ids: string[]
): Promise<Map<string, UserStatistics>> {
  const defaultStats: UserStatistics = {
    totalGames: 0,
    totalGoals: 0,
    totalAssists: 0,
    totalSaves: 0,
    totalYellowCards: 0,
    totalRedCards: 0,
    gamesWon: 0,
    gamesLost: 0,
    gamesDraw: 0,
    bestPlayerCount: 0,
    worstPlayerCount: 0,
    currentMvpStreak: 0,
    bestMvpStreak: 0,
  };
  const result =
    new Map<string, UserStatistics>();
  const safeIds = filterQueryIds(ids, true);
  const chunks: string[][] = [];
  for (
    let i = 0;
    i < safeIds.length;
    i += FIRESTORE_WHERE_IN_LIMIT
  ) {
    chunks.push(safeIds.slice(
      i, i + FIRESTORE_WHERE_IN_LIMIT
    ));
  }
  const snaps = await Promise.all(
    chunks.map((chunk) =>
      db().collection("statistics")
        .where(
          FieldPath.documentId(),
          "in",
          chunk
        )
        .get()
    )
  );
  for (const snap of snaps) {
    for (const doc of snap.docs) {
      // FIX #2284: mescla os defaults SOB os dados crus, garantindo que
      // campos ausentes/malformados no doc não virem undefined no cast.
      const raw = doc.data();
      result.set(
        doc.id,
        {
          ...defaultStats,
          ...(typeof raw === "object" && raw !== null ? raw : {}),
        } as UserStatistics
      );
    }
  }
  // Preencher faltantes com defaults
  for (const id of ids) {
    if (!result.has(id)) {
      result.set(id, {...defaultStats});
    }
  }
  return result;
}

/**
 * Busca todos os streaks por IDs em chunks
 * de FIRESTORE_WHERE_IN_LIMIT.
 * @param {string[]} ids IDs dos usuários.
 * @return {Promise<Map>} Mapa de streaks.
 */
export async function fetchAllStreaks(
  ids: string[]
): Promise<Map<string, number>> {
  const result =
    new Map<string, number>();
  const safeIds = filterQueryIds(ids, false);
  const chunks: string[][] = [];
  for (
    let i = 0;
    i < safeIds.length;
    i += FIRESTORE_WHERE_IN_LIMIT
  ) {
    chunks.push(safeIds.slice(
      i, i + FIRESTORE_WHERE_IN_LIMIT
    ));
  }
  const snaps = await Promise.all(
    chunks.map((chunk) =>
      db().collection("user_streaks")
        .where(
          "user_id", "in", chunk
        )
        .get()
    )
  );
  for (const snap of snaps) {
    for (const doc of snap.docs) {
      const data = doc.data();
      const userId = data.user_id;
      if (userId) {
        // Suportar ambos os formatos:
        // camelCase e snake_case
        result.set(
          userId,
          data.currentStreak ||
            data.current_streak ||
            0
        );
      }
    }
  }
  // Preencher faltantes com 0
  for (const id of ids) {
    if (!result.has(id)) {
      result.set(id, 0);
    }
  }
  return result;
}

// ==========================================
// RANKING & SEASON HELPERS
// ==========================================

type FirestoreSetWriter = {
  set: (
    documentRef: admin.firestore.DocumentReference,
    data: admin.firestore.DocumentData,
    options?: admin.firestore.SetOptions
  ) => unknown;
};

/**
 * Atualiza deltas de ranking semanal e mensal.
 * @param {FirestoreSetWriter} batch Batch ou transação de escrita.
 * @param {string} uid ID do usuário.
 * @param {GameConfirmation} conf Confirmação.
 * @param {string} result Resultado do jogo.
 * @param {number} xp XP ganho.
 * @param {boolean} isMvp Se é MVP.
 * @param {string} weekKey Chave da semana.
 * @param {string} monthKey Chave do mês.
 */
export function updateRankingDeltas(
  batch: FirestoreSetWriter,
  uid: string,
  conf: GameConfirmation,
  result: string,
  xp: number,
  isMvp: boolean,
  weekKey: string,
  monthKey: string
) {
  // FIX #2525: aplica caps anti-cheat (piso 0 + teto MAX) nos incrementos de
  // ranking_deltas. A mutação em index.ts já cobre o caminho principal, mas
  // este clamp garante correção caso updateRankingDeltas seja chamado por
  // outras rotas sem pré-sanitização.
  const cappedGoals = clampStat(conf.goals, MAX_GOALS_PER_GAME);
  const cappedAssists = clampStat(conf.assists, MAX_ASSISTS_PER_GAME);
  const cappedSaves = clampStat(conf.saves, MAX_SAVES_PER_GAME);

  const fields = {
    goals_added: FieldValue.increment(cappedGoals),
    assists_added: FieldValue.increment(cappedAssists),
    saves_added: FieldValue.increment(cappedSaves),
    xp_added: FieldValue.increment(xp),
    games_added: FieldValue.increment(1),
    wins_added: FieldValue.increment(
      result === "WIN" ? 1 : 0
    ),
    mvp_added: FieldValue.increment(
      isMvp ? 1 : 0
    ),
    updated_at: FieldValue.serverTimestamp(),
  };

  const weekId =
    `week_${weekKey}_${uid}`;
  batch.set(
    db().collection("ranking_deltas")
      .doc(weekId),
    {
      user_id: uid,
      period: "week",
      period_key: weekKey,
      ...fields,
    },
    {merge: true}
  );

  const monthId =
    `month_${monthKey}_${uid}`;
  batch.set(
    db().collection("ranking_deltas")
      .doc(monthId),
    {
      user_id: uid,
      period: "month",
      period_key: monthKey,
      ...fields,
    },
    {merge: true}
  );
}

/**
 * Normaliza o gênero/categoria de um jogo para um dos valores
 * válidos (MALE/FEMALE/MIXED). Jogos legados sem o campo, valores
 * desconhecidos ou nulos caem no default MIXED — preserva
 * compatibilidade com docs antigos.
 * @param {unknown} raw Valor cru de `game.gender`.
 * @return {string} Gênero normalizado (MALE/FEMALE/MIXED).
 */
export function normalizeGameGender(raw: unknown): string {
  if (typeof raw === "string") {
    const upper = raw.toUpperCase();
    if ((GAME_GENDERS as readonly string[]).includes(upper)) {
      return upper;
    }
  }
  return DEFAULT_GAME_GENDER;
}

/**
 * Atualiza participação na temporada.
 *
 * MODELO ADITIVO (Fase 4 — gênero): mantém os campos planos
 * (points/wins/...) que agregam TODOS os jogos = visão "combinada"
 * (comportamento histórico, partId continua `${seasonId}_${uid}`,
 * sem migração nem double-count). Adiciona em paralelo o mapa
 * aninhado `by_gender.{MALE|FEMALE|MIXED}` com os mesmos campos,
 * permitindo rankings segmentados por categoria do JOGO.
 * @param {FirestoreSetWriter} batch Batch ou transação de escrita.
 * @param {string} uid ID do usuário.
 * @param {string} seasonId ID da temporada.
 * @param {string} result Resultado do jogo.
 * @param {GameConfirmation} conf Confirmação.
 * @param {boolean} isMvp Se é MVP.
 * @param {string | null} groupId ID do grupo
 *   (opcional, para filtro por grupo no ranking).
 * @param {string} gameGender Categoria do jogo
 *   (MALE/FEMALE/MIXED). Default MIXED para jogos legados.
 * @param {number} goalsConceded Gols sofridos pelo time do jogador no jogo
 *   (default 0). Alimenta `goals_conceded` (plano e by_gender) para que o
 *   congelamento de `season_final_standings` não grave sempre 0.
 */
export function updateSeasonParticipation(
  batch: FirestoreSetWriter,
  uid: string,
  seasonId: string,
  result: string,
  conf: GameConfirmation,
  isMvp: boolean,
  groupId?: string | null,
  gameGender?: string,
  goalsConceded = 0
) {
  const partId = `${seasonId}_${uid}`;
  const gender = normalizeGameGender(gameGender);
  const pointsToAdd = result === "WIN" ?
    3 :
    (result === "DRAW" ? 1 : 0);

  // FIX #2525: calcula valores capeados UMA VEZ antes da factory para que
  // tanto o campo plano quanto o mapa by_gender.{gender} usem o mesmo valor
  // sanitizado (piso 0 + teto MAX anti-cheat). Mantém consistência Fase 4b.
  const cappedGoals = clampStat(conf.goals, MAX_GOALS_PER_GAME);
  const cappedAssists = clampStat(conf.assists, MAX_ASSISTS_PER_GAME);
  const safeGoalsConceded =
    Number.isFinite(goalsConceded) && goalsConceded > 0 ?
      Math.round(goalsConceded) : 0;

  // Factory de incrementos — gera instâncias NOVAS de FieldValue a
  // cada chamada para evitar aliasing do mesmo sentinel entre o
  // campo plano (combinado) e o mapa by_gender.{gender} (segmentado).
  const buildStats = (): Record<string, unknown> => {
    const inc = FieldValue.increment;
    return {
      points: inc(pointsToAdd),
      games_played: inc(1),
      wins: inc(result === "WIN" ? 1 : 0),
      draws: inc(result === "DRAW" ? 1 : 0),
      losses: inc(result === "LOSS" ? 1 : 0),
      goals_scored: inc(cappedGoals),
      assists: inc(cappedAssists),
      goals_conceded: inc(safeGoalsConceded),
      mvp_count: inc(isMvp ? 1 : 0),
    };
  };

  const data: Record<string, unknown> = {
    user_id: uid,
    season_id: seasonId,
    ...buildStats(),
    // Visão segmentada: mesmos incrementos sob by_gender.{gender}.
    by_gender: {
      [gender]: buildStats(),
    },
    last_calculated_at: FieldValue.serverTimestamp(),
    // FIX #2648: não incluir created_at — a cada jogo o merge
    // sobrescrevia o timestamp de criação original. A criação
    // inicial é feita por applyVotingXpDelta.
    updated_at: FieldValue.serverTimestamp(),
  };

  if (groupId) {
    // FIX #3879: o doc de participacao e unico por (temporada, usuario)
    // — o campo escalar group_id guardava apenas o ULTIMO grupo jogado,
    // fazendo o usuario sumir do ranking dos demais grupos. Acumulamos
    // todos os grupos em que ele jogou na temporada num array group_ids
    // (via arrayUnion, idempotente) para que o ranking filtrado por grupo
    // (where group_ids array-contains) inclua o usuario em cada grupo.
    // Mantemos group_id escalar por retrocompatibilidade com indices/
    // leitores legados.
    data.group_id = groupId;
    data.group_ids = FieldValue.arrayUnion(groupId);
  }

  batch.set(
    db().collection("season_participation")
      .doc(partId),
    data,
    {merge: true}
  );
}

/**
 * SISTEMA DE LEMBRETES DE JOGOS
 * Futeba dos Parcas
 *
 * Notifica jogadores que ainda nao confirmaram
 * presenca:
 * - 24 horas antes do jogo
 * - 2 horas antes do jogo
 *
 * Recursos:
 * - Anti-spam: nao envia o mesmo lembrete 2x
 * - Ignora jogos cancelados ou finalizados
 * - Timezone: America/Sao_Paulo
 */

import {logger} from "firebase-functions/v2";
import {onSchedule} from "firebase-functions/v2/scheduler";
import {FieldPath, FieldValue, Timestamp} from "firebase-admin/firestore";
import {
  FIRESTORE_PAGINATION_LIMIT,
  FUNCTION_REGION,
} from "./constants";
import {
  sendNotificationToUser,
  sendNotificationToUsers,
  NotificationType,
  saveNotificationToFirestore,
} from "./notifications";
import {
  REMINDER_NOTIFICATIONS,
  GAME_NOTIFICATIONS,
} from "./notifications/notification-messages";
import {
  getNotificationSettings,
  isMuted,
  isGroupMuted,
} from "./notifications/preferences";

import {db} from "./_db";
import {
  acquireSchedulerLock,
  releaseSchedulerLock,
  startSchedulerHeartbeat,
  schedulerLockTtlForTimeout,
  schedulerHeartbeatIntervalForTtl,
} from "./utils/scheduler-lock";

// ==========================================
// CONSTANTES
// ==========================================

// Janelas de tempo para lembretes (ms)
const REMINDER_24H_MS = 24 * 60 * 60 * 1000;
const REMINDER_2H_MS = 2 * 60 * 60 * 1000;
const ONE_HOUR_MS = 60 * 60 * 1000;
const REMINDER_CONFIRMATIONS_PAGE_SIZE = 100;
const REMINDER_MEMBERS_PAGE_SIZE = 100;
const REMINDER_GAMES_WINDOW_QUERY_LIMIT = 5000;

// Tolerancia para a janela de busca.
// #2993: o cron roda a cada 60 min mas o Cloud Scheduler nao garante
// espacamento perfeito (cold start, retry, jitter). Com tolerancia de
// 30 min a janela tem exatamente 60 min e execucoes consecutivas ficam
// adjacentes sem overlap -> um jogo na "costura" entre duas janelas nunca
// e encontrado e o lembrete e perdido. Usamos 40 min (janela de 80 min)
// para garantir overlap suficiente (>= periodo/2 + buffer de jitter).
// A dedup at-most-once (reminder_*_sent, FIX #2501/#2638) torna a
// sobre-cobertura inofensiva: cada lembrete e enviado uma unica vez.
export const WINDOW_TOLERANCE_MS = 40 * 60 * 1000;

// Status de jogos que NAO devem receber
// lembretes
export const EXCLUDED_GAME_STATUSES = [
  "CANCELLED",
  "FINISHED",
  "LIVE",
];

// Status de confirmacao que ja esta OK
// (nao precisa lembrete)
export const CONFIRMED_STATUSES = ["CONFIRMED"];

// Status de confirmacao que devem ser pulados
// (ja confirmou ou ja recusou/cancelou)
export const REMINDER_SKIP_STATUSES = [
  "CONFIRMED",
  "DECLINED",
  "CANCELLED",
] as const;

export const REMINDER_PENDING_STATUSES = [
  "PENDING",
  "WAITLIST",
  "ON_THE_WAY",
  "CHECKED_IN",
] as const;

// ==========================================
// INTERFACES
// ==========================================

export interface GameForReminder {
  id: string;
  dateTime: Timestamp | null;
  date: string | null;
  time: string | null;
  status: string;
  group_id: string | null;
  location_name?: string;
}

interface ConfirmationForReminder {
  id: string;
  user_id: string;
  game_id: string;
  status: string;
  reminder_24h_sent?: boolean;
  reminder_2h_sent?: boolean;
  reminder_1h_sent?: boolean;
}

// ==========================================
// FUNCOES AUXILIARES
// ==========================================

/**
 * Converte data do jogo para Date (UTC).
 *
 * Priority 1: dateTime Timestamp (ja e UTC,
 *   retorna direto sem conversao).
 * Priority 2: date + time strings (BRT),
 *   converte para UTC corretamente.
 *
 * @param {GameForReminder} game - Jogo.
 * @return {Date | null} Data convertida (UTC).
 */
export function getGameDateTime(
  game: GameForReminder
): Date | null {
  if (
    game.dateTime &&
    typeof game.dateTime.toDate === "function"
  ) {
    return game.dateTime.toDate();
  }

  if (game.date) {
    const dateStr = game.date;
    const timeStr = game.time || "20:00";

    const [year, month, day] =
      dateStr.split("-").map(Number);
    const [hour, minute] =
      timeStr.split(":").map(Number);

    if (year && month && day) {
      // Constrói como data BRT (America/Sao_Paulo
      // = UTC-3) e converte para UTC sem double-shift
      const brtDate = new Date(
        year,
        month - 1,
        day,
        hour || 20,
        minute || 0,
        0
      );
      const utcMs =
        brtDate.getTime() + 3 * 60 * 60 * 1000;
      return new Date(utcMs);
    }
  }

  return null;
}

/**
 * Formata a data/hora do jogo para exibicao
 * na notificacao.
 *
 * @param {Date} date - Data do jogo.
 * @return {string} Data formatada.
 */
export function formatGameDateTime(
  date: Date
): string {
  const options: Intl.DateTimeFormatOptions = {
    weekday: "short",
    day: "2-digit",
    month: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "America/Sao_Paulo",
  };

  try {
    return date.toLocaleString("pt-BR", options);
  } catch {
    return date.toISOString();
  }
}

/**
 * Normaliza uma data para a chave calendario em BRT.
 *
 * @param {Date} date Data base.
 * @return {string} Chave yyyy-mm-dd em America/Sao_Paulo.
 */
function toBrtDateKey(date: Date): string {
  return date.toLocaleDateString("en-CA", {
    timeZone: "America/Sao_Paulo",
  });
}

/**
 * Busca jogos que estao na janela de lembrete.
 *
 * @param {number} hoursBeforeGame - Horas antes
 *   do jogo (24, 2 ou 1).
 * @return {Promise<GameForReminder[]>} Jogos
 *   na janela.
 */
export async function fetchGamesInReminderWindow(
  hoursBeforeGame: number
): Promise<GameForReminder[]> {
  const now = new Date();
  const reminderTimeMs = hoursBeforeGame === 24 ?
    REMINDER_24H_MS :
    hoursBeforeGame === 2 ?
      REMINDER_2H_MS :
      hoursBeforeGame * ONE_HOUR_MS;

  // Calcular janela de busca
  // Se o jogo e as 20:00 e queremos lembrar
  // 24h antes, buscamos jogos onde:
  // (gameTime - 24h) esta proximo de "agora"
  // Ou seja: gameTime esta proximo
  // de (agora + 24h)
  const targetTime = new Date(
    now.getTime() + reminderTimeMs
  );
  const windowStart = new Date(
    targetTime.getTime() - WINDOW_TOLERANCE_MS
  );
  const windowEnd = new Date(
    targetTime.getTime() + WINDOW_TOLERANCE_MS
  );

  const hoursLabel = hoursBeforeGame;
  logger.info(
    "[REMINDERS] Buscando jogos na " +
    `janela de ${hoursLabel}h:`
  );
  logger.info(
    `  - Agora: ${now.toISOString()}`
  );
  logger.info(
    "  - Janela: " +
    `${windowStart.toISOString()} ate ` +
    `${windowEnd.toISOString()}`
  );

  // Query: jogos com dateTime na janela e
  // status nao excluido
  // Nota: Firestore nao suporta NOT IN,
  // entao filtramos depois
  const startTs =
    Timestamp.fromDate(
      windowStart
    );
  const endTs =
    Timestamp.fromDate(
      windowEnd
    );
  const gamesSnap = await db()
    .collection("games")
    .where("dateTime", ">=", startTs)
    .where("dateTime", "<=", endTs)
    .limit(REMINDER_GAMES_WINDOW_QUERY_LIMIT)
    .get();

  const games: GameForReminder[] = [];

  for (const doc of gamesSnap.docs) {
    const data = doc.data();
    const status = data.status || "SCHEDULED";

    // Filtrar status excluidos
    if (
      EXCLUDED_GAME_STATUSES.includes(status)
    ) {
      logger.info(
        `  - Jogo ${doc.id} ignorado` +
        ` (status: ${status})`
      );
      continue;
    }

    games.push({
      id: doc.id,
      dateTime: data.dateTime || null,
      date: data.date || null,
      time: data.time || null,
      status: status,
      group_id: data.group_id || null,
      location_name:
        data.location_name ||
        data.locationName ||
        null,
    });
  }

  // Jogos legados sem dateTime devem ser ancorados
  // na data/horario real do jogo, nunca em created_at.
  try {
    const minDate = toBrtDateKey(windowStart);
    const maxDate = toBrtDateKey(windowEnd);
    // A igualdade em `dateTime` combinada com o range em `date` depende de
    // um indice composto e fazia o scheduler registrar FAILED_PRECONDITION
    // quando o indice ainda estava em provisionamento. A janela por `date`
    // ja e pequena (no maximo dois dias); filtramos o legado em memoria para
    // manter o fallback disponivel mesmo durante rollout de indices.
    const legacyDateWindowSnap = await db()
      .collection("games")
      .where("date", ">=", minDate)
      .where("date", "<=", maxDate)
      .limit(REMINDER_GAMES_WINDOW_QUERY_LIMIT)
      .get();

    let legacyWithoutDateTimeCount = 0;
    for (const doc of legacyDateWindowSnap.docs) {
      const data = doc.data();
      if (data.dateTime != null) continue;
      legacyWithoutDateTimeCount += 1;
      const status = data.status || "SCHEDULED";

      if (
        EXCLUDED_GAME_STATUSES.includes(status)
      ) {
        continue;
      }

      const gameDateTime = getGameDateTime({
        id: doc.id,
        dateTime: data.dateTime || null,
        date: data.date || null,
        time: data.time || null,
        status,
        group_id: data.group_id || null,
        location_name:
          data.location_name ||
          data.locationName ||
          null,
      });
      if (!gameDateTime) continue;
      if (
        gameDateTime >= windowStart &&
        gameDateTime <= windowEnd
      ) {
        games.push({
          id: doc.id,
          dateTime: data.dateTime || null,
          date: data.date || null,
          time: data.time || null,
          status: status,
          group_id: data.group_id || null,
          location_name:
            data.location_name ||
            data.locationName ||
            null,
        });
      }
    }

    if (legacyWithoutDateTimeCount > 0) {
      logger.info(
        "[REMINDERS] " +
        `${legacyWithoutDateTimeCount} jogos sem` +
        " dateTime processados via date/time"
      );
    }
  } catch (e) {
    logger.error(
      "[REMINDERS] Erro ao buscar jogos" +
      " sem dateTime:",
      e
    );
  }

  logger.info(
    `[REMINDERS] Encontrados ${games.length}` +
    " jogos elegiveis para lembrete" +
    ` de ${hoursLabel}h`
  );
  return games;
}

/**
 * Busca confirmacoes de um jogo que NAO estao
 * confirmadas e que ainda nao receberam o
 * lembrete especifico.
 *
 * @param {string} gameId - ID do jogo.
 * @param {string} reminderType - Tipo (24h/2h).
 * @return {Promise<ConfirmationForReminder[]>}
 *   Confirmacoes pendentes.
 */
export async function fetchPendingConfirmations(
  gameId: string,
  reminderType: "24h" | "2h" | "1h"
): Promise<ConfirmationForReminder[]> {
  const reminderField =
    reminderType === "24h" ?
      "reminder_24h_sent" :
      reminderType === "2h" ?
        "reminder_2h_sent" :
        "reminder_1h_sent";

  const pending: ConfirmationForReminder[] = [];
  let lastDoc:
    FirebaseFirestore.QueryDocumentSnapshot |
    undefined;

  while (true) {
    // #2994: filtra no servidor apenas os status
    // que ainda podem receber lembrete e pagina
    // por __name__ implícito para evitar .get()
    // irrestrito sobre todas as confirmações do jogo.
    let query: FirebaseFirestore.Query = db()
      .collection("confirmations")
      .where("game_id", "==", gameId)
      .where(
        "status",
        "in",
        [...REMINDER_PENDING_STATUSES]
      )
      .limit(REMINDER_CONFIRMATIONS_PAGE_SIZE);

    if (lastDoc) {
      query = query.startAfter(lastDoc);
    }

    const confirmationsSnap = await query.get();
    if (confirmationsSnap.empty) {
      break;
    }

    for (const doc of confirmationsSnap.docs) {
      const data = doc.data();
      const userId = data.user_id || data.userId;
      const status = data.status || "PENDING";

      // Pular se lembrete ja foi enviado
      if (data[reminderField] === true) {
        logger.info(
          `  - User ${userId} ja recebeu` +
          ` lembrete ${reminderType}`
        );
        continue;
      }

      pending.push({
        id: doc.id,
        user_id: userId,
        game_id: gameId,
        status: status,
        reminder_24h_sent:
          data.reminder_24h_sent || false,
        reminder_2h_sent:
          data.reminder_2h_sent || false,
        reminder_1h_sent:
          data.reminder_1h_sent || false,
      });
    }

    if (
      confirmationsSnap.size <
      REMINDER_CONFIRMATIONS_PAGE_SIZE
    ) {
      break;
    }

    lastDoc =
      confirmationsSnap.docs[
        confirmationsSnap.docs.length - 1
      ];
  }

  return pending;
}

/**
 * Busca membros do grupo que NAO tem
 * confirmacao no jogo. Para jogos de grupo,
 * queremos notificar todos os membros.
 *
 * @param {string} gameId - ID do jogo.
 * @param {string} groupId - ID do grupo.
 * @param {string} reminderType - Tipo (24h/2h).
 * @return {Promise<string[]>} IDs dos membros
 *   sem confirmacao.
 */
export async function fetchGroupMembersWithoutConfirmation(
  gameId: string,
  groupId: string,
  reminderType: "24h" | "2h" | "1h"
): Promise<string[]> {
  const reminderField =
    reminderType === "24h" ?
      "reminder_24h_sent" :
      reminderType === "2h" ?
        "reminder_2h_sent" :
        "reminder_1h_sent";

  const memberIds: string[] = [];
  let lastMemberDoc:
    FirebaseFirestore.QueryDocumentSnapshot |
    undefined;

  while (true) {
    let membersQuery: FirebaseFirestore.Query = db()
      .collection("groups")
      .doc(groupId)
      .collection("members")
      .where(
        "role",
        "in",
        ["MEMBER", "ADMIN", "OWNER"]
      )
      .orderBy(FieldPath.documentId())
      .limit(REMINDER_MEMBERS_PAGE_SIZE);

    if (lastMemberDoc) {
      membersQuery = membersQuery.startAfter(lastMemberDoc);
    }

    const membersSnap = await membersQuery.get();
    if (membersSnap.empty) {
      break;
    }

    for (const doc of membersSnap.docs) {
      const membership = doc.data();
      // Compatibilidade legada deliberadamente fail-closed: membership sem
      // user_id canônico não recebe push até ser migrada. Isso evita que um
      // documento corrompido/herdado por outro UID vire canal de notificação.
      if (
        membership.user_id === doc.id &&
        membership.status === "ACTIVE"
      ) {
        memberIds.push(doc.id);
      } else {
        logger.warn("[REMINDERS] Membership inelegível ignorada", {
          groupId,
          memberId: doc.id,
          status: membership.status ?? null,
        });
      }
    }
    lastMemberDoc =
      membersSnap.docs[membersSnap.docs.length - 1];

    const membersPageSize =
      typeof membersSnap.size === "number" ?
        membersSnap.size :
        membersSnap.docs.length;
    if (membersPageSize < REMINDER_MEMBERS_PAGE_SIZE) {
      break;
    }
  }

  const usersWithConfirmation =
    new Set<string>();
  const usersAlreadyNotified =
    new Set<string>();

  let lastConfirmationDoc:
    FirebaseFirestore.QueryDocumentSnapshot |
    undefined;

  while (true) {
    let confirmationsQuery: FirebaseFirestore.Query = db()
      .collection("confirmations")
      .where("game_id", "==", gameId)
      .orderBy(FieldPath.documentId())
      .limit(FIRESTORE_PAGINATION_LIMIT);

    if (lastConfirmationDoc) {
      confirmationsQuery =
        confirmationsQuery.startAfter(lastConfirmationDoc);
    }

    const confirmationsSnap =
      await confirmationsQuery.get();
    if (confirmationsSnap.empty) {
      break;
    }

    for (const doc of confirmationsSnap.docs) {
      const data = doc.data();
      const userId = data.user_id || data.userId;
      usersWithConfirmation.add(userId);

      if (data[reminderField] === true) {
        usersAlreadyNotified.add(userId);
      }
    }

    lastConfirmationDoc =
      confirmationsSnap.docs[confirmationsSnap.docs.length - 1];
    const confirmationsPageSize =
      typeof confirmationsSnap.size === "number" ?
        confirmationsSnap.size :
        confirmationsSnap.docs.length;
    if (confirmationsPageSize < FIRESTORE_PAGINATION_LIMIT) {
      break;
    }
  }

  // B2: Verificar tambem tracking collection
  // para membros sem confirmacao (evita spam)
  let lastTrackingDoc:
    FirebaseFirestore.QueryDocumentSnapshot |
    undefined;

  while (true) {
    let trackingQuery: FirebaseFirestore.Query = db()
      .collection("reminder_tracking")
      .where("game_id", "==", gameId)
      .where("reminder_type", "==", reminderType)
      .orderBy(FieldPath.documentId())
      .limit(FIRESTORE_PAGINATION_LIMIT);

    if (lastTrackingDoc) {
      trackingQuery = trackingQuery.startAfter(lastTrackingDoc);
    }

    const trackingSnap = await trackingQuery.get();
    if (trackingSnap.empty) {
      break;
    }

    for (const doc of trackingSnap.docs) {
      const data = doc.data();
      const userId = data.user_id || data.userId;
      usersAlreadyNotified.add(userId);
    }

    lastTrackingDoc =
      trackingSnap.docs[trackingSnap.docs.length - 1];
    const trackingPageSize =
      typeof trackingSnap.size === "number" ?
        trackingSnap.size :
        trackingSnap.docs.length;
    if (trackingPageSize < FIRESTORE_PAGINATION_LIMIT) {
      break;
    }
  }

  const membersWithoutConfirmation =
    memberIds.filter(
      (id) =>
        !usersWithConfirmation.has(id) &&
        !usersAlreadyNotified.has(id)
    );

  return membersWithoutConfirmation;
}

/**
 * Envia lembrete para um usuario.
 *
 * @param {string} userId - ID do usuario.
 * @param {GameForReminder} game - Dados do jogo.
 * @param {string} reminderType - Tipo (24h/2h).
 * @return {Promise<boolean>} Se enviou com
 *   sucesso.
 */
/**
 * Verifica preferencias de notificacao do usuario.
 * Falha aberta: se o doc nao existir ou campo
 * ausente, assume que notificacoes estao habilitadas.
 *
 * @param {string} userId - ID do usuario
 * @param {string | null} groupId - ID do grupo (para mute_groups)
 * @return {Promise<boolean>} true se pode enviar
 */
export async function canSendReminderToUser(
  userId: string,
  groupId: string | null
): Promise<boolean> {
  try {
    // FIX #2477: usa o helper canônico único (mesmo de shouldNotifyUser),
    // que lê `notification_settings/{uid}` tolerando snake (web) e camel
    // (android). Antes lia só camelCase — opt-out de lembrete era ignorado
    // para a maioria web (`enableGameReminders` undefined ≠ false).
    const settings = await getNotificationSettings(userId);

    if (!settings.pushEnabled) return false;
    if (!settings.gameReminders) return false;

    if (isMuted(settings)) {
      logger.info(
        `[REMINDERS] Usuario ${userId} silenciado` +
        " ate " + settings.muteUntil?.toISOString()
      );
      return false;
    }

    if (isGroupMuted(settings, groupId)) {
      logger.info(
        `[REMINDERS] Usuario ${userId} silenciou` +
        ` grupo ${groupId}`
      );
      return false;
    }

    return true;
  } catch (e) {
    logger.error(
      "[REMINDERS] Erro ao verificar prefs" +
      ` de ${userId}, fail-closed:`,
      e
    );
    // Ausência de documento é tratada pelo helper como defaults habilitados.
    // Erro real de leitura deve respeitar consentimento e falhar fechado.
    return false;
  }
}

/**
 * Envia lembrete de jogo (24h ou 2h antes) ao usuário.
 * Respeita preferências de notificação e mute_groups.
 *
 * @param {string} userId - destinatário
 * @param {GameForReminder} game - dados do jogo
 * @param {"24h" | "2h" | "1h"} reminderType - janela do lembrete
 * @param {boolean} preferencesAlreadyChecked - evita releitura após claim
 * @return {Promise<boolean>} true se push enviado com sucesso
 */
async function sendReminder(
  userId: string,
  game: GameForReminder,
  reminderType: "24h" | "2h" | "1h",
  preferencesAlreadyChecked = false
): Promise<boolean> {
  // Verificar preferencias do usuario antes de enviar
  const canSend = preferencesAlreadyChecked ||
    await canSendReminderToUser(userId, game.group_id);
  if (!canSend) {
    logger.info(
      "[REMINDERS] Pulando lembrete para" +
      ` ${userId} — preferencias bloqueiam envio`
    );
    return false;
  }

  const gameDateTime = getGameDateTime(game);
  const formattedDate = gameDateTime ?
    formatGameDateTime(gameDateTime) :
    "em breve";
  const locationInfo = game.location_name ?
    ` em ${game.location_name}` :
    "";

  const msg = reminderType === "24h" ?
    REMINDER_NOTIFICATIONS.GAME_24H :
    reminderType === "2h" ?
      REMINDER_NOTIFICATIONS.GAME_2H :
      REMINDER_NOTIFICATIONS.GAME_1H;

  const title = msg.title["pt-BR"]();
  const body = msg.body["pt-BR"]({
    locationInfo,
    formattedDate,
  });

  logger.info(
    "[REMINDERS] Enviando lembrete " +
    `${reminderType} para user ${userId}, ` +
    `jogo ${game.id}`
  );

  try {
    // Salvar notificacao no Firestore
    await saveNotificationToFirestore(userId, {
      userId,
      title,
      body,
      type: NotificationType.GAME_REMINDER,
      gameId: game.id,
      groupId: game.group_id || undefined,
      action: `game_detail/${game.id}`,
    });

    // Enviar push notification
    const sent = await sendNotificationToUser(
      userId,
      {
        title,
        body,
        type: NotificationType.GAME_REMINDER,
        data: {
          gameId: game.id,
          reminderType: reminderType,
          action: `game_detail/${game.id}`,
        },
      }
    );

    return sent;
  } catch (e) {
    logger.error(
      "[REMINDERS] Erro ao enviar " +
      `lembrete para ${userId}:`,
      e
    );
    return false;
  }
}

/**
 * Marca o lembrete como enviado na confirmacao
 * existente. Se a confirmacao nao existe, nao
 * cria documento PENDING (evita inflar analytics
 * com confirmacoes falsas).
 *
 * @param {string} gameId - ID do jogo.
 * @param {string} userId - ID do usuario.
 * @param {string} reminderType - Tipo (24h/2h).
 * @return {Promise<boolean>} True somente para o vencedor do claim.
 */
export async function markReminderSent(
  gameId: string,
  userId: string,
  reminderType: "24h" | "2h" | "1h"
): Promise<boolean> {
  const confirmationId =
    `${gameId}_${userId}`;
  const REMINDER_FIELDS: Record<"24h" | "2h" | "1h", string> = {
    "24h": "reminder_24h_sent",
    "2h": "reminder_2h_sent",
    "1h": "reminder_1h_sent",
  };
  const reminderField = REMINDER_FIELDS[reminderType];

  try {
    const confirmationRef = db()
      .collection("confirmations")
      .doc(confirmationId);
    const trackingId = `${gameId}_${userId}_${reminderType}`;
    const trackingRef = db()
      .collection("reminder_tracking")
      .doc(trackingId);

    return await db().runTransaction(async (tx) => {
      const [confirmationDoc, trackingDoc] = await Promise.all([
        tx.get(confirmationRef),
        tx.get(trackingRef),
      ]);
      if (
        confirmationDoc.data()?.[reminderField] === true ||
        trackingDoc.exists
      ) {
        return false;
      }

      const claimedAt = FieldValue.serverTimestamp();
      if (confirmationDoc.exists) {
        tx.update(confirmationRef, {
          [reminderField]: true,
          [`${reminderField}_at`]: claimedAt,
        });
      } else {
        // Tracking separado evita criar confirmação PENDING falsa. A leitura
        // e criação na mesma transaction transformam o ID determinístico em
        // compare-and-set seguro entre schedulers sobrepostos.
        tx.set(trackingRef, {
          game_id: gameId,
          user_id: userId,
          reminder_type: reminderType,
          status: "CLAIMED",
          claimed_at: claimedAt,
          sent_at: claimedAt,
        });
      }
      return true;
    });
  } catch (e) {
    logger.error(
      "[REMINDERS] Erro ao marcar " +
      `lembrete ${reminderType} ` +
      `para ${userId}:`,
      e
    );
    throw e;
  }
}

/**
/**
 * FIX #2501: envia lembretes em PARALELO (lotes) e marca a idempotência
 * ANTES do envio (claim). Antes era sequencial (risco de timeout em jogos
 * populares) e marcava DEPOIS do envio — um crash entre envio e marcação fazia
 * o retry do scheduler reenviar (push duplicado). Semântica at-most-once:
 * se a marcação falhar, não envia; se enviar e crashar, o marcador já
 * persistiu → não reenvia (preferível perder 1 a duplicar).
 *
 * @param {string[]} userIds - Destinatários.
 * @param {Game} game - Jogo.
 * @param {string} reminderType - Tipo (24h/2h).
 * @return {Promise<number>} Quantos lembretes foram enviados.
 */
export async function dispatchReminders(
  userIds: string[],
  game: GameForReminder,
  reminderType: "24h" | "2h" | "1h",
): Promise<number> {
  const BATCH = 25;
  let sent = 0;
  for (let i = 0; i < userIds.length; i += BATCH) {
    const slice = userIds.slice(i, i + BATCH);
    const results = await Promise.all(
      slice.map(async (userId) => {
        const canSend = await canSendReminderToUser(userId, game.group_id);
        if (!canSend) return false;
        try {
          // Claim idempotente ANTES do envio.
          const claimed = await markReminderSent(
            game.id,
            userId,
            reminderType
          );
          if (!claimed) return false;
        } catch (e) {
          logger.error(
            `[REMINDERS] Falha ao marcar ${userId}, pulando envio:`,
            e
          );
          return false;
        }
        return sendReminder(userId, game, reminderType, true);
      })
    );
    sent += results.filter(Boolean).length;
  }
  return sent;
}

/**
 * Processa lembretes para um tipo especifico
 * (24h ou 2h).
 *
 * @param {string} reminderType - Tipo (24h/2h).
 * @return {Promise<number>} Total de lembretes
 *   enviados.
 */
async function processReminders(
  reminderType: "24h" | "2h" | "1h"
): Promise<number> {
  const HOURS_MAP: Record<"24h" | "2h" | "1h", number> = {
    "24h": 24,
    "2h": 2,
    "1h": 1,
  };
  const hoursBeforeGame = HOURS_MAP[reminderType];
  let totalSent = 0;

  logger.info(
    "\n[REMINDERS] ==========" +
    " Processando lembretes de " +
    `${reminderType} ==========`
  );

  // Buscar jogos na janela de lembrete
  const games =
    await fetchGamesInReminderWindow(
      hoursBeforeGame
    );

  for (const game of games) {
    logger.info(
      "\n[REMINDERS] Processando jogo " +
      `${game.id} (status: ${game.status})`
    );

    // Buscar confirmacoes pendentes
    // (nao confirmadas e nao notificadas)
    const pendingConfirmations =
      await fetchPendingConfirmations(
        game.id,
        reminderType
      );
    const pendingCount =
      pendingConfirmations.length;
    logger.info(
      `  - ${pendingCount}` +
      " confirmacoes pendentes"
    );

    // Processar confirmacoes existentes
    totalSent += await dispatchReminders(
      pendingConfirmations.map((c) => c.user_id),
      game,
      reminderType
    );

    // Para jogos de grupo, tambem notificar
    // membros sem confirmacao
    if (game.group_id) {
      const membersNoConf =
        await fetchGroupMembersWithoutConfirmation(
          game.id,
          game.group_id,
          reminderType
        );
      const membersCount = membersNoConf.length;
      logger.info(
        `  - ${membersCount} membros do` +
        " grupo sem confirmacao"
      );

      totalSent += await dispatchReminders(
        membersNoConf,
        game,
        reminderType
      );
    }
  }

  logger.info(
    "[REMINDERS] Total de lembretes " +
    `${reminderType} enviados: ${totalSent}`
  );
  return totalSent;
}

// ==========================================
// CLOUD FUNCTION - SCHEDULED
// ==========================================

/**
 * Funcao agendada que roda a cada hora para
 * verificar jogos proximos e enviar lembretes
 * para jogadores que nao confirmaram presenca.
 *
 * Janelas de lembrete:
 * - 24 horas antes do jogo
 * - 2 horas antes do jogo
 *
 * Anti-spam:
 * - Cada tipo de lembrete so e enviado uma
 *   vez por usuario/jogo
 * - Marcado via campos reminder_24h_sent e
 *   reminder_2h_sent na confirmacao
 */
export const checkGameReminders = onSchedule(
  {
    schedule: "every 1 hours",
    timeZone: "America/Sao_Paulo",
    region: FUNCTION_REGION,
    retryCount: 3,
    memory: "256MiB",
  },
  async () => {
    logger.info(
      "\n========================================"
    );
    logger.info(
      "[REMINDERS] Iniciando verificacao" +
      " de lembretes de jogos"
    );
    const ts = new Date().toISOString();
    logger.info(
      `[REMINDERS] Timestamp: ${ts}`
    );
    logger.info(
      "========================================\n"
    );

    try {
      // Processar lembretes de 24h
      const sent24h =
        await processReminders("24h");

      // Processar lembretes de 2h
      const sent2h =
        await processReminders("2h");

      // Processar lembretes de 1h
      const sent1h =
        await processReminders("1h");

      const total = sent24h + sent2h + sent1h;
      logger.info(
        "\n========================================"
      );
      logger.info(
        "[REMINDERS] Concluido! " +
        `Total enviados: ${total}`
      );
      logger.info(
        `  - Lembretes 24h: ${sent24h}`
      );
      logger.info(
        `  - Lembretes 2h: ${sent2h}`
      );
      logger.info(
        `  - Lembretes 1h: ${sent1h}`
      );
      logger.info(
        "========================================\n"
      );
    } catch (error) {
      logger.error(
        "[REMINDERS] Erro fatal ao " +
        "processar lembretes:",
        error
      );
      // Re-throw para acionar retry
      throw error;
    }
  }
);

/**
 * Funcao manual para testar o sistema de
 * lembretes. Pode ser chamada via console do
 * Firebase ou Cloud Functions Shell.
 */
export const testGameReminders = onSchedule(
  {
    // Nunca executa automaticamente
    // (1 de janeiro a meia-noite)
    schedule: "0 0 1 1 *",
    timeZone: "America/Sao_Paulo",
    region: FUNCTION_REGION,
    memory: "256MiB",
  },
  async () => {
    logger.info(
      "[REMINDERS TEST] Executando teste" +
      " manual de lembretes..."
    );

    // Simular verificacao com logs detalhados
    const now = new Date();
    logger.info(
      "[REMINDERS TEST] Hora atual: " +
      `${now.toISOString()}`
    );

    // Buscar proximos jogos para debug
    const upcomingGamesSnap = await db()
      .collection("games")
      .where(
        "status",
        "in",
        ["SCHEDULED", "CONFIRMED"]
      )
      .orderBy("dateTime", "asc")
      .limit(10)
      .get();

    const count = upcomingGamesSnap.size;
    logger.info(
      "[REMINDERS TEST] Proximos " +
      `${count} jogos:`
    );
    for (const doc of upcomingGamesSnap.docs) {
      const data = doc.data();
      const dateTime =
        data.dateTime?.toDate?.() || "N/A";
      logger.info(
        `  - ${doc.id}: ${data.status}` +
        ` @ ${dateTime}`
      );
    }

    // Executar processamento real
    await processReminders("24h");
    await processReminders("2h");
    await processReminders("1h");

    logger.info(
      "[REMINDERS TEST] Teste concluido!"
    );
  }
);

// ==========================================
// AUTO-CANCEL POR BAIXO QUÓRUM
// ==========================================

const AUTO_CANCEL_WINDOW_MS = 2 * 60 * 60 * 1000;
const AUTO_CANCEL_MIN_PLAYERS = 6;

// FIX #3968: hardening da varredura (último cron da família que ainda não
// tinha recebido o tratamento dos irmãos #3831/#3941/#3952). Antes a query
// era .get() irrestrito sobre TODOS os jogos CONFIRMED da janela de 2h,
// rodando em timeout herdado de 120s com processamento serial N+1 — na
// saturação do pico a função era morta no meio do laço, a cauda da janela
// nunca era avaliada e o "jogo fantasma" permanecia CONFIRMED (caindo no
// rateio mensal com included:true — ver cashbox/monthly.ts).

/**
 * Página da varredura de jogos CONFIRMED na janela de 2h.
 * O cursor via startAfter(lastProcessedDoc) garante que execuções
 * consecutivas (a cada 30 min) AVANCEM a cauda em vez de reprocessar
 * só a cabeça. Mesmo padrão de cleanupExpiredGroupWallMediaDrafts
 * (groups/wall-media-pipeline.ts) e cleanupExpiredInvites (#3831).
 */
const AUTO_CANCEL_PAGE_SIZE = 100;

/**
 * Teto defensativo de jogos avaliados por execução. Evita laço infinito
 * caso o cursor não progrida (índice em provisionamento / bug) e limita
 * o blast radius de uma única rodada sob saturação extrema.
 */
const AUTO_CANCEL_MAX_GAMES_PER_RUN = 500;

/**
 * Orçamento de tempo por execução (ms). Deixa ~60s de margem frente aos
 * 300s declarados abaixo (lock acquire/release + commit final + métricas),
 * no mesmo molde do janitor de wall-media (240s/300s). Checado no topo de
 * cada página E antes de cada doc — um cancelamento com muitas
 * confirmações consome 1–3s, então checar só no topo da página pode
 * estourar o deadline no meio dela.
 */
const AUTO_CANCEL_TIME_BUDGET_MS = 240_000;

/**
 * Tamanho do lote de escritas de notificação (saveNotificationToFirestore)
 * disparadas em paralelo. Antes era um `for` serial N+1 (1 write por
 * confirmado) — mesmo defeito do #3941. Mesmo BATCH do dispatchReminders.
 */
const AUTO_CANCEL_NOTIF_BATCH = 25;

/** Resultado do processamento de um único jogo candidato. */
type AutoCancelGameResult =
  | { kind: "cancelled" }
  | { kind: "skipped" }
  | { kind: "failed"; error: unknown };

/**
 * Tenta cancelar um único jogo por baixo quórum dentro de uma transação
 * idempotente (re-checa status/auto_cancelled e reconta confirmações).
 *
 * FIX #3968: isola falhas a ESTE jogo — uma exceção (transação, FCM ou
 * escrita de notificação) não aborta mais o lote inteiro; o jogo falho é
 * contabilizado como failure e retomado na próxima execução. Espelha o
 * per-doc try/catch do processNotificationBatch (#3941 F5).
 *
 * @param {FirebaseFirestore.QueryDocumentSnapshot} gameDoc Snapshot do
 *   jogo candidato (já filtrado por status=CONFIRMED na query externa).
 * @return {Promise<AutoCancelGameResult>} Resultado do processamento.
 */
async function processLowQuorumGame(
  gameDoc: FirebaseFirestore.QueryDocumentSnapshot
): Promise<AutoCancelGameResult> {
  const gameId = gameDoc.id;
  try {
    const cancellation = await db()
      .runTransaction(async (tx) => {
        const currentGameSnap =
          await tx.get(gameDoc.ref);

        if (!currentGameSnap.exists) {
          return null;
        }

        const currentGameData =
          currentGameSnap.data();
        if (!currentGameData) {
          return null;
        }
        // Re-chequa dentro da tx: o status pode ter mudado entre a
        // query paginada e o claim (TOCTOU), e auto_cancelled evita
        // duplo cancelamento em rodadas sobrepostas.
        if (
          currentGameData.status !== "CONFIRMED" ||
          currentGameData.auto_cancelled === true
        ) {
          return null;
        }

        // FIX #4133 (critério #1786): opt-out por jogo. O organizador pode
        // desativar o auto-cancel com auto_cancel_enabled: false.
        if (currentGameData.auto_cancel_enabled === false) {
          logger.info(
            `[AUTO_CANCEL] Jogo ${gameId}: opt-out ` +
            "(auto_cancel_enabled=false) — cancelamento ignorado"
          );
          return null;
        }

        // FIX #4133: quórum efetivo = min(min_players, max_players). Antes
        // o default 6 combinado com max_players 2-5 cancelava jogos CHEIOS
        // (nenhum cliente escreve min_players no create).
        const configuredMin =
          currentGameData.min_players || AUTO_CANCEL_MIN_PLAYERS;
        const maxPlayers = currentGameData.max_players;
        const minPlayers =
          typeof maxPlayers === "number" && maxPlayers > 0 ?
            Math.min(configuredMin, maxPlayers) :
            configuredMin;
        const confirmationsQuery = db()
          .collection("confirmations")
          .where("game_id", "==", gameId)
          .where("status", "==", "CONFIRMED");
        const confirmationsSnap =
          await tx.get(confirmationsQuery);
        const confirmedCount =
          confirmationsSnap.size;

        logger.info(
          `[AUTO_CANCEL] Jogo ${gameId}: ` +
          `${confirmedCount}/${minPlayers} ` +
          "jogadores confirmados"
        );

        if (confirmedCount >= minPlayers) {
          return null;
        }

        tx.update(gameDoc.ref, {
          status: "CANCELLED",
          auto_cancelled: true,
          cancel_reason: "Baixo quórum",
          cancelled_by: "system",
          updated_at:
            FieldValue
              .serverTimestamp(),
        });

        return {
          gameData: currentGameData,
          confirmedCount,
          minPlayers,
          confirmedUserIds:
            confirmationsSnap.docs.map((d) => {
              const data = d.data();
              return data.user_id || data.userId;
            }).filter(Boolean) as string[],
        };
      });

    if (!cancellation) {
      return {kind: "skipped"};
    }

    // FIX #4133 (critério #1786): log de auditoria do cancelamento.
    try {
      await db().collection("audit_logs").add({
        action: "AUTO_CANCEL_LOW_QUORUM",
        target_id: gameId,
        performed_by: "system",
        performed_at: FieldValue.serverTimestamp(),
        reason: "LOW_QUORUM",
        confirmed_count: cancellation.confirmedCount,
        min_players: cancellation.minPlayers,
        previous_status:
          cancellation.gameData?.status || null,
      });
    } catch (auditError) {
      logger.warn(
        `[AUTO_CANCEL] Falha ao gravar audit_logs para ${gameId}`,
        auditError
      );
    }

    // FIX #4133 (critério #1786): avisar a waitlist. Antes o cancelamento
    // deixava entradas WAITING/NOTIFIED órfãs num jogo CANCELLED (sem
    // driver: onGameVacancy não roda e processExpiredWaitlistEntries só
    // processa NOTIFIED expirado, sem re-checar o status do jogo).
    try {
      const waitlistSnap = await db()
        .collection("games")
        .doc(gameId)
        .collection("waitlist")
        .where("status", "in", ["WAITING", "NOTIFIED"])
        .limit(100)
        .get();
      const waitlistEntries = waitlistSnap.docs;
      if (waitlistEntries.length > 0) {
        const expireBatch = db().batch();
        const waitlistUserIds: string[] = [];
        for (const entry of waitlistEntries) {
          expireBatch.update(entry.ref, {
            status: "EXPIRED",
            expired_at: FieldValue.serverTimestamp(),
            expired_reason: "game_cancelled",
          });
          const entryData = entry.data();
          if (entryData.user_id) {
            waitlistUserIds.push(
              entryData.user_id as string
            );
          }
        }
        await expireBatch.commit();

        const wlGameName =
          cancellation.gameData.location_name ||
          cancellation.gameData.field_name ||
          "o jogo";
        if (waitlistUserIds.length > 0) {
          await sendNotificationToUsers(
            waitlistUserIds,
            {
              title:
                GAME_NOTIFICATIONS.GAME_CANCELLED.title["pt-BR"](),
              body:
                `${wlGameName} (${cancellation.gameData.date || ""}) ` +
                "foi cancelado automaticamente por baixo quórum. " +
                "Você estava na fila de espera.",
              type: NotificationType.GAME_CANCELLED,
              data: {
                gameId: gameId,
                reason: "low_quorum_waitlist",
              },
            }
          );
          for (const uid of waitlistUserIds) {
            await saveNotificationToFirestore(uid, {
              userId: uid,
              title:
                GAME_NOTIFICATIONS.GAME_CANCELLED.title["pt-BR"](),
              body:
                `${wlGameName} foi cancelado automaticamente ` +
                "por baixo quórum. Você estava na fila de espera.",
              type: NotificationType.GAME_CANCELLED,
              gameId: gameId,
              action: "game_detail/" + gameId,
            });
          }
        }
        logger.info(
          `[AUTO_CANCEL] Waitlist de ${gameId}: ` +
          `${waitlistEntries.length} entrada(s) expirada(s)`
        );
      }
    } catch (waitlistError) {
      logger.warn(
        `[AUTO_CANCEL] Falha ao expirar waitlist de ${gameId}`,
        waitlistError
      );
    }

    // Notifica confirmados (push + persistência). FIX #3968: escritas
    // serializadas N+1 trocadas por lotes paralelos (mesmo remédio do
    // #3941) — antes um `for` com saveNotificationToFirestore por usuário
    // consumia boa parte do orçamento só na persistência.
    if (cancellation.confirmedUserIds.length > 0) {
      const gameName =
        cancellation.gameData.location_name ||
        cancellation.gameData.field_name ||
        "o jogo";
      const gameDate =
        cancellation.gameData.date || "";

      await sendNotificationToUsers(
        cancellation.confirmedUserIds,
        {
          title: GAME_NOTIFICATIONS.GAME_CANCELLED.title["pt-BR"](),
          body:
            `${gameName} (${gameDate}) ` +
            "foi cancelado " +
            "automaticamente por " +
            "baixo quórum " +
            `(${cancellation.confirmedCount}/` +
            `${cancellation.minPlayers} jogadores).`,
          type:
            NotificationType.GAME_CANCELLED,
          data: {
            gameId: gameId,
            reason: "low_quorum",
          },
        },
        // FIX #4135: respeitar mute_groups do grupo do jogo.
        (cancellation.gameData.group_id as string | undefined) ||
          undefined
      );

      for (
        let i = 0;
        i < cancellation.confirmedUserIds.length;
        i += AUTO_CANCEL_NOTIF_BATCH
      ) {
        const slice =
          cancellation.confirmedUserIds.slice(
            i,
            i + AUTO_CANCEL_NOTIF_BATCH
          );
        await Promise.all(
          slice.map((uid) =>
            saveNotificationToFirestore(
              uid,
              {
                userId: uid,
                title: GAME_NOTIFICATIONS.GAME_CANCELLED.title["pt-BR"](),
                body:
                  `${gameName} (${gameDate}) ` +
                  "foi cancelado " +
                  "automaticamente por " +
                  "baixo quórum.",
                type:
                  NotificationType.GAME_CANCELLED,
                gameId: gameId,
                action:
                  "game_detail/" + gameId,
              }
            )
          )
        );
      }
    }

    logger.info(
      `[AUTO_CANCEL] Jogo ${gameId} ` +
      "cancelado por baixo quórum"
    );
    return {kind: "cancelled"};
  } catch (error) {
    // Isola a falha a este jogo: loga, contabiliza e segue para o próximo.
    // O jogo permanece CONFIRMED e é reavaliado na próxima rodada (a
    // transação é idempotente via re-checagem de status/auto_cancelled).
    logger.error(
      `[AUTO_CANCEL] Erro ao processar jogo ${gameId}:`,
      error
    );
    return {kind: "failed", error};
  }
}

/**
 * Funcao agendada que roda a cada 30 minutos
 * para cancelar automaticamente jogos com
 * poucos jogadores confirmados dentro de 2h.
 *
 * Issue #1786: Cancelamento automático por
 * baixo quórum. Issue #3968: varredura paginada
 * com cursor + orçamento de tempo + try/catch
 * por doc (irmão de #3831/#3941/#3952).
 */
export const autoCancelLowQuorum = onSchedule(
  {
    schedule: "every 30 minutes",
    timeZone: "America/Sao_Paulo",
    region: FUNCTION_REGION,
    retryCount: 3,
    // FIX #3968: antes herdava timeoutSeconds:120 do setGlobalOptions e
    // declarava memory:"256MiB" (ABAIXO do default global de 512MiB) —
    // justamente na função que fazia o fetch ilimitado. Alinhado aos
    // crons de varredura comparáveis: cleanupExpiredInvites (#3831) e o
    // janitor de wall-media, ambos 300s/512MiB.
    timeoutSeconds: 300,
    memory: "512MiB",
  },
  async () => {
    const lockId = "auto_cancel_low_quorum";
    // Issue #3974 Defeito B: TTL derivado do timeoutSeconds (300s), não
    // mais a constante global de 45s do #3967. Antes o lock expirava
    // ~6× durante uma execução normal (300s/45s); agora TTL = 600s
    // (> timeout) garante que só expira se o holder morrer de forma
    // dura por mais que o dobro do timeout máximo.
    const lockTtlMs = schedulerLockTtlForTimeout(300);
    const lockAcquired = await acquireSchedulerLock(
      lockId,
      lockTtlMs
    );
    if (!lockAcquired) {
      logger.warn(
        "[AUTO_CANCEL] Execucao concorrente detectada; pulando esta rodada"
      );
      return;
    }

    // Issue #3967: heartbeat periódico prova que este holder está vivo.
    // Sem isso, uma morte dura (OOM / wall-clock timeout / kill do
    // Cloud Run gen2) não roda o finally e o lock fica congelado em
    // "running" por todo o TTL, engolindo as 3 retries do Scheduler.
    //
    // Issue #3974 Defeito A: o intervalo agora deriva do TTL (não mais
    // fixo em 15s) e o caller CHECA heartbeat.isLost() no loop
    // principal — antes o retorno boolean do heartbeat era descartado,
    // permitindo writes após perder o lock para uma retry.
    const heartbeat = startSchedulerHeartbeat(
      lockId,
      lockAcquired,
      schedulerHeartbeatIntervalForTtl(lockTtlMs)
    );

    let lockStatus: "completed" | "failed" = "failed";

    logger.info(
      "\n====================================" +
      "===="
    );
    logger.info(
      "[AUTO_CANCEL] Verificando jogos " +
      "com baixo quórum"
    );
    const ts = new Date().toISOString();
    logger.info(
      `[AUTO_CANCEL] Timestamp: ${ts}`
    );
    logger.info(
      "====================================" +
      "====\n"
    );

    // Contadores de varredura (#3968): sinalizam saturação quando a janela
    // de 2h não é drenada dentro do orçamento. Hoje não existia nenhuma
    // métrica — o log final só dizia "N cancelados".
    let scanned = 0;
    let cancelledCount = 0;
    let skippedCount = 0;
    let failureCount = 0;
    let drained = false;
    const deadline = Date.now() + AUTO_CANCEL_TIME_BUDGET_MS;

    try {
      const now = new Date();
      const windowEnd = new Date(
        now.getTime() + AUTO_CANCEL_WINDOW_MS
      );

      const nowTs =
        Timestamp.fromDate(now);
      const endTs =
        Timestamp.fromDate(
          windowEnd
        );

      // FIX #3968: cursor paginado. O Firestore já ordena implicitamente
      // por dateTime (filtro de desigualdade), mas declaramos orderBy
      // explicitamente para (a) suportar startAfter(lastDoc) com
      // tie-break por __name__ e (b) tornar a ordem determinística entre
      // execuções. Assim a cauda avança a cada tick de 30 min.
      let cursor: FirebaseFirestore.QueryDocumentSnapshot | null = null;

      while (
        scanned < AUTO_CANCEL_MAX_GAMES_PER_RUN &&
        Date.now() < deadline
      ) {
        // Issue #3974 Defeito A: aborta se o lock foi tomado por outra
        // instância (execução overrunning o TTL + retry entrou, ou
        // takeover stale). Não re-throw: o novo owner já está rodando,
        // uma retry extra só competiria com ele. O finally ainda roda
        // (stop do heartbeat + release pulado, pois não somos mais owner).
        if (heartbeat.isLost()) {
          logger.error(
            "[AUTO_CANCEL] Scheduler lock perdido durante execucao; " +
            "abortando para evitar writes conflitantes"
          );
          return;
        }

        let query: FirebaseFirestore.Query = db()
          .collection("games")
          .where("status", "==", "CONFIRMED")
          .where("dateTime", ">=", nowTs)
          .where("dateTime", "<=", endTs)
          .orderBy("dateTime", "asc")
          .limit(AUTO_CANCEL_PAGE_SIZE);

        if (cursor) {
          query = query.startAfter(cursor);
        }

        const gamesSnap = await query.get();

        if (gamesSnap.size === 0) {
          drained = true;
          break;
        }

        scanned += gamesSnap.size;

        logger.info(
          `[AUTO_CANCEL] Página com ${gamesSnap.size} ` +
          `jogos (total escaneado: ${scanned})`
        );

        // Cursor = último doc PROCESSADO (não o último da página): se o
        // orçamento estourar no meio da página, os jogos não-processados
        // são retomados na próxima execução via startAfter, em vez de
        // pulados silenciosamente.
        let lastProcessed:
          | FirebaseFirestore.QueryDocumentSnapshot
          | null = null;
        let budgetHitMidPage = false;

        for (const gameDoc of gamesSnap.docs) {
          // Orçamento checado por doc (não só por página): um
          // cancelamento com muitas confirmações consome 1–3s; checar
          // só no topo da página pode estourar o deadline no meio dela.
          if (Date.now() >= deadline) {
            budgetHitMidPage = true;
            break;
          }

          // Issue #3974 Defeito A: checa lock perdido por doc também —
          // cada cancelamento envia notificações, então quanto menor a
          // janela após perder o lock, menos notificações duplicadas o
          // novo owner causará.
          if (heartbeat.isLost()) {
            logger.error(
              "[AUTO_CANCEL] Scheduler lock perdido durante a pagina; " +
              "abortando processamento de jogos restantes"
            );
            return;
          }

          const result = await processLowQuorumGame(gameDoc);
          lastProcessed = gameDoc;

          if (result.kind === "cancelled") {
            cancelledCount++;
          } else if (result.kind === "skipped") {
            skippedCount++;
          } else {
            failureCount++;
          }
        }

        cursor = lastProcessed;

        // Drenou a janela: última página parcial (e totalmente processada).
        if (!budgetHitMidPage && gamesSnap.size < AUTO_CANCEL_PAGE_SIZE) {
          drained = true;
          break;
        }
        // Orçamento estourado ou cursor não progrediu: encerra para
        // deixar margem segura ao timeout do runtime.
        if (budgetHitMidPage || !cursor) {
          break;
        }
      }

      const backlogPossible = !drained &&
        (scanned > 0 || Date.now() >= deadline);

      logger.info(
        "\n====================================" +
        "===="
      );
      logger.info(
        "[AUTO_CANCEL] Concluído! " +
        `${cancelledCount} jogo(s) cancelado(s)`
      );
      logger.info(
        "  - Escaneados: " + `${scanned}` +
        " | Cancelados: " + `${cancelledCount}` +
        " | Pulados: " + `${skippedCount}` +
        " | Falhas: " + `${failureCount}`
      );
      if (backlogPossible) {
        // Sinal de saturação: a janela de 2h não foi totalmente drenada
        // nesta execução. A cauda é retomada no próximo tick (30 min),
        // mas avisos repetidos indicam que o pico está batendo no
        // orçamento — sina de alertar para revisar pageSize/budget.
        logger.warn(
          "[AUTO_CANCEL] Possível backlog: a janela de 2h não foi " +
          "totalmente drenada nesta execução (" +
          `${scanned} escaneados). A cauda será retomada no próximo ` +
          "tick (30 min)."
        );
      }
      logger.info(
        "====================================" +
        "====\n"
      );
      lockStatus = "completed";
    } catch (error) {
      logger.error(
        "[AUTO_CANCEL] Erro fatal:",
        error
      );
      throw error;
    } finally {
      // Issue #3967: interrompe o heartbeat antes de liberar o lock,
      // evitando heartbeats fantasmas após release.
      heartbeat.stop();
      // Issue #3974 Defeito A: se o lock foi perdido (outro owner
      // tomou), releaseSchedulerLock seria rejeitado (owner divergente)
      // e só geraria ruído em log — o novo owner cuida da liberação.
      if (heartbeat.isLost()) {
        logger.warn(
          "[AUTO_CANCEL] Pulando release do lock: owner divergente " +
          "(lock foi tomado durante a execucao)"
        );
      } else {
        try {
          await releaseSchedulerLock(
            lockId,
            lockAcquired,
            lockStatus
          );
        } catch (lockError) {
          logger.warn(
            "[AUTO_CANCEL] Falha ao liberar scheduler lock:",
            lockError
          );
        }
      }
    }
  }
);

// ==========================================
// WAITLIST EXPIRED ENTRIES PROCESSING
// ==========================================

/**
 * Página da varredura de entradas waitlist NOTIFIED expiradas.
 * Cursor via startAfter(lastDoc) garante que execuções consecutivas
 * (a cada 5 min) AVANCEM a cauda em vez de reler as mesmas 500 entradas
 * — bug original (#4012) que causou starvation permanente da fila.
 */
const WAITLIST_PAGE_SIZE = 100;

/**
 * Teto defensativo de entradas processadas por execução.
 */
const WAITLIST_MAX_PER_RUN = 500;

/**
 * Orçamento de tempo por execução (ms). Deixa ~60s de margem frente aos
 * 300s declarados abaixo, mesmo molde do autoCancelLowQuorum.
 */
const WAITLIST_TIME_BUDGET_MS = 240_000;

/**
 * Funcao agendada que roda a cada 5 minutos
 * para processar entradas expiradas na lista
 * de espera.
 *
 * Quando um jogador e notificado sobre uma
 * vaga, ele tem 30 minutos para responder.
 * Se nao responder, a entrada expira e o
 * proximo jogador na fila e notificado.
 *
 * Fix #4012: READ_AFTER_WRITE corrigido (reads antes de writes na
 * transacao), hardening completo (lock, paginacao, error tracking,
 * timeout) alinhado ao padrao do autoCancelLowQuorum.
 */
export const processExpiredWaitlistEntries =
  onSchedule(
    {
      schedule: "every 5 minutes",
      timeZone: "America/Sao_Paulo",
      region: FUNCTION_REGION,
      retryCount: 3,
      timeoutSeconds: 300,
      memory: "512MiB",
    },
    async () => {
      const lockId = "waitlist_expired_entries";
      const lockTtlMs = schedulerLockTtlForTimeout(300);
      const lockAcquired = await acquireSchedulerLock(
        lockId,
        lockTtlMs
      );
      if (!lockAcquired) {
        logger.warn(
          "[WAITLIST] Execucao concorrente detectada; pulando esta rodada"
        );
        return;
      }

      const heartbeat = startSchedulerHeartbeat(
        lockId,
        lockAcquired,
        schedulerHeartbeatIntervalForTtl(lockTtlMs)
      );

      let lockStatus: "completed" | "failed" = "failed";

      logger.info(
        "\n====================================" +
        "===="
      );
      logger.info(
        "[WAITLIST] Processando entradas" +
        " expiradas da lista de espera"
      );
      const ts = new Date().toISOString();
      logger.info(
        `[WAITLIST] Timestamp: ${ts}`
      );
      logger.info(
        "====================================" +
        "====\n"
      );

      let expiredCount = 0;
      let promotedCount = 0;
      let failureCount = 0;
      let scanned = 0;
      let drained = false;
      const deadline = Date.now() + WAITLIST_TIME_BUDGET_MS;

      try {
        const nowTs =
          Timestamp.fromDate(new Date());

        // FIX #4012: cursor paginado com orderBy explicito. Antes a query
        // era limit(500) sem orderBy nem startAfter — como nenhuma entrada
        // jamais saia de NOTIFIED (o bug primario), o conjunto crescia
        // monotonicamente e as 500 mais antigas eram re-ler eternamente,
        // causando starvation das mais novas.
        let cursor: FirebaseFirestore.QueryDocumentSnapshot | null = null;

        while (
          scanned < WAITLIST_MAX_PER_RUN &&
          Date.now() < deadline
        ) {
          if (heartbeat.isLost()) {
            logger.error(
              "[WAITLIST] Scheduler lock perdido durante execucao; " +
              "abortando para evitar writes conflitantes"
            );
            return;
          }

          let query: FirebaseFirestore.Query = db()
            .collectionGroup("waitlist")
            .where("status", "==", "NOTIFIED")
            .where(
              "response_deadline",
              "<=",
              nowTs
            )
            .orderBy("response_deadline", "asc")
            .limit(WAITLIST_PAGE_SIZE);

          if (cursor) {
            query = query.startAfter(cursor);
          }

          const waitlistQuery = await query.get();

          if (waitlistQuery.size === 0) {
            drained = true;
            break;
          }

          scanned += waitlistQuery.size;

          logger.info(
            "[WAITLIST] Pagina com " +
            `${waitlistQuery.size} entradas ` +
            `(total escaneado: ${scanned})`
          );

          let lastProcessed:
            | FirebaseFirestore.QueryDocumentSnapshot
            | null = null;
          let budgetHitMidPage = false;

          for (const doc of waitlistQuery.docs) {
            if (Date.now() >= deadline) {
              budgetHitMidPage = true;
              break;
            }

            if (heartbeat.isLost()) {
              logger.error(
                "[WAITLIST] Scheduler lock perdido durante a pagina; " +
                "abortando processamento de entradas restantes"
              );
              return;
            }

            const data = doc.data();
            const gameId = data.game_id;
            const userId = data.user_id;

            logger.info(
              "[WAITLIST] Processando " +
              `entrada expirada: ${doc.id}` +
              ` (game: ${gameId},` +
              ` user: ${userId})`
            );
            try {
              let nextUserId: string | undefined;
              let nextUserName: string | undefined;
              let hasNext = false;

              // FIX #4012: TODAS as leituras devem vir ANTES de qualquer
              // escrita dentro de uma transacao Firestore. Antes o
              // tx.update(doc.ref, {status: "EXPIRED"}) vinha ANTES do
              // tx.get(nextQuery), violando o contrato read-before-write
              // do SDK e lancando erro em 100% das entradas processadas.
              // O erro era engolido pelo catch interno, fazendo o cron
              // reportar verde enquanto a fila morria em silencio.
              const didExpire = await db().runTransaction(async (tx) => {
                // ---- FASE DE LEITURA (todos os get() antes de qualquer escrita) ----
                const freshEntrySnap = await tx.get(doc.ref);
                if (!freshEntrySnap.exists) return false;
                const freshData = freshEntrySnap.data();
                if (freshData?.status !== "NOTIFIED") return false;

                // FIX #4134: LER O JOGO antes de promover/notificar. Antes o
                // cron convocava a fila inteira para jogo cancelado, cheio ou
                // já iniciado (onGameVacancy tem o gate; o cron não).
                // A entrada expirada continua sendo marcada EXPIRED
                // (idempotência: não volta a ser reescaneada toda rodada);
                // só a PROMOÇÃO depende do jogo estar aberto com vaga.
                const gameSnap = await tx.get(
                  db().collection("games").doc(gameId)
                );
                const gameData = gameSnap.exists ? gameSnap.data() : null;
                const gameStatus = gameData?.status;
                const maxPlayers =
                  typeof gameData?.max_players === "number" ?
                    gameData.max_players :
                    14;
                let confirmedCount = 0;
                if (gameStatus === "SCHEDULED" || gameStatus === "CONFIRMED") {
                  const confirmationsSnap = await tx.get(
                    db()
                      .collection("confirmations")
                      .where("game_id", "==", gameId)
                      .where("status", "==", "CONFIRMED")
                  );
                  confirmedCount = confirmationsSnap.size;
                }
                const canSummon =
                  (gameStatus === "SCHEDULED" ||
                    gameStatus === "CONFIRMED") &&
                  confirmedCount < maxPlayers;

                // Ler proxima entrada WAITING antes de qualquer write
                const nextQuery = await tx.get(
                  db()
                    .collection("games")
                    .doc(gameId)
                    .collection("waitlist")
                    .where("status", "==", "WAITING")
                    .orderBy("queue_position", "asc")
                    .limit(1)
                );

                // ---- FASE DE ESCRITA ----
                tx.update(doc.ref, {
                  status: "EXPIRED",
                  expired_at: FieldValue.serverTimestamp(),
                });

                if (
                  !nextQuery.empty &&
                  canSummon
                ) {
                  const nextEntry = nextQuery.docs[0];
                  const nextData = nextEntry.data();
                  const newDeadline = Timestamp.fromDate(
                    new Date(Date.now() + 30 * 60 * 1000)
                  );

                  tx.update(nextEntry.ref, {
                    status: "NOTIFIED",
                    notified_at: FieldValue.serverTimestamp(),
                    response_deadline: newDeadline,
                  });

                  nextUserId = nextData.user_id;
                  nextUserName = nextData.user_name || "Jogador";
                  hasNext = true;
                }
                return true;
              });

              lastProcessed = doc;

              // FIX #4012: so contar expired se a transacao de fato
              // marcou EXPIRED (retornou true). Antes o increment era
              // cego apos o await.
              if (didExpire) {
                expiredCount++;
              }

              // Send notification OUTSIDE the transaction.
              // FIX #4087: persistir ANTES de enviar o push e NÃO reverter a
              // promoção em falha. O FIX #4043 revertia apenas B para WAITING
              // — mas o push já podia ter sido entregue (vaga órfã: A EXPIRED,
              // B WAITING e nenhum driver re-promove). Agora falha de entrega é
              // falha de *entrega*, não de *estado*: o response_deadline de
              // 30 min expira B e o próprio cron promove o próximo no run
              // seguinte — a máquina de estados se auto-recupera sem vaga órfã.
              if (hasNext && nextUserId) {
                const action = `game_detail/${gameId}`;
                let deliverable = true;

                // (1) Persistir a notificação in-app primeiro.
                try {
                  await saveNotificationToFirestore(nextUserId, {
                    userId: nextUserId,
                    title: REMINDER_NOTIFICATIONS.WAITLIST_SUMMON_FIRESTORE.title["pt-BR"](),
                    body: REMINDER_NOTIFICATIONS.WAITLIST_SUMMON_FIRESTORE.body["pt-BR"](),
                    type: NotificationType.GAME_SUMMON,
                    gameId,
                    action,
                  });
                } catch (persistError) {
                  deliverable = false;
                  logger.error(
                    "[WAITLIST] persist_failed: falha ao persistir " +
                    `notificação in-app para ${nextUserId} (${nextUserName}); ` +
                    "mantendo status NOTIFIED para auto-recuperação",
                    persistError
                  );
                  failureCount++;
                }

                // (2) Enviar o push, com retry único para falha transiente.
                const pushPayload = {
                  title: REMINDER_NOTIFICATIONS.WAITLIST_SUMMON.title["pt-BR"](),
                  body: REMINDER_NOTIFICATIONS.WAITLIST_SUMMON.body["pt-BR"](),
                  type: NotificationType.GAME_SUMMON,
                  data: {gameId, action, urgency: "high"},
                };
                let pushSent = false;
                try {
                  pushSent = await sendNotificationToUser(
                    nextUserId,
                    pushPayload
                  );
                } catch (firstPushError) {
                  logger.warn(
                    "[WAITLIST] push_retry: primeira tentativa de push falhou " +
                    `para ${nextUserId} (${nextUserName}); re-tentando`,
                    firstPushError
                  );
                  pushSent = false;
                }
                if (!pushSent) {
                  try {
                    pushSent = await sendNotificationToUser(
                      nextUserId,
                      pushPayload
                    );
                  } catch (retryPushError) {
                    pushSent = false;
                    logger.warn(
                      "[WAITLIST] push_retry_failed: re-tentativa de push " +
                      `falhou para ${nextUserId} (${nextUserName})`,
                      retryPushError
                    );
                  }
                }
                if (pushSent) {
                  logger.info(
                    "[WAITLIST] Proximo jogador notificado: " +
                    `${nextUserId} (${nextUserName})`
                  );
                } else {
                  deliverable = false;
                  logger.error(
                    "[WAITLIST] push_failed: push não entregue para " +
                    `${nextUserId} (${nextUserName})`
                  );
                  failureCount++;
                }

                if (deliverable) {
                  promotedCount++;
                }
              } else if (!hasNext) {
                logger.info(
                  "[WAITLIST] Nenhum jogador na fila para o jogo " + gameId
                );
              }
            } catch (entryError) {
              logger.error(
                "[WAITLIST] Erro ao processar entrada " + `${doc.id}:`,
                entryError
              );
              failureCount++;
              // FIX #4012: ainda avanca o cursor — uma entrada problematica
              // nao deve travar a fila inteira. A proxima execucao
              // re-tentara esta entrada (status ainda NOTIFIED).
              lastProcessed = doc;
            }
          }

          cursor = lastProcessed;

          if (!budgetHitMidPage && waitlistQuery.size < WAITLIST_PAGE_SIZE) {
            drained = true;
            break;
          }
          if (budgetHitMidPage || !cursor) {
            break;
          }
        }

        const backlogPossible = !drained &&
          (scanned > 0 || Date.now() >= deadline);

        logger.info(
          "\n====================================" +
          "===="
        );
        logger.info(
          "[WAITLIST] Processamento concluido!"
        );
        logger.info(
          "  - Escaneados: " + `${scanned}` +
          " | Expiradas: " + `${expiredCount}` +
          " | Promovidos: " + `${promotedCount}` +
          " | Falhas: " + `${failureCount}`
        );
        if (backlogPossible) {
          logger.warn(
            "[WAITLIST] Possivel backlog: nem todas as entradas " +
            "foram drenadas nesta execucao (" +
            `${scanned} escaneados). A cauda sera retomada ` +
            "no proximo tick (5 min)."
          );
        }
        logger.info(
          "====================================" +
          "====\n"
        );

        // FIX #4012: se houver falhas, re-throw para o Scheduler
        // registrar a falha (retryCount: 3) em vez de reportar verde.
        if (failureCount > 0) {
          throw new Error(
            `[WAITLIST] ${failureCount} entradas falharam ao processar`
          );
        }

        lockStatus = "completed";
      } catch (error) {
        logger.error(
          "[WAITLIST] Erro fatal ao " +
          "processar lista de espera:",
          error
        );
        throw error;
      } finally {
        heartbeat.stop();
        if (heartbeat.isLost()) {
          logger.warn(
            "[WAITLIST] Pulando release do lock: owner divergente " +
            "(lock foi tomado durante a execucao)"
          );
        } else {
          try {
            await releaseSchedulerLock(
              lockId,
              lockAcquired,
              lockStatus
            );
          } catch (lockError) {
            logger.warn(
              "[WAITLIST] Falha ao liberar scheduler lock:",
              lockError
            );
          }
        }
      }
    }
  );

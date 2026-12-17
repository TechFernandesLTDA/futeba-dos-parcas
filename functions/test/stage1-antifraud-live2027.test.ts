import {
  FakeStore,
  FakeTimestamp,
  FakeTransaction,
  FieldPath,
  FieldValue,
  createFakeAdmin,
} from "./xp-golden/fake-firestore";

const store = new FakeStore();
const fakeAdmin = createFakeAdmin(store);
const baseFirestore = fakeAdmin.firestore();

// Adiciona getAll e collectionGroup para suportar group-league, mvp-voting e
// weekly-ranking sobre o mesmo FakeStore em memória.
(FakeTransaction.prototype as unknown as {
  getAll: (...args: Array<{get?: () => Promise<unknown>}>) => Promise<unknown[]>;
}).getAll = function(...args: Array<{get?: () => Promise<unknown>}>) {
  const refs = args.filter((item) => item && typeof item.get === "function");
  return Promise.all(refs.map((ref) => ref.get!()));
};
(baseFirestore as unknown as {
  getAll: (...args: Array<{get?: () => Promise<unknown>}>) => Promise<unknown[]>;
  collectionGroup: (name: string) => unknown;
}).getAll = (...args: Array<{get?: () => Promise<unknown>}>) => {
  const refs = args.filter((item) => item && typeof item.get === "function");
  return Promise.all(refs.map((ref) => ref.get!()));
};
(baseFirestore as unknown as {
  collectionGroup: (name: string) => unknown;
}).collectionGroup = (_name: string) => ({
  orderBy: () => ({
    limit: () => ({
      select: () => ({
        startAfter: () => ({
          get: async () => ({empty: true, size: 0, docs: []}),
        }),
        get: async () => ({empty: true, size: 0, docs: []}),
      }),
    }),
  }),
});

jest.mock("firebase-admin", () => fakeAdmin);

jest.mock("firebase-admin/firestore", () => ({
  FieldValue,
  Timestamp: FakeTimestamp,
  FieldPath,
  getFirestore: () => baseFirestore,
}));

jest.mock("../src/_db", () => ({
  db: () => baseFirestore,
}));

jest.mock("../src/middleware/rate-limiter", () => ({
  checkRateLimit: jest.fn(async () => ({
    allowed: true,
    remaining: 99,
    resetAt: new Date(Date.now() + 60_000),
  })),
}));

jest.mock("../src/middleware/require-profile-complete", () => ({
  requireProfileComplete: jest.fn(),
}));

jest.mock("../src/utils/with-scheduler-lock", () => ({
  withSchedulerLock: jest.fn(
    async (
      _key: string,
      _ttl: number,
      _tag: string,
      fn: () => Promise<void>
    ) => fn()
  ),
}));

jest.mock("firebase-functions/v2/https", () => ({
  onCall: (_opts: unknown, handler: unknown) => handler,
  HttpsError: class HttpsError extends Error {
    code: string;
    details?: unknown;
    constructor(code: string, message: string, details?: unknown) {
      super(message);
      this.name = "HttpsError";
      this.code = code;
      this.details = details;
    }
  },
}));

jest.mock("firebase-functions/v2/firestore", () => ({
  onDocumentUpdated: (_opts: unknown, handler: unknown) => handler,
  onDocumentWritten: (_opts: unknown, handler: unknown) => handler,
  onDocumentCreated: (_opts: unknown, handler: unknown) => handler,
}));

jest.mock("firebase-functions/v2/scheduler", () => ({
  onSchedule: (_opts: unknown, handler: unknown) => handler,
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
    debug: jest.fn(),
  },
}));

import {setManualPlayerPresence} from "../src/games/manual-presence";
import {rescheduleGame} from "../src/games/reschedule-game";
import {onGameWrittenFillDateTime} from "../src/games/game-datetime";
import {
  confirmGamePresence,
  joinPublicGame,
} from "../src/games/join-public-game";
import {confirmPlayerAsManager} from "../src/games/confirm-player-as-manager";
import {
  controlLiveGameClock,
  finishGameLifecycle,
  startGameLifecycle,
} from "../src/games/lifecycle";
import {
  deleteLiveGameEvent,
  submitLiveGameEvent,
} from "../src/games/live-events";
import {
  calculateStreakXp,
  didParticipationStreakAdvanceDay,
} from "../src/xp/streaks";
import {handleGameStatusUpdate} from "../src/xp/on-game-status-update";
import {concludeMvpVoting} from "../src/voting/mvp-voting";
import {onGameFinishedCheckBadges} from "../src/badges/game-badges";
import {onGameFinishedGroupLeague} from "../src/group-league";
import {processWeeklyRanking, nowInBrt, getCompletedWeekKey, getWeekRange} from "../src/growth/weekly-ranking";
import {submitPostGameReputation} from "../src/reputation/post-game-reputation";

type AnyCallable = (req: unknown) => Promise<any>;

function authReq(
  uid: string,
  data: Record<string, unknown>,
  token: Record<string, unknown> = {verified: true, profileComplete: true}
) {
  return {
    auth: {uid, token},
    data,
  };
}

describe("Stage 1 — Blindagem Antifraude & Realtime 2027", () => {
  beforeEach(() => {
    store.reset();
    jest.clearAllMocks();
  });

  describe("confirmGamePresence, joinPublicGame e confirmPlayerAsManager — flags de presença", () => {
    test("inicializa checked_in=false e was_present=false em nova confirmação e preserva checked_in=true em reconfirmação", async () => {
      const futureMs = Date.now() + 2 * 60 * 60_000;
      store.seed("games/g1", {
        status: "CONFIRMED",
        owner_id: "owner1",
        visibility: "PUBLIC_OPEN",
        is_public: true,
        max_players: 12,
        dateTime: FakeTimestamp.fromMillis(futureMs),
      });

      await (joinPublicGame as unknown as AnyCallable)(
        authReq("u1", {gameId: "g1", position: "FIELD", isCasualPlayer: false})
      );
      expect(store.docs.get("confirmations/g1_u1")).toMatchObject({
        status: "CONFIRMED",
        checked_in: false,
        was_present: false,
      });

      // Reconfirmação mudando posição quando já havia feito check-in preserva true
      store.seed("confirmations/g1_u2", {
        game_id: "g1",
        user_id: "u2",
        status: "CONFIRMED",
        position: "FIELD",
        checked_in: true,
        was_present: true,
      });
      await (confirmGamePresence as unknown as AnyCallable)(
        authReq("u2", {
          gameId: "g1",
          position: "GOALKEEPER",
          isCasualPlayer: false,
        })
      );
      expect(store.docs.get("confirmations/g1_u2")).toMatchObject({
        status: "CONFIRMED",
        position: "GOALKEEPER",
        checked_in: true,
        was_present: true,
      });

      // confirmPlayerAsManager reseta was_present forjado se checked_in !== true
      store.seed("confirmations/g1_u3", {
        game_id: "g1",
        user_id: "u3",
        status: "PENDING",
        position: "FIELD",
        was_present: true,
      });
      await (confirmPlayerAsManager as unknown as AnyCallable)(
        authReq("owner1", {gameId: "g1", userId: "u3"})
      );
      expect(store.docs.get("confirmations/g1_u3")).toMatchObject({
        status: "CONFIRMED",
        checked_in: false,
        was_present: false,
      });
    });
  });

  describe("setManualPlayerPresence — presença manual auditada com teto antifraude", () => {
    beforeEach(() => {
      store.seed("games/g1", {
        status: "LIVE",
        owner_id: "owner1",
        co_organizers: ["co1"],
        group_id: "grp1",
      });
      store.seed("groups/grp1", {owner_id: "grpOwner"});
      store.seed("groups/grp1/members/grpAdmin", {
        user_id: "grpAdmin",
        status: "ACTIVE",
        role: "ADMIN",
      });
      for (const uid of ["owner1", "p1", "p2", "p3", "p4"]) {
        store.seed(`confirmations/g1_${uid}`, {
          game_id: "g1",
          user_id: uid,
          status: "CONFIRMED",
          checked_in: false,
          was_present: false,
        });
      }
    });

    test("bloqueia auto-marcação sem check-in e limita a 2 presenças manuais por jogo (exceto ADMIN)", async () => {
      // Auto-marcação bloqueada
      await expect(
        (setManualPlayerPresence as unknown as AnyCallable)(
          authReq("owner1", {gameId: "g1", userId: "owner1", wasPresent: true})
        )
      ).rejects.toMatchObject({code: "permission-denied"});

      // Jogador comum não pode marcar terceiros
      await expect(
        (setManualPlayerPresence as unknown as AnyCallable)(
          authReq("p1", {gameId: "g1", userId: "p2", wasPresent: true})
        )
      ).rejects.toMatchObject({code: "permission-denied"});

      // 1ª marcação pelo owner do jogo
      const res1 = await (setManualPlayerPresence as unknown as AnyCallable)(
        authReq("owner1", {
          gameId: "g1",
          userId: "p1",
          wasPresent: true,
          notes: "Celular sem bateria",
        })
      );
      expect(res1).toEqual({
        success: true,
        gameId: "g1",
        userId: "p1",
        wasPresent: true,
      });
      expect(store.docs.get("confirmations/g1_p1")).toMatchObject({
        was_present: true,
        presence_method: "manual_manager",
        manual_marked_by: "owner1",
      });

      // 2ª marcação por admin ativo do grupo
      await (setManualPlayerPresence as unknown as AnyCallable)(
        authReq("grpAdmin", {gameId: "g1", userId: "p2", wasPresent: true})
      );

      // 3ª marcação manual sem check-in é bloqueada com resource-exhausted
      await expect(
        (setManualPlayerPresence as unknown as AnyCallable)(
          authReq("co1", {gameId: "g1", userId: "p3", wasPresent: true})
        )
      ).rejects.toMatchObject({
        code: "resource-exhausted",
        message: expect.stringContaining(
          "Limite de 2 presenças manuais sem check-in por jogo atingido"
        ),
      });

      // ADMIN global pode ultrapassar o teto
      await expect(
        (setManualPlayerPresence as unknown as AnyCallable)(
          authReq(
            "sysAdmin",
            {gameId: "g1", userId: "p3", wasPresent: true},
            {role: "ADMIN", verified: true, profileComplete: true}
          )
        )
      ).resolves.toMatchObject({success: true, wasPresent: true});

      // Desmarcar remove presence_method
      await (setManualPlayerPresence as unknown as AnyCallable)(
        authReq("owner1", {gameId: "g1", userId: "p1", wasPresent: false})
      );
      expect(store.docs.get("confirmations/g1_p1")?.was_present).toBe(false);
      expect(store.docs.get("confirmations/g1_p1")?.presence_method).toBeUndefined();
    });
  });

  describe("onGameWrittenFillDateTime backdating + rescheduleGame", () => {
    test("onGameWrittenFillDateTime impede backdating > 1h em jogo CONFIRMED e alinha date/time ao dateTime futuro", async () => {
      const futureDate = new Date(Date.now() + 24 * 60 * 60_000);
      const futureTs = FakeTimestamp.fromDate(futureDate);
      const beforeDoc = {
        status: "CONFIRMED",
        date: "2027-05-10",
        time: "20:00",
        dateTime: futureTs,
      };
      const tamperedAfter = {
        status: "CONFIRMED",
        date: "2020-01-01",
        time: "10:00",
        dateTime: futureTs,
      };
      store.seed("games/gBack", tamperedAfter);

      await (onGameWrittenFillDateTime as unknown as AnyCallable)({
        params: {gameId: "gBack"},
        data: {
          before: {data: () => beforeDoc},
          after: {data: () => tamperedAfter},
        },
      });

      const saved = store.docs.get("games/gBack")!;
      // dateTime futuro preservado e date/time realinhados (não retroagidos a 2020)
      expect((saved.dateTime as FakeTimestamp).toMillis()).toBe(
        futureTs.toMillis()
      );
      expect(saved.date).not.toBe("2020-01-01");
    });

    test("rescheduleGame valida formato, duração 30..240, janela futura e reagenda atomicamente", async () => {
      store.seed("games/gResched", {
        status: "SCHEDULED",
        owner_id: "owner1",
        date: "2027-01-10",
        time: "19:00",
      });

      // Rejeita data no passado
      await expect(
        (rescheduleGame as unknown as AnyCallable)(
          authReq("owner1", {
            gameId: "gResched",
            date: "2020-01-01",
            time: "20:00",
          })
        )
      ).rejects.toMatchObject({code: "failed-precondition"});

      // Rejeita duração fora de 30..240
      await expect(
        (rescheduleGame as unknown as AnyCallable)(
          authReq("owner1", {
            gameId: "gResched",
            date: "2027-01-20",
            time: "20:00",
            durationMinutes: 15,
          })
        )
      ).rejects.toMatchObject({code: "invalid-argument"});

      // Reagenda para amanhã no fuso BRT
      const tomorrow = new Date(Date.now() + 48 * 60 * 60_000);
      const yyyy = tomorrow.getUTCFullYear();
      const mm = String(tomorrow.getUTCMonth() + 1).padStart(2, "0");
      const dd = String(tomorrow.getUTCDate()).padStart(2, "0");
      const nextDate = `${yyyy}-${mm}-${dd}`;

      const res = await (rescheduleGame as unknown as AnyCallable)(
        authReq("owner1", {
          gameId: "gResched",
          date: nextDate,
          time: "21:30",
          endTime: "23:00",
          durationMinutes: 90,
        })
      );

      expect(res).toEqual({
        success: true,
        gameId: "gResched",
        date: nextDate,
        time: "21:30",
        endTime: "23:00",
        durationMinutes: 90,
      });
      const updated = store.docs.get("games/gResched")!;
      expect(updated.date).toBe(nextDate);
      expect(updated.time).toBe("21:30");
      expect(updated.end_time).toBe("23:00");
      expect(updated.duration_minutes).toBe(90);
      expect(updated.dateTime).toBeInstanceOf(FakeTimestamp);
      expect(updated.rescheduled_at).toBeDefined();
    });
  });

  describe("controlLiveGameClock + OWN_GOAL + rate-limit síncrono + reconciliação de lifecycle", () => {
    test("startGameLifecycle zera score dos times e inicializa relógio; controlLiveGameClock opera sem drift", async () => {
      store.seed("games/gClock", {
        status: "CONFIRMED",
        owner_id: "owner1",
      });
      store.seed("teams/tA", {
        game_id: "gClock",
        name: "Time A",
        player_ids: ["p1", "p2", "p3"],
        score: 7, // score residual deve ser zerado ao iniciar
      });
      store.seed("teams/tB", {
        game_id: "gClock",
        name: "Time B",
        player_ids: ["p4", "p5", "p6"],
        score: 5,
      });

      await (startGameLifecycle as unknown as AnyCallable)(
        authReq("owner1", {gameId: "gClock"})
      );

      expect(store.docs.get("teams/tA")?.score).toBe(0);
      expect(store.docs.get("teams/tB")?.score).toBe(0);
      expect(store.docs.get("live_scores/gClock")).toMatchObject({
        clock_status: "RUNNING",
        period: "1ST_HALF",
        accumulated_seconds: 0,
        stoppage_minutes: 0,
        round_number: 1,
      });

      // Simula 120s corridos antes de PAUSE
      const twoMinAgo = FakeTimestamp.fromMillis(Date.now() - 120_000);
      store.seed("live_scores/gClock", {
        ...store.docs.get("live_scores/gClock"),
        period_started_at: twoMinAgo,
      });

      const paused = await (controlLiveGameClock as unknown as AnyCallable)(
        authReq("owner1", {gameId: "gClock", action: "PAUSE"})
      );
      expect(paused.clockStatus).toBe("PAUSED");
      expect(paused.accumulatedSeconds).toBeGreaterThanOrEqual(120);
      expect(store.docs.get("live_scores/gClock")?.period_started_at).toBeNull();

      // SET_PERIOD -> HALFTIME mantém pausado
      const halftime = await (controlLiveGameClock as unknown as AnyCallable)(
        authReq("owner1", {
          gameId: "gClock",
          action: "SET_PERIOD",
          period: "HALFTIME",
        })
      );
      expect(halftime.period).toBe("HALFTIME");
      expect(halftime.clockStatus).toBe("PAUSED");

      // RESUME a partir de HALFTIME avança automaticamente para 2ND_HALF
      const resumed = await (controlLiveGameClock as unknown as AnyCallable)(
        authReq("owner1", {gameId: "gClock", action: "RESUME"})
      );
      expect(resumed.clockStatus).toBe("RUNNING");
      expect(resumed.period).toBe("2ND_HALF");

      // ADD_STOPPAGE aplica clamp 0..30
      const stoppage = await (controlLiveGameClock as unknown as AnyCallable)(
        authReq("owner1", {
          gameId: "gClock",
          action: "ADD_STOPPAGE",
          stoppageMinutes: 45,
        })
      );
      expect(stoppage.stoppageMinutes).toBe(30);

      // RESET_ROUND zera relógio e incrementa round_number
      const reset = await (controlLiveGameClock as unknown as AnyCallable)(
        authReq("owner1", {gameId: "gClock", action: "RESET_ROUND"})
      );
      expect(reset).toMatchObject({
        success: true,
        clockStatus: "RUNNING",
        period: "1ST_HALF",
        accumulatedSeconds: 0,
        stoppageMinutes: 0,
        roundNumber: 2,
      });
    });

    test("OWN_GOAL credita o outro time (2 times e 3 times), não incrementa goals, reverte em delete e respeita rate-limit síncrono 50/200", async () => {
      store.seed("games/gOwn", {
        status: "LIVE",
        owner_id: "owner1",
      });
      store.seed("teams/tA", {
        game_id: "gOwn",
        name: "Time A",
        player_ids: ["p1"],
      });
      store.seed("teams/tB", {
        game_id: "gOwn",
        name: "Time B",
        player_ids: ["p2"],
      });
      store.seed("live_scores/gOwn", {
        game_id: "gOwn",
        owner_id: "owner1",
        scores: {tA: 0, tB: 0},
        team1_id: "tA",
        team1_score: 0,
        team2_id: "tB",
        team2_score: 0,
        clock_status: "PAUSED",
        accumulated_seconds: 900,
      });
      store.seed("confirmations/gOwn_p1", {
        game_id: "gOwn",
        user_id: "p1",
        status: "CONFIRMED",
        position: "FIELD",
        goals: 0,
      });
      store.seed("confirmations/gOwn_p2", {
        game_id: "gOwn",
        user_id: "p2",
        status: "CONFIRMED",
        position: "GOALKEEPER",
        goals: 0,
      });

      // Gol contra de p1 (tA) em jogo de 2 times credita automaticamente tB
      const ownRes = await (submitLiveGameEvent as unknown as AnyCallable)(
        authReq("owner1", {
          gameId: "gOwn",
          eventType: "OWN_GOAL",
          playerId: "p1",
          playerName: "Jogador 1",
          teamId: "tA",
        })
      );
      expect(ownRes).toMatchObject({
        success: true,
        scores: {tA: 0, tB: 1},
        team1Score: 0,
        team2Score: 1,
      });
      expect(store.docs.get("confirmations/gOwn_p1")).toMatchObject({
        goals: 0,
        own_goals: 1,
      });
      expect(store.docs.get("live_player_stats/gOwn_p1")).toMatchObject({
        own_goals: 1,
        position: "FIELD",
      });
      expect(store.docs.get("live_player_stats/gOwn_p1")?.goals).toBeUndefined();
      expect(store.docs.get(`game_events/${ownRes.eventId}`)).toMatchObject({
        event_type: "OWN_GOAL",
        score_team_id: "tB",
        beneficiary_team_id: "tB",
        minute: 15,
      });

      // Remoção simétrica de OWN_GOAL
      const delRes = await (deleteLiveGameEvent as unknown as AnyCallable)(
        authReq("owner1", {gameId: "gOwn", eventId: ownRes.eventId})
      );
      expect(delRes).toMatchObject({
        success: true,
        scores: {tA: 0, tB: 0},
        team1Score: 0,
        team2Score: 0,
      });
      expect(store.docs.get("confirmations/gOwn_p1")?.own_goals).toBe(0);

      // Em jogo de 3 times, OWN_GOAL exige beneficiaryTeamId explícito
      store.seed("teams/tC", {
        game_id: "gOwn",
        name: "Time C",
        player_ids: ["p3"],
      });
      await expect(
        (submitLiveGameEvent as unknown as AnyCallable)(
          authReq("owner1", {
            gameId: "gOwn",
            eventType: "OWN_GOAL",
            playerId: "p1",
            playerName: "Jogador 1",
            teamId: "tA",
          })
        )
      ).rejects.toMatchObject({code: "invalid-argument"});

      const own3Res = await (submitLiveGameEvent as unknown as AnyCallable)(
        authReq("owner1", {
          gameId: "gOwn",
          eventType: "OWN_GOAL",
          playerId: "p1",
          playerName: "Jogador 1",
          teamId: "tA",
          beneficiaryTeamId: "tC",
        })
      );
      expect(own3Res.scores.tC).toBe(1);

      // Rate-limit síncrono: jogador comum com 50 eventos já criados é bloqueado
      store.seed("live_scores/gOwn", {
        ...store.docs.get("live_scores/gOwn"),
        events_by_user: {p2: 50, owner1: 200},
      });
      await expect(
        (submitLiveGameEvent as unknown as AnyCallable)(
          authReq("p2", {
            gameId: "gOwn",
            eventType: "YELLOW_CARD",
            playerId: "p1",
            playerName: "Jogador 1",
            teamId: "tA",
          })
        )
      ).rejects.toMatchObject({code: "resource-exhausted"});

      // Gestor também é bloqueado ao atingir 200 eventos
      await expect(
        (submitLiveGameEvent as unknown as AnyCallable)(
          authReq("owner1", {
            gameId: "gOwn",
            eventType: "YELLOW_CARD",
            playerId: "p1",
            playerName: "Jogador 1",
            teamId: "tA",
          })
        )
      ).rejects.toMatchObject({code: "resource-exhausted"});
    });

    test("finishGameLifecycle zera stats de confirmados sem eventos, zera placar sem gols e grava PENDING_VALIDATION", async () => {
      store.seed("games/gFin", {
        status: "LIVE",
        owner_id: "owner1",
        live_started_at: FakeTimestamp.fromMillis(Date.now() - 3600_000),
      });
      store.seed("teams/tA", {game_id: "gFin", name: "A", score: 4});
      store.seed("teams/tB", {game_id: "gFin", name: "B", score: 2});
      // live_scores adulterado sem nenhum evento de gol em game_events
      store.seed("live_scores/gFin", {
        game_id: "gFin",
        scores: {tA: 4, tB: 2},
        team1_id: "tA",
        team2_id: "tB",
        team1_score: 4,
        team2_score: 2,
      });
      // Confirmação adulterada sem eventos no stream
      store.seed("confirmations/gFin_p1", {
        game_id: "gFin",
        user_id: "p1",
        status: "CONFIRMED",
        goals: 9,
        assists: 5,
        saves: 3,
        yellow_cards: 2,
        red_cards: 1,
      });

      const res = await (finishGameLifecycle as unknown as AnyCallable)(
        authReq("owner1", {gameId: "gFin"})
      );
      expect(res).toMatchObject({
        success: true,
        status: "FINISHED",
        team1Score: 0,
        team2Score: 0,
      });
      expect(store.docs.get("games/gFin")?.xp_reward_status).toBe(
        "PENDING_VALIDATION"
      );
      expect(store.docs.get("teams/tA")?.score).toBe(0);
      expect(store.docs.get("teams/tB")?.score).toBe(0);
      expect(store.docs.get("confirmations/gFin_p1")).toMatchObject({
        goals: 0,
        assists: 0,
        saves: 0,
        yellow_cards: 0,
        red_cards: 0,
        own_goals: 0,
      });
    });
  });

  describe("Streak no mesmo dia BRT e Teto Diário de XP (3º+ jogo no dia)", () => {
    test("não paga xp_streak repetido no 2º jogo do mesmo dia e aplica xp_daily_cap_applied no 3º jogo do mesmo dia BRT", async () => {
      const settings = {
        xp_streak_3: 30,
        xp_streak_5: 50,
        xp_streak_7: 80,
        xp_streak_10: 150,
      } as any;

      expect(
        didParticipationStreakAdvanceDay(
          {current_streak: 3, last_game_date: "2026-08-15"},
          "2026-08-15"
        )
      ).toBe(false);
      expect(
        calculateStreakXp(
          3,
          settings,
          didParticipationStreakAdvanceDay(
            {current_streak: 3, last_game_date: "2026-08-15"},
            "2026-08-15"
          )
        )
      ).toBe(0);

      // Pipeline completo com 6 jogadores disputando 3 jogos no mesmo dia BRT
      const players = ["u1", "u2", "u3", "u4", "u5", "u6"];
      for (const uid of players) {
        store.seed(`users/${uid}`, {
          id: uid,
          name: `Player ${uid}`,
          experience_points: 100,
          level: 1,
          milestones_achieved: [],
        });
      }
      // u1 entra no dia com streak=2 do sábado anterior -> 1º jogo avança para 3 (+20/+30 streak),
      // 2º jogo no mesmo dia mantém streak=3 mas xp_streak=0,
      // 3º jogo no mesmo dia ativa xp_daily_cap_applied=true com xp_earned=0!
      store.seed("user_streaks/u1", {
        user_id: "u1",
        current_streak: 2,
        longest_streak: 2,
        last_game_date: "2026-08-08",
        streak_started_at: "2026-08-01",
      });

      const runFinishedGameOnSameDay = async (gid: string, startHourUtc: number) => {
        const startMs = Date.parse(
          `2026-08-15T${String(startHourUtc).padStart(2, "0")}:00:00.000Z`
        );
        const endMs = startMs + 60 * 60_000;
        const beforeData = {
          id: gid,
          owner_id: "u1",
          status: "LIVE",
          date: "2026-08-15",
          dateTime: FakeTimestamp.fromMillis(startMs),
          live_started_at: FakeTimestamp.fromMillis(startMs),
        };
        const afterData = {
          ...beforeData,
          status: "FINISHED",
          xp_reward_status: "PENDING_VALIDATION",
          team1_score: 2,
          team2_score: 1,
          finished_at: FakeTimestamp.fromMillis(endMs),
          live_duration_seconds: 3600,
        };
        store.seed(`games/${gid}`, afterData);
        store.seed(`teams/${gid}_A`, {
          game_id: gid,
          name: "A",
          score: 2,
          player_ids: ["u1", "u2", "u3"],
        });
        store.seed(`teams/${gid}_B`, {
          game_id: gid,
          name: "B",
          score: 1,
          player_ids: ["u4", "u5", "u6"],
        });
        store.seed(`live_scores/${gid}`, {
          game_id: gid,
          scores: {[`${gid}_A`]: 2, [`${gid}_B`]: 1},
          team1_id: `${gid}_A`,
          team2_id: `${gid}_B`,
          team1_score: 2,
          team2_score: 1,
        });
        store.seed(`game_events/${gid}_e1`, {
          game_id: gid,
          event_type: "GOAL",
          type: "GOAL",
          player_id: "u1",
          team_id: `${gid}_A`,
          score_team_id: `${gid}_A`,
          created_by: "u2",
        });
        store.seed(`game_events/${gid}_e2`, {
          game_id: gid,
          event_type: "GOAL",
          type: "GOAL",
          player_id: "u2",
          team_id: `${gid}_A`,
          score_team_id: `${gid}_A`,
          created_by: "u1",
        });
        store.seed(`game_events/${gid}_e3`, {
          game_id: gid,
          event_type: "GOAL",
          type: "GOAL",
          player_id: "u4",
          team_id: `${gid}_B`,
          score_team_id: `${gid}_B`,
          created_by: "u1",
        });
        for (const uid of players) {
          store.seed(`confirmations/${gid}_${uid}`, {
            game_id: gid,
            user_id: uid,
            status: "CONFIRMED",
            position: "FIELD",
            checked_in: true,
            check_in_method: "gps",
            was_present: true,
            goals: uid === "u1" || uid === "u2" || uid === "u4" ? 1 : 0,
            assists: 0,
            saves: 0,
            yellow_cards: 0,
            red_cards: 0,
          });
        }

        const gameRef = baseFirestore.collection("games").doc(gid);
        await handleGameStatusUpdate({
          params: {gameId: gid},
          data: {
            before: {data: () => beforeData, ref: gameRef},
            after: {data: () => afterData, ref: gameRef},
          },
        } as any);
      };

      await runFinishedGameOnSameDay("gDay1", 14);
      await runFinishedGameOnSameDay("gDay2", 17);
      await runFinishedGameOnSameDay("gDay3", 20);

      const log1 = store.docs.get("xp_logs/game_gDay1_user_u1")!;
      const log2 = store.docs.get("xp_logs/game_gDay2_user_u1")!;
      const log3 = store.docs.get("xp_logs/game_gDay3_user_u1")!;

      expect(store.docs.get("games/gDay1")?.xp_reward_status).toBe("PROCESSED");
      expect(log1.xp_streak).toBeGreaterThan(0);
      expect(log1.xp_earned).toBeGreaterThan(0);
      expect(log1.xp_daily_cap_applied).toBeUndefined();

      // 2º jogo no mesmo dia BRT: ganha XP normal do jogo, mas ZERO xp_streak duplicado!
      expect(log2.xp_streak).toBe(0);
      expect(log2.xp_earned).toBeGreaterThan(0);
      expect(log2.xp_daily_cap_applied).toBeUndefined();

      // 3º jogo no mesmo dia BRT: teto diário aplicado (xp_earned = 0)
      expect(log3.xp_daily_cap_applied).toBe(true);
      expect(log3.xp_earned).toBe(0);
    });
  });

  describe("Gate Unificado PENDING_VALIDATION em votação MVP, badges, liga, ranking semanal e reputação", () => {
    test("concludeMvpVoting retém XP e stats em PENDING_VALIDATION ou < 6 jogadores", async () => {
      store.seed("games/gVote", {
        status: "FINISHED",
        owner_id: "u1",
        xp_reward_status: "PENDING_VALIDATION",
        voting_status: "OPEN",
        finished_at: FakeTimestamp.fromMillis(Date.now() - 10 * 60_000),
      });
      for (const uid of ["u1", "u2", "u3", "u4", "u5", "u6"]) {
        store.seed(`users/${uid}`, {id: uid, experience_points: 100});
        store.seed(`statistics/${uid}`, {
          bestPlayerCount: 0,
          currentMvpStreak: 2,
          bestMvpStreak: 2,
        });
        store.seed(`confirmations/gVote_${uid}`, {
          game_id: "gVote",
          user_id: uid,
          status: "CONFIRMED",
          checked_in: true,
          was_present: true,
        });
      }
      for (const voter of ["u2", "u3", "u4", "u5", "u6"]) {
        store.seed(`mvp_votes/gVote_${voter}_MVP`, {
          game_id: "gVote",
          voter_id: voter,
          voted_player_id: "u1",
          category: "MVP",
        });
      }

      const res = await (concludeMvpVoting as unknown as AnyCallable)(
        authReq("u1", {gameId: "gVote"})
      );
      expect(res.xpApplied).toMatchObject({
        mvp: false,
        worst: false,
        deferred: true,
      });
      // Não incrementou bestPlayerCount, currentMvpStreak nem criou mvp_streak_3
      expect(store.docs.get("statistics/u1")).toMatchObject({
        bestPlayerCount: 0,
        currentMvpStreak: 2,
        bestMvpStreak: 2,
      });
      expect(store.docs.get("user_badges/u1_mvp_streak_3")).toBeUndefined();
      expect(store.docs.get("users/u1")?.experience_points).toBe(100);
    });

    test("badges, liga do grupo, ranking semanal e reputação bloqueiam PENDING_VALIDATION e liberam em PROCESSED", async () => {
      const completedWeek = getCompletedWeekKey(nowInBrt());
      const {start} = getWeekRange(completedWeek);
      const gameDateStr = start.toISOString().split("T")[0];

      const pendingGame = {
        id: "gGate",
        group_id: "grp1",
        owner_id: "u1",
        status: "FINISHED",
        xp_reward_status: "PENDING_VALIDATION",
        date: gameDateStr,
        dateTime: FakeTimestamp.fromMillis(Date.now() - 60 * 60_000),
        finished_at: FakeTimestamp.fromMillis(Date.now() - 5 * 60_000),
        team1_id: "tA",
        team2_id: "tB",
        team1_score: 3,
        team2_score: 0,
      };
      store.seed("games/gGate", pendingGame);
      store.seed("teams/tA", {
        game_id: "gGate",
        name: "Time A",
        score: 3,
        player_ids: ["u1", "u2", "u3"],
      });
      store.seed("teams/tB", {
        game_id: "gGate",
        name: "Time B",
        score: 0,
        player_ids: ["u4", "u5", "u6"],
      });
      for (const uid of ["u1", "u2", "u3", "u4", "u5", "u6"]) {
        store.seed(`users/${uid}`, {
          id: uid,
          name: `Nome ${uid}`,
          experience_points: 100,
        });
        store.seed(`statistics/${uid}`, {
          totalGames: 5,
          totalGoals: uid === "u1" ? 12 : 0,
        });
        store.seed(`confirmations/gGate_${uid}`, {
          game_id: "gGate",
          user_id: uid,
          user_name: `Nome ${uid}`,
          status: "CONFIRMED",
          position: "FIELD",
          checked_in: true,
          was_present: true,
          goals: uid === "u1" ? 3 : 0,
          assists: 0,
        });
      }

      // 1) Reputação pós-jogo rejeita PENDING_VALIDATION
      await expect(
        (submitPostGameReputation as unknown as AnyCallable)(
          authReq("u1", {
            gameId: "gGate",
            targetUserId: "u2",
            punctuality: 5,
            respect: 5,
            commitment: 5,
          })
        )
      ).rejects.toMatchObject({code: "failed-precondition"});

      // 2) Badges ignoram LIVE -> FINISHED enquanto PENDING_VALIDATION
      await (onGameFinishedCheckBadges as unknown as AnyCallable)({
        params: {gameId: "gGate"},
        data: {
          before: {data: () => ({...pendingGame, status: "LIVE"})},
          after: {data: () => pendingGame},
        },
      });
      expect(store.docs.get("users/u1/badges/goals_10")).toBeUndefined();

      // 3) Liga do grupo ignora PENDING_VALIDATION
      await (onGameFinishedGroupLeague as unknown as AnyCallable)({
        params: {gameId: "gGate"},
        data: {
          before: {data: () => ({...pendingGame, status: "LIVE"})},
          after: {data: () => pendingGame},
        },
      });
      expect(
        store.docs.get("groups/grp1/league_matches/gGate")
      ).toBeUndefined();

      // 4) Ranking semanal ignora jogos PENDING_VALIDATION
      await (processWeeklyRanking as unknown as () => Promise<void>)();
      expect(
        store.docs.get(`weekly-rankings/${completedWeek}`)
      ).toBeUndefined();

      // 5) Transição PENDING_VALIDATION -> PROCESSED libera badges, liga e reputação!
      const processedGame = {...pendingGame, xp_reward_status: "PROCESSED"};
      store.seed("games/gGate", processedGame);

      await (onGameFinishedCheckBadges as unknown as AnyCallable)({
        params: {gameId: "gGate"},
        data: {
          before: {data: () => pendingGame},
          after: {data: () => processedGame},
        },
      });
      expect(store.docs.get("users/u1/badges/goals_10")).toBeDefined();

      await (onGameFinishedGroupLeague as unknown as AnyCallable)({
        params: {gameId: "gGate"},
        data: {
          before: {data: () => pendingGame},
          after: {data: () => processedGame},
        },
      });
      expect(store.docs.get("groups/grp1/league_matches/gGate")).toBeDefined();

      await expect(
        (submitPostGameReputation as unknown as AnyCallable)(
          authReq("u1", {
            gameId: "gGate",
            targetUserId: "u2",
            punctuality: 5,
            respect: 5,
            commitment: 5,
          })
        )
      ).resolves.toMatchObject({success: true});
    });
  });
});

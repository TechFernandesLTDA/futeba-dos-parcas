import { describe, it, beforeAll, afterAll } from "vitest";
import { assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import { serverTimestamp } from "firebase/firestore";
import {
  initTestEnv,
  asAdmin,
  asPlayerA,
  asPlayerB,
  asPlayerC,
  asUser,
  seedDocs,
  UID_ADMIN,
  UID_PLAYER_A,
  UID_PLAYER_B,
  UID_PLAYER_C,
} from "./helpers.js";

let testEnv: RulesTestEnvironment;

const GROUP_ID = "r1r4-group-001";
const PUBLIC_GROUP_ID = "r1r4-public-group-001";
const GAME_CONFIRMED = "r1r4-game-confirmed";
const GAME_FINISHED = "r1r4-game-finished";
const GAME_LIVE = "r1r4-game-live";
const INVITE_CODE = "R1R4CD";
const POLL_ID = "r1r4-poll-001";
const futureDate = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000);

function validNewUser(overrides: Record<string, unknown> = {}) {
  return {
    name: "Novo Usuario R3",
    email: "novo.r3@test.com",
    role: "PLAYER",
    striker_rating: 3.0,
    mid_rating: 3.0,
    defender_rating: 3.0,
    gk_rating: 3.0,
    is_searchable: true,
    invited_by_code: INVITE_CODE,
    ...overrides,
  };
}

function validNewGame(overrides: Record<string, unknown> = {}) {
  return {
    title: "Pelada R4",
    owner_id: UID_PLAYER_A,
    status: "SCHEDULED",
    visibility: "GROUP_ONLY",
    date_time: futureDate,
    max_players: 14,
    max_goalkeepers: 2,
    players_count: 0,
    goalkeepers_count: 0,
    team1_score: null,
    team2_score: null,
    group_id: GROUP_ID,
    co_organizers: [],
    ...overrides,
  };
}

beforeAll(async () => {
  testEnv = await initTestEnv();

  await seedDocs(testEnv, [
    {
      path: `invite_codes/${INVITE_CODE}`,
      data: { user_id: UID_PLAYER_A, active: true, created_at: new Date() },
    },
    {
      path: `users/${UID_PLAYER_A}`,
      data: {
        name: "Jogador A",
        photo_url: null,
        role: "PLAYER",
        is_searchable: true,
        striker_rating: 3.0,
        mid_rating: 3.0,
        defender_rating: 3.0,
        gk_rating: 3.0,
        created_at: new Date(),
      },
    },
    {
      path: `groups/${GROUP_ID}`,
      data: {
        name: "Grupo R1R4",
        owner_id: UID_PLAYER_A,
        status: "ACTIVE",
        is_public: false,
        member_count: 2,
      },
    },
    {
      path: `groups/${GROUP_ID}/members/${UID_PLAYER_A}`,
      data: { user_id: UID_PLAYER_A, role: "OWNER", status: "ACTIVE" },
    },
    {
      path: `groups/${GROUP_ID}/members/${UID_PLAYER_B}`,
      data: { user_id: UID_PLAYER_B, role: "MEMBER", status: "ACTIVE" },
    },
    {
      path: `groups/${PUBLIC_GROUP_ID}`,
      data: {
        name: "Grupo Publico R1R4",
        owner_id: UID_PLAYER_A,
        status: "ACTIVE",
        is_public: true,
        member_count: 1,
      },
    },
    {
      path: `groups/${PUBLIC_GROUP_ID}/members/${UID_PLAYER_A}`,
      data: { user_id: UID_PLAYER_A, role: "OWNER", status: "ACTIVE" },
    },
    {
      path: `games/${GAME_CONFIRMED}`,
      data: {
        title: "Jogo Confirmado",
        owner_id: UID_PLAYER_A,
        group_id: GROUP_ID,
        visibility: "GROUP_ONLY",
        status: "CONFIRMED",
        dateTime: futureDate,
        max_players: 14,
        max_goalkeepers: 2,
        players_count: 2,
        goalkeepers_count: 0,
        co_organizers: [],
      },
    },
    {
      path: `games/${GAME_FINISHED}`,
      data: {
        title: "Jogo Finalizado",
        owner_id: UID_PLAYER_A,
        group_id: GROUP_ID,
        visibility: "GROUP_ONLY",
        status: "FINISHED",
        dateTime: new Date(Date.now() - 24 * 60 * 60 * 1000),
        max_players: 14,
        max_goalkeepers: 2,
        players_count: 10,
        goalkeepers_count: 2,
        co_organizers: [],
      },
    },
    {
      path: `games/${GAME_LIVE}`,
      data: {
        title: "Jogo Ao Vivo",
        owner_id: UID_PLAYER_A,
        group_id: GROUP_ID,
        visibility: "GROUP_ONLY",
        status: "LIVE",
        dateTime: new Date(),
        max_players: 14,
        max_goalkeepers: 2,
        players_count: 10,
        goalkeepers_count: 2,
        co_organizers: [],
      },
    },
    {
      path: `confirmations/${GAME_CONFIRMED}_${UID_PLAYER_B}`,
      data: {
        game_id: GAME_CONFIRMED,
        user_id: UID_PLAYER_B,
        status: "CONFIRMED",
      },
    },
    {
      path: `confirmations/${GAME_FINISHED}_${UID_PLAYER_B}`,
      data: {
        game_id: GAME_FINISHED,
        user_id: UID_PLAYER_B,
        status: "CONFIRMED",
      },
    },
    {
      path: `confirmations/orphan-game_${UID_PLAYER_B}`,
      data: {
        game_id: "orphan-game-missing",
        user_id: UID_PLAYER_B,
        status: "CONFIRMED",
      },
    },
    {
      path: `games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_PLAYER_A}`,
      data: {
        game_id: GAME_CONFIRMED,
        status: "CONFIRMED",
      },
    },
    {
      path: `games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_PLAYER_B}`,
      data: {
        game_id: GAME_CONFIRMED,
        user_id: UID_PLAYER_B,
        status: "CONFIRMED",
      },
    },
    {
      path: `games/${GAME_FINISHED}/confirmations/${GAME_FINISHED}_${UID_PLAYER_B}`,
      data: {
        game_id: GAME_FINISHED,
        user_id: UID_PLAYER_B,
        status: "CONFIRMED",
      },
    },
    {
      path: `games/${GAME_LIVE}/confirmations/${GAME_LIVE}_${UID_PLAYER_B}`,
      data: {
        game_id: GAME_LIVE,
        user_id: UID_PLAYER_B,
        status: "CONFIRMED",
      },
    },
    {
      path: `group_polls/${POLL_ID}`,
      data: {
        group_id: GROUP_ID,
        question: "Qual dia da semana?",
        options: ["Quarta", "Sexta"],
        created_by: UID_PLAYER_A,
        status: "ACTIVE",
      },
    },
    {
      path: `post_game_highlights/${GAME_FINISHED}`,
      data: {
        game_id: GAME_FINISHED,
        reactions: {},
        updated_at: new Date(),
      },
    },
  ]);
});

afterAll(async () => {
  await testEnv.cleanup();
});

describe("R2 — consolidação de leituras e caminhos curtos", () => {
  it("membro do grupo e jogador confirmado leem confirmações sem falha", async () => {
    await assertSucceeds(
      asPlayerB(testEnv)
        .collection("confirmations")
        .where("game_id", "==", GAME_CONFIRMED)
        .get(),
    );
  });

  it("jogador pode deletar a própria confirmação de jogo inexistente (órfã)", async () => {
    await assertSucceeds(
      asPlayerB(testEnv).doc(`confirmations/orphan-game_${UID_PLAYER_B}`).delete(),
    );
  });

  it("dono do jogo pode deletar confirmação em jogo CONFIRMED, mas NÃO em LIVE", async () => {
    await assertSucceeds(
      asPlayerA(testEnv)
        .doc(`games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_PLAYER_B}`)
        .delete(),
    );
    await assertFails(
      asPlayerA(testEnv)
        .doc(`games/${GAME_LIVE}/confirmations/${GAME_LIVE}_${UID_PLAYER_B}`)
        .delete(),
    );
  });

  it("outsider pode criar join_request em grupo público e dono do grupo NÃO pode", async () => {
    await assertSucceeds(
      asPlayerC(testEnv).doc(`groups/${PUBLIC_GROUP_ID}/join_requests/${UID_PLAYER_C}`).set({
        user_id: UID_PLAYER_C,
        status: "PENDING",
      }),
    );
    await assertFails(
      asPlayerA(testEnv).doc(`groups/${PUBLIC_GROUP_ID}/join_requests/${UID_PLAYER_A}`).set({
        user_id: UID_PLAYER_A,
        status: "PENDING",
      }),
    );
  });

  it("membro ativo cria wall_post no mural com identidade validada e admin atualiza highlight", async () => {
    await assertSucceeds(
      asPlayerA(testEnv)
        .doc(`groups/${GROUP_ID}/wall_posts/11111111-1111-4111-8111-111111111111`)
        .set({
          group_id: GROUP_ID,
          author_id: UID_PLAYER_A,
          author_name: "Jogador A",
          author_photo_url: null,
          text: "Bora pro fut!",
          media_url: null,
          media_path: null,
          media_type: null,
          thumbnail_path: null,
          highlight_ref: null,
          reactions: {},
          comments_count: 0,
          pinned: false,
          pinned_by: null,
          pinned_at: null,
          created_at: serverTimestamp(),
          updated_at: serverTimestamp(),
          edited_at: null,
          deleted_at: null,
          deleted_by: null,
        }),
    );

    await assertSucceeds(
      asAdmin(testEnv).doc(`post_game_highlights/${GAME_FINISHED}`).update({
        reactions: { "🔥": [UID_ADMIN] },
        updated_at: serverTimestamp(),
      }),
    );
  });
});

describe("R3 — proteção de XP, estatísticas, streaks e campos server-managed", () => {
  it("users.create aceita contadores zerados do Web AuthContext, mas nega valores > 0 ou camelCase", async () => {
    const uidOk = "uid-r3-web-zero";
    await assertSucceeds(
      asUser(testEnv, uidOk).doc(`users/${uidOk}`).set(
        validNewUser({
          total_games: 0,
          total_goals: 0,
          total_assists: 0,
          total_wins: 0,
          total_draws: 0,
          total_losses: 0,
          total_saves: 0,
          mvp_count: 0,
          yellow_cards: 0,
          red_cards: 0,
          current_streak: 0,
          best_streak: 0,
          is_verified: false,
        }),
      ),
    );

    const uidBadGoals = "uid-r3-bad-goals";
    await assertFails(
      asUser(testEnv, uidBadGoals).doc(`users/${uidBadGoals}`).set(
        validNewUser({ total_goals: 50 }),
      ),
    );

    const uidBadStreak = "uid-r3-bad-streak";
    await assertFails(
      asUser(testEnv, uidBadStreak).doc(`users/${uidBadStreak}`).set(
        validNewUser({ current_streak: 10 }),
      ),
    );

    const uidBadVerified = "uid-r3-bad-verified";
    await assertFails(
      asUser(testEnv, uidBadVerified).doc(`users/${uidBadVerified}`).set(
        validNewUser({ is_verified: true }),
      ),
    );

    const uidBadCamel = "uid-r3-bad-camel";
    await assertFails(
      asUser(testEnv, uidBadCamel).doc(`users/${uidBadCamel}`).set(
        validNewUser({ totalGames: 0 }),
      ),
    );

    const uidBadXpBonus = "uid-r3-bad-xp";
    await assertFails(
      asUser(testEnv, uidBadXpBonus).doc(`users/${uidBadXpBonus}`).set(
        validNewUser({ xp_top_scorer: 20 }),
      ),
    );
  });

  it("users.update nega mutação de estatísticas, streaks, is_verified e bônus XP", async () => {
    const db = asPlayerA(testEnv);
    for (const patch of [
      { total_goals: 100 },
      { mvp_count: 5 },
      { current_streak: 12 },
      { best_streak: 20 },
      { is_verified: true },
      { isVerified: true },
      { xp_top_scorer: 50 },
      { xpHatTrick: 100 },
    ]) {
      await assertFails(db.doc(`users/${UID_PLAYER_A}`).update(patch));
    }
  });

  it("games.update nega alterar players_count/goalkeepers_count/max_goalkeepers após FINISHED", async () => {
    const db = asPlayerA(testEnv);
    await assertFails(db.doc(`games/${GAME_FINISHED}`).update({ status: "FINISHED", players_count: 14 }));
    await assertFails(db.doc(`games/${GAME_FINISHED}`).update({ status: "FINISHED", goalkeepers_count: 0 }));
    await assertFails(db.doc(`games/${GAME_FINISHED}`).update({ status: "FINISHED", max_goalkeepers: 4 }));
  });

  it("subcoleção games/{id}/confirmations bloqueia goals/assists/saves, was_present próprio e mutação de status pós-FINISHED", async () => {
    const db = asPlayerA(testEnv);
    const subRef = db.doc(`games/${GAME_FINISHED}/confirmations/${GAME_FINISHED}_${UID_PLAYER_B}`);
    await assertFails(subRef.update({ goals: 3, updated_at: serverTimestamp() }));
    await assertFails(subRef.update({ assists: 2, updated_at: serverTimestamp() }));
    await assertFails(subRef.update({ saves: 5, updated_at: serverTimestamp() }));
    await assertFails(subRef.update({ was_present: true, updated_at: serverTimestamp() }));
    await assertFails(subRef.update({ status: "CANCELLED", updated_at: serverTimestamp() }));

    // Mesmo sem `user_id` no doc, o owner não pode marcar was_present na própria confirmação ({gameId}_{uid})
    await assertFails(
      db
        .doc(`games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_PLAYER_A}`)
        .update({ was_present: true, updated_at: serverTimestamp() }),
    );
  });

  it("confirmations raiz nega dono alterar status de CONFIRMED para CANCELLED em jogo FINISHED", async () => {
    await assertFails(
      asPlayerA(testEnv).doc(`confirmations/${GAME_FINISHED}_${UID_PLAYER_B}`).update({
        status: "CANCELLED",
        updated_at: serverTimestamp(),
      }),
    );
  });
});

describe("R4 — validação de tipos, nulidade CEL e limites de tamanho", () => {
  it("users.create nega email não-string, email > 254 chars e rating não-numérico sem crash CEL", async () => {
    await assertFails(
      asUser(testEnv, "uid-r4-email-int")
        .doc("users/uid-r4-email-int")
        .set(validNewUser({ email: 12345 })),
    );
    await assertFails(
      asUser(testEnv, "uid-r4-email-long")
        .doc("users/uid-r4-email-long")
        .set(validNewUser({ email: `${"a".repeat(250)}@b.com` })),
    );
    await assertFails(
      asUser(testEnv, "uid-r4-rating-str")
        .doc("users/uid-r4-rating-str")
        .set(validNewUser({ striker_rating: "5.0" })),
    );
  });

  it("games.create aplica limites em recurrence_end_date, title e team1_players", async () => {
    const db = asPlayerA(testEnv);
    await assertFails(
      db.doc("games/r4-game-bad-recur").set(validNewGame({ recurrence_end_date: "x".repeat(33) })),
    );
    await assertFails(
      db.doc("games/r4-game-bad-title").set(validNewGame({ title: "x".repeat(121) })),
    );
    await assertFails(
      db.doc("games/r4-game-bad-team").set(
        validNewGame({ team1_players: Array.from({ length: 51 }, (_, i) => `u-${i}`) }),
      ),
    );
  });

  it("chat, blocked_players, group_polls, group_poll_votes, post_game_messages e hidden_feed_posts aplicam limites de tamanho", async () => {
    await assertFails(
      asPlayerB(testEnv)
        .doc(`games/${GAME_CONFIRMED}/chat/msg-r4-long-name`)
        .set({
          sender_id: UID_PLAYER_B,
          sender_name: "a".repeat(121),
          sender_photo_url: null,
          text: "Oi",
          created_at: serverTimestamp(),
          deleted_by: null,
          deleted_at: null,
        }),
    );

    await assertFails(
      asPlayerA(testEnv)
        .doc(`groups/${GROUP_ID}/blocked_players/${UID_PLAYER_C}`)
        .set({
          user_id: UID_PLAYER_C,
          blocked_by: UID_PLAYER_A,
          user_name: "a".repeat(121),
          reason: "motivo",
        }),
    );

    await assertFails(
      asPlayerA(testEnv)
        .doc("group_polls/r4-poll-long-name")
        .set({
          group_id: GROUP_ID,
          question: "Qual horário?",
          options: ["19h", "20h"],
          created_by: UID_PLAYER_A,
          created_by_name: "a".repeat(121),
          status: "ACTIVE",
          created_at: serverTimestamp(),
          updated_at: serverTimestamp(),
        }),
    );

    await assertFails(
      asPlayerB(testEnv)
        .doc(`group_poll_votes/${POLL_ID}_${UID_PLAYER_B}`)
        .set({
          poll_id: POLL_ID,
          group_id: GROUP_ID,
          option_id: "o".repeat(65),
          user_id: UID_PLAYER_B,
          updated_at: serverTimestamp(),
        }),
    );

    await assertFails(
      asPlayerB(testEnv)
        .doc(`post_game_messages/${GAME_FINISHED}_${UID_PLAYER_B}`)
        .set({
          game_id: GAME_FINISHED,
          user_id: UID_PLAYER_B,
          user_name: "a".repeat(121),
          message: "Bom jogo!",
          created_at: serverTimestamp(),
          updated_at: serverTimestamp(),
        }),
    );

    await assertFails(
      asPlayerA(testEnv)
        .doc(`users/${UID_PLAYER_A}/hidden_feed_posts/post-1`)
        .set({
          user_id: UID_PLAYER_A,
          group_id: GROUP_ID,
          post_id: "post-1",
          post_key: "post-1",
          target_path: "a".repeat(301),
          hidden_at: serverTimestamp(),
        }),
    );
  });

  it("game_rides, abuse_reports e error_logs rejeitam tipos inválidos e strings fora do limite sem erro CEL", async () => {
    await assertFails(
      asPlayerB(testEnv)
        .doc(`game_rides/123_${UID_PLAYER_B}`)
        .set({
          game_id: 123,
          group_id: GROUP_ID,
          user_id: UID_PLAYER_B,
          user_name: "Player B",
          user_photo: "https://example.com/a.png",
          type: "OFFER",
          origin_label: "Centro",
          destination_label: "Quadra",
          seats: 2,
          note: "",
          status: "ACTIVE",
          created_at: serverTimestamp(),
          updated_at: serverTimestamp(),
        }),
    );

    await assertFails(
      asPlayerA(testEnv)
        .doc(`abuse_reports/${UID_PLAYER_A}_player_123`)
        .set({
          reporter_id: UID_PLAYER_A,
          target_type: "player",
          target_id: 123,
          reason: "spam",
          status: "OPEN",
          created_at: serverTimestamp(),
        }),
    );

    await assertFails(
      asPlayerA(testEnv)
        .doc("error_logs/err-r4-long-kind")
        .set({
          kind: "k".repeat(81),
          message: "erro",
          createdAt: serverTimestamp(),
        }),
    );
  });
});

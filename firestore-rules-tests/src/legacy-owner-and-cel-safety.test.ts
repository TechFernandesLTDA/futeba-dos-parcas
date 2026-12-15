import { describe, it, beforeAll, afterAll } from "vitest";
import { assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import {
  initTestEnv,
  asPlayerA,
  asPlayerB,
  seedDoc,
  UID_PLAYER_A,
  UID_PLAYER_B,
} from "./helpers.js";

let testEnv: RulesTestEnvironment;

const LEGACY_GROUP_ID = "legacy-owner-group-001";
const ADMIN_CREATED_GAME_ID = "game-created-by-group-admin-001";
const LEGACY_NO_VIS_GAME_ID = "game-legacy-no-visibility-001";
const WALL_POST_NO_REACTIONS_ID = "wall-post-no-reactions-001";

beforeAll(async () => {
  testEnv = await initTestEnv();

  // Grupo cujo dono (Player A) NAO tem subdocumento groups/{id}/members/{uid},
  // mas Player B e ADMIN ativo e criou jogo GROUP_ONLY.
  await seedDoc(testEnv, `groups/${LEGACY_GROUP_ID}`, {
    name: "Grupo Dono Legado",
    owner_id: UID_PLAYER_A,
    status: "ACTIVE",
    member_count: 2,
  });
  await seedDoc(testEnv, `groups/${LEGACY_GROUP_ID}/members/${UID_PLAYER_B}`, {
    user_id: UID_PLAYER_B,
    role: "ADMIN",
    status: "ACTIVE",
  });

  const futureDate = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000);

  await seedDoc(testEnv, `games/${ADMIN_CREATED_GAME_ID}`, {
    title: "Pelada Admin Grupo",
    owner_id: UID_PLAYER_B,
    group_id: LEGACY_GROUP_ID,
    visibility: "GROUP_ONLY",
    status: "SCHEDULED",
    dateTime: futureDate,
    max_players: 14,
    players_count: 1,
    goalkeepers_count: 0,
    co_organizers: [],
  });
  await seedDoc(testEnv, `games/${ADMIN_CREATED_GAME_ID}/chat/msg-1`, {
    game_id: ADMIN_CREATED_GAME_ID,
    sender_id: UID_PLAYER_B,
    text: "Bora pro jogo",
    created_at: new Date(),
  });
  await seedDoc(testEnv, `games/${ADMIN_CREATED_GAME_ID}/waitlist/wait-1`, {
    game_id: ADMIN_CREATED_GAME_ID,
    user_id: UID_PLAYER_B,
    created_at: new Date(),
  });

  // Jogo FINISHED sem campo vote_result_reactions para validar 1a reacao sem CEL crash
  await seedDoc(testEnv, `games/${LEGACY_NO_VIS_GAME_ID}`, {
    title: "Pelada Antiga",
    owner_id: UID_PLAYER_A,
    status: "LIVE",
    dateTime: futureDate,
    max_players: 10,
    players_count: 2,
    co_organizers: [],
  });
  await seedDoc(testEnv, `confirmations/${LEGACY_NO_VIS_GAME_ID}_${UID_PLAYER_B}`, {
    game_id: LEGACY_NO_VIS_GAME_ID,
    user_id: UID_PLAYER_B,
    status: "CONFIRMED",
  });
  await seedDoc(testEnv, `live_scores/${LEGACY_NO_VIS_GAME_ID}`, {
    game_id: LEGACY_NO_VIS_GAME_ID,
    team1_score: 1,
    team2_score: 0,
  });

  await seedDoc(testEnv, `groups/${LEGACY_GROUP_ID}/wall_posts/${WALL_POST_NO_REACTIONS_ID}`, {
    group_id: LEGACY_GROUP_ID,
    author_id: UID_PLAYER_B,
    author_name: "Admin",
    text: "Aviso do grupo",
    created_at: new Date(),
  });
});

afterAll(async () => {
  await testEnv.cleanup();
});

describe("firestore.rules — dono legado e seguranca CEL em docs parciais", () => {
  it("Dono legado sem members/{uid} le e lista jogo GROUP_ONLY criado por outro admin", async () => {
    const db = asPlayerA(testEnv);
    await assertSucceeds(db.doc(`games/${ADMIN_CREATED_GAME_ID}`).get());
    await assertSucceeds(
      db.collection("games").where("group_id", "==", LEGACY_GROUP_ID).get()
    );
    await assertSucceeds(
      db.collection(`games/${ADMIN_CREATED_GAME_ID}/chat`).get()
    );
    await assertSucceeds(
      db.collection(`games/${ADMIN_CREATED_GAME_ID}/waitlist`).get()
    );
  });

  it("Dono legado le subcolecoes do grupo mesmo sem doc em members/{uid}", async () => {
    const db = asPlayerA(testEnv);
    await assertSucceeds(db.collection(`groups/${LEGACY_GROUP_ID}/members`).get());
    await assertSucceeds(db.collection(`groups/${LEGACY_GROUP_ID}/blocked_players`).get());
    await assertSucceeds(db.collection(`groups/${LEGACY_GROUP_ID}/league_standings`).get());
    await assertSucceeds(db.collection(`groups/${LEGACY_GROUP_ID}/league_seasons`).get());
  });

  it("Dono legado nao pode abrir join_request para o proprio grupo", async () => {
    const db = asPlayerA(testEnv);
    await assertFails(
      db.doc(`groups/${LEGACY_GROUP_ID}/join_requests/req-${UID_PLAYER_A}`).set({
        user_id: UID_PLAYER_A,
        group_id: LEGACY_GROUP_ID,
        status: "PENDING",
        created_at: new Date(),
      })
    );
  });

  it("Player pode criar grupo omitindo campo opcional description", async () => {
    const db = asPlayerA(testEnv);
    await assertSucceeds(
      db.doc("groups/group-no-description").set({
        name: "Pelada Sem Descricao",
        owner_id: UID_PLAYER_A,
        status: "ACTIVE",
        created_at: new Date(),
      })
    );
  });

  it("Primeira reacao em wall_post sem campo reactions nao estoura erro CEL", async () => {
    const db = asPlayerA(testEnv);
    await assertSucceeds(
      db.doc(`groups/${LEGACY_GROUP_ID}/wall_posts/${WALL_POST_NO_REACTIONS_ID}`).update({
        reactions: {
          "🔥": [UID_PLAYER_A],
        },
      })
    );
  });

  it("Jogador confirmado le live_score de jogo legado sem campo visibility", async () => {
    const db = asPlayerB(testEnv);
    await assertSucceeds(db.doc(`live_scores/${LEGACY_NO_VIS_GAME_ID}`).get());
  });
});

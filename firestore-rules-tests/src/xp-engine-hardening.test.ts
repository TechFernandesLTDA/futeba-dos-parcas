/**
 * Testes de Firestore Security Rules — Hardening do Motor de XP
 *
 * Verifica os invariantes adicionados no endurecimento do motor de XP:
 * - DB-01: fieldUnchanged() usa diff().affectedKeys() (FieldValue.delete() negado)
 * - Guarda camelCase em users (autoStrikerRating negado)
 * - Criacao de jogo nao pode pre-injetar mvp_id / worst_player_id / voting_status
 * - Owner nao pode abrir votacao manualmente em FINISHED nem alterar placar/escalacao apos FINISHED
 * - Owner nao pode alterar dateTime ou duration_minutes em update de jogo
 * - dream_team limitado a docId == "current" e <= 11 jogadores
 */

import {describe, it, beforeAll, afterAll} from "vitest";
import {assertFails, assertSucceeds} from "@firebase/rules-unit-testing";
import type {RulesTestEnvironment} from "@firebase/rules-unit-testing";
import {
  deleteField,
  doc,
  serverTimestamp,
  setDoc,
  updateDoc,
} from "firebase/firestore";
import {
  initTestEnv,
  asPlayerA,
  seedDoc,
  UID_PLAYER_A,
  UID_PLAYER_B,
} from "./helpers.js";

let testEnv: RulesTestEnvironment;

const GROUP_QUALIFIED = "group-xp-hardening-001";
const GAME_SCHEDULED = "game-xp-hardening-sched-001";
const GAME_FINISHED = "game-xp-hardening-fin-001";
const futureDate = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000);

beforeAll(async () => {
  testEnv = await initTestEnv();

  await seedDoc(testEnv, `users/${UID_PLAYER_A}`, {
    name: "Jogador Hardening A",
    role: "PLAYER",
    is_searchable: true,
    experience_points: 500,
    reputation_overall_avg: 4.5,
    level: 3,
    milestones_achieved: [],
    created_at: new Date(),
    striker_rating: 3.5,
    mid_rating: 3.0,
    defender_rating: 2.5,
    gk_rating: 1.0,
  });

  await seedDoc(testEnv, `groups/${GROUP_QUALIFIED}`, {
    name: "Grupo XP Hardening",
    owner_id: UID_PLAYER_A,
    status: "ACTIVE",
    member_count: 6,
  });

  await seedDoc(testEnv, `groups/${GROUP_QUALIFIED}/members/${UID_PLAYER_A}`, {
    user_id: UID_PLAYER_A,
    role: "OWNER",
    status: "ACTIVE",
  });

  await seedDoc(testEnv, `games/${GAME_SCHEDULED}`, {
    title: "Jogo Agendado Hardening",
    owner_id: UID_PLAYER_A,
    status: "SCHEDULED",
    visibility: "GROUP_ONLY",
    date_time: futureDate,
    dateTime: futureDate,
    duration_minutes: 60,
    max_players: 14,
    max_goalkeepers: 2,
    players_count: 0,
    goalkeepers_count: 0,
    team1_score: null,
    team2_score: null,
    group_id: GROUP_QUALIFIED,
    co_organizers: [],
    created_at: new Date(),
  });

  await seedDoc(testEnv, `games/${GAME_FINISHED}`, {
    title: "Jogo Encerrado Hardening",
    owner_id: UID_PLAYER_A,
    status: "FINISHED",
    visibility: "GROUP_ONLY",
    date_time: futureDate,
    dateTime: futureDate,
    duration_minutes: 60,
    max_players: 14,
    max_goalkeepers: 2,
    players_count: 10,
    goalkeepers_count: 2,
    team1_score: 3,
    team2_score: 2,
    team1_players: [UID_PLAYER_A],
    team2_players: [UID_PLAYER_B],
    group_id: GROUP_QUALIFIED,
    co_organizers: [],
    voting_status: "CONCLUDED",
    created_at: new Date(),
  });
});

afterAll(async () => {
  await testEnv.cleanup();
});

describe("XP Engine Hardening — Security Rules", () => {
  it("[DB-01] nega FieldValue.delete() em campos protegidos de users", async () => {
    const db = asPlayerA(testEnv);
    const userRef = doc(db, `users/${UID_PLAYER_A}`);

    await assertFails(updateDoc(userRef, {role: deleteField()}));
    await assertFails(updateDoc(userRef, {reputation_overall_avg: deleteField()}));
    await assertFails(updateDoc(userRef, {experience_points: deleteField()}));
  });

  it("nega injeção de autoStrikerRating (camelCase) em users create/update", async () => {
    const db = asPlayerA(testEnv);
    await assertFails(
      updateDoc(doc(db, `users/${UID_PLAYER_A}`), {autoStrikerRating: 5.0}),
    );

    const freshCtx = testEnv
      .authenticatedContext("uid-camel-new-001", {
        role: "PLAYER",
        verified: true,
        profileComplete: true,
      })
      .firestore();

    await assertFails(
      setDoc(doc(freshCtx, "users/uid-camel-new-001"), {
        name: "Novo Jogador",
        role: "PLAYER",
        is_searchable: false,
        experience_points: 0,
        level: 0,
        milestones_achieved: [],
        created_at: new Date(),
        autoStrikerRating: 5.0,
      }),
    );
  });

  it("nega criação de game com pré-injeção de mvp_id ou worst_player_id", async () => {
    const db = asPlayerA(testEnv);
    const baseGame = {
      title: "Jogo Malicioso",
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
      group_id: GROUP_QUALIFIED,
      co_organizers: [],
    };

    await assertFails(
      setDoc(doc(db, "games/game-inject-mvp-001"), {
        ...baseGame,
        mvp_id: UID_PLAYER_A,
      }),
    );
    await assertFails(
      setDoc(doc(db, "games/game-inject-worst-001"), {
        ...baseGame,
        worst_player_id: UID_PLAYER_B,
      }),
    );
  });

  it("nega owner setar voting_status OPEN em game FINISHED", async () => {
    const db = asPlayerA(testEnv);
    await assertFails(
      updateDoc(doc(db, `games/${GAME_FINISHED}`), {voting_status: "OPEN"}),
    );
  });

  it("nega owner alterar dateTime ou duration_minutes de game existente", async () => {
    const db = asPlayerA(testEnv);
    const gameRef = doc(db, `games/${GAME_SCHEDULED}`);

    await assertFails(
      updateDoc(gameRef, {dateTime: new Date(Date.now() + 14 * 86400 * 1000)}),
    );
    await assertFails(updateDoc(gameRef, {duration_minutes: 120}));
  });

  it("nega owner alterar team1_score após game FINISHED", async () => {
    const db = asPlayerA(testEnv);
    await assertFails(
      updateDoc(doc(db, `games/${GAME_FINISHED}`), {team1_score: 10}),
    );
  });

  it("restringe dream_team a docId == 'current' e no máximo 11 jogadores", async () => {
    const db = asPlayerA(testEnv);

    await assertFails(
      setDoc(doc(db, `users/${UID_PLAYER_A}/dream_team/other`), {
        players: [{id: "p1", name: "Jogador 1"}],
      }),
    );

    const twelvePlayers = Array.from({length: 12}, (_, i) => ({
      id: `p-${i}`,
      name: `Jogador ${i}`,
    }));
    await assertFails(
      setDoc(doc(db, `users/${UID_PLAYER_A}/dream_team/current`), {
        players: twelvePlayers,
      }),
    );

    await assertSucceeds(
      setDoc(doc(db, `users/${UID_PLAYER_A}/dream_team/current`), {
        players: twelvePlayers.slice(0, 11),
        created_at: serverTimestamp(),
        updated_at: serverTimestamp(),
      }),
    );
  });
});

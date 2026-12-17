/**
 * Suíte Antifraude, Multi-conta & Jogo Ao Vivo 2027 (Etapa 1).
 *
 * Cobre:
 * 1. Espectadores do grupo e participantes não-confirmados lendo estado ao vivo
 *    (`canViewLiveGameDoc` em `live_scores`, `game_events`, `live_player_stats`, `live_games`).
 * 2. Reações ao vivo na timeline (`game_events/{eventId}`), incluindo null-safety CEL
 *    quando `reactions` ainda não existe ou é `null`, bloqueio de spoofing e imutabilidade dos demais campos.
 * 3. Reabertura pré-jogo `CONFIRMED -> SCHEDULED` mantendo `LIVE` e `FINISHED` bloqueados no cliente.
 * 4. Co-organizadores gerenciando `teams` em `SCHEDULED`/`CONFIRMED` com bloqueio de `score > 0`
 *    no `create` e `update` (fecha Update Bypass pré-LIVE).
 * 5. Bounds de `checkin_radius_meters` e `duration_minutes` em `games.create` +
 *    imutabilidade de horário/local/geofence (`time`, `end_time`, `location_id`, `field_id`,
 *    `location_lat`, `location_lng`, `checkin_radius_meters`) em `games.update` para não-admin.
 * 6. Bloqueio de escrita direta de `was_present` pelo dono em `confirmations` e `games/{id}/confirmations`.
 * 7. Fechamento de `player_stats` para clientes não-admin e bloqueio total (`if false`) de `game_checkin_secrets`.
 */

import { afterAll, beforeAll, describe, it } from "vitest";
import { assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import { deleteField, serverTimestamp } from "firebase/firestore";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import {
  asAdmin,
  asAnon,
  asUser,
  initTestEnv,
  seedDoc,
  seedDocs,
} from "./helpers.js";

let testEnv: RulesTestEnvironment;

const GROUP_ID = "af2027-group-01";
const LOCATION_ACTIVE = "af2027-loc-active";
const LOCATION_OTHER = "af2027-loc-other";
const FIELD_ACTIVE = "af2027-field-active";
const FIELD_OTHER = "af2027-field-other";

const UID_OWNER = "af2027-owner";
const UID_CO_ORG = "af2027-coorg";
const UID_GROUP_SPECTATOR = "af2027-group-spectator";
const UID_REMOVED_MEMBER = "af2027-removed-member";
const UID_CONFIRMED = "af2027-confirmed";
const UID_PENDING_GUEST = "af2027-pending-guest";
const UID_WAITLIST_PARTICIPANT = "af2027-waitlist-participant";
const UID_CANCELLED_GUEST = "af2027-cancelled-guest";
const UID_OUTSIDER = "af2027-outsider";

const GAME_GROUP_LIVE = "af2027-game-group-live";
const GAME_GROUP_DELETED = "af2027-game-group-deleted";
const GAME_PUBLIC_LIVE = "af2027-game-public-live";
const GAME_CONFIRMED = "af2027-game-confirmed";
const GAME_SCHEDULED = "af2027-game-scheduled";
const GAME_FINISHED = "af2027-game-finished";

const EVENT_NO_REACTIONS = "af2027-ev-no-reactions";
const EVENT_NULL_REACTIONS = "af2027-ev-null-reactions";
const EVENT_WITH_FOREIGN_REACTION = "af2027-ev-foreign-reaction";
const EVENT_PUBLIC = "af2027-ev-public";

const FUTURE_DATE = new Date(Date.now() + 3 * 24 * 60 * 60 * 1000);

function baseNewGame(overrides: Record<string, unknown> = {}) {
  return {
    title: "Pelada Antifraude 2027",
    description: "Jogo oficial do grupo",
    owner_id: UID_OWNER,
    co_organizers: [UID_CO_ORG],
    group_id: GROUP_ID,
    status: "SCHEDULED",
    visibility: "GROUP_ONLY",
    dateTime: FUTURE_DATE,
    date_time: FUTURE_DATE,
    date: "2027-02-20",
    time: "20:00",
    end_time: "21:30",
    duration_minutes: 90,
    location_id: LOCATION_ACTIVE,
    field_id: FIELD_ACTIVE,
    location_lat: -23.5505,
    location_lng: -46.6333,
    checkin_radius_meters: 150,
    max_players: 14,
    max_goalkeepers: 2,
    players_count: 0,
    goalkeepers_count: 0,
    team1_score: 0,
    team2_score: 0,
    ...overrides,
  };
}

beforeAll(async () => {
  testEnv = await initTestEnv();

  await seedDocs(testEnv, [
    // Grupo e membros
    {
      path: `groups/${GROUP_ID}`,
      data: {
        name: "Grupo Blindado 2027",
        owner_id: UID_OWNER,
        status: "ACTIVE",
        is_public: false,
      },
    },
    {
      path: `groups/${GROUP_ID}/members/${UID_OWNER}`,
      data: { user_id: UID_OWNER, role: "OWNER", status: "ACTIVE" },
    },
    {
      path: `groups/${GROUP_ID}/members/${UID_GROUP_SPECTATOR}`,
      data: { user_id: UID_GROUP_SPECTATOR, role: "MEMBER", status: "ACTIVE" },
    },
    {
      path: `groups/${GROUP_ID}/members/${UID_REMOVED_MEMBER}`,
      data: { user_id: UID_REMOVED_MEMBER, role: "MEMBER", status: "REMOVED" },
    },

    // Locais e quadras ativos para games.create
    {
      path: `locations/${LOCATION_ACTIVE}`,
      data: {
        name: "Arena Oficial",
        owner_id: UID_OWNER,
        is_active: true,
        publication_status: "PUBLISHED",
      },
    },
    {
      path: `locations/${LOCATION_ACTIVE}/fields/${FIELD_ACTIVE}`,
      data: {
        name: "Quadra 1",
        location_id: LOCATION_ACTIVE,
        is_active: true,
      },
    },
    {
      path: `locations/${LOCATION_OTHER}`,
      data: {
        name: "Arena Alternativa",
        owner_id: UID_OWNER,
        is_active: true,
        publication_status: "PUBLISHED",
      },
    },
    {
      path: `locations/${LOCATION_OTHER}/fields/${FIELD_OTHER}`,
      data: {
        name: "Quadra 2",
        location_id: LOCATION_OTHER,
        is_active: true,
      },
    },

    // Jogos em diferentes estados
    {
      path: `games/${GAME_GROUP_LIVE}`,
      data: baseNewGame({ status: "LIVE" }),
    },
    {
      path: `games/${GAME_GROUP_DELETED}`,
      data: baseNewGame({ status: "LIVE", deleted_at: new Date() }),
    },
    {
      path: `games/${GAME_PUBLIC_LIVE}`,
      data: baseNewGame({
        status: "LIVE",
        visibility: "PUBLIC_OPEN",
        group_id: null,
      }),
    },
    {
      path: `games/${GAME_CONFIRMED}`,
      data: baseNewGame({ status: "CONFIRMED" }),
    },
    {
      path: `games/${GAME_SCHEDULED}`,
      data: baseNewGame({ status: "SCHEDULED" }),
    },
    {
      path: `games/${GAME_FINISHED}`,
      data: baseNewGame({ status: "FINISHED" }),
    },

    // Confirmações do jogo ao vivo GROUP_ONLY
    {
      path: `confirmations/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        user_id: UID_CONFIRMED,
        status: "CONFIRMED",
        was_present: false,
      },
    },
    {
      path: `confirmations/${GAME_GROUP_LIVE}_${UID_PENDING_GUEST}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        user_id: UID_PENDING_GUEST,
        status: "PENDING",
        was_present: false,
      },
    },
    {
      path: `confirmations/${GAME_GROUP_LIVE}_${UID_WAITLIST_PARTICIPANT}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        user_id: UID_WAITLIST_PARTICIPANT,
        status: "WAITLIST",
        was_present: false,
      },
    },
    {
      path: `confirmations/${GAME_GROUP_LIVE}_${UID_CANCELLED_GUEST}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        user_id: UID_CANCELLED_GUEST,
        status: "CANCELLED",
        was_present: false,
      },
    },

    // Confirmações para testes de was_present em SCHEDULED/CONFIRMED/LIVE/FINISHED
    {
      path: `confirmations/${GAME_CONFIRMED}_${UID_CONFIRMED}`,
      data: {
        game_id: GAME_CONFIRMED,
        user_id: UID_CONFIRMED,
        status: "CONFIRMED",
        was_present: false,
      },
    },
    {
      path: `games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_CONFIRMED}`,
      data: {
        game_id: GAME_CONFIRMED,
        user_id: UID_CONFIRMED,
        status: "CONFIRMED",
        was_present: false,
      },
    },
    {
      path: `games/${GAME_GROUP_LIVE}/confirmations/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        user_id: UID_CONFIRMED,
        status: "CONFIRMED",
        was_present: false,
      },
    },

    // Documentos de jogo ao vivo (live_scores, live_player_stats, live_games, game_events)
    {
      path: `live_scores/${GAME_GROUP_LIVE}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        owner_id: UID_OWNER,
        team1_score: 2,
        team2_score: 1,
      },
    },
    {
      path: `live_scores/${GAME_GROUP_DELETED}`,
      data: {
        game_id: GAME_GROUP_DELETED,
        owner_id: UID_OWNER,
        team1_score: 1,
        team2_score: 0,
      },
    },
    {
      path: `live_player_stats/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        player_id: UID_CONFIRMED,
        goals: 2,
        assists: 0,
        saves: 0,
      },
    },
    {
      path: `live_games/${GAME_GROUP_LIVE}`,
      data: {
        owner_id: UID_OWNER,
        status: "LIVE",
      },
    },
    {
      // Sem campo `reactions` (caso real recém-criado por submitLiveGameEvent)
      path: `game_events/${EVENT_NO_REACTIONS}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        type: "GOAL",
        player_id: UID_CONFIRMED,
        created_by: UID_OWNER,
        minute: 12,
        created_at: new Date(),
      },
    },
    {
      // Campo `reactions: null` explícito
      path: `game_events/${EVENT_NULL_REACTIONS}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        type: "SAVE",
        player_id: UID_CONFIRMED,
        created_by: UID_OWNER,
        minute: 18,
        reactions: null,
        created_at: new Date(),
      },
    },
    {
      // Com reação prévia de outro usuário
      path: `game_events/${EVENT_WITH_FOREIGN_REACTION}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        type: "GOAL",
        player_id: UID_CONFIRMED,
        created_by: UID_OWNER,
        minute: 25,
        reactions: {
          "😂": [UID_CONFIRMED],
        },
        created_at: new Date(),
      },
    },
    {
      path: `game_events/${EVENT_PUBLIC}`,
      data: {
        game_id: GAME_PUBLIC_LIVE,
        type: "GOAL",
        player_id: UID_CONFIRMED,
        created_by: UID_OWNER,
        minute: 5,
        created_at: new Date(),
      },
    },

    // Segredo privado de QR check-in
    {
      path: `game_checkin_secrets/${GAME_GROUP_LIVE}`,
      data: {
        game_id: GAME_GROUP_LIVE,
        checkin_qr_token: "secret-qr-token-2027",
      },
    },

    // Estatística pós-jogo
    {
      path: `player_stats/${GAME_FINISHED}_${UID_CONFIRMED}`,
      data: {
        game_id: GAME_FINISHED,
        player_id: UID_CONFIRMED,
        goals: 1,
        assists: 1,
        saves: 0,
      },
    },
  ]);
});

afterAll(async () => {
  await testEnv.cleanup();
});

// ============================================================
// 1. LEITURA AO VIVO POR ESPECTADORES DO GRUPO E PARTICIPANTES
// ============================================================

describe("1. canViewLiveGameDoc — espectadores do grupo e participantes não-confirmados", () => {
  it("membro ativo do grupo (espectador não-confirmado) lê live_scores, game_events e live_player_stats em jogo GROUP_ONLY", async () => {
    const db = asUser(testEnv, UID_GROUP_SPECTATOR);
    await assertSucceeds(db.doc(`live_scores/${GAME_GROUP_LIVE}`).get());
    await assertSucceeds(db.doc(`live_games/${GAME_GROUP_LIVE}`).get());
    await assertSucceeds(
      db.doc(`live_player_stats/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`).get()
    );
    await assertSucceeds(db.doc(`game_events/${EVENT_NO_REACTIONS}`).get());
    await assertSucceeds(
      db
        .collection("game_events")
        .where("game_id", "==", GAME_GROUP_LIVE)
        .get()
    );
  });

  it("co-organizador, convidado PENDING e participante em WAITLIST leem estado ao vivo do jogo GROUP_ONLY", async () => {
    for (const uid of [UID_CO_ORG, UID_PENDING_GUEST, UID_WAITLIST_PARTICIPANT]) {
      const db = asUser(testEnv, uid);
      await assertSucceeds(db.doc(`live_scores/${GAME_GROUP_LIVE}`).get());
      await assertSucceeds(db.doc(`game_events/${EVENT_NO_REACTIONS}`).get());
      await assertSucceeds(
        db.doc(`live_player_stats/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`).get()
      );
    }
  });

  it("visitante externo, ex-membro REMOVED, convidado CANCELLED e anônimo continuam NEGADOS em jogo GROUP_ONLY", async () => {
    for (const uid of [UID_OUTSIDER, UID_REMOVED_MEMBER, UID_CANCELLED_GUEST]) {
      const db = asUser(testEnv, uid);
      await assertFails(db.doc(`live_scores/${GAME_GROUP_LIVE}`).get());
      await assertFails(db.doc(`game_events/${EVENT_NO_REACTIONS}`).get());
      await assertFails(
        db
          .collection("game_events")
          .where("game_id", "==", GAME_GROUP_LIVE)
          .get()
      );
      await assertFails(
        db.doc(`live_player_stats/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`).get()
      );
    }
    await assertFails(asAnon(testEnv).doc(`live_scores/${GAME_GROUP_LIVE}`).get());
  });

  it("jogo GROUP_ONLY soft-deleted nega leitura ao vivo para membro do grupo, mas permite admin", async () => {
    await assertFails(
      asUser(testEnv, UID_GROUP_SPECTATOR).doc(`live_scores/${GAME_GROUP_DELETED}`).get()
    );
    await assertSucceeds(
      asAdmin(testEnv).doc(`live_scores/${GAME_GROUP_DELETED}`).get()
    );
  });
});

// ============================================================
// 2. REAÇÕES AO VIVO NA TIMELINE (game_events)
// ============================================================

describe("2. game_events — reações ao vivo null-safe e blindagem do evento", () => {
  it("espectador do grupo reage, troca emoji e desreage quando `reactions` ainda não existe no doc", async () => {
    const ref = asUser(testEnv, UID_GROUP_SPECTATOR).doc(
      `game_events/${EVENT_NO_REACTIONS}`
    );

    await assertSucceeds(
      ref.update({
        reactions: { "🔥": [UID_GROUP_SPECTATOR] },
      })
    );
    await assertSucceeds(
      ref.update({
        "reactions.🔥": [],
        "reactions.⚽": [UID_GROUP_SPECTATOR],
      })
    );
    await assertSucceeds(
      ref.update({
        "reactions.⚽": [],
      })
    );
  });

  it("funciona também quando `reactions` foi gravado como `null` e em jogo público para visitante autenticado", async () => {
    await assertSucceeds(
      asUser(testEnv, UID_CONFIRMED)
        .doc(`game_events/${EVENT_NULL_REACTIONS}`)
        .update({
          reactions: { "👏": [UID_CONFIRMED] },
        })
    );
    await assertSucceeds(
      asUser(testEnv, UID_OUTSIDER)
        .doc(`game_events/${EVENT_PUBLIC}`)
        .update({
          reactions: { "👑": [UID_OUTSIDER] },
        })
    );
  });

  it("bloqueia apagar reação alheia, forjar UID de terceiro, emoji inválido, deleteField() ou alterar campos do evento", async () => {
    const spectatorDb = asUser(testEnv, UID_GROUP_SPECTATOR);
    const ref = spectatorDb.doc(`game_events/${EVENT_WITH_FOREIGN_REACTION}`);

    // Tentar remover reação de UID_CONFIRMED
    await assertFails(ref.update({ reactions: {} }));
    await assertFails(ref.update({ "reactions.😂": [] }));

    // Tentar forjar reação em nome de outro jogador
    await assertFails(ref.update({ "reactions.🔥": [UID_OWNER] }));

    // Emoji fora da whitelist
    await assertFails(
      ref.update({
        reactions: { "😂": [UID_CONFIRMED], "❤️": [UID_GROUP_SPECTATOR] },
      })
    );

    // Deletar campo reactions ou setar null
    await assertFails(ref.update({ reactions: deleteField() }));
    await assertFails(ref.update({ reactions: null }));

    // Tentar contrabandear alteração de minute/type junto com reação válida
    await assertFails(
      ref.update({
        "reactions.🔥": [UID_GROUP_SPECTATOR],
        minute: 99,
      })
    );
  });

  it("bloqueia reação em jogo GROUP_ONLY por usuário sem permissão de visualização ao vivo", async () => {
    await assertFails(
      asUser(testEnv, UID_OUTSIDER)
        .doc(`game_events/${EVENT_NO_REACTIONS}`)
        .update({
          reactions: { "🔥": [UID_OUTSIDER] },
        })
    );
    await assertFails(
      asUser(testEnv, UID_REMOVED_MEMBER)
        .doc(`game_events/${EVENT_NO_REACTIONS}`)
        .update({
          reactions: { "🔥": [UID_REMOVED_MEMBER] },
        })
    );
  });
});

// ============================================================
// 3. TRANSIÇÕES DE STATUS EM GAMES E FORMAÇÃO DE TEAMS
// ============================================================

describe("3. games & teams — reabertura CONFIRMED -> SCHEDULED, co-organizador e score == 0", () => {
  it("owner e co-organizador podem reabrir lista pré-jogo (CONFIRMED -> SCHEDULED) e voltar a CONFIRMED", async () => {
    await assertSucceeds(
      asUser(testEnv, UID_OWNER)
        .doc(`games/${GAME_CONFIRMED}`)
        .update({ status: "SCHEDULED" })
    );
    await assertSucceeds(
      asUser(testEnv, UID_CO_ORG)
        .doc(`games/${GAME_CONFIRMED}`)
        .update({ status: "CONFIRMED" })
    );
    await assertSucceeds(
      asUser(testEnv, UID_CO_ORG)
        .doc(`games/${GAME_CONFIRMED}`)
        .update({ status: "SCHEDULED" })
    );
    // Restaura CONFIRMED para os próximos testes
    await assertSucceeds(
      asUser(testEnv, UID_OWNER)
        .doc(`games/${GAME_CONFIRMED}`)
        .update({ status: "CONFIRMED" })
    );
  });

  it("mantém LIVE e FINISHED 100% bloqueados para transição direta pelo cliente (ida e volta)", async () => {
    const ownerDb = asUser(testEnv, UID_OWNER);
    await assertFails(ownerDb.doc(`games/${GAME_CONFIRMED}`).update({ status: "LIVE" }));
    await assertFails(ownerDb.doc(`games/${GAME_CONFIRMED}`).update({ status: "FINISHED" }));
    await assertFails(ownerDb.doc(`games/${GAME_GROUP_LIVE}`).update({ status: "SCHEDULED" }));
    await assertFails(ownerDb.doc(`games/${GAME_GROUP_LIVE}`).update({ status: "CONFIRMED" }));
    await assertFails(ownerDb.doc(`games/${GAME_GROUP_LIVE}`).update({ status: "FINISHED" }));
    await assertFails(ownerDb.doc(`games/${GAME_FINISHED}`).update({ status: "SCHEDULED" }));
    await assertFails(ownerDb.doc(`games/${GAME_FINISHED}`).update({ status: "CONFIRMED" }));
  });

  it("co-organizador pode criar, atualizar e deletar teams em SCHEDULED/CONFIRMED com score omitido, null ou 0", async () => {
    const coOrgDb = asUser(testEnv, UID_CO_ORG);

    await assertSucceeds(
      coOrgDb.doc("teams/af2027-team-coorg-1").set({
        game_id: GAME_CONFIRMED,
        name: "Time Co-Org A",
        players: [UID_CONFIRMED],
        score: 0,
      })
    );
    await assertSucceeds(
      coOrgDb.doc("teams/af2027-team-coorg-1").update({
        name: "Time Co-Org A Editado",
        score: null,
      })
    );
    await assertSucceeds(coOrgDb.doc("teams/af2027-team-coorg-1").delete());
  });

  it("bloqueia pré-carregar score > 0 em teams tanto no create quanto no update (owner e co-organizador)", async () => {
    const ownerDb = asUser(testEnv, UID_OWNER);
    const coOrgDb = asUser(testEnv, UID_CO_ORG);

    await assertFails(
      ownerDb.doc("teams/af2027-team-score-create").set({
        game_id: GAME_CONFIRMED,
        name: "Time Fraudado",
        players: [UID_CONFIRMED],
        score: 99,
      })
    );

    await assertSucceeds(
      ownerDb.doc("teams/af2027-team-score-update").set({
        game_id: GAME_CONFIRMED,
        name: "Time Limpo",
        players: [UID_CONFIRMED],
        score: 0,
      })
    );

    await assertFails(
      ownerDb.doc("teams/af2027-team-score-update").update({
        score: 99,
      })
    );
    await assertFails(
      coOrgDb.doc("teams/af2027-team-score-update").update({
        score: 1,
      })
    );
  });

  it("bloqueia co-organizador de criar, atualizar ou deletar teams quando o jogo já está LIVE ou FINISHED", async () => {
    await seedDoc(testEnv, "teams/af2027-team-live", {
      game_id: GAME_GROUP_LIVE,
      name: "Time Ao Vivo",
      players: [UID_CONFIRMED],
      score: 0,
    });
    const coOrgDb = asUser(testEnv, UID_CO_ORG);

    await assertFails(
      coOrgDb.doc("teams/af2027-team-live-new").set({
        game_id: GAME_GROUP_LIVE,
        name: "Time Extra Live",
        players: [],
        score: 0,
      })
    );
    await assertFails(
      coOrgDb.doc("teams/af2027-team-live").update({
        name: "Time Alterado Live",
      })
    );
    await assertFails(coOrgDb.doc("teams/af2027-team-live").delete());
  });
});

// ============================================================
// 4. ANTIFRAUDE EM GAMES (GEOFENCE/HORÁRIO), CONFIRMATIONS,
//    PLAYER_STATS E GAME_CHECKIN_SECRETS
// ============================================================

describe("4. blindagem antifraude — games, confirmations, player_stats e game_checkin_secrets", () => {
  it("games.create valida bounds de checkin_radius_meters (0 < r <= 300) e duration_minutes (int 15..360)", async () => {
    const ownerDb = asUser(testEnv, UID_OWNER);

    // Válidos
    await assertSucceeds(
      ownerDb.doc("games/af2027-create-valid-bounds").set(
        baseNewGame({
          checkin_radius_meters: 300,
          duration_minutes: 15,
        })
      )
    );
    await assertSucceeds(
      ownerDb.doc("games/af2027-create-null-bounds").set(
        baseNewGame({
          checkin_radius_meters: null,
          duration_minutes: null,
        })
      )
    );

    // Inválidos: checkin_radius_meters
    await assertFails(
      ownerDb
        .doc("games/af2027-create-radius-zero")
        .set(baseNewGame({ checkin_radius_meters: 0 }))
    );
    await assertFails(
      ownerDb
        .doc("games/af2027-create-radius-negative")
        .set(baseNewGame({ checkin_radius_meters: -50 }))
    );
    await assertFails(
      ownerDb
        .doc("games/af2027-create-radius-huge")
        .set(baseNewGame({ checkin_radius_meters: 301 }))
    );
    await assertFails(
      ownerDb
        .doc("games/af2027-create-radius-str")
        .set(baseNewGame({ checkin_radius_meters: "100" }))
    );

    // Inválidos: duration_minutes
    await assertFails(
      ownerDb
        .doc("games/af2027-create-dur-short")
        .set(baseNewGame({ duration_minutes: 14 }))
    );
    await assertFails(
      ownerDb
        .doc("games/af2027-create-dur-long")
        .set(baseNewGame({ duration_minutes: 361 }))
    );
    await assertFails(
      ownerDb
        .doc("games/af2027-create-dur-float")
        .set(baseNewGame({ duration_minutes: 60.5 }))
    );
    await assertFails(
      ownerDb
        .doc("games/af2027-create-dur-str")
        .set(baseNewGame({ duration_minutes: "90" }))
    );
  });

  it("games.update bloqueia mutação direta de horário, local e geofence por owner/co-organizador sem quebrar updates legítimos", async () => {
    const ownerDb = asUser(testEnv, UID_OWNER);
    const coOrgDb = asUser(testEnv, UID_CO_ORG);
    const gameRef = ownerDb.doc(`games/${GAME_SCHEDULED}`);

    // Update legítimo sem tocar nos campos imutáveis continua funcionando
    await assertSucceeds(
      gameRef.update({
        status: "SCHEDULED",
        title: "Título Atualizado Sem Reagendar",
        description: "Descrição legítima",
      })
    );

    // Cada campo protegido de horário/geofence falha para owner e co-organizador
    const forbiddenPatches: Array<Record<string, unknown>> = [
      { status: "SCHEDULED", time: "22:00" },
      { status: "SCHEDULED", end_time: "23:30" },
      { status: "SCHEDULED", location_id: LOCATION_OTHER },
      { status: "SCHEDULED", field_id: FIELD_OTHER },
      { status: "SCHEDULED", location_lat: -22.9068 },
      { status: "SCHEDULED", location_lng: -43.1729 },
      { status: "SCHEDULED", checkin_radius_meters: 250 },
    ];

    for (const patch of forbiddenPatches) {
      await assertFails(gameRef.update(patch));
      await assertFails(coOrgDb.doc(`games/${GAME_SCHEDULED}`).update(patch));
    }

    // Admin global mantém capacidade administrativa
    await assertSucceeds(
      asAdmin(testEnv)
        .doc(`games/${GAME_SCHEDULED}`)
        .update({ checkin_radius_meters: 200 })
    );
  });

  it("bloqueia dono de gravar was_present diretamente em confirmations raiz e subcoleção games/{id}/confirmations", async () => {
    const ownerDb = asUser(testEnv, UID_OWNER);

    // Root confirmations (CONFIRMED e LIVE)
    await assertFails(
      ownerDb.doc(`confirmations/${GAME_CONFIRMED}_${UID_CONFIRMED}`).update({
        was_present: true,
        updated_at: serverTimestamp(),
      })
    );
    await assertFails(
      ownerDb.doc(`confirmations/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`).update({
        was_present: true,
        updated_at: serverTimestamp(),
      })
    );

    // Subcoleção games/{gameId}/confirmations (CONFIRMED e LIVE)
    await assertFails(
      ownerDb
        .doc(`games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_CONFIRMED}`)
        .update({
          was_present: true,
          updated_at: serverTimestamp(),
        })
    );
    await assertFails(
      ownerDb
        .doc(`games/${GAME_GROUP_LIVE}/confirmations/${GAME_GROUP_LIVE}_${UID_CONFIRMED}`)
        .update({
          was_present: true,
          updated_at: serverTimestamp(),
        })
    );

    // Campos operacionais legítimos do owner (ex.: goalkeeper / payment_status) continuam permitidos
    await assertSucceeds(
      ownerDb.doc(`confirmations/${GAME_CONFIRMED}_${UID_CONFIRMED}`).update({
        payment_status: "PAID",
        updated_at: serverTimestamp(),
      })
    );
    await assertSucceeds(
      ownerDb
        .doc(`games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_CONFIRMED}`)
        .update({
          goalkeeper: true,
          updated_at: serverTimestamp(),
        })
    );

    // Admin global continua podendo na subcoleção onde já era permitido
    await assertSucceeds(
      asAdmin(testEnv)
        .doc(`games/${GAME_CONFIRMED}/confirmations/${GAME_CONFIRMED}_${UID_CONFIRMED}`)
        .update({
          was_present: true,
          updated_at: serverTimestamp(),
        })
    );
  });

  it("bloqueia escrita direta em player_stats por dono/co-organizador/jogador", async () => {
    for (const uid of [UID_OWNER, UID_CO_ORG, UID_CONFIRMED]) {
      const db = asUser(testEnv, uid);
      await assertFails(
        db.doc(`player_stats/af2027-stat-${uid}`).set({
          game_id: GAME_FINISHED,
          player_id: UID_CONFIRMED,
          goals: 5,
          assists: 2,
          saves: 0,
        })
      );
      await assertFails(
        db.doc(`player_stats/${GAME_FINISHED}_${UID_CONFIRMED}`).update({
          goals: 99,
        })
      );
      await assertFails(
        db.doc(`player_stats/${GAME_FINISHED}_${UID_CONFIRMED}`).delete()
      );
    }
  });

  it("game_checkin_secrets é 100% inacessível (read e write) para qualquer cliente, inclusive admin client", async () => {
    const clients = [
      asAnon(testEnv),
      asUser(testEnv, UID_OUTSIDER),
      asUser(testEnv, UID_CONFIRMED),
      asUser(testEnv, UID_OWNER),
      asAdmin(testEnv),
    ];

    for (const db of clients) {
      await assertFails(db.doc(`game_checkin_secrets/${GAME_GROUP_LIVE}`).get());
      await assertFails(db.collection("game_checkin_secrets").get());
      await assertFails(
        db.doc("game_checkin_secrets/af2027-new-secret").set({
          checkin_qr_token: "forged-token",
        })
      );
      await assertFails(
        db.doc(`game_checkin_secrets/${GAME_GROUP_LIVE}`).update({
          checkin_qr_token: "overwritten-token",
        })
      );
      await assertFails(
        db.doc(`game_checkin_secrets/${GAME_GROUP_LIVE}`).delete()
      );
    }
  });
});

import { describe, it, beforeAll, afterAll } from "vitest";
import { assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import {
  UID_PLAYER_A,
  UID_PLAYER_B,
  initTestEnv,
  asAdmin,
  asFieldOwner,
  asPlayerA,
  asPlayerB,
  asAnon,
  seedDocs,
} from "./helpers.js";

const LOCATION_ID = "loc-community-001";
const REPORT_ID = "price-report-001";
const VALIDATION_ID = "cross-val-001";
const CLAIM_ID = "claim-001";

let testEnv: RulesTestEnvironment;

beforeAll(async () => {
  testEnv = await initTestEnv();
  await seedDocs(testEnv, [
    {
      path: `locations/${LOCATION_ID}`,
      data: {
        name: "Arena Comunidade Test",
        city: "São Paulo",
        state: "SP",
        owner_id: UID_PLAYER_A,
        is_active: true,
        community_status: "COMMUNITY_DRAFT",
        community_intelligence_score: 48,
        freshness_score: 90,
        created_at: new Date(),
      },
    },
    {
      path: `locations/${LOCATION_ID}/price_reports/${REPORT_ID}`,
      data: {
        location_id: LOCATION_ID,
        reporter_uid: UID_PLAYER_A,
        modality: "SOCIETY",
        time_slot: "WEEKDAY_NIGHT",
        hourly_price: 240,
        per_player_price: 20,
        players_estimate: 12,
        has_checkin_evidence: true,
        contributor_tier: "OLHEIRO",
        weight: 2.0,
        created_at: new Date(),
      },
    },
    {
      path: `locations/${LOCATION_ID}/cross_validations/${VALIDATION_ID}`,
      data: {
        location_id: LOCATION_ID,
        validator_uid: UID_PLAYER_B,
        attribute: "lighting",
        vote: "CONFIRM",
        suggested_value: true,
        has_checkin_evidence: false,
        has_scheduled_game_signal: true,
        contributor_tier: "BOLEIRO_VERIFICADO",
        weight: 1.25,
        consensus_status: "PENDING",
        created_at: new Date(),
      },
    },
    {
      path: `venue_contributor_stats/${UID_PLAYER_A}`,
      data: {
        uid: UID_PLAYER_A,
        display_name: "Boleiro Alpha",
        photo_url: null,
        points: 120,
        trust_score: 65,
        tier: "BOLEIRO_VERIFICADO",
        accuracy_rate: 0.9,
        accepted_count: 9,
        rejected_count: 1,
        venues_created: 1,
        prices_reported: 4,
        validations_count: 6,
        updated_at: new Date(),
      },
    },
    {
      path: `location_ownership_claims/${CLAIM_ID}`,
      data: {
        location_id: LOCATION_ID,
        location_name: "Arena Comunidade Test",
        claimant_uid: UID_PLAYER_A,
        owner_name: "Dono Teste",
        role: "OWNER",
        phone: "11999998888",
        email: "dono@arena.test",
        cnpj: null,
        proof_note: "Conta oficial da arena",
        status: "PENDING_REVIEW",
        traction_snapshot: {
          games_count: 12,
          reviews_count: 5,
          contributors_count: 3,
          intelligence_score: 48,
        },
        support_email: "contato@techfernandes.com.br",
        created_at: new Date(),
        updated_at: new Date(),
      },
    },
  ]);
});

afterAll(async () => {
  await testEnv.cleanup();
});

describe("locations/{locationId}/price_reports — regras", () => {
  const docPath = `locations/${LOCATION_ID}/price_reports/${REPORT_ID}`;
  const newPath = `locations/${LOCATION_ID}/price_reports/client-hack`;

  it("permite leitura por usuarios autenticados", async () => {
    await assertSucceeds(asPlayerA(testEnv).doc(docPath).get());
    await assertSucceeds(asPlayerB(testEnv).doc(docPath).get());
    await assertSucceeds(asFieldOwner(testEnv).doc(docPath).get());
    await assertSucceeds(asAdmin(testEnv).doc(docPath).get());
  });

  it("nega leitura por usuario anonimo", async () => {
    await assertFails(asAnon(testEnv).doc(docPath).get());
  });

  it("nega create, update e delete direto pelo cliente (incluindo admin)", async () => {
    await assertFails(asPlayerA(testEnv).doc(newPath).set({ hourly_price: 100 }));
    await assertFails(asPlayerB(testEnv).doc(docPath).update({ hourly_price: 999 }));
    await assertFails(asFieldOwner(testEnv).doc(docPath).delete());
    await assertFails(asAdmin(testEnv).doc(newPath).set({ hourly_price: 100 }));
    await assertFails(asAdmin(testEnv).doc(docPath).update({ hourly_price: 999 }));
    await assertFails(asAdmin(testEnv).doc(docPath).delete());
  });
});

describe("locations/{locationId}/cross_validations — regras", () => {
  const docPath = `locations/${LOCATION_ID}/cross_validations/${VALIDATION_ID}`;
  const newPath = `locations/${LOCATION_ID}/cross_validations/client-hack`;

  it("permite leitura por usuarios autenticados", async () => {
    await assertSucceeds(asPlayerA(testEnv).doc(docPath).get());
    await assertSucceeds(asPlayerB(testEnv).doc(docPath).get());
    await assertSucceeds(asAdmin(testEnv).doc(docPath).get());
  });

  it("nega leitura por usuario anonimo", async () => {
    await assertFails(asAnon(testEnv).doc(docPath).get());
  });

  it("nega escrita direta pelo cliente (incluindo admin)", async () => {
    await assertFails(asPlayerA(testEnv).doc(newPath).set({ vote: "CONFIRM" }));
    await assertFails(asPlayerB(testEnv).doc(docPath).update({ consensus_status: "AUTO_APPROVED" }));
    await assertFails(asFieldOwner(testEnv).doc(docPath).delete());
    await assertFails(asAdmin(testEnv).doc(newPath).set({ vote: "CONFIRM" }));
    await assertFails(asAdmin(testEnv).doc(docPath).delete());
  });
});

describe("venue_contributor_stats — regras", () => {
  const docPath = `venue_contributor_stats/${UID_PLAYER_A}`;
  const newPath = `venue_contributor_stats/${UID_PLAYER_B}`;

  it("permite leitura por usuarios autenticados", async () => {
    await assertSucceeds(asPlayerA(testEnv).doc(docPath).get());
    await assertSucceeds(asPlayerB(testEnv).doc(docPath).get());
    await assertSucceeds(asAdmin(testEnv).doc(docPath).get());
  });

  it("nega leitura por usuario anonimo", async () => {
    await assertFails(asAnon(testEnv).doc(docPath).get());
  });

  it("nega escrita direta pelo cliente (incluindo dono e admin)", async () => {
    await assertFails(asPlayerA(testEnv).doc(docPath).update({ points: 99999, tier: "EMBAIXADOR" }));
    await assertFails(asPlayerB(testEnv).doc(newPath).set({ points: 5000, tier: "EMBAIXADOR" }));
    await assertFails(asAdmin(testEnv).doc(docPath).update({ points: 99999 }));
    await assertFails(asAdmin(testEnv).doc(docPath).delete());
  });
});

describe("location_ownership_claims — regras", () => {
  const docPath = `location_ownership_claims/${CLAIM_ID}`;
  const newPath = "location_ownership_claims/claim-hack";

  it("permite leitura pelo solicitante (claimant_uid) e por admin", async () => {
    await assertSucceeds(asPlayerA(testEnv).doc(docPath).get());
    await assertSucceeds(asAdmin(testEnv).doc(docPath).get());
  });

  it("nega leitura por terceiros, field owner nao solicitante e anonimos", async () => {
    await assertFails(asPlayerB(testEnv).doc(docPath).get());
    await assertFails(asFieldOwner(testEnv).doc(docPath).get());
    await assertFails(asAnon(testEnv).doc(docPath).get());
  });

  it("nega escrita direta pelo cliente (incluindo solicitante e admin)", async () => {
    await assertFails(asPlayerA(testEnv).doc(docPath).update({ status: "APPROVED" }));
    await assertFails(asPlayerA(testEnv).doc(newPath).set({ claimant_uid: UID_PLAYER_A, status: "PENDING_REVIEW" }));
    await assertFails(asPlayerB(testEnv).doc(docPath).delete());
    await assertFails(asAdmin(testEnv).doc(docPath).update({ status: "APPROVED" }));
    await assertFails(asAdmin(testEnv).doc(newPath).set({ claimant_uid: UID_PLAYER_A, status: "APPROVED" }));
    await assertFails(asAdmin(testEnv).doc(docPath).delete());
  });
});

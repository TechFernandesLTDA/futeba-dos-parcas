/**
 * Testes de Firestore Security Rules — Melhorias de Locais (Location 20)
 *
 * Cobre:
 * - locations/{locationId}/blackouts: leitura autenticada, escrita para owner/manager/admin,
 *   negação para terceiros e formatos inválidos de data/hora/reason
 * - locations/{locationId}/correction_reports: create/delete negados no cliente, leitura para
 *   reporter/owner/manager/admin (negada a terceiros), update de status para owner/manager/admin
 *   (negada ao reporter e em campos protegidos)
 * - locations/{locationId}: proteção contra forja de campos computados pelo backend
 *   (profile_completeness_score, is_partner_verified, etc.) e permissão dos metadados
 *   editáveis pelo owner (opening_hours_by_day, rain_policy, allowed_footwear, ball_provided,
 *   bibs_provided, photo_categories)
 * - fields/{fieldId} (subcoleção e raiz): suporte a pricing_rules (list <= 20) para owner/manager/admin
 */

import { describe, it, beforeAll, afterAll } from "vitest";
import { assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import { serverTimestamp } from "firebase/firestore";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import {
  initTestEnv,
  asAdmin,
  asFieldOwner,
  asPlayerA,
  asPlayerB,
  asPlayerC,
  asAnon,
  seedDoc,
  UID_ADMIN,
  UID_FIELD_OWNER,
  UID_PLAYER_A,
  UID_PLAYER_B,
  UID_PLAYER_C,
} from "./helpers.js";

let testEnv: RulesTestEnvironment;

const LOC_OWNER_A = "loc-enh-owner-a";
const FIELD_SUB_ID = "field-enh-sub-001";
const FIELD_ROOT_ID = "field-enh-root-001";
const BLACKOUT_SEEDED_ID = "blackout-seeded-001";
const REPORT_SEEDED_ID = "report-seeded-001";

beforeAll(async () => {
  testEnv = await initTestEnv();

  // Local com UID_FIELD_OWNER como dono e UID_PLAYER_A como manager
  await seedDoc(testEnv, `locations/${LOC_OWNER_A}`, {
    name: "Arena Location 20",
    owner_id: UID_FIELD_OWNER,
    managers: [UID_PLAYER_A],
    is_active: true,
    is_verified: true,
    publication_status: "PUBLISHED",
    subscription_status: "ACTIVE",
    commercial_status: "ACTIVE",
    rating: 4.6,
    latitude: -25.43,
    longitude: -49.27,
    profile_completeness_score: 70,
    is_partner_verified: false,
    created_at: new Date(),
  });

  await seedDoc(testEnv, `locations/${LOC_OWNER_A}/fields/${FIELD_SUB_ID}`, {
    name: "Quadra 1",
    location_id: LOC_OWNER_A,
    type: "SOCIETY",
    is_active: true,
    created_at: new Date(),
  });

  await seedDoc(testEnv, `fields/${FIELD_ROOT_ID}`, {
    name: "Quadra Legada",
    location_id: LOC_OWNER_A,
    type: "FUTSAL",
    is_active: true,
    created_at: new Date(),
  });

  await seedDoc(testEnv, `locations/${LOC_OWNER_A}/blackouts/${BLACKOUT_SEEDED_ID}`, {
    field_id: FIELD_SUB_ID,
    date: "2026-12-20",
    start_time: "10:00",
    end_time: "12:00",
    reason: "Manutenção programada",
    created_at: new Date(),
  });

  await seedDoc(testEnv, `locations/${LOC_OWNER_A}/correction_reports/${REPORT_SEEDED_ID}`, {
    location_id: LOC_OWNER_A,
    reporter_user_id: UID_PLAYER_B,
    field_key: "whatsapp",
    suggested_value: "41999998888",
    notes: "Novo telefone na fachada",
    has_checkin_evidence: true,
    status: "PENDING",
    created_at: new Date(),
    updated_at: new Date(),
  });
});

afterAll(async () => {
  await testEnv.cleanup();
});

// ============================================================
// BLACKOUTS
// ============================================================

describe("locations/blackouts — leitura, escrita e validação", () => {
  const blackoutsCol = `locations/${LOC_OWNER_A}/blackouts`;

  it("usuário autenticado pode ler blackouts e anônimo é negado", async () => {
    await assertSucceeds(asPlayerC(testEnv).doc(`${blackoutsCol}/${BLACKOUT_SEEDED_ID}`).get());
    await assertFails(asAnon(testEnv).doc(`${blackoutsCol}/${BLACKOUT_SEEDED_ID}`).get());
  });

  it("owner, manager e admin podem criar, atualizar e deletar blackouts válidos", async () => {
    await assertSucceeds(
      asFieldOwner(testEnv).doc(`${blackoutsCol}/blk-owner`).set({
        field_id: FIELD_SUB_ID,
        date: "2026-12-21",
        start_time: "08:00",
        end_time: "10:30",
        reason: "Troca de rede",
      })
    );
    await assertSucceeds(
      asPlayerA(testEnv).doc(`${blackoutsCol}/blk-manager`).set({
        field_id: FIELD_SUB_ID,
        date: "2026-12-22",
        start_time: "14:00",
        end_time: "16:00",
      })
    );
    await assertSucceeds(
      asPlayerA(testEnv).doc(`${blackoutsCol}/blk-manager`).update({
        end_time: "17:00",
        reason: "Evento fechado",
      })
    );
    await assertSucceeds(
      asAdmin(testEnv).doc(`${blackoutsCol}/blk-admin`).set({
        field_id: FIELD_SUB_ID,
        date: "2026-12-23",
        start_time: "00:00",
        end_time: "23:59",
      })
    );

    await assertSucceeds(asFieldOwner(testEnv).doc(`${blackoutsCol}/blk-owner`).delete());
    await assertSucceeds(asPlayerA(testEnv).doc(`${blackoutsCol}/blk-manager`).delete());
    await assertSucceeds(asAdmin(testEnv).doc(`${blackoutsCol}/blk-admin`).delete());
  });

  it("não-owner/não-manager e anônimo NÃO podem criar, atualizar ou deletar blackouts", async () => {
    await assertFails(
      asPlayerC(testEnv).doc(`${blackoutsCol}/blk-outsider`).set({
        field_id: FIELD_SUB_ID,
        date: "2026-12-24",
        start_time: "10:00",
        end_time: "12:00",
      })
    );
    await assertFails(
      asPlayerC(testEnv).doc(`${blackoutsCol}/${BLACKOUT_SEEDED_ID}`).update({
        reason: "Invasão",
      })
    );
    await assertFails(asPlayerC(testEnv).doc(`${blackoutsCol}/${BLACKOUT_SEEDED_ID}`).delete());
    await assertFails(asAnon(testEnv).doc(`${blackoutsCol}/${BLACKOUT_SEEDED_ID}`).delete());
  });

  it("rejeita formatos inválidos de data, horário e reason acima de 200 chars", async () => {
    const ownerDb = asFieldOwner(testEnv);

    // Data inválida
    await assertFails(
      ownerDb.doc(`${blackoutsCol}/blk-bad-date`).set({
        field_id: FIELD_SUB_ID,
        date: "20/12/2026",
        start_time: "10:00",
        end_time: "12:00",
      })
    );

    // start_time inválido (hora >= 24)
    await assertFails(
      ownerDb.doc(`${blackoutsCol}/blk-bad-start`).set({
        field_id: FIELD_SUB_ID,
        date: "2026-12-20",
        start_time: "25:00",
        end_time: "23:00",
      })
    );

    // end_time inválido (sem zero à esquerda / minutos >= 60)
    await assertFails(
      ownerDb.doc(`${blackoutsCol}/blk-bad-end`).set({
        field_id: FIELD_SUB_ID,
        date: "2026-12-20",
        start_time: "09:00",
        end_time: "12:60",
      })
    );

    // reason > 200 chars
    await assertFails(
      ownerDb.doc(`${blackoutsCol}/blk-bad-reason`).set({
        field_id: FIELD_SUB_ID,
        date: "2026-12-20",
        start_time: "09:00",
        end_time: "12:00",
        reason: "x".repeat(201),
      })
    );
  });
});

// ============================================================
// CORRECTION REPORTS
// ============================================================

describe("locations/correction_reports — leitura, create bloqueado e moderação", () => {
  const reportsCol = `locations/${LOC_OWNER_A}/correction_reports`;

  it("nega criação direta no cliente (até para admin) e deleção direta", async () => {
    const payload = {
      location_id: LOC_OWNER_A,
      reporter_user_id: UID_PLAYER_B,
      field_key: "phone",
      suggested_value: "4133334444",
      status: "PENDING",
    };

    await assertFails(asPlayerB(testEnv).doc(`${reportsCol}/rep-client-1`).set(payload));
    await assertFails(asFieldOwner(testEnv).doc(`${reportsCol}/rep-client-2`).set(payload));
    await assertFails(asAdmin(testEnv).doc(`${reportsCol}/rep-client-3`).set(payload));

    await assertFails(asPlayerB(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).delete());
    await assertFails(asFieldOwner(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).delete());
    await assertFails(asAdmin(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).delete());
  });

  it("permite leitura para reporter, owner, manager e admin; nega para terceiros e anônimo", async () => {
    await assertSucceeds(asPlayerB(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).get());
    await assertSucceeds(asFieldOwner(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).get());
    await assertSucceeds(asPlayerA(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).get());
    await assertSucceeds(asAdmin(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).get());

    await assertFails(asPlayerC(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).get());
    await assertFails(asAnon(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).get());
  });

  it("permite update de status para owner, manager e admin; nega para reporter e terceiros", async () => {
    await assertFails(
      asPlayerB(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).update({
        status: "APPROVED",
        updated_at: serverTimestamp(),
      })
    );
    await assertFails(
      asPlayerC(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).update({
        status: "REJECTED",
      })
    );

    await assertSucceeds(
      asFieldOwner(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).update({
        status: "APPROVED",
        updated_at: serverTimestamp(),
        reviewed_by: UID_FIELD_OWNER,
      })
    );
    await assertSucceeds(
      asPlayerA(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).update({
        status: "REJECTED",
        updated_at: serverTimestamp(),
        reviewed_by: UID_PLAYER_A,
      })
    );
    await assertSucceeds(
      asAdmin(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).update({
        status: "PENDING",
        updated_at: serverTimestamp(),
        reviewed_by: UID_ADMIN,
      })
    );
  });

  it("nega update de campos não permitidos ou status inválido em correction_reports", async () => {
    await assertFails(
      asFieldOwner(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).update({
        status: "INVALID_STATUS",
      })
    );
    await assertFails(
      asFieldOwner(testEnv).doc(`${reportsCol}/${REPORT_SEEDED_ID}`).update({
        status: "APPROVED",
        has_checkin_evidence: false,
      })
    );
  });
});

// ============================================================
// LOCATIONS — METADADOS EDITÁVEIS E CAMPOS PROTEGIDOS
// ============================================================

describe("locations — proteção de enriquecimento e metadados do owner", () => {
  it("owner e manager podem atualizar metadados operacionais válidos", async () => {
    await assertSucceeds(
      asFieldOwner(testEnv).doc(`locations/${LOC_OWNER_A}`).update({
        opening_hours_by_day: {
          mon: { open: "08:00", close: "23:00", closed: false },
          sun: { open: "09:00", close: "18:00", closed: true },
        },
        rain_policy: "FREE_RESCHEDULE",
        allowed_footwear: ["SOCIETY", "FUTSAL"],
        ball_provided: true,
        bibs_provided: false,
        photo_categories: {
          pitch: ["https://example.com/pitch.jpg"],
        },
      })
    );

    await assertSucceeds(
      asPlayerA(testEnv).doc(`locations/${LOC_OWNER_A}`).update({
        rain_policy: "COVERED",
        ball_provided: false,
      })
    );
  });

  it("rejeita valores/tipos inválidos nos metadados operacionais do owner", async () => {
    const ownerDb = asFieldOwner(testEnv);

    await assertFails(
      ownerDb.doc(`locations/${LOC_OWNER_A}`).update({
        rain_policy: "ANYTHING",
      })
    );
    await assertFails(
      ownerDb.doc(`locations/${LOC_OWNER_A}`).update({
        allowed_footwear: Array.from({ length: 11 }, (_, i) => `TYPE_${i}`),
      })
    );
    await assertFails(
      ownerDb.doc(`locations/${LOC_OWNER_A}`).update({
        ball_provided: "sim",
      })
    );
  });

  it("não-admin NÃO pode forjar profile_completeness_score ou is_partner_verified no create/update", async () => {
    const ownerDb = asFieldOwner(testEnv);

    // Create com tentativa de forja
    await assertFails(
      ownerDb.doc("locations/loc-forge-create-score").set({
        name: "Arena Forjada",
        owner_id: UID_FIELD_OWNER,
        is_active: true,
        is_verified: false,
        profile_completeness_score: 100,
      })
    );
    await assertFails(
      ownerDb.doc("locations/loc-forge-create-partner").set({
        name: "Arena Parceira Forjada",
        owner_id: UID_FIELD_OWNER,
        is_active: true,
        is_verified: false,
        is_partner_verified: true,
      })
    );

    // Update com tentativa de forja (owner e manager)
    await assertFails(
      ownerDb.doc(`locations/${LOC_OWNER_A}`).update({
        profile_completeness_score: 100,
      })
    );
    await assertFails(
      ownerDb.doc(`locations/${LOC_OWNER_A}`).update({
        is_partner_verified: true,
      })
    );
    await assertFails(
      asPlayerA(testEnv).doc(`locations/${LOC_OWNER_A}`).update({
        rating_pitch: 5.0,
        gps_checkin_reliability: 0.99,
      })
    );

    // Admin pode atualizar campos de enriquecimento
    await assertSucceeds(
      asAdmin(testEnv).doc(`locations/${LOC_OWNER_A}`).update({
        profile_completeness_score: 95,
        is_partner_verified: true,
      })
    );
  });
});

// ============================================================
// FIELDS — PRICING RULES
// ============================================================

describe("fields — pricing_rules na subcoleção e na coleção raiz", () => {
  const validRules = [
    { label: "Horário normal", hourlyPriceCents: 15000, appliesTo: "AVULSO" },
    { label: "Horário nobre", hourlyPriceCents: 20000, appliesTo: "PRIME" },
  ];

  it("owner e manager podem escrever pricing_rules válidas na subcoleção fields", async () => {
    await assertSucceeds(
      asFieldOwner(testEnv).doc(`locations/${LOC_OWNER_A}/fields/${FIELD_SUB_ID}`).update({
        pricing_rules: validRules,
      })
    );
    await assertSucceeds(
      asPlayerA(testEnv).doc(`locations/${LOC_OWNER_A}/fields/field-enh-sub-new`).set({
        name: "Quadra 2",
        location_id: LOC_OWNER_A,
        type: "SOCIETY",
        is_active: true,
        pricing_rules: validRules,
      })
    );
  });

  it("owner pode escrever pricing_rules válidas na coleção raiz fields", async () => {
    await assertSucceeds(
      asFieldOwner(testEnv).doc(`fields/${FIELD_ROOT_ID}`).update({
        pricing_rules: validRules,
      })
    );
  });

  it("rejeita pricing_rules inválidas (> 20 itens ou não-lista) e nega terceiros", async () => {
    const tooManyRules = Array.from({ length: 21 }, (_, i) => ({
      label: `Regra ${i}`,
      hourlyPriceCents: 10000,
    }));

    await assertFails(
      asFieldOwner(testEnv).doc(`locations/${LOC_OWNER_A}/fields/${FIELD_SUB_ID}`).update({
        pricing_rules: tooManyRules,
      })
    );
    await assertFails(
      asFieldOwner(testEnv).doc(`fields/${FIELD_ROOT_ID}`).update({
        pricing_rules: "invalid",
      })
    );
    await assertFails(
      asPlayerC(testEnv).doc(`locations/${LOC_OWNER_A}/fields/${FIELD_SUB_ID}`).update({
        pricing_rules: validRules,
      })
    );
  });
});

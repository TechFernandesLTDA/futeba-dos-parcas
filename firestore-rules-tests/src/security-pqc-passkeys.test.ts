import { afterAll, beforeAll, describe, it } from "vitest";
import { assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import {
  asAdmin,
  asAnon,
  asPlayerA,
  asPlayerB,
  initTestEnv,
  seedDocs,
  UID_PLAYER_A,
} from "./helpers.js";

let testEnv: RulesTestEnvironment;

const UID_OWNER = UID_PLAYER_A;
const GAME_ID = "game-pqc-001";
const CHALLENGE_ID = "challenge-001";
const CREDENTIAL_ID = "cred-001";
const SESSION_ID = "session-001";
const EVENT_ID = "event-001";

beforeAll(async () => {
  testEnv = await initTestEnv();
  await seedDocs(testEnv, [
    {
      path: `webauthn_challenges/${CHALLENGE_ID}`,
      data: { challenge: "random-b64", userId: UID_OWNER, expiresAt: new Date() },
    },
    {
      path: `passkey_index/${CREDENTIAL_ID}`,
      data: { userId: UID_OWNER, createdAt: new Date() },
    },
    {
      path: `game_validation_proofs/${GAME_ID}`,
      data: { gameId: GAME_ID, algorithm: "ML-DSA-65", signature: "sig-b64", createdAt: new Date() },
    },
    {
      path: `users_private/${UID_OWNER}/security/totp`,
      data: { envelope: "enc-pqc", version: 1 },
    },
    {
      path: `users_private/${UID_OWNER}/security/recovery_codes`,
      data: { hashes: ["hash1", "hash2"] },
    },
    {
      path: `users_private/${UID_OWNER}/passkeys/${CREDENTIAL_ID}`,
      data: { credentialId: CREDENTIAL_ID, label: "MacBook Touch ID", createdAt: new Date() },
    },
    {
      path: `users_private/${UID_OWNER}/sessions/${SESSION_ID}`,
      data: { sessionId: SESSION_ID, device: "Chrome macOS", active: true, createdAt: new Date() },
    },
    {
      path: `users_private/${UID_OWNER}/security_events/${EVENT_ID}`,
      data: { eventId: EVENT_ID, type: "PASSKEY_ADDED", createdAt: new Date() },
    },
  ]);
});

afterAll(async () => {
  await testEnv.cleanup();
});

describe("webauthn_challenges e passkey_index — somente Admin SDK", () => {
  for (const [collection, docId] of [
    ["webauthn_challenges", CHALLENGE_ID],
    ["passkey_index", CREDENTIAL_ID],
  ] as const) {
    it(`nega read (get/list) e write (set/update/delete) em ${collection} para anônimo, autenticado e admin`, async () => {
      const contexts = [
        { name: "anônimo", db: asAnon(testEnv) },
        { name: "autenticado", db: asPlayerA(testEnv) },
        { name: "admin", db: asAdmin(testEnv) },
      ];

      for (const { db } of contexts) {
        const ref = db.doc(`${collection}/${docId}`);
        await assertFails(ref.get());
        await assertFails(db.collection(collection).get());
        await assertFails(ref.set({ forged: true }));
        await assertFails(ref.update({ forged: true }));
        await assertFails(ref.delete());
      }
    });
  }
});

describe("game_validation_proofs — leitura autenticada, escrita somente Admin SDK", () => {
  it("autenticado pode ler documento e listar coleção", async () => {
    await assertSucceeds(asPlayerA(testEnv).doc(`game_validation_proofs/${GAME_ID}`).get());
    await assertSucceeds(asPlayerB(testEnv).collection("game_validation_proofs").get());
    await assertSucceeds(asAdmin(testEnv).doc(`game_validation_proofs/${GAME_ID}`).get());
  });

  it("anônimo não pode ler nem listar", async () => {
    await assertFails(asAnon(testEnv).doc(`game_validation_proofs/${GAME_ID}`).get());
    await assertFails(asAnon(testEnv).collection("game_validation_proofs").get());
  });

  it("ninguém pode criar, atualizar ou deletar (anônimo, autenticado ou admin)", async () => {
    for (const db of [asAnon(testEnv), asPlayerA(testEnv), asAdmin(testEnv)]) {
      const existingRef = db.doc(`game_validation_proofs/${GAME_ID}`);
      const newRef = db.doc("game_validation_proofs/game-pqc-new");
      await assertFails(newRef.set({ gameId: "game-pqc-new", signature: "fake" }));
      await assertFails(existingRef.set({ gameId: GAME_ID, signature: "tampered" }));
      await assertFails(existingRef.update({ signature: "tampered" }));
      await assertFails(existingRef.delete());
    }
  });
});

describe("users_private/{uid}/security — negação total", () => {
  it("nega read e write até para o próprio dono, outro usuário, anônimo e admin", async () => {
    for (const db of [asAnon(testEnv), asPlayerA(testEnv), asPlayerB(testEnv), asAdmin(testEnv)]) {
      const totpRef = db.doc(`users_private/${UID_OWNER}/security/totp`);
      const recoveryRef = db.doc(`users_private/${UID_OWNER}/security/recovery_codes`);
      const colRef = db.collection(`users_private/${UID_OWNER}/security`);

      await assertFails(totpRef.get());
      await assertFails(recoveryRef.get());
      await assertFails(colRef.get());
      await assertFails(totpRef.set({ envelope: "hacked" }));
      await assertFails(totpRef.update({ envelope: "hacked" }));
      await assertFails(totpRef.delete());
      await assertFails(db.doc(`users_private/${UID_OWNER}/security/new_doc`).set({ secret: true }));
    }
  });
});

describe("users_private/{uid}/passkeys, sessions e security_events — dono lê, ninguém escreve", () => {
  for (const [subcollection, docId] of [
    ["passkeys", CREDENTIAL_ID],
    ["sessions", SESSION_ID],
    ["security_events", EVENT_ID],
  ] as const) {
    const basePath = `users_private/${UID_OWNER}/${subcollection}`;

    it(`${subcollection}: dono pode ler documento e listar subcoleção`, async () => {
      await assertSucceeds(asPlayerA(testEnv).doc(`${basePath}/${docId}`).get());
      await assertSucceeds(asPlayerA(testEnv).collection(basePath).get());
    });

    it(`${subcollection}: outro usuário, admin e anônimo não podem ler nem listar`, async () => {
      for (const db of [asPlayerB(testEnv), asAdmin(testEnv), asAnon(testEnv)]) {
        await assertFails(db.doc(`${basePath}/${docId}`).get());
        await assertFails(db.collection(basePath).get());
      }
    });

    it(`${subcollection}: ninguém pode criar, atualizar ou deletar (incluindo dono e admin)`, async () => {
      for (const db of [asPlayerA(testEnv), asPlayerB(testEnv), asAdmin(testEnv), asAnon(testEnv)]) {
        const existingRef = db.doc(`${basePath}/${docId}`);
        const newRef = db.doc(`${basePath}/new-item`);
        await assertFails(newRef.set({ created: true }));
        await assertFails(existingRef.set({ overwritten: true }));
        await assertFails(existingRef.update({ mutated: true }));
        await assertFails(existingRef.delete());
      }
    });
  }
});

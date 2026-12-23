import { describe, it, beforeAll, afterAll } from "vitest";
import { assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import {
  UID_PLAYER_A,
  initTestEnv,
  asAdmin,
  asPlayerA,
  asPlayerB,
  asAnon,
  seedDocs,
} from "./helpers.js";

const LOCATION_ID = "loc-self-service-001";
const PHOTO_ID = "photo-001";
const POST_ID = "post-001";

let testEnv: RulesTestEnvironment;

beforeAll(async () => {
  testEnv = await initTestEnv();
  await seedDocs(testEnv, [
    {
      path: `locations/${LOCATION_ID}`,
      data: {
        name: "Arena Autogestão Test",
        city: "Curitiba",
        state: "PR",
        owner_id: UID_PLAYER_A,
        is_active: true,
        community_status: "COMMUNITY_DRAFT",
        created_at: new Date(),
      },
    },
    {
      path: `locations/${LOCATION_ID}/community_photos/${PHOTO_ID}`,
      data: {
        location_id: LOCATION_ID,
        uploader_uid: UID_PLAYER_A,
        photo_url: `https://firebasestorage.googleapis.com/v0/b/test/o/locations%2F${LOCATION_ID}%2Fcommunity_photos%2F${UID_PLAYER_A}%2F123.jpg?alt=media`,
        category: "PITCH",
        status: "PENDING",
        confirm_weight: 0,
        reject_weight: 0,
        created_at: new Date(),
      },
    },
    {
      path: `locations/${LOCATION_ID}/community_posts/${POST_ID}`,
      data: {
        location_id: LOCATION_ID,
        author_uid: UID_PLAYER_A,
        author_name: "Boleiro Alpha",
        type: "RESENHA",
        message: "Gramado muito bom hoje à noite!",
        status: "ACTIVE",
        likes_count: 0,
        flags_count: 0,
        created_at: new Date(),
      },
    },
  ]);
});

afterAll(async () => {
  await testEnv.cleanup();
});

describe("locations/{locationId}/community_photos", () => {
  it("allows authenticated users to read", async () => {
    const db = asPlayerB(testEnv);
    await assertSucceeds(
      db.doc(`locations/${LOCATION_ID}/community_photos/${PHOTO_ID}`).get(),
    );
  });

  it("denies unauthenticated read", async () => {
    const db = asAnon(testEnv);
    await assertFails(
      db.doc(`locations/${LOCATION_ID}/community_photos/${PHOTO_ID}`).get(),
    );
  });

  it("denies client create, update, delete even for admin token", async () => {
    const playerDb = asPlayerA(testEnv);
    const adminDb = asAdmin(testEnv);
    const ref = `locations/${LOCATION_ID}/community_photos/new-photo`;
    await assertFails(playerDb.doc(ref).set({ status: "APPROVED" }));
    await assertFails(
      playerDb
        .doc(`locations/${LOCATION_ID}/community_photos/${PHOTO_ID}`)
        .update({ status: "APPROVED" }),
    );
    await assertFails(
      adminDb
        .doc(`locations/${LOCATION_ID}/community_photos/${PHOTO_ID}`)
        .delete(),
    );
  });
});

describe("locations/{locationId}/community_posts", () => {
  it("allows authenticated users to read", async () => {
    const db = asPlayerB(testEnv);
    await assertSucceeds(
      db.doc(`locations/${LOCATION_ID}/community_posts/${POST_ID}`).get(),
    );
  });

  it("denies unauthenticated read", async () => {
    const db = asAnon(testEnv);
    await assertFails(
      db.doc(`locations/${LOCATION_ID}/community_posts/${POST_ID}`).get(),
    );
  });

  it("denies client create, update, delete even for admin token", async () => {
    const playerDb = asPlayerA(testEnv);
    const adminDb = asAdmin(testEnv);
    const ref = `locations/${LOCATION_ID}/community_posts/new-post`;
    await assertFails(playerDb.doc(ref).set({ message: "hack" }));
    await assertFails(
      playerDb
        .doc(`locations/${LOCATION_ID}/community_posts/${POST_ID}`)
        .update({ status: "HIDDEN_BY_COMMUNITY" }),
    );
    await assertFails(
      adminDb
        .doc(`locations/${LOCATION_ID}/community_posts/${POST_ID}`)
        .delete(),
    );
  });
});

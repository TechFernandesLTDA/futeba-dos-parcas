import {
  FakeStore,
  FakeTimestamp,
  FakeTransaction,
  FieldPath,
  FieldValue,
  createFakeAdmin,
} from "../xp-golden/fake-firestore";

const store = new FakeStore();
const fakeAdmin = createFakeAdmin(store);
const baseFirestore = fakeAdmin.firestore();

(FakeTransaction.prototype as unknown as {
  getAll: (...refs: Array<{get: () => Promise<unknown>}>) => Promise<unknown[]>;
}).getAll = function(...refs: Array<{get: () => Promise<unknown>}>) {
  return Promise.all(refs.map((ref) => ref.get()));
};
(baseFirestore as unknown as {
  bulkWriter: () => {
    set: (
      ref: {set: (data: any, opts?: any) => Promise<unknown>},
      data: any,
      opts?: any
    ) => Promise<unknown>;
    delete: (ref: {delete: () => Promise<unknown>}) => Promise<unknown>;
    close: () => Promise<void>;
  };
}).bulkWriter = () => ({
  set: (ref, data, opts) => ref.set(data, opts),
  delete: (ref) => ref.delete(),
  close: async () => undefined,
});

const mockVerifyIdToken = jest.fn();
const mockGetUser = jest.fn();
const mockUpdateUser = jest.fn();
const mockRevokeRefreshTokens = jest.fn();
const mockSetCustomUserClaims = jest.fn();

jest.mock("firebase-admin", () => fakeAdmin);

jest.mock("firebase-admin/firestore", () => ({
  FieldValue,
  Timestamp: FakeTimestamp,
  FieldPath,
}));

jest.mock("../../src/_db", () => ({
  db: () => baseFirestore,
}));

jest.mock("../../src/middleware/rate-limiter", () => ({
  checkRateLimit: jest.fn(async () => ({
    allowed: true,
    remaining: 5,
    resetAt: new Date(Date.now() + 3600_000),
  })),
}));

jest.mock("../../src/utils/firebase-lazy", () => ({
  getAuth: () => ({
    verifyIdToken: mockVerifyIdToken,
    getUser: mockGetUser,
    updateUser: mockUpdateUser,
    revokeRefreshTokens: mockRevokeRefreshTokens,
    setCustomUserClaims: mockSetCustomUserClaims,
  }),
}));

jest.mock("firebase-functions/v2/https", () => ({
  onCall: (_config: unknown, handler: unknown) => handler,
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

jest.mock("firebase-functions/v2", () => ({
  logger: {info: jest.fn(), warn: jest.fn(), error: jest.fn()},
}));

import {
  assertRecentTargetPhoneProof,
  completeAccountMerge,
  mergeUserStreakRecords,
  missingCanonicalProfileFields,
  opaqueRequestId,
  requestAccountMerge,
  strongestUserRole,
} from "../../src/auth/account-merge";
import {hashPhoneIdentity} from "../../src/validation/phone-identity";

type AnyCallable = (req: unknown) => Promise<any>;

describe("Stage 1 — Multi-Account Mode B, Role Priority, Schema Fallbacks & user_streaks", () => {
  const TEST_SALT = "0123456789abcdef0123456789abcdef";
  const previousSalt = process.env.CPF_SALT;

  beforeEach(() => {
    store.reset();
    jest.clearAllMocks();
    process.env.CPF_SALT = TEST_SALT;
  });

  afterAll(() => {
    process.env.CPF_SALT = previousSalt;
  });

  test("strongestUserRole preserva ADMIN > FIELD_OWNER > PLAYER", () => {
    expect(strongestUserRole("PLAYER", "FIELD_OWNER")).toBe("FIELD_OWNER");
    expect(strongestUserRole("FIELD_OWNER", "ADMIN", "PLAYER")).toBe("ADMIN");
    expect(strongestUserRole(undefined, null, "")).toBe("PLAYER");
  });

  test("missingCanonicalProfileFields preenche todos os campos reais do schema ausentes ou zerados no destino", () => {
    const source = {
      nickname: "Canhotinha",
      preferred_position: "MID",
      preferred_field_types: ["SOCIETY", "FUTSAL"],
      favorite_team: "Corinthians",
      striker_rating: 4.5,
      mid_rating: 4.0,
      defender_rating: 3.0,
      gk_rating: 1.5,
      dominant_foot: "LEFT",
      primary_position: "MID",
      secondary_position: "STRIKER",
      play_style: "PLAYMAKER",
    };
    const target = {
      nickname: null,
      preferred_position: "",
      preferred_field_types: [],
      favorite_team: null,
      striker_rating: 0,
      mid_rating: 3.5, // já preenchido no destino -> preservado
      defender_rating: 0,
      gk_rating: 0,
      dominant_foot: null,
    };

    const fallback = missingCanonicalProfileFields(source, target);
    expect(fallback).toEqual({
      nickname: "Canhotinha",
      preferred_position: "MID",
      preferred_field_types: ["SOCIETY", "FUTSAL"],
      favorite_team: "Corinthians",
      striker_rating: 4.5,
      defender_rating: 3.0,
      gk_rating: 1.5,
      dominant_foot: "LEFT",
      primary_position: "MID",
      secondary_position: "STRIKER",
      play_style: "PLAYMAKER",
    });
    expect(fallback.mid_rating).toBeUndefined();
  });

  test("mergeUserStreakRecords mantém best_streak máximo e current_streak válido mais recente", () => {
    const merged = mergeUserStreakRecords(
      {
        user_id: "src",
        current_streak: 6,
        longest_streak: 9,
        last_game_date: "2026-11-20",
        streak_started_at: "2026-10-01",
      },
      {
        user_id: "tgt",
        current_streak: 2,
        longest_streak: 4,
        last_game_date: "2026-11-05",
        streak_started_at: "2026-10-29",
      },
      "tgt"
    );

    expect(merged).toMatchObject({
      user_id: "tgt",
      current_streak: 6,
      longest_streak: 9,
      best_streak: 9,
      last_game_date: "2026-11-20",
      streak_started_at: "2026-10-01",
      merged_from_alias: true,
    });
  });

  test("Modo B Self-Service aceita google.com/apple.com/password recentes quando destino já tem telefone + CPF verificados e bloqueia CPFs divergentes", async () => {
    const nowSec = Math.floor(Date.now() / 1000);

    // Sem opções verificadas, google.com continua rejeitado
    expect(() =>
      assertRecentTargetPhoneProof(
        {auth_time: nowSec - 60, firebase: {sign_in_provider: "google.com"}},
        nowSec
      )
    ).toThrow("Confirme novamente o telefone");

    // Com telefone + CPF verificados e auth_time <= 15 min, aceita provedores primários
    for (const provider of ["google.com", "apple.com", "password"]) {
      expect(() =>
        assertRecentTargetPhoneProof(
          {auth_time: nowSec - 120, firebase: {sign_in_provider: provider}},
          nowSec,
          {targetHasVerifiedPhone: true, targetHasVerifiedCpf: true}
        )
      ).not.toThrow();
    }

    // requestAccountMerge end-to-end em Modo B (google.com)
    mockVerifyIdToken.mockResolvedValue({
      uid: "srcUid",
      iat: nowSec - 30,
    });
    mockGetUser.mockImplementation(async (uid: string) => {
      if (uid === "srcUid") {
        return {
          uid: "srcUid",
          disabled: false,
          email: "old@futeba.com",
          phoneNumber: undefined,
          providerData: [{providerId: "password"}],
        };
      }
      return {
        uid: "tgtUid",
        disabled: false,
        email: "main@futeba.com",
        phoneNumber: "+5511998887766",
        providerData: [{providerId: "google.com"}, {providerId: "phone"}],
      };
    });

    store.seed("users/srcUid", {id: "srcUid", role: "FIELD_OWNER"});
    store.seed("users/tgtUid", {id: "tgtUid", role: "PLAYER"});
    store.seed("users_private/tgtUid", {
      cpfHash: "cpf-hash-same",
      cpfVerifiedAt: FakeTimestamp.fromMillis(Date.now() - 86_400_000),
    });

    const validSourceToken = "a".repeat(40);
    const mergeReqRes = await (requestAccountMerge as unknown as AnyCallable)({
      auth: {
        uid: "tgtUid",
        token: {
          iat: nowSec - 20,
          auth_time: nowSec - 60,
          firebase: {sign_in_provider: "google.com"},
        },
      },
      data: {sourceIdToken: validSourceToken},
    });

    expect(mergeReqRes).toEqual({
      success: true,
      requestId: opaqueRequestId("srcUid", "tgtUid"),
      status: "ready",
    });
    expect(
      store.docs.get(`account_merge_requests/${mergeReqRes.requestId}`)?.proofs
    ).toMatchObject({
      targetProofMode: "verified_target_session",
    });

    // Bloqueia quando source possui CPF diferente
    store.seed("users_private/srcUid", {
      cpfHash: "cpf-hash-different",
    });
    await expect(
      (requestAccountMerge as unknown as AnyCallable)({
        auth: {
          uid: "tgtUid",
          token: {
            iat: nowSec - 20,
            auth_time: nowSec - 60,
            firebase: {sign_in_provider: "google.com"},
          },
        },
        data: {sourceIdToken: validSourceToken},
      })
    ).rejects.toMatchObject({
      code: "failed-precondition",
      message: expect.stringContaining("CPFs diferentes"),
    });
  });

  test("completeAccountMerge preserva maior role (FIELD_OWNER/ADMIN), migra user_streaks + fallbacks do schema e remove streak da origem", async () => {
    const requestId = opaqueRequestId("srcUid", "tgtUid");
    const phone = "+5511998887766";
    const phoneHash = hashPhoneIdentity(phone, TEST_SALT);

    store.seed(`account_merge_requests/${requestId}`, {
      sourceUid: "srcUid",
      targetUid: "tgtUid",
      status: "ready",
      proofExpiresAt: FakeTimestamp.fromMillis(Date.now() + 10 * 60_000),
    });
    store.seed("users/srcUid", {
      id: "srcUid",
      role: "FIELD_OWNER",
      nickname: "Maestro",
      favorite_team: "Santos",
      striker_rating: 4.8,
      dominant_foot: "RIGHT",
      play_style: "BALANCED",
      experience_points: 150,
    });
    store.seed("users/tgtUid", {
      id: "tgtUid",
      role: "PLAYER",
      nickname: null,
      striker_rating: 0,
      experience_points: 200,
    });
    store.seed("users_private/tgtUid", {
      cpfHash: "cpf-hash-1",
      cpfVerifiedAt: FakeTimestamp.fromMillis(Date.now() - 10_000),
      phoneHash,
    });
    store.seed("cpf_index/cpf-hash-1", {uid: "tgtUid"});
    store.seed(`phone_index/${phoneHash}`, {uid: "tgtUid"});
    store.seed("user_streaks/srcUid", {
      user_id: "srcUid",
      current_streak: 5,
      longest_streak: 8,
      last_game_date: "2026-12-10",
      streak_started_at: "2026-11-01",
    });
    store.seed("user_streaks/tgtUid", {
      user_id: "tgtUid",
      current_streak: 2,
      longest_streak: 3,
      last_game_date: "2026-11-25",
      streak_started_at: "2026-11-18",
    });

    mockGetUser.mockImplementation(async (uid: string) => {
      if (uid === "srcUid") {
        return {
          uid: "srcUid",
          disabled: false,
          email: "src@futeba.com",
          customClaims: {role: "FIELD_OWNER"},
          providerData: [],
        };
      }
      return {
        uid: "tgtUid",
        disabled: false,
        email: "tgt@futeba.com",
        phoneNumber: phone,
        customClaims: {role: "PLAYER", verified: false},
        providerData: [{providerId: "phone"}],
      };
    });

    const result = await (completeAccountMerge as unknown as AnyCallable)({
      auth: {uid: "tgtUid", token: {}},
      data: {requestId},
    });

    expect(result).toMatchObject({
      success: true,
      status: "completed",
      alreadyCompleted: false,
    });

    // Role maior preservada em users/{targetUid} E em customClaims
    expect(store.docs.get("users/tgtUid")).toMatchObject({
      role: "FIELD_OWNER",
      nickname: "Maestro",
      favorite_team: "Santos",
      striker_rating: 4.8,
      dominant_foot: "RIGHT",
      play_style: "BALANCED",
      experience_points: 350,
    });
    expect(mockSetCustomUserClaims).toHaveBeenCalledWith(
      "tgtUid",
      expect.objectContaining({
        role: "FIELD_OWNER",
        verified: true,
        profileComplete: true,
      })
    );

    // user_streaks mesclado no destino e deletado na origem
    expect(store.docs.get("user_streaks/srcUid")).toBeUndefined();
    expect(store.docs.get("user_streaks/tgtUid")).toMatchObject({
      user_id: "tgtUid",
      current_streak: 5,
      longest_streak: 8,
      best_streak: 8,
      last_game_date: "2026-12-10",
      merged_from_alias: true,
    });
    expect(
      store.docs.get(`account_merge_requests/${requestId}`)?.manifest
    ).toMatchObject({
      userStreaksMerged: 1,
    });
  });
});

jest.mock("firebase-functions/v2", () => ({
  logger: {
    error: jest.fn(),
    warn: jest.fn(),
    info: jest.fn(),
  },
}));

jest.mock("firebase-functions/v2/https", () => {
  class MockHttpsError extends Error {
    code: string;
    details?: unknown;
    constructor(code: string, message: string, details?: unknown) {
      super(message);
      this.name = "HttpsError";
      this.code = code;
      this.details = details;
    }
  }
  return { HttpsError: MockHttpsError };
});

import { logger } from "firebase-functions/v2";
import { HttpsError } from "firebase-functions/v2/https";
import {
  assertGameShape,
  hasStatusString,
  isGameShape,
  isRecord,
  isSafeDocId,
  requireSafeDocId,
} from "../src/validation/guards";

describe("validation/guards", () => {
  beforeEach(() => {
    jest.clearAllMocks();
  });

  describe("isRecord", () => {
    it("returns true for plain objects and false for null, primitives, and arrays", () => {
      expect(isRecord({})).toBe(true);
      expect(isRecord({ a: 1 })).toBe(true);
      expect(isRecord(null)).toBe(false);
      expect(isRecord(undefined)).toBe(false);
      expect(isRecord([])).toBe(false);
      expect(isRecord(["a"])).toBe(false);
      expect(isRecord("str")).toBe(false);
      expect(isRecord(42)).toBe(false);
      expect(isRecord(true)).toBe(false);
    });
  });

  describe("requireSafeDocId", () => {
    it("accepts and trims valid Firestore document IDs", () => {
      expect(requireSafeDocId("game_123-abc", "gameId")).toBe("game_123-abc");
      expect(requireSafeDocId("  user_uid_42  ", "userId")).toBe("user_uid_42");
      expect(requireSafeDocId("a".repeat(128), "id")).toHaveLength(128);
    });

    it("rejects non-strings, empty strings, and overly long IDs", () => {
      for (const bad of [null, undefined, 123, {}, [], "", "   ", "a".repeat(129)]) {
        expect(() => requireSafeDocId(bad, "gameId")).toThrow(HttpsError);
        try {
          requireSafeDocId(bad, "gameId");
        } catch (err) {
          expect((err as HttpsError).code).toBe("invalid-argument");
        }
      }
    });

    it("rejects path traversal and reserved Firestore path characters", () => {
      const dangerous = [
        "../secret",
        "games/123",
        "foo\\bar",
        ".",
        "..",
        "a.b",
        "a..b",
        "prefix/../../other",
      ];
      for (const id of dangerous) {
        expect(() => requireSafeDocId(id, "docId")).toThrow(HttpsError);
      }
    });
  });

  describe("isSafeDocId", () => {
    it("accepts valid Firestore document IDs and respects custom maxLength", () => {
      expect(isSafeDocId("game_123-abc")).toBe(true);
      expect(isSafeDocId("evt.cloud.123")).toBe(true);
      expect(isSafeDocId("a".repeat(256), 256)).toBe(true);
    });

    it("rejects empty, non-string, oversized, and path-traversal IDs", () => {
      for (const bad of [null, undefined, 123, "", "   ", "a".repeat(129), "../secret", "a/b", "a\\b", ".", ".."]) {
        expect(isSafeDocId(bad)).toBe(false);
      }
      expect(isSafeDocId("a".repeat(257), 256)).toBe(false);
    });
  });

  describe("isGameShape & hasStatusString & assertGameShape", () => {
    it("validates game shapes correctly", () => {
      expect(isGameShape({ status: "SCHEDULED", owner_id: "u1" })).toBe(true);
      expect(isGameShape({ status: "SCHEDULED" })).toBe(false);
      expect(isGameShape({ owner_id: "u1" })).toBe(false);
      expect(isGameShape(null)).toBe(false);

      expect(hasStatusString({ status: "LIVE" })).toBe(true);
      expect(hasStatusString({ status: 123 })).toBe(false);
      expect(hasStatusString([])).toBe(false);
    });

    it("assertGameShape passes on valid shape and throws failed-precondition on invalid shape", () => {
      expect(() =>
        assertGameShape({ status: "SCHEDULED", owner_id: "u1" }, "test-ctx"),
      ).not.toThrow();

      expect(() => assertGameShape({ status: "SCHEDULED" }, "test-ctx")).toThrow(
        HttpsError,
      );
      expect(logger.error).toHaveBeenCalled();
    });
  });
});

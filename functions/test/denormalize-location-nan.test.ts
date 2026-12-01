const mockDocUpdate = jest.fn();
const mockBatchUpdate = jest.fn();
const mockBatchCommit = jest.fn();
const mockPageGet = jest.fn();

const mockQuery = {
  orderBy: jest.fn().mockReturnThis(),
  limit: jest.fn().mockReturnThis(),
  startAfter: jest.fn().mockReturnThis(),
  get: () => mockPageGet(),
};

const mockDb = {
  doc: jest.fn(() => ({
    update: (data: unknown) => mockDocUpdate(data),
  })),
  collection: jest.fn(() => mockQuery),
  batch: jest.fn(() => ({
    update: (ref: unknown, data: unknown) => mockBatchUpdate(ref, data),
    commit: () => mockBatchCommit(),
  })),
};

jest.mock("firebase-admin", () => ({
  firestore: jest.fn(() => mockDb),
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldPath: {
    documentId: jest.fn(() => "__name__"),
  },
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
  },
}));

jest.mock("firebase-functions/v2/firestore", () => ({
  onDocumentWritten: jest.fn((_opts: unknown, handler: unknown) => handler),
}));

jest.mock("firebase-functions/v2/https", () => {
  class MockHttpsError extends Error {
    code: string;
    constructor(code: string, message: string) {
      super(message);
      this.name = "HttpsError";
      this.code = code;
    }
  }
  return {
    HttpsError: MockHttpsError,
    onCall: jest.fn((_opts: unknown, handler: unknown) => handler),
  };
});

import { HttpsError } from "firebase-functions/v2/https";
import {
  denormalizeGameLocations,
  onGameWrittenDenormalizeLocation,
} from "../src/games/denormalize-location";

type TriggerHandler = (event: {
  params: { gameId: string };
  data?: {
    before: { data: () => Record<string, unknown> | undefined };
    after: { data: () => Record<string, unknown> | undefined };
  };
}) => Promise<void>;

type CallableHandler = (request: {
  auth?: { uid: string; token?: { role?: string } };
  data?: unknown;
}) => Promise<{
  success: boolean;
  updated: number;
  skipped: number;
  errors: Array<{ gameId: string; error: string }>;
}>;

const triggerHandler = onGameWrittenDenormalizeLocation as unknown as TriggerHandler;
const callableHandler = denormalizeGameLocations as unknown as CallableHandler;

describe("games/denormalize-location NaN and bounds guards", () => {
  beforeEach(() => {
    jest.clearAllMocks();
    mockDocUpdate.mockResolvedValue(undefined);
    mockBatchCommit.mockResolvedValue(undefined);
  });

  describe("onGameWrittenDenormalizeLocation", () => {
    it.each([
      { lat: NaN, lng: -46.633 },
      { lat: -23.55, lng: NaN },
      { lat: Infinity, lng: -46.633 },
      { lat: -23.55, lng: -Infinity },
      { lat: 90.001, lng: -46.633 },
      { lat: -90.001, lng: -46.633 },
      { lat: -23.55, lng: 180.001 },
      { lat: -23.55, lng: -180.001 },
      { lat: "invalid", lng: -46.633 },
    ])(
      "never triggers update for invalid or non-finite coords (%o) to avoid infinite loops",
      async ({ lat, lng }) => {
        await triggerHandler({
          params: { gameId: "g-bad" },
          data: {
            before: { data: () => undefined },
            after: {
              data: () => ({
                location_lat: lat,
                location_lng: lng,
              }),
            },
          },
        });

        expect(mockDocUpdate).not.toHaveBeenCalled();
      },
    );

    it("denormalizes valid coordinates to 3 decimals and accepts boundary coords", async () => {
      await triggerHandler({
        params: { gameId: "g-sp" },
        data: {
          before: { data: () => undefined },
          after: {
            data: () => ({
              location_lat: -23.55052,
              location_lng: -46.63331,
            }),
          },
        },
      });

      expect(mockDocUpdate).toHaveBeenCalledWith({
        location_lat_approx: -23.551,
        location_lng_approx: -46.633,
      });

      mockDocUpdate.mockClear();

      await triggerHandler({
        params: { gameId: "g-edge" },
        data: {
          before: { data: () => undefined },
          after: {
            data: () => ({
              location_lat: -90,
              location_lng: 180,
            }),
          },
        },
      });

      expect(mockDocUpdate).toHaveBeenCalledWith({
        location_lat_approx: -90,
        location_lng_approx: 180,
      });
    });

    it("skips update when approx coordinates are already up to date", async () => {
      await triggerHandler({
        params: { gameId: "g-same" },
        data: {
          before: {
            data: () => ({
              location_lat: -23.55052,
              location_lng: -46.63331,
              location_lat_approx: -23.551,
              location_lng_approx: -46.633,
            }),
          },
          after: {
            data: () => ({
              location_lat: -23.55052,
              location_lng: -46.63331,
              location_lat_approx: -23.551,
              location_lng_approx: -46.633,
            }),
          },
        },
      });

      expect(mockDocUpdate).not.toHaveBeenCalled();
    });
  });

  describe("denormalizeGameLocations", () => {
    it("enforces authentication and ADMIN role", async () => {
      await expect(callableHandler({})).rejects.toThrow(HttpsError);
      await expect(
        callableHandler({ auth: { uid: "u1", token: { role: "PLAYER" } } }),
      ).rejects.toMatchObject({ code: "permission-denied" });
    });

    it("skips NaN/out-of-bounds docs and updates valid docs in batch", async () => {
      const validRef = { id: "g-valid" };
      mockPageGet.mockResolvedValueOnce({
        empty: false,
        size: 4,
        docs: [
          {
            id: "g-nan",
            ref: { id: "g-nan" },
            data: () => ({ location_lat: NaN, location_lng: -46.63 }),
          },
          {
            id: "g-oob",
            ref: { id: "g-oob" },
            data: () => ({ location_lat: 95, location_lng: -46.63 }),
          },
          {
            id: "g-already",
            ref: { id: "g-already" },
            data: () => ({
              location_lat: -23.55,
              location_lng: -46.63,
              location_lat_approx: -23.55,
              location_lng_approx: -46.63,
            }),
          },
          {
            id: "g-valid",
            ref: validRef,
            data: () => ({
              location_lat: -23.55052,
              location_lng: -46.63331,
            }),
          },
        ],
      });

      const res = await callableHandler({
        auth: { uid: "admin-1", token: { role: "ADMIN" } },
      });

      expect(res).toEqual({
        success: true,
        updated: 1,
        skipped: 3,
        total: 4,
        errors: [],
      });
      expect(mockBatchUpdate).toHaveBeenCalledTimes(1);
      expect(mockBatchUpdate).toHaveBeenCalledWith(validRef, {
        location_lat_approx: -23.551,
        location_lng_approx: -46.633,
      });
      expect(mockBatchCommit).toHaveBeenCalledTimes(1);
    });

    it("formats non-Error batch commit failures safely with String(err)", async () => {
      mockPageGet.mockResolvedValueOnce({
        empty: false,
        size: 1,
        docs: [
          {
            id: "g-1",
            ref: { id: "g-1" },
            data: () => ({ location_lat: -23.55, location_lng: -46.63 }),
          },
        ],
      });
      mockBatchCommit.mockRejectedValueOnce("raw-batch-failure");

      const res = await callableHandler({
        auth: { uid: "admin-1", token: { role: "ADMIN" } },
      });

      expect(res).toEqual({
        success: true,
        updated: 0,
        skipped: 0,
        total: 1,
        errors: [{ gameId: "g-1", error: "raw-batch-failure" }],
      });
    });
  });
});

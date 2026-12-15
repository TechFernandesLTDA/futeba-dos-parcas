const mockSubBadgeGet = jest.fn();
const mockSubBadgeSet = jest.fn();
const mockRootBadgeSet = jest.fn();

const mockDb = {
  collection: jest.fn((collectionName: string) => {
    if (collectionName === "users") {
      return {
        doc: jest.fn((userId: string) => ({
          collection: jest.fn((subCollectionName: string) => {
            if (subCollectionName !== "badges") {
              throw new Error(`Unexpected subcollection: ${subCollectionName}`);
            }
            return {
              doc: jest.fn((badgeId: string) => ({
                get: () => mockSubBadgeGet(userId, badgeId),
                set: (data: unknown) => mockSubBadgeSet(userId, badgeId, data),
              })),
            };
          }),
        })),
      };
    }

    if (collectionName === "user_badges") {
      return {
        doc: jest.fn((docId: string) => ({
          set: (data: unknown, options?: unknown) =>
            mockRootBadgeSet(docId, data, options),
        })),
      };
    }

    throw new Error(`Unexpected collection: ${collectionName}`);
  }),
};

jest.mock("firebase-admin", () => ({
  firestore: jest.fn(() => mockDb),
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    serverTimestamp: jest.fn(() => "__SERVER_TIMESTAMP__"),
  },
}));

jest.mock("../src/_db", () => ({
  db: jest.fn(() => mockDb),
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

import { onUserInviteCountChanged } from "../src/badges/ambassador-badge";

type WriteHandler = (event: {
  params: { userId: string };
  data?: {
    before?: { data: () => Record<string, unknown> | undefined };
    after?: { data: () => Record<string, unknown> | undefined };
  };
}) => Promise<void>;

const handler = onUserInviteCountChanged as unknown as WriteHandler;

describe("badges/ambassador-badge", () => {
  beforeEach(() => {
    jest.clearAllMocks();
    mockSubBadgeGet.mockResolvedValue({ exists: false });
    mockSubBadgeSet.mockResolvedValue(undefined);
    mockRootBadgeSet.mockResolvedValue(undefined);
  });

  it("ignores non-increasing invite_count changes and deletions", async () => {
    await handler({
      params: { userId: "u1" },
      data: {
        before: { data: () => ({ invite_count: 5 }) },
        after: { data: () => ({ invite_count: 5 }) },
      },
    });

    await handler({
      params: { userId: "u1" },
      data: {
        before: { data: () => ({ invite_count: 4 }) },
        after: { data: () => ({ invite_count: 2 }) },
      },
    });

    await handler({
      params: { userId: "u1" },
      data: {
        before: { data: () => ({ invite_count: 4 }) },
        after: { data: () => undefined },
      },
    });

    expect(mockSubBadgeGet).not.toHaveBeenCalled();
    expect(mockSubBadgeSet).not.toHaveBeenCalled();
    expect(mockRootBadgeSet).not.toHaveBeenCalled();
  });

  it("does not award any badge when invite_count is below 3", async () => {
    await handler({
      params: { userId: "u1" },
      data: {
        before: { data: () => ({ invite_count: 0 }) },
        after: { data: () => ({ invite_count: 2 }) },
      },
    });

    expect(mockSubBadgeGet).not.toHaveBeenCalled();
    expect(mockSubBadgeSet).not.toHaveBeenCalled();
  });

  it("awards ambassador_bronze at 3 invites and mirrors to user_badges", async () => {
    await handler({
      params: { userId: "u1" },
      data: {
        before: { data: () => ({ invite_count: 2 }) },
        after: { data: () => ({ invite_count: 3 }) },
      },
    });

    expect(mockSubBadgeSet).toHaveBeenCalledTimes(1);
    expect(mockSubBadgeSet).toHaveBeenCalledWith(
      "u1",
      "ambassador_bronze",
      expect.objectContaining({
        badge_id: "ambassador_bronze",
        type: "AMBASSADOR",
        rarity: "COMUM",
        level: "BRONZE",
        earned: true,
        earned_at: "__SERVER_TIMESTAMP__",
      }),
    );

    expect(mockRootBadgeSet).toHaveBeenCalledTimes(1);
    expect(mockRootBadgeSet).toHaveBeenCalledWith(
      "u1_ambassador_bronze",
      expect.objectContaining({
        badge_id: "ambassador_bronze",
        type: "AMBASSADOR",
        earned: true,
        count: 1,
      }),
      { merge: true },
    );
  });

  it("awards multiple missed tiers idempotently when skipping already-owned badges", async () => {
    mockSubBadgeGet.mockImplementation(
      async (_userId: string, badgeId: string) => ({
        exists: badgeId === "ambassador_bronze",
      }),
    );

    await handler({
      params: { userId: "u2" },
      data: {
        before: { data: () => ({ invite_count: 5 }) },
        after: { data: () => ({ invite_count: 35 }) },
      },
    });

    expect(mockSubBadgeSet).toHaveBeenCalledTimes(2);
    expect(mockSubBadgeSet).toHaveBeenCalledWith(
      "u2",
      "ambassador_prata",
      expect.objectContaining({ rarity: "RARO", level: "PRATA" }),
    );
    expect(mockSubBadgeSet).toHaveBeenCalledWith(
      "u2",
      "ambassador_ouro",
      expect.objectContaining({ rarity: "EPICO", level: "OURO" }),
    );
    expect(mockRootBadgeSet).toHaveBeenCalledTimes(2);
  });

  it("awards ambassador_lenda at 100 invites", async () => {
    mockSubBadgeGet.mockImplementation(
      async (_userId: string, badgeId: string) => ({
        exists: badgeId !== "ambassador_lenda",
      }),
    );

    await handler({
      params: { userId: "u3" },
      data: {
        before: { data: () => ({ invite_count: 99 }) },
        after: { data: () => ({ invite_count: 100 }) },
      },
    });

    expect(mockSubBadgeSet).toHaveBeenCalledTimes(1);
    expect(mockSubBadgeSet).toHaveBeenCalledWith(
      "u3",
      "ambassador_lenda",
      expect.objectContaining({
        badge_id: "ambassador_lenda",
        rarity: "LENDARIO",
        level: "LENDA",
      }),
    );
  });

  it("ignores non-finite or string invite_count values safely", async () => {
    await handler({
      params: { userId: "u4" },
      data: {
        before: { data: () => ({ invite_count: 0 }) },
        after: { data: () => ({ invite_count: Number.NaN }) },
      },
    });
    await handler({
      params: { userId: "u4" },
      data: {
        before: { data: () => ({ invite_count: 0 }) },
        after: { data: () => ({ invite_count: "100" }) },
      },
    });

    expect(mockSubBadgeSet).not.toHaveBeenCalled();
    expect(mockRootBadgeSet).not.toHaveBeenCalled();
  });
});

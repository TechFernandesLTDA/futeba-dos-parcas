const mockQuery = {
  where: jest.fn().mockReturnThis(),
  orderBy: jest.fn().mockReturnThis(),
  limit: jest.fn().mockReturnThis(),
  startAfter: jest.fn().mockReturnThis(),
  get: jest.fn().mockResolvedValue({empty: true, docs: [], size: 0}),
};

const mockDb = jest.fn(() => ({
  collection: jest.fn((name: string) => {
    if (name === "maintenance_logs") {
      return {
        doc: jest.fn(() => ({
          set: jest.fn().mockResolvedValue(undefined),
        })),
      };
    }
    return mockQuery;
  }),
  batch: jest.fn(() => ({
    commit: jest.fn(),
    delete: jest.fn(),
    update: jest.fn(),
  })),
}));

jest.mock("firebase-admin", () => ({
  firestore: jest.fn(() => ({})),
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldPath: {
    documentId: jest.fn(() => "__name__"),
  },
  FieldValue: {
    serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
  },
}));

jest.mock("firebase-functions/v2/scheduler", () => ({
  onSchedule: jest.fn((_config: unknown, handler: unknown) => handler),
}));

jest.mock("firebase-functions", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
  },
}));

jest.mock("../src/_db", () => ({
  db: () => mockDb(),
}));

jest.mock("../src/utils/with-scheduler-lock", () => ({
  withSchedulerLock: jest.fn(
    async (_id: string, _ttl: number, _label: string, fn: any) => ({
      acquired: true,
      result: await fn({isLost: () => false}),
    })
  ),
}));

import {maintainStreaksData} from "../src/maintenance/compact-streaks";

describe("maintainStreaksData pagination", () => {
  beforeEach(() => {
    jest.clearAllMocks();
    mockQuery.where.mockReturnThis();
    mockQuery.orderBy.mockReturnThis();
    mockQuery.limit.mockReturnThis();
    mockQuery.startAfter.mockReturnThis();
    mockQuery.get.mockResolvedValue({empty: true, docs: [], size: 0});
  });

  it("pagina streaks com ordenacao deterministica", async () => {
    await maintainStreaksData({} as any);

    expect(mockQuery.orderBy).toHaveBeenNthCalledWith(1, "current_streak");
    expect(mockQuery.orderBy).toHaveBeenNthCalledWith(2, "__name__");
  });

  it("faz flush de WriteBatch antes de 500 ops para docs invalidos e bloqueia IDs com /", async () => {
    const batchDelete = jest.fn();
    const batchUpdate = jest.fn();
    const batchCommit = jest.fn().mockResolvedValue(undefined);
    const userDocFn = jest.fn((id: string) => ({
      id,
      get: jest.fn().mockResolvedValue({exists: false, id}),
    }));

    mockDb.mockImplementation(() => ({
      collection: jest.fn((name: string) => {
        if (name === "maintenance_logs") {
          return {
            doc: jest.fn(() => ({
              set: jest.fn().mockResolvedValue(undefined),
            })),
          };
        }
        if (name === "users") {
          return {
            doc: userDocFn,
          };
        }
        return mockQuery;
      }),
      batch: jest.fn(() => ({
        commit: batchCommit,
        delete: batchDelete,
        update: batchUpdate,
      })),
    }));

    const docs = Array.from({length: 460}, (_, idx) => ({
      id: `streak_${idx}`,
      ref: {id: `streak_${idx}`},
      data: () => ({
        user_id: idx === 0 ? "bad/uid" : idx === 1 ? "orphan_u1" : `u_${idx}`,
        current_streak: idx >= 2 ? Number.NaN : 3,
      }),
    }));

    mockQuery.get
      .mockResolvedValueOnce({empty: false, docs, size: docs.length})
      .mockResolvedValue({empty: true, docs: [], size: 0});

    await maintainStreaksData({} as any);

    expect(userDocFn).not.toHaveBeenCalledWith("bad/uid");
    expect(batchDelete).toHaveBeenCalledTimes(460);
    expect(batchCommit).toHaveBeenCalledTimes(2);
  });
});

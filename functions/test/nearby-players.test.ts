const mockDoc = jest.fn();
const mockGetAll = jest.fn();
const mockCollection = jest.fn();

jest.mock("../src/_db", () => ({
  db: jest.fn(() => ({
    doc: mockDoc,
    getAll: mockGetAll,
    collection: mockCollection,
  })),
}));

jest.mock("../src/middleware/secure-callable-wrapper", () => ({
  secureCallable: jest.fn((_config: unknown, handler: unknown) => handler),
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    error: jest.fn(),
  },
}));

jest.mock("firebase-functions/v2/https", () => ({
  HttpsError: class HttpsError extends Error {
    code: string;

    constructor(code: string, message: string) {
      super(message);
      this.code = code;
      this.name = "HttpsError";
    }
  },
}));

jest.mock("firebase-admin/firestore", () => ({
  Timestamp: class Timestamp {
    constructor(private readonly millis = Date.now()) {}
    toMillis() { return this.millis; }
  },
}));

import {Timestamp} from "firebase-admin/firestore";
import {geohashForLocation} from "geofire-common";

import {__testing, discoverNearbyPlayers} from "../src/social/nearby-players";

describe("nearby players batched reads", () => {
  beforeEach(() => {
    jest.clearAllMocks();
    mockDoc.mockImplementation((path: string) => ({path}));
  });

  it("loadFollowingSet usa getAll em lote e deduplica candidatos", async () => {
    mockGetAll.mockResolvedValueOnce([
      {exists: true},
      {exists: false},
    ]);

    const following = await __testing.loadFollowingSet(
      "user-1",
      ["candidate-1", "candidate-1", "candidate-2"]
    );

    expect(mockDoc).toHaveBeenCalledTimes(2);
    expect(mockDoc).toHaveBeenNthCalledWith(
      1,
      "users/user-1/following/candidate-1"
    );
    expect(mockDoc).toHaveBeenNthCalledWith(
      2,
      "users/user-1/following/candidate-2"
    );
    expect(mockGetAll).toHaveBeenCalledTimes(1);
    expect(mockGetAll).toHaveBeenCalledWith(
      {path: "users/user-1/following/candidate-1"},
      {path: "users/user-1/following/candidate-2"}
    );
    expect([...following]).toEqual(["candidate-1"]);
  });

  it("loadPublicProfiles usa getAll e filtra perfis nao publicos", async () => {
    mockGetAll.mockResolvedValueOnce([
      {
        exists: true,
        data: () => ({
          is_searchable: true,
          name: "Ana",
          photo_url: "https://example.test/ana.jpg",
          followers_count: 7,
        }),
      },
      {
        exists: true,
        data: () => ({
          is_searchable: false,
          name: "Bruno",
        }),
      },
      {
        exists: true,
        data: () => ({
          is_searchable: true,
          deleted_at: {_seconds: 1},
          name: "Carla",
        }),
      },
      {
        exists: true,
        data: () => ({is_searchable: true, deletedAt: {_seconds: 1}}),
      },
      {
        exists: true,
        data: () => ({is_searchable: true, status: "DELETED"}),
      },
      {
        exists: true,
        data: () => ({is_searchable: true, is_active: false}),
      },
    ]);

    const profiles = await __testing.loadPublicProfiles(
      [
        "candidate-1",
        "candidate-2",
        "candidate-3",
        "candidate-4",
        "candidate-5",
        "candidate-6",
      ],
      new Set(["candidate-1"])
    );

    expect(mockDoc).toHaveBeenCalledTimes(6);
    expect(mockGetAll).toHaveBeenCalledTimes(1);
    expect([...profiles.keys()]).toEqual(["candidate-1"]);
    expect(profiles.get("candidate-1")).toMatchObject({
      id: "candidate-1",
      displayName: "Ana",
      photoUrl: "https://example.test/ana.jpg",
      followersCount: 7,
      isFollowing: true,
    });
  });

  it("loadBlockedSet remove bloqueios nos dois sentidos em uma leitura", async () => {
    mockGetAll.mockResolvedValueOnce([
      {exists: false},
      {exists: true},
      {exists: false},
      {exists: false},
    ]);
    await expect(__testing.loadBlockedSet(
      "user-1",
      ["candidate-1", "candidate-2"]
    )).resolves.toEqual(new Set(["candidate-1"]));
    expect(mockGetAll).toHaveBeenCalledWith(
      {path: "users/user-1/blocked/candidate-1"},
      {path: "users/candidate-1/blocked/user-1"},
      {path: "users/user-1/blocked/candidate-2"},
      {path: "users/candidate-2/blocked/user-1"}
    );
  });

  it("helpers retornam vazio sem chamar getAll quando nao ha candidatos", async () => {
    await expect(
      __testing.loadFollowingSet("user-1", [])
    ).resolves.toEqual(new Set());
    await expect(
      __testing.loadBlockedSet("user-1", [])
    ).resolves.toEqual(new Set());
    await expect(
      __testing.loadPublicProfiles([], new Set())
    ).resolves.toEqual(new Map());

    expect(mockDoc).not.toHaveBeenCalled();
    expect(mockGetAll).not.toHaveBeenCalled();
  });

  it("bloqueia descoberta quando o caller nao esta compartilhando localizacao", async () => {
    mockDoc.mockImplementation((path: string) => ({
      path,
      get: jest.fn().mockResolvedValue({
        exists: true,
        data: () => ({
          location_sharing_enabled: false,
        }),
      }),
    }));

    await expect(
      __testing.assertCallerSharingEnabled("user-1", Date.now())
    ).rejects.toMatchObject({code: "failed-precondition"});
  });

  it("usa a localizacao autoritativa salva para o caller", async () => {
    mockDoc.mockImplementation((path: string) => ({
      path,
      get: jest.fn().mockResolvedValue({
        exists: true,
        data: () => ({
          location_sharing_enabled: true,
          location_updated_at: new Timestamp(Date.now()),
          lat: -23.5505,
          lng: -46.6333,
        }),
      }),
    }));

    await expect(
      __testing.assertCallerSharingEnabled("user-1", Date.now())
    ).resolves.toEqual([-23.5505, -46.6333]);
  });

  it("descarta localizacao cujo user_id diverge do document id", () => {
    const candidate = __testing.mapLocationDoc({
      id: "candidate-1",
      data: () => ({
        user_id: "victim-user",
        lat: -23.55,
        lng: -46.63,
        geohash: "6gyf",
        location_updated_at: new Timestamp(Date.now()),
      }),
    } as any);

    expect(candidate).toBeNull();
  });

  it("loadPublicProfiles exclui perfil com account_status merged mesmo com is_searchable true", async () => {
    mockGetAll.mockResolvedValueOnce([
      {
        exists: true,
        data: () => ({
          is_searchable: true,
          account_status: "merged",
          name: "Conta Mesclada",
        }),
      },
      {
        exists: true,
        data: () => ({
          is_searchable: true,
          name: "Conta Ativa",
        }),
      },
    ]);

    const profiles = await __testing.loadPublicProfiles(
      ["merged-user", "active-user"],
      new Set()
    );

    expect([...profiles.keys()]).toEqual(["active-user"]);
    expect(profiles.get("merged-user")).toBeUndefined();
  });

  it("discoverNearbyPlayers exclui perfis com account_status merged da descoberta publica", async () => {
    const now = Date.now();
    const lat = -23.5505;
    const lng = -46.6333;
    const geohash = geohashForLocation([lat, lng]);

    const docStore = new Map<string, {exists: boolean; data: () => Record<string, unknown>}>([
      ["user_locations/caller-1", {
        exists: true,
        data: () => ({
          user_id: "caller-1",
          location_sharing_enabled: true,
          location_updated_at: new Timestamp(now),
          lat,
          lng,
          geohash,
        }),
      }],
      ["users/merged-user", {
        exists: true,
        data: () => ({
          is_searchable: true,
          account_status: "merged",
          name: "Conta Mesclada",
        }),
      }],
      ["users/active-user", {
        exists: true,
        data: () => ({
          is_searchable: true,
          name: "Conta Ativa",
        }),
      }],
    ]);

    mockDoc.mockImplementation((path: string) => ({
      path,
      get: jest.fn(async () => docStore.get(path) ?? {exists: false, data: () => undefined}),
    }));

    mockGetAll.mockImplementation(async (...refs: Array<{path: string}>) =>
      refs.map((ref) => docStore.get(ref.path) ?? {exists: false, data: () => undefined})
    );

    const locationDocs = [
      {
        id: "merged-user",
        data: () => ({
          user_id: "merged-user",
          location_sharing_enabled: true,
          lat,
          lng,
          geohash,
          location_updated_at: new Timestamp(now),
        }),
      },
      {
        id: "active-user",
        data: () => ({
          user_id: "active-user",
          location_sharing_enabled: true,
          lat,
          lng,
          geohash,
          location_updated_at: new Timestamp(now),
        }),
      },
    ];

    const queryChain = {
      where: jest.fn().mockReturnThis(),
      orderBy: jest.fn().mockReturnThis(),
      startAt: jest.fn().mockReturnThis(),
      endAt: jest.fn().mockReturnThis(),
      limit: jest.fn().mockReturnThis(),
      get: jest.fn().mockResolvedValue({docs: locationDocs}),
    };
    mockCollection.mockReturnValue(queryChain);

    const result = await (discoverNearbyPlayers as unknown as (
      request: {auth: {uid: string}; data: unknown}
    ) => Promise<{players: Array<{id: string; displayName: string}>}>)({
      auth: {uid: "caller-1"},
      data: {lat, lng, radiusKm: 5},
    });

    expect(result.players).toHaveLength(1);
    expect(result.players[0]).toMatchObject({
      id: "active-user",
      displayName: "Conta Ativa",
    });
  });
});

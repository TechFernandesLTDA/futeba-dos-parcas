type StoredDoc = Record<string, unknown>;

const firestoreStore = new Map<string, StoredDoc>();
const mockSecureCallableOptions: Array<{
  auditLogContext?: (request: {auth?: {uid?: string}}) => Promise<unknown>;
  [key: string]: unknown;
}> = [];

const fakeDb = {
  collection: jest.fn((name: string) => ({
    doc: jest.fn((id: string) => ({
      get: jest.fn(async () => {
        const data = firestoreStore.get(`${name}/${id}`);
        return {
          exists: Boolean(data),
          data: () => data,
        };
      }),
    })),
  })),
};

jest.mock("../src/middleware/rate-limiter", () => ({
  checkRateLimit: jest.fn(),
  RATE_LIMITS: {},
}));

jest.mock("../src/middleware/secure-callable-wrapper", () => ({
  secureCallable: jest.fn((options, handler) => {
    mockSecureCallableOptions.push(options);
    return handler;
  }),
}));

jest.mock("../src/_db", () => ({
  db: () => fakeDb,
}));

jest.mock("firebase-admin", () => ({
  apps: [{name: "test"}],
  firestore: jest.fn(() => fakeDb),
  initializeApp: jest.fn(),
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
  },
}));

jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
  },
}));

jest.mock("firebase-functions/v2/https", () => ({
  HttpsError: class HttpsError extends Error {
    code: string;

    constructor(code: string, message: string) {
      super(message);
      this.code = code;
    }
  },
}));

const mockSendNotificationToUser = jest.fn();
const mockSaveNotificationToFirestore = jest.fn();

const MockNotificationType = {
  CHECKIN: "checkin",
  GAME_INVITE: "GAME_INVITE",
  GAME_CONFIRMED: "GAME_CONFIRMED",
  GAME_CANCELLED: "GAME_CANCELLED",
  GAME_SUMMON: "GAME_SUMMON",
  GAME_REMINDER: "GAME_REMINDER",
  GAME_UPDATED: "GAME_UPDATED",
  GAME_VACANCY: "GAME_VACANCY",
  GROUP_INVITE: "GROUP_INVITE",
  GROUP_INVITE_ACCEPTED: "GROUP_INVITE_ACCEPTED",
  GROUP_INVITE_DECLINED: "GROUP_INVITE_DECLINED",
  MEMBER_JOINED: "MEMBER_JOINED",
  MEMBER_LEFT: "MEMBER_LEFT",
  GROUP_JOIN_APPROVED: "GROUP_JOIN_APPROVED",
  CASHBOX_ENTRY: "CASHBOX_ENTRY",
  CASHBOX_EXIT: "CASHBOX_EXIT",
  ACHIEVEMENT: "ACHIEVEMENT",
  LEVEL_UP: "LEVEL_UP",
  RANKING_CHANGED: "RANKING_CHANGED",
  MVP_RECEIVED: "MVP_RECEIVED",
} as const;

jest.mock("../src/notifications/helpers", () => ({
  NotificationType: MockNotificationType,
  sendNotificationToUser: mockSendNotificationToUser,
  saveNotificationToFirestore: mockSaveNotificationToFirestore,
}));

import {
  createFakeGameNotifications,
  sendTestNotification,
} from "../src/notifications/callable";

type CallableHandler = (request: {
  auth?: {uid: string};
  data?: unknown;
}) => Promise<unknown>;

const callSendTestNotification =
  sendTestNotification as unknown as CallableHandler;
const callCreateFakeGameNotifications =
  createFakeGameNotifications as unknown as CallableHandler;

describe("notifications/callable", () => {
  beforeEach(() => {
    firestoreStore.clear();
    jest.clearAllMocks();
    mockSendNotificationToUser.mockResolvedValue(true);
    let seq = 1;
    mockSaveNotificationToFirestore.mockImplementation(
      async () => `notif-${seq++}`
    );
  });

  describe("configuração secureCallable", () => {
    it("restringe ambos callables a ADMIN com rateLimit e auditLogContext", async () => {
      expect(mockSecureCallableOptions).toHaveLength(2);
      expect(mockSecureCallableOptions[0]).toMatchObject({
        requireAuth: true,
        requiredRole: "ADMIN",
        enableAuditLog: true,
        rateLimit: {
          maxRequests: 10,
          windowMs: 60 * 1000,
          keyPrefix: "send_test_notif",
        },
      });
      expect(mockSecureCallableOptions[1]).toMatchObject({
        requireAuth: true,
        requiredRole: "ADMIN",
        enableAuditLog: true,
        rateLimit: {
          maxRequests: 10,
          windowMs: 60 * 1000,
          keyPrefix: "fake_game_notif",
        },
      });

      expect(
        await mockSecureCallableOptions[0].auditLogContext?.({
          auth: {uid: "admin-1"},
        })
      ).toEqual({
        function: "sendTestNotification",
        userId: "admin-1",
      });
      expect(
        await mockSecureCallableOptions[1].auditLogContext?.({
          auth: {uid: "admin-2"},
        })
      ).toEqual({
        function: "createFakeGameNotifications",
        userId: "admin-2",
      });
    });
  });

  describe("sendTestNotification", () => {
    it.each([
      {body: "Corpo"},
      {title: 123, body: "Corpo"},
      {title: "", body: "Corpo"},
      {title: "Título"},
      {title: "Título", body: 456},
      {title: "Título", body: ""},
      {title: "a".repeat(201), body: "Corpo"},
      {title: "Título", body: "b".repeat(501)},
      {title: "Título", body: "Corpo", type: "INVALID_TYPE"},
      {title: "   ", body: "Corpo"},
      {title: "<script></script>", body: "Corpo"},
      {title: "Título", body: "   "},
    ])("rejeita payload inválido %p com invalid-argument", async (data) => {
      await expect(
        callSendTestNotification({auth: {uid: "admin-1"}, data})
      ).rejects.toMatchObject({code: "invalid-argument"});
      expect(mockSendNotificationToUser).not.toHaveBeenCalled();
    });

    it("sanitiza título/corpo e usa GAME_INVITE como tipo padrão", async () => {
      const res = await callSendTestNotification({
        auth: {uid: "admin-1"},
        data: {
          title: "  <b>Olá</b>   Futeba  ",
          body: "  Bora   jogar!  ",
        },
      });

      expect(mockSendNotificationToUser).toHaveBeenCalledWith("admin-1", {
        title: "Olá Futeba",
        body: "Bora jogar!",
        type: MockNotificationType.GAME_INVITE,
      });
      expect(res).toEqual({
        success: true,
        message: "Notificacao enviada!",
      });
    });

    it("respeita tipo explícito válido e reporta falha quando envio retorna false", async () => {
      mockSendNotificationToUser.mockResolvedValueOnce(false);

      const res = await callSendTestNotification({
        auth: {uid: "admin-1"},
        data: {
          title: "Aviso",
          body: "Teste de lembrete",
          type: MockNotificationType.GAME_REMINDER,
        },
      });

      expect(mockSendNotificationToUser).toHaveBeenCalledWith("admin-1", {
        title: "Aviso",
        body: "Teste de lembrete",
        type: MockNotificationType.GAME_REMINDER,
      });
      expect(res).toEqual({
        success: false,
        message: "Falha ao enviar",
      });
    });
  });

  describe("createFakeGameNotifications", () => {
    it("cria 3 notificações por padrão usando nome do perfil", async () => {
      firestoreStore.set("users/admin-1", {name: "Renan"});

      const res = await callCreateFakeGameNotifications({
        auth: {uid: "admin-1"},
        data: {},
      });

      expect(mockSaveNotificationToFirestore).toHaveBeenCalledTimes(3);
      expect(mockSaveNotificationToFirestore).toHaveBeenNthCalledWith(
        1,
        "admin-1",
        expect.objectContaining({
          userId: "admin-1",
          title: "Pelada de Sexta!",
          body: expect.stringContaining("Renan"),
          type: MockNotificationType.GAME_INVITE,
          action: "game_detail/fake",
          senderId: "system",
          senderName: "Sistema",
        })
      );
      expect(mockSendNotificationToUser).toHaveBeenCalledTimes(1);
      expect(mockSendNotificationToUser).toHaveBeenCalledWith("admin-1", {
        title: "Pelada de Sexta!",
        body: expect.stringContaining("Renan"),
        type: MockNotificationType.GAME_INVITE,
      });
      expect(res).toEqual({
        success: true,
        created: 3,
        notifications: [
          {
            id: "notif-1",
            title: "Pelada de Sexta!",
            body: expect.stringContaining("Renan"),
          },
          {
            id: "notif-2",
            title: "Futebol no Sabado",
            body: expect.stringContaining("Renan"),
          },
          {
            id: "notif-3",
            title: "Domingo de Bola",
            body: expect.stringContaining("Renan"),
          },
        ],
      });
    });

    it("faz fallback para nickname ou 'Jogador' quando name está ausente", async () => {
      firestoreStore.set("users/u-nick", {nickname: "Parça"});
      await callCreateFakeGameNotifications({
        auth: {uid: "u-nick"},
        data: {count: 1},
      });
      expect(mockSaveNotificationToFirestore).toHaveBeenCalledWith(
        "u-nick",
        expect.objectContaining({body: expect.stringContaining("Parça")})
      );

      jest.clearAllMocks();
      await callCreateFakeGameNotifications({
        auth: {uid: "u-missing"},
        data: {count: 1},
      });
      expect(mockSaveNotificationToFirestore).toHaveBeenCalledWith(
        "u-missing",
        expect.objectContaining({body: expect.stringContaining("Jogador")})
      );
    });

    it.each([
      [-10, 1],
      [0, 1],
      [2.6, 3],
      [99, 5],
      ["invalid", 3],
      [Number.NaN, 3],
    ])("normaliza count %p para %p notificações", async (rawCount, expected) => {
      const res = (await callCreateFakeGameNotifications({
        auth: {uid: "admin-1"},
        data: {count: rawCount},
      })) as {created: number; notifications: unknown[]};

      expect(res.created).toBe(expected);
      expect(res.notifications).toHaveLength(expected);
      expect(mockSaveNotificationToFirestore).toHaveBeenCalledTimes(expected);
      expect(mockSendNotificationToUser).toHaveBeenCalledTimes(1);
    });
  });
});

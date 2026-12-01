jest.mock("firebase-functions/v2", () => ({
  logger: {
    info: jest.fn(),
    warn: jest.fn(),
    error: jest.fn(),
  },
  storage: {
    onObjectFinalized: jest.fn((_opts, handler) => handler),
  },
}));

jest.mock("firebase-admin/firestore", () => ({
  FieldValue: {
    serverTimestamp: jest.fn(() => ({_type: "ServerTimestamp"})),
  },
}));

jest.mock("firebase-admin/storage", () => ({
  getStorage: jest.fn(() => ({
    bucket: jest.fn(),
  })),
}));

jest.mock("../src/_db", () => ({
  db: jest.fn(),
}));

jest.mock("../src/media/ffmpeg-runtime", () => ({
  MEDIA_PROCESSOR_SERVICE_ACCOUNT: "test-sa@example.com",
  currentFfmpegPath: jest.fn(async () => "/usr/bin/ffmpeg"),
  safeFfmpegMovInputArgs: jest.fn(() => []),
}));

import {parseFfmpegDuration} from "../src/storage/generate-video-thumbnails";

describe("parseFfmpegDuration", () => {
  it("extrai duração padrão em segundos de stderr do ffmpeg", () => {
    const stderr = [
      "Input #0, mov,mp4,m4a,3gp,3g2,mj2, from 'video.mp4':",
      "  Metadata:",
      "    major_brand     : isom",
      "  Duration: 00:01:23.45, start: 0.000000, bitrate: 1234 kb/s",
      "    Stream #0:0(und): Video: h264",
    ].join("\n");

    expect(parseFfmpegDuration(stderr)).toBeCloseTo(83.45, 5);
  });

  it("converte horas, minutos e segundos com precisão", () => {
    const stderr = "  Duration: 01:02:03.50, start: 0.000000, bitrate: 500 kb/s";
    expect(parseFfmpegDuration(stderr)).toBeCloseTo(3723.5, 5);
  });

  it("aceita duração zerada", () => {
    expect(parseFfmpegDuration("Duration: 00:00:00.00, bitrate: N/A")).toBe(0);
  });

  it("aceita espaços extras após Duration:", () => {
    expect(parseFfmpegDuration("Duration:   00:00:15.25")).toBeCloseTo(15.25, 5);
  });

  it.each([
    "",
    "No duration line here",
    "Duration: N/A, start: 0.000000",
    "Duration: 0:1:2.3",
    "Duration: 00:00:12",
  ])("retorna null quando Duration está ausente ou malformado (%p)", (stderr) => {
    expect(parseFfmpegDuration(stderr)).toBeNull();
  });
});

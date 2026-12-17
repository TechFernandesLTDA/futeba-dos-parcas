import {
  GAME_VALIDATION_VERSION,
  calculateGameValidationScore,
} from "../src/game-validation/score";
import {
  buildGameValidationFromFirestore,
  didFinishTooEarly,
} from "../src/game-validation/aggregate";
import {
  calculatePresenceEvidence,
} from "../src/game-validation/presence";

describe("game validation score", () => {
  test("classifica jogo com evidencias fortes como VALIDATED", () => {
    const result = calculateGameValidationScore({
      confirmedCount: 10,
      checkedInCount: 7,
      qrCheckinCount: 3,
      gpsCheckinCount: 7,
      eventCount: 4,
      scoreEventConsistent: true,
      suspiciousOverlapCount: 0,
      impossibleTravelCount: 0,
      manualPresenceCount: 1,
    });

    expect(result.validation_status).toBe("VALIDATED");
    expect(result.validation_score).toBe(100);
    expect(result.validation_version).toBe(GAME_VALIDATION_VERSION);
    expect(result.validation_reasons).toEqual([]);
    expect(result.validation_signals_summary.checked_in_ratio).toBe(0.7);
  });

  test("reduz score quando nao ha check-ins mas ha presenca manual auditada", () => {
    const result = calculateGameValidationScore({
      confirmedCount: 8,
      checkedInCount: 0,
      manualPresenceCount: 1,
      eventCount: 1,
      scoreEventConsistent: true,
    });

    expect(result.validation_status).toBe("LOW_CONFIDENCE");
    expect(result.validation_reasons).toContain("NO_CHECKINS");
  });

  test("bloqueia jogo fantasma (confirmedCount >= 6, zero check-in e zero presenca manual) como REVIEW_REQUIRED", () => {
    const result = calculateGameValidationScore({
      confirmedCount: 8,
      checkedInCount: 0,
      manualPresenceCount: 0,
      eventCount: 4,
      scoreEventConsistent: true,
    }, "SOFT_GATE");

    expect(result.validation_status).toBe("REVIEW_REQUIRED");
    expect(result.validation_score).toBeLessThan(50);
    expect(result.validation_reasons).toContain("NO_CHECKINS");
  });

  test("classifica sinais graves como REVIEW_REQUIRED", () => {
    const result = calculateGameValidationScore({
      confirmedCount: 8,
      checkedInCount: 2,
      eventCount: 0,
      scoreEventConsistent: false,
      suspiciousOverlapCount: 2,
      impossibleTravelCount: 1,
      manualPresenceCount: 6,
      lowConfidencePresenceCount: 3,
      finishedTooEarly: true,
    }, "SOFT_GATE");

    expect(result.validation_status).toBe("REVIEW_REQUIRED");
    expect(result.validation_score).toBe(0);
    expect(result.validation_mode).toBe("SOFT_GATE");
    expect(result.validation_reasons).toEqual(
      expect.arrayContaining([
        "LOW_CHECKIN_RATIO",
        "EVENT_SCORE_MISMATCH",
        "TEMPORAL_OVERLAP",
        "IMPOSSIBLE_TRAVEL",
        "HIGH_MANUAL_PRESENCE_RATIO",
        "LOW_CONFIDENCE_PRESENCE",
        "FINISH_TOO_EARLY",
      ]),
    );
  });

  test("normaliza entradas invalidas para contadores nao-negativos", () => {
    const result = calculateGameValidationScore({
      confirmedCount: -1,
      checkedInCount: Number.NaN,
      qrCheckinCount: -3,
      gpsCheckinCount: undefined,
      eventCount: -1,
    });

    expect(result.validation_signals_summary.confirmed_count).toBe(0);
    expect(result.validation_signals_summary.checked_in_count).toBe(0);
    expect(result.validation_signals_summary.qr_checkin_count).toBe(0);
    expect(result.validation_signals_summary.gps_checkin_count).toBe(0);
    expect(result.validation_signals_summary.event_count).toBe(0);
    expect(result.validation_reasons).toContain("NO_CONFIRMED_PLAYERS");
  });

  test("omite score_event_consistent quando o sinal nao foi calculado", () => {
    const result = calculateGameValidationScore({
      confirmedCount: 2,
      checkedInCount: 0,
      eventCount: 0,
    });

    expect(result.validation_signals_summary)
      .not.toHaveProperty("score_event_consistent");
    expect(JSON.stringify(result.validation_signals_summary))
      .not.toContain("undefined");
  });

  test("preserva score_event_consistent false para auditoria", () => {
    const result = calculateGameValidationScore({
      confirmedCount: 2,
      checkedInCount: 1,
      eventCount: 2,
      scoreEventConsistent: false,
    });

    expect(result.validation_signals_summary.score_event_consistent)
      .toBe(false);
    expect(result.validation_reasons).toContain("EVENT_SCORE_MISMATCH");
  });
});

describe("game validation firestore aggregation", () => {
  test("agrega check-ins, QR/GPS e presença manual", () => {
    const result = buildGameValidationFromFirestore({
      confirmations: [
        {
          checked_in: true,
          check_in_method: "qr",
          was_present: true,
        },
        {
          checked_in: true,
          check_in_method: "gps",
          was_present: true,
        },
        {
          was_present: true,
        },
        {
          status: "CONFIRMED",
        },
      ],
      eventCount: 2,
      scoreEventConsistent: true,
    });

    expect(result.validation_signals_summary.confirmed_count).toBe(4);
    expect(result.validation_signals_summary.checked_in_count).toBe(2);
    expect(result.validation_signals_summary.qr_checkin_count).toBe(1);
    expect(result.validation_signals_summary.gps_checkin_count).toBe(1);
    expect(result.validation_signals_summary.manual_presence_count).toBe(1);
  });

  test("agrega sinais suspeitos legados e novos", () => {
    const result = buildGameValidationFromFirestore({
      confirmations: [
        {checked_in: true, suspicious_overlap: true},
        {checked_in: true, suspiciousImpossibleTravel: true},
        {checked_in: true, suspicious_late_checkin: true},
        {presence_status: "LOW_CONFIDENCE"},
      ],
      eventCount: 0,
    });

    expect(result.validation_signals_summary.suspicious_overlap_count)
      .toBe(1);
    expect(result.validation_signals_summary.impossible_travel_count)
      .toBe(1);
    expect(result.validation_signals_summary.late_checkin_count)
      .toBe(1);
    expect(result.validation_signals_summary.low_confidence_presence_count)
      .toBe(1);
    expect(result.validation_reasons).toEqual(
      expect.arrayContaining([
        "TEMPORAL_OVERLAP",
        "IMPOSSIBLE_TRAVEL",
        "LATE_CHECKIN",
        "LOW_CONFIDENCE_PRESENCE",
      ]),
    );
  });

  test("cableia FINISH_TOO_EARLY a partir do documento do jogo", () => {
    const result = buildGameValidationFromFirestore({
      game: {
        dateTime: new Date("2026-07-04T20:00:00.000Z"),
        finished_at: new Date("2026-07-04T20:35:00.000Z"),
        duration_minutes: 90,
      },
      confirmations: [
        {checked_in: true, check_in_method: "qr", was_present: true},
        {checked_in: true, check_in_method: "gps", was_present: true},
      ],
      eventCount: 1,
      scoreEventConsistent: true,
    });

    expect(result.validation_reasons).toContain("FINISH_TOO_EARLY");
  });
});

describe("game validation finish timing", () => {
  test("detecta encerramento antes de metade da duracao explicita", () => {
    expect(didFinishTooEarly({
      dateTime: new Date("2026-07-04T20:00:00.000Z"),
      finished_at: new Date("2026-07-04T20:40:00.000Z"),
      duration_minutes: 90,
    })).toBe(true);
  });

  test("nao marca quando encerramento passou de metade da duracao", () => {
    expect(didFinishTooEarly({
      dateTime: new Date("2026-07-04T20:00:00.000Z"),
      finished_at: new Date("2026-07-04T21:00:00.000Z"),
      duration_minutes: 90,
    })).toBe(false);
  });

  test("usa end_time como fallback de duracao agendada e aplica piso minimo de 30 min", () => {
    expect(didFinishTooEarly({
      dateTime: new Date("2026-07-04T20:00:00.000Z"),
      finished_at: new Date("2026-07-04T20:50:00.000Z"),
      end_time: "22:00",
    })).toBe(true);

    // 20:00Z = 17:00 BRT; end_time 17:10 produziria 10 min sem piso, mas com
    // piso de 30 min metade da duracao e 15 min -> encerrar apos 12 min marca
    // FINISH_TOO_EARLY=true!
    expect(didFinishTooEarly({
      dateTime: new Date("2026-07-04T20:00:00.000Z"),
      finished_at: new Date("2026-07-04T20:12:00.000Z"),
      end_time: "17:10",
    })).toBe(true);
  });

  test("marca jogo falso encerrado antes do horario agendado como REVIEW_REQUIRED", () => {
    expect(didFinishTooEarly({
      dateTime: new Date("2026-07-04T20:00:00.000Z"),
      finished_at: new Date("2026-07-04T19:45:00.000Z"),
    })).toBe(true);

    const result = buildGameValidationFromFirestore({
      game: {
        dateTime: new Date("2026-07-04T20:00:00.000Z"),
        live_started_at: new Date("2026-07-04T19:44:00.000Z"),
        finished_at: new Date("2026-07-04T19:45:00.000Z"),
      },
      confirmations: Array.from({length: 10}, () => ({
        checked_in: true,
        check_in_method: "qr",
        was_present: true,
      })),
      eventCount: 4,
      scoreEventConsistent: true,
      mode: "SOFT_GATE",
    });

    expect(result.validation_status).toBe("REVIEW_REQUIRED");
    expect(result.validation_reasons).toEqual(
      expect.arrayContaining([
        "FINISH_TOO_EARLY",
        "FINISHED_BEFORE_SCHEDULED_START",
        "IMPOSSIBLE_LIVE_DURATION",
      ]),
    );
  });

  test("detecta speedrun de jogo retroativo com duracao real menor que 10 minutos e rajada de gols", () => {
    const result = buildGameValidationFromFirestore({
      game: {
        owner_id: "owner1",
        dateTime: new Date("2026-07-04T19:00:00.000Z"),
        live_started_at: new Date("2026-07-04T20:00:00.000Z"),
        finished_at: new Date("2026-07-04T20:02:00.000Z"),
        duration_minutes: 60,
      },
      confirmations: Array.from({length: 10}, () => ({
        checked_in: true,
        check_in_method: "gps",
        was_present: true,
      })),
      events: Array.from({length: 12}, () => ({
        event_type: "GOAL",
        player_id: "cheater1",
        created_by: "cheater1",
      })),
      scoreEventConsistent: true,
      mode: "SOFT_GATE",
    });

    expect(result.validation_status).toBe("REVIEW_REQUIRED");
    expect(result.validation_signals_summary.live_duration_seconds).toBe(120);
    expect(result.validation_reasons).toEqual(
      expect.arrayContaining([
        "IMPOSSIBLE_LIVE_DURATION",
        "IMPOSSIBLE_GOAL_VELOCITY",
        "SELF_RECORDED_EVENTS",
      ]),
    );
  });
});

describe("presence evidence", () => {
  test("classifica check-in forte com QR como VALIDATED", () => {
    const result = calculatePresenceEvidence({
      distanceMeters: 30,
      radiusMeters: 500,
      accuracyMeters: 12,
      method: "qr",
    });

    expect(result.presence_status).toBe("VALIDATED");
    expect(result.presence_confidence).toBe(100);
    expect(result.presence_reasons).toEqual([]);
    expect(result.check_in_evidence_version).toBe(1);
  });

  test("marca baixa confianca quando distancia esta perto do limite e GPS ruim", () => {
    const result = calculatePresenceEvidence({
      distanceMeters: 190,
      radiusMeters: 200,
      accuracyMeters: 90,
      method: "gps",
    });

    expect(result.presence_status).toBe("LOW_CONFIDENCE");
    expect(result.presence_reasons).toEqual(
      expect.arrayContaining([
        "DISTANCE_NEAR_LIMIT",
        "LOW_GPS_ACCURACY",
      ]),
    );
  });

  test("atribui bonus intermediario para distancia e precisao moderadas", () => {
    const result = calculatePresenceEvidence({
      distanceMeters: 80,
      radiusMeters: 200,
      accuracyMeters: 40,
      method: "gps",
    });

    expect(result.presence_confidence).toBe(80);
    expect(result.presence_status).toBe("VALIDATED");
    expect(result.presence_reasons).toEqual([]);
  });

  test("trata NaN e Infinity em distanceMeters, radiusMeters e accuracyMeters", () => {
    const result = calculatePresenceEvidence({
      distanceMeters: Number.NaN,
      radiusMeters: Infinity,
      accuracyMeters: Number.NaN,
      method: "gps",
    });

    expect(Number.isFinite(result.presence_confidence)).toBe(true);
    expect(result.presence_reasons).toContain("GPS_ACCURACY_MISSING");
    expect(result.presence_reasons).not.toContain("LOW_GPS_ACCURACY");
  });
});

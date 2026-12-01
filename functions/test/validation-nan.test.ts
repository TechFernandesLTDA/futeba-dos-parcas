jest.mock("firebase-functions/v2", () => ({
  logger: {
    error: jest.fn(),
    warn: jest.fn(),
    info: jest.fn(),
  },
}));

import {
  capXP,
  clampScore,
  normalizeLeagueRating,
  validateGameStats,
  validateLeagueRating,
  validateLevel,
  validateMinPlayersForXP,
  validateNonNegative,
  validatePositiveNumber,
  validateRange,
  validateRating,
  validateScore,
  validateXPGain,
  ValidationErrorCode,
} from "../src/validation";

describe("validation/index NaN and Infinity regressions", () => {
  const nonFiniteValues = [NaN, Infinity, -Infinity];

  it.each(nonFiniteValues)(
    "rejects non-finite value %s in range and numeric validators",
    (badVal) => {
      const rangeRes = validateRange(badVal, "field", 0, 100);
      expect(rangeRes).not.toBeNull();
      expect(rangeRes?.code).toBe(ValidationErrorCode.OUT_OF_RANGE);

      expect(validateRating(badVal)?.code).toBe(
        ValidationErrorCode.OUT_OF_RANGE,
      );
      expect(validateLeagueRating(badVal)?.code).toBe(
        ValidationErrorCode.OUT_OF_RANGE,
      );
      expect(validateLevel(badVal)?.code).toBe(
        ValidationErrorCode.OUT_OF_RANGE,
      );

      const minPlayersRes = validateMinPlayersForXP(badVal);
      expect(minPlayersRes).not.toBeNull();
      expect(minPlayersRes?.code).toBe(ValidationErrorCode.OUT_OF_RANGE);

      const posRes = validatePositiveNumber(badVal, "amount");
      expect(posRes).not.toBeNull();
      expect(posRes?.code).toBe(ValidationErrorCode.INVALID_FORMAT);

      const nonNegRes = validateNonNegative(badVal, "count");
      expect(nonNegRes).not.toBeNull();
      expect(nonNegRes?.code).toBe(ValidationErrorCode.INVALID_FORMAT);

      const scoreRes = validateScore(badVal);
      expect(scoreRes).not.toBeNull();
      expect(scoreRes?.code).toBe(ValidationErrorCode.INVALID_FORMAT);

      const xpRes = validateXPGain(badVal);
      expect(xpRes).not.toBeNull();
      expect(xpRes?.code).toBe(ValidationErrorCode.INVALID_FORMAT);
    },
  );

  it("accepts valid finite values across validators", () => {
    expect(validateRange(50, "field", 0, 100)).toBeNull();
    expect(validateRating(4.5)).toBeNull();
    expect(validateLeagueRating(75)).toBeNull();
    expect(validateLevel(5)).toBeNull();
    expect(validatePositiveNumber(1, "amount")).toBeNull();
    expect(validateNonNegative(0, "count")).toBeNull();
    expect(validateScore(3)).toBeNull();
    expect(validateXPGain(-10)).toBeNull();
    expect(validateMinPlayersForXP(6)).toBeNull();
  });

  it("rejects NaN and Infinity in validateGameStats per stat", () => {
    const errors = validateGameStats(NaN, Infinity, -Infinity);
    expect(errors).toHaveLength(3);
    expect(errors.map((e) => e.field)).toEqual(["goals", "assists", "saves"]);
    for (const err of errors) {
      expect(err.code).toBe(ValidationErrorCode.INVALID_FORMAT);
    }

    expect(validateGameStats(2, 1, 3)).toEqual([]);
  });

  it("sanitizes NaN and Infinity to 0 in normalizers and clamp helpers", () => {
    for (const badVal of nonFiniteValues) {
      expect(normalizeLeagueRating(badVal)).toBe(0);
      expect(clampScore(badVal)).toBe(0);
      expect(capXP(badVal)).toBe(0);
    }

    expect(normalizeLeagueRating(50)).toBe(50);
    expect(clampScore(5)).toBe(5);
    expect(capXP(100)).toBe(100);
  });
});

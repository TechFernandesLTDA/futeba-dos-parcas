import {
  CASHBOX_CENTS_MULTIPLIER,
  CASHBOX_MAX_AMOUNT_CENTS,
  cashboxAmountToCents,
  centsToCashboxAmount,
  normalizeCashboxAmount,
} from "../src/cashbox/money";

describe("cashbox/money", () => {
  describe("constants", () => {
    it("exposes expected cents multiplier and max amount", () => {
      expect(CASHBOX_CENTS_MULTIPLIER).toBe(100);
      expect(CASHBOX_MAX_AMOUNT_CENTS).toBe(10_000_000);
    });
  });

  describe("cashboxAmountToCents", () => {
    it("converts valid monetary amounts accurately with rounding", () => {
      expect(cashboxAmountToCents(0)).toBe(0);
      expect(cashboxAmountToCents(10)).toBe(1000);
      expect(cashboxAmountToCents(19.99)).toBe(1999);
      expect(cashboxAmountToCents(0.1 + 0.2)).toBe(30);
      expect(cashboxAmountToCents(1.234)).toBe(123);
      expect(cashboxAmountToCents(1.236)).toBe(124);
      expect(cashboxAmountToCents(-12.34)).toBe(-1234);
    });

    it("returns 0 for non-finite numbers and non-number inputs", () => {
      expect(cashboxAmountToCents(NaN)).toBe(0);
      expect(cashboxAmountToCents(Infinity)).toBe(0);
      expect(cashboxAmountToCents(-Infinity)).toBe(0);
      expect(cashboxAmountToCents("10.50")).toBe(0);
      expect(cashboxAmountToCents(null)).toBe(0);
      expect(cashboxAmountToCents(undefined)).toBe(0);
      expect(cashboxAmountToCents({})).toBe(0);
    });
  });

  describe("centsToCashboxAmount", () => {
    it("converts integer and rounded cents back to currency units", () => {
      expect(centsToCashboxAmount(0)).toBe(0);
      expect(centsToCashboxAmount(1999)).toBe(19.99);
      expect(centsToCashboxAmount(105.4)).toBe(1.05);
      expect(centsToCashboxAmount(-250)).toBe(-2.5);
    });
  });

  describe("normalizeCashboxAmount", () => {
    it("eliminates floating point noise and normalizes invalid values to 0", () => {
      expect(normalizeCashboxAmount(0.1 + 0.2)).toBe(0.3);
      expect(normalizeCashboxAmount(19.994)).toBe(19.99);
      expect(normalizeCashboxAmount(19.996)).toBe(20);
      expect(normalizeCashboxAmount(NaN)).toBe(0);
      expect(normalizeCashboxAmount(Infinity)).toBe(0);
      expect(normalizeCashboxAmount("bad")).toBe(0);
    });
  });
});

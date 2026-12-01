import { isValidPhoneBR } from "../src/validation/phone-br";

describe("validation/phone-br", () => {
  describe("valid Brazilian phone numbers", () => {
    it("accepts 11-digit mobile numbers with leading 9", () => {
      expect(isValidPhoneBR("11999999999")).toBe(true);
      expect(isValidPhoneBR("(11) 91234-5678")).toBe(true);
      expect(isValidPhoneBR("99 98765-4321")).toBe(true);
    });

    it("accepts 10-digit landline numbers", () => {
      expect(isValidPhoneBR("1133334444")).toBe(true);
      expect(isValidPhoneBR("(21) 2222-3333")).toBe(true);
      expect(isValidPhoneBR("(47) 3456-7890")).toBe(true);
    });

    it("accepts numbers with +55 or 55 country code prefix", () => {
      expect(isValidPhoneBR("+55 (11) 99999-8888")).toBe(true);
      expect(isValidPhoneBR("5511999998888")).toBe(true);
      expect(isValidPhoneBR("+55 11 3234-5678")).toBe(true);
      expect(isValidPhoneBR("552122223333")).toBe(true);
    });
  });

  describe("invalid Brazilian phone numbers", () => {
    it("rejects null, undefined, empty, and non-numeric values", () => {
      expect(isValidPhoneBR(null)).toBe(false);
      expect(isValidPhoneBR(undefined)).toBe(false);
      expect(isValidPhoneBR("")).toBe(false);
      expect(isValidPhoneBR("   ")).toBe(false);
      expect(isValidPhoneBR("abc-defg")).toBe(false);
    });

    it("rejects wrong digit lengths", () => {
      expect(isValidPhoneBR("119999999")).toBe(false); // 9 digits
      expect(isValidPhoneBR("119999999999")).toBe(false); // 12 digits not starting with 55
      expect(isValidPhoneBR("+55119999999999")).toBe(false); // 14 digits
    });

    it("rejects DDD below 11", () => {
      expect(isValidPhoneBR("10999999999")).toBe(false);
      expect(isValidPhoneBR("00999999999")).toBe(false);
      expect(isValidPhoneBR("0133334444")).toBe(false);
    });

    it("rejects 11-digit numbers whose third digit is not 9", () => {
      expect(isValidPhoneBR("11899999999")).toBe(false);
      expect(isValidPhoneBR("(21) 71234-5678")).toBe(false);
      expect(isValidPhoneBR("+55 (11) 81234-5678")).toBe(false);
    });
  });
});

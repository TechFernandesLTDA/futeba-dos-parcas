import {
  buildSeasonName,
  getMonthName,
  monthKeyToStartDate,
} from "../src/growth/season-naming";

describe("growth/season-naming", () => {
  describe("getMonthName", () => {
    it("formats all 12 Portuguese month names with year", () => {
      const expected: Array<[string, string]> = [
        ["2026-01", "Janeiro de 2026"],
        ["2026-02", "Fevereiro de 2026"],
        ["2026-03", "Março de 2026"],
        ["2026-04", "Abril de 2026"],
        ["2026-05", "Maio de 2026"],
        ["2026-06", "Junho de 2026"],
        ["2026-07", "Julho de 2026"],
        ["2026-08", "Agosto de 2026"],
        ["2026-09", "Setembro de 2026"],
        ["2026-10", "Outubro de 2026"],
        ["2026-11", "Novembro de 2026"],
        ["2026-12", "Dezembro de 2026"],
      ];

      for (const [key, label] of expected) {
        expect(getMonthName(key)).toBe(label);
      }
    });
  });

  describe("buildSeasonName", () => {
    it("prefixes month label with Temporada", () => {
      expect(buildSeasonName("2026-01")).toBe("Temporada Janeiro de 2026");
      expect(buildSeasonName("2025-11")).toBe("Temporada Novembro de 2025");
    });
  });

  describe("monthKeyToStartDate", () => {
    it("returns the first day of the month at 00:00 BRT (03:00 UTC)", () => {
      const jan = monthKeyToStartDate("2026-01");
      expect(jan.toISOString()).toBe("2026-01-01T03:00:00.000Z");

      const dec = monthKeyToStartDate("2025-12");
      expect(dec.toISOString()).toBe("2025-12-01T03:00:00.000Z");
    });
  });
});

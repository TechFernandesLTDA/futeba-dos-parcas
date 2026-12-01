import {chunkArray} from "../src/utils/array";
import {toMillis} from "../src/utils/timestamp";

describe("utils/array chunkArray", () => {
  it("divide arrays preservando ordem e conteúdo", () => {
    expect(chunkArray([1, 2, 3, 4, 5], 2)).toEqual([[1, 2], [3, 4], [5]]);
    expect(chunkArray(["a", "b"], 5)).toEqual([["a", "b"]]);
    expect(chunkArray([10, 20, 30], 1)).toEqual([[10], [20], [30]]);
  });

  it("retorna array vazio para entrada vazia com size válido", () => {
    const empty: readonly number[] = [];
    expect(chunkArray(empty, 10)).toEqual([]);
  });

  it("trunca size decimal >= 1 para inteiro", () => {
    expect(chunkArray([1, 2, 3, 4], 2.9)).toEqual([[1, 2], [3, 4]]);
  });

  it.each([0, -1, -100, 0.5, Number.NaN, Infinity, -Infinity])(
    "lança RangeError quando size é inválido (%p)",
    (badSize) => {
      expect(() => chunkArray([1, 2, 3], badSize)).toThrow(RangeError);
    }
  );
});

describe("utils/timestamp toMillis", () => {
  it("retorna null para null, undefined, boolean e objetos sem forma temporal", () => {
    expect(toMillis(null)).toBeNull();
    expect(toMillis(undefined)).toBeNull();
    expect(toMillis(true)).toBeNull();
    expect(toMillis({})).toBeNull();
    expect(toMillis({seconds: "bad"})).toBeNull();
  });

  it("converte números finitos e rejeita NaN/Infinity", () => {
    expect(toMillis(0)).toBe(0);
    expect(toMillis(1700000000000)).toBe(1700000000000);
    expect(toMillis(Number.NaN)).toBeNull();
    expect(toMillis(Infinity)).toBeNull();
    expect(toMillis(-Infinity)).toBeNull();
  });

  it("converte Date válido e rejeita Invalid Date", () => {
    const d = new Date("2026-05-10T12:00:00.000Z");
    expect(toMillis(d)).toBe(d.getTime());
    expect(toMillis(new Date("invalid"))).toBeNull();
  });

  it("converte string ISO válida e rejeita strings vazias ou inválidas", () => {
    expect(toMillis("2026-05-10T12:00:00.000Z")).toBe(
      Date.parse("2026-05-10T12:00:00.000Z")
    );
    expect(toMillis("")).toBeNull();
    expect(toMillis("   ")).toBeNull();
    expect(toMillis("not-a-date")).toBeNull();
  });

  it("suporta objetos com toMillis()", () => {
    expect(toMillis({toMillis: () => 123456})).toBe(123456);
    expect(toMillis({toMillis: () => Number.NaN})).toBeNull();
    expect(toMillis({toMillis: () => "invalid"})).toBeNull();
  });

  it("suporta objetos com toDate()", () => {
    const date = new Date(987654321);
    expect(toMillis({toDate: () => date})).toBe(987654321);
    expect(toMillis({toDate: () => new Date("bad")})).toBeNull();
    expect(toMillis({toDate: () => "not-a-date"})).toBeNull();
  });

  it("suporta objetos serializados {seconds, nanoseconds} e {_seconds, _nanoseconds}", () => {
    expect(toMillis({seconds: 1700, nanoseconds: 500_000_000})).toBe(1700500);
    expect(toMillis({_seconds: 1700, _nanoseconds: 250_000_000})).toBe(1700250);
    expect(toMillis({seconds: 0})).toBe(0);
    expect(toMillis({_seconds: 42})).toBe(42000);
  });
});

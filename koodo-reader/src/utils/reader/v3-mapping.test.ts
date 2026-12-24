import { describe, expect, it } from "vitest";
import {
  compileBody,
  editionMap,
  normalizeV1,
  TextRule,
} from "./txtLocation";
import cases from "./v3-cases.json";

const rules = cases.rules as TextRule[];
const v3Cases = cases.cases as Array<{
  raw: string;
  expected: string;
  points: Array<[number, number, string]>;
}>;

describe("v3-mapping", () => {
  for (const c of v3Cases) {
    it(`case: ${c.raw}`, () => {
      const m = editionMap(c.raw, compileBody(c.raw, rules));
      expect(m.next).toBe(c.expected);
      for (const [i, raw, status] of c.points) {
        expect(m.point(i)).toEqual({ raw, status });
      }
    });
  }

  it("canonical to raw to canonical, CRLF / BOM", () => {
    const s = "\uFEFF甲\r\n 广告行乙";
    const m = editionMap(s, compileBody(s, rules));
    expect(m.anchor(4)).toEqual({ offset: 1, status: "exact" });
    expect(m.anchor(2)).toEqual({ offset: 1, status: "review" });
  });

  it("spanning patch is not auto migrated, adjacent range is safe", () => {
    const s = "甲广告行乙";
    const m = editionMap(s, compileBody(s, rules));
    expect(m.range(0, 5)).toEqual({ status: "review" });
    expect(m.range(0, 1)).toEqual({ status: "exact", lo: 0, hi: 1 });
    expect(m.range(4, 5)).toEqual({ status: "exact", lo: 1, hi: 2 });
  });

  it("reject empty output, empty match, duplicate rule and split surrogate", () => {
    expect(() => editionMap("广告行", compileBody("广告行", rules))).toThrow();
    expect(() =>
      compileBody("甲", [{ ...rules[0], find: "" }])
    ).toThrow();
    expect(() => compileBody("甲", [rules[0], rules[0]])).toThrow();
    expect(() => editionMap("甲𠀀乙", []).point(2)).toThrow();
  });

  it("rule priority beats a partial overlap", () => {
    const s = "甲乙丙";
    const p = compileBody(s, [
      { ...rules[1], find: "甲乙" },
      { ...rules[0], find: "乙丙" },
    ]);
    expect(editionMap(s, p).next).toBe("甲");
  });
});

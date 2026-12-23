import { describe, expect, it } from "vitest";
import {
  buildTxtSourceMap,
  contentHashV1,
  getCanonicalOffsetAtRawStart,
  getRawStartAtCanonicalOffset,
  normalizeV1,
  toCanonicalOffset,
  toRawOffset,
} from "./txtLocation";

const raw = "\uFEFF第一章 开始\r\n　　他站在窗前，望着街道。\n第二章 夜色";

describe("txt-v1 location", () => {
  it("matches the V1 fixture", async () => {
    const text = normalizeV1(raw);
    expect(text.length).toBe(21);
    expect(text.indexOf("望")).toBe(11);
    expect(await contentHashV1(raw)).toBe(
      "1b58412942d7614ae21fe0a6272e911db6b0f584c359d3c56cea656b1e75a533"
    );
  });

  it("round-trips canonical offsets and rejects split surrogate pairs", () => {
    for (let i = 0; i <= 21; i++) {
      expect(toCanonicalOffset(raw, toRawOffset(raw, i))).toBe(i);
    }
    expect(() => toRawOffset("甲𠀀乙", 2)).toThrow(RangeError);
    expect(toRawOffset("甲 𠀀乙", 3)).toBe(4);
  });

  it("rejects invalid offsets", () => {
    expect(() => toRawOffset(raw, -1)).toThrow(RangeError);
    expect(() => toRawOffset(raw, 22)).toThrow(RangeError);
    expect(() => toCanonicalOffset(raw, 0.5)).toThrow(RangeError);
  });

  it("maps raw line starts to canonical offsets", () => {
    const sourceMap = buildTxtSourceMap(raw);
    expect(sourceMap.rawStarts).toEqual([0, 9, 23]);
    expect(sourceMap.canonicalStarts).toEqual([0, 5, 16]);
    expect(sourceMap.totalLength).toBe(21);
    expect(getCanonicalOffsetAtRawStart(sourceMap, 9)).toBe(5);
    expect(getCanonicalOffsetAtRawStart(sourceMap, 1)).toBeNull();
    expect(getRawStartAtCanonicalOffset(sourceMap, 5)).toBe(9);
    expect(getRawStartAtCanonicalOffset(sourceMap, 16)).toBe(23);
    expect(getRawStartAtCanonicalOffset(sourceMap, 21)).toBeNull();
  });
});

import { describe, expect, it } from "vitest";
import {
  migrateOffset,
  migrateRange,
  validateUnchangedRanges,
} from "./txtEditionMigration";

const ranges = [
  [3, 4, 0],
  [6, 7, 5],
];

describe("txt edition migration", () => {
  it("maps offsets in unchanged ranges", () => {
    expect(migrateOffset(ranges, 6, 7, 6)).toEqual({
      status: "exact",
      offset: 5,
    });
    expect(migrateOffset(ranges, 3, 7, 6)).toEqual({
      status: "exact",
      offset: 0,
    });
    expect(migrateOffset(ranges, 7, 7, 6)).toEqual({
      status: "exact",
      offset: 6,
    });
  });

  it("requires review inside changed regions", () => {
    expect(migrateOffset(ranges, 1, 7, 6)).toEqual({ status: "review" });
    expect(migrateOffset(ranges, 5, 7, 6)).toEqual({ status: "review" });
    expect(migrateOffset(ranges, 4, 7, 6)).toEqual({ status: "review" });
  });

  it("migrates selections fully inside one unchanged range only", () => {
    expect(migrateRange(ranges, 3, 4, 7, 6)).toEqual({
      status: "exact",
      lo: 0,
      hi: 1,
    });
    expect(migrateRange(ranges, 6, 7, 7, 6)).toEqual({
      status: "exact",
      lo: 5,
      hi: 6,
    });
    expect(migrateRange(ranges, 0, 3, 7, 6)).toEqual({ status: "review" });
    expect(migrateRange(ranges, 3, 5, 7, 6)).toEqual({ status: "review" });
  });

  it("rejects invalid ranges and selections", () => {
    expect(() => validateUnchangedRanges([[4, 3, 0]])).toThrow(RangeError);
    expect(() =>
      validateUnchangedRanges([
        [3, 5, 0],
        [4, 6, 2],
      ])
    ).toThrow(RangeError);
    expect(() =>
      validateUnchangedRanges([
        [3, 5, 0],
        [6, 8, 1],
      ])
    ).toThrow(RangeError);
    expect(() => migrateOffset(ranges, -1, 7, 6)).toThrow(RangeError);
    expect(() => migrateOffset(ranges, 8, 7, 6)).toThrow(RangeError);
    expect(() => migrateRange(ranges, 3, 3, 7, 6)).toThrow(RangeError);
  });
});

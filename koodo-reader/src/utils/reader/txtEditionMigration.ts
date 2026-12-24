export type UnchangedRange = readonly [oldLo: number, oldHi: number, newLo: number];

export type PointMigration =
  | { status: "exact"; offset: number }
  | { status: "review" };

export type RangeMigration =
  | { status: "exact"; lo: number; hi: number }
  | { status: "review" };

export function validateUnchangedRanges(
  ranges: readonly unknown[],
  oldTotal?: number,
  newTotal?: number
): Array<{ oldLo: number; oldHi: number; newLo: number }> {
  const result: Array<{ oldLo: number; oldHi: number; newLo: number }> = [];
  let prevOldEnd = 0;
  let prevNewEnd = 0;
  for (let i = 0; i < ranges.length; i++) {
    const raw = ranges[i];
    if (!Array.isArray(raw) || raw.length !== 3) {
      throw new RangeError("invalid unchanged range");
    }
    const [oldLo, oldHi, newLo] = raw as number[];
    if (
      !Number.isSafeInteger(oldLo) ||
      !Number.isSafeInteger(oldHi) ||
      !Number.isSafeInteger(newLo) ||
      oldLo < 0 ||
      oldHi <= oldLo ||
      newLo < 0 ||
      (oldTotal !== undefined && oldHi > oldTotal) ||
      (newTotal !== undefined && newLo + (oldHi - oldLo) > newTotal)
    ) {
      throw new RangeError("invalid unchanged range");
    }
    const newHi = newLo + (oldHi - oldLo);
    if (i > 0 && (oldLo < prevOldEnd || newLo < prevNewEnd)) {
      throw new RangeError("overlapping or unsorted ranges");
    }
    prevOldEnd = oldHi;
    prevNewEnd = newHi;
    result.push({ oldLo, oldHi, newLo });
  }
  return result;
}

export function migrateOffset(
  ranges: readonly unknown[],
  oldOffset: number,
  oldTotal?: number,
  newTotal?: number
): PointMigration {
  if (!Number.isSafeInteger(oldOffset) || oldOffset < 0) {
    throw new RangeError("invalid offset");
  }
  if (oldTotal !== undefined && oldOffset > oldTotal) {
    throw new RangeError("invalid offset");
  }
  const valid = validateUnchangedRanges(ranges, oldTotal, newTotal);
  for (const range of valid) {
    if (range.oldLo <= oldOffset && oldOffset < range.oldHi) {
      return {
        status: "exact",
        offset: range.newLo + (oldOffset - range.oldLo),
      };
    }
    if (
      oldOffset === range.oldHi &&
      oldTotal !== undefined &&
      oldOffset === oldTotal
    ) {
      return {
        status: "exact",
        offset: range.newLo + (range.oldHi - range.oldLo),
      };
    }
  }
  return { status: "review" };
}

export function migrateRange(
  ranges: readonly unknown[],
  lo: number,
  hi: number,
  oldTotal?: number,
  newTotal?: number
): RangeMigration {
  if (
    !Number.isSafeInteger(lo) ||
    !Number.isSafeInteger(hi) ||
    lo < 0 ||
    hi <= lo ||
    (oldTotal !== undefined && hi > oldTotal)
  ) {
    throw new RangeError("invalid selection");
  }
  const valid = validateUnchangedRanges(ranges, oldTotal, newTotal);
  for (const range of valid) {
    if (range.oldLo <= lo && hi <= range.oldHi) {
      return {
        status: "exact",
        lo: range.newLo + (lo - range.oldLo),
        hi: range.newLo + (hi - range.oldLo),
      };
    }
  }
  return { status: "review" };
}

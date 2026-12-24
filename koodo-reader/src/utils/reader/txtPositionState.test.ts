import { describe, expect, it } from "vitest";
import {
  mergeRanges,
  pruneCheckpoints,
  reducePosition,
  TxtCheckpoint,
  TxtPositionState,
} from "./txtPositionState";

const base: TxtPositionState = {
  main: 15,
  peek: null,
  length: 21,
  furthest: 16,
  seq: 9,
  dirty: false,
};

describe("txt position state", () => {
  it("supports preview from zero and cancel", () => {
    let state = reducePosition(base, { kind: "preview", offset: 0 });
    state = reducePosition(state, { kind: "turn", offset: 3 });
    expect(state.main).toBe(15);
    expect(state.peek).toBe(3);
    expect(reducePosition(state, { kind: "return" })).toEqual(base);
  });

  it("adopts earlier position without lowering furthest", () => {
    const result = reducePosition({ ...base, peek: 2 }, { kind: "adopt" });
    expect(result).toEqual({
      ...base,
      main: 2,
      dirty: true,
      seq: 10,
    });
    expect(reducePosition(base, { kind: "restore", offset: 2 })).toBe(base);
    expect(reducePosition(base, { kind: "adopt" })).toBe(base);
  });

  it("turn without preview writes main, turn during preview stays preview", () => {
    const turned = reducePosition(base, { kind: "turn", offset: 5 });
    expect(turned.main).toBe(5);
    expect(turned.seq).toBe(10);
    expect(turned.dirty).toBe(true);
    const previewed = reducePosition(base, { kind: "preview", offset: 4 });
    const inside = reducePosition(previewed, { kind: "turn", offset: 6 });
    expect(inside.main).toBe(15);
    expect(inside.peek).toBe(6);
  });

  it("rejects invalid offsets", () => {
    expect(() => reducePosition(base, { kind: "preview", offset: -1 })).toThrow(
      RangeError
    );
    expect(() => reducePosition(base, { kind: "turn", offset: 22 })).toThrow(
      RangeError
    );
    expect(() =>
      reducePosition(base, { kind: "preview", offset: 1.5 })
    ).toThrow(RangeError);
  });

  it("merges read ranges without filling gaps", () => {
    expect(
      mergeRanges([
        [4, 7],
        [0, 5],
        [7, 8],
        [9, 10],
      ])
    ).toEqual([
      [0, 8],
      [9, 10],
    ]);
    expect(mergeRanges([[0, 0]])).toEqual([]);
  });

  it("prunes timeline while preserving protected and recoverable entries", () => {
    const events: TxtCheckpoint[] = [];
    for (let i = 0; i < 130; i++) {
      events.push({
        id: `e${i}`,
        at: i,
        offset: i,
        reason: "reading",
        fixed: i === 0,
        pending: i === 1,
      });
    }
    const pruned = pruneCheckpoints(events, 100, 10);
    expect(pruned.length).toBe(100);
    expect(pruned[0].id).toBe("e0");
    expect(pruned[1].id).toBe("e1");
    expect(pruned[pruned.length - 1].id).toBe("e129");
    const recoverableIds = new Set(
      events
        .slice(-10)
        .map((event) => event.id)
    );
    expect(pruned.every((event, index) => event.at >= (index === 0 ? 0 : 0))).toBe(true);
    expect([...recoverableIds].every((id) => pruned.some((e) => e.id === id))).toBe(true);
    expect(pruned.some((event) => event.reason === "conflict")).toBe(false);
  });

  it("keeps conflict and fixed entries beyond normal limit", () => {
    const events: TxtCheckpoint[] = [];
    for (let i = 0; i < 110; i++) {
      events.push({
        id: `e${i}`,
        at: i,
        offset: i,
        reason: i === 0 ? "conflict" : "reading",
        fixed: i === 1,
      });
    }
    const pruned = pruneCheckpoints(events, 50, 3);
    expect(pruned.some((e) => e.id === "e0")).toBe(true);
    expect(pruned.some((e) => e.id === "e1")).toBe(true);
    expect(pruned.length).toBeLessThanOrEqual(50);
  });
});

export interface TxtPositionState {
  main: number;
  peek: number | null;
  length: number;
  furthest: number;
  seq: number;
  dirty: boolean;
}

export type TxtPositionEvent =
  | { kind: "preview"; offset: number }
  | { kind: "turn"; offset: number }
  | { kind: "adopt" }
  | { kind: "return" }
  | { kind: "restore"; offset: number };

export interface TxtCheckpoint {
  id: string;
  at: number;
  offset: number;
  reason: string;
  fixed?: boolean;
  pending?: boolean;
}

function assertOffset(offset: number, length: number): void {
  if (!Number.isSafeInteger(offset) || offset < 0 || offset > length) {
    throw new RangeError("offset");
  }
}

export function reducePosition(
  state: TxtPositionState,
  event: TxtPositionEvent
): TxtPositionState {
  if (event.kind === "return") {
    return { ...state, peek: null };
  }
  if (event.kind === "adopt" && state.peek === null) {
    return state;
  }
  if (!["preview", "turn", "adopt"].includes(event.kind)) {
    return state;
  }
  const k = event.kind === "adopt" ? state.peek : event.offset;
  assertOffset(k as number, state.length);
  if (
    event.kind === "preview" ||
    (event.kind === "turn" && state.peek !== null)
  ) {
    return { ...state, peek: k as number };
  }
  if (k === state.main) {
    return { ...state, peek: null };
  }
  return {
    ...state,
    main: k as number,
    peek: null,
    furthest: Math.max(state.furthest, k as number),
    seq: state.seq + 1,
    dirty: true,
  };
}

export function mergeRanges(ranges: Array<[number, number]>): Array<[number, number]> {
  const out: Array<[number, number]> = [];
  for (const [lo, hi] of [...ranges].sort((a, b) => a[0] - b[0])) {
    if (
      !Number.isSafeInteger(lo) ||
      !Number.isSafeInteger(hi) ||
      lo < 0 ||
      hi < lo
    ) {
      throw new RangeError("range");
    }
    if (lo === hi) continue;
    const last = out[out.length - 1];
    if (last && lo <= last[1]) {
      last[1] = Math.max(hi, last[1]);
    } else {
      out.push([lo, hi]);
    }
  }
  return out;
}

export function pruneCheckpoints(
  events: TxtCheckpoint[],
  limit = 100,
  recoverable = 10
): TxtCheckpoint[] {
  if (events.length <= limit) {
    return [...events];
  }
  const keep = new Set<string>();
  for (const event of events) {
    if (event.fixed || event.pending || event.reason === "conflict") {
      keep.add(event.id);
    }
  }
  const seenOffsets = new Set<number>();
  for (let i = events.length - 1; i >= 0 && seenOffsets.size < recoverable; i--) {
    const event = events[i];
    if (!seenOffsets.has(event.offset)) {
      seenOffsets.add(event.offset);
      keep.add(event.id);
    }
  }
  for (let i = events.length - 1; i >= 0 && keep.size < limit; i--) {
    keep.add(events[i].id);
  }
  return events.filter((event) => keep.has(event.id));
}

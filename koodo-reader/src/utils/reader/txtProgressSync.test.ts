import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  acceptRemoteTxtBook,
  clearTxtSyncState,
  configureTxtSync,
  getTxtSyncState,
  markLocalTxtProgress,
  previewRemoteTxtBook,
  pullTxtBook,
  resolveTxtConflict,
  syncTxtBook,
} from "./txtProgressSync";

const storage = new Map<string, string>();
vi.stubGlobal("localStorage", {
  getItem: (key: string) => storage.get(key) ?? null,
  setItem: (key: string, value: string) => {
    storage.set(key, value);
  },
  removeItem: (key: string) => {
    storage.delete(key);
  },
});

type Remote = {
  offset: number;
  totalLength: number;
  revision: number;
  deviceId: string;
  mutationId: string;
  updatedAt: string;
};

let remote: Remote | null;
let clock = 1;
let putGate:
  | { started: () => void; release: Promise<void> }
  | null = null;

function jsonResponse(status: number, data: unknown) {
  return {
    status,
    text: async () => JSON.stringify(data),
  };
}

const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
  if (init?.method === "GET") {
    if (url.includes("/v1/txt/1/")) {
      if (!remote) return jsonResponse(404, { code: "NO_PROGRESS" });
      return jsonResponse(200, remote);
    }
  }
  if (init?.method === "PUT") {
    if (putGate) {
      const gate = putGate;
      putGate = null;
      gate.started();
      await gate.release;
    }
    const body = JSON.parse(String(init.body));
    if (!remote) {
      if (body.baseRevision !== 0) {
        return jsonResponse(409, { code: "CONFLICT", current: null });
      }
      remote = {
        offset: body.offset,
        totalLength: body.totalLength,
        revision: 1,
        deviceId: "windows",
        mutationId: body.mutationId,
        updatedAt: "2026-12-24T00:00:00Z",
      };
      return jsonResponse(201, remote);
    }
    if (
      remote.deviceId === "windows" &&
      remote.mutationId === body.mutationId &&
      remote.offset === body.offset &&
      remote.totalLength === body.totalLength &&
      remote.revision === body.baseRevision + 1
    ) {
      return jsonResponse(200, remote);
    }
    if (remote.revision !== body.baseRevision) {
      return jsonResponse(409, { code: "CONFLICT", current: remote });
    }
    remote = {
      ...remote,
      offset: body.offset,
      revision: remote.revision + 1,
      mutationId: body.mutationId,
    };
    return jsonResponse(200, remote);
  }
  return jsonResponse(404, { code: "NOT_FOUND" });
});
vi.stubGlobal("fetch", fetchMock);

const bookKey = "book-1";
const contentHash = "a".repeat(64);
const input = {
  bookKey,
  contentHash,
  offset: 100,
  totalLength: 1000,
  normalizeVersion: 1,
};

describe("txt progress sync queue", () => {
  beforeEach(() => {
    storage.clear();
    remote = null;
    putGate = null;
    clock += 1;
    fetchMock.mockClear();
    configureTxtSync({
      baseUrl: "http://sync.test/",
      token: "token",
      deviceId: "windows",
    });
  });

  it("creates remote progress once and handles idempotent replay", async () => {
    markLocalTxtProgress(input);
    const first = await syncTxtBook(bookKey);
    expect(first.status).toBe("synced");
    expect(first.record?.revision).toBe(1);
    expect(remote?.offset).toBe(100);
    const syncedState = getTxtSyncState(bookKey)!;
    const reopened = markLocalTxtProgress(input);
    expect(reopened.dirty).toBe(false);
    expect(reopened.localSeq).toBe(syncedState.localSeq);

    remote = { ...(remote as Remote), offset: 500, revision: 2, mutationId: "other" };
    const state = getTxtSyncState(bookKey) as any;
    state.baseRevision = 1;
    state.dirty = false;
    state.localOffset = 100;
    storage.set("yuedu.txtSync.state", JSON.stringify({ [bookKey]: state }));
    markLocalTxtProgress({ ...input, offset: 200 });
    const res = await syncTxtBook(bookKey);
    expect(res.status).toBe("conflict");
    expect(res.record?.offset).toBe(500);
    expect(remote?.revision).toBe(2);
  });

  it("resolves conflict local then uploads with new base revision", async () => {
    markLocalTxtProgress(input);
    await syncTxtBook(bookKey);
    remote = { ...(remote as Remote), offset: 500, revision: 2, mutationId: "phone" };
    markLocalTxtProgress({ ...input, offset: 200 });
    const conflict = await syncTxtBook(bookKey);
    expect(conflict.status).toBe("conflict");
    const resolved = resolveTxtConflict(bookKey, "local");
    expect(resolved?.revision).toBe(2);
    const after = await syncTxtBook(bookKey);
    expect(after.status).toBe("synced");
    expect(after.record?.revision).toBe(3);
    expect(remote?.offset).toBe(200);
    expect(getTxtSyncState(bookKey)?.dirty).toBe(false);
  });

  it("pulls clean remote updates and marks conflict when local is dirty", async () => {
    markLocalTxtProgress(input);
    await syncTxtBook(bookKey);
    remote = { ...(remote as Remote), offset: 300, revision: 2, mutationId: "phone" };
    const pulled = await pullTxtBook(bookKey);
    expect(pulled.status).toBe("remote");
    expect(pulled.record?.offset).toBe(300);
    expect(getTxtSyncState(bookKey)?.localOffset).toBe(300);

    remote = { ...(remote as Remote), offset: 400, revision: 3, mutationId: "phone2" };
    markLocalTxtProgress({ ...input, offset: 350 });
    const conflict = await pullTxtBook(bookKey);
    expect(conflict.status).toBe("conflict");
    expect(conflict.record?.offset).toBe(400);
    expect(resolveTxtConflict(bookKey, "remote")?.offset).toBe(400);
    expect(getTxtSyncState(bookKey)?.localOffset).toBe(400);
    expect(getTxtSyncState(bookKey)?.dirty).toBe(false);
  });

  it("keeps a newer local position arriving during an in-flight upload", async () => {
    let startedResolve!: () => void;
    let releaseResolve!: () => void;
    const started = new Promise<void>((resolve) => {
      startedResolve = resolve;
    });
    const release = new Promise<void>((resolve) => {
      releaseResolve = resolve;
    });
    putGate = { started: startedResolve, release };
    markLocalTxtProgress({ ...input, offset: 100 });
    const syncPromise = syncTxtBook(bookKey);
    await started;
    markLocalTxtProgress({ ...input, offset: 250 });
    releaseResolve();
    const result = await syncPromise;
    expect(result.status).toBe("synced");
    expect(result.record?.revision).toBe(2);
    expect(result.record?.offset).toBe(250);
    const state = getTxtSyncState(bookKey)!;
    expect(state.localOffset).toBe(250);
    expect(state.baseRevision).toBe(2);
    expect(state.inFlight).toBeNull();
    expect(state.dirty).toBe(false);
  });

  it("previews clean remote progress before explicit adoption", async () => {
    markLocalTxtProgress(input);
    await syncTxtBook(bookKey);
    markLocalTxtProgress({ ...input, offset: 300 });
    await syncTxtBook(bookKey);
    remote = { ...(remote as Remote), offset: 600, revision: 3, mutationId: "phone3" };
    const before = getTxtSyncState(bookKey)!;
    const preview = await previewRemoteTxtBook(bookKey);
    expect(preview.status).toBe("remote");
    expect(preview.record?.offset).toBe(600);
    expect(getTxtSyncState(bookKey)?.baseRevision).toBe(before.baseRevision);
    expect(getTxtSyncState(bookKey)?.localOffset).toBe(before.localOffset);
    const accepted = acceptRemoteTxtBook(bookKey, preview.record!);
    expect(accepted?.baseRevision).toBe(3);
    expect(accepted?.localOffset).toBe(600);
    expect(accepted?.dirty).toBe(false);

    markLocalTxtProgress({ ...input, offset: 700 });
    remote = { ...(remote as Remote), offset: 900, revision: 4, mutationId: "phone4" };
    const conflict = await previewRemoteTxtBook(bookKey);
    expect(conflict.status).toBe("conflict");
  });

  it("returns unconfigured without a server", async () => {
    clearTxtSyncState();
    storage.delete("yuedu.txtSync.config");
    markLocalTxtProgress(input);
    expect((await syncTxtBook(bookKey)).status).toBe("unconfigured");
    expect((await pullTxtBook(bookKey)).status).toBe("unconfigured");
  });
});

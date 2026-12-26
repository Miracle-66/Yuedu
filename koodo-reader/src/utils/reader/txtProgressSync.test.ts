import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  acceptRemoteTxtBook,
  clearTxtSyncState,
  checkTxtSyncAll,
  configureTxtSync,
  dropTxtSyncState,
  getTxtSyncState,
  listTxtSyncBookKeys,
  markLocalTxtProgress,
  pauseTxtSyncQueue,
  previewRemoteTxtBook,
  pullTxtBook,
  resolveTxtConflict,
  setTxtSyncGate,
  setTxtSyncNamespace,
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
let getGate:
  | { started: () => void; release: Promise<void> }
  | null = null;

function deferred() {
  let startedResolve!: () => void;
  let releaseResolve!: () => void;
  const started = new Promise<void>((resolve) => {
    startedResolve = resolve;
  });
  const release = new Promise<void>((resolve) => {
    releaseResolve = resolve;
  });
  return {
    gate: { started: startedResolve, release },
    started,
    release: releaseResolve,
  };
}

function jsonResponse(status: number, data: unknown) {
  return {
    status,
    text: async () => JSON.stringify(data),
  };
}

const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
  if (init?.method === "GET") {
    if (url.includes("/v1/txt/1/")) {
      if (getGate) {
        const gate = getGate;
        getGate = null;
        gate.started();
        await gate.release;
      }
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
    getGate = null;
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
    expect(getTxtSyncState(bookKey)?.localOffset).toBe(100);
    expect(acceptRemoteTxtBook(bookKey,pulled.record!)?.localOffset).toBe(300);

    remote = { ...(remote as Remote), offset: 400, revision: 3, mutationId: "phone2" };
    markLocalTxtProgress({ ...input, offset: 350 });
    const conflict = await pullTxtBook(bookKey);
    expect(conflict.status).toBe("conflict");
    expect(conflict.record?.offset).toBe(400);
    expect(resolveTxtConflict(bookKey, "remote")?.offset).toBe(400);
    expect(getTxtSyncState(bookKey)?.localOffset).toBe(350);
    acceptRemoteTxtBook(bookKey,conflict.record!);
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

  it('counts an unindexed book without uploading zero or including orphan records',async()=>{
    markLocalTxtProgress(input);
    expect(await checkTxtSyncAll(true,['new','new'])).toMatchObject({unindexed:1,checked:0,uploaded:0});
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it('does not reuse a revision on profile switch',async()=>{
    markLocalTxtProgress(input); await syncTxtBook(bookKey);
    markLocalTxtProgress({...input,offset:200});
    configureTxtSync({baseUrl:'https://second.test',token:'second',deviceId:'pc'});
    remote={...remote!,offset:950}; fetchMock.mockClear();
    expect(await checkTxtSyncAll()).toMatchObject({checked:1,conflicts:1,uploaded:0,same:0});
    expect(fetchMock).toHaveBeenCalledTimes(1); expect(remote.offset).toBe(950);
  });
  it('check is read only and stale tickets cannot be accepted',async()=>{
    markLocalTxtProgress(input); await syncTxtBook(bookKey);
    remote={...remote!,offset:800,revision:2}; const before=JSON.stringify([...storage]);
    expect(await checkTxtSyncAll(false)).toMatchObject({remote:1,applied:0});
    expect(JSON.stringify([...storage])).toBe(before);
    const preview=await previewRemoteTxtBook(bookKey); expect(preview.status).toBe('remote');
    markLocalTxtProgress({...input,offset:300});
    expect(acceptRemoteTxtBook(bookKey,preview.record!)).toBeNull();
  });
  it.each(['disable','drop','pause','edition'])('stops after GET on %s',async action=>{
    markLocalTxtProgress(input);const d=deferred();getGate=d.gate;
    const task=syncTxtBook(bookKey);await d.started;
    if(action==='disable')setTxtSyncGate(()=>false);
    if(action==='drop')dropTxtSyncState(bookKey);
    if(action==='pause')pauseTxtSyncQueue(true);
    if(action==='edition')markLocalTxtProgress({...input,contentHash:'b'.repeat(64)});
    d.release();const result=await task;setTxtSyncGate(null);pauseTxtSyncQueue(false);
    expect(result.status).toBe('skipped');expect(fetchMock).toHaveBeenCalledTimes(1);
    if(action==='drop') expect(getTxtSyncState(bookKey)).toBeNull();
  });
  it('ignores old PUT after edition replacement',async()=>{
    markLocalTxtProgress(input);const d=deferred();putGate=d.gate;
    const task=syncTxtBook(bookKey);await d.started;
    markLocalTxtProgress({...input,contentHash:'b'.repeat(64)}); d.release();
    expect((await task).status).toBe('skipped');expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(getTxtSyncState(bookKey)).toMatchObject({baseRevision:null,dirty:true});
  });
  it("returns unconfigured without a server", async () => {
    clearTxtSyncState();
    storage.delete("yuedu.txtSync.config");
    markLocalTxtProgress(input);
    expect((await syncTxtBook(bookKey)).status).toBe("unconfigured");
    expect((await pullTxtBook(bookKey)).status).toBe("unconfigured");
  });
});

describe("txt sync library boundary", () => {
  beforeEach(() => {
    storage.clear();
    remote = null;
    putGate = null;
    getGate = null;
    fetchMock.mockClear();
    setTxtSyncGate(null);
    setTxtSyncNamespace("");
    pauseTxtSyncQueue(false);
    configureTxtSync({
      baseUrl: "http://sync.test/",
      token: "token",
      deviceId: "windows",
    });
  });
  afterEach(() => {
    setTxtSyncGate(null);
    setTxtSyncNamespace("");
    pauseTxtSyncQueue(false);
  });

  it("sends no request for a book the gate refuses", async () => {
    markLocalTxtProgress(input);
    setTxtSyncGate((key) => key !== bookKey);
    expect((await syncTxtBook(bookKey)).status).toBe("skipped");
    expect((await pullTxtBook(bookKey)).status).toBe("skipped");
    expect((await previewRemoteTxtBook(bookKey)).status).toBe("skipped");
    expect(fetchMock).not.toHaveBeenCalled();
    setTxtSyncGate(null);
    expect((await syncTxtBook(bookKey)).status).toBe("synced");
    expect(fetchMock).toHaveBeenCalled();
  });

  it("treats a throwing gate as a refusal", async () => {
    markLocalTxtProgress(input);
    setTxtSyncGate(() => {
      throw new Error("library unavailable");
    });
    expect((await syncTxtBook(bookKey)).status).toBe("skipped");
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("keeps the pending queue per library folder", () => {
    setTxtSyncNamespace("D:/LibraryA/");
    markLocalTxtProgress(input);
    expect(storage.has("yuedu.txtSync.state.D:/LibraryA")).toBe(true);
    expect(listTxtSyncBookKeys()).toEqual([bookKey]);

    setTxtSyncNamespace("D:/LibraryB");
    expect(getTxtSyncState(bookKey)).toBeNull();
    expect(listTxtSyncBookKeys()).toEqual([]);

    // A response that arrives after the switch must not write into the
    // library the request was made for.
    pauseTxtSyncQueue(true);
    markLocalTxtProgress({ ...input, offset: 400 });
    expect(storage.has("yuedu.txtSync.state.D:/LibraryB")).toBe(false);
    pauseTxtSyncQueue(false);
    markLocalTxtProgress({ ...input, offset: 400 });
    expect(getTxtSyncState(bookKey)?.localOffset).toBe(400);

    dropTxtSyncState(bookKey);
    expect(getTxtSyncState(bookKey)).toBeNull();
    expect(storage.has("yuedu.txtSync.state.D:/LibraryA")).toBe(true);
  });

  it("drops a late upload receipt after the library folder switched", async () => {
    setTxtSyncNamespace("D:/LibraryA");
    markLocalTxtProgress(input);
    const { gate, started, release } = deferred();
    putGate = gate;
    const syncPromise = syncTxtBook(bookKey);
    await started;
    const before = storage.get("yuedu.txtSync.state.D:/LibraryA");
    setTxtSyncNamespace("D:/LibraryB");
    release();
    expect((await syncPromise).status).toBe("skipped");
    expect(storage.get("yuedu.txtSync.state.D:/LibraryA")).toBe(before);
    expect(storage.has("yuedu.txtSync.state.D:/LibraryB")).toBe(false);
    expect(getTxtSyncState(bookKey)).toBeNull();
  });

  it("drops a late pull receipt after the library folder switched", async () => {
    remote = {
      offset: 600,
      totalLength: 1000,
      revision: 3,
      deviceId: "android",
      mutationId: "phone-3",
      updatedAt: "2026-12-24T00:00:00Z",
    };
    setTxtSyncNamespace("D:/LibraryA");
    markLocalTxtProgress(input);
    const { gate, started, release } = deferred();
    getGate = gate;
    const pullPromise = pullTxtBook(bookKey);
    await started;
    setTxtSyncNamespace("D:/LibraryB");
    release();
    expect((await pullPromise).status).toBe("skipped");
    const libraryA = JSON.parse(
      storage.get("yuedu.txtSync.state.D:/LibraryA") || "{}"
    );
    expect(libraryA[bookKey].baseRevision).toBeNull();
    expect(storage.has("yuedu.txtSync.state.D:/LibraryB")).toBe(false);
  });

  it("drops a late preview receipt after the library folder switched", async () => {
    remote = {
      offset: 600,
      totalLength: 1000,
      revision: 3,
      deviceId: "android",
      mutationId: "phone-3",
      updatedAt: "2026-12-24T00:00:00Z",
    };
    setTxtSyncNamespace("D:/LibraryA");
    markLocalTxtProgress(input);
    const { gate, started, release } = deferred();
    getGate = gate;
    const previewPromise = previewRemoteTxtBook(bookKey);
    await started;
    setTxtSyncNamespace("D:/LibraryB");
    release();
    expect((await previewPromise).status).toBe("skipped");
    expect(storage.has("yuedu.txtSync.state.D:/LibraryB")).toBe(false);
  });
});

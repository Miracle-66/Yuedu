import { EventEmitter } from "node:events";
import { createRequire } from "node:module";
import { resolve } from "node:path";
import { expect, it, onTestFinished, vi, type Mock } from "vitest";
import type { TxtRemoteRecord, TxtSyncResult, TxtSyncState } from "../reader/txtProgressSync";

const { createTxtSyncOwner } = createRequire(import.meta.url)("./txt-sync-owner.js") as
  typeof import("./txt-sync-owner.js");

const appPage = "file:///koodo-test/index.html";
const libraryA = resolve("txt-owner-library-a");
const libraryB = resolve("txt-owner-library-b");
const storeKey = "txtProgressClient";
const importedKey = "txtProgressClientImported";
const configKey = "yuedu.txtSync.config";
const stateKey = (namespace: string) => `yuedu.txtSync.state.${namespace}`;
const config = {
  profileId: "existing-profile",
  baseUrl: "https://sync.example.test",
  token: "test-token",
  deviceId: "desktop",
};
const bookKey = "book-1";
const content = { contentHash: "a".repeat(64), normalizeVersion: 1, totalLength: 1000 };
const policy = (namespace = libraryA, enabled = true) => ({ namespace, enabled, deletedKeys: [] });
const syncBook = { action: "sync", bookKey };

type Entries = Record<string, string>;

function memoryStore() {
  const data = new Map<string, Entries | true>();
  return {
    get: vi.fn((key: string) => structuredClone(data.get(key))),
    set: vi.fn((key: string, entries: Entries | true) => { data.set(key, structuredClone(entries)); }),
    entries: () => structuredClone(data.get(storeKey) as Entries | undefined),
    clear: () => data.clear(),
  };
}

function windowEvent(route: string) {
  const mainFrame = { url: `${appPage}#/${route}` };
  return { sender: Object.assign(new EventEmitter(), { mainFrame }), senderFrame: mainFrame };
}

async function start(store = memoryStore(), legacy: Entries = { [configKey]: JSON.stringify(config) }) {
  vi.resetModules();
  const core = await import("../reader/txtProgressSync");
  const manager = windowEvent("manager");
  const transport = vi.fn<typeof fetch>(async () => { throw new Error("Unexpected TXT sync request"); });
  const owner = createTxtSyncOwner({
    core,
    store,
    fetch: transport,
    isManager: (sender: unknown) => sender === manager.sender,
    isAppPage: (url: string) => url.split("#")[0] === appPage,
    localServiceInfo: () => null,
  });
  onTestFinished(() => owner.stop());
  owner.syncCommand(manager, { action: "initialize", policy: policy(), legacy });

  function reader(key = bookKey, namespace = libraryA) {
    const event = windowEvent(`txt/${encodeURIComponent(key)}`);
    owner.registerReader(event.sender, { url: event.senderFrame.url, storagePath: namespace }, manager.sender);
    return event;
  }
  function capture(event: ReturnType<typeof windowEvent>, offset: number, key = bookKey) {
    return {
      action: "mark",
      capture: owner.syncCommand(event, { action: "beginCapture", bookKey: key }),
      input: { ...content, bookKey: key, offset },
    };
  }
  return {
    owner, manager, store, transport, reader, capture,
    mark: (event: ReturnType<typeof windowEvent>, offset: number, key = bookKey) =>
      owner.asyncCommand(event, capture(event, offset, key)),
    state: () => owner.syncCommand(manager, { action: "state", bookKey }),
  };
}

function remote(offset: number, revision: number, mutationId = "other-device-mutation"): TxtRemoteRecord {
  return { offset, revision, mutationId, totalLength: content.totalLength, deviceId: "remote", updatedAt: "2026-01-01T00:00:00Z" };
}

const missing = () => Response.json({ code: "NO_PROGRESS" }, { status: 404 });
type Transport = Mock<typeof fetch>;
const methods = (transport: Transport) => transport.mock.calls.map(([, init]) => init?.method);

function holdNext(transport: Transport) {
  const { promise, resolve } = Promise.withResolvers<Response>();
  transport.mockImplementationOnce(() => promise);
  onTestFinished(() => resolve(Response.json({}, { status: 503 })));
  return resolve;
}

function putPayload(transport: Transport) {
  const init = transport.mock.calls[1]?.[1];
  expect(init?.method).toBe("PUT");
  return JSON.parse(String(init?.body)) as Omit<NonNullable<TxtSyncState["inFlight"]>, "localSeq">;
}

it("migrates raw entries and resumes the saved mutation without replaying stale legacy after restart", async () => {
  const staged = { mutationId: "legacy-mutation-id", offset: 100, totalLength: 1000, baseRevision: 4 };
  const migrated: TxtSyncState = {
    ...content, bookKey, profileId: config.profileId, incarnation: "legacy-edition",
    localOffset: 100, localSeq: 7, dirty: true, baseRevision: 4, baseOffset: 80,
    inFlight: { ...staged, localSeq: 7 }, pendingRemote: null,
    lastSuccessAt: null, retryAt: null, lastError: null,
  };
  const legacy = {
    [configKey]: JSON.stringify(config, null, 2),
    [stateKey(libraryA)]: JSON.stringify({ [bookKey]: migrated }, null, 2),
    [stateKey(libraryB)]: "{ }",
    "yuedu.txtSync.state": "{}",
    "yuedu.txtSync.source": '"manual"',
    "yuedu.txtSync.restore": JSON.stringify({ config, source: "manual" }),
  };
  const store = memoryStore();
  const first = await start(store, legacy);
  expect(store.set.mock.calls).toEqual([[storeKey, legacy], [importedKey, true]]);
  expect(store.get(storeKey)).toStrictEqual(legacy);
  expect(store.get(importedKey)).toBe(true);
  expect(first.state()).toEqual(migrated);

  const receipt = remote(staged.offset, 5, staged.mutationId);
  first.transport.mockResolvedValueOnce(Response.json(remote(80, 4)))
    .mockResolvedValueOnce(Response.json(receipt));
  expect(await first.owner.asyncCommand(first.reader(), syncBook)).toMatchObject({ status: "synced", record: receipt });
  expect(putPayload(first.transport)).toEqual(staged);
  const saved = store.get(storeKey);
  first.owner.stop();
  store.set.mockClear();

  const restarted = await start(store, legacy);
  expect(restarted.state()).toMatchObject({ profileId: config.profileId, baseRevision: 5, dirty: false, inFlight: null });
  expect(await restarted.owner.asyncCommand(restarted.manager, { action: "flush" })).toEqual([]);
  expect(restarted.transport).not.toHaveBeenCalled();
  expect(store.set).not.toHaveBeenCalled();
  expect(store.get(storeKey)).toStrictEqual(saved);
});

it("does not commit an import whose readback differs and retries the real legacy keys on restart", async () => {
  const legacy = { [configKey]: JSON.stringify(config), [stateKey(libraryA)]: "{ }" };
  const store = memoryStore();
  store.get.mockReturnValueOnce(undefined).mockReturnValueOnce(undefined).mockReturnValueOnce({});
  await expect(start(store, legacy)).rejects.toThrow("did not survive migration");
  expect(store.get(importedKey)).toBeUndefined();
  store.set(storeKey, {});

  const restarted = await start(store, legacy);
  expect(restarted.owner.syncCommand(restarted.manager, { action: "config" })).toEqual(config);
  expect(store.entries()).toStrictEqual(legacy);
  expect(store.get(importedKey)).toBe(true);
  expect(restarted.owner.syncCommand(restarted.manager, { action: "initialize", policy: policy(), legacy: {} })).toBe(false);
});

it("rejects an unmanaged lookalike reader and an app subframe", async () => {
  const { owner, reader, capture, mark, store, transport } = await start();
  const managed = reader();
  await mark(managed, 100);
  const unmanaged = windowEvent("txt/book-1");
  owner.registerReader(unmanaged.sender, { url: unmanaged.senderFrame.url, storagePath: libraryA }, windowEvent("manager").sender);
  const denied = "TXT progress operation is not allowed";
  store.set.mockClear();

  expect(() => owner.syncCommand(unmanaged, { action: "state", bookKey })).toThrow(denied);
  await expect(owner.asyncCommand(unmanaged, { action: "preview", bookKey })).rejects.toThrow(denied);
  await expect(owner.asyncCommand(unmanaged, capture(managed, 200))).rejects.toThrow(denied);
  expect(() => owner.syncCommand({ ...managed, senderFrame: { ...managed.senderFrame } }, { action: "state", bookKey })).toThrow(denied);
  expect(transport).not.toHaveBeenCalled();
  expect(store.set).not.toHaveBeenCalled();
});

it("accepts a preview once, only from its reader and after matching offset readback", async () => {
  const { owner, reader, mark, state, store, transport } = await start();
  const origin = reader();
  const other = reader();
  await mark(origin, 100);
  store.set.mockClear();
  const record = remote(400, 2);
  transport.mockResolvedValueOnce(Response.json(record));

  const preview = await owner.asyncCommand(origin, { action: "preview", bookKey }) as TxtSyncResult;
  expect(preview).toMatchObject({ status: "conflict", record, previewId: expect.any(String) });
  const validate = { action: "validate", bookKey, previewId: preview.previewId };
  const accept = { ...validate, action: "accept", observedOffset: record.offset };
  expect(owner.syncCommand(other, validate)).toBe(false);
  expect(owner.syncCommand(other, accept)).toBeNull();
  expect(owner.syncCommand(origin, { ...accept, observedOffset: 399 })).toBeNull();
  expect(owner.syncCommand(origin, validate)).toBe(true);
  expect(state()).toMatchObject({ localOffset: 100, localSeq: 1 });
  expect(store.set).not.toHaveBeenCalled();

  const accepted = owner.syncCommand(origin, accept);
  expect(accepted).toMatchObject({ localOffset: 400, localSeq: 2, baseRevision: 2, baseOffset: 400, dirty: false });
  expect(state()).toEqual(accepted);
  expect(owner.syncCommand(origin, validate)).toBe(false);
  expect(owner.syncCommand(origin, accept)).toBeNull();
  expect(store.set).toHaveBeenCalledTimes(1);
});

it("does not let an older async capture replace a newer committed page", async () => {
  const { owner, reader, capture, mark, state, store } = await start();
  const delayed = reader();
  const old = capture(delayed, 100);
  const saved = await mark(reader(), 250);
  store.set.mockClear();
  await expect(owner.asyncCommand(delayed, old)).resolves.toBeNull();
  expect(state()).toEqual(saved);
  expect(store.set).not.toHaveBeenCalled();
});

it("expires a reader's otherwise current ticket after five minutes without writing", async () => {
  const { owner, reader, mark, state, store, transport } = await start();
  const event = reader();
  const before = await mark(event, 100);
  const record = remote(400, 2);
  transport.mockResolvedValueOnce(Response.json(record));
  const preview = await owner.asyncCommand(event, { action: "preview", bookKey }) as TxtSyncResult;
  expect(preview.previewId).toBeTruthy();
  const command = { action: "validate", bookKey, previewId: preview.previewId };
  expect(owner.syncCommand(event, command)).toBe(true);
  store.set.mockClear();
  const afterExpiry = Date.now() + 5 * 60_000 + 1;
  const clock = vi.spyOn(Date, "now").mockReturnValue(afterExpiry);
  try {
    expect(owner.syncCommand(event, command)).toBe(false);
    expect(owner.syncCommand(event, { ...command, action: "accept", observedOffset: 400 })).toBeNull();
    expect(state()).toEqual(before);
    expect(store.set).not.toHaveBeenCalled();
  } finally {
    clock.mockRestore();
  }
});

it("rejects mark when store.set throws without losing the last committed state or consuming the capture", async () => {
  const { owner, reader, mark, capture, state, store } = await start();
  const event = reader();
  const earlier = await mark(event, 100);
  expect(earlier).toMatchObject({ localOffset: 100, localSeq: 1 });
  const persisted = store.get(storeKey);
  const next = capture(event, 250);
  const failure = new Error("simulated disk write failure");
  store.set.mockImplementationOnce(() => { throw failure; });

  await expect(owner.asyncCommand(event, next)).rejects.toBe(failure);
  expect(state()).toEqual(earlier);
  expect(store.get(storeKey)).toStrictEqual(persisted);
  expect(await owner.asyncCommand(event, next)).toMatchObject({ localOffset: 250, localSeq: 2 });
});

it.each([
  { method: "GET", boundary: "library switch" },
  { method: "PUT", boundary: "library switch" },
  { method: "GET", boundary: "disable" },
  { method: "PUT", boundary: "disable" },
])("discards a successful late $method after $boundary", async ({ method, boundary }) => {
  const { owner, manager, reader, mark, state, store, transport } = await start();
  const event = reader();
  await mark(event, 100);
  if (method === "PUT") transport.mockResolvedValueOnce(missing());
  const release = holdNext(transport);
  const task = owner.asyncCommand(event, syncBook);
  const requests = method === "PUT" ? ["GET", "PUT"] : ["GET"];
  await vi.waitFor(() => expect(methods(transport)).toEqual(requests));
  const receipt = remote(100, 1, method === "PUT" ? putPayload(transport).mutationId : undefined);
  const oldLibrary = store.entries()?.[stateKey(libraryA)];

  if (boundary === "library switch") {
    owner.syncCommand(manager, { action: "policy", policy: policy(libraryB) });
    expect(await mark(reader(bookKey, libraryB), 275)).toMatchObject({ localOffset: 275, baseRevision: null });
  } else {
    owner.syncCommand(manager, { action: "policy", policy: policy(libraryA, false) });
  }
  const beforeReply = store.get(storeKey);
  store.set.mockClear();
  release(Response.json(receipt, { status: method === "PUT" ? 201 : 200 }));

  expect(await task).toMatchObject({ status: "skipped", bookKey });
  expect(methods(transport)).toEqual(requests);
  expect(store.set).not.toHaveBeenCalled();
  expect(store.get(storeKey)).toStrictEqual(beforeReply);
  expect(store.entries()?.[stateKey(libraryA)]).toBe(oldLibrary);
  expect(state()).toMatchObject({ localOffset: boundary === "library switch" ? 275 : 100, baseRevision: null });
});

it("discards a successful PUT across clear and a new post-clear store survives restart", async () => {
  const { owner, manager, reader, capture, mark, state, store, transport } = await start();
  const oldReader = reader();
  await mark(oldReader, 100);
  const oldCapture = capture(oldReader, 300);
  transport.mockResolvedValueOnce(missing());
  const release = holdNext(transport);
  const oldTask = owner.asyncCommand(oldReader, syncBook);
  await vi.waitFor(() => expect(methods(transport)).toEqual(["GET", "PUT"]));
  const oldPayload = putPayload(transport);

  owner.syncCommand(manager, { action: "pause", paused: true });
  store.clear();
  owner.reset();
  expect(owner.syncCommand(manager, { action: "initialize", policy: policy(), legacy: {} })).toBe(true);
  expect(state()).toBeNull();
  expect(store.get(importedKey)).toBe(true);
  const saved = await mark(reader(), 250);
  const onDisk = store.entries();
  release(Response.json(remote(oldPayload.offset, 1, oldPayload.mutationId), { status: 201 }));
  await expect(oldTask).resolves.toMatchObject({ status: "skipped" });
  expect(state()).toEqual(saved);
  expect(store.entries()).toEqual(onDisk);
  expect(owner.syncCommand(oldReader, { action: "beginCapture", bookKey })).toBeNull();
  await expect(owner.asyncCommand(oldReader, oldCapture)).resolves.toBeNull();
  owner.stop();
  expect((await start(store, {})).state()).toEqual(saved);
});

it("coalesces same-book uploads and keeps another book with the same content behind the active PUT", async () => {
  const { owner, reader, mark, transport } = await start();
  const original = reader();
  const copyKey = "different-key-same-content";
  const copy = reader(copyKey);
  await mark(original, 100);
  await mark(copy, 300, copyKey);
  transport.mockResolvedValueOnce(missing());
  const release = holdNext(transport);
  const first = owner.asyncCommand(original, syncBook);
  await vi.waitFor(() => expect(methods(transport)).toEqual(["GET", "PUT"]));
  const sent = putPayload(transport);
  expect(sent).toMatchObject({ offset: 100, baseRevision: 0 });
  const receipt = remote(sent.offset, sent.baseRevision + 1, sent.mutationId);
  transport.mockResolvedValueOnce(Response.json(receipt));

  const duplicate = owner.asyncCommand(reader(), syncBook);
  const queued = owner.asyncCommand(copy, { action: "sync", bookKey: copyKey });
  await new Promise<void>((resolve) => setImmediate(resolve));
  expect(methods(transport)).toEqual(["GET", "PUT"]);
  release(Response.json(receipt, { status: 201 }));

  const result = await first;
  expect(result).toMatchObject({ status: "synced", record: receipt });
  expect(await duplicate).toEqual(result);
  expect(await queued).toMatchObject({ status: "conflict", bookKey: copyKey, record: receipt });
  expect(methods(transport)).toEqual(["GET", "PUT", "GET"]);
  expect(transport.mock.calls.map(([url]) => url)).toEqual(Array(3).fill(`${config.baseUrl}/v1/txt/1/${content.contentHash}`));
});

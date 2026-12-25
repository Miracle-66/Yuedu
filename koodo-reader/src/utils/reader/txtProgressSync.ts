export interface TxtSyncConfig {
  baseUrl: string;
  token: string;
  deviceId: string;
}

export interface TxtSyncBookInput {
  bookKey: string;
  contentHash: string;
  offset: number;
  totalLength: number;
  normalizeVersion: number;
}

export interface TxtRemoteRecord {
  offset: number;
  totalLength: number;
  revision: number;
  deviceId: string;
  mutationId: string;
  updatedAt: string;
}

interface TxtInFlight {
  mutationId: string;
  offset: number;
  totalLength: number;
  baseRevision: number;
  localSeq: number;
}

interface TxtPendingRemote {
  record: TxtRemoteRecord;
  localOffset: number;
}

export interface TxtSyncState {
  bookKey: string;
  contentHash: string;
  totalLength: number;
  normalizeVersion: number;
  localOffset: number;
  localSeq: number;
  dirty: boolean;
  baseRevision: number | null;
  baseOffset: number | null;
  inFlight: TxtInFlight | null;
  pendingRemote: TxtPendingRemote | null;
  lastSuccessAt: number | null;
  retryAt: number | null;
  lastError: string | null;
}

export type TxtSyncResultStatus =
  | "unconfigured"
  | "clean"
  | "synced"
  | "remote"
  | "conflict"
  | "length_mismatch"
  | "auth_error"
  | "retry"
  | "skipped"
  | "error";

export interface TxtSyncResult {
  status: TxtSyncResultStatus;
  record?: TxtRemoteRecord | null;
  bookKey?: string;
}

export const TXT_SYNC_KEY_PREFIX = "yuedu.txtSync.";
const CONFIG_KEY = `${TXT_SYNC_KEY_PREFIX}config`;
const STATE_KEY = `${TXT_SYNC_KEY_PREFIX}state`;
const REQUEST_TIMEOUT_MS = 10000;
const MAX_ROUNDS = 3;

// The app layer decides whether a book may talk to the service at all
// (master switch off, book in recycle bin, library switched away).
let syncGate: (bookKey: string) => boolean = () => true;

export function setTxtSyncGate(gate: ((bookKey: string) => boolean) | null) {
  syncGate = gate || (() => true);
}

function isSyncAllowed(bookKey: string): boolean {
  try {
    return syncGate(bookKey);
  } catch {
    return false;
  }
}

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = globalThis.localStorage?.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function writeJson(key: string, value: unknown): void {
  try {
    globalThis.localStorage?.setItem(key, JSON.stringify(value));
  } catch {
    return;
  }
}

function createMutationId(): string {
  if (typeof globalThis.crypto?.randomUUID === "function") {
    return globalThis.crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function normalizeBaseUrl(value: string): string {
  return value.trim().replace(/\/+$/u, "");
}

export function configureTxtSync(config: TxtSyncConfig): TxtSyncConfig {
  const normalized: TxtSyncConfig = {
    baseUrl: normalizeBaseUrl(config.baseUrl),
    token: config.token.trim(),
    deviceId: config.deviceId.trim() || "windows",
  };
  writeJson(CONFIG_KEY, normalized);
  return normalized;
}

export function getTxtSyncConfig(): TxtSyncConfig | null {
  const config = readJson<TxtSyncConfig | null>(CONFIG_KEY, null);
  if (
    !config ||
    !config.baseUrl ||
    !config.token ||
    !/^https?:\/\//u.test(config.baseUrl)
  ) {
    return null;
  }
  return config;
}

let libraryNamespace = "";
let queuePaused = false;

/** The pending queue belongs to one library: switching libraries must not
 *  replay the previous library's offsets into the new one. */
export function setTxtSyncNamespace(namespace: string): void {
  libraryNamespace = (namespace || "").replace(/[\\/]+$/u, "");
}

export function pauseTxtSyncQueue(paused: boolean): void {
  queuePaused = paused;
}

function stateKey(namespace = libraryNamespace): string {
  return namespace ? `${STATE_KEY}.${namespace}` : STATE_KEY;
}

function loadStateMap(namespace = libraryNamespace): Record<string, TxtSyncState> {
  return readJson<Record<string, TxtSyncState>>(stateKey(namespace), {});
}

function saveStateMap(
  map: Record<string, TxtSyncState>,
  namespace = libraryNamespace
): void {
  if (queuePaused) {
    return;
  }
  writeJson(stateKey(namespace), map);
}

/** A response that arrives after the library folder changed must be dropped:
 *  writing it would inject the previous library's offsets into the new one. */
function libraryChanged(namespace: string): boolean {
  return namespace !== libraryNamespace;
}

function getState(bookKey: string, namespace = libraryNamespace): TxtSyncState | null {
  return loadStateMap(namespace)[bookKey] || null;
}

function saveState(state: TxtSyncState, namespace = libraryNamespace): void {
  if (queuePaused || libraryChanged(namespace)) {
    return;
  }
  const map = loadStateMap(namespace);
  map[state.bookKey] = state;
  saveStateMap(map, namespace);
}

export function getTxtSyncState(bookKey: string): TxtSyncState | null {
  return getState(bookKey);
}

export function clearTxtSyncState(): void {
  try {
    globalThis.localStorage?.removeItem(stateKey());
  } catch {
    return;
  }
}

export function markLocalTxtProgress(input: TxtSyncBookInput): TxtSyncState {
  const existing = getState(input.bookKey);
  const editionChanged =
    !existing ||
    existing.contentHash !== input.contentHash ||
    existing.totalLength !== input.totalLength ||
    existing.normalizeVersion !== input.normalizeVersion;
  const state: TxtSyncState = existing
    ? { ...existing }
    : {
        bookKey: input.bookKey,
        contentHash: input.contentHash,
        totalLength: input.totalLength,
        normalizeVersion: input.normalizeVersion,
        localOffset: input.offset,
        localSeq: 0,
        dirty: false,
        baseRevision: null,
        baseOffset: null,
        inFlight: null,
        pendingRemote: null,
        lastSuccessAt: null,
        retryAt: null,
        lastError: null,
      };
  if (editionChanged) {
    state.contentHash = input.contentHash;
    state.totalLength = input.totalLength;
    state.normalizeVersion = input.normalizeVersion;
    state.baseRevision = null;
    state.baseOffset = null;
    state.inFlight = null;
    state.pendingRemote = null;
    state.lastError = null;
  } else if (existing && existing.localOffset === input.offset) {
    return existing;
  }
  state.localOffset = input.offset;
  state.localSeq += 1;
  state.dirty = true;
  state.retryAt = null;
  saveState(state);
  return state;
}

async function requestJson(
  url: string,
  config: TxtSyncConfig,
  init: RequestInit
): Promise<{ status: number; data: any }> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  try {
    const response = await fetch(url, {
      ...init,
      headers: {
        Authorization: `Bearer ${config.token}`,
        "Content-Type": "application/json",
        ...(init.headers || {}),
      },
      signal: controller.signal,
    });
    const text = await response.text();
    let data: any = null;
    if (text) {
      try {
        data = JSON.parse(text);
      } catch {
        data = null;
      }
    }
    return { status: response.status, data };
  } finally {
    clearTimeout(timer);
  }
}

function isRemoteRecord(value: any): value is TxtRemoteRecord {
  return (
    value &&
    Number.isSafeInteger(value.offset) &&
    Number.isSafeInteger(value.totalLength) &&
    Number.isSafeInteger(value.revision) &&
    typeof value.deviceId === "string" &&
    typeof value.mutationId === "string" &&
    typeof value.updatedAt === "string"
  );
}

export async function syncTxtBook(
  bookKey: string,
  configOverride?: TxtSyncConfig
): Promise<TxtSyncResult> {
  if (!isSyncAllowed(bookKey)) {
    return { status: "skipped", bookKey };
  }
  const config = configOverride || getTxtSyncConfig();
  if (!config) {
    return { status: "unconfigured", bookKey };
  }
  const entryNamespace = libraryNamespace;
  let state = getState(bookKey, entryNamespace);
  if (!state) {
    return { status: "clean", bookKey };
  }
  if (state.pendingRemote) {
    return {
      status: "conflict",
      record: state.pendingRemote.record,
      bookKey,
    };
  }
  if (!state.dirty && !state.inFlight && state.baseRevision !== null) {
    return { status: "clean", bookKey };
  }
  const baseUrl = normalizeBaseUrl(config.baseUrl);
  const getEndpoint = () =>
    `${baseUrl}/v1/txt/${state!.normalizeVersion}/${state!.contentHash}`;
  try {
    if (state.baseRevision === null) {
      const response = await requestJson(getEndpoint(), config, {
        method: "GET",
      });
      if (libraryChanged(entryNamespace)) {
        return { status: "skipped", bookKey };
      }
      state = getState(bookKey, entryNamespace) || state!;
      if (state.pendingRemote) {
        return {
          status: "conflict",
          record: state.pendingRemote.record,
          bookKey,
        };
      }
      if (response.status === 404 && response.data?.code === "NO_PROGRESS") {
        state.baseRevision = 0;
        state.baseOffset = null;
        saveState(state, entryNamespace);
      } else if (response.status === 200 && isRemoteRecord(response.data)) {
        const remote = response.data;
        if (state.dirty && state.localOffset !== remote.offset) {
          state.pendingRemote = { record: remote, localOffset: state.localOffset };
          state.lastError = "conflict";
          saveState(state, entryNamespace);
          return { status: "conflict", record: remote, bookKey };
        }
        state.baseRevision = remote.revision;
        state.baseOffset = remote.offset;
        state.localOffset = remote.offset;
        state.dirty = false;
        state.lastSuccessAt = Date.now();
        state.lastError = null;
        saveState(state, entryNamespace);
        return { status: "synced", record: remote, bookKey };
      } else if (response.status === 401 || response.status === 403) {
        state.lastError = "unauthorized";
        saveState(state, entryNamespace);
        return { status: "auth_error", bookKey };
      } else if (response.status >= 500 || response.status === 429) {
        state.lastError = "retry";
        state.retryAt = Date.now() + 5000;
        saveState(state, entryNamespace);
        return { status: "retry", bookKey };
      } else {
        state.lastError = "protocol";
        saveState(state, entryNamespace);
        return { status: "error", bookKey };
      }
    }

    for (let round = 0; round < MAX_ROUNDS; round++) {
      if (libraryChanged(entryNamespace)) {
        return { status: "skipped", bookKey };
      }
      state = getState(bookKey, entryNamespace) || state!;
      if (state.pendingRemote) {
        return {
          status: "conflict",
          record: state.pendingRemote.record,
          bookKey,
        };
      }
      if (!state.inFlight) {
        if (!state.dirty || state.baseRevision === null) {
          saveState(state, entryNamespace);
          return { status: "clean", bookKey };
        }
        state.inFlight = {
          mutationId: createMutationId(),
          offset: state.localOffset,
          totalLength: state.totalLength,
          baseRevision: state.baseRevision,
          localSeq: state.localSeq,
        };
        saveState(state, entryNamespace);
      }
      const inFlight = state.inFlight;
      const response = await requestJson(getEndpoint(), config, {
        method: "PUT",
        body: JSON.stringify({
          baseRevision: inFlight.baseRevision,
          offset: inFlight.offset,
          totalLength: inFlight.totalLength,
          mutationId: inFlight.mutationId,
        }),
      });
      if (libraryChanged(entryNamespace)) {
        return { status: "skipped", bookKey };
      }
      const latest = getState(bookKey, entryNamespace) || state!;
      if (
        (response.status === 200 || response.status === 201) &&
        isRemoteRecord(response.data)
      ) {
        const record = response.data;
        latest.baseRevision = record.revision;
        latest.baseOffset = record.offset;
        latest.lastSuccessAt = Date.now();
        latest.lastError = null;
        latest.retryAt = null;
        if (latest.inFlight?.mutationId === inFlight.mutationId) {
          latest.inFlight = null;
        }
        if (
          latest.localSeq === inFlight.localSeq ||
          latest.localOffset === record.offset
        ) {
          latest.dirty = false;
        }
        saveState(latest, entryNamespace);
        state = latest;
        if (!latest.dirty) {
          return { status: "synced", record, bookKey };
        }
        continue;
      }
      if (response.status === 409 || response.status === 422) {
        const current = isRemoteRecord(response.data?.current)
          ? (response.data.current as TxtRemoteRecord)
          : null;
        if (latest.inFlight?.mutationId === inFlight.mutationId) {
          latest.inFlight = null;
        }
        if (current) {
          latest.pendingRemote = {
            record: current,
            localOffset: latest.localOffset,
          };
        }
        latest.lastError =
          response.status === 422 ? "length_mismatch" : "conflict";
        saveState(latest, entryNamespace);
        return {
          status:
            response.status === 422 ? "length_mismatch" : "conflict",
          record: current,
          bookKey,
        };
      }
      if (response.status === 401 || response.status === 403) {
        latest.lastError = "unauthorized";
        saveState(latest, entryNamespace);
        return { status: "auth_error", bookKey };
      }
      if (response.status >= 500 || response.status === 429) {
        latest.lastError = "retry";
        latest.retryAt = Date.now() + 5000;
        saveState(latest, entryNamespace);
        return { status: "retry", bookKey };
      }
      latest.lastError = "protocol";
      if (latest.inFlight?.mutationId === inFlight.mutationId) {
        latest.inFlight = null;
      }
      saveState(latest, entryNamespace);
      return { status: "error", bookKey };
    }
    if (libraryChanged(entryNamespace)) {
      return { status: "skipped", bookKey };
    }
    state = getState(bookKey, entryNamespace) || state!;
    return {
      status: state.dirty ? "retry" : "clean",
      record: null,
      bookKey,
    };
  } catch {
    if (libraryChanged(entryNamespace)) {
      return { status: "skipped", bookKey };
    }
    state = getState(bookKey, entryNamespace) || state!;
    state.lastError = "network";
    state.retryAt = Date.now() + 5000;
    saveState(state, entryNamespace);
    return { status: "retry", bookKey };
  }
}

export async function pullTxtBook(
  bookKey: string,
  configOverride?: TxtSyncConfig
): Promise<TxtSyncResult> {
  if (!isSyncAllowed(bookKey)) {
    return { status: "skipped", bookKey };
  }
  const config = configOverride || getTxtSyncConfig();
  if (!config) {
    return { status: "unconfigured", bookKey };
  }
  const entryNamespace = libraryNamespace;
  let state = getState(bookKey, entryNamespace);
  if (!state) {
    return { status: "clean", bookKey };
  }
  const baseUrl = normalizeBaseUrl(config.baseUrl);
  const endpoint = `${baseUrl}/v1/txt/${state.normalizeVersion}/${state.contentHash}`;
  try {
    const response = await requestJson(endpoint, config, { method: "GET" });
    if (libraryChanged(entryNamespace)) {
      return { status: "skipped", bookKey };
    }
    state = getState(bookKey, entryNamespace) || state!;
    if (state.pendingRemote) {
      return {
        status: "conflict",
        record: state.pendingRemote.record,
        bookKey,
      };
    }
    if (response.status === 404 && response.data?.code === "NO_PROGRESS") {
      if (state.baseRevision === null) {
        state.baseRevision = 0;
        saveState(state, entryNamespace);
        return { status: "clean", bookKey };
      }
      state.lastError = "remote_missing";
      saveState(state, entryNamespace);
      return { status: "error", bookKey };
    }
    if (response.status === 401 || response.status === 403) {
      state.lastError = "unauthorized";
      saveState(state, entryNamespace);
      return { status: "auth_error", bookKey };
    }
    if (response.status === 429 || response.status >= 500) {
      state.lastError = "retry";
      state.retryAt = Date.now() + 5000;
      saveState(state, entryNamespace);
      return { status: "retry", bookKey };
    }
    if (response.status !== 200 || !isRemoteRecord(response.data)) {
      state.lastError = "protocol";
      saveState(state, entryNamespace);
      return { status: "error", bookKey };
    }
    const remote = response.data;
    if (state.baseRevision === null) {
      state.baseRevision = remote.revision;
      state.baseOffset = remote.offset;
      if (state.dirty && state.localOffset !== remote.offset) {
        state.pendingRemote = { record: remote, localOffset: state.localOffset };
        state.lastError = "conflict";
        saveState(state, entryNamespace);
        return { status: "conflict", record: remote, bookKey };
      }
      state.localOffset = remote.offset;
      state.dirty = false;
      state.lastSuccessAt = Date.now();
      state.lastError = null;
      saveState(state, entryNamespace);
      return { status: "remote", record: remote, bookKey };
    }
    if (remote.revision < state.baseRevision) {
      state.lastError = "revision_regressed";
      saveState(state, entryNamespace);
      return { status: "error", record: remote, bookKey };
    }
    if (remote.revision === state.baseRevision) {
      return { status: "clean", record: remote, bookKey };
    }
    if (state.dirty || state.inFlight) {
      if (state.localOffset === remote.offset && !state.inFlight) {
        state.baseRevision = remote.revision;
        state.baseOffset = remote.offset;
        state.dirty = false;
        state.lastSuccessAt = Date.now();
        state.lastError = null;
        saveState(state, entryNamespace);
        return { status: "synced", record: remote, bookKey };
      }
      state.pendingRemote = { record: remote, localOffset: state.localOffset };
      state.lastError = "conflict";
      saveState(state, entryNamespace);
      return { status: "conflict", record: remote, bookKey };
    }
    state.baseRevision = remote.revision;
    state.baseOffset = remote.offset;
    state.localOffset = remote.offset;
    state.dirty = false;
    state.lastSuccessAt = Date.now();
    state.lastError = null;
    saveState(state, entryNamespace);
    return { status: "remote", record: remote, bookKey };
  } catch {
    if (libraryChanged(entryNamespace)) {
      return { status: "skipped", bookKey };
    }
    state = getState(bookKey, entryNamespace) || state!;
    state.lastError = "network";
    state.retryAt = Date.now() + 5000;
    saveState(state, entryNamespace);
    return { status: "retry", bookKey };
  }
}

export async function previewRemoteTxtBook(
  bookKey: string,
  configOverride?: TxtSyncConfig
): Promise<TxtSyncResult> {
  if (!isSyncAllowed(bookKey)) {
    return { status: "skipped", bookKey };
  }
  const config = configOverride || getTxtSyncConfig();
  if (!config) {
    return { status: "unconfigured", bookKey };
  }
  const entryNamespace = libraryNamespace;
  let state = getState(bookKey, entryNamespace);
  if (!state) {
    return { status: "clean", bookKey };
  }
  const baseUrl = normalizeBaseUrl(config.baseUrl);
  const endpoint = `${baseUrl}/v1/txt/${state.normalizeVersion}/${state.contentHash}`;
  try {
    const response = await requestJson(endpoint, config, { method: "GET" });
    if (libraryChanged(entryNamespace)) {
      return { status: "skipped", bookKey };
    }
    state = getState(bookKey, entryNamespace) || state!;
    if (state.pendingRemote) {
      return {
        status: "conflict",
        record: state.pendingRemote.record,
        bookKey,
      };
    }
    if (response.status === 404 && response.data?.code === "NO_PROGRESS") {
      return { status: "clean", bookKey };
    }
    if (response.status === 401 || response.status === 403) {
      return { status: "auth_error", bookKey };
    }
    if (response.status === 429 || response.status >= 500) {
      return { status: "retry", bookKey };
    }
    if (response.status !== 200 || !isRemoteRecord(response.data)) {
      return { status: "error", bookKey };
    }
    const remote = response.data;
    if (
      state.baseRevision !== null &&
      remote.revision <= state.baseRevision
    ) {
      return { status: "clean", record: remote, bookKey };
    }
    if (
      state.dirty ||
      state.inFlight ||
      (state.baseOffset !== null && state.localOffset !== state.baseOffset) ||
      (state.baseRevision === null &&
        state.localOffset !== remote.offset &&
        state.localSeq > 0 &&
        state.baseOffset === null &&
        state.lastSuccessAt === null)
    ) {
      if (state.localOffset === remote.offset) {
        return { status: "remote", record: remote, bookKey };
      }
      state.pendingRemote = { record: remote, localOffset: state.localOffset };
      state.lastError = "conflict";
      saveState(state, entryNamespace);
      return { status: "conflict", record: remote, bookKey };
    }
    return { status: "remote", record: remote, bookKey };
  } catch {
    return { status: "retry", bookKey };
  }
}

export function acceptRemoteTxtBook(
  bookKey: string,
  record: TxtRemoteRecord
): TxtSyncState | null {
  const state = getState(bookKey);
  if (!state) {
    return null;
  }
  state.baseRevision = record.revision;
  state.baseOffset = record.offset;
  state.localOffset = record.offset;
  state.dirty = false;
  state.inFlight = null;
  state.pendingRemote = null;
  state.lastSuccessAt = Date.now();
  state.retryAt = null;
  state.lastError = null;
  saveState(state);
  return state;
}

export function resolveTxtConflict(
  bookKey: string,
  choice: "local" | "remote"
): TxtRemoteRecord | null {
  const state = getState(bookKey);
  const pending = state?.pendingRemote;
  if (!state || !pending) {
    return null;
  }
  const remote = pending.record;
  state.baseRevision = remote.revision;
  state.baseOffset = remote.offset;
  state.pendingRemote = null;
  state.inFlight = null;
  state.retryAt = null;
  state.lastError = null;
  if (choice === "remote") {
    state.localOffset = remote.offset;
    state.dirty = false;
    state.lastSuccessAt = Date.now();
  } else {
    state.dirty = state.localOffset !== remote.offset;
  }
  saveState(state);
  return remote;
}

export async function flushDirtyTxtBooks(
  configOverride?: TxtSyncConfig
): Promise<TxtSyncResult[]> {
  const config = configOverride || getTxtSyncConfig();
  if (!config) {
    return [];
  }
  const map = loadStateMap();
  const results: TxtSyncResult[] = [];
  for (const key of Object.keys(map)) {
    results.push(await syncTxtBook(key, config));
  }
  return results;
}

export async function seedTxtSyncWithCurrentService(): Promise<
  TxtSyncResult[]
> {
  const config = getTxtSyncConfig();
  if (!config) {
    return [];
  }
  const baseUrl = normalizeBaseUrl(config.baseUrl);
  const entryNamespace = libraryNamespace;
  const map = loadStateMap(entryNamespace);
  for (const key of Object.keys(map)) {
    if (libraryChanged(entryNamespace)) {
      break;
    }
    const initial = map[key];
    if (!initial) continue;
    if (!isSyncAllowed(key)) continue;
    try {
      const response = await requestJson(
        `${baseUrl}/v1/txt/${initial.normalizeVersion}/${initial.contentHash}`,
        config,
        { method: "GET" }
      );
      const latest = getState(key, entryNamespace) || initial;
      if (response.status === 404 && response.data?.code === "NO_PROGRESS") {
        latest.baseRevision = 0;
        latest.baseOffset = null;
        latest.inFlight = null;
        latest.pendingRemote = null;
        latest.dirty = true;
        latest.lastError = null;
        latest.retryAt = null;
        saveState(latest, entryNamespace);
      } else if (response.status === 200 && isRemoteRecord(response.data)) {
        const remote = response.data;
        if (
          latest.localOffset === remote.offset ||
          (!latest.dirty && !latest.pendingRemote)
        ) {
          latest.baseRevision = remote.revision;
          latest.baseOffset = remote.offset;
          latest.localOffset = remote.offset;
          latest.dirty = false;
          latest.inFlight = null;
          latest.pendingRemote = null;
          latest.lastError = null;
          latest.retryAt = null;
          latest.lastSuccessAt = Date.now();
          saveState(latest, entryNamespace);
        } else {
          latest.pendingRemote = {
            record: remote,
            localOffset: latest.localOffset,
          };
          saveState(latest, entryNamespace);
        }
      } else if (response.status === 401 || response.status === 403) {
        latest.lastError = "unauthorized";
        saveState(latest, entryNamespace);
      }
    } catch {
      const latest = getState(key, entryNamespace) || initial;
      latest.lastError = "network";
      latest.retryAt = Date.now() + 5000;
      saveState(latest, entryNamespace);
    }
  }
  return await flushDirtyTxtBooks(config);
}

export function startTxtProgressSync(intervalMs = 30000): () => void {
  const timer = setInterval(() => {
    void flushDirtyTxtBooks();
  }, intervalMs);
  return () => clearInterval(timer);
}

const SOURCE_KEY = "yuedu.txtSync.source";
const RESTORE_KEY = "yuedu.txtSync.restore";

function writeRaw(key: string, value: string): void {
  try {
    globalThis.localStorage?.setItem(key, value);
  } catch {
    return;
  }
}

function removeRaw(key: string): void {
  try {
    globalThis.localStorage?.removeItem(key);
  } catch {
    return;
  }
}

export function getTxtSyncProfileSource(): "local" | "manual" {
  return readJson<"local" | "manual">(SOURCE_KEY, "manual");
}

export function setTxtSyncProfileSource(source: "local" | "manual"): void {
  writeJson(SOURCE_KEY, source);
}

/** A manually configured public service outranks the built-in one: starting
 *  the local server must never silently redirect the client. */
export function isLocalTxtSyncServiceAdoptable(): boolean {
  const config = getTxtSyncConfig();
  return !config || getTxtSyncProfileSource() === "local";
}

export function adoptLocalTxtSyncService(
  info: {
    port?: number;
    localUrl?: string;
    token?: string;
  },
  force = false
): TxtSyncConfig | null {
  if (!force && !isLocalTxtSyncServiceAdoptable()) {
    return null;
  }
  const previous = getTxtSyncConfig();
  if (previous && !readJson<unknown>(RESTORE_KEY, null)) {
    writeJson(RESTORE_KEY, { config: previous, source: getTxtSyncProfileSource() });
  }
  const config = configureTxtSync({
    baseUrl: info.localUrl || `http://127.0.0.1:${info.port || 8787}`,
    token: info.token || "yuedu-local",
    deviceId: "windows",
  });
  setTxtSyncProfileSource("local");
  return config;
}

export function releaseLocalTxtSyncService(): void {
  const previous = readJson<{
    config: TxtSyncConfig | null;
    source: "local" | "manual";
  } | null>(RESTORE_KEY, null);
  removeRaw(RESTORE_KEY);
  if (previous && previous.config) {
    configureTxtSync(previous.config);
    writeRaw(SOURCE_KEY, JSON.stringify(previous.source));
  } else {
    removeRaw(CONFIG_KEY);
    setTxtSyncProfileSource("manual");
  }
}

export function listTxtSyncBookKeys(): string[] {
  return Object.keys(loadStateMap());
}

export function dropTxtSyncState(bookKey: string): void {
  const map = loadStateMap();
  if (!map[bookKey]) {
    return;
  }
  delete map[bookKey];
  saveStateMap(map);
}

export interface TxtSyncCheckReport {
  requiresConfig: boolean;
  checked: number;
  same: number;
  uploaded: number;
  applied: number;
  conflicts: number;
  skipped: number;
  failed: number;
}

/** One bidirectional pass: ask the service what it holds, then push what is
 *  still pending locally. Every book is counted, including the skipped ones. */
export async function checkTxtSyncAll(
  uploadPending = true
): Promise<TxtSyncCheckReport> {
  const report: TxtSyncCheckReport = {
    requiresConfig: !getTxtSyncConfig(),
    checked: 0,
    same: 0,
    uploaded: 0,
    applied: 0,
    conflicts: 0,
    skipped: 0,
    failed: 0,
  };
  if (report.requiresConfig) {
    return report;
  }
  const keys = listTxtSyncBookKeys();
  const tallyRemote = (result: TxtSyncResult) => {
    if (result.status === "remote") {
      report.applied += 1;
    } else if (result.status === "conflict") {
      report.conflicts += 1;
    } else if (result.status === "skipped") {
      report.skipped += 1;
    } else if (result.status === "clean" || result.status === "synced") {
      report.same += 1;
    } else {
      report.failed += 1;
    }
  };
  for (const key of keys) {
    report.checked += 1;
    tallyRemote(await pullTxtBook(key));
  }
  for (const result of uploadPending ? await flushDirtyTxtBooks() : []) {
    if (result.status === "synced") {
      report.uploaded += 1;
    } else if (result.status === "conflict") {
      report.conflicts += 1;
    } else if (result.status === "skipped") {
      report.skipped += 1;
    } else if (result.status !== "clean") {
      report.failed += 1;
    }
  }
  return report;
}

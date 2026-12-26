export interface TxtSyncConfig {
  profileId?: string;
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
  profileId?: string;
  incarnation?: string;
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
  | "local"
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
  previewId?: string;
}

export const TXT_SYNC_KEY_PREFIX = "yuedu.txtSync.";
const CONFIG_KEY = `${TXT_SYNC_KEY_PREFIX}config`;
const STATE_KEY = `${TXT_SYNC_KEY_PREFIX}state`;
const REQUEST_TIMEOUT_MS = 10000;
const PREVIEW_TIMEOUT_MS = 5 * 60 * 1000;
const MAX_ROUNDS = 3;

interface TxtSyncRuntime {
  storage: Pick<Storage, "getItem" | "setItem" | "removeItem">;
  fetch: typeof fetch;
}

let runtime: TxtSyncRuntime | null = null;

export function bindTxtSyncRuntime(value: TxtSyncRuntime | null): void {
  runtime = value;
  invalidateTxtTasks();
}

function getStorage() {
  return runtime ? runtime.storage : globalThis.localStorage;
}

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
    const raw = getStorage()?.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function writeJson(key: string, value: unknown): void {
  getStorage().setItem(key, JSON.stringify(value));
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
  const old = getTxtSyncConfig();
  const normalized: TxtSyncConfig = {
    baseUrl: normalizeBaseUrl(config.baseUrl),
    token: config.token.trim(),
    deviceId: config.deviceId.trim() || "windows",
  };
  const unchanged = old && old.baseUrl === normalized.baseUrl && old.token === normalized.token;
  normalized.profileId = unchanged && old.profileId ? old.profileId : createMutationId();
  generation++;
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
  return {...config,profileId:config.profileId || `legacy:${config.baseUrl}`};
}

let libraryNamespace = "";
let generation = 0;
export function invalidateTxtTasks() { generation++; }
let queuePaused = false;

/** The pending queue belongs to one library: switching libraries must not
 *  replay the previous library's offsets into the new one. */
export function setTxtSyncNamespace(namespace: string): void {
  const previous = libraryNamespace;
  libraryNamespace = (namespace || "").replace(/[\\/]+$/u, "");
  if (previous !== libraryNamespace) generation++;
}

export function pauseTxtSyncQueue(paused: boolean): void {
  if (paused !== queuePaused) generation++;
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
  const state = loadStateMap(namespace)[bookKey];
  if (!state || state.bookKey !== bookKey) return null;
  const profileId = getTxtSyncConfig()?.profileId;
  if (profileId && state.profileId === profileId) return state;
  // Keep the actual local reading position, never import another service's baseline.
  return { ...state, profileId, baseRevision:null, baseOffset:null, dirty:true,
    inFlight:null, pendingRemote:null, lastSuccessAt:null, retryAt:null, lastError:null };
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
  generation++;
  try {
    getStorage()?.removeItem(stateKey());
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
    state.incarnation = createMutationId();
    state.profileId = getTxtSyncConfig()?.profileId;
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
  state.pendingRemote = null;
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
    const send = runtime?.fetch ?? globalThis.fetch;
    const response = await send(url, {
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

interface PendingPreview {
  id: string;
  record: TxtRemoteRecord;
  expiresAt: number;
  valid: () => boolean;
}

const localPreviewOwner = {};
const pending = new WeakMap<object, Map<string, PendingPreview>>();
const uploading = new Map<string, Promise<TxtSyncResult>>();
const exchangeLanes = new Map<string, Promise<TxtSyncResult>>();

function scope() {
  const epoch = generation;
  const id = getTxtSyncConfig()?.profileId;
  return () => epoch === generation && !queuePaused && id === getTxtSyncConfig()?.profileId;
}

function isLivePreview(preview: PendingPreview) {
  return Date.now() <= preview.expiresAt && preview.valid();
}

export function canAcceptTxtPreview(
  key: string,
  remote: TxtRemoteRecord,
  owner = localPreviewOwner
) {
  const preview = pending.get(owner)?.get(key);
  return !!preview && preview.record === remote && isLivePreview(preview);
}

export function getTxtSyncPreview(key: string, id: string, owner: object) {
  const preview = pending.get(owner)?.get(key);
  return preview?.id === id && isLivePreview(preview) ? preview.record : null;
}

export function forgetTxtSyncPreviews(owner: object): void {
  pending.delete(owner);
}

async function exchange(
  bookKey: string,
  upload: boolean,
  active: () => boolean,
  config: TxtSyncConfig,
  first: TxtSyncState,
  owner: object | null
): Promise<TxtSyncResult> {
  const result = (status: TxtSyncResultStatus, record?: TxtRemoteRecord): TxtSyncResult =>
    ({status, bookKey, record});
  const live = () => {
    if (!active() || !isSyncAllowed(bookKey)) return null;
    const s = getState(bookKey);
    return s && s.incarnation === first.incarnation && s.contentHash === first.contentHash &&
      s.totalLength === first.totalLength && s.normalizeVersion === first.normalizeVersion ? s : null;
  };
  const endpoint = `${config.baseUrl}/v1/txt/${first.normalizeVersion}/${first.contentHash}`;
  const offer = (s: TxtSyncState, r: TxtRemoteRecord, status: 'remote'|'conflict') => {
    if (!owner) return result(status, r);
    const previewId = createMutationId();
    const previews = pending.get(owner) ?? new Map<string, PendingPreview>();
    previews.set(bookKey, {
      id: previewId,
      record: r,
      expiresAt: Date.now() + PREVIEW_TIMEOUT_MS,
      valid: () => {
        const cur = live();
        return !!cur && cur.localSeq === s.localSeq &&
          cur.baseRevision === s.baseRevision && cur.baseOffset === s.baseOffset &&
          cur.inFlight?.mutationId === s.inFlight?.mutationId;
      },
    });
    pending.set(owner, previews);
    return { ...result(status, r), previewId };
  };
  try {
    for (let i=0; i<MAX_ROUNDS; i++) {
      const before = live();
      if (!before) return result('skipped');
      const response = await requestJson(endpoint,config,{method:'GET'});
      const s = live();
      if (!s || s.localSeq !== before.localSeq || s.baseRevision !== before.baseRevision) return result('skipped');
      const {status, data:r} = response;
      if (status === 401 || status === 403) return result('auth_error');
      if (status === 429 || status >= 500) return result('retry');
      const missing = status === 404 && r?.code === 'NO_PROGRESS';
      if (!missing) {
        if (status !== 200 || !isRemoteRecord(r) || r.revision < 1 || r.offset < 0 || r.offset > r.totalLength) return result('error');
        if (r.totalLength !== s.totalLength) return result('length_mismatch');
        if (s.localOffset === r.offset) {
          if (upload) {
            Object.assign(s,{baseRevision:r.revision,baseOffset:r.offset,dirty:false,inFlight:null,
              pendingRemote:null,lastError:null,lastSuccessAt:Date.now(),retryAt:null});
            saveState(s);
          }
          return result('clean',r);
        }
        const ack = s.inFlight && r.mutationId === s.inFlight.mutationId &&
          r.revision === s.inFlight.baseRevision+1 && r.offset === s.inFlight.offset;
        if (ack && upload) {
          s.baseRevision=r.revision; s.baseOffset=r.offset; s.inFlight=null; saveState(s);
        } else if (r.revision !== s.baseRevision || r.offset !== s.baseOffset) {
          const onlyRemote = s.baseRevision !== null && r.revision > s.baseRevision &&
            !s.dirty && !s.inFlight && s.localOffset === s.baseOffset;
          return offer(s,r,onlyRemote ? 'remote' : 'conflict');
        }
      } else if ((s.baseRevision ?? 0)>0) {
        return result('conflict'); // server reset: never automatically recreate a deleted record
      }
      if (!upload) return result('local');
      if (!s.dirty && !s.inFlight) return result('clean');
      const op = s.inFlight ?? {mutationId:createMutationId(),offset:s.localOffset,
        totalLength:s.totalLength,baseRevision:s.baseRevision ?? 0,localSeq:s.localSeq};
      s.inFlight=op;
      saveState(s);
      if (live()?.inFlight?.mutationId !== op.mutationId) return result('skipped');
      const {localSeq, ...payload} = op;
      const put = await requestJson(endpoint,config,{method:'PUT',body:JSON.stringify(payload)});
      const current = live();
      if (!current || current.inFlight?.mutationId !== op.mutationId) return result('skipped');
      if (put.status === 409 || put.status === 422) {
        current.inFlight=null; saveState(current);
        if (put.status === 422) return result('length_mismatch');
        return result('conflict');
      }
      if (put.status === 401 || put.status === 403) return result('auth_error');
      if (put.status >= 500 || put.status === 429) return result('retry');
      const receipt = put.data;
      if (![200,201].includes(put.status) || !isRemoteRecord(receipt) ||
          receipt.mutationId !== op.mutationId || receipt.revision !== op.baseRevision+1 ||
          receipt.offset !== op.offset || receipt.totalLength !== op.totalLength) return result('error');
      Object.assign(current,{baseRevision:receipt.revision,baseOffset:receipt.offset,
        dirty:current.localSeq !== localSeq,inFlight:null,pendingRemote:null,
        lastSuccessAt:Date.now(),lastError:null,retryAt:null});
      saveState(current);
      if (!current.dirty) return result('synced',receipt);
    }
    return result('retry');
  } catch { return result(active() ? 'retry' : 'skipped'); }
}

function scheduleExchange(
  bookKey: string,
  upload: boolean,
  owner: object | null
): Promise<TxtSyncResult> {
  const active = scope();
  const config = getTxtSyncConfig();
  if (!config) return Promise.resolve({ status: "unconfigured", bookKey });
  const first = getState(bookKey);
  if (!first || !active() || !isSyncAllowed(bookKey)) {
    return Promise.resolve({ status: "skipped", bookKey });
  }
  let address: string;
  try {
    address = normalizeBaseUrl(new URL(config.baseUrl).href);
  } catch {
    return Promise.resolve({ status: "error", bookKey });
  }
  const lane = JSON.stringify([address, first.normalizeVersion, first.contentHash]);
  const uploadId = JSON.stringify([generation, lane, bookKey, first.incarnation]);
  const existing = upload ? uploading.get(uploadId) : undefined;
  if (existing) return existing;
  const run = () => exchange(bookKey, upload, active, config, first, owner);
  const previous = exchangeLanes.get(lane);
  const task = previous ? previous.then(run, run) : run();
  exchangeLanes.set(lane, task);
  if (upload) uploading.set(uploadId, task);
  const finish = () => {
    if (exchangeLanes.get(lane) === task) exchangeLanes.delete(lane);
    if (uploading.get(uploadId) === task) uploading.delete(uploadId);
  };
  void task.then(finish, finish);
  return task;
}

export function syncTxtBook(key: string, owner: object | null = localPreviewOwner) {
  return scheduleExchange(key, true, owner);
}
export function previewRemoteTxtBook(key: string, owner: object | null = localPreviewOwner) {
  if (owner) pending.get(owner)?.delete(key);
  return scheduleExchange(key, false, owner);
}
export const pullTxtBook = previewRemoteTxtBook;

export function acceptRemoteTxtBook(
  key: string,
  r: TxtRemoteRecord,
  owner = localPreviewOwner
): TxtSyncState | null {
  if (!canAcceptTxtPreview(key,r,owner)) return null;
  const s = getState(key)!;
  Object.assign(s,{baseRevision:r.revision,baseOffset:r.offset,localOffset:r.offset,
    localSeq:s.localSeq+1,dirty:false,inFlight:null,pendingRemote:null,lastSuccessAt:Date.now(),
    lastError:null,retryAt:null});
  saveState(s); pending.get(owner)?.delete(key); return s;
}

export function resolveTxtConflict(
  key: string,
  choice: "local" | "remote",
  expected?: TxtRemoteRecord,
  owner = localPreviewOwner
) {
  const record = expected ?? pending.get(owner)?.get(key)?.record;
  if (!record || !canAcceptTxtPreview(key,record,owner)) return null;
  if (choice === "remote") return record; // only the reader can acknowledge after a successful jump
  const s = getState(key)!;
  Object.assign(s,{baseRevision:record.revision,baseOffset:record.offset,dirty:true,
    inFlight:null,pendingRemote:null});
  saveState(s); pending.get(owner)?.delete(key); return record;
}

export async function flushDirtyTxtBooks():Promise<TxtSyncResult[]> {
  const active = scope();
  const results:TxtSyncResult[]=[];
  if (!getTxtSyncConfig()) return results;
  for (const key of listTxtSyncBookKeys()) {
    if (!active()) break;
    const s = getState(key);
    if (s?.dirty || s?.inFlight) results.push(await syncTxtBook(key, null));
  }
  return results;
}
export const seedTxtSyncWithCurrentService = flushDirtyTxtBooks;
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
    getStorage()?.setItem(key, value);
  } catch {
    return;
  }
}

function removeRaw(key: string): void {
  try {
    getStorage()?.removeItem(key);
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
  if (previous && getTxtSyncProfileSource() === 'manual') {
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
  if (getTxtSyncProfileSource() !== 'local') return;
  generation++;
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
  generation++;
  pending.get(localPreviewOwner)?.delete(bookKey);
  const map = loadStateMap();
  if (!map[bookKey]) {
    return;
  }
  delete map[bookKey];
  saveStateMap(map);
}

export async function checkTxtSyncAll(uploadPending = true, candidates?:string[]) {
  const active = scope();
  const report = { requiresConfig:!getTxtSyncConfig(), checked:0, same:0, uploaded:0,
    applied:0, remote:0, local:0, conflicts:0, skipped:0, failed:0, unindexed:0 };
  if (report.requiresConfig) return report;
  for (const key of new Set(candidates ?? listTxtSyncBookKeys())) {
    if (!active()) break;
    if (!getState(key)) { report.unindexed++; continue; }
    const {status} = await scheduleExchange(key, uploadPending, null);
    report.checked++;
    switch(status) {
      case 'remote': report.remote++; break;
      case 'local': report.local++; break;
      case 'synced': report.uploaded++; break;
      case 'clean': report.same++; break;
      case 'conflict': report.conflicts++; break;
      case 'skipped': report.skipped++; break;
      default: report.failed++;
    }
  }
  return report;
}

export function formatTxtCheck(r: Awaited<ReturnType<typeof checkTxtSyncAll>>) {
  if (!r.checked) return r.unindexed ? `${r.unindexed} 本 TXT 尚无进度索引，请先打开书籍` : '当前书库没有可检查的 TXT';
  return `检查 ${r.checked} · 未建索引 ${r.unindexed} · 相同 ${r.same} · 已上传 ${r.uploaded} · 待上传 ${r.local} · 待在书中应用 ${r.remote} · 冲突 ${r.conflicts} · 跳过 ${r.skipped} · 失败 ${r.failed}`;
}

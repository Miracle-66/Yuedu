import * as core from "./txtProgressSync";
import type {
  TxtRemoteRecord,
  TxtSyncBookInput,
  TxtSyncConfig,
  TxtSyncResult,
  TxtSyncState,
} from "./txtProgressSync";

export interface TxtProgressPolicy {
  namespace: string;
  enabled: boolean;
  deletedKeys: string[];
}

type LocalServiceInfo = Parameters<typeof core.adoptLocalTxtSyncService>[0];
type CheckReport = Awaited<ReturnType<typeof core.checkTxtSyncAll>>;

export type TxtProgressSyncCommand =
  | { action: "role" | "config" | "source" | "release" | "adoptable" | "invalidate" | "clear" }
  | { action: "initialize"; policy: TxtProgressPolicy; legacy: Record<string, string> }
  | { action: "policy"; policy: TxtProgressPolicy }
  | { action: "configure"; config: TxtSyncConfig }
  | { action: "setSource"; source: "local" | "manual" }
  | { action: "adopt"; force: boolean }
  | { action: "pause"; paused: boolean }
  | { action: "state" | "drop" | "canRecord" | "beginCapture"; bookKey: string }
  | { action: "validate" | "keepLocal"; bookKey: string; previewId: string }
  | { action: "accept"; bookKey: string; previewId: string; observedOffset: number };

export type TxtProgressAsyncCommand =
  | { action: "sync" | "preview"; bookKey: string }
  | { action: "mark"; input: TxtSyncBookInput; capture: number }
  | { action: "check"; upload: boolean; keys?: string[] }
  | { action: "flush" };

const bridge = () => typeof window === "undefined" ? undefined : window.electronAPI?.txtProgress;

function send<T>(command: TxtProgressSyncCommand): T {
  const result = bridge()!.sync<T>(command);
  if (!result.ok) throw new Error(result.message);
  return result.value;
}

export function initializeDesktopTxtSync(policy: TxtProgressPolicy): boolean {
  if (!bridge() || send<string>({ action: "role" }) !== "manager") return false;
  const legacy: Record<string, string> = {};
  for (const key of Object.keys(localStorage)) {
    if (!key.startsWith(core.TXT_SYNC_KEY_PREFIX)) continue;
    const value = localStorage.getItem(key);
    if (value !== null) legacy[key] = value;
  }
  return send<boolean>({ action: "initialize", policy, legacy });
}

export function updateDesktopTxtSyncPolicy(policy: TxtProgressPolicy): boolean {
  if (!bridge()) return false;
  send({ action: "policy", policy });
  return true;
}

export const getTxtSyncConfig = () => bridge()
  ? send<TxtSyncConfig | null>({ action: "config" }) : core.getTxtSyncConfig();
export const configureTxtSync = (config: TxtSyncConfig) => bridge()
  ? send<TxtSyncConfig>({ action: "configure", config }) : core.configureTxtSync(config);
export const getTxtSyncProfileSource = () => bridge()
  ? send<"manual" | "local">({ action: "source" }) : core.getTxtSyncProfileSource();
export const setTxtSyncProfileSource = (source: "manual" | "local") => bridge()
  ? send<void>({ action: "setSource", source }) : core.setTxtSyncProfileSource(source);
export const adoptLocalTxtSyncService = (info: LocalServiceInfo, force = false) => bridge()
  ? send<TxtSyncConfig | null>({ action: "adopt", force }) : core.adoptLocalTxtSyncService(info, force);
export const releaseLocalTxtSyncService = () => bridge()
  ? send<void>({ action: "release" }) : core.releaseLocalTxtSyncService();
export const isLocalTxtSyncServiceAdoptable = () => bridge()
  ? send<boolean>({ action: "adoptable" }) : core.isLocalTxtSyncServiceAdoptable();
export const invalidateTxtTasks = () => bridge()
  ? send<void>({ action: "invalidate" }) : core.invalidateTxtTasks();
export const pauseTxtSyncQueue = (paused: boolean) => bridge()
  ? send<void>({ action: "pause", paused }) : core.pauseTxtSyncQueue(paused);
export const dropTxtSyncState = (bookKey: string) => bridge()
  ? send<void>({ action: "drop", bookKey }) : core.dropTxtSyncState(bookKey);
export const clearTxtSyncState = () => bridge()
  ? send<void>({ action: "clear" }) : core.clearTxtSyncState();
export const getTxtSyncState = (bookKey: string) => bridge()
  ? send<TxtSyncState | null>({ action: "state", bookKey }) : core.getTxtSyncState(bookKey);
export const syncTxtBook = (bookKey: string) => bridge()?.invoke<TxtSyncResult>({ action: "sync", bookKey })
  ?? core.syncTxtBook(bookKey);
export const checkTxtSyncAll = (upload: boolean, keys?: string[]) => bridge()?.invoke<CheckReport>({ action: "check", upload, keys })
  ?? core.checkTxtSyncAll(upload, keys);
export const flushDirtyTxtBooks = () => bridge()?.invoke<TxtSyncResult[]>({ action: "flush" })
  ?? core.flushDirtyTxtBooks();
export const seedTxtSyncWithCurrentService = flushDirtyTxtBooks;

const previewIds = new WeakMap<TxtRemoteRecord, string>();
const latestPreview = new Map<string, TxtRemoteRecord>();

export async function previewRemoteTxtBook(bookKey: string): Promise<TxtSyncResult> {
  const api = bridge();
  if (!api) return core.previewRemoteTxtBook(bookKey);
  latestPreview.delete(bookKey);
  const result = await api.invoke<TxtSyncResult>({ action: "preview", bookKey });
  if (result.record && result.previewId) {
    previewIds.set(result.record, result.previewId);
    latestPreview.set(bookKey, result.record);
  }
  return result;
}

export const pullTxtBook = previewRemoteTxtBook;

export function canAcceptTxtPreview(bookKey: string, record: TxtRemoteRecord): boolean {
  if (!bridge()) return core.canAcceptTxtPreview(bookKey, record);
  const previewId = previewIds.get(record);
  return !!previewId && send<boolean>({ action: "validate", bookKey, previewId });
}

export function acceptRemoteTxtBook(bookKey: string, record: TxtRemoteRecord, observedOffset: number): TxtSyncState | null {
  if (observedOffset !== record.offset) return null;
  if (!bridge()) return core.acceptRemoteTxtBook(bookKey, record);
  const previewId = previewIds.get(record);
  if (!previewId) return null;
  const state = send<TxtSyncState | null>({ action: "accept", bookKey, previewId, observedOffset });
  if (state) latestPreview.delete(bookKey);
  return state;
}

export function resolveTxtConflict(bookKey: string, choice: "local" | "remote", expected?: TxtRemoteRecord) {
  if (!bridge()) return core.resolveTxtConflict(bookKey, choice, expected);
  const record = expected ?? latestPreview.get(bookKey);
  if (!record) return null;
  if (choice === "remote") return canAcceptTxtPreview(bookKey, record) ? record : null;
  const previewId = previewIds.get(record);
  if (!previewId) return null;
  const resolved = send<TxtRemoteRecord | null>({ action: "keepLocal", bookKey, previewId });
  if (resolved) latestPreview.delete(bookKey);
  return resolved;
}

export function canRecordTxtLocation(bookKey: string): boolean {
  return !bridge() || send<boolean>({ action: "canRecord", bookKey });
}

export function beginTxtCapture(bookKey: string): number | null {
  return bridge() ? send<number | null>({ action: "beginCapture", bookKey }) : 0;
}

export async function markLocalTxtProgress(input: TxtSyncBookInput, capture: number): Promise<TxtSyncState | null> {
  const api = bridge();
  return api ? api.invoke<TxtSyncState | null>({ action: "mark", input, capture }) : core.markLocalTxtProgress(input);
}

let pendingCapture = Promise.resolve();

export function trackPendingTxtCapture(capture: Promise<void>): void {
  pendingCapture = capture;
  void capture.catch(() => console.warn("Failed to save TXT reading position"));
}

export async function flushPendingTxtCaptures(): Promise<void> {
  while (true) {
    const capture = pendingCapture;
    try {
      await capture;
    } catch (error) {
      if (capture === pendingCapture) throw error;
    }
    if (capture === pendingCapture) return;
  }
}

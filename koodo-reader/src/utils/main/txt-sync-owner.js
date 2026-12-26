const path = require("node:path");

const STORE_KEY = "txtProgressClient";
const IMPORTED_KEY = "txtProgressClientImported";
const MAX_LEGACY_BYTES = 16 * 1024 * 1024;
const isObject = (value) => value !== null && typeof value === "object" && !Array.isArray(value);
const isKey = (value) => typeof value === "string" && value.length > 0 && value.length <= 256 &&
  !/[\\/\u0000-\u001f]/u.test(value) && !["__proto__", "prototype", "constructor"].includes(value);
const isNamespace = (value) => typeof value === "string" && value.length <= 4096 &&
  !value.includes("\0") && path.isAbsolute(value);
const isKeyList = (keys) => Array.isArray(keys) && keys.length <= 100000 && keys.every(isKey);
const samePath = (a, b) => {
  const left = path.resolve(a);
  const right = path.resolve(b);
  return process.platform === "win32" ? left.toLowerCase() === right.toLowerCase() : left === right;
};

function createTxtSyncOwner({ core, store, fetch, isManager, isAppPage, localServiceInfo }) {
  const prefix = core.TXT_SYNC_KEY_PREFIX;
  const configKey = `${prefix}config`;
  const stateKey = `${prefix}state`;
  const readers = new WeakMap();
  const bookEpochs = new Map();
  const committedCaptures = new Map();
  let values = null;
  let namespace = null;
  let libraryEpoch = 0;
  let captureSequence = 0;
  let captureEpoch = 0;
  let enabled = false;
  let deleted = new Set();
  let paused = false;
  let stopTimer = null;

  const deny = () => { throw new Error("TXT progress operation is not allowed"); };
  const persist = (next) => {
    store.set(STORE_KEY, next);
    values = next;
  };
  core.bindTxtSyncRuntime({
    fetch,
    storage: {
      getItem: (key) => values?.[key] ?? null,
      setItem: (key, value) => persist({ ...values, [key]: value }),
      removeItem: (key) => {
        const next = { ...values };
        delete next[key];
        persist(next);
      },
    },
  });
  core.setTxtSyncGate((key) => enabled && namespace !== null && !deleted.has(key) &&
    (core.getTxtSyncProfileSource() !== "local" || localServiceInfo() !== null));

  function readValues(input, limit = Infinity) {
    if (!isObject(input)) throw new Error("Invalid TXT progress storage");
    let total = 0;
    for (const [key, value] of Object.entries(input)) {
      if (!key.startsWith(prefix) || key.length > 4200 || typeof value !== "string") {
        throw new Error("Invalid TXT progress storage entry");
      }
      total += Buffer.byteLength(key) + Buffer.byteLength(value);
      if (total > limit) throw new Error("TXT progress storage exceeds its limit");
      if (key === configKey || key === stateKey || key.startsWith(`${stateKey}.`)) {
        if (!isObject(JSON.parse(value))) throw new Error("Invalid TXT progress storage JSON");
      }
    }
    return { ...input };
  }

  function validatePolicy(policy) {
    if (!isObject(policy) || !isNamespace(policy.namespace) || typeof policy.enabled !== "boolean" ||
        !isKeyList(policy.deletedKeys)) deny();
  }

  function updatePolicy(policy) {
    validatePolicy(policy);
    if (namespace !== policy.namespace) {
      const changedLibrary = namespace === null || !samePath(namespace, policy.namespace);
      if (changedLibrary) {
        libraryEpoch++;
        bookEpochs.clear();
        committedCaptures.clear();
        namespace = policy.namespace;
        core.setTxtSyncNamespace(namespace);
      }
    }
    const nextDeleted = new Set(policy.deletedKeys);
    if (enabled !== policy.enabled || deleted.size !== nextDeleted.size ||
        [...deleted].some((key) => !nextDeleted.has(key))) core.invalidateTxtTasks();
    enabled = policy.enabled;
    deleted = nextDeleted;
  }

  function initialize(policy, legacy) {
    validatePolicy(policy);
    if (values === null) {
      const stored = store.get(STORE_KEY);
      if (store.get(IMPORTED_KEY) === true) {
        values = readValues(stored);
      } else {
        const input = readValues(legacy, MAX_LEGACY_BYTES);
        const keys = Object.keys(input);
        if (!keys.length && stored !== undefined && Object.keys(readValues(stored)).length) {
          throw new Error("Unverified TXT progress import has no legacy source");
        }
        store.set(STORE_KEY, input);
        const readback = readValues(store.get(STORE_KEY));
        if (keys.length !== Object.keys(readback).length || keys.some((key) => readback[key] !== input[key])) {
          throw new Error("TXT progress storage did not survive migration");
        }
        store.set(IMPORTED_KEY, true);
        if (store.get(IMPORTED_KEY) !== true) throw new Error("TXT progress migration did not commit");
        values = readback;
      }
    }
    updatePolicy(policy);
    if (stopTimer) return false;
    stopTimer = core.startTxtProgressSync();
    return true;
  }

  function readBookKey(url) {
    if (!isAppPage(url)) return null;
    const match = /^#\/txt\/([^/?#]+)(?:[?#]|$)/iu.exec(new URL(url).hash);
    try {
      const key = match && decodeURIComponent(match[1]);
      return isKey(key) ? key : null;
    } catch {
      return null;
    }
  }

  function revokeReaderPreviews(reader) {
    core.forgetTxtSyncPreviews(reader.owner);
    reader.owner = {};
  }

  function bindReader(contents, binding) {
    const reader = { ...binding, owner: {}, lastCapture: 0 };
    readers.set(contents, reader);
    contents.on("did-start-navigation", ({ isMainFrame }) => {
      if (!isMainFrame) return;
      revokeReaderPreviews(reader);
      reader.lastCapture = 0;
    });
    contents.once("destroyed", () => {
      core.forgetTxtSyncPreviews(reader.owner);
      readers.delete(contents);
    });
  }

  function registerReader(contents, config, sender) {
    if (!isManager(sender) || !namespace || !isNamespace(config?.storagePath) ||
        !samePath(namespace, config.storagePath)) return;
    const key = readBookKey(config.url);
    if (key) bindReader(contents, { key, libraryEpoch, bookEpoch: bookEpochs.get(key) ?? 0 });
  }

  function copyReader(previous, next) {
    const reader = readers.get(previous);
    if (reader) bindReader(next, reader);
  }

  function trustedFrame(event) {
    const frame = event.senderFrame;
    if (!frame || frame !== event.sender.mainFrame || !isAppPage(frame.url)) return deny();
    return frame;
  }

  function caller(event) {
    const frame = trustedFrame(event);
    if (isManager(event.sender)) return { manager: true, reader: null };
    const reader = readers.get(event.sender);
    if (!reader || readBookKey(frame.url) !== reader.key) return deny();
    return { manager: false, reader };
  }

  function readerIsCurrent(reader, key) {
    return reader !== null && reader.key === key && reader.libraryEpoch === libraryEpoch &&
      reader.bookEpoch === (bookEpochs.get(key) ?? 0) && !paused && !deleted.has(key);
  }

  function validateConfig(config) {
    if (!isObject(config) || typeof config.baseUrl !== "string" || config.baseUrl.length > 2048 ||
        typeof config.token !== "string" || !config.token.trim() || config.token.length > 4096 ||
        /[\r\n]/u.test(config.token) || typeof config.deviceId !== "string" || config.deviceId.length > 256) return deny();
    const endpoint = new URL(config.baseUrl.trim());
    if (!["http:", "https:"].includes(endpoint.protocol) || endpoint.username || endpoint.password || endpoint.hash || endpoint.search) return deny();
    return core.configureTxtSync(config);
  }

  function syncCommand(event, command) {
    if (!isObject(command)) return deny();
    const { action, bookKey } = command;
    if (action === "role") {
      trustedFrame(event);
      if (isManager(event.sender)) return "manager";
      return readers.has(event.sender) ? "reader" : "other";
    }
    const { manager, reader } = caller(event);
    if (action === "initialize" && manager) return initialize(command.policy, command.legacy);
    if (values === null || namespace === null) return deny();
    if (action === "config") {
      const config = core.getTxtSyncConfig();
      return !manager && config ? { ...config, token: "" } : config;
    }
    if (action === "state" && isKey(bookKey)) {
      return manager || readerIsCurrent(reader, bookKey) ? core.getTxtSyncState(bookKey) : null;
    }
    if (action === "canRecord" && isKey(bookKey)) return readerIsCurrent(reader, bookKey);
    if (action === "beginCapture" && isKey(bookKey)) {
      if (!readerIsCurrent(reader, bookKey)) return null;
      reader.captureEpoch = captureEpoch;
      reader.lastCapture = ++captureSequence;
      return reader.lastCapture;
    }
    if (["validate", "accept", "keepLocal"].includes(action) && isKey(bookKey) && isKey(command.previewId)) {
      const record = readerIsCurrent(reader, bookKey)
        ? core.getTxtSyncPreview(bookKey, command.previewId, reader.owner) : null;
      if (action === "validate") return !!record;
      if (!record) return null;
      if (action === "keepLocal") return core.resolveTxtConflict(bookKey, "local", record, reader.owner);
      if (command.observedOffset !== record.offset) return null;
      const state = core.acceptRemoteTxtBook(bookKey, record, reader.owner);
      if (state) committedCaptures.set(bookKey, ++captureSequence);
      return state;
    }
    if (!manager) return deny();
    switch (action) {
      case "policy": return updatePolicy(command.policy);
      case "pause":
        if (typeof command.paused !== "boolean") return deny();
        if (command.paused && !paused) captureEpoch++;
        paused = command.paused;
        return core.pauseTxtSyncQueue(paused);
      case "configure": return validateConfig(command.config);
      case "source": return core.getTxtSyncProfileSource();
      case "setSource":
        if (command.source !== "local" && command.source !== "manual") return deny();
        return core.setTxtSyncProfileSource(command.source);
      case "adoptable": return core.isLocalTxtSyncServiceAdoptable();
      case "adopt": {
        const info = localServiceInfo();
        return info ? core.adoptLocalTxtSyncService(info, command.force === true) : null;
      }
      case "release": return core.releaseLocalTxtSyncService();
      case "invalidate": return core.invalidateTxtTasks();
      case "clear":
        libraryEpoch++;
        committedCaptures.clear();
        return core.clearTxtSyncState();
      case "drop":
        if (!isKey(bookKey)) return deny();
        bookEpochs.set(bookKey, (bookEpochs.get(bookKey) ?? 0) + 1);
        committedCaptures.delete(bookKey);
        return core.dropTxtSyncState(bookKey);
      default: return deny();
    }
  }

  async function asyncCommand(event, command) {
    const { manager, reader } = caller(event);
    if (!isObject(command) || values === null || namespace === null) return deny();
    const { action, bookKey } = command;
    if ((action === "sync" || action === "preview") && isKey(bookKey)) {
      if (!readerIsCurrent(reader, bookKey)) return { status: "skipped", bookKey };
      return action === "sync"
        ? core.syncTxtBook(bookKey, null) : core.previewRemoteTxtBook(bookKey, reader.owner);
    }
    if (action === "mark") {
      const { input, capture } = command;
      if (!isObject(input) || !isKey(input.bookKey) ||
          typeof input.contentHash !== "string" || !/^[0-9a-f]{64}$/u.test(input.contentHash) ||
          input.normalizeVersion !== 1 || !Number.isSafeInteger(input.totalLength) ||
          input.totalLength <= 0 || !Number.isSafeInteger(input.offset) ||
          input.offset < 0 || input.offset > input.totalLength || !Number.isSafeInteger(capture) || capture <= 0) return deny();
      if (!readerIsCurrent(reader, input.bookKey) || reader.captureEpoch !== captureEpoch ||
          capture !== reader.lastCapture || capture <= (committedCaptures.get(input.bookKey) ?? 0)) return null;
      const state = core.markLocalTxtProgress(input);
      committedCaptures.set(input.bookKey, capture);
      return state;
    }
    if (action === "flush") {
      if (manager) return core.flushDirtyTxtBooks();
      return readerIsCurrent(reader, reader.key) ? [await core.syncTxtBook(reader.key, null)] : [];
    }
    if (action === "check" && manager && typeof command.upload === "boolean" &&
        (command.keys === undefined || isKeyList(command.keys))) {
      return core.checkTxtSyncAll(command.upload, command.keys);
    }
    return deny();
  }

  function stop() {
    stopTimer?.();
    stopTimer = null;
    enabled = false;
    core.invalidateTxtTasks();
  }

  function reset() {
    stop();
    libraryEpoch++;
    namespace = null;
    paused = false;
    core.pauseTxtSyncQueue(false);
    core.setTxtSyncNamespace("");
    deleted.clear();
    bookEpochs.clear();
    committedCaptures.clear();
    values = null;
  }

  return { registerReader, copyReader, syncCommand, asyncCommand, reset, stop };
}

module.exports = { createTxtSyncOwner };

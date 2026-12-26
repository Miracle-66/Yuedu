const fs = require("fs");
const http = require("http");
const path = require("path");

const MAX_BODY = 4096;
const MAX_SAFE_INT = 2 ** 53 - 1;
const FIXED_TOKEN = "yuedu-local";
const PATH_RE = /^\/v1\/txt\/([0-9]+)\/([0-9a-f]{64})$/;

function utcNow() {
  return new Date().toISOString().replace(/\.\d{3}Z$/, "Z");
}

function isSafeInt(value) {
  return (
    typeof value === "number" &&
    Number.isInteger(value) &&
    value >= 0 &&
    value <= MAX_SAFE_INT
  );
}

function sendJson(res, status, payload) {
  const body = Buffer.from(JSON.stringify(payload), "utf8");
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Content-Length": body.length,
  });
  res.end(body);
}

function createTxtSyncServer(options = {}) {
  const host = options.host || "0.0.0.0";
  const preferredPort = Number.isInteger(options.port) ? options.port : 8787;
  const token = typeof options.token === "string" && options.token
    ? options.token
    : FIXED_TOKEN;
  const filePath = options.filePath || "";
  const deviceId = options.deviceId || "local";
  let server = null;
  let store = {};

  function load() {
    if (!filePath) throw new Error('Progress storage path required');
    try {
      const raw = fs.readFileSync(filePath, "utf8");
      const parsed = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error('Invalid progress store');
      store = parsed;
    } catch (error) {
      if (error.code !== 'ENOENT') throw error;
      store = {};
    }
  }

  // Do not expose the revision (even to retries) until rename has succeeded.
  function commit(key, record, res, status) {
    const next = { ...store, [key]: record };
    const tmp = `${filePath}.${process.pid}.${require('crypto').randomUUID()}.tmp`;
    try {
      fs.mkdirSync(path.dirname(filePath), { recursive: true });
      const fd = fs.openSync(tmp, 'wx', 0o600);
      try {
        fs.writeFileSync(fd, JSON.stringify(next), 'utf8');
        fs.fsyncSync(fd);
      } finally { fs.closeSync(fd); }
      fs.renameSync(tmp, filePath);
    } catch (error) {
      try { fs.unlinkSync(tmp); } catch {}
      sendJson(res, 503, { code: 'STORAGE_UNAVAILABLE' });
      return;
    }
    store = next;
    sendJson(res, status, record);
  }

  function auth(req) {
    const value = req.headers.authorization || "";
    if (!value.startsWith("Bearer ")) return null;
    return value.slice(7).trim() === token ? deviceId : null;
  }

  async function handle(req, res) {
    const url = new URL(req.url || "/", "http://localhost");
    if (req.method === "GET" && url.pathname === "/v1/health") {
      sendJson(res, 200, { service: "yuedu-sync", version: 1 });
      return;
    }
    const match = PATH_RE.exec(url.pathname);
    if (!match) {
      sendJson(res, 404, { code: "NOT_FOUND" });
      return;
    }
    if (req.method !== "GET" && req.method !== "PUT") {
      sendJson(res, 405, { code: "METHOD_NOT_ALLOWED" });
      return;
    }
    const version = Number(match[1]);
    if (version !== 1) {
      sendJson(res, 400, { code: "INVALID_REQUEST" });
      return;
    }
    const device = auth(req);
    if (!device) {
      sendJson(res, 401, { code: "UNAUTHORIZED" });
      return;
    }
    const bookId = match[2];
    const key = `${version}:${bookId}`;
    if (req.method === "GET") {
      const record = store[key];
      if (!record) {
        sendJson(res, 404, { code: "NO_PROGRESS" });
        return;
      }
      sendJson(res, 200, record);
      return;
    }
    const chunks = [];
    let size = 0;
    for await (const chunk of req) {
      size += chunk.length;
      if (size > MAX_BODY) {
        sendJson(res, 413, { code: "REQUEST_TOO_LARGE" });
        return;
      }
      chunks.push(chunk);
    }
    let body;
    try {
      body = JSON.parse(Buffer.concat(chunks).toString("utf8"));
    } catch (_) {
      sendJson(res, 400, { code: "INVALID_REQUEST" });
      return;
    }
    if (!body || typeof body !== "object" || Array.isArray(body)) {
      sendJson(res, 400, { code: "INVALID_REQUEST" });
      return;
    }
    const { baseRevision, offset, totalLength, mutationId } = body;
    if (
      !isSafeInt(baseRevision) ||
      !isSafeInt(offset) ||
      !isSafeInt(totalLength) ||
      totalLength === 0 ||
      offset > totalLength ||
      typeof mutationId !== "string" ||
      !mutationId ||
      mutationId.length > 128
    ) {
      sendJson(res, 400, { code: "INVALID_REQUEST" });
      return;
    }
    const existing = store[key];
    if (!existing) {
      if (baseRevision !== 0) {
        sendJson(res, 409, { code: "CONFLICT", current: null });
        return;
      }
      const record = {
        offset,
        totalLength,
        revision: 1,
        deviceId: device,
        mutationId,
        updatedAt: utcNow(),
      };
      commit(key, record, res, 201);
      return;
    }
    const sameMutation =
      existing.deviceId === device && existing.mutationId === mutationId;
    if (
      sameMutation &&
      existing.offset === offset &&
      existing.totalLength === totalLength &&
      existing.revision === baseRevision + 1
    ) {
      sendJson(res, 200, existing);
      return;
    }
    if (sameMutation) {
      sendJson(res, 409, { code: "CONFLICT", current: existing });
      return;
    }
    if (existing.totalLength !== totalLength) {
      sendJson(res, 422, { code: "LENGTH_MISMATCH", current: existing });
      return;
    }
    if (existing.revision !== baseRevision) {
      sendJson(res, 409, { code: "CONFLICT", current: existing });
      return;
    }
    const next = {
      offset,
      totalLength,
      revision: existing.revision + 1,
      deviceId: device,
      mutationId,
      updatedAt: utcNow(),
    };
    commit(key, next, res, 200);
  }

  async function start() {
    load();
    return new Promise((resolve, reject) => {
      server = http.createServer((req, res) => {
        handle(req, res).catch(() => {
          if (!res.headersSent) {
            sendJson(res, 500, { code: "INTERNAL_ERROR" });
          } else {
            res.end();
          }
        });
      });
      server.once("error", (error) => {
        server = null;
        reject(error);
      });
      server.listen(preferredPort, host, () => {
        const address = server.address();
        resolve({
          running: true,
          port: typeof address === "object" && address ? address.port : preferredPort,
          token,
        });
      });
    });
  }

  async function stop() {
    if (!server) return true;
    const current = server;
    server = null;
    await new Promise((resolve) => current.close(() => resolve()));
    return true;
  }

  return { start, stop, info: () => (server ? { running: true, port: preferredPort, token } : null) };
}

module.exports = { createTxtSyncServer };

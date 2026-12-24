const crypto = require("crypto");
const fs = require("fs");
const http = require("http");
const path = require("path");

function normalizeV1(text) {
  return String(text)
    .replace(/^\uFEFF/u, "")
    .replace(/[\r\n\t \u3000]/gu, "");
}

function sha256Hex(data) {
  return crypto.createHash("sha256").update(data).digest("hex");
}

function buildManifest(transferId, file) {
  const bytes = fs.readFileSync(file.path);
  const encoding = file.encoding || "utf-8";
  let raw;
  try {
    raw = new TextDecoder(encoding, { fatal: true }).decode(bytes);
  } catch {
    throw new Error("strict decode failed");
  }
  const canonical = normalizeV1(raw);
  return {
    transferId,
    bookUuid: crypto.randomUUID(),
    name: file.name || path.basename(file.path),
    size: bytes.length,
    fileHash: sha256Hex(bytes),
    contentHash: sha256Hex(Buffer.from(canonical, "utf8")),
    encoding,
    normalizeVersion: 1,
    totalUnits: canonical.length,
  };
}

function parseRange(header, size) {
  if (!header || size <= 0 || !header.startsWith("bytes=")) return null;
  const value = header.slice(6).trim();
  if (value.includes(",") || !value.includes("-")) return null;
  const [startText, endText] = value.split("-", 2);
  let start;
  let end;
  if (startText === "") {
    if (!endText) return null;
    const suffix = Number(endText);
    if (!Number.isInteger(suffix) || suffix <= 0) return null;
    start = Math.max(0, size - suffix);
    end = size - 1;
  } else {
    start = Number(startText);
    end = endText ? Number(endText) : size - 1;
    if (!Number.isInteger(start) || !Number.isInteger(end)) return null;
  }
  if (start < 0 || start >= size || end < start) return null;
  return [start, Math.min(end, size - 1)];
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

function createLanServer(options) {
  const files = Array.isArray(options.files) ? options.files : [];
  if (files.length === 0) throw new Error("at least one shared file is required");
  const books = new Map();
  files.forEach((file, index) => {
    const transferId = file.transferId || `t${index + 1}`;
    books.set(transferId, {
      manifest: buildManifest(transferId, file),
      path: file.path,
    });
  });
  const pairCode = String(options.pairCode || crypto.randomInt(100000, 999999));
  const pairTtl = options.pairTtl ?? 600;
  const tokenTtl = options.tokenTtl ?? 3600;
  let pairUsed = false;
  const pairExpires = Date.now() + pairTtl * 1000;
  const tokens = new Map();
  let server = null;
  let port = options.port ?? 0;

  function validToken(token) {
    const expires = tokens.get(token);
    if (!expires) return false;
    if (Date.now() > expires) {
      tokens.delete(token);
      return false;
    }
    return true;
  }

  const handler = (req, res) => {
    const url = new URL(req.url, "http://127.0.0.1");
    if (req.method === "POST" && url.pathname === "/lan/pair") {
      let raw = "";
      req.setEncoding("utf8");
      req.on("data", (chunk) => {
        if (raw.length < 1024) raw += chunk;
      });
      req.on("end", () => {
        let body = null;
        try {
          body = JSON.parse(raw);
        } catch {
          sendJson(res, 400, { code: "INVALID_REQUEST" });
          return;
        }
        if (
          pairUsed ||
          Date.now() > pairExpires ||
          !body ||
          typeof body.code !== "string" ||
          body.code !== pairCode
        ) {
          sendJson(res, 401, { code: "PAIRING_FAILED" });
          return;
        }
        pairUsed = true;
        const token = crypto.randomBytes(32).toString("base64url");
        const expiresAt = Date.now() + tokenTtl * 1000;
        tokens.set(token, expiresAt);
        sendJson(res, 200, {
          token,
          expiresAt: new Date(expiresAt).toISOString(),
        });
      });
      return;
    }
    const auth = req.headers.authorization || "";
    const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
    if (!token || !validToken(token)) {
      sendJson(res, 401, { code: "UNAUTHORIZED" });
      return;
    }
    if (req.method === "GET" && url.pathname === "/lan/catalog") {
      const since = url.searchParams.get("since");
      const version = 1;
      const list =
        since === String(version)
          ? []
          : Array.from(books.values()).map((book) => book.manifest);
      sendJson(res, 200, { version, books: list, removed: [] });
      return;
    }
    if (req.method === "GET" && url.pathname.startsWith("/lan/books/")) {
      const transferId = decodeURIComponent(
        url.pathname.slice("/lan/books/".length)
      );
      if (transferId.includes("/")) {
        sendJson(res, 404, { code: "NOT_FOUND" });
        return;
      }
      const book = books.get(transferId);
      if (!book) {
        sendJson(res, 404, { code: "NOT_FOUND" });
        return;
      }
      let stat;
      try {
        stat = fs.statSync(book.path);
      } catch {
        sendJson(res, 404, { code: "NOT_FOUND" });
        return;
      }
      if (stat.size !== book.manifest.size) {
        sendJson(res, 409, { code: "FILE_CHANGED" });
        return;
      }
      const etag = `"${book.manifest.fileHash}"`;
      let rangeHeader = req.headers.range;
      const ifRange = req.headers["if-range"];
      if (rangeHeader && ifRange && ifRange.trim() !== etag) {
        rangeHeader = null;
      }
      let start = 0;
      let end = stat.size - 1;
      let status = 200;
      if (rangeHeader) {
        const parsed = parseRange(rangeHeader, stat.size);
        if (!parsed) {
          res.writeHead(416, {
            "Content-Range": `bytes */${stat.size}`,
            "Content-Length": "0",
            ETag: etag,
          });
          res.end();
          return;
        }
        [start, end] = parsed;
        status = 206;
      }
      const headers = {
        "Content-Type": "application/octet-stream",
        "Accept-Ranges": "bytes",
        ETag: etag,
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "Content-Disposition": `attachment; filename*=UTF-8''${encodeURIComponent(
          book.manifest.name
        )}`,
        "Content-Length": end - start + 1,
      };
      if (status === 206) {
        headers["Content-Range"] = `bytes ${start}-${end}/${stat.size}`;
      }
      res.writeHead(status, headers);
      fs.createReadStream(book.path, { start, end }).pipe(res);
      return;
    }
    sendJson(res, 404, { code: "NOT_FOUND" });
  };

  return {
    pairCode,
    async start() {
      if (server) return this.info();
      server = http.createServer(handler);
      await new Promise((resolve, reject) => {
        server.once("error", reject);
        server.listen(port, options.host || "127.0.0.1", resolve);
      });
      port = server.address().port;
      return this.info();
    },
    async stop() {
      if (!server) return;
      const current = server;
      server = null;
      await new Promise((resolve) => current.close(() => resolve()));
    },
    info() {
      return {
        port,
        pairCode,
        books: Array.from(books.values()).map((book) => book.manifest),
      };
    },
  };
}

module.exports = { createLanServer, parseRange, normalizeV1 };

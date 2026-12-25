const assert = require("assert");
const fs = require("fs");
const http = require("http");
const os = require("os");
const path = require("path");
const test = require("node:test");

const { createTxtSyncServer } = require("./txtSyncServer");

const TOKEN = "test-token";
const BOOK = "a".repeat(64);
const PORT = 18787;
const BASE = `http://127.0.0.1:${PORT}`;

function request(method, url, { token, body } = {}) {
  return new Promise((resolve, reject) => {
    const headers = {};
    if (token) headers.Authorization = `Bearer ${token}`;
    let payload = null;
    if (body !== undefined) {
      payload = Buffer.from(JSON.stringify(body), "utf8");
      headers["Content-Type"] = "application/json";
      headers["Content-Length"] = payload.length;
    }
    const req = http.request(`${BASE}${url}`, { method, headers, agent: false }, (res) => {
      const chunks = [];
      res.on("data", (chunk) => chunks.push(chunk));
      res.on("end", () => {
        const text = Buffer.concat(chunks).toString("utf8");
        resolve({
          status: res.statusCode,
          data: text ? JSON.parse(text) : null,
        });
      });
    });
    req.on("error", reject);
    if (payload) req.write(payload);
    req.end();
  });
}

test("txt-v1 embedded sync server", async (t) => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "yuedu-sync-"));
  const filePath = path.join(dir, "state", "txtSync.json");
  let server = createTxtSyncServer({
    host: "127.0.0.1",
    port: PORT,
    token: TOKEN,
    filePath,
    deviceId: "windows",
  });
  await server.start();
  t.after(async () => {
    await server.stop();
    fs.rmSync(dir, { recursive: true, force: true });
  });

  await t.test("health is anonymous and identifies the service", async () => {
    const res = await request("GET", "/v1/health");
    assert.strictEqual(res.status, 200);
    assert.deepStrictEqual(res.data, { service: "yuedu-sync", version: 1 });
  });

  await t.test("rejects missing and wrong tokens", async () => {
    assert.strictEqual(
      (await request("GET", `/v1/txt/1/${BOOK}`)).status,
      401
    );
    assert.strictEqual(
      (await request("GET", `/v1/txt/1/${BOOK}`, { token: "nope" })).status,
      401
    );
  });

  await t.test("unknown book reports NO_PROGRESS, not an empty record", async () => {
    const res = await request("GET", `/v1/txt/1/${BOOK}`, { token: TOKEN });
    assert.strictEqual(res.status, 404);
    assert.strictEqual(res.data.code, "NO_PROGRESS");
  });

  await t.test("creates, replays idempotently and advances the revision", async () => {
    const created = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 0, offset: 100, totalLength: 1000, mutationId: "m1" },
    });
    assert.strictEqual(created.status, 201);
    assert.strictEqual(created.data.revision, 1);

    const replay = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 0, offset: 100, totalLength: 1000, mutationId: "m1" },
    });
    assert.strictEqual(replay.status, 200);
    assert.strictEqual(replay.data.revision, 1);

    const advanced = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 1, offset: 250, totalLength: 1000, mutationId: "m2" },
    });
    assert.strictEqual(advanced.status, 200);
    assert.strictEqual(advanced.data.revision, 2);
    assert.strictEqual(advanced.data.offset, 250);
  });

  await t.test("refuses stale, cross-device and mismatched-length writes", async () => {
    const stale = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 1, offset: 300, totalLength: 1000, mutationId: "m3" },
    });
    assert.strictEqual(stale.status, 409);
    assert.strictEqual(stale.data.current.revision, 2);

    const wrongLength = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 2, offset: 10, totalLength: 999, mutationId: "m4" },
    });
    assert.strictEqual(wrongLength.status, 422);
    assert.strictEqual(wrongLength.data.code, "LENGTH_MISMATCH");

    const sameMutationOtherOffset = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 2, offset: 77, totalLength: 1000, mutationId: "m2" },
    });
    assert.strictEqual(sameMutationOtherOffset.status, 409);
  });

  await t.test("validates version, body and offset bounds", async () => {
    const badVersion = await request("GET", `/v1/txt/2/${BOOK}`, {
      token: TOKEN,
    });
    assert.strictEqual(badVersion.status, 400);
    const offsetBeyondEnd = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 2, offset: 2000, totalLength: 1000, mutationId: "m5" },
    });
    assert.strictEqual(offsetBeyondEnd.status, 400);
    const noMutation = await request("PUT", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: { baseRevision: 2, offset: 10, totalLength: 1000 },
    });
    assert.strictEqual(noMutation.status, 400);
    const wrongMethod = await request("POST", `/v1/txt/1/${BOOK}`, {
      token: TOKEN,
      body: {},
    });
    assert.strictEqual(wrongMethod.status, 405);
  });

  await t.test("survives a restart so progress is not lost with the PC app", async () => {
    await server.stop();
    assert.ok(fs.existsSync(filePath));
    server = createTxtSyncServer({
      host: "127.0.0.1",
      port: PORT,
      token: TOKEN,
      filePath,
      deviceId: "windows",
    });
    await server.start();
    const res = await request("GET", `/v1/txt/1/${BOOK}`, { token: TOKEN });
    assert.strictEqual(res.status, 200);
    assert.strictEqual(res.data.revision, 2);
    assert.strictEqual(res.data.offset, 250);
  });
});

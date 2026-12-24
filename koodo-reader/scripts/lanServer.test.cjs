const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("fs");
const os = require("os");
const path = require("path");
const http = require("http");
const { createLanServer, parseRange } = require("./lanServer");

function request(base, method, urlPath, { token, body, headers = {} } = {}) {
  return new Promise((resolve, reject) => {
    const req = http.request(
      base + urlPath,
      {
        method,
        headers: {
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...(body ? { "Content-Type": "application/json" } : {}),
          ...headers,
        },
      },
      (res) => {
        const chunks = [];
        res.on("data", (c) => chunks.push(c));
        res.on("end", () =>
          resolve({
            status: res.statusCode,
            headers: res.headers,
            body: Buffer.concat(chunks),
          })
        );
      }
    );
    req.on("error", reject);
    if (body) req.write(JSON.stringify(body));
    req.end();
  });
}

test("lan server pairs, catalogs and downloads with range", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "koodo-lan-"));
  const file = path.join(dir, "book.txt");
  const raw = "甲𠀀广告行乙\n第二行";
  fs.writeFileSync(file, raw, "utf8");
  const server = createLanServer({
    files: [{ name: "测试书.txt", path: file, encoding: "utf-8" }],
    pairCode: "123456",
  });
  const info = await server.start();
  const base = `http://127.0.0.1:${info.port}`;
  try {
    assert.equal(info.books.length, 1);
    assert.equal(info.books[0].name, "测试书.txt");
    assert.equal((await request(base, "GET", "/lan/catalog")).status, 401);
    assert.equal(
      (
        await request(base, "POST", "/lan/pair", {
          body: { code: "bad" },
        })
      ).status,
      401
    );
    const paired = await request(base, "POST", "/lan/pair", {
      body: { code: "123456" },
    });
    assert.equal(paired.status, 200);
    const token = JSON.parse(paired.body.toString()).token;
    const again = await request(base, "POST", "/lan/pair", {
      body: { code: "123456" },
    });
    assert.equal(again.status, 401);

    const catalog = await request(base, "GET", "/lan/catalog", { token });
    assert.equal(catalog.status, 200);
    const manifest = JSON.parse(catalog.body.toString()).books[0];
    assert.equal(manifest.transferId, "t1");
    assert.equal(manifest.size, Buffer.byteLength(raw));
    assert.equal(manifest.totalUnits, "甲𠀀广告行乙第二行".length);

    const full = await request(base, "GET", "/lan/books/t1", { token });
    assert.equal(full.status, 200);
    assert.equal(full.body.toString("utf8"), raw);

    const partial = await request(base, "GET", "/lan/books/t1", {
      token,
      headers: { Range: "bytes=2-5" },
    });
    assert.equal(partial.status, 206);
    assert.equal(
      partial.body.toString("utf8"),
      Buffer.from(raw, "utf8").subarray(2, 6).toString("utf8")
    );
    assert.match(partial.headers["content-range"], /^bytes 2-5\//);

    const fullAgain = await request(base, "GET", "/lan/books/t1", {
      token,
      headers: { Range: "bytes=0-1", "If-Range": '"other"' },
    });
    assert.equal(fullAgain.status, 200);
    assert.equal(fullAgain.body.toString("utf8"), raw);

    const badRange = await request(base, "GET", "/lan/books/t1", {
      token,
      headers: { Range: "bytes=999-" },
    });
    assert.equal(badRange.status, 416);
  } finally {
    await server.stop();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("parseRange handles suffix and rejects multi range", () => {
  assert.deepEqual(parseRange("bytes=0-4", 10), [0, 4]);
  assert.deepEqual(parseRange("bytes=5-", 10), [5, 9]);
  assert.deepEqual(parseRange("bytes=-3", 10), [7, 9]);
  assert.equal(parseRange("bytes=0-1,3-4", 10), null);
  assert.equal(parseRange("bytes=10-", 10), null);
});

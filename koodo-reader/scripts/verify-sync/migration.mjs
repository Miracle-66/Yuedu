// V7 §6.1: node tmp-v7-owner-migration.mjs (existing production build, no rebuild).
// Electron also uses this file as an isolation bootstrap for the unmodified main.js.
import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { once } from 'node:events';
import fs from 'node:fs';
import http from 'node:http';
import { createRequire } from 'node:module';
import os from 'node:os';
import path from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath, pathToFileURL } from 'node:url';

const script = fileURLToPath(import.meta.url);
const root = path.resolve(path.dirname(script), '..', '..');
const require = createRequire(import.meta.url);
const appPage = pathToFileURL(path.join(root, 'build', 'index.html')).href;
const host = '127.0.0.1';
const storeKey = 'txtProgressClient';
const markerKey = 'txtProgressClientImported';
const prefix = 'yuedu.txtSync.';
const configKey = `${prefix}config`;
const sourceKey = `${prefix}source`;
const stateKey = `${prefix}state`;
const ready = { timeout: 60_000 };
const quietMs = 31_000; // Cover a full 30 s owner tick as well as startup and explicit flush.
const configPath = profile => path.join(profile, 'config.json');
const readJson = file => JSON.parse(fs.readFileSync(file, 'utf8'));
const sha256 = bytes => createHash('sha256').update(bytes).digest('hex');
const samePath = (a, b) => process.platform === 'win32'
  ? path.resolve(a).toLowerCase() === path.resolve(b).toLowerCase()
  : path.resolve(a) === path.resolve(b);

const runRoot = path.join(os.tmpdir(), 'yuedu-sync-verify');
function fixturePath() {
  return path.resolve(root, '..', 'test-artifacts', 'fixtures', 'tmp-v7-live-OeIOny');
}

function electronEntry() {
  const { app, session } = require('electron');
  const { V7_MIGRATION_RUN: run, V7_MIGRATION_PHASE: phase, V7_MIGRATION_ORIGIN: origin } = process.env;
  assert.ok(run && /^owner-migration-[\w-]+$/u.test(path.basename(run)) &&
    samePath(run, fs.realpathSync(run)) && samePath(path.dirname(run), runRoot));
  assert.ok(['seed', 'upgrade', 'restart', 'mismatch'].includes(phase));
  assert.match(origin, /^http:\/\/127\.0\.0\.1:[1-9]\d*$/u);
  const profile = path.join(run, phase === 'mismatch' ? 'mismatch-profile' : 'profile');
  assert.ok(samePath(app.commandLine.getSwitchValue('user-data-dir'), profile) &&
    samePath(fs.realpathSync(profile), profile));
  app.setPath('appData', run);
  app.setPath('userData', profile);
  app.setPath('sessionData', profile);
  app.setAppLogsPath(path.join(run, `electron-${phase}`));
  app.setAsDefaultProtocolClient = () => false; // Do not change the Windows user's protocol registration.
  process.argv.splice(1, process.argv.length - 1, root); // The bootstrap is not an ebook argument.
  globalThis.require = require; // Playwright's Electron main-process inspector.
  if (phase === 'restart') {
    globalThis.v7QuietWindows = 0;
    app.on('browser-window-created', (_event, win) => {
      globalThis.v7QuietWindows++;
      // The no-replay interval must not accept physical keyboard or mouse input.
      win.setFocusable(false);
      win.setIgnoreMouseEvents(true);
    });
  }
  app.once('ready', () => {
    session.defaultSession.webRequest.onBeforeRequest((request, reply) => {
      const network = /^(?:https?|wss?):/u.test(request.url);
      reply({ cancel: network && new URL(request.url).origin !== origin });
    });
  });

  if (phase === 'mismatch') {
    const Store = require('electron-store');
    const get = Store.prototype.get;
    globalThis.v7MismatchReadbacks = 0;
    Store.prototype.get = function (key, ...args) {
      const raw = get.call(this, key, ...args);
      if (key !== storeKey || !samePath(this.path, configPath(profile)) || typeof raw?.[sourceKey] !== 'string') return raw;
      // Simulate a byte mismatch on the real store readback, not a failed write.
      globalThis.v7MismatchReadbacks++;
      return { ...raw, [sourceKey]: `${raw[sourceKey]} ` };
    };
  }
  require(path.join(root, 'main.js'));
}

async function readBody(stream) {
  const chunks = [];
  for await (const chunk of stream) chunks.push(chunk);
  return Buffer.concat(chunks);
}

function request(url, method, authorization, body) {
  return new Promise((resolve, reject) => {
    const req = http.request(url, {
      method, agent: false, signal: AbortSignal.timeout(5000),
      headers: { authorization, 'content-type': 'application/json' },
    }, async res => {
      try {
        const bytes = await readBody(res);
        resolve({ status: res.statusCode, bytes, record: JSON.parse(bytes.toString('utf8')) });
      } catch (error) {
        reject(error);
      }
    });
    req.once('error', reject);
    req.end(body);
  });
}

async function owner(page, command) {
  const reply = await page.evaluate(command => window.electronAPI.txtProgress.sync(command), command);
  assert.equal(reply?.ok, true, `${command.action}: ${reply?.message ?? 'no owner reply'}`);
  return reply.value;
}

const flush = page => page.evaluate(() => window.electronAPI.txtProgress.invoke({ action: 'flush' }));
const masterSetting = page => page.evaluate(() => JSON.parse(localStorage.getItem('readerConfig') || '{}').txtSyncEnabled);
const localLegacy = page => page.evaluate(prefix => Object.fromEntries(Object.keys(localStorage)
  .filter(key => key.startsWith(prefix)).map(key => [key, localStorage.getItem(key)])), prefix);

async function runProbe(options = {}) {
  const evidenceDir = options.evidenceDir ?? runRoot;
  fs.mkdirSync(evidenceDir, { recursive: true });
  const fixture = fixturePath();
  fs.mkdirSync(runRoot, { recursive: true });
  const run = fs.mkdtempSync(path.join(runRoot, 'owner-migration-'));
  const evidence = path.join(evidenceDir, 'migration-evidence.jsonl');
  const log = (event, data) => fs.appendFileSync(evidence, JSON.stringify({ time: new Date().toISOString(), event, ...data }) + '\n');
  console.log(`V7 migration evidence: ${evidence}`);
  let app, proxy, service;
  let phase = 'setup';
  try {
    for (const file of ['build/index.html', 'build/main/txtProgressSync.js']) {
      assert.ok(fs.existsSync(path.join(root, file)), `Missing production asset: ${file}; build separately`);
    }
    const { _electron } = await import('playwright');
    const { createTxtSyncServer } = require(path.join(root, 'scripts', 'txtSyncServer.js'));
    const profile = path.join(run, 'profile');
    const mismatchProfile = path.join(run, 'mismatch-profile');
    const library = path.join(profile, 'uploads', 'data');
    const inactiveLibrary = path.join(run, 'inactive-library');
    const sourceLibrary = path.join(fixture, 'library');
    const books = fs.readdirSync(path.join(sourceLibrary, 'book')).filter(name => /^\d+\.txt$/u.test(name));
    assert.equal(books.length, 1, 'expected one V7 fixture TXT');
    const [book] = books;
    const bookKey = path.basename(book, '.txt');
    for (const relative of [path.join('book', book), path.join('config', 'books.db')]) {
      const from = path.join(sourceLibrary, relative);
      const to = path.join(library, relative);
      assert.ok(fs.lstatSync(from).isFile() && samePath(fs.realpathSync(from), from), 'expected a plain fixture file');
      fs.mkdirSync(path.dirname(to), { recursive: true });
      fs.copyFileSync(from, to, fs.constants.COPYFILE_EXCL);
    }
    fs.mkdirSync(inactiveLibrary);

    // The fixture's prior real reader run recorded the canonical identity. Use only
    // its hash/length, not its old offset, revision, profile, credentials or server.
    const [identity, ...others] = Object.entries(readJson(path.join(fixture, 'progress.json')));
    assert.ok(identity && others.length === 0 && /^1:[0-9a-f]{64}$/u.test(identity[0]));
    const contentHash = identity[0].slice(2);
    const totalLength = identity[1].totalLength;
    assert.ok(Number.isSafeInteger(totalLength) && totalLength > 200);
    const endpoint = `/v1/txt/1/${contentHash}`;
    const token = `v7-migration-fixture-${randomUUID()}`;
    const auth = `Bearer ${token}`;
    const progressFile = path.join(run, 'remote-progress.json');
    const deviceId = 'v7-migration-desktop';
    service = createTxtSyncServer({ host, port: 0, token, deviceId, filePath: progressFile });
    const { port } = await service.start();
    const upstream = `http://${host}:${port}${endpoint}`;
    const origin = (method, payload) => request(upstream, method, auth, payload && JSON.stringify(payload));
    let baseline;
    for (let revision = 1; revision <= 4; revision++) {
      const seeded = await origin('PUT', { offset: revision * 20, totalLength, baseRevision: revision - 1,
        mutationId: `fixture-baseline-${revision}` });
      assert.equal(seeded.status, revision === 1 ? 201 : 200);
      assert.equal(seeded.record.revision, revision);
      baseline = seeded.record;
    }
    assert.equal(baseline.offset, 80);
    log('server-seeded', { record: baseline });

    let authorized = false;
    const requests = [];
    proxy = http.createServer(async (req, res) => {
      const entry = { phase, method: req.method, path: req.url, authorized };
      requests.push(entry);
      log('app-request', entry);
      try {
        assert.ok(authorized, 'request before upload authorization or after upload completed');
        assert.ok(req.headers.authorization === auth, 'expected the migrated synthetic bearer');
        assert.equal(req.url, endpoint);
        assert.ok(['GET', 'PUT'].includes(req.method));
        const body = await readBody(req);
        if (req.method === 'PUT') entry.payload = JSON.parse(body.toString('utf8'));
        const { status, bytes, record } = await request(upstream, req.method, req.headers.authorization,
          req.method === 'PUT' ? body : undefined);
        Object.assign(entry, { status, record });
        res.writeHead(status, { 'content-type': 'application/json', 'cache-control': 'no-store' }).end(bytes);
        log('app-response', entry);
      } catch (error) {
        log('transport-error', { message: error.message });
        if (!res.headersSent) res.writeHead(502).end('{}');
        else res.destroy();
      }
    });
    proxy.listen(0, host);
    await once(proxy, 'listening');
    const baseUrl = `http://${host}:${proxy.address().port}`;
    const syncConfig = { profileId: 'v7-existing-desktop-profile', baseUrl, token, deviceId };
    const payload = { mutationId: 'v7-pre-upgrade-pending-mutation', offset: 100, totalLength, baseRevision: 4 };
    const dirty = {
      bookKey, profileId: syncConfig.profileId, incarnation: 'v7-original-edition', contentHash, totalLength,
      normalizeVersion: 1, localOffset: payload.offset, localSeq: 7, dirty: true, baseRevision: payload.baseRevision,
      baseOffset: baseline.offset, inFlight: { ...payload, localSeq: 7 }, pendingRemote: null,
      lastSuccessAt: 1_790_000_000_000, retryAt: null, lastError: null,
    };
    const activeKey = `${stateKey}.${library}`;
    const inactiveKey = `${stateKey}.${inactiveLibrary}`;
    const rawJson = value => JSON.stringify(value, null, 2).replaceAll('\n', '\r\n') + '\r\n';
    const legacy = {
      [configKey]: rawJson(syncConfig),
      [sourceKey]: '\t"manual" \r\n',
      [`${prefix}restore`]: rawJson({ config: { ...syncConfig, profileId: 'v7-saved-manual-profile' }, source: 'manual' }),
      [stateKey]: '{\t }\r\n',
      [activeKey]: rawJson({ [bookKey]: dirty }),
      [inactiveKey]: rawJson({ [bookKey]: { ...dirty, localOffset: 177, localSeq: 8,
        inFlight: { ...dirty.inFlight, offset: 177, localSeq: 8, mutationId: 'v7-inactive-queue-mutation' } } }),
      [`${prefix}fixtureOpaque`]: '  原始字节 · V7\r\n',
    };

    async function launch(nextPhase, directory = profile) {
      phase = nextPhase;
      const env = { ...process.env, ELECTRON_IS_DEV: '0', V7_MIGRATION_RUN: run,
        V7_MIGRATION_PHASE: phase, V7_MIGRATION_ORIGIN: baseUrl };
      delete env.ELECTRON_RUN_AS_NODE;
      app = await _electron.launch({ executablePath: require('electron'), cwd: root, env, ...ready, args: [
        `--user-data-dir=${directory}`, '--disable-background-networking', '--no-proxy-server',
        '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1', script,
      ] });
      const page = await app.firstWindow(ready);
      page.setDefaultTimeout(15_000);
      const actual = await app.evaluate(async ({ app, session }) => {
        await session.defaultSession.setProxy({ mode: 'direct' });
        return app.getPath('userData');
      });
      assert.ok(samePath(actual, directory), 'Electron must use only the fixture profile');
      await page.waitForURL(url => url.href.startsWith(`${appPage}#/manager/`), ready);
      await page.locator('.book-item-cover').waitFor({ state: 'visible', ...ready });
      assert.equal(await page.locator('.book-item-cover').count(), 1);
      assert.equal(await owner(page, { action: 'role' }), 'manager');
      log('launched', { phase, pid: app.process().pid, profile: actual, page: page.url() });
      return page;
    }

    async function quit() {
      const child = app.process();
      await app.evaluate(({ session }) => session.defaultSession.flushStorageData());
      const exit = once(child, 'exit', { signal: AbortSignal.timeout(15_000) });
      const [[code, signal]] = await Promise.all([exit, app.evaluate(({ app }) => { app.quit(); }).catch(() => {})]);
      assert.equal(code, 0, `expected graceful Electron quit, signal=${signal}`);
      app = undefined;
      log('quit', { phase, code, pid: child.pid });
    }

    const state = page => owner(page, { action: 'state', bookKey });
    const assertOwnerStore = (profile, raw) => {
      const disk = readJson(configPath(profile));
      assert.equal(disk[markerKey], true, 'the import marker must be boolean true');
      assert.deepEqual(disk[storeKey], raw, 'electron-store raw keys/strings differ');
    };

    let manager = await launch('seed');
    assertOwnerStore(profile, {});
    assert.deepEqual(await localLegacy(manager), {});
    await manager.evaluate(({ legacy, library }) => {
      localStorage.setItem('storageLocation', library);
      localStorage.setItem('deletedBooks', '[]');
      localStorage.setItem('readerConfig', JSON.stringify({
        txtSyncEnabled: 'no', localTxtSync: 'no', isDisableUpdate: 'yes', isEnableKoReaderSync: 'no', lang: 'zhCN',
      }));
      const reply = window.electronAPI.txtProgress.sync({ action: 'policy', policy: {
        namespace: library, enabled: false, deletedKeys: [],
      } });
      if (!reply.ok) throw new Error(reply.message);
      for (const [key, value] of Object.entries(legacy)) localStorage.setItem(key, value);
    }, { legacy, library });
    assert.equal(await masterSetting(manager), 'no');
    assert.deepEqual(await localLegacy(manager), legacy);
    assert.equal(await owner(manager, { action: 'config' }), null);
    assertOwnerStore(profile, {});
    assert.equal(requests.length, 0);
    await quit();

    const file = configPath(profile);
    assert.ok(samePath(fs.realpathSync(file), file));
    const { [storeKey]: empty, [markerKey]: marked, ...unrelated } = readJson(file);
    assert.deepEqual(empty, {});
    assert.equal(marked, true);
    // The only offline edit to the stopped profile: remove the two empty-init owner keys.
    fs.writeFileSync(file, JSON.stringify(unrelated, null, '\t') + '\n', 'utf8');
    assert.deepEqual(readJson(file), unrelated);
    log('pre-upgrade-fixture', { removed: [storeKey, markerKey], unrelatedEntriesRetained: true });

    manager = await launch('upgrade'); // Production renderer automatically imports its real localStorage.
    assert.equal(await masterSetting(manager), 'no');
    assert.equal(await manager.evaluate(() => localStorage.getItem('storageLocation')), library);
    assertOwnerStore(profile, legacy);
    assert.deepEqual(await localLegacy(manager), legacy);
    assert.deepEqual(await owner(manager, { action: 'config' }), syncConfig);
    assert.equal(await owner(manager, { action: 'source' }), 'manual');
    assert.deepEqual(await state(manager), dirty);
    assert.deepEqual((await flush(manager)).map(({ bookKey, status }) => ({ bookKey, status })), [{ bookKey, status: 'skipped' }]);
    assert.equal(requests.length, 0, 'the disabled owner must not contact the service');
    log('migrated', { marker: true, rawSha256: Object.fromEntries(Object.entries(legacy).map(([key, value]) => [key, sha256(value)])),
      inactiveNamespace: inactiveLibrary, state: dirty, requests: requests.length });

    await manager.locator('.icon-setting.setting-icon').click();
    const dialog = manager.locator('.setting-dialog-container');
    await dialog.locator('.setting-dialog-sidebar-item').filter({ hasText: /^阅读进度$/u }).click();
    authorized = true;
    await dialog.locator('.setting-dialog-new-title').filter({ hasText: /^阅读进度同步/u })
      .getByText(/^(开启|Turn on)$/u).click();
    assert.equal(await masterSetting(manager), 'yes');
    const result = await flush(manager);
    authorized = false;
    assert.deepEqual(requests.map(({ method, status }) => [method, status]), [['GET', 200], ['PUT', 200]]);
    assert.deepEqual(requests[0].record, baseline);
    assert.deepEqual(requests[1].payload, payload, 'must retry the existing mutation, not generate a replacement');
    const receipt = requests[1].record;
    assert.deepEqual({ ...receipt, updatedAt: null }, { offset: payload.offset, totalLength, revision: 5,
      mutationId: payload.mutationId, deviceId, updatedAt: null });
    assert.deepEqual(result, [{ bookKey, status: 'synced', record: receipt }]);
    const readback = await origin('GET'); // Direct server read; not counted as an app request.
    assert.equal(readback.status, 200);
    assert.deepEqual(readback.record, receipt);
    assert.deepEqual(readJson(progressFile)[identity[0]], receipt);
    const durable = await state(manager);
    assert.ok(Number.isSafeInteger(durable.lastSuccessAt) && durable.lastSuccessAt > dirty.lastSuccessAt);
    assert.deepEqual(durable, { ...dirty, baseRevision: 5, baseOffset: payload.offset, dirty: false, inFlight: null,
      lastSuccessAt: durable.lastSuccessAt });
    const durableRaw = readJson(file)[storeKey];
    assert.deepEqual(durableRaw, { ...legacy, [activeKey]: durableRaw[activeKey] }, 'only the selected queue may change');
    assert.deepEqual(JSON.parse(durableRaw[activeKey]), { [bookKey]: durable });
    assertOwnerStore(profile, durableRaw);
    assert.deepEqual(await localLegacy(manager), legacy, 'the stale legacy copy is deliberately still present');
    log('upload-committed', { requests: requests.length, receipt, state: durable });
    await quit();
    assertOwnerStore(profile, durableRaw);

    manager = await launch('restart');
    assert.equal(await masterSetting(manager), 'yes');
    assert.deepEqual(await owner(manager, { action: 'config' }), syncConfig);
    assert.deepEqual(await state(manager), durable);
    assert.deepEqual(await localLegacy(manager), legacy);
    assert.deepEqual(await flush(manager), [], 'restarted dirty flush must be empty');
    assert.equal(requests.length, 2);
    await delay(quietMs);
    assert.equal(await app.evaluate(() => globalThis.v7QuietWindows), 1,
      'the quiet interval must contain only the original manager, not an active reader');
    assert.deepEqual(await state(manager), durable);
    assert.deepEqual(await localLegacy(manager), legacy);
    await quit();
    assertOwnerStore(profile, durableRaw);
    assert.equal(requests.length, 2, 'restart/startup/timer/shutdown must send no extra requests');
    log('no-replay', { profileId: durable.profileId, revision: durable.baseRevision, dirty: durable.dirty,
      legacyStillPresent: true, explicitFlush: [], quietMs, extraRequests: 0 });

    // Separate fresh owner; only clone the probe's stopped browser storage, not config.json.
    fs.mkdirSync(mismatchProfile);
    fs.cpSync(path.join(profile, 'Local Storage'), path.join(mismatchProfile, 'Local Storage'), { recursive: true });
    manager = await launch('mismatch', mismatchProfile);
    assert.equal(await masterSetting(manager), 'yes');
    assert.deepEqual(await localLegacy(manager), legacy);
    assert.equal(await app.evaluate(() => globalThis.v7MismatchReadbacks), 1, 'real migration must see the altered readback');
    const rejected = await manager.evaluate(bookKey => window.electronAPI.txtProgress.sync({ action: 'state', bookKey }), bookKey);
    assert.deepEqual(rejected, { ok: false, message: 'TXT progress operation is not allowed' });
    await assert.rejects(flush(manager), /TXT progress operation is not allowed/u);
    await quit();
    const failedImport = readJson(configPath(mismatchProfile));
    assert.ok(!Object.hasOwn(failedImport, markerKey), 'a failed verification must not commit the marker');
    assert.deepEqual(failedImport[storeKey], legacy, 'readback fault must not alter the actual written bytes');
    assertOwnerStore(profile, durableRaw);
    assert.equal(requests.length, 2, 'failed migration must not publish an upload-capable owner');
    assert.deepEqual(readJson(progressFile)[identity[0]], receipt);
    log('mismatch-rejected', { simulatedKey: sourceKey, markerAbsent: true, ownerRejected: true,
      legacyIntact: true, extraRequests: 0 });
    log('pass', { appRequests: requests.length, uploads: 1, restartExtraRequests: 0 });
    console.log('PASS: raw import, saved mutation committed, quiet restart, mismatch rejected.');
  } catch (error) {
    log('failure', { phase, message: error.message, stack: error.stack });
    throw error;
  } finally {
    try {
      if (app) await app.close();
    } finally {
      if (proxy?.listening) {
        const closed = new Promise(resolve => proxy.close(resolve));
        proxy.closeAllConnections();
        await closed;
      }
      if (service) await service.stop();
    }
    if (!process.exitCode && !options.keepRun) fs.rmSync(run, { recursive: true, force: true });
  }
}

if (process.versions.electron) electronEntry();
else if (process.argv[1] && path.resolve(process.argv[1]) === script) await runProbe({ evidenceDir: process.env.VERIFY_EVIDENCE_DIR });
export { runProbe };

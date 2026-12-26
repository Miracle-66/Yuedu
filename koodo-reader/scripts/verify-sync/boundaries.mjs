// Windows V7 §6.1. Run only against a build with the Electron TXT owner wired.
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import { createRequire } from 'node:module';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';
import { _electron } from 'playwright';
import serverModule from '../txtSyncServer.js';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const require = createRequire(import.meta.url);
const token = 'v7-owner-boundaries-synthetic';
const host = '127.0.0.1';
const longWait = { timeout: 90000 };
const boundaryWait = { timeout: 6000 };
const markerKey = 'v7OwnerBoundaryLibrary';
const cover = '.book-item-cover';
const settings = '.setting-dialog-container';
const queueKey = library => `yuedu.txtSync.state.${library}`;
const endpoint = state => `/v1/txt/${state.normalizeVersion}/${state.contentHash}`;
const onDisk = (profile, library) =>
  JSON.parse(fs.readFileSync(path.join(profile, 'config.json'), 'utf8')).txtProgressClient?.[queueKey(library)] ?? null;
const sha256 = file => createHash('sha256').update(fs.readFileSync(file)).digest('hex');

async function deadline(promise, ms, label) {
  let timer;
  try {
    return await Promise.race([promise, new Promise((_, reject) => {
      timer = setTimeout(() => reject(new Error(`Timed out: ${label}`)), ms);
    })]);
  } finally {
    clearTimeout(timer);
  }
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
        resolve({ status: res.statusCode, data: JSON.parse(bytes.toString('utf8')), bytes });
      } catch (error) {
        reject(error);
      }
    });
    req.on('error', reject);
    req.end(body);
  });
}

async function startTransport(dir, log) {
  const service = serverModule.createTxtSyncServer({
    host, port: 0, token, deviceId: 'fixture', filePath: path.join(dir, 'remote-progress.json'),
  });
  const { port } = await service.start();
  const upstream = `http://${host}:${port}`;
  const requests = [];
  let hold;
  const proxy = http.createServer((req, res) => {
    const entry = { id: requests.length + 1, method: req.method, path: req.url, arrived: Date.now() };
    requests.push(entry);
    const gate = hold?.method === req.method && hold?.path === req.url ? hold : null;
    if (gate) hold = null;
    log('http-request', { ...entry, held: !!gate });
    res.on('finish', () => {
      log('http-sent', { id: entry.id, status: res.statusCode, ...entry.record });
      gate?.sent.resolve(true);
    });
    res.on('close', () => {
      if (!res.writableFinished) {
        log('http-client-closed', { id: entry.id, upstreamStatus: entry.status });
        gate?.sent.resolve(false);
      }
    });
    void (async () => {
      assert.match(req.url, /^\/v1\/txt\/1\/[a-f0-9]{64}$/u);
      assert.ok(['GET', 'PUT'].includes(req.method), 'unexpected loopback request method');
      const body = await readBody(req);
      if (req.method === 'PUT') {
        const { offset, baseRevision, totalLength, mutationId } = JSON.parse(body.toString('utf8'));
        entry.payload = { offset, baseRevision, totalLength, mutationId };
      }
      const { status, data, bytes } = await request(upstream + req.url, req.method,
        req.headers.authorization || '', req.method === 'PUT' ? body : undefined);
      Object.assign(entry, { status, record: data });
      log('http-upstream', entry);
      if (gate) {
        gate.ready.resolve(entry);
        await gate.go.promise;
      }
      if (res.destroyed) return;
      res.writeHead(status, { 'content-type': 'application/json', 'cache-control': 'no-store', 'content-length': bytes.length });
      res.end(bytes);
    })().catch(error => {
      log('http-error', { id: entry.id, message: error.message });
      if (!res.destroyed && !res.headersSent) res.writeHead(502).end();
      else res.destroy();
    });
  });
  try {
    await new Promise((resolve, reject) => {
      proxy.once('error', reject);
      proxy.listen(0, host, resolve);
    });
  } catch (error) {
    await service.stop();
    throw error;
  }
  return {
    baseUrl: `http://${host}:${proxy.address().port}`,
    requests,
    arm(method, state) {
      assert.equal(hold, undefined, 'only one HTTP hold may be armed');
      const gate = { method, path: endpoint(state), ready: Promise.withResolvers(),
        go: Promise.withResolvers(), sent: Promise.withResolvers() };
      hold = gate;
      return { ready: gate.ready.promise, release: gate.go.resolve, sent: gate.sent.promise };
    },
    // Harness-only traffic goes directly to the service and cannot satisfy a proxy barrier.
    async origin(method, state, payload) {
      const { status, data } = await request(upstream + endpoint(state), method,
        `Bearer ${token}`, payload && JSON.stringify(payload));
      log('fixture-http', { method, status, ...data });
      assert.equal(status, payload?.baseRevision === 0 ? 201 : 200);
      return data;
    },
    async close() {
      const closed = new Promise(resolve => proxy.close(resolve));
      proxy.closeAllConnections();
      await closed;
      await service.stop();
    },
  };
}

const sync = (page, command) => page.evaluate(command => {
  const bridge = window.electronAPI?.txtProgress;
  if (!bridge) throw new Error('Missing txtProgress preload bridge; use the wired V7 build');
  const reply = bridge.sync(command);
  if (!reply?.ok) throw new Error(reply?.message || `No owner reply to ${command.action}`);
  return reply.value;
}, command);
const invoke = (page, command) => page.evaluate(command => window.electronAPI.txtProgress.invoke(command), command);
const debug = (page, method) => page.evaluate(method => window.__yueduTxtDebug[method](), method);
const position = page => page.evaluate(() => {
  const location = window.__yueduTxtDebug.getLocation();
  return { offset: location.txtOffset, rawStart: location.txtRawStart };
});

async function openReader(ctx, library) {
  const { app, manager, key } = ctx;
  const [reader] = await Promise.all([
    app.waitForEvent('window', longWait),
    manager.evaluate(({ key, library }) => window.electronAPI.invoke('open-book', {
      url: `${location.href.split('#')[0]}#/txt/${key}?title=V7-owner-probe&file=${key}`,
      storagePath: library, isMergeWord: 'no',
    }), { key, library }),
  ]);
  await reader.waitForURL(url => url.hash.startsWith(`#/txt/${key}?`), longWait);
  assert.equal(await sync(reader, { action: 'role' }), 'reader', 'main did not register the reader window');
  await reader.waitForFunction(() => !!window.__yueduTxtDebug &&
    document.title.endsWith(' - Koodo Reader') && !!document.querySelector('#page-area iframe'), null, longWait);
  return reader;
}

async function turn(reader, before) {
  await reader.bringToFront();
  await debug(reader, 'nextPage');
  const handle = await reader.waitForFunction(({ seq, offset }) => {
    const debug = window.__yueduTxtDebug;
    const state = debug.getSyncState();
    return state?.dirty && state.localSeq > seq && state.localOffset > offset &&
      debug.getLocation()?.txtOffset === state.localOffset && state;
  }, { seq: before?.localSeq ?? 0, offset: before?.localOffset ?? -1 }, { ...longWait, polling: 150 });
  const state = await handle.jsonValue();
  await handle.dispose();
  return state;
}

async function settingPage(manager, title, options) {
  await manager.bringToFront();
  const dialog = manager.locator(settings);
  if (!await dialog.isVisible()) await manager.locator('.icon-setting.setting-icon').click(options);
  await dialog.locator('.setting-dialog-sidebar-item').filter({ hasText: new RegExp(`^${title}$`) }).click(options);
  return dialog;
}

async function toggleMaster(manager, enabled, timeout = 15000) {
  const button = enabled ? /^(开启|Turn on)$/ : /^(关闭|Turn off)$/;
  await manager.locator(`${settings} .setting-dialog-new-title`)
    .filter({ hasText: /^阅读进度同步/ }).getByText(button).click({ timeout });
  await manager.waitForFunction(wanted => JSON.parse(localStorage.getItem('readerConfig') || '{}').txtSyncEnabled === wanted,
    enabled ? 'yes' : 'no', { timeout });
}

async function prepare(ctx, twoReaders = false) {
  const { manager, a, net, key, profile, log } = ctx;
  const reader = await openReader(ctx, a);
  const other = twoReaders ? await openReader(ctx, a) : null;
  const first = await turn(reader, await debug(reader, 'getSyncState'));
  assert.equal(first.bookKey, key);
  assert.equal(first.normalizeVersion, 1);
  assert.match(first.contentHash, /^[a-f0-9]{64}$/u);
  assert.equal(net.requests.length, 0, 'no app traffic during disabled setup');
  const seeded = await net.origin('PUT', first, {
    offset: first.localOffset, totalLength: first.totalLength, baseRevision: 0, mutationId: 'bootstrap',
  });
  assert.equal(seeded.revision, 1);
  const config = await sync(manager, { action: 'configure', config: {
    baseUrl: net.baseUrl, token, deviceId: 'windows-probe',
  } });
  await settingPage(manager, '阅读进度');
  await toggleMaster(manager, true);
  const receipt = await debug(reader, 'syncBook');
  assert.equal(receipt.status, 'clean', 'setup must establish a real common baseline from GET 200');
  assert.deepEqual(receipt.record, seeded);
  const baseline = await sync(manager, { action: 'state', bookKey: key });
  assert.equal(baseline.baseRevision, 1);
  assert.equal(baseline.baseOffset, first.localOffset);
  assert.equal(baseline.localOffset, first.localOffset);
  assert.equal(baseline.dirty, false);
  assert.equal(baseline.inFlight, null);
  assert.deepEqual(JSON.parse(onDisk(profile, a))[key], baseline);
  log('baseline', baseline);
  return { reader, other, baseline, profileId: config.profileId };
}

async function chooseLibrary(ctx) {
  const { manager, app, b, key, log } = ctx;
  const dialog = await settingPage(manager, '书库管理', boundaryWait);
  await dialog.locator('.setting-dialog-new-title').filter({ hasText: /^(切换书库|Switch Library)/ })
    .getByText(/^(选择|Select)$/).click(boundaryWait);
  await manager.waitForFunction(({ b, key, markerKey }) => {
    const state = window.electronAPI.txtProgress.sync({ action: 'state', bookKey: key });
    return localStorage.getItem('storageLocation') === b && localStorage.getItem(markerKey) === 'B' &&
      state?.ok && state.value === null;
  }, { b, key, markerKey }, { ...boundaryWait, polling: 100 });
  assert.equal(await app.evaluate(() => globalThis.__v7BoundaryPicks), 1, 'must use the real switch picker path');
  log('library-ui-switched', { selected: b, marker: 'B', ownerState: null });
}

async function openTrashConfirmation(manager) {
  await manager.locator(`${settings} .setting-close-container`).click(boundaryWait);
  await manager.locator(cover).click({ button: 'right', ...boundaryWait });
  await manager.locator('.action-dialog-container .action-dialog-delete').click(boundaryWait);
  const dialog = manager.locator('.delete-dialog-container');
  await dialog.locator('.delete-dialog-title').filter({ hasText: /^(移入回收站|Move to recycle bin)$/ }).waitFor(boundaryWait);
  return dialog.locator('.add-dialog-confirm');
}

async function lateBoundary(ctx, method, boundary) {
  const { manager, profile, a, b, net, log, key } = ctx;
  const { reader, baseline, profileId } = await prepare(ctx);
  await toggleMaster(manager, false);
  const dirty = await turn(reader, baseline);
  assert.equal(dirty.baseRevision, baseline.baseRevision);
  assert.equal(dirty.baseOffset, baseline.baseOffset);
  // For late switch-GET, a matching offset at a newer revision would clear A's
  // dirty bit if adopted. For off/trash, the unchanged common baseline instead
  // makes the withheld GET a real precursor to a new PUT if the gate leaks.
  const matchesDirty = boundary === 'switch' && method === 'GET';
  const remote = matchesDirty ? await net.origin('PUT', dirty, {
    offset: dirty.localOffset, totalLength: dirty.totalLength, baseRevision: baseline.baseRevision,
    mutationId: 'fixture-caught-up',
  }) : await net.origin('GET', dirty);
  assert.equal(remote.revision, matchesDirty ? 2 : baseline.baseRevision);
  assert.equal(remote.offset, matchesDirty ? dirty.localOffset : baseline.baseOffset);
  const start = net.requests.length;
  const rawB = b && onDisk(profile, b);
  if (b) assert.equal(rawB, null, 'B must start without an owner queue for this same book');
  const gate = net.arm(method, dirty);
  try {
    await manager.bringToFront();
    await toggleMaster(manager, true);
    const pending = debug(reader, 'syncBook');
    let settled = false;
    const onSettled = () => { settled = true; };
    void pending.then(onSettled, onSettled);
    const reply = await deadline(Promise.race([gate.ready, pending.then(result => {
      throw new Error(`Sync returned ${result.status} before a ${method} was held`);
    })]), 7000, `${method} from the Electron owner`);
    assert.equal(reply.status, 200, `held ${method} must have a real successful response`);
    assert.equal(reply.record.offset, method === 'PUT' ? dirty.localOffset : remote.offset);
    assert.equal(reply.record.revision, method === 'PUT' ? baseline.baseRevision + 1 : remote.revision);
    if (method === 'PUT') assert.deepEqual(net.requests[start].record, remote, 'preflight GET did not read the common baseline');
    const rawA = onDisk(profile, a);
    const staged = JSON.parse(rawA)[key];
    assert.equal(staged.baseRevision, baseline.baseRevision);
    assert.equal(staged.baseOffset, baseline.baseOffset);
    assert.equal(staged.localSeq, dirty.localSeq);
    assert.equal(staged.localOffset, dirty.localOffset);
    assert.equal(staged.dirty, true);
    if (method === 'PUT') {
      assert.deepEqual(reply.payload, {
        baseRevision: baseline.baseRevision, offset: dirty.localOffset,
        totalLength: dirty.totalLength, mutationId: staged.inFlight.mutationId,
      });
      assert.equal(reply.record.mutationId, staged.inFlight.mutationId);
    } else assert.equal(staged.inFlight, null);
    const beforePosition = await position(reader);
    let capture;
    if (boundary === 'switch') {
      capture = await sync(reader, { action: 'beginCapture', bookKey: key });
      assert.ok(Number.isSafeInteger(capture) && capture > 0);
      await chooseLibrary(ctx);
      assert.equal(onDisk(profile, b), rawB);
      assert.equal(await manager.evaluate(key => JSON.parse(localStorage.getItem('recordLocation') || '{}')[key] ?? null, key), null);
    } else if (boundary === 'off') {
      await toggleMaster(manager, false, boundaryWait.timeout);
    } else {
      const confirm = await openTrashConfirmation(manager);
      await confirm.click(boundaryWait);
      await manager.waitForFunction(key => JSON.parse(localStorage.getItem('deletedBooks') || '[]').includes(key), key, boundaryWait);
    }
    log('boundary-before-release', { boundary, method, staged, capture, beforePosition });
    // Core timeout is 10s. A timed-out or cancelled request cannot count as a late 200.
    assert.ok(Date.now() - reply.arrived < 9000, `${boundary} did not complete before the TXT request deadline`);
    assert.equal(settled, false, 'Electron request already settled without the held reply');
    gate.release();
    assert.equal(await deadline(gate.sent, 4000, '200 response sent to Electron'), true);
    const result = await deadline(pending, 6000, 'Electron to discard the late response');
    assert.equal(result.status, 'skipped');
    assert.equal(result.bookKey, key);
    assert.ok(!result.record && !result.previewId, 'late record/ticket must not escape');
    assert.equal(onDisk(profile, a), rawA, 'late reply changed A’s persisted queue/baseline');
    const currentRemote = await net.origin('GET', dirty);
    assert.deepEqual(currentRemote, reply.record, 'the successful response must match durable server readback');
    assert.deepEqual(net.requests.slice(start).map(r => [r.method, r.status]),
      method === 'PUT' ? [['GET', 200], ['PUT', 200]] : [['GET', 200]], 'no follow-on PUT or retry');

    if (boundary === 'switch') {
      assert.equal(onDisk(profile, b), rawB, 'late reply contaminated B’s queue');
      assert.equal(await sync(manager, { action: 'state', bookKey: key }), null, 'old state leaked into B');
      assert.equal(await manager.evaluate(key => JSON.parse(localStorage.getItem('recordLocation') || '{}')[key] ?? null, key), null);
      assert.equal((await sync(manager, { action: 'config' })).profileId, profileId);
      // Prove the temporary switch pause has ended before replaying A's stamp:
      // a fresh B renderer can commit while the still-open A renderer cannot.
      await settingPage(manager, '阅读进度');
      await toggleMaster(manager, false); // stop background uploads; captures must still work
      const fresh = await openReader(ctx, b);
      assert.notEqual(fresh, reader);
      await fresh.waitForFunction(key => {
        const reply = window.electronAPI.txtProgress.sync({ action: 'beginCapture', bookKey: key });
        return reply.ok && Number.isSafeInteger(reply.value);
      }, key, { timeout: 12000, polling: 150 });
      const localB = await turn(fresh, await debug(fresh, 'getSyncState'));
      assert.equal(localB.contentHash, dirty.contentHash);
      assert.equal(localB.baseRevision, null);
      assert.equal(localB.baseOffset, null);
      const bBeforeReplay = onDisk(profile, b);
      assert.deepEqual(JSON.parse(bBeforeReplay)[key], localB);
      const lateMark = await invoke(reader, { action: 'mark', capture, input: {
        bookKey: key, contentHash: dirty.contentHash, totalLength: dirty.totalLength,
        normalizeVersion: dirty.normalizeVersion, offset: localB.localOffset === 0 ? 1 : 0,
      } });
      assert.equal(lateMark, null, 'old A capture reached the active B queue');
      assert.equal(await sync(reader, { action: 'beginCapture', bookKey: key }), null, 'old A reader got a new capture');
      assert.equal(await debug(reader, 'getSyncState'), null, 'old A reader can see B’s same-key state');
      assert.equal(onDisk(profile, b), bBeforeReplay, 'old reader mutated the new B entry');
      assert.equal(onDisk(profile, a), rawA, 'old capture changed the retained A entry');
      log('switch-result', { result, currentRemote, localB, rejectedCapture: capture });
    } else {
      assert.deepEqual(await position(reader), beforePosition, 'gating moved the local reader');
      assert.deepEqual(await sync(manager, { action: 'state', bookKey: key }), staged);
      assert.equal((await debug(reader, 'syncBook')).status, 'skipped');
      const flush = await invoke(manager, { action: 'flush' });
      assert.deepEqual(flush.map(r => r.status), ['skipped']);
      assert.equal(onDisk(profile, a), rawA, 'gated flush changed retained local progress');
      if (boundary === 'off') {
        const offline = await turn(reader, dirty);
        assert.equal(offline.baseRevision, baseline.baseRevision);
        assert.equal(offline.baseOffset, baseline.baseOffset);
        assert.deepEqual(JSON.parse(onDisk(profile, a))[key], offline);
        log('reading-with-master-off', offline);
      } else {
        assert.equal(await sync(reader, { action: 'beginCapture', bookKey: key }), null);
        await manager.locator(cover).waitFor({ state: 'hidden' });
      }
      log('gate-result', { result, currentRemote, flush, retained: staged });
    }
    assert.deepEqual(net.requests.slice(start).map(r => r.method), method === 'PUT' ? ['GET', 'PUT'] : ['GET']);
  } finally {
    gate.release();
  }
}

async function readOnlyAndTickets(ctx) {
  const { reader, other, baseline } = await prepare(ctx, true);
  const { manager, profile, a, net, key, log } = ctx;
  const offset = baseline.localOffset < baseline.totalLength / 2
    ? Math.floor(baseline.totalLength * 0.6) : Math.floor(baseline.totalLength * 0.2);
  assert.notEqual(offset, baseline.localOffset);
  const remote = await net.origin('PUT', baseline, {
    offset, totalLength: baseline.totalLength, baseRevision: baseline.baseRevision, mutationId: 'fixture-remote-ahead',
  });
  assert.equal(remote.revision, baseline.baseRevision + 1);
  const raw = onDisk(profile, a);
  const beforePosition = await position(reader);
  assert.equal(beforePosition.offset, baseline.localOffset);
  const start = net.requests.length;
  const dialog = manager.locator(settings);
  await dialog.getByText('检查差异', { exact: true }).click();
  const summary = dialog.locator('.setting-dialog-location-title')
    .filter({ hasText: /^检查 1 ·.*已上传 0 ·.*待在书中应用 1 ·.*失败 0$/ });
  await summary.waitFor({ state: 'visible' });
  assert.deepEqual(net.requests.slice(start).map(r => [r.method, r.status]), [['GET', 200]]);
  assert.deepEqual(net.requests[start].record, remote);
  assert.equal(onDisk(profile, a), raw, 'read-only check touched the durable baseline or queue');
  assert.deepEqual(await position(reader), beforePosition, 'read-only check moved the reader');
  assert.deepEqual(await debug(reader, 'getSyncState'), baseline);
  log('read-only-verified', { summary: await summary.innerText(), baseline, beforePosition, remote });

  const preview = await debug(reader, 'pullBook');
  assert.equal(preview.status, 'remote');
  assert.deepEqual(preview.record, remote);
  assert.ok(typeof preview.previewId === 'string' && preview.previewId.length > 0);
  const ticket = { bookKey: key, previewId: preview.previewId };
  const validate = { action: 'validate', ...ticket };
  const accept = { action: 'accept', ...ticket, observedOffset: remote.offset };
  assert.notEqual(other, reader);
  assert.deepEqual(await debug(other, 'getSyncState'), baseline, 'other window must be a current same-book reader');
  assert.equal(await sync(reader, validate), true, 'origin must have an actually live ticket');
  assert.equal(await sync(other, validate), false, 'another same-book window validated the ticket');
  assert.equal(await sync(other, accept), null, 'another same-book window accepted the ticket');
  assert.equal(await sync(other, { action: 'keepLocal', ...ticket }), null);
  assert.equal(await sync(reader, { ...accept, observedOffset: remote.offset - 1 }), null, 'wrong offset accepted');
  assert.equal(await sync(reader, validate), true, 'negative attempts consumed the origin ticket');
  assert.equal(onDisk(profile, a), raw, 'previews or invalid confirms changed the baseline');
  assert.deepEqual(await position(reader), beforePosition);

  const turned = await turn(reader, baseline);
  assert.equal(turned.baseRevision, baseline.baseRevision);
  assert.equal(turned.baseOffset, baseline.baseOffset);
  assert.notEqual(turned.localOffset, remote.offset);
  const afterTurn = onDisk(profile, a);
  assert.equal(await sync(reader, validate), false, 'ticket survived real intervening reading');
  assert.equal(await sync(reader, accept), null, 'stale ticket accepted an obsolete offset');
  assert.equal(await sync(reader, { action: 'keepLocal', ...ticket }), null);
  assert.equal(onDisk(profile, a), afterTurn);
  assert.equal((await position(reader)).offset, turned.localOffset);
  log('ticket-scope-verified', { crossWindowRejected: true, wrongOffsetRejected: true, staleAfterTurn: true, turned });

  // Real viewer path obtains a fresh preview, moves the rendition, and uses its
  // observed recordLocation to accept. No manufactured observedOffset on the positive path.
  const beforeApply = await position(reader);
  assert.equal(await debug(reader, 'applyRemote'), true, 'fresh preview failed real rendition/readback');
  const applied = await position(reader);
  assert.equal(applied.offset, remote.offset);
  assert.ok(Number.isSafeInteger(applied.rawStart) && applied.rawStart !== beforeApply.rawStart);
  const state = await debug(reader, 'getSyncState');
  assert.equal(state.localOffset, remote.offset);
  assert.equal(state.baseOffset, remote.offset);
  assert.equal(state.baseRevision, remote.revision);
  assert.equal(state.dirty, false);
  assert.equal(state.inFlight, null);
  assert.deepEqual(JSON.parse(onDisk(profile, a))[key], state);
  assert.deepEqual(await net.origin('GET', state), remote);
  assert.ok(net.requests.slice(start).every(r => r.method === 'GET' && r.status === 200), 'read/preview/apply sent a PUT or a failing request');
  log('real-readback-verified', { applied, state, remote });
}

async function hostControls({ app, manager, log }) {
  const localUrl = 'http://127.0.0.1:8787';
  await assert.rejects(fetch(`${localUrl}/v1/health`, { signal: AbortSignal.timeout(1000) }),
    'fixture must not use any already running local service');
  await app.evaluate(() => {
    const { Server } = process.getBuiltinModule('node:net');
    const listen = Server.prototype.listen;
    Server.prototype.listen = function (...args) {
      if (args[0] === 8787 && args[1] === '0.0.0.0') args[1] = '127.0.0.1';
      return listen.apply(this, args);
    };
  });
  const dialog = await settingPage(manager, '阅读进度');
  await dialog.getByRole('button', { name: '本机托管', exact: true }).click();
  const toggle = dialog.locator('.setting-dialog-new-title .change-location-button');
  await toggle.click();
  await manager.waitForFunction(url => {
    const config = window.electronAPI.txtProgress.sync({ action: 'config' });
    return config.ok && config.value?.baseUrl === url;
  }, localUrl);
  const status = await manager.evaluate(() => window.electronAPI.invoke('txt-sync-service-status'));
  assert.equal(status.port, 8787);
  assert.equal(status.external, false);
  assert.equal(await sync(manager, { action: 'source' }), 'local');
  const health = await fetch(`${localUrl}/v1/health`, { headers: { Connection: 'close' } });
  assert.equal(health.status, 200);
  assert.match(await health.text(), /yuedu-sync/);
  await toggle.click();
  await manager.waitForFunction(() => {
    const config = window.electronAPI.txtProgress.sync({ action: 'config' });
    return config.ok && config.value === null;
  });
  assert.equal(await manager.evaluate(() => window.electronAPI.invoke('txt-sync-service-status')), null);
  await assert.rejects(fetch(`${localUrl}/v1/health`, { signal: AbortSignal.timeout(1000) }));
  log('host-controls-verified', { port: 8787, health: 200, adopted: true, stopped: true, loopbackOnly: true });
}

const cases = {
  'switch-get': ctx => lateBoundary(ctx, 'GET', 'switch'),
  'switch-put': ctx => lateBoundary(ctx, 'PUT', 'switch'),
  'master-off': ctx => lateBoundary(ctx, 'GET', 'off'),
  trash: ctx => lateBoundary(ctx, 'GET', 'trash'),
  'read-only-tickets': readOnlyAndTickets,
  'host-controls': hostControls,
};
export async function runBoundaries(options = {}) {
const evidenceDir = options.evidenceDir ?? process.env.VERIFY_EVIDENCE_DIR;
if (evidenceDir) fs.mkdirSync(evidenceDir, { recursive: true });
const cliPositional = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)
  ? parseArgs({ options: { exe: { type: 'string' } }, allowPositionals: true }).positionals : [];
const selected = options.cases?.length ? [...new Set(options.cases)] : cliPositional.length ? [...new Set(cliPositional)] : Object.keys(cases);
for (const name of selected) assert.ok(Object.hasOwn(cases, name), `unknown case ${name}: ${Object.keys(cases).join(', ')}`);
const cliExe = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)
  ? parseArgs({ options: { exe: { type: 'string' } }, allowPositionals: true }).values.exe : undefined;
const exe = options.exe ?? cliExe;
const executable = exe ? path.resolve(exe) : require('electron');
assert.ok(fs.statSync(executable).isFile(), `missing Electron executable: ${executable}`);
if (!exe) {
  for (const file of ['build/index.html', 'build/main/txtProgressSync.js']) {
    assert.ok(fs.existsSync(path.join(root, file)), `missing ${file}; use a wired build or --exe`);
  }
}
const fixture = path.resolve(root, '..', 'test-artifacts', 'fixtures', 'tmp-v7-live-OeIOny');
const source = path.join(fixture, 'library');
const books = fs.readdirSync(path.join(source, 'book')).filter(name => /^\d+\.txt$/u.test(name));
assert.equal(books.length, 1, 'expected one synthetic TXT fixture');
const [book] = books;
const key = path.basename(book, '.txt');
const sourceHash = sha256(path.join(source, 'book', book));
const runRoot = path.join(os.tmpdir(), 'yuedu-sync-verify');
fs.mkdirSync(runRoot, { recursive: true });
const run = fs.mkdtempSync(path.join(runRoot, 'boundaries-'));
const logFile = path.join(run, 'evidence.jsonl');
const env = { ...process.env, ELECTRON_IS_DEV: '0' };
delete env.ELECTRON_RUN_AS_NODE;
console.log(`V7 owner boundary evidence: ${run}`);

function copyLibrary(library) {
  // Never copy the source profile, portable preferences, notes, or snapshots.
  for (const relative of [path.join('book', book), path.join('config', 'books.db')]) {
    const destination = path.join(library, relative);
    fs.mkdirSync(path.dirname(destination), { recursive: true });
    fs.copyFileSync(path.join(source, relative), destination, fs.constants.COPYFILE_EXCL);
  }
}

const failures = [];
for (const name of selected) {
  const dir = path.join(run, name);
  const log = (event, data) => fs.appendFileSync(logFile, JSON.stringify({ at: new Date().toISOString(), case: name, event, data }) + '\n');
  const profile = path.join(dir, 'profile');
  // Preload A at the isolated default path, so the app never opens a different
  // books.db before bootstrap (main caches database connections by db name).
  const a = path.join(profile, 'uploads', 'data');
  const b = name.startsWith('switch-') ? path.join(dir, 'library-b') : null;
  let app, manager, net;
  try {
    copyLibrary(a);
    if (b) {
      copyLibrary(b); // same key and content hash on purpose
      fs.writeFileSync(path.join(b, 'config', 'config.json'), JSON.stringify({
        [markerKey]: 'B', deletedBooks: '[]', recordLocation: '{}',
      }), { flag: 'wx' });
    }
    net = await startTransport(dir, log);
    log('start', { executable, a, b, key, sourceHash, baseUrl: net.baseUrl });
    app = await _electron.launch({ executablePath: executable, cwd: root, timeout: longWait.timeout, env,
      args: [
        ...(exe ? [] : [root]), `--user-data-dir=${profile}`, '--disable-background-networking',
        '--no-proxy-server', '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1',
      ],
    });
    manager = await app.firstWindow(longWait);
    app.context().setDefaultTimeout(15000);
    const actualProfile = await app.evaluate(async ({ app, session, dialog, ipcMain }, { b, baseUrl, trace }) => {
      await app.whenReady();
      if (trace) {
        const channel = 'txt-progress-command';
        const original = ipcMain._invokeHandlers.get(channel);
        globalThis.__v7BoundaryMarkTrace = [];
        ipcMain.removeHandler(channel);
        ipcMain.handle(channel, async (event, command) => {
          const row = command.action === 'mark' ? {
            at: new Date().toISOString(), sender: event.sender.id, focused: event.sender.isFocused(),
            capture: command.capture, offset: command.input.offset,
          } : null;
          const result = await original(event, command);
          if (row) globalThis.__v7BoundaryMarkTrace.push({ ...row, savedSeq: result?.localSeq });
          return result;
        });
      }
      const isolatedSession = session.defaultSession;
      await isolatedSession.setProxy({ mode: 'direct' });
      isolatedSession.webRequest.onBeforeRequest({ urls: ['http://*/*', 'https://*/*'] }, (req, reply) => {
        reply({ cancel: new URL(req.url).origin !== baseUrl });
      });
      if (b) {
        globalThis.__v7BoundaryPicks = 0;
        const open = dialog.showOpenDialog.bind(dialog);
        dialog.showOpenDialog = async (...args) => {
          if (!args.at(-1)?.properties?.includes('openDirectory')) return open(...args);
          globalThis.__v7BoundaryPicks++;
          return { canceled: false, filePaths: [b] };
        };
      }
      return app.getPath('userData');
    }, { b, baseUrl: net.baseUrl, trace: process.env.V7_OWNER_TRACE === '1' });
    assert.equal(path.resolve(actualProfile).toLowerCase(), path.resolve(profile).toLowerCase(), 'not the isolated Electron profile');
    await manager.waitForURL(url => url.protocol === 'file:' && url.hash.startsWith('#/manager/'), longWait);
    assert.equal(await sync(manager, { action: 'role' }), 'manager');
    await manager.evaluate(library => {
      localStorage.setItem('storageLocation', library);
      localStorage.setItem('readerConfig', JSON.stringify({
        txtSyncEnabled: 'no', localTxtSync: 'no', isEnableKoReaderSync: 'no',
        isDisableTrashBin: 'no', isDisableUpdate: 'yes', isOpenInMain: 'no', lang: 'zhCN',
      }));
      localStorage.setItem('deletedBooks', '[]');
      localStorage.setItem('recordLocation', '{}');
      location.hash = '#/manager/home';
    }, a);
    await manager.reload({ waitUntil: 'domcontentloaded', ...longWait });
    await manager.locator(cover).waitFor({ state: 'visible', ...longWait });
    assert.equal(await manager.locator(cover).count(), 1, 'only the isolated fixture belongs on this shelf');
    assert.equal(await sync(manager, { action: 'config' }), null);
    await cases[name]({ app, manager, profile, a, b, key, net, log });
    for (const library of [a, b].filter(Boolean)) assert.equal(sha256(path.join(library, 'book', book)), sourceHash);
    log('pass', { fixtureBookUnchanged: true });
    console.log(`PASS ${name}`);
  } catch (error) {
    log('fail', { message: error.message, stack: error.stack });
    console.error(`FAIL ${name}: ${error.message}`);
    failures.push(`${name}: ${error.message}`);
    if (manager && !manager.isClosed()) {
      await manager.screenshot({ path: path.join(dir, 'failure.png'), timeout: 3000 }).catch(() => {});
    }
  } finally {
    if (app) {
      if (process.env.V7_OWNER_TRACE === '1') {
        const trace = await app.evaluate(() => globalThis.__v7BoundaryMarkTrace).catch(() => null);
        log('mark-trace', trace);
      }
      await deadline(app.close(), 12000, 'isolated Electron exit').catch(error => {
        log('cleanup-error', { message: error.message });
        app.process().kill();
        process.exitCode = 1;
      });
    }
    if (net) await net.close();
  }
}

if (evidenceDir && fs.existsSync(logFile)) fs.copyFileSync(logFile, path.join(evidenceDir, 'boundaries.jsonl'));
// Best-effort cleanup after Electron exits; never fail a passing assertion on a lingering Windows file handle.
if (!failures.length) setTimeout(() => fs.rmSync(run, { recursive: true, force: true }), 3000).unref();
if (failures.length) throw new Error(failures.join(' | '));
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const { values, positionals } = parseArgs({ options: { exe: { type: 'string' } }, allowPositionals: true });
  await runBoundaries({ exe: values.exe, cases: positionals });
  if (process.exitCode) process.exit(process.exitCode);
}

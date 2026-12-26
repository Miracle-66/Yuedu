// Windows V7 §6.1. Run with Node only after main/preload and build/ are current.
// This same file is the test-owned Electron entry point; it loads unmodified main.js.
import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import fs from 'node:fs';
import { createRequire } from 'node:module';
import os from 'node:os';
import path from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath, pathToFileURL } from 'node:url';

const require = createRequire(import.meta.url);
const script = fileURLToPath(import.meta.url);
const root = path.resolve(path.dirname(script), '..', '..');
const appPage = pathToFileURL(path.join(root, 'build', 'index.html')).href;
const bookKey = '1798042265411';
const readerUrl = `${appPage}#/txt/${bookKey}?title=V7-probe&file=${bookKey}`;
const endpoint = 'http://v7-owner-close.invalid';
const storeKey = 'txtProgressClient';
const faultMessage = 'V7_OWNER_CLOSE_TEST_EIO';
const readyMs = 90_000;
const startupSettleMs = 1250; // viewer's 600 ms restore guard and delayed TOC refresh
const channels = {
  window: ['before-reader-close', 'reader-close-ready'],
  tab: ['before-tab-close', 'tab-close-ready'],
};

function samePath(a, b) {
  return path.resolve(a).toLowerCase() === path.resolve(b).toLowerCase();
}

function fixturePath() {
  return path.resolve(root, '..', 'test-artifacts', 'fixtures', 'tmp-v7-live-OeIOny');
}

const paths = (run, kind) => ({
  profile: path.join(run, kind, 'profile'),
  library: path.join(run, kind, 'library'),
});
const runRoot = path.join(os.tmpdir(), 'yuedu-sync-verify');
let evidenceDir = null;
const evidencePath = run => path.join(run, 'events.jsonl');

function evidence(run, kind, event, data) {
  fs.appendFileSync(evidencePath(run), JSON.stringify({
    time: new Date().toISOString(), pid: process.pid, kind, event, ...data,
  }) + '\n');
}

function queueEntry(snapshot, library) {
  const queue = snapshot?.[`yuedu.txtSync.state.${library}`];
  return queue ? JSON.parse(queue)[bookKey] ?? null : null;
}

function diskQueue({ profile, library }) {
  const config = JSON.parse(fs.readFileSync(path.join(profile, 'config.json'), 'utf8'));
  return queueEntry(config[storeKey], library);
}

async function until(label, read, ms = readyMs) {
  const end = performance.now() + ms;
  do {
    const value = await read();
    if (value) return value;
    await delay(25);
  } while (performance.now() < end);
  throw new Error(`Timed out: ${label}`);
}

async function bounded(label, promise, ms) {
  let timer;
  try {
    return await Promise.race([promise, new Promise((_, reject) => {
      timer = setTimeout(() => reject(new Error(`Timed out: ${label}`)), ms);
    })]);
  } finally {
    clearTimeout(timer);
  }
}

// Executed in the actual viewer. A persisted record, or text present elsewhere in
// the loaded chapter, does not count: the saved source anchor must have visible glyphs.
function visibleAnchor() {
  const loc = window.__yueduTxtDebug?.getLocation();
  const rawStart = loc?.txtRawStart;
  if (!Number.isSafeInteger(rawStart)) return null;
  const area = document.querySelector('#page-area');
  const frame = area?.querySelector('iframe');
  const doc = frame?.contentDocument;
  const node = doc?.querySelector(`[data-kookit-raw-start="${rawStart}"]`);
  if (!node?.textContent?.trim()) return null;
  const style = doc.defaultView.getComputedStyle(node);
  if (style.visibility !== 'visible' || style.opacity === '0') return null;
  const box = frame.getBoundingClientRect();
  const clip = area.getBoundingClientRect();
  const textNodes = doc.createTreeWalker(node, NodeFilter.SHOW_TEXT);
  let start = textNodes.nextNode();
  while (start && !start.data.trim()) start = textNodes.nextNode();
  if (!start) return null;
  const i = start.data.search(/\S/u);
  const range = doc.createRange();
  range.setStart(start, i);
  range.setEnd(start, i + (start.data.codePointAt(i) > 0xffff ? 2 : 1));
  const visible = [...range.getClientRects()].some(rect =>
    rect.width > 0 && rect.height > 0 &&
    Math.min(rect.right + box.left, box.right, clip.right, innerWidth) >
      Math.max(rect.left + box.left, box.left, clip.left, 0) &&
    Math.min(rect.bottom + box.top, box.bottom, clip.bottom, innerHeight) >
      Math.max(rect.top + box.top, box.top, clip.top, 0));
  return visible ? {
    rawStart, text: node.textContent.slice(0, 200), offset: loc.txtOffset ?? null,
    contentHash: loc.txtContentHash, totalLength: loc.txtTotalLength,
    normalizeVersion: loc.txtNormalizeVersion,
  } : null;
}

function invoke(channel, ...args) {
  return window.electronAPI.invoke(channel, ...args);
}

function sync(command) {
  const reply = window.electronAPI.txtProgress.sync(command);
  if (!reply.ok) throw new Error(reply.message);
  return reply.value;
}

function assertClosed(trace, queue) {
  const { expected, baseline, mark, reply, releasedAt, destroyedAt, crashed, faults } = trace;
  assert.equal(crashed, false, 'a renderer crash is not a successful close');
  assert.ok(releasedAt !== null && mark?.saved && mark.at >= releasedAt,
    'the original main mark must complete after release');
  assert.ok(reply?.ok === true && reply.at >= mark.at && destroyedAt >= reply.at,
    'the real matching positive ACK must follow the durable mark and precede destruction');
  assert.equal(faults.length, 0);
  assert.deepEqual(queue, mark.saved, 'the Electron Store queue on disk must match the actual owner reply');
  assert.equal(queue.bookKey, bookKey);
  assert.equal(queue.localOffset, expected.offset);
  assert.equal(queue.localSeq, baseline.localSeq + 1);
  assert.equal(queue.contentHash, expected.contentHash);
  assert.equal(queue.normalizeVersion, expected.normalizeVersion);
  assert.equal(queue.totalLength, expected.totalLength);
  assert.equal(queue.dirty, true);
  assert.equal(queue.inFlight, null);
}

function electronEntry() {
  const { app, BrowserWindow, WebContentsView, ipcMain, session, webContents } = require('electron');
  const run = fs.realpathSync(process.env.V7_OWNER_CLOSE_RUN);
  const kind = process.env.V7_OWNER_CLOSE_KIND;
  assert.ok(Object.hasOwn(channels, kind) && samePath(path.dirname(run), runRoot) &&
    /^owner-close-/u.test(path.basename(run)), 'must launch via the isolated Node probe');
  const dirs = paths(run, kind);
  assert.ok(samePath(app.commandLine.getSwitchValue('user-data-dir'), dirs.profile));
  assert.ok(samePath(fs.realpathSync(dirs.profile), dirs.profile));
  app.setPath('userData', dirs.profile);
  app.setPath('sessionData', dirs.profile);
  // Do not register the dev Electron binary in the Windows user's protocol registry.
  app.setAsDefaultProtocolClient = () => false;
  // main.js interprets file arguments as books; the bootstrap is not a book.
  process.argv.splice(1, process.argv.length - 1, root);
  // Playwright's main-process inspector evaluates require('electron') in the default context.
  globalThis.require = require;

  let blockedTxt = 0;
  app.once('ready', () => {
    session.defaultSession.webRequest.onBeforeRequest((request, respond) => {
      const cancel = /^(?:https?|wss?):/u.test(request.url);
      if (cancel && request.url.startsWith(`${endpoint}/v1/txt/`)) blockedTxt++;
      respond({ cancel });
    });
    evidence(run, kind, 'OFFLINE', { boundary: 'Electron defaultSession.webRequest cancels HTTP(S)/WS(S) before network; no service or device contacted' });
  });

  const Store = require('electron-store');
  const [beforeChannel, ackChannel] = channels[kind];
  let trial;
  let forwarding;
  const register = ipcMain.handle;
  ipcMain.handle = function (channel, handler) {
    if (channel !== 'txt-progress-command') return register.call(this, channel, handler);
    return register.call(this, channel, async (event, command) => {
      const active = trial;
      if (!active || active.id !== event.sender.id || command?.action !== 'mark' ||
          command.input?.bookKey !== bookKey) return handler(event, command);
      const { input, capture } = command;
      const mark = { input, capture, enteredAt: performance.now() };
      active.marks.push(mark);
      active.enter(mark);
      // Hold BEFORE invoking the real main handler: neither owner memory nor disk has the turn yet.
      await active.permission;
      const scope = { active, input };
      forwarding = scope;
      try {
        mark.saved = await handler(event, command);
        return mark.saved;
      } catch (error) {
        mark.error = error.message;
        throw error;
      } finally {
        if (forwarding === scope) forwarding = undefined;
        mark.at = performance.now();
      }
    });
  };
  const storeSet = Store.prototype.set;
  Store.prototype.set = function (key, value) {
    const scope = forwarding;
    if (scope?.active.fail && key === storeKey && samePath(this.path, path.join(dirs.profile, 'config.json'))) {
      const candidate = queueEntry(value, dirs.library);
      if (candidate?.localOffset === scope.input.offset && candidate.contentHash === scope.input.contentHash) {
        // Simulated EIO at electron-store's write API, NOT an OS failure or a fake ACK.
        scope.active.faults.push({ at: performance.now(), offset: candidate.localOffset, code: 'EIO' });
        throw Object.assign(new Error(faultMessage), { code: 'EIO' });
      }
    }
    return storeSet.call(this, key, value);
  };
  ipcMain.on(ackChannel, (event, reply) => {
    if (trial) trial.acks.push({ sender: event.sender.id, nonce: reply?.nonce, ok: reply?.ok, at: performance.now() });
  });

  const evalIn = (wc, fn, ...args) => wc.executeJavaScript(`(${fn})(${args.map(arg => JSON.stringify(arg)).join(',')})`);
  const manager = () => {
    const win = BrowserWindow.getAllWindows().find(window => window.webContents.getURL().startsWith(`${appPage}#/manager`));
    assert.ok(win, 'real manager window not found');
    return win;
  };
  const queueFromOwner = () => evalIn(manager().webContents, sync, { action: 'state', bookKey });
  const getReader = id => {
    const wc = webContents.fromId(id);
    assert.ok(wc && !wc.isDestroyed() && wc.getURL() === readerUrl, 'live fixture reader not found');
    return wc;
  };
  const readVisible = async wc => {
    const sample = await evalIn(wc, visibleAnchor);
    if (!sample) return null;
    const { text, ...position } = sample;
    return { ...position, textHash: createHash('sha256').update(text).digest('hex') };
  };
  const readers = () => webContents.getAllWebContents().filter(wc => wc.getURL() === readerUrl);
  async function findReader(except, winCount) {
    const wc = await until('new real reader WebContents', () => readers().find(wc => wc.id !== except));
    if (kind === 'tab') {
      assert.ok(manager().contentView.children.some(view => view instanceof WebContentsView && view.webContents === wc),
        'tab must actually be an attached WebContentsView');
      assert.equal(BrowserWindow.getAllWindows().length, winCount, 'new-tab must not open a BrowserWindow');
    } else {
      const win = BrowserWindow.fromWebContents(wc);
      assert.ok(win && win !== manager(), 'reader must have a separate BrowserWindow');
    }
    await until('fixture rendition ready', () => evalIn(wc, () =>
      !!window.__yueduTxtDebug && document.title.endsWith(' - Koodo Reader') &&
      !!document.querySelector('#page-area iframe')?.contentDocument?.querySelector('[data-kookit-raw-start]')));
    assert.equal(await evalIn(wc, sync, { action: 'role' }), 'reader', 'main must register the TXT owner scope');
    return wc.id;
  }

  const describe = active => ({
    action: active.action, expected: active.expected, baseline: active.baseline,
    mark: active.marks.findLast(mark => mark.saved), marks: active.marks,
    reply: active.acks.find(ack => ack.sender === active.id && ack.nonce === active.nonce),
    closeAt: active.closeAt, releasedAt: active.releasedAt, destroyedAt: active.destroyedAt,
    windowClosedAt: active.windowClosedAt, crashed: active.crashed,
    faults: active.faults, nonce: active.nonce, readerId: active.id, acks: active.acks,
    closeAfterMarkMs: active.closeAt - active.marks[0].enteredAt, blockedTxt,
  });

  globalThis.__v7OwnerClose = {
    async open() {
      assert.equal(readers().length, 0, 'open requires no existing fixture reader');
      const winCount = BrowserWindow.getAllWindows().length;
      await evalIn(manager().webContents, invoke, kind === 'tab' ? 'new-tab' : 'open-book', {
        url: readerUrl, storagePath: dirs.library, bookPath: path.join(dirs.library, 'book', `${bookKey}.txt`),
        isMergeWord: 'no', isPreventSleep: 'no',
      });
      return findReader(null, winCount);
    },
    queue: queueFromOwner,
    async warm(id) {
      const wc = getReader(id);
      await delay(startupSettleMs);
      await evalIn(wc, () => window.__yueduTxtDebug.nextPage());
      await until('real initial canonical mark and visible anchor', async () => {
        const loc = await readVisible(wc);
        const queue = diskQueue(dirs);
        return loc && queue?.dirty && loc.offset === queue.localOffset && loc.contentHash === queue.contentHash;
      });
      await delay(125); // Allow the rendition's initial 100 ms record lock to clear.
    },
    async visible(id, expected, queue) {
      const wc = getReader(id);
      await delay(startupSettleMs);
      const result = await until('offline canonical anchor rendered in viewport', async () => {
        const loc = await readVisible(wc);
        return loc && Object.entries(expected).every(([key, value]) => loc[key] === value) && loc;
      });
      const fromReader = await evalIn(wc, () => window.__yueduTxtDebug.getSyncState());
      assert.deepEqual(fromReader, queue, 'reopened reader must see the durable owner queue');
      assert.deepEqual(diskQueue(dirs), queue, 'reopen must not change the durable queue');
      evidence(run, kind, 'VISIBLE_REOPEN', { readerId: id, position: result, queue, blockedTxt });
    },
    async holdClose(id, action, fail = false, unrelated = false) {
      assert.equal(trial, undefined, 'previous measurement still active');
      const wc = getReader(id);
      const before = await readVisible(wc);
      assert.ok(before, 'a real visible baseline is required before nextPage');
      const baseline = diskQueue(dirs);
      assert.ok(baseline?.dirty);
      assert.deepEqual(await queueFromOwner(), baseline);
      await evalIn(wc, channel => {
        window.__v7CloseRequest = null;
        window.electronAPI.once(channel, request => { window.__v7CloseRequest = request; });
      }, beforeChannel);
      const active = trial = { id, action, fail, baseline, marks: [], acks: [], faults: [], releasedAt: null, crashed: false };
      const win = kind === 'window' ? BrowserWindow.fromWebContents(wc) : null;
      if (win) active.windowClosed = new Promise(resolve => win.once('closed', () => {
        active.windowClosedAt = performance.now();
        resolve();
      }));
      active.permission = new Promise(resolve => { active.release = resolve; });
      const entered = new Promise(resolve => { active.enter = resolve; });
      active.destroyed = new Promise(resolve => wc.once('destroyed', () => {
        active.destroyedAt = performance.now();
        if (action === 'quit') evidence(run, kind, 'QUIT_READER_DESTROYED', { trace: describe(active) });
        resolve();
      }));
      wc.once('render-process-gone', () => { active.crashed = true; });
      const turning = evalIn(wc, () => window.__yueduTxtDebug.nextPage());
      const mark = await bounded('nextPage must produce a real mark IPC',
        Promise.race([entered, turning.then(() => entered)]), readyMs);
      active.closeAt = performance.now();
      // No wait for txtOffset, queue advancement, or a timer before asking Electron to close.
      if (action === 'native') win.close();
      else if (action === 'quit') app.quit();
      else active.invocation = evalIn(wc, invoke, action).then(
        value => ({ value, at: performance.now() }), error => ({ error: error.message }));

      const request = await until('real close request reaches reader while mark is held', async () => {
        assert.ok(!wc.isDestroyed() && !active.crashed, 'reader closed before the held mark could finish');
        return evalIn(wc, () => window.__v7CloseRequest);
      }, 1800);
      assert.ok(typeof request.nonce === 'string' && request.nonce.length > 0);
      active.nonce = request.nonce;
      const turned = await readVisible(wc);
      assert.ok(turned && turned.rawStart > before.rawStart && turned.textHash !== before.textHash,
        'nextPage must advance the visible source anchor');
      const { offset, contentHash, normalizeVersion, totalLength } = mark.input;
      assert.ok(offset > baseline.localOffset && contentHash === baseline.contentHash);
      active.expected = { offset, contentHash, normalizeVersion, totalLength, rawStart: turned.rawStart, textHash: turned.textHash };

      if (unrelated) {
        const stale = randomUUID();
        const send = (channel, nonce) => window.electronAPI.send(channel, { nonce, ok: true });
        const managerContents = manager().webContents;
        await evalIn(managerContents, send, ackChannel, request.nonce); // correct nonce, unrelated WebContents
        await evalIn(wc, send, ackChannel, stale); // correct WebContents, wrong nonce
        await until('both unrelated ACKs received by real ipcMain', () =>
          active.acks.some(ack => ack.sender === managerContents.id && ack.nonce === request.nonce && ack.ok) &&
          active.acks.some(ack => ack.sender === id && ack.nonce === stale && ack.ok), 1000);
      }
      // Leave the gate closed briefly so even an erroneous asynchronous native close would be observable.
      await delay(150);
      assert.ok(!wc.isDestroyed() && !active.crashed && (!win || !win.isDestroyed()),
        unrelated ? 'an unrelated ACK closed the reader' : 'reader closed with a mark still pending');
      assert.ok(!active.acks.some(ack => ack.sender === id && ack.nonce === request.nonce),
        'the renderer must not ACK the close while the current real mark is pending');
      if (action === 'switch-moyu') assert.equal(BrowserWindow.getAllWindows().length, 2, 'replacement started before the mark committed');
      assert.deepEqual(diskQueue(dirs), baseline, 'the turn must not already be durable while the handler is held');
      assert.deepEqual(await queueFromOwner(), baseline, 'main memory must not advance before the handler either');
      evidence(run, kind, 'CLOSE_WHILE_MARK_PENDING', {
        boundary: 'ipcMain.handle(txt-progress-command): before forwarding the rendition mark to the original handler',
        before, turned, ...describe(active),
      });
    },
    release() {
      const active = trial;
      assert.ok(active && active.releasedAt === null);
      getReader(active.id);
      assert.ok(!active.crashed && active.destroyedAt === undefined);
      assert.ok(!active.acks.some(ack => ack.sender === active.id && ack.nonce === active.nonce), 'premature ACK before release');
      active.releasedAt = performance.now();
      active.release();
    },
    async finish() {
      const active = trial;
      if (!active.fail) {
        await bounded('reader destroyed after positive ACK', Promise.all([active.destroyed, active.windowClosed]), 6000);
        const trace = describe(active);
        const queue = diskQueue(dirs);
        assertClosed(trace, queue);
        assert.deepEqual(await queueFromOwner(), queue);
        if (kind === 'tab') {
          assert.ok(!manager().contentView.children.some(view => view instanceof WebContentsView), 'closed tab still attached');
        } else {
          assert.ok(trace.windowClosedAt >= trace.reply.at, 'native window must close after the matching ACK');
        }
        evidence(run, kind, 'CLOSED', { trace, queue });
        trial = undefined;
        return { expected: active.expected, queue };
      }
      const result = await bounded('negative close IPC result', active.invocation, 4000);
      assert.equal(result.value, false, 'a failed write must cancel the close, not destroy the caller');
      const trace = describe(active);
      assert.equal(trace.faults.length, 1, 'the actual owner mark must attempt the targeted electron-store write');
      const [fault] = trace.faults;
      const failure = trace.marks.find(mark => mark.error === faultMessage);
      assert.equal(fault.offset, trace.expected.offset);
      assert.ok(trace.reply?.ok === false && fault.at >= trace.releasedAt && failure?.at >= fault.at &&
        trace.reply.at >= failure.at && result.at >= trace.reply.at && trace.reply.at - trace.closeAt < 3000,
        'a real matching negative ACK after Store.set rejects the mark must cancel the close before its timeout');
      const wc = getReader(active.id);
      const live = await readVisible(wc);
      assert.ok(!trace.crashed && trace.destroyedAt === undefined && trace.windowClosedAt === undefined && live &&
        live.rawStart === trace.expected.rawStart && live.textHash === trace.expected.textHash,
        'the failed close must leave the reader alive at the newly visible page');
      if (kind === 'tab') assert.ok(manager().contentView.children.some(view => view instanceof WebContentsView && view.webContents === wc),
        'the tab must still be attached after cancellation');
      assert.deepEqual(diskQueue(dirs), active.baseline, 'failed write must leave the old durable queue untouched');
      assert.deepEqual(await queueFromOwner(), active.baseline, 'failed write must not publish the candidate in memory');
      evidence(run, kind, 'CLOSE_CANCELED', {
        boundary: `simulated EIO from electron-store.set(${JSON.stringify(storeKey)}, candidate) before the isolated config.json write`,
        trace, result,
      });
      trial = undefined;
    },
    replacement: oldId => findReader(oldId),
  };

  require(path.join(root, 'main.js'));
  ipcMain.handle = register;
}

async function runProbe() {
  assert.equal(process.platform, 'win32', 'This is the Windows V7 acceptance probe');
  for (const file of ['build/index.html', 'build/main/txtProgressSync.js']) {
    assert.ok(fs.existsSync(path.join(root, file)), `${file} is required (build separately after wiring approval)`);
  }
  const { _electron } = await import('playwright');
  fixturePath();
  fs.mkdirSync(runRoot, { recursive: true });
  const run = fs.mkdtempSync(path.join(runRoot, 'owner-close-'));
  console.log(`V7 owner-close evidence: ${evidencePath(run)}`);
  let app;
  let electronPid;
  let kind;
  const call = (method, ...args) => bounded(method,
    app.evaluate((_, [method, args]) => globalThis.__v7OwnerClose[method](...args), [method, args]), readyMs + 10_000);

  async function launch(dirs, fresh) {
    const env = { ...process.env, ELECTRON_IS_DEV: '0', V7_OWNER_CLOSE_RUN: run, V7_OWNER_CLOSE_KIND: kind };
    delete env.ELECTRON_RUN_AS_NODE;
    app = await _electron.launch({
      executablePath: require('electron'), cwd: root, env, timeout: readyMs, artifactsDir: path.dirname(dirs.profile),
      args: [`--user-data-dir=${dirs.profile}`, '--disable-background-networking', '--no-proxy-server', script],
    });
    const actual = await app.evaluate(({ app }) => ({ profile: app.getPath('userData'), session: app.getPath('sessionData'), pid: process.pid }));
    assert.ok(samePath(actual.profile, dirs.profile) && samePath(actual.session, dirs.profile));
    electronPid = actual.pid;
    const main = await app.firstWindow({ timeout: readyMs });
    await main.waitForURL(url => fresh ? url.href.split('#')[0] === appPage : url.href.startsWith(`${appPage}#`),
      { timeout: readyMs, waitUntil: 'domcontentloaded' });
    if (fresh) {
      await main.evaluate(({ library, tab }) => {
        localStorage.setItem('storageLocation', library);
        localStorage.setItem('deletedBooks', '[]');
        localStorage.setItem('readerConfig', JSON.stringify({
          txtSyncEnabled: 'yes', localTxtSync: 'no', isDisableUpdate: 'yes',
          isOpenInMain: tab ? 'yes' : 'no', readerMode: 'single', animation: 'none',
        }));
        location.hash = '#/manager/home';
      }, { library: dirs.library, tab: kind === 'tab' });
      await main.reload({ waitUntil: 'domcontentloaded' });
    }
    await main.waitForSelector('.book-item-cover', { timeout: readyMs });
    assert.equal(await main.evaluate(() => localStorage.getItem('storageLocation')), dirs.library);
    assert.equal(await main.evaluate(sync, { action: 'role' }), 'manager');
    if (fresh) await main.evaluate(sync, {
      action: 'configure', config: { baseUrl: endpoint, token: 'v7-fixture-only', deviceId: 'v7-owner-close-test' },
    });
    const config = await main.evaluate(sync, { action: 'config' });
    assert.equal(config?.baseUrl, endpoint, 'synthetic offline service config must survive restart');
    return main;
  }

  async function quit(releaseHeldMark = false) {
    const child = app.process();
    const closed = app.waitForEvent('close', { timeout: 15_000 });
    // The inspector reply may be lost to shutdown. Require a normal process exit
    // and, for the measured quit, separately require the matching ACK/destruction trace.
    const request = releaseHeldMark ? call('release') : app.evaluate(({ app }) => { app.quit(); });
    void request.catch(() => {});
    await closed;
    assert.equal(child.exitCode, 0, 'Electron must quit normally');
    app = undefined;
    return electronPid;
  }

  async function proveReopen(dirs, receipt) {
    assert.deepEqual(diskQueue(dirs), receipt.queue, 'queue must survive complete Electron exit');
    const main = await launch(dirs, false);
    assert.deepEqual(await call('queue'), receipt.queue, 'cold main must recover the queue before opening any reader');
    const persisted = await main.evaluate(key => {
      const loc = JSON.parse(localStorage.getItem('recordLocation') || '{}')[key];
      return loc && {
        offset: loc.txtOffset, rawStart: loc.txtRawStart, contentHash: loc.txtContentHash,
        totalLength: loc.txtTotalLength, normalizeVersion: loc.txtNormalizeVersion,
      };
    }, bookKey);
    const { textHash, ...canonical } = receipt.expected;
    assert.deepEqual(persisted, canonical, 'cold renderer must retain the canonical position before rendering the book');
    evidence(run, kind, 'COLD_READBACK', { electronPid, position: persisted, queue: receipt.queue });
    const reader = await call('open');
    await call('visible', reader, receipt.expected, receipt.queue);
    return reader;
  }

  try {
    for (kind of Object.keys(channels)) {
      const dirs = paths(run, kind);
      fs.mkdirSync(dirs.profile, { recursive: true });
      for (const relative of [path.join('config', 'books.db'), path.join('book', `${bookKey}.txt`)]) {
        const source = path.join(fixturePath(), 'library', relative);
        assert.ok(fs.lstatSync(source).isFile() && samePath(fs.realpathSync(source), source), 'expected a plain V7 fixture file');
        const target = path.join(dirs.library, relative);
        fs.mkdirSync(path.dirname(target), { recursive: true });
        fs.copyFileSync(source, target, fs.constants.COPYFILE_EXCL);
      }
      await launch(dirs, true);
      let reader = await call('open');
      await call('warm', reader);
      await call('holdClose', reader, kind === 'tab' ? 'exit-tab' : 'reader-window-close', true);
      await call('release');
      await call('finish');
      // Recover by turning another real page in the same surviving reader, not by replaying a synthetic mark.
      await call('holdClose', reader, kind === 'tab' ? 'exit-tab' : 'native', false, true);
      await call('release');
      const receipt = await call('finish');
      await quit();
      reader = await proveReopen(dirs, receipt);

      if (kind === 'window') {
        await call('holdClose', reader, 'switch-moyu');
        await call('release');
        const replacement = await call('finish');
        const next = await call('replacement', reader);
        assert.notEqual(next, reader);
        await call('visible', next, replacement.expected, replacement.queue);
      } else {
        await call('holdClose', reader, 'quit');
        const pid = await quit(true);
        const row = fs.readFileSync(evidencePath(run), 'utf8').trimEnd().split('\n').map(JSON.parse)
          .findLast(row => row.pid === pid && row.kind === kind && row.event === 'QUIT_READER_DESTROYED');
        assert.ok(row, 'app quit must destroy the tab after its real close handshake');
        const queue = diskQueue(dirs);
        assertClosed(row.trace, queue);
        await proveReopen(dirs, { expected: row.trace.expected, queue });
      }
      await quit();
      evidence(run, kind, 'PASS', { scenarios: kind === 'window' ? 'native close, canceled close, cold reopen, replacement' : 'embedded close, canceled close, cold reopen, app quit' });
      fs.copyFileSync(evidencePath(run), path.join(evidenceDir, `${kind}-events.jsonl`));
      fs.rmSync(run, { recursive: true, force: true });
      console.log(`PASS ${kind}`);
    }
  } catch (error) {
    evidence(run, kind, 'FAIL', { error: error.stack });
    throw error;
  } finally {
    const child = app?.process();
    if (child && child.exitCode === null) {
      // Failure cleanup only: never use a forced exit as evidence of a close.
      const closed = app.waitForEvent('close', { timeout: 5000 });
      await Promise.allSettled([closed, bounded('cleanup', app.evaluate(({ app }) => { app.exit(1); }), 5000)]);
      if (child.exitCode === null) child.kill();
    }
    if (!process.exitCode) fs.rmSync(run, { recursive: true, force: true });
  }
}

export async function main(options = {}) {
  evidenceDir = options.evidenceDir ?? process.env.VERIFY_EVIDENCE_DIR ?? path.join(runRoot, 'evidence');
  fs.mkdirSync(evidenceDir, { recursive: true });
  await runProbe();
}

if (process.type === 'browser') {
  electronEntry();
} else if (process.argv[1] && path.resolve(process.argv[1]) === script) {
  main().then(() => {
    if (process.exitCode) process.exit(1);
  }).catch(error => {
    console.error(error);
    process.exitCode = 1;
  });
}

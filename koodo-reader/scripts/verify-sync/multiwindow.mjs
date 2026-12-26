import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import http from 'node:http';
import os from 'node:os';
import { fileURLToPath } from 'node:url';
import { createRequire } from 'node:module';
import { _electron } from 'playwright';
import serverModule from '../txtSyncServer.js';

const require = createRequire(import.meta.url);
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');

const fixture = path.resolve(root, '..', 'test-artifacts', 'fixtures', 'tmp-v7-live-OeIOny');
export async function runMultiwindow(options = {}) {
const packaged = options.exe || process.env.V7_PACKAGED_EXE;
const runRoot = path.join(os.tmpdir(), 'yuedu-sync-verify');
fs.mkdirSync(runRoot, { recursive: true });
const runDir = fs.mkdtempSync(path.join(runRoot, 'multiwindow-'));
const library = path.join(runDir, 'library');
const profile = path.join(runDir, 'profile');
fs.cpSync(path.join(fixture, 'library'), library, { recursive: true });
const logFile = path.join(runDir, 'multiwindow.log');
const log = (name, value) => {
  const line = `${new Date().toISOString()} ${name} ${JSON.stringify(value)}`;
  console.log(line);
  fs.appendFileSync(logFile, line + '\n');
};

const evidenceDir = options.evidenceDir ?? process.env.VERIFY_EVIDENCE_DIR;
if (evidenceDir) fs.mkdirSync(evidenceDir, { recursive: true });
const upstream = serverModule.createTxtSyncServer({
  filePath: path.join(runDir, 'progress.json'), host: '127.0.0.1', port: 0, token: 'probe',
});
const info = await upstream.start();
let active = 0;
let peak = 0;
let measuring = false;
const activeByMethod = { GET: 0, PUT: 0 };
const peakByMethod = { GET: 0, PUT: 0 };
const requests = [];
const proxy = http.createServer((req, res) => {
  const counted = measuring && ['GET', 'PUT'].includes(req.method) && req.url.startsWith('/v1/txt/');
  if (counted) {
    active++;
    peak = Math.max(peak, active);
    peakByMethod[req.method] = Math.max(peakByMethod[req.method], ++activeByMethod[req.method]);
    requests.push({ method: req.method, time: Date.now(), active });
  }
  const done = () => {
    if (counted) { active--; activeByMethod[req.method]--; }
  };
  const chunks = [];
  req.on('data', chunk => chunks.push(chunk));
  req.on('end', () => setTimeout(() => {
    const forward = http.request({ host: '127.0.0.1', port: info.port, path: req.url, method: req.method, headers: req.headers }, received => {
      res.writeHead(received.statusCode, received.headers);
      received.pipe(res);
      received.on('end', done);
    });
    forward.on('error', error => { done(); res.writeHead(502); res.end(String(error)); });
    forward.end(Buffer.concat(chunks));
  }, counted ? 300 : 0));
});
await new Promise(resolve => proxy.listen(0, '127.0.0.1', resolve));
const baseUrl = `http://127.0.0.1:${proxy.address().port}`;
let app;
try {
  app = await _electron.launch({
    executablePath: packaged ? path.resolve(packaged) : require('electron'),
    args: [...(packaged ? [] : [root]), `--user-data-dir=${profile}`, '--no-sandbox'],
    env: { ...process.env, ELECTRON_IS_DEV: '0' }, timeout: 90000,
  });
  const context = app.context();
  await context.route('**/*', route => {
    const url = route.request().url();
    if (url.startsWith('file:') || url.startsWith(baseUrl) || !/^https?:/.test(url)) return route.continue();
    return route.abort();
  });
  let main = app.windows()[0];
  await main.waitForLoadState('domcontentloaded');
  await main.evaluate(location => {
    localStorage.setItem('storageLocation', location);
    localStorage.setItem('deletedBooks', '[]');
    localStorage.setItem('readerConfig', JSON.stringify({ txtSyncEnabled: 'no', localTxtSync: 'no', lang: 'zhCN', isDisableUpdate: 'yes' }));
    for (const key of Object.keys(localStorage)) if (key.startsWith('yuedu.txtSync.')) localStorage.removeItem(key);
    window.location.hash = '#/manager/home';
  }, library);
  await main.reload({ waitUntil: 'domcontentloaded' });
  await main.waitForSelector('.book-item-cover', { timeout: 90000 });
  log('MAIN_READY', { url: main.url(), cards: await main.locator('.book-item-cover').count() });
  await main.locator('.icon-setting.setting-icon').click();
  await main.locator('.setting-dialog-sidebar-item').filter({ hasText: /^阅读进度$/ }).click();
  await main.getByText('开启', { exact: true }).click();
  await main.locator('.setting-close-container').click();
  const url = main.url().split('#')[0] + '#/txt/1798042265411?title=V7-probe&file=1798042265411';
  const open = async () => {
    const previous = new Set(app.windows());
    await main.evaluate(config => window.electronAPI.invoke('open-book', config), { url, storagePath: library, isMergeWord: 'no' });
    const reader = await app.waitForEvent('window', { predicate: win => !previous.has(win), timeout: 30000 }).catch(() => app.windows().find(win => !previous.has(win)));
    assert.ok(reader, 'reader window must open');
    await reader.waitForFunction(() => !!window.__yueduTxtDebug?.getSyncState(), null, { timeout: 90000 });
    return reader;
  };
  const first = await open();
  const second = await open();
  log('WINDOWS_READY', { count: app.windows().length, readerUrls: [first.url(), second.url()] });
  await main.evaluate(config => {
    const result = window.electronAPI.txtProgress.sync({ action: 'configure', config });
    if (!result.ok) throw new Error(result.message);
  }, { baseUrl, token: 'probe', deviceId: 'pc' });
  const beforeTurn = await first.evaluate(() => window.__yueduTxtDebug.getSyncState());
  await first.evaluate(() => window.__yueduTxtDebug.nextPage());
  await first.waitForFunction(previous => {
    const state = window.__yueduTxtDebug.getSyncState();
    return state?.dirty && state.localOffset > previous;
  }, beforeTurn.localOffset);
  const startState = await first.evaluate(() => window.__yueduTxtDebug.getSyncState());
  log('START_STATE', startState);
  const exclusive = path.join(library, 'existing.cleaned.txt');
  if (!fs.existsSync(exclusive)) fs.writeFileSync(exclusive, 'ORIGINAL', { flag: 'wx' });
  assert.equal(fs.readFileSync(exclusive, 'utf8'), 'ORIGINAL', 'previous test fixture must remain unchanged');
  const bridge = await main.evaluate(filePath => {
    try { window.electronAPI.fs.writeFileSync(filePath, new TextEncoder().encode('REPLACEMENT'), { flag: 'wx' }); return 'overwritten'; }
    catch (error) { return { code: error.code, message: error.message }; }
  }, exclusive);
  log('EXCLUSIVE_BRIDGE', { result: bridge, unchanged: fs.readFileSync(exclusive, 'utf8') === 'ORIGINAL' });
  assert.equal(fs.readFileSync(exclusive, 'utf8'), 'ORIGINAL', 'Electron file bridge must preserve wx');
  await main.locator('.icon-setting.setting-icon').click();
  await main.locator('.setting-dialog-sidebar-item').filter({ hasText: /^阅读进度$/ }).click();
  measuring = true;
  const results = await Promise.all([
    first.evaluate(() => window.__yueduTxtDebug.syncBook()),
    second.evaluate(() => window.__yueduTxtDebug.syncBook()),
    main.getByText('上传待传进度', { exact: true }).click(),
  ]);
  await main.waitForFunction(() => document.querySelector('.setting-dialog-info')?.textContent?.includes('检查 1'), null, { timeout: 15000 });
  measuring = false;
  const finalState = await first.evaluate(() => window.__yueduTxtDebug.getSyncState());
  const response = await fetch(`http://127.0.0.1:${info.port}/v1/txt/${startState.normalizeVersion}/${startState.contentHash}`, {
    headers: { Authorization: 'Bearer probe' },
  });
  const record = await response.json();
  log('REQUESTS', { peak, peakByMethod, requests, results, summary: await main.locator('.setting-dialog-info').innerText() });
  log('FINAL_STATE', finalState);
  log('SERVICE_RECORD', record);
  assert.equal(peak, 1, 'main window and two reader windows must share one sync writer');
  assert.deepEqual(peakByMethod, { GET: 1, PUT: 1 });
  assert.equal(requests.filter(({ method }) => method === 'PUT').length, 1);
  assert.equal(response.status, 200);
  assert.equal(record.offset, startState.localOffset);
  assert.equal(record.revision, 1);
  assert.equal(finalState.baseOffset, record.offset);
  assert.equal(finalState.baseRevision, record.revision);
  assert.equal(finalState.dirty, false);
  log('VERDICT', { sameBookMaxConcurrent: peak, peakByMethod, requests: requests.length, exclusiveCreatePreserved: true });
  if (evidenceDir) fs.copyFileSync(logFile, path.join(evidenceDir, 'multiwindow.log'));
} catch (error) {
  log('FAILURE', { message: error.message, stack: error.stack });
  process.exitCode = 1;
} finally {
  if (app) {
    await app.evaluate(({ BrowserWindow }) => { for (const win of BrowserWindow.getAllWindows()) win.destroy(); }).catch(() => {});
    await app.close().catch(() => {});
  }
  await new Promise(resolve => proxy.close(resolve));
  await upstream.stop();
  if (!process.exitCode) fs.rmSync(runDir, { recursive: true, force: true });
}

}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  await runMultiwindow({ evidenceDir: process.env.VERIFY_EVIDENCE_DIR });
  if (process.exitCode) process.exit(process.exitCode);
}

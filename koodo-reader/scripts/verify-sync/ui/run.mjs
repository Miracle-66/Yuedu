// Browser settings/delete checks. Starts its own Vite server and Edge/Chrome; no external setup.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';
import { createServer } from 'vite';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..');

function findBrowser() {
  if (process.env.CHROME_BIN && fs.existsSync(process.env.CHROME_BIN)) return process.env.CHROME_BIN;
  for (const candidate of [
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
    'C:/Program Files/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
  ]) {
    if (fs.existsSync(candidate)) return candidate;
  }
  return undefined;
}

export async function runUiChecks(options = {}) {
  const evidenceDir = options.evidenceDir ?? process.env.VERIFY_EVIDENCE_DIR ?? null;
  if (evidenceDir) fs.mkdirSync(evidenceDir, { recursive: true });
  const server = await createServer({
    configFile: path.join(root, 'vite.config.mts'),
    root,
    server: { host: '127.0.0.1', port: 0, strictPort: false },
    optimizeDeps: { entries: ['scripts/verify-sync/ui/audit.html'] },
    logLevel: 'error',
  });
  await server.listen();
  const base = `http://127.0.0.1:${server.httpServer.address().port}`;
  const auditUrl = `${base}/scripts/verify-sync/ui/audit.html`;
  const browser = await chromium.launch({ executablePath: findBrowser(), args: ['--no-sandbox'] });
  const ua = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Electron/35.0.0 Safari/537.36';
  const guard = async page => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', route => route.request().url().startsWith(base) ? route.continue() : route.abort());
    return errors;
  };
  try {
    // 1. Six settings groups and submenu toggles.
    {
      const page = await browser.newPage({ viewport: { width: 1080, height: 740 }, locale: 'zh-CN', userAgent: ua });
      const errors = await guard(page);
      page.setDefaultTimeout(8000);
      await page.goto(auditUrl);
      const tabs = page.locator('.setting-dialog-sidebar-item');
      await tabs.first().waitFor();
      assert.deepEqual(await tabs.allInnerTexts(), ['通用', '阅读与排版', '书库管理', '阅读进度', '局域网传书', '高级']);
      const area = page.locator('.setting-dialog-info');
      for (let i = 0; i < 6; i++) {
        await tabs.nth(i).click();
        await page.waitForTimeout(150);
        const body = await area.innerText();
        if (i === 3) {
          assert.match(body, /检查差异/);
          assert.doesNotMatch(body, /KOReader|配对码|净化书库/);
          await page.evaluate(() => localStorage.setItem('yuedu.txtSync.config', JSON.stringify({ baseUrl: 'https://example.invalid', deviceId: 'other', token: 'demo' })));
          await area.getByText('检查差异', { exact: true }).click();
          await area.getByText(/1 本 TXT 尚无进度索引/).waitFor();
        }
        if (i === 4) {
          assert.doesNotMatch(body, /检查差异|KOReader/);
          assert.match(body, /局域网传书/);
        }
        if (evidenceDir) await page.locator('.setting-dialog-container').screenshot({ path: path.join(evidenceDir, `settings-${i}.png`) });
        for (const b of await area.locator('button[aria-pressed]').all()) {
          await b.click();
          await page.waitForTimeout(90);
          assert.equal(await b.getAttribute('aria-pressed'), 'true');
          assert.equal(await page.locator('.setting-dialog-sidebar-item.active').innerText(), await tabs.nth(i).innerText());
        }
      }
      assert.deepEqual(errors, []);
      console.log('PASS ui settings: six groups, progress unindexed fixture, no page errors');
      await page.close();
    }

    // 2. Unrelated-page isolation, portable config, DB-failure delete safety.
    {
      const page = await browser.newPage({ userAgent: ua });
      const errors = await guard(page);
      page.setDefaultTimeout(8000);
      await page.goto(auditUrl);
      await page.locator('.setting-dialog-container').waitFor();
      const initialCalls = await page.evaluate(() => window.calls);
      assert.equal(initialCalls.filter(([channel]) => ['txt-sync-service-status', 'lan-transfer-status', 'get-cache-size'].includes(channel)).length, 0);
      await page.locator('.setting-dialog-sidebar-item').filter({ hasText: /^书库管理$/ }).click();
      assert.equal((await page.evaluate(() => window.calls)).filter(([channel]) => ['txt-sync-service-status', 'lan-transfer-status', 'get-cache-size'].includes(channel)).length, 0);
      await page.locator('.setting-dialog-sidebar-item').filter({ hasText: /^阅读进度$/ }).click();
      await page.getByRole('button', { name: '本机托管', exact: true }).click();
      await page.waitForFunction(() => window.calls.some(([channel]) => channel === 'txt-sync-service-status'));
      await page.locator('.setting-dialog-sidebar-item').filter({ hasText: /^局域网传书$/ }).click();
      await page.waitForFunction(() => window.calls.some(([channel]) => channel === 'lan-transfer-status'));
      assert.equal((await page.evaluate(() => window.calls)).filter(([channel]) => channel === 'get-cache-size').length, 0);

      const exported = await page.evaluate(async () => {
        const ConfigUtil = (await import('/src/utils/file/configUtil.ts')).default;
        cfg.setReaderConfig('txtSyncEnabled', 'no');
        cfg.setReaderConfig('localTxtSync', 'yes');
        cfg.setReaderConfig('appSkin', 'night');
        const backup = await ConfigUtil.dumpConfig('config');
        return JSON.parse(backup.readerConfig);
      });
      assert.equal(exported.appSkin, 'night');
      assert.equal(Object.hasOwn(exported, 'txtSyncEnabled'), false);
      assert.equal(Object.hasOwn(exported, 'localTxtSync'), false);

      await page.evaluate(async () => {
        testDelete();
        const db = (await import('/src/utils/storage/databaseService.ts')).default;
        window.attempts = [];
        db.deleteRecord = async key => { attempts.push(key); throw Error('DB unavailable'); };
        cfg.setReaderConfig('isDisableTrashBin', 'yes');
        store.setState(state => ({ sidebar: { ...state.sidebar, mode: 'home' } }));
      });
      await page.locator('input[type="checkbox"]').check();
      await page.locator('.add-dialog-confirm').click();
      await page.getByText(/删除图书失败: DB unavailable/).waitFor();
      const failure = await page.evaluate(() => ({ attempts, unlinked, body: document.body.innerText }));
      assert.deepEqual(failure.attempts, ['active']);
      assert.deepEqual(failure.unlinked, []);
      assert.doesNotMatch(failure.body, /删除成功/);

      // Collection removal on real DB success moves book to recycle bin.
      await page.evaluate(async () => {
        const { CollectionUtil } = await import('/src/assets/lib/kookit-extra-browser.min.js');
        window.c = new CollectionUtil(cfg);
        window.k = c.createCollection('demo', ['active']).key;
        cfg.setReaderConfig('isDisableTrashBin', 'no');
        const { default: DatabaseService } = await import('/src/utils/storage/databaseService.ts');
        DatabaseService.deleteRecord = async () => {};
        store.setState(s => ({ book: { ...s.book, currentBook: { key: k, name: 'demo' } } }));
      });
      await page.locator('.add-dialog-confirm').click();
      await page.waitForTimeout(450);
      const after = await page.evaluate(() => ({ collection: c.getCollection(k), deleted: cfg.getAllListConfig('deletedBooks') }));
      assert.equal(after.collection, null);
      assert.ok(after.deleted.includes('active'));
      assert.deepEqual(errors, []);
      console.log('PASS ui safety: scoped queries, portable config, DB-failure cancel and collection recycle');
      await page.close();
    }
  } finally {
    await browser.close();
    await server.close();
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  await runUiChecks();
}

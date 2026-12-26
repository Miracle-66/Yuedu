#!/usr/bin/env node
// 统一 TXT 同步验证入口。
// 用法（在 koodo-reader/ 下）：
//   node --experimental-strip-types scripts/verify-sync.mjs [子项...] [--exe <Windows可执行文件>]
// 子项：typecheck | vitest | node-server | two | multiwindow | boundaries | close | migration | ui | all
//   all（默认）= 上述全部，含 Electron 实机与浏览器检查。
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
process.chdir(root);

const { values, positionals } = parseArgs({
  options: { exe: { type: 'string' } },
  allowPositionals: true,
});

const allTasks = [
  'typecheck', 'vitest', 'node-server', 'two', 'multiwindow',
  'boundaries', 'close', 'migration', 'ui',
];
const selected = !positionals.length || positionals.includes('all')
  ? allTasks
  : allTasks.filter(name => positionals.includes(name));
for (const name of positionals) {
  if (name !== 'all' && !allTasks.includes(name)) {
    console.error(`未知子项: ${name}\n可选: ${allTasks.join(', ')}, all`);
    process.exit(2);
  }
}

const stamp = new Date().toISOString().replace(/[:.]/g, '-');
const evidenceDir = path.resolve(root, '..', 'test-artifacts', 'evidence', `verify-${stamp}`);
fs.mkdirSync(evidenceDir, { recursive: true });
process.env.VERIFY_EVIDENCE_DIR = evidenceDir;

const load = name => import(pathToFileURL(path.join(root, 'scripts', 'verify-sync', name)).href);

const tasks = {
  typecheck: () => runCmd('npm', ['run', 'typecheck']),
  vitest: () => runCmd('npm', ['test']),
  'node-server': () => runCmd(process.execPath, [
    '--test', 'scripts/lanServer.test.cjs', 'scripts/txtSyncServer.test.cjs', 'scripts/txtDurability.test.cjs',
  ]),
  two: async () => (await load('two-services.mjs')).runTwoServices(),
  multiwindow: async () => (await load('multiwindow.mjs')).runMultiwindow({ exe: values.exe, evidenceDir }),
  boundaries: async () => (await load('boundaries.mjs')).runBoundaries({ exe: values.exe, evidenceDir }),
  close: async () => (await load('close.mjs')).main({ evidenceDir }),
  migration: async () => (await load('migration.mjs')).runProbe({ evidenceDir }),
  ui: async () => (await load('ui/run.mjs')).runUiChecks({ evidenceDir }),
};

function runCmd(command, args) {
  const result = spawnSync(command, args, { cwd: root, stdio: 'inherit', shell: command === 'npm' });
  if (result.status !== 0) throw new Error(`${command} ${args.join(' ')} failed (exit ${result.status})`);
}

console.log(`证据目录: ${evidenceDir}\n待执行: ${selected.join(', ')}`);
const passed = [];
const failed = [];
for (const name of selected) {
  const started = Date.now();
  console.log(`\n=== [${name}] 开始 ===`);
  try {
    await tasks[name]();
    passed.push(name);
    console.log(`=== [${name}] 通过 (${((Date.now() - started) / 1000).toFixed(1)}s) ===`);
  } catch (error) {
    failed.push({ name, message: error.message });
    console.error(`=== [${name}] 失败: ${error.message} ===`);
    process.exitCode = 1;
  }
}

const summary = { at: new Date().toISOString(), selected, passed, failed, evidenceDir };
fs.writeFileSync(path.join(evidenceDir, 'summary.json'), JSON.stringify(summary, null, 2));
console.log(`\n汇总: 通过 ${passed.length}/${selected.length}，证据 ${evidenceDir}`);
if (failed.length) {
  console.error('失败项:', failed.map(f => `${f.name} (${f.message})`).join('; '));
  process.exit(1);
}
// Avoid lingering handles from Electron/Vite modules.
process.exit(0);

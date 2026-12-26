/**
 * Offline library TXT cleaning.
 *
 * Runs exactly the same pipeline as the in-app "Clean library TXT" action
 * (dataSetting handleCleanLibraryTxt): cleanTxtContent -> non-overwriting .bak
 * -> atomic replace -> books.db size/charset/md5 -> cache drop -> position
 * migration. Reading positions live in the renderer's localStorage, so they are
 * reported here and migrated by the app on next open via the same helper.
 *
 * Usage: node scripts/cleanLibraryTxt.mjs [--dry-run] [--storage <path>]
 */
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { createRequire } from "node:module";
import { cleanTxtContent } from "../src/utils/reader/txtCleanRules.ts";
import { buildTxtChapterIndex } from "../src/utils/reader/txtChapterIndex.ts";

const require = createRequire(
  new URL("../package.json", import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, "$1")
);
const Database = require("better-sqlite3");

const args = process.argv.slice(2);
const dryRun = args.includes("--dry-run");
const storageArg = args.indexOf("--storage");
const STORAGE =
  storageArg > -1
    ? args[storageArg + 1]
    : "C:/Users/Administrator/AppData/Roaming/koodo-reader/uploads/data";
const BACKUP_ROOT = "C:/Project/Yuedu/backups";

const stamp = new Date()
  .toISOString()
  .replace(/[-:]/g, "")
  .replace(/\..+/, "")
  .replace("T", "-");
const backupDir = path.join(BACKUP_ROOT, `library-txt-clean-${stamp}`);

const bookDir = path.join(STORAGE, "book");
const configDir = path.join(STORAGE, "config");
const dbPath = path.join(configDir, "books.db");

if (!fs.existsSync(dbPath)) {
  console.error("books.db not found: " + dbPath);
  process.exit(1);
}

// ---- 1. Back up the whole library (db + WAL + every txt) before touching it ----
if (!dryRun) {
  fs.mkdirSync(path.join(backupDir, "book"), { recursive: true });
  fs.mkdirSync(path.join(backupDir, "config"), { recursive: true });
  for (const name of fs.readdirSync(configDir)) {
    if (name.startsWith("books.db")) {
      fs.copyFileSync(path.join(configDir, name), path.join(backupDir, "config", name));
    }
  }
  for (const name of fs.readdirSync(bookDir)) {
    if (/\.(txt|bak|zip)$/i.test(name)) {
      fs.copyFileSync(path.join(bookDir, name), path.join(backupDir, "book", name));
    }
  }
  console.log("backup written: " + backupDir);
}

// ---- 2. Clean every active TXT record ----
const db = new Database(dbPath);
const rows = db.prepare("SELECT * FROM books WHERE format='TXT'").all();
const update = db.prepare("UPDATE books SET size=?, charset=?, md5=? WHERE key=?");
const report = [];
let cleaned = 0;
let skipped = 0;
let failed = 0;

for (const row of rows) {
  const key = String(row.key);
  const target = path.join(bookDir, key + ".txt");
  try {
    if (!fs.existsSync(target)) {
      report.push({ key, name: row.name, status: "no_file" });
      skipped++;
      continue;
    }
    const bytes = fs.readFileSync(target);
    let text = "";
    let decoded = false;
    for (const cs of [String(row.charset || "utf-8"), "utf-8", "gb18030"]) {
      try {
        text = new TextDecoder(cs, { fatal: true }).decode(bytes);
        decoded = true;
        break;
      } catch {}
    }
    if (!decoded) throw new Error("undecodable encoding");

    const before = buildTxtChapterIndex(text).chapters.length;
    const result = cleanTxtContent(text);
    if (!result.changed) {
      report.push({ key, name: row.name, status: "unchanged", chapters: before });
      skipped++;
      continue;
    }
    const outBytes = Buffer.from(new TextEncoder().encode(result.text));
    const after = buildTxtChapterIndex(result.text).chapters.length;
    const md5 = crypto.createHash("md5").update(outBytes).digest("hex");

    if (!dryRun) {
      const backup = target + ".bak";
      if (!fs.existsSync(backup)) fs.copyFileSync(target, backup);
      const temp = target + ".cleaning";
      fs.writeFileSync(temp, outBytes);
      fs.renameSync(temp, target);
      update.run(outBytes.length, "UTF-8", md5, key);
      const cache = path.join(bookDir, "cache-" + key + ".zip");
      if (fs.existsSync(cache)) fs.unlinkSync(cache);
    }
    report.push({
      key,
      name: row.name,
      status: dryRun ? "would_clean" : "cleaned",
      chaptersBefore: before,
      chaptersAfter: after,
      bytesBefore: bytes.length,
      bytesAfter: outBytes.length,
      md5,
      stats: result.stats,
      errors: result.errors,
    });
    cleaned++;
  } catch (error) {
    report.push({ key, name: row.name, status: "failed", error: String(error) });
    failed++;
  }
}
db.close();

// ---- 3. Verify what landed on disk ----
if (!dryRun) {
  const verify = new Database(dbPath, { readonly: true });
  let bad = 0;
  for (const entry of report) {
    if (entry.status !== "cleaned") continue;
    const row = verify.prepare("SELECT size, charset, md5 FROM books WHERE key=?").get(entry.key);
    const file = path.join(bookDir, entry.key + ".txt");
    const bytes = fs.readFileSync(file);
    const md5 = crypto.createHash("md5").update(bytes).digest("hex");
    const ok =
      row.size === bytes.length &&
      row.charset === "UTF-8" &&
      row.md5 === md5 &&
      fs.existsSync(file + ".bak");
    if (!ok) {
      bad++;
      console.error("VERIFY FAILED: " + entry.name);
    }
  }
  verify.close();
  console.log("verify mismatches: " + bad);
  if (bad) process.exitCode = 1;
}

fs.mkdirSync("C:/Project/Yuedu/test-artifacts", { recursive: true });
const reportPath = `C:/Project/Yuedu/test-artifacts/library-clean-${dryRun ? "dryrun-" : ""}${stamp}.json`;
fs.writeFileSync(reportPath, JSON.stringify({ storage: STORAGE, backupDir: dryRun ? null : backupDir, report }, null, 2));
console.log(`cleaned=${cleaned} skipped=${skipped} failed=${failed} total=${rows.length}`);
console.log("report: " + reportPath);
for (const e of report) {
  if (e.status === "cleaned" || e.status === "would_clean") {
    console.log(
      `${e.name.slice(0, 28)} | ${e.chaptersBefore} -> ${e.chaptersAfter} | ` +
        `${(e.bytesBefore / 1048576).toFixed(2)}MB -> ${(e.bytesAfter / 1048576).toFixed(2)}MB | err=${e.errors.length}`
    );
  }
}
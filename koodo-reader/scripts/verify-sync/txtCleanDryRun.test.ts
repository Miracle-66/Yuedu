import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import { createRequire } from "node:module";
import { cleanTxtContent } from "../../src/utils/reader/txtCleanRules";
import { migrateTxtLocation } from "../../src/utils/reader/txtCleanApply";
import {
  buildTxtSourceMap,
  contentHashV1,
  getRawStartAtCanonicalOffset,
} from "../../src/utils/reader/txtLocation";
import {
  cleanText,
  txtToHtml,
} from "../../../kookit/src/libs/textProcessor";
import { buildTxtChapterIndex } from "../../src/utils/reader/txtChapterIndex";

const require = createRequire("C:/Project/Yuedu/koodo-reader/package.json");
const Database = require("better-sqlite3");
const LIVE = "C:/Users/Administrator/AppData/Roaming/koodo-reader/uploads/data";
const OUT = "C:/Project/Yuedu/test-artifacts/clean-dry-run";

const chaptersOf = (raw: string) => {
  const html = txtToHtml(raw, "", { refresh: true });
  // kookit splits the book on markers inserted before every h1 and drops empty
  // blocks, so leading body text forms its own (label-less) chapter.
  const marked = html.replace(/<h1[\s>]/g, (m) => "<kookitmarker> </kookitmarker>" + m);
  return marked
    .split("<kookitmarker> </kookitmarker>")
    .filter((s) => s.trim() !== "")
    .map((block, index) => {
      const m = /<h1[^>]*>([\s\S]*?)<\/h1>/.exec(block);
      return { index, label: m ? m[1].trim() : "", href: "title" + index, text: block };
    });
};
const sameLabel = (a: string, b: string) =>
  a.replace(/\s/g, "") === b.replace(/\s/g, "");

/** Mirrors handleCleanLibraryTxt against a throwaway copy of the library. */
describe("library TXT in-place cleaning (dry run on copies)", () => {
  it("rewrites files, keeps .bak, updates books.db and migrates positions", async () => {
    fs.rmSync(OUT, { recursive: true, force: true });
    fs.mkdirSync(path.join(OUT, "book"), { recursive: true });
    fs.mkdirSync(path.join(OUT, "config"), { recursive: true });
    const liveDb = new Database(path.join(LIVE, "config/books.db"), { readonly: true });
    const rows = liveDb.prepare("SELECT * FROM books WHERE format='TXT'").all();
    liveDb.close();

    const db = new Database(path.join(OUT, "config/books.db"));
    db.exec(
      "CREATE TABLE books (key TEXT PRIMARY KEY, name TEXT, author TEXT, description TEXT, md5 TEXT, cover TEXT, format TEXT, publisher TEXT, size INTEGER, page TEXT, path TEXT, charset TEXT, published TEXT, modified TEXT, identifier TEXT, language TEXT, subject TEXT, rights TEXT, isbn TEXT, layout TEXT)"
    );
    const insert = db.prepare(
      "INSERT INTO books (key,name,author,description,md5,cover,format,publisher,size,page,path,charset,published,modified,identifier,language,subject,rights,isbn,layout) VALUES (@key,@name,@author,@description,@md5,@cover,@format,@publisher,@size,@page,@path,@charset,@published,@modified,@identifier,@language,@subject,@rights,@isbn,@layout)"
    );
    const report: any[] = [];
    for (const row of rows) {
      const src = path.join(LIVE, "book", row.key + ".txt");
      if (!fs.existsSync(src)) continue;
      const dst = path.join(OUT, "book", row.key + ".txt");
      fs.copyFileSync(src, dst);
      insert.run(row);

      const bytes = fs.readFileSync(dst);
      let text = "";
      let decoded = false;
      for (const cs of [String(row.charset || "utf-8"), "utf-8", "gb18030"]) {
        try {
          text = new TextDecoder(cs, { fatal: true }).decode(bytes);
          decoded = true;
          break;
        } catch {}
      }
      expect(decoded, `decode ${row.name}`).toBe(true);

      const before = chaptersOf(text);
      // Our shared chapter index must agree with kookit's own parser.
      const ownBefore = buildTxtChapterIndex(text).chapters;
      expect(ownBefore.length, `chapter count parity ${row.name}`).toBe(before.length);
      for (let i = 0; i < before.length; i++) {
        expect(ownBefore[i].label, `chapter label parity ${row.name} #${i}`).toBe(before[i].label);
      }
      const result = cleanTxtContent(text);
      const entry: any = {
        name: row.name,
        key: row.key,
        changed: result.changed,
        chaptersBefore: before.length,
        chaptersAfter: before.length,
        errors: result.errors,
        stats: result.stats,
      };
      if (result.changed) {
        const backup = dst + ".bak";
        if (!fs.existsSync(backup)) fs.copyFileSync(dst, backup);
        const outBytes = new TextEncoder().encode(result.text);
        fs.writeFileSync(dst + ".cleaning", outBytes);
        fs.renameSync(dst + ".cleaning", dst);
        const md5 = require("node:crypto").createHash("md5").update(outBytes).digest("hex");
        db.prepare("UPDATE books SET size=?, charset=?, md5=? WHERE key=?").run(
          outBytes.length, "UTF-8", md5, row.key
        );
        const after = chaptersOf(result.text);
        const ownAfter = buildTxtChapterIndex(result.text).chapters;
        expect(ownAfter.length, `cleaned chapter count parity ${row.name}`).toBe(after.length);
        for (let i = 0; i < after.length; i++) {
          expect(ownAfter[i].label, `cleaned label parity ${row.name} #${i}`).toBe(after[i].label);
        }
        entry.chaptersAfter = after.length;
        // .bak must be byte-identical to the original
        expect(fs.readFileSync(backup).equals(bytes)).toBe(true);
        // DB row must match the file on disk (isBookExist deletes on mismatch)
        const updated = db.prepare("SELECT size, charset, md5 FROM books WHERE key=?").get(row.key);
        expect(updated.size).toBe(fs.statSync(dst).size);
        expect(updated.charset).toBe("UTF-8");
        expect(updated.md5).toBe(
          require("node:crypto").createHash("md5").update(fs.readFileSync(dst)).digest("hex")
        );
        // No adjacent duplicate chapter labels may survive
        let adjDup = 0;
        for (let i = 1; i < after.length; i++) {
          if (after[i].label && sameLabel(after[i].label, after[i - 1].label)) adjDup++;
        }
        entry.adjDup = adjDup;
        expect(adjDup, `adjacent duplicate headings in ${row.name}`).toBe(0);

        // Position migration: pretend the reader sat on a mid-book paragraph.
        const pick = before[Math.floor(before.length / 2)];
        const bodyMatch = /<p data-kookit-raw-start="(\d+)">([\s\S]*?)<\/p>/.exec(
          pick.text.slice(pick.text.indexOf("</h1>") + 5)
        );
        if (bodyMatch) {
          const previous = {
            text: bodyMatch[2],
            chapterTitle: pick.label,
            chapterDocIndex: String(pick.index),
            chapterHref: pick.href,
            txtRawStart: Number(bodyMatch[1]),
            txtOffset: 1,
            txtTotalLength: 1,
            txtContentHash: "old",
          };
          const migrated = await migrateTxtLocation(text, result.text, previous);
          expect(migrated, `migration for ${row.name}`).not.toBeNull();
          const loc = migrated!.location;
          const map = buildTxtSourceMap(result.text);
          expect(loc.txtTotalLength).toBe(map.totalLength);
          expect(loc.txtContentHash).toBe(await contentHashV1(result.text));
          const rawStart = getRawStartAtCanonicalOffset(map, loc.txtOffset as number);
          expect(rawStart).toBe(loc.txtRawStart);
          const chapter = after[Number(loc.chapterDocIndex)];
          expect(chapter, `chapter index for ${row.name}`).toBeTruthy();
          expect(
            sameLabel(chapter.label, loc.chapterTitle as string),
            `chapter title match for ${row.name}: ${chapter.label} vs ${loc.chapterTitle}`
          ).toBe(true);
          expect(chapter.text).toContain(cleanText(String(loc.text)).slice(0, 12));
          entry.migratedTo = loc.chapterTitle;
          entry.exactParagraph = migrated!.exactParagraph;
        }
      }
      report.push(entry);
    }
    db.close();
    fs.writeFileSync(path.join(OUT, "report.json"), JSON.stringify(report, null, 2));
    const changed = report.filter((r) => r.changed);
    console.log(
      `books=${report.length} changed=${changed.length} ` +
        `chapters ${changed.reduce((s, r) => s + r.chaptersBefore, 0)} -> ${changed.reduce((s, r) => s + r.chaptersAfter, 0)}`
    );
    for (const r of changed) {
      console.log(
        `${r.name}: ${r.chaptersBefore} -> ${r.chaptersAfter} adjDup=${r.adjDup} ` +
          `pos="${r.migratedTo}" exact=${r.exactParagraph} errors=${r.errors.length}`
      );
    }
    expect(report.length).toBeGreaterThan(10);
  }, 600000);
});

import { describe, expect, it } from "vitest";
// kookit 的纯文本解析源码（与 src/assets/lib/kookit.min.js 同源，无浏览器依赖）
import {
  cleanText,
  isTitle,
  txtToHtml,
} from "../../../../kookit/src/libs/textProcessor";
import { cleanTxtContent } from "./txtCleanRules";
import { migrateTxtLocation } from "./txtCleanApply";
import {
  TXT_NORMALIZE_VERSION,
  buildTxtSourceMap,
  contentHashV1,
  getRawStartAtCanonicalOffset,
} from "./txtLocation";

/** Chapter list exactly as kookit builds it (h1 split + heading degrade). */
const chaptersOf = (raw: string) => {
  const html = txtToHtml(raw, "", { refresh: true });
  const blocks = html.split(/(?=<h1[\s>])/).filter((s) => s.trim() !== "");
  return blocks.map((block, index) => {
    const m = /<h1[^>]*>([\s\S]*?)<\/h1>/.exec(block);
    return {
      index,
      label: m ? m[1].trim() : "",
      href: "title" + index,
      text: block,
    };
  });
};

const isSameChapterLabel = (label: string, title: string) =>
  label.replace(/\s/g, "") === title.replace(/\s/g, "");

const rawStartOfLine = (raw: string, needle: string) => {
  const lines = raw.split("\n");
  let cursor = 0;
  for (const line of lines) {
    if (line.includes(needle)) return cursor;
    cursor += line.length + 1;
  }
  throw new Error("line not found: " + needle);
};

const ORIGINAL = [
  "第1章 起点",
  "　　他推开门，走了进去。",
  "　　屋里没有人。",
  "",
  "第2章 终于来了",
  "------------",
  "    第2章 终于来了",
  "　　“你终于来了。”老人说。",
  "　　他坐下，倒了一杯茶。",
  "",
  "第3章 夜路",
  "　　夜里的风很冷，他裹紧了(本章未完！)",
  "　　外衣继续往前走。",
  "看《测试书》最快更新无错阅读！",
  "　　远处有灯火。",
  "",
].join("\r\n");

describe("txtCleanApply position migration", () => {

  it("keeps the reader on the same paragraph when it survives cleaning", async () => {
    const cleaned = cleanTxtContent(ORIGINAL).text;
    expect(cleaned).not.toBe(ORIGINAL);
    const previous = {
      text: "　　他坐下，倒了一杯茶。",
      chapterTitle: "第2章 终于来了",
      chapterDocIndex: "1",
      chapterHref: "title1",
      txtRawStart: rawStartOfLine(ORIGINAL, "他坐下"),
      txtOffset: 10,
      txtTotalLength: 999,
      txtContentHash: "stale",
      cfi: "/4/2",
    };
    const migrated = await migrateTxtLocation(ORIGINAL, cleaned, previous);
    expect(migrated).not.toBeNull();
    const loc = migrated!.location;
    expect(migrated!.exactParagraph).toBe(true);
    expect(loc.text).toContain("他坐下，倒了一杯茶。");
    expect(loc.chapterTitle).toBe("第2章 终于来了");
    expect(loc.txtTotalLength).toBe(buildTxtSourceMap(cleaned).totalLength);
    expect(loc.txtContentHash).toBe(await contentHashV1(cleaned));
    expect(loc.txtNormalizeVersion).toBe(TXT_NORMALIZE_VERSION);
    expect(loc.cfi).toBeUndefined();

    // The stored canonical offset must point back at that exact paragraph.
    const map = buildTxtSourceMap(cleaned);
    const rawStart = getRawStartAtCanonicalOffset(map, loc.txtOffset as number);
    expect(rawStart).toBe(rawStartOfLine(cleaned, "他坐下"));
    expect(loc.txtRawStart).toBe(rawStart);

    // And the chapter index/title must resolve to the chapter holding it.
    const chapters = chaptersOf(cleaned);
    const chapter = chapters[Number(loc.chapterDocIndex)];
    expect(chapter).toBeTruthy();
    expect(isSameChapterLabel(chapter.label, loc.chapterTitle as string)).toBe(
      true
    );
    expect(chapter.text).toContain("他坐下，倒了一杯茶。");
    expect(loc.chapterHref).toBe(chapter.href);
  });

  it("falls back to the chapter head when the paragraph was stitched", async () => {
    const cleaned = cleanTxtContent(ORIGINAL).text;
    // The split paragraph is joined by cleaning, so the old line is gone.
    expect(cleaned).toContain("他裹紧了外衣继续往前走。");
    const previous = {
      text: "　　夜里的风很冷，他裹紧了",
      chapterTitle: "第3章 夜路",
      chapterDocIndex: "2",
      chapterHref: "title2",
      txtRawStart: rawStartOfLine(ORIGINAL, "夜里的风很冷"),
      txtOffset: 20,
    };
    const migrated = await migrateTxtLocation(ORIGINAL, cleaned, previous);
    expect(migrated).not.toBeNull();
    expect(migrated!.exactParagraph).toBe(false);
    const loc = migrated!.location;
    expect(loc.chapterTitle).toBe("第3章 夜路");
    const chapters = chaptersOf(cleaned);
    const chapter = chapters[Number(loc.chapterDocIndex)];
    expect(isSameChapterLabel(chapter.label, loc.chapterTitle as string)).toBe(
      true
    );
    expect(chapter.text).toContain("他裹紧了外衣继续往前走。");
    const map = buildTxtSourceMap(cleaned);
    expect(getRawStartAtCanonicalOffset(map, loc.txtOffset as number)).toBe(
      loc.txtRawStart
    );
  });

  it("returns null when there is no saved position", async () => {
    const cleaned = cleanTxtContent(ORIGINAL).text;
    expect(await migrateTxtLocation(ORIGINAL, cleaned, {})).toBeNull();
    expect(await migrateTxtLocation(ORIGINAL, cleaned, null)).toBeNull();
  });

  it("keeps the canonical chapter title when headings were stacked", () => {
    const cleaned = cleanTxtContent(ORIGINAL).text;
    const headings = cleaned
      .split(/\r?\n/)
      .filter((line) => line.trim() && isTitle(line, ""));
    expect(headings).toEqual(["第1章 起点", "第2章 终于来了", "第3章 夜路"]);
    expect(cleanText(headings[1])).toBe("第2章 终于来了");
  });
});
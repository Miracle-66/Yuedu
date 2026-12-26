export interface TxtCleanRule {
  id: string;
  name: string;
  pattern: string;
  flags: string;
  replacement: string;
  enabled: boolean;
}

const STORAGE_KEY = "yuedu.txtClean.rules";

/**
 * Editable regex rules run first, then a deterministic structural pass
 * (txtStructuralClean) handles chapter-header deduplication and pagination
 * stitching that a single-line regex cannot express safely.
 */
export function defaultTxtCleanRules(): TxtCleanRule[] {
  return [
    {
      id: "site-ad-lines",
      name: "站点广告整行",
      pattern:
        "^[ \\t　]*(?:免费阅读(?:[.。：:,，!！?？\\s]*$)|\\(看完记得收藏书签方便下次阅读[!！]?\\)|[（(]本章完[）)]?[^\\r\\n]*|\\(\\s*\\))[^\\r\\n]*\\r?\\n?",
      flags: "gm",
      replacement: "",
      enabled: true,
    },
    {
      id: "chapter-end",
      name: "章末标记",
      pattern: "\\s*[（(]本章完[^）)\\r\\n]*[）)]?",
      flags: "g",
      replacement: "",
      enabled: true,
    },
    {
      id: "watermark-lines",
      name: "69书吧/域名水印整行",
      pattern:
        "^[ \\t　]*(?:无错版本在6x9x书x吧读[^\\r\\n]*|无一错一首一发一内一容一在一6一9一书一吧一看[^\\r\\n]*|www[^\\r\\n]*|[^\\r\\n]*￠[^\\r\\n]*)[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "",
      enabled: true,
    },
    {
      id: "divider",
      name: "章节分隔符",
      pattern: "^[ \\t　]*(?:[￥]{3,}|-{5,}|\\*{3,}|-{3,}\\s\\*\\s\\*\\s\\*{3,})[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "",
      enabled: true,
    },
    {
      id: "inline-shoufa",
      name: "行内首发水印",
      pattern: "首[+&%\\[{,^]+\\s*发\\s*",
      flags: "g",
      replacement: "",
      enabled: true,
    },
    {
      id: "ai-markers",
      name: "AI续写标记行",
      pattern:
        "^[ \\t　]*(?:继续续写[:：]?|好的[^\\r\\n]{0,20}续写[^\\r\\n]*[:：])[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "",
      enabled: true,
    },
    {
      id: "duplicate-heading",
      name: "紧邻的重复章节标题（忽略缩进与首尾空白）",
      pattern:
        "^([ \\t　]*(第\\s*[0-9零一二三四五六七八九十百千万两〇０-９]+\\s*章[^\\r\\n]*?))[ \\t　]*\\r?\\n(?:[ \\t　]*\\r?\\n)*[ \\t　]*\\2[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "$1\n",
      enabled: true,
    },
  ];
}

export function getTxtCleanRules(): TxtCleanRule[] {
  try {
    const raw = globalThis.localStorage?.getItem(STORAGE_KEY);
    if (!raw) return defaultTxtCleanRules();
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return defaultTxtCleanRules();
    return parsed.filter(
      (item) =>
        item &&
        typeof item.id === "string" &&
        typeof item.pattern === "string" &&
        typeof item.replacement === "string"
    );
  } catch {
    return defaultTxtCleanRules();
  }
}

export function saveTxtCleanRules(rules: TxtCleanRule[]): void {
  globalThis.localStorage?.setItem(STORAGE_KEY, JSON.stringify(rules));
}

export function resetTxtCleanRules(): TxtCleanRule[] {
  const rules = defaultTxtCleanRules();
  saveTxtCleanRules(rules);
  return rules;
}

export function applyTxtCleanRules(
  text: string,
  rules: TxtCleanRule[] = getTxtCleanRules()
): { text: string; changed: boolean; errors: string[] } {
  let result = text;
  const errors: string[] = [];
  for (const rule of rules) {
    if (!rule || rule.enabled === false || !rule.pattern) continue;
    try {
      const regex = new RegExp(rule.pattern, rule.flags || "g");
      result = result.replace(regex, rule.replacement || "");
    } catch (error) {
      errors.push(rule.name || rule.id || "rule");
    }
  }
  return { text: result, changed: result !== text, errors };
}

// ---------------------------------------------------------------------------
// Structural pass
// ---------------------------------------------------------------------------

export interface TxtStructuralOptions {
  removeAds?: boolean;
  dedupeHeadings?: boolean;
}

export interface TxtStructuralStats {
  adLinesRemoved: number;
  duplicateHeadingsRemoved: number;
  gluedBodiesRecovered: number;
  unfinishedMarksRemoved: number;
  linesJoined: number;
  fullWidthDigitsConverted: number;
}

export interface TxtCleanResult {
  text: string;
  changed: boolean;
  errors: string[];
  stats: TxtStructuralStats;
}

const toHalfWidthDigits = (s: string): string =>
  s.replace(/[０-９]/g, (ch) => String.fromCharCode(ch.charCodeAt(0) - 0xfee0));

const stripInvisible = (s: string): string => s.replace(/[﻿​‌‍]/g, "");

const indentWidth = (s: string): number =>
  (s.match(/^[ \t　]*/)?.[0] || "").replace(/\t/g, "    ").replace(/　/g, "  ").length;

const normNum = (num: string): string => (/^\d+$/.test(num) ? String(parseInt(num, 10)) : num);

const normTitleKey = (s: string): string =>
  s
    .replace(/免费阅读.*$/, "")
    .replace(/\s+/g, "")
    .replace(/[=—–~～\-_+，。,.：:、；;！!？?「」『』“”‘’"'（）()【】\[\]]/g, "");

export interface ParsedChapterTitle {
  num: string;
  numKey: string;
  displayTitle: string;
  normTitle: string;
}

/**
 * Parse a chapter-title line in the same sense as kookit isTitle (cleaned length
 * < 50, starts with 第<N>章, or 第<N>-<M>章 range). Indented lines that are
 * clearly prose sentences ("第二章还在修改，大家下午…") are excluded.
 */
export function parseChapterHeading(line: string): ParsedChapterTitle | null {
  // Callers split on "\n", so CRLF files leave a trailing "\r" on every line;
  // it must not take part in matching (".*$" would otherwise never match).
  const src = line.replace(/\r+$/, "");
  const cleanLen = src
    .trim()
    .replace(/[\r\n\t　=+\-_]/g, "").length;
  if (!cleanLen || cleanLen >= 50) return null;
  const m = src.match(
    /^[ \t　]*第[ \t　]*([0-9零一二三四五六七八九十百千万两〇]+)(?:[ \t　]*[-—–~～][ \t　]*[0-9零一二三四五六七八九十百千万两〇]+)?[ \t　]*章(?:[ \t　]*(.*))?$/
  );
  if (!m) return null;
  let displayTitle = (m[2] || "").trim();
  // Strip nested range prefix e.g. "第6章 第6-7章 钱不能花得太少"
  displayTitle = displayTitle
    .replace(
      /^第[ \t　]*[0-9零一二三四五六七八九十百千万两〇]+[ \t　]*[-—–~～][ \t　]*[0-9零一二三四五六七八九十百千万两〇]+[ \t　]*章[ \t　]*/,
      ""
    )
    .trim();
  const adIdx = displayTitle.search(/免费阅读/);
  if (adIdx >= 0) displayTitle = displayTitle.slice(0, adIdx).trimEnd();

  const indent = indentWidth(src);
  if (indent >= 2 && displayTitle) {
    // Only reject clearly broken sentence fragments ending in a full stop;
    // genuine titles with commas (e.g. "此间乐，不思长安也") must pass.
    const authorNote = /[（(](?:感谢|为盟主|求|2k|4k|8k|9k|四合一)/.test(displayTitle);
    if (!authorNote && /[。；]$/.test(displayTitle) && displayTitle.length > 12) return null;
  }

  return {
    num: m[1],
    numKey: normNum(m[1]),
    displayTitle,
    normTitle: normTitleKey(displayTitle),
  };
}

function isJunkStandaloneLine(line: string): boolean {
  const s = line.trim();
  if (!s) return false;
  if (/^-{5,}$/.test(s)) return true;
  if (/^(?:[￥]{3,}|\*\s\*\s\*|\*{3,})$/.test(s)) return true;
  if (/^[（(]本章完[^）)]*[）)]?\??$/.test(s)) return true;
  if (/^\?{1,2}$/.test(s)) return true;
  if (/^免费阅读[.。：:,，!！?\s]*$/.test(s)) return true;
  if (/^[（(]?看完记得收藏书签方便下次阅读[!！]?[）)]?$/.test(s)) return true;
  if (s.length < 90) {
    if (/看《[^》]+》最快更新/.test(s)) return true;
    if (/为您提供大神.+最快更新/.test(s)) return true;
    if (/浏览器输入.*进行查看/.test(s)) return true;
    if (/最快更新.*最新章节/.test(s) || /^『』.*最新章节/.test(s)) return true;
    if (/^本站已更改域名/.test(s)) return true;
  }
  if (/^章节范围[:：]\s*\d+[-—~～]\d+章?$/.test(s)) return true;
  if (/^来源[:：]\s*得奇小说网/.test(s)) return true;
  if (/^网址[:：]\s*https?:\/\/(www\.)?deqixs/.test(s)) return true;
  return false;
}

const INLINE_UNFINISHED = /[ \t　]*[（(]本章未完[^）)\r\n]*[）)]?[ \t　]*/g;
const INLINE_CHAPTER_END = /[ \t　]*[（(]本章完[^）)\r\n]*[）)]?[ \t　]*/g;

interface Entry {
  text: string;
  kind: "heading" | "body";
  parsed: ParsedChapterTitle | null;
  indent: number;
  blankBefore: boolean;
  pageBreakBefore: boolean;
  brokenAfter: boolean;
}

/**
 * Structural cleaning that removes pirate-site pagination artefacts while
 * preserving body text and original paragraph spacing:
 *  1. Converts full-width digits so 第１０章 is recognized.
 *  2. Removes standalone divider/ad/watermark lines and inline 本章完/本章未完.
 *  3. For stacked chapter headings (only blank lines between them), keeps ONE
 *     canonical heading (least-indented, shortest clean title) and puts any glued
 *     body sentence from sub-headings back as a paragraph.
 *  4. For cross-page duplicate headings inside an already-open chapter (same
 *     chapter number, not a top-level heading starting a new chapter), drops the
 *     repeated heading and lets the 本章未完 stitch pass rejoin the sentence.
 */
export function txtStructuralClean(
  input: string,
  options: TxtStructuralOptions = {}
): { text: string; changed: boolean; stats: TxtStructuralStats } {
  const removeAds = options.removeAds !== false;
  const dedupe = options.dedupeHeadings !== false;

  const stats: TxtStructuralStats = {
    adLinesRemoved: 0,
    duplicateHeadingsRemoved: 0,
    gluedBodiesRecovered: 0,
    unfinishedMarksRemoved: 0,
    linesJoined: 0,
    fullWidthDigitsConverted: 0,
  };

  // --- Stage 1: tokenize into non-blank entries, keeping spacing & page-break signals ---
  const entries: Entry[] = [];
  let sawBlank = true;
  let pendingPageBreak = false;

  for (const raw of input.split("\n")) {
    const withoutCr = raw.replace(/\r$/, "");
    const l = toHalfWidthDigits(withoutCr);
    if (l !== withoutCr) {
      stats.fullWidthDigitsConverted += (withoutCr.match(/[０-９]/g) || []).length;
    }
    const visible = stripInvisible(l);
    if (removeAds && isJunkStandaloneLine(visible)) {
      stats.adLinesRemoved++;
      pendingPageBreak = true;
      sawBlank = true;
      continue;
    }
    let text = visible;
    let brokenAfter = false;
    if (removeAds) {
      INLINE_UNFINISHED.lastIndex = 0;
      if (INLINE_UNFINISHED.test(text)) {
        INLINE_UNFINISHED.lastIndex = 0;
        stats.unfinishedMarksRemoved += (text.match(INLINE_UNFINISHED) || []).length;
        text = text.replace(INLINE_UNFINISHED, "");
        brokenAfter = true;
      } else {
        INLINE_UNFINISHED.lastIndex = 0;
      }
      INLINE_CHAPTER_END.lastIndex = 0;
      if (INLINE_CHAPTER_END.test(text)) {
        stats.unfinishedMarksRemoved += (text.match(INLINE_CHAPTER_END) || []).length;
        text = text.replace(INLINE_CHAPTER_END, "");
      }
    }
    if (!text.trim()) {
      if (brokenAfter) {
        // Standalone (本章未完) on its own line: stitch previous entry to next entry
        for (let k = entries.length - 1; k >= 0; k--) {
          if (entries[k].kind === "body") {
            entries[k].brokenAfter = true;
            break;
          }
        }
        pendingPageBreak = true;
      } else {
        sawBlank = true;
      }
      continue;
    }
    // Trim trailing spaces on body lines, preserve leading indentation
    text = text.replace(/[ \t　]+$/, "");
    const parsed = parseChapterHeading(text);
    entries.push({
      text,
      kind: parsed ? "heading" : "body",
      parsed,
      indent: indentWidth(text),
      blankBefore: sawBlank,
      pageBreakBefore: pendingPageBreak,
      brokenAfter,
    });
    sawBlank = false;
    pendingPageBreak = false;
  }

  // --- Stage 2: merge stacked headings and remove cross-page duplicate headings ---
  const out: Entry[] = [];
  let currentNumKey: string | null = null;
  let currentNormTitle = "";
  let itemsInChapter = 0;

  const isRepeatOfCurrent = (e: Entry): boolean => {
    if (!dedupe || e.kind !== "heading" || !e.parsed || currentNumKey === null) return false;
    if (itemsInChapter > 220) return false;
    const p = e.parsed;
    // Same chapter number as the chapter currently open -> repeated header of this chapter
    if (p.numKey === currentNumKey) {
      if (itemsInChapter === 0) return false;
      // Never strip an indented body sentence like "第二章还在修改，大家下午2点…"
      if (/[，。；]/.test(p.displayTitle) && p.normTitle !== currentNormTitle) return false;
      return p.normTitle === currentNormTitle || e.indent > 0 || e.pageBreakBefore;
    }
    return false;
  };

  let i = 0;
  while (i < entries.length) {
    const e = entries[i];
    if (e.kind === "heading" && e.parsed && isRepeatOfCurrent(e)) {
      stats.duplicateHeadingsRemoved++;
      i++;
      continue;
    }

    if (e.kind === "heading" && e.parsed) {
      // Start a new chapter; collect stacked heading lines following it
      const group: Entry[] = [e];
      let j = i + 1;
      // Only more-deeply-indented adjacent headings belong to this chapter's
      // title block (e.g. column-0 heading + 4-space body header). A heading at
      // the same or shallower indentation starts the NEXT chapter even if no
      // body lines separate them.
      while (
        j < entries.length &&
        entries[j].kind === "heading" &&
        entries[j].parsed &&
        entries[j].indent > e.indent
      ) {
        group.push(entries[j]);
        j++;
      }

      // Choose canonical heading: least indentation, then shortest displayTitle (drops glued body)
      const sorted = [...group].sort((a, b) => {
        if (a.indent !== b.indent) return a.indent - b.indent;
        const ea = a.parsed!.displayTitle.length === 0 ? 0 : 1;
        const eb = b.parsed!.displayTitle.length === 0 ? 0 : 1;
        if (ea !== eb) return eb - ea;
        return a.parsed!.displayTitle.length - b.parsed!.displayTitle.length;
      });
      // Prefer a heading whose displayTitle doesn't embed another "第N章"
      const cleanTitleGroup = sorted.filter((g) => !/第\s*[0-9]+\s*章/.test(g.parsed!.displayTitle));
      const canonicalItem = (cleanTitleGroup.length ? cleanTitleGroup : sorted)[0];
      const cp = canonicalItem.parsed!;

      // Filter out page-footer duplicate of the PREVIOUS chapter that got grouped here
      const groupClean = group.filter((g) => {
        if (g === canonicalItem) return true;
        if (currentNumKey !== null && g.parsed!.numKey !== cp.numKey && g.parsed!.numKey === currentNumKey) {
          stats.duplicateHeadingsRemoved++;
          return false;
        }
        return true;
      });

      out.push({
        text: cp.displayTitle ? `第${cp.num}章 ${cp.displayTitle}` : `第${cp.num}章`,
        kind: "heading",
        parsed: cp,
        indent: 0,
        blankBefore: e.blankBefore,
        pageBreakBefore: e.pageBreakBefore,
        brokenAfter: false,
      });

      // Recover glued body text from other stacked headings in the group
      const recovered = new Set<string>();
      for (const g of groupClean) {
        if (g === canonicalItem) continue;
        stats.duplicateHeadingsRemoved++;
        const gp = g.parsed!;
        // Find text on this line after removing its own leading 第...章 prefix
        const lineAfterPrefix = g.text.trim().replace(/^第\s*[0-9零一二三四五六七八九十百千万两〇]+(?:[-—–~～][0-9零一二三四五六七八九十百千万两〇]+)?章[ \t　]*/, "");
        let tail = "";
        if (
          cp.displayTitle &&
          lineAfterPrefix.startsWith(cp.displayTitle) &&
          lineAfterPrefix.length > cp.displayTitle.length
        ) {
          tail = lineAfterPrefix.slice(cp.displayTitle.length).trim();
        }
        tail = tail.replace(/免费阅读.*$/, "").trim();
        // Only recover tails that look like the first sentence of the chapter body
        // (starts with a dialogue quote, or is a full sentence with ending punctuation),
        // never title fragments like "——《…》" or "！【求首订】（一更）".
        const looksLikeProseTail =
          /^[“「『"'《]/.test(tail) ? /^[“「『]/.test(tail) : (tail.includes("。") || tail.includes("，")) && tail.length >= 8;
        if (tail.length >= 1 && looksLikeProseTail && !recovered.has(tail)) {
          recovered.add(tail);
          out.push({
            text: "    " + tail,
            kind: "body",
            parsed: null,
            indent: 4,
            blankBefore: false,
            pageBreakBefore: false,
            brokenAfter: g.brokenAfter,
          });
          stats.gluedBodiesRecovered++;
        }
      }

      currentNumKey = cp.numKey;
      currentNormTitle = cp.normTitle;
      itemsInChapter = 0;
      i = j;
      continue;
    }

    out.push(e);
    itemsInChapter++;
    i++;
  }

  // --- Stage 3: rejoin sentences split by (本章未完) ---
  if (removeAds) {
    for (let k = 0; k < out.length; k++) {
      if (!out[k].brokenAfter || out[k].kind !== "body") continue;
      // Find next surviving body item
      let nextIdx = -1;
      for (let j = k + 1; j < out.length; j++) {
        if (out[j].kind === "heading") break; // never stitch across a chapter heading
        if (out[j].text.trim()) {
          nextIdx = j;
          break;
        }
      }
      if (nextIdx > k) {
        out[k].text = out[k].text.trimEnd() + out[nextIdx].text.trim();
        out[k].brokenAfter = out[nextIdx].brokenAfter;
        out[nextIdx].text = "";
        stats.linesJoined++;
      } else {
        out[k].brokenAfter = false;
      }
    }
  }

  // --- Stage 4: render preserving original paragraph breaks ---
  const parts: string[] = [];
  for (const e of out) {
    if (!e.text.trim()) continue;
    const sep = parts.length === 0 ? "" : e.blankBefore ? "\r\n\r\n" : "\r\n";
    parts.push(sep + e.text);
  }
  const result = parts.length ? parts.join("") + "\r\n" : "";
  return { text: result, changed: result !== input, stats };
}

/**
 * Full cleaning pipeline: structural pass first (needs 本章未完 markers to
 * stitch pages), then user/editable regex rules.
 */
export function cleanTxtContent(
  text: string,
  rules: TxtCleanRule[] = defaultTxtCleanRules()
): TxtCleanResult {
  const structural = txtStructuralClean(text);
  const afterRules = applyTxtCleanRules(structural.text, rules);
  return {
    text: afterRules.text,
    changed: afterRules.text !== text,
    errors: afterRules.errors,
    stats: structural.stats,
  };
}

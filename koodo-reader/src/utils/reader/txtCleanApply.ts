import {
  TXT_NORMALIZE_VERSION,
  buildTxtSourceMap,
  contentHashV1,
  getCanonicalOffsetAtRawStart,
} from "./txtLocation";
import { parseChapterHeading } from "./txtCleanRules";
import {
  TxtChapter,
  buildTxtChapterIndex,
  cleanChapterText,
} from "./txtChapterIndex";

/** Reading position fields written by the viewer (see recordLocation). */
export interface TxtBookLocation {
  text?: string;
  chapterTitle?: string;
  chapterDocIndex?: string | number;
  chapterHref?: string;
  count?: string | number;
  page?: string | number;
  percentage?: string;
  cfi?: string;
  xpath?: string;
  txtOffset?: number;
  txtRawStart?: number;
  txtTotalLength?: number;
  txtContentHash?: string;
  txtNormalizeVersion?: number;
  [extra: string]: any;
}

export interface TxtLocationMigration {
  location: TxtBookLocation;
  /** Canonical chapter title the position was moved to. */
  chapterTitle: string;
  /** True when the previous paragraph survived cleaning verbatim. */
  exactParagraph: boolean;
}

const stripSpaces = (s: string) => s.replace(/\s/g, "");

const lineStarts = (lines: string[]): number[] => {
  const starts: number[] = new Array(lines.length);
  let cursor = 0;
  for (let i = 0; i < lines.length; i++) {
    starts[i] = cursor;
    cursor += lines[i].length + 1;
  }
  return starts;
};

/** Chapter that owns a line, or null when the line sits before any chapter. */
const chapterAt = (chapters: TxtChapter[], lineIndex: number): TxtChapter | null => {
  let found: TxtChapter | null = null;
  for (const chapter of chapters) {
    if (chapter.lineIndex > lineIndex) break;
    found = chapter;
  }
  return found;
};

const sameTitle = (a: string, b: string) =>
  !!a && !!b && stripSpaces(a) === stripSpaces(b);

/**
 * Move a saved reading position onto cleaned text.
 *
 * Cleaning rewrites chapter headings and stitches split paragraphs, so offsets
 * saved against the original file no longer point at the same place. The
 * paragraph the reader was on is looked up in the cleaned text first; when it
 * was rewritten, the enclosing chapter is used instead. Chapter indexes are
 * counted exactly like the reader's table of contents so reopening lands on the
 * same chapter, and offsets are stored in canonical form for the restore path.
 */
export async function migrateTxtLocation(
  oldRawText: string,
  newRawText: string,
  previous: TxtBookLocation | null | undefined
): Promise<TxtLocationMigration | null> {
  const prev = previous || {};
  if (
    !Number.isSafeInteger(prev.txtOffset) &&
    !prev.chapterTitle &&
    !prev.text
  ) {
    return null;
  }

  const oldLines = oldRawText.split("\n");
  const newLines = newRawText.split("\n");
  const oldStarts = lineStarts(oldLines);
  const newStarts = lineStarts(newLines);
  const oldIndex = buildTxtChapterIndex(oldRawText);
  const newIndex = buildTxtChapterIndex(newRawText);
  const newClean = newLines.map(cleanChapterText);

  const prevText = cleanChapterText(String(prev.text || ""));
  const prevTitle = String(prev.chapterTitle || "").trim();

  // Where was the reader in the original file?
  let oldLineIndex = -1;
  if (Number.isSafeInteger(prev.txtRawStart)) {
    const hint = prev.txtRawStart as number;
    for (let i = 0; i < oldStarts.length; i++) {
      if (oldStarts[i] === hint) {
        oldLineIndex = i;
        break;
      }
    }
  }
  if (oldLineIndex === -1 && prevText) {
    // Same lookup order as kookit: last occurrence of the saved chapter title,
    // then the paragraph after it, then the first occurrence anywhere.
    let titleLine = -1;
    if (prevTitle) {
      for (let i = oldLines.length - 1; i >= 0; i--) {
        if (cleanChapterText(oldLines[i]) === cleanChapterText(prevTitle)) {
          titleLine = i;
          break;
        }
      }
    }
    if (titleLine > -1) {
      for (let i = titleLine + 1; i < oldLines.length; i++) {
        if (cleanChapterText(oldLines[i]) === prevText) {
          oldLineIndex = i;
          break;
        }
      }
    }
    if (oldLineIndex === -1) {
      oldLineIndex = newClean.length ? oldLines.findIndex((l) => cleanChapterText(l) === prevText) : -1;
    }
  }
  const oldChapter = oldLineIndex > -1 ? chapterAt(oldIndex.chapters, oldLineIndex) : null;
  const oldHeadingLine = oldChapter ? oldChapter.lineIndex : -1;
  const oldParsed =
    oldHeadingLine > -1 ? parseChapterHeading(oldLines[oldHeadingLine]) : null;
  const oldTitle = oldChapter ? oldChapter.label : prevTitle;

  // 1) The exact paragraph survived cleaning: keep the reader on it.
  let newLineIndex = -1;
  let exactParagraph = false;
  if (prevText) {
    const matches: number[] = [];
    for (let i = 0; i < newClean.length; i++) {
      if (newClean[i] && newClean[i] === prevText) matches.push(i);
    }
    if (matches.length === 1) {
      newLineIndex = matches[0];
      exactParagraph = true;
    } else if (matches.length > 1) {
      const inChapter = matches.filter((i) => {
        const chapter = chapterAt(newIndex.chapters, i);
        if (!chapter) return false;
        return (
          sameTitle(chapter.label, oldTitle) ||
          (!!oldParsed &&
            parseChapterHeading(newLines[chapter.lineIndex])?.numKey ===
              oldParsed.numKey)
        );
      });
      const pool = inChapter.length ? inChapter : matches;
      newLineIndex = pool[pool.length - 1];
      exactParagraph = true;
    }
  }

  // 2) Paragraph was rewritten (stitched / ads removed): use the chapter head.
  let chapter: TxtChapter | null = null;
  if (newLineIndex === -1) {
    const candidates = newIndex.chapters;
    chapter =
      candidates.filter((c) => sameTitle(c.label, oldTitle)).pop() || null;
    if (!chapter && oldParsed) {
      chapter =
        candidates
          .filter(
            (c) =>
              parseChapterHeading(newLines[c.lineIndex])?.numKey ===
              oldParsed.numKey
          )
          .pop() || null;
    }
    if (!chapter && prevTitle) {
      chapter =
        candidates.filter((c) => sameTitle(c.label, prevTitle)).pop() || null;
    }
    if (!chapter) {
      return null;
    }
    newLineIndex =
      chapter.bodyLineIndex > -1 ? chapter.bodyLineIndex : chapter.lineIndex;
  } else {
    chapter = chapterAt(newIndex.chapters, newLineIndex);
  }

  const rawStart = newStarts[newLineIndex];
  const sourceMap = buildTxtSourceMap(newRawText);
  const offset = getCanonicalOffsetAtRawStart(sourceMap, rawStart);
  if (offset === null) {
    return null;
  }

  const location: TxtBookLocation = {
    ...prev,
    text: newLines[newLineIndex],
    chapterTitle: chapter ? chapter.label : prevTitle,
    chapterDocIndex: chapter ? String(chapter.index) : "0",
    chapterHref: chapter ? chapter.href : "",
    count: "",
    page: "",
    percentage: "",
    txtOffset: offset,
    txtRawStart: rawStart,
    txtTotalLength: sourceMap.totalLength,
    txtContentHash: await contentHashV1(newRawText),
    txtNormalizeVersion: TXT_NORMALIZE_VERSION,
  };
  // Intra-page anchors describe the old pagination and would fight the offset.
  delete location.cfi;
  delete location.xpath;

  return {
    location,
    chapterTitle: location.chapterTitle as string,
    exactParagraph,
  };
}
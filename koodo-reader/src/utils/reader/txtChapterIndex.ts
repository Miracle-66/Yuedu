/**
 * Chapter heading detection that mirrors kookit's TXT parser
 * (kookit/src/libs/textProcessor.ts, bundled as assets/lib/kookit.min.js).
 *
 * The reader builds its table of contents from these headings, so any code that
 * has to address a chapter by index must count them the same way — including
 * non-numeric headings such as 楔子/序章 and the rule that demotes a heading
 * with no body text below it.
 */

const KEYWORDS = [
  "章",
  "节",
  "回",
  "節",
  "卷",
  "部",
  "輯",
  "辑",
  "話",
  "集",
  "话",
  "篇",
  " ",
  "　",
];

const START_WITH_CHARS = [
  "CHAPTER",
  "Chapter",
  "EPISODE",
  "Episode",
  "序章",
  "前言",
  "声明",
  "写在前面的话",
  "后记",
  "楔子",
  "后序",
  "章节目录",
  "尾声",
  "聲明",
  "引子",
  "序言",
  "题记",
  "开篇",
  "开篇词",
  "卷首",
  "卷首语",
  "引言",
  "导言",
  "入话",
  "写在前面",
  "重要声明",
  "免责声明",
  "版权声明",
  "致读者",
  "特别说明",
  "终章",
  "大结局",
  "完结感言",
  "完结篇",
  "写在后面的话",
  "感言",
  "番外",
  "番外篇",
  "外传",
  "特别篇",
  "特别篇目",
  "附录",
  "小剧场",
  "彩蛋",
  "寫在前面的話",
  "後記",
  "後序",
  "章節目錄",
  "尾聲",
  "題記",
  "開篇",
  "開篇詞",
  "卷首語",
  "導言",
  "入話",
  "寫在前面",
  "重要聲明",
  "免責聲明",
  "版權聲明",
  "致讀者",
  "特別說明",
  "終章",
  "大結局",
  "完結感言",
  "完結篇",
  "寫在後面的話",
  "外傳",
  "特別篇",
  "特別篇目",
  "附錄",
  "小劇場",
];

const CN_NUM =
  /^[零一二三四五六七八九十百千万亿兆廿卅拾佰仟壹贰叁肆伍陆柒捌玖两萬兩]+$/;

export const cleanChapterText = (str: string): string =>
  str
    .trim()
    .replace(/(\r\n|\n|\r|\t)/gm, "")
    .substring(0, 100)
    .split("")
    .filter((c) => c !== "=" && c !== "-" && c !== "_" && c !== "+")
    .join("");

/**
 * 正文里“第一节课…”“第二回合…”“这第一篇…”这类句子不是章节标题：
 * 关键字后面必须是分隔符或短标题，不能直接接续成词、接标点或接长句。
 * 与 kookit textProcessor.ts 的 titleBoundaryOK 保持一致。
 */
const titleBoundaryOK = (line: string, keyword: string, end: number): boolean => {
  if (keyword === " " || keyword === "\u3000") return true;
  const rest = line.substring(end);
  if (rest === "") return true;
  if (/^[ \t\u3000：:·、.．\-—–~～(（【\[]/.test(rest)) return true;
  if (/^[，。；！？、：”’」』）】,.!?;:]/.test(rest)) return false;
  if (keyword === "回" && /^[合应记忆]/.test(rest)) return false;
  if (keyword === "节" && /^课/.test(rest)) return false;
  if (keyword === "部" && /^分/.test(rest)) return false;
  if (keyword === "篇" && /^章/.test(rest)) return false;
  if (rest.length > 30) return false;
  if (/[。！？]$/.test(rest) && rest.length > 12) return false;
  return true;
};

const startWithDI = (line: string): boolean => {
  for (const keyword of KEYWORDS) {
    const end = line.indexOf(keyword);
    if (end < 1) continue;
    const middle = line.substring(1, end).trim();
    if (
      (CN_NUM.test(middle) || /^[0-9\uff10-\uff19]+$/.test(middle)) &&
      titleBoundaryOK(line, keyword, end + keyword.length)
    ) {
      return true;
    }
  }
  return false;
};

const startWithJUAN = (line: string): boolean => {
  let regExp =
    /^[\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07\u842c\u96f6]+$/;
  if (
    regExp.test(line.substring(1, line.indexOf(" "))) ||
    /^\d+$/.test(line.substring(1, line.indexOf(" ")))
  )
    return true;
  if (
    regExp.test(line.substring(1, line.indexOf("　"))) ||
    /^\d+$/.test(line.substring(1, line.indexOf("　")))
  )
    return true;
  if (
    regExp.test(line.substring(1, line.indexOf("·"))) ||
    /^\d+$/.test(line.substring(1, line.indexOf("·")))
  )
    return true;
  if (regExp.test(line.substring(1)) || /^\d+$/.test(line.substring(1)))
    return true;
  return false;
};

/**
 * “你忘了第九章的剧情吗？”这类正文引用不是标题：
 * “第”不在行首时，前面只允许【（之类的包裹符号，不能是引号或动词短语。
 */
const chapterPrefixOK = (line: string, at: number): boolean => {
  if (at <= 0) return true;
  const prefix = line.substring(0, at);
  if (prefix.length > 2) return false;
  return !/[“”‘’「」『』"'了是在到过见忘]/.test(prefix);
};

/** Same predicate as kookit isTitle with the default (empty) parser regex. */
export const isChapterHeading = (line: string): boolean => {
  const cleaned = cleanChapterText(line);
  if (!cleaned || cleaned.length >= 50) return false;
  if (START_WITH_CHARS.some((prefix) => cleaned.startsWith(prefix))) return true;
  if (cleaned.startsWith("第") && startWithDI(cleaned)) return true;
  if (cleaned.startsWith("卷") && startWithJUAN(cleaned)) return true;
  const at = cleaned.indexOf("第");
  return (
    at > -1 &&
    cleaned.lastIndexOf("第") < 7 &&
    chapterPrefixOK(cleaned, at) &&
    startWithDI(cleaned.substring(at))
  );
};

export interface TxtChapter {
  /** Index inside the reader's chapterDocList. */
  index: number;
  /** Trimmed heading text, identical to the reader's chapter label. */
  label: string;
  href: string;
  /** Raw offset of the heading line. */
  rawStart: number;
  /** Line index of the heading. */
  lineIndex: number;
  /** Raw offset of the first body line after the heading (-1 when empty). */
  bodyRawStart: number;
  bodyLineIndex: number;
}

export interface TxtChapterIndex {
  chapters: TxtChapter[];
  /** Heading line indexes that were demoted to body text (no body below). */
  demoted: Set<number>;
}

/**
 * Build the chapter list for a raw TXT string, applying kookit's degrade rule.
 * Lines are split on "\n" exactly like kookit indexTxtLines.
 */
export function buildTxtChapterIndex(rawText: string): TxtChapterIndex {
  const lines = rawText.split("\n");
  const rawStarts: number[] = new Array(lines.length);
  let cursor = 0;
  for (let i = 0; i < lines.length; i++) {
    rawStarts[i] = cursor;
    cursor += lines[i].length + 1;
  }
  const headingFlags = lines.map((line) => !!line && isChapterHeading(line));
  const demoted = new Set<number>();
  const chapters: TxtChapter[] = [];
  let pending = -1;
  let hasContent = false;
  let firstBodyLine = -1;
  for (let i = 0; i < lines.length; i++) {
    if (headingFlags[i] && cleanChapterText(lines[i])) {
      if (pending !== -1 && !hasContent) {
        demoted.add(pending);
        chapters.pop();
      }
      chapters.push({
        index: 0,
        label: lines[i].trim(),
        href: "",
        rawStart: rawStarts[i],
        lineIndex: i,
        bodyRawStart: -1,
        bodyLineIndex: -1,
      });
      pending = i;
      hasContent = false;
    } else if (lines[i].trim() !== "") {
      hasContent = true;
      if (firstBodyLine === -1) firstBodyLine = i;
      if (chapters.length && chapters[chapters.length - 1].bodyLineIndex === -1) {
        const last = chapters[chapters.length - 1];
        last.bodyLineIndex = i;
        last.bodyRawStart = rawStarts[i];
      }
    }
  }
  if (pending !== -1 && !hasContent) {
    demoted.add(pending);
    chapters.pop();
  }
  // kookit splits the book at markers placed before each surviving heading and
  // drops empty blocks, so body text above the first heading becomes its own
  // label-less chapter and shifts every later index by one.
  if (firstBodyLine > -1 && (!chapters.length || firstBodyLine < chapters[0].lineIndex)) {
    chapters.unshift({
      index: 0,
      label: "",
      href: "",
      rawStart: rawStarts[firstBodyLine],
      lineIndex: firstBodyLine,
      bodyRawStart: rawStarts[firstBodyLine],
      bodyLineIndex: firstBodyLine,
    });
  }
  chapters.forEach((chapter, index) => {
    chapter.index = index;
    chapter.href = "title" + index;
  });
  return { chapters, demoted };
}
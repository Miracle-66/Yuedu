export const TXT_NORMALIZE_VERSION = 1;

export function normalizeV1(text: string): string {
  return text.replace(/^\uFEFF/u, "").replace(/[\r\n\t \u3000]/gu, "");
}

function isHighSurrogate(text: string, index: number): boolean {
  const code = text.charCodeAt(index);
  return code >= 0xd800 && code <= 0xdbff;
}

function isLowSurrogate(text: string, index: number): boolean {
  const code = text.charCodeAt(index);
  return code >= 0xdc00 && code <= 0xdfff;
}

function isRemovedWhitespace(code: number): boolean {
  return (
    code === 0x0d ||
    code === 0x0a ||
    code === 0x09 ||
    code === 0x20 ||
    code === 0x3000
  );
}

function assertBoundary(text: string, offset: number): void {
  if (
    !Number.isSafeInteger(offset) ||
    offset < 0 ||
    offset > text.length ||
    (offset > 0 &&
      offset < text.length &&
      isHighSurrogate(text, offset - 1) &&
      isLowSurrogate(text, offset))
  ) {
    throw new RangeError("Invalid UTF-16 boundary");
  }
}

export function toRawOffset(rawText: string, canonicalOffset: number): number {
  assertBoundary(normalizeV1(rawText), canonicalOffset);
  let kept = 0;
  for (let i = 0; i < rawText.length; i++) {
    if (
      (i === 0 && rawText[i] === "\uFEFF") ||
      isRemovedWhitespace(rawText.charCodeAt(i))
    ) {
      continue;
    }
    if (kept === canonicalOffset) {
      return i;
    }
    kept++;
  }
  return rawText.length;
}

export function toCanonicalOffset(rawText: string, rawOffset: number): number {
  assertBoundary(rawText, rawOffset);
  return normalizeV1(rawText.slice(0, rawOffset)).length;
}

export interface TxtSourceMap {
  rawStarts: number[];
  canonicalStarts: number[];
  totalLength: number;
}

export function buildTxtSourceMap(rawText: string): TxtSourceMap {
  let lines = rawText.split("\n");
  if (lines.length === 1) {
    lines = rawText.split("\r");
  }
  const rawStarts = new Array<number>(lines.length);
  const canonicalStarts = new Array<number>(lines.length);
  let rawStart = 0;
  let canonicalCount = 0;
  for (let i = 0; i < lines.length; i++) {
    rawStarts[i] = rawStart;
    canonicalStarts[i] = canonicalCount;
    const line = lines[i];
    for (let j = 0; j < line.length; j++) {
      const code = line.charCodeAt(j);
      if (
        (rawStart + j === 0 && code === 0xfeff) ||
        isRemovedWhitespace(code)
      ) {
        continue;
      }
      canonicalCount++;
    }
    rawStart += line.length + 1;
  }
  return { rawStarts, canonicalStarts, totalLength: canonicalCount };
}

export function getCanonicalOffsetAtRawStart(
  sourceMap: TxtSourceMap,
  rawStart: number
): number | null {
  let lo = 0;
  let hi = sourceMap.rawStarts.length - 1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    const start = sourceMap.rawStarts[mid];
    if (start === rawStart) {
      return sourceMap.canonicalStarts[mid];
    }
    if (start < rawStart) {
      lo = mid + 1;
    } else {
      hi = mid - 1;
    }
  }
  return null;
}

export function getRawStartAtCanonicalOffset(
  sourceMap: TxtSourceMap,
  canonicalOffset: number
): number | null {
  if (
    !Number.isSafeInteger(canonicalOffset) ||
    canonicalOffset < 0 ||
    canonicalOffset >= sourceMap.totalLength ||
    sourceMap.rawStarts.length === 0
  ) {
    return null;
  }
  let lo = 0;
  let hi = sourceMap.canonicalStarts.length - 1;
  let index = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    if (sourceMap.canonicalStarts[mid] <= canonicalOffset) {
      index = mid;
      lo = mid + 1;
    } else {
      hi = mid - 1;
    }
  }
  return index === -1 ? null : sourceMap.rawStarts[index];
}

export async function contentHashV1(rawText: string): Promise<string> {
  const text = normalizeV1(rawText);
  const digest = await globalThis.crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(text)
  );
  return Array.from(new Uint8Array(digest), (byte) =>
    byte.toString(16).padStart(2, "0")
  ).join("");
}

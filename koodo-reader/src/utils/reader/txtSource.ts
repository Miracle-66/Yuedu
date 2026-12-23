import BookModel from "../../models/Book";
import BookUtil from "../file/bookUtil";
import {
  TxtSourceMap,
  buildTxtSourceMap,
  getCanonicalOffsetAtRawStart,
} from "./txtLocation";

interface TxtSourceData {
  rawText: string;
  sourceMap: TxtSourceMap;
}

let cachedSource: { cacheKey: string; data: TxtSourceData } | null = null;

const getCacheKey = (book: BookModel) =>
  `${book.key}|${book.charset || ""}|${book.path || ""}`;

export async function loadTxtSource(book: BookModel) {
  if (book.format?.toLowerCase() !== "txt") {
    return null;
  }
  const cacheKey = getCacheKey(book);
  if (cachedSource?.cacheKey === cacheKey) {
    return cachedSource.data;
  }
  const result = await BookUtil.fetchBook(
    book.key,
    book.format.toLowerCase(),
    true,
    book.path
  );
  if (!(result instanceof ArrayBuffer)) {
    return null;
  }
  const rawText = new TextDecoder(book.charset || "utf-8").decode(
    new Uint8Array(result)
  );
  const data: TxtSourceData = {
    rawText,
    sourceMap: buildTxtSourceMap(rawText),
  };
  cachedSource = { cacheKey, data };
  return data;
}

export function getCachedTxtCanonicalOffset(
  book: BookModel,
  rawStart: number
) {
  if (cachedSource?.cacheKey !== getCacheKey(book)) {
    return null;
  }
  const offset = getCanonicalOffsetAtRawStart(
    cachedSource.data.sourceMap,
    rawStart
  );
  if (offset === null) {
    return null;
  }
  return {
    offset,
    totalLength: cachedSource.data.sourceMap.totalLength,
  };
}

export function clearTxtSourceCache(bookKey?: string) {
  if (!bookKey || cachedSource?.cacheKey.startsWith(`${bookKey}|`)) {
    cachedSource = null;
  }
}

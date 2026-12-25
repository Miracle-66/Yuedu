import { beforeEach, describe, expect, it, vi } from "vitest";

const deleted: string[] = ["book-trash"];

vi.mock("react-device-detect", () => ({ isElectron: true }));
vi.mock("../assets/lib/kookit.min", () => ({ Kookit: {}, BookHelper: {} }));
vi.mock("../assets/lib/kookit-extra-browser.min", () => ({
  ConfigService: {
    getItem: () => "",
    getReaderConfig: () => "",
    getAllListConfig: (name: string) =>
      name === "deletedBooks" ? deleted.slice() : [],
  },
  CollectionUtil: class {
    isCollection(key: string) {
      return String(key).startsWith("shelf-");
    }
  },
  CommonTool: { databaseList: [] },
  KookitConfig: { ConvertLangMap: {} },
  SyncUtil: {},
}));
vi.mock("./file/bookUtil", () => ({
  default: { getBookPath: (record: any) => record?.resolvedPath || "" },
}));
vi.mock("./storage/databaseService", () => ({
  default: { getAllRecords: vi.fn(async () => []) },
}));
vi.mock("./reader/txtProgressSync", () => ({
  setTxtSyncGate: () => undefined,
  setTxtSyncNamespace: () => undefined,
}));
// eslint-disable-next-line import/first
import { listActiveBooks } from "./common";

const existsSync = vi.fn((p: string) => p !== "D:/gone.txt");

const reasonOf = (rejected: { key: string; reason: string }[], key: string) =>
  rejected.find((item) => item.key === key)?.reason;

describe("active library boundary", () => {
  beforeEach(() => {
    existsSync.mockClear();
    (globalThis as any).window = { electronAPI: { fs: { existsSync } } };
  });

  it("carries one reason per skipped record", async () => {
    const { candidates, rejected } = await listActiveBooks("transfer", [
      { key: "book-txt", name: "正文", format: "TXT", resolvedPath: "D:/a.txt" },
      { key: "shelf-classic", name: "书架", format: "TXT" },
      { key: "book-trash", name: "回收站书", format: "TXT", resolvedPath: "D:/t.txt" },
      { key: "book-pending", name: "待索引", path: "D:/p.txt" },
      { key: "book-epub", name: "epub", format: "EPUB", resolvedPath: "D:/e.epub" },
      { key: "book-gone", name: "待重绑", format: "TXT", resolvedPath: "D:/gone.txt" },
      { key: "book-noPath", name: "无路径", format: "TXT" },
    ]);

    expect(candidates.map((item) => item.record.key)).toEqual(["book-txt"]);
    expect(candidates[0].path).toBe("D:/a.txt");
    expect(reasonOf(rejected, "shelf-classic")).toBe("collection");
    expect(reasonOf(rejected, "book-trash")).toBe("trash");
    expect(reasonOf(rejected, "book-pending")).toBe("no_metadata");
    expect(reasonOf(rejected, "book-epub")).toBe("not_txt");
    expect(reasonOf(rejected, "book-gone")).toBe("file_missing");
    expect(reasonOf(rejected, "book-noPath")).toBe("no_file");
  });

  it("reports an unreadable file instead of dropping the record silently", async () => {
    existsSync.mockImplementationOnce(() => {
      throw new Error("EPERM");
    });
    const { candidates, rejected } = await listActiveBooks("clean", [
      { key: "book-locked", name: "占用中", format: "TXT", resolvedPath: "D:/locked.txt" },
    ]);
    expect(candidates).toEqual([]);
    expect(rejected).toEqual([
      { key: "book-locked", name: "占用中", reason: "file_unreadable" },
    ]);
  });

  it("keeps non-txt records for purposes that are not txt-only", async () => {
    const { candidates, rejected } = await listActiveBooks("export", [
      { key: "book-epub", name: "epub", format: "EPUB", resolvedPath: "D:/e.epub" },
      { key: "book-txt", name: "正文", format: "TXT", resolvedPath: "D:/a.txt" },
    ]);
    expect(candidates.map((item) => item.record.key)).toEqual([
      "book-epub",
      "book-txt",
    ]);
    expect(rejected).toEqual([]);
  });

  it("falls back to the original file only when transferring", async () => {
    const linked = [
      { key: "book-link", name: "外链书", format: "TXT", path: "E:/novel.txt" },
    ];
    const transfer = await listActiveBooks("transfer", linked);
    const clean = await listActiveBooks("clean", linked);

    expect(transfer.candidates.map((item) => item.path)).toEqual([
      "E:/novel.txt",
    ]);
    expect(clean.candidates).toEqual([]);
    expect(reasonOf(clean.rejected, "book-link")).toBe("no_file");
  });
});

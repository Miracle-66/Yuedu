import { beforeEach, describe, expect, it, vi } from "vitest";

const invoke = vi.fn();
vi.stubGlobal("window", { electronAPI: { invoke } });

vi.mock("react-device-detect", () => ({ isElectron: true }));
vi.mock("../common", () => ({
  listActiveBooks: vi.fn(),
  vexComfirmAsync: vi.fn(),
}));

// eslint-disable-next-line import/first
import { listActiveBooks, vexComfirmAsync } from "../common";
// eslint-disable-next-line import/first
import {
  getLanTransferStatus,
  startLanTransferWithBooks,
  stopLanTransfer,
} from "./lanTransfer";

const t = (key: string, options?: Record<string, unknown>) =>
  key.replace(/\{\{(\w+)\}\}/g, (_match, name: string) =>
    String(options?.[name] ?? "")
  );

const txtBook = (key: string) => ({
  record: { key, name: key, format: "TXT", charset: "utf-8" },
  path: `D:/Library/book/${key}.txt`,
});

const mockedSelect = listActiveBooks as ReturnType<typeof vi.fn>;
const mockedConfirm = vexComfirmAsync as ReturnType<typeof vi.fn>;

beforeEach(() => {
  invoke.mockReset();
  mockedSelect.mockReset();
  mockedConfirm.mockReset();
  mockedConfirm.mockResolvedValue(true);
});

describe("startLanTransferWithBooks", () => {
  it("refuses an empty selection with the excluded count and reasons", async () => {
    mockedSelect.mockResolvedValue({
      candidates: [],
      rejected: [
        { key: "trash-1", name: "trash-1", reason: "trash" },
        { key: "trash-2", name: "trash-2", reason: "trash" },
        { key: "epub-1", name: "epub-1", reason: "not_txt" },
      ],
    });

    const result = await startLanTransferWithBooks([], t);

    expect(result).toEqual({
      started: false,
      count: 0,
      message: "No shareable TXT book in the library (3 excluded)",
    });
    expect(mockedConfirm).not.toHaveBeenCalled();
    expect(invoke).not.toHaveBeenCalled();
  });

  it("refuses a selection that only holds recycle bin books", async () => {
    mockedSelect.mockResolvedValue({
      candidates: [txtBook("book-1")],
      rejected: [
        { key: "trash-1", name: "trash-1", reason: "trash" },
        { key: "trash-2", name: "trash-2", reason: "trash" },
      ],
    });

    const result = await startLanTransferWithBooks(["trash-1", "trash-2"], t);

    expect(result.started).toBe(false);
    expect(result.count).toBe(0);
    expect(result.message).toBe(
      "None of the selected books can be shared (2 excluded: 2 Recycle bin)"
    );
    expect(invoke).not.toHaveBeenCalled();
  });

  it("shares only the selected candidates and reports the LAN urls", async () => {
    mockedSelect.mockResolvedValue({
      candidates: [txtBook("book-1"), txtBook("book-2")],
      rejected: [{ key: "trash-1", name: "trash-1", reason: "trash" }],
    });
    invoke.mockResolvedValue({
      port: 8999,
      pairCode: "ABCD1234",
      urls: ["http://192.168.1.5:8999", "http://192.168.1.6:8999"],
    });

    const result = await startLanTransferWithBooks(["book-2"], t);

    expect(result.started).toBe(true);
    expect(result.count).toBe(1);
    expect(result.message).toContain("http://192.168.1.5:8999");
    expect(result.message).toContain("http://192.168.1.6:8999");
    expect(result.message).toContain("ABCD1234");
    expect(invoke).toHaveBeenCalledWith("lan-transfer-start", {
      books: [{ name: "book-2", path: "D:/Library/book/book-2.txt", encoding: "utf-8" }],
    });
  });

  it("does not start when the confirmation is dismissed", async () => {
    mockedSelect.mockResolvedValue({
      candidates: [txtBook("book-1")],
      rejected: [],
    });
    mockedConfirm.mockResolvedValue(false);

    const result = await startLanTransferWithBooks(["book-1"], t);

    expect(result.started).toBe(false);
    expect(result.message).toBe("");
    expect(invoke).not.toHaveBeenCalled();
  });
});

describe("lan transfer ipc wrappers", () => {
  it("reads and stops the running transfer through the shared channels", async () => {
    invoke.mockResolvedValue({ port: 8999, urls: ["http://192.168.1.5:8999"] });

    await expect(getLanTransferStatus()).resolves.toEqual({
      port: 8999,
      urls: ["http://192.168.1.5:8999"],
    });
    await expect(stopLanTransfer()).resolves.toBe(true);
    expect(invoke).toHaveBeenNthCalledWith(1, "lan-transfer-status");
    expect(invoke).toHaveBeenNthCalledWith(2, "lan-transfer-stop");
  });

  it("swallows ipc failures instead of throwing into the shelf", async () => {
    invoke.mockRejectedValue(new Error("IPC channel is not allowed"));

    await expect(getLanTransferStatus()).resolves.toBeNull();
    await expect(stopLanTransfer()).resolves.toBe(false);
  });
});

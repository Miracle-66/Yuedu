import { beforeEach, describe, expect, it, vi } from "vitest";

const store = new Map<string, string>();
const storageStub = {
  getItem: (key: string) => (store.has(key) ? store.get(key)! : null),
  setItem: (key: string, value: string) => void store.set(key, String(value)),
  removeItem: (key: string) => void store.delete(key),
  clear: () => store.clear(),
};
(globalThis as any).localStorage = storageStub;
(globalThis as any).sessionStorage = storageStub;

vi.mock("react-device-detect", () => ({ isElectron: true }));
vi.mock("../assets/lib/kookit.min", () => ({ Kookit: {}, BookHelper: {} }));
vi.mock("../assets/lib/kookit-extra-browser.min", () => ({
  ConfigService: {
    getItem: (name: string) =>
      (globalThis as any).localStorage.getItem(name) ?? "",
    setItem: (name: string, value: string) =>
      (globalThis as any).localStorage.setItem(name, value),
    getReaderConfig: () => "",
    getAllListConfig: () => [],
  },
  CollectionUtil: class {},
  CommonTool: { databaseList: ["books", "notes"] },
  KookitConfig: { ConvertLangMap: {} },
  SyncUtil: {},
}));
vi.mock("localforage", () => ({ default: { clear: () => Promise.resolve() } }));
// eslint-disable-next-line import/first
import { clearAllData } from "./common";

const DEFAULT_PATH = "C:/Default/data";
const invoke = vi.fn();
const rmSync = vi.fn();
const existsSync = vi.fn(() => true);

describe("clear all data target", () => {
  beforeEach(() => {
    store.clear();
    invoke.mockReset();
    rmSync.mockReset();
    existsSync.mockReset();
    existsSync.mockReturnValue(true);
    store.set("storageLocation", "D:/Library");
    (globalThis as any).window = {
      electronAPI: {
        fs: { existsSync, rmSync },
        sendSync: () => DEFAULT_PATH,
        invoke: (channel: string, payload: unknown) =>
          invoke(channel, payload) ?? Promise.resolve(),
      },
    };
  });

  it("closes and deletes the configured library, not the post-wipe fallback", async () => {
    await clearAllData();

    expect(existsSync).toHaveBeenCalledWith("D:/Library");
    expect(rmSync).toHaveBeenCalledWith(
      "D:/Library",
      expect.objectContaining({ recursive: true })
    );
    expect(invoke.mock.calls.filter((c) => c[0] === "close-database")).toEqual([
      ["close-database", { dbName: "books", storagePath: "D:/Library" }],
      ["close-database", { dbName: "notes", storagePath: "D:/Library" }],
    ]);
    expect(rmSync).not.toHaveBeenCalledWith(DEFAULT_PATH, expect.anything());
    expect(invoke).toHaveBeenCalledWith("clear-all-data", {});
    expect(storageStub.getItem("storageLocation")).toBeNull();
  });

  it("falls back to the main process folder when no library was chosen", async () => {
    store.delete("storageLocation");
    await clearAllData();
    expect(rmSync).toHaveBeenCalledWith(
      DEFAULT_PATH,
      expect.objectContaining({ recursive: true })
    );
  });
});

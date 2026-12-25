import { beforeEach, describe, expect, it, vi } from "vitest";

const config: Record<string, string> = {};
const lists: Record<string, string[]> = {};
const gateCalls: ((key: string) => boolean)[] = [];
const namespaces: string[] = [];

vi.mock("../assets/lib/kookit.min", () => ({ Kookit: {}, BookHelper: {} }));
vi.mock("../assets/lib/kookit-extra-browser.min", () => ({
  ConfigService: {
    getReaderConfig: (name: string) => config[name] ?? "",
    getAllListConfig: (name: string) => lists[name] ?? [],
    getItem: (name: string) => config[name] ?? "",
  },
  CollectionUtil: class {},
  CommonTool: { databaseList: [] },
  KookitConfig: { ConvertLangMap: {} },
  SyncUtil: {},
}));
vi.mock("./reader/txtProgressSync", () => ({
  setTxtSyncGate: (gate: (key: string) => boolean) => {
    gateCalls.push(gate);
  },
  setTxtSyncNamespace: (namespace: string) => {
    namespaces.push(namespace);
  },
}));
// eslint-disable-next-line import/first
import { applyTxtSyncPolicy, isTxtSyncEnabled } from "./common";

const allowed = (key: string) => gateCalls[gateCalls.length - 1](key);

describe("txt sync policy", () => {
  beforeEach(() => {
    for (const key of Object.keys(config)) delete config[key];
    for (const key of Object.keys(lists)) delete lists[key];
    gateCalls.length = 0;
    namespaces.length = 0;
    config.storageLocation = "D:/Library";
    applyTxtSyncPolicy();
  });

  it("is on unless the user turned it off", () => {
    expect(isTxtSyncEnabled()).toBe(true);
    expect(applyTxtSyncPolicy()).toBe(true);
    expect(allowed("book-1")).toBe(true);
  });

  it("refuses every book while the master switch is off", () => {
    config.txtSyncEnabled = "no";
    applyTxtSyncPolicy();
    expect(allowed("book-1")).toBe(false);
  });

  it("reads the master switch at request time", () => {
    config.txtSyncEnabled = "no";
    expect(allowed("book-1")).toBe(false);
    config.txtSyncEnabled = "yes";
    expect(allowed("book-1")).toBe(true);
  });

  it("excludes books that are in the recycle bin", () => {
    lists.deletedBooks = ["book-2"];
    applyTxtSyncPolicy();
    expect(allowed("book-2")).toBe(false);
    expect(allowed("book-1")).toBe(true);
  });

  it("applies recycle bin changes without re-running the policy", () => {
    lists.deletedBooks = [];
    expect(allowed("book-1")).toBe(true);
    lists.deletedBooks = ["book-1"];
    expect(allowed("book-1")).toBe(false);
  });

  it("binds the queue to the opened library", () => {
    expect(namespaces).toEqual(["D:/Library"]);
    config.storageLocation = "D:/Other";
    applyTxtSyncPolicy();
    expect(namespaces).toEqual(["D:/Library", "D:/Other"]);
  });
});

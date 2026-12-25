import { describe, expect, it, vi } from "vitest";

vi.mock("../assets/lib/kookit.min", () => ({ Kookit: {}, BookHelper: {} }));
vi.mock("../assets/lib/kookit-extra-browser.min", () => ({
  ConfigService: {
    getReaderConfig: () => "",
    getAllListConfig: () => [],
    getItem: () => "",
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
// eslint-disable-next-line import/first
import { buildDeletePlan } from "./common";

const base = {
  mode: "home",
  isSelectBook: false,
  selectedBooks: [] as string[],
  currentBookKey: "book-1",
  isDeleteShelfBook: false,
  isDisableTrashBin: false,
  isDeleteAllBooksInTrash: false,
  confirmDeleteOriginal: false,
  confirmClearTrash: false,
};

describe("delete plan", () => {
  it("never escalates leaving a shelf into a purge", () => {
    for (const isDisableTrashBin of [false, true]) {
      for (const confirmDeleteOriginal of [false, true]) {
        const plan = buildDeletePlan({
          ...base,
          mode: "shelf",
          isDisableTrashBin,
          confirmDeleteOriginal,
        });
        expect(plan.action).toBe("remove_from_shelf");
        expect(plan.deleteOriginalFiles).toBe(false);
        expect(plan.bookKeys).toEqual(["book-1"]);
      }
    }
  });

  it("separates collection placeholders from real books", () => {
    const plan = buildDeletePlan({
      ...base,
      isSelectBook: true,
      selectedBooks: ["book-1", "shelf-MyClassics", "book-2"],
      isDisableTrashBin: true,
    });
    expect(plan.bookKeys).toEqual(["book-1", "book-2"]);
    expect(plan.collectionKeys).toEqual(["shelf-MyClassics"]);
  });

  it("deletes the book itself only when the shelf option asks for it", () => {
    const plan = buildDeletePlan({ ...base, mode: "shelf", isDeleteShelfBook: true });
    expect(plan.action).toBe("move_to_trash");
  });

  it("keeps trash moves away from originals", () => {
    const plan = buildDeletePlan({ ...base, confirmDeleteOriginal: true });
    expect(plan.action).toBe("move_to_trash");
    expect(plan.deleteOriginalFiles).toBe(false);
  });

  it("purges only the selected ids when the trash bin is disabled", () => {
    const plan = buildDeletePlan({
      ...base,
      isSelectBook: true,
      selectedBooks: ["book-1", "book-2"],
      isDisableTrashBin: true,
      confirmDeleteOriginal: true,
    });
    expect(plan.action).toBe("permanent");
    expect(plan.bookKeys).toEqual(["book-1", "book-2"]);
    expect(plan.deleteOriginalFiles).toBe(true);
  });

  it("purges books opened from the recycle bin with this-session consent", () => {
    const withoutConsent = buildDeletePlan({ ...base, mode: "trash" });
    expect(withoutConsent.action).toBe("permanent");
    expect(withoutConsent.deleteOriginalFiles).toBe(false);
    const withConsent = buildDeletePlan({
      ...base,
      mode: "trash",
      confirmDeleteOriginal: true,
    });
    expect(withConsent.deleteOriginalFiles).toBe(true);
  });

  it("requires an explicit confirmation before emptying the recycle bin", () => {
    const unconfirmed = buildDeletePlan({
      ...base,
      mode: "trash",
      isDeleteAllBooksInTrash: true,
      confirmDeleteOriginal: true,
    });
    expect(unconfirmed.action).toBe("move_to_trash");
    expect(unconfirmed.deleteOriginalFiles).toBe(false);
    const confirmed = buildDeletePlan({
      ...base,
      mode: "trash",
      isDeleteAllBooksInTrash: true,
      confirmDeleteOriginal: true,
      confirmClearTrash: true,
    });
    expect(confirmed.action).toBe("clear_trash");
    expect(confirmed.deleteOriginalFiles).toBe(true);
  });
});

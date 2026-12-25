import { describe, expect, it } from "vitest";
import { isDeviceLocalConfigKey } from "./deviceLocalConfig";

describe("isDeviceLocalConfigKey", () => {
  it("keeps security switches out of portable config", () => {
    expect(isDeviceLocalConfigKey("allowScriptBooks")).toBe(true);
  });

  it("keeps the library path of this machine out of portable config", () => {
    expect(isDeviceLocalConfigKey("storageLocation")).toBe(true);
  });

  it("keeps the TXT sync server, device id and pending queue out of portable config", () => {
    expect(isDeviceLocalConfigKey("yuedu.txtSync.config")).toBe(true);
    expect(
      isDeviceLocalConfigKey("yuedu.txtSync.state.D:/Library")
    ).toBe(true);
  });

  it("still imports ordinary reading preferences", () => {
    for (const key of [
      "theme",
      "fontSize",
      "lang",
      "txtSyncEnabled",
      "isEnableKoReaderSync",
      "yueduHarnessMarker",
    ]) {
      expect(isDeviceLocalConfigKey(key)).toBe(false);
    }
  });
});

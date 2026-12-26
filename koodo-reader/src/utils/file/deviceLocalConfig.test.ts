import { describe, expect, it } from "vitest";
import { isDeviceLocalConfigKey,portableConfig } from "./deviceLocalConfig";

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

  it('isolates nested device switches in both directions',()=>{
    const input={fontSize:17,txtSyncEnabled:'no',localTxtSync:'yes',isEnableKoReaderSync:'yes'};
    for(const k of ['txtSyncEnabled','localTxtSync','isEnableKoReaderSync']) expect(isDeviceLocalConfigKey(k)).toBe(true);
    expect(portableConfig('readerConfig',input)).toEqual({fontSize:17});
    expect(portableConfig('readerConfig',JSON.stringify(input))).toBe('{"fontSize":17}');
    expect(portableConfig('readerConfig',input,{txtSyncEnabled:'yes'})).toEqual({fontSize:17,txtSyncEnabled:'yes'});
  });
  it("still imports ordinary reading preferences", () => {
    for (const key of [
      "theme",
      "fontSize",
      "lang",
      "yueduHarnessMarker",
    ]) {
      expect(isDeviceLocalConfigKey(key)).toBe(false);
    }
  });
});

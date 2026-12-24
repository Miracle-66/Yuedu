import { describe, expect, it } from "vitest";
import { applyTxtCleanRules, defaultTxtCleanRules } from "./txtCleanRules";

describe("txtCleanRules", () => {
  it("removes site ads, watermarks and duplicate headings", () => {
    const input = [
      "第1章 开始",
      "",
      "    第1章 开始",
      "    正文内容。",
      "    免费阅读.",
      "(看完记得收藏书签方便下次阅读!)",
      "首+发 正文继续。",
      "无错版本在6x9x书x吧读！6x9书一吧首一发一本小说。读",
      "    正文结尾。(本章完)",
      "",
    ].join("\r\n");
    const result = applyTxtCleanRules(input, defaultTxtCleanRules());
    expect(result.changed).toBe(true);
    expect(result.errors).toEqual([]);
    expect(result.text).toContain("第1章 开始");
    expect(result.text.match(/第1章 开始/g)?.length).toBe(1);
    expect(result.text).toContain("正文继续。");
    expect(result.text).not.toContain("免费阅读");
    expect(result.text).not.toContain("看完记得");
    expect(result.text).not.toContain("本章完");
    expect(result.text).not.toContain("6x9");
    expect(result.text).not.toContain("首+发");
  });
});

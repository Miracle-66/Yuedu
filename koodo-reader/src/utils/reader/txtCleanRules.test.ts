import { describe, expect, it } from "vitest";
import { applyTxtCleanRules, cleanTxtContent, defaultTxtCleanRules } from "./txtCleanRules";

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

describe("txtCleanRules structural pass", () => {
  it("merges stacked headings and keeps the column-0 chapter number (not the indented leftover number)", () => {
    const input = [
      "第4章 苦尽甘来",
      "",
      "    第4章 正文内容。",
      "",
      "------------",
      "",
      "第5章 终于来了",
      "",
      "    第2章 终于来了",
      "",
      "    贺灵川只要动动眼神，就有一枚金丝小枣送到嘴边。",
      "",
      "------------",
      "",
      "第9章 钱不能花得太少",
      "",
      "    第6章 第6-7章 钱不能花得太少",
      "",
      "    对于妖怪和部分人类来说，这些肉干就是美味的小零嘴。",
    ].join("\r\n");
    const result = cleanTxtContent(input, defaultTxtCleanRules());
    expect(result.errors).toEqual([]);
    expect(result.text).toContain("第5章 终于来了");
    expect(result.text).toContain("第9章 钱不能花得太少");
    expect(result.text).not.toContain("第2章 终于来了");
    expect(result.text).not.toContain("第6-7章");
    expect(result.text).not.toContain("------------");
    expect(result.text).toContain("贺灵川只要动动眼神");
  });

  it("stitches (本章未完) page breaks and removes cross-page repeated titles without losing half-sentences", () => {
    const input = [
      "------------",
      "",
      "第233章 孙红叶的建言",
      "",
      "    第一段正文开始。",
      "",
      "    “两天前北边乌(本章未完！)",
      "",
      "    第233章 孙红叶的建言",
      "",
      "    涂镇附近发现敌踪，消息传过来了。”",
      "",
      "    看《仙人消失之后》最快更新请浏览器输入--到进行查看",
      "",
      "    第233章 孙红叶的建言",
      "",
      "    下一段继续。",
    ].join("\r\n");
    const result = cleanTxtContent(input, defaultTxtCleanRules());
    const headings = result.text
      .split("\r\n")
      .filter((l) => l.trim().startsWith("第233章"));
    expect(headings.length).toBe(1);
    expect(result.text).toContain("“两天前北边乌涂镇附近发现敌踪，消息传过来了。”");
    expect(result.text).not.toContain("本章未完");
    expect(result.text).not.toContain("最快更新");
    expect(result.text).toContain("下一段继续。");
  });

  it("deqixs style: prefers the 1-space-indent clean heading and recovers glued first sentence back to body", () => {
    const input = [
      " 第5章 采石矶 ",
      "",
      "    第5章 采石矶“天门中断楚江开，碧水东流至此回。”",
      "",
      "    长江边上，韩承绪用苍老的声音吟诵着这首诗。",
      "",
      " 第6章 长江水匪 ",
      "",
      "    第6章 长江水匪",
      "",
      "    正文继续。",
    ].join("\r\n");
    const result = cleanTxtContent(input, defaultTxtCleanRules());
    expect(result.text).toContain("第5章 采石矶");
    expect(result.text).toContain("“天门中断楚江开，碧水东流至此回。”");
    expect(result.text).not.toContain("第5章 采石矶“天门中断");
    expect(result.text).toContain("第6章 长江水匪");
    expect(result.text.match(/第6章 长江水匪/g)?.length).toBe(1);
  });

  it("converts full-width chapter digits and drops pirate watermarks", () => {
    const input = "第１０章 霹雳弦动\r\n\r\n    正文。\r\n    @@“大王！”\r\n    本站已更改域名，最新域名： 新BB书屋";
    const result = cleanTxtContent(input, defaultTxtCleanRules());
    expect(result.text).toContain("第10章 霹雳弦动");
    expect(result.text).toContain("@@“大王！”");
    expect(result.text).not.toContain("本站已更改域名");
  });
});

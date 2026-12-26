import test from "node:test";
import assert from "node:assert/strict";
import { txtToHtml, cleanText, isTitle } from "../src/libs/textProcessor.ts";

// 构造一本超过 10000 行的 CRLF 小说：
// 每章 1 行标题 + 10 行正文，标题行与正文行都带 \r 行尾，
// 首次打开走切片解析（±3000 行窗口），refreshContent 走整篇解析。
const CHAPTER_COUNT = 1000;
const BODY_LINES = 10;
const makeTitle = (i: number) => `第${i}章 标题${i}\r`;
const makeBody = (i: number, j: number) => `章节${i}的第${j}行正文内容\r`;
const lines: string[] = [];
for (let i = 0; i < CHAPTER_COUNT; i++) {
  lines.push(makeTitle(i));
  for (let j = 0; j < BODY_LINES; j++) lines.push(makeBody(i, j));
}
const book = lines.join("\n");

// 提取某章片段：从该章 h1 到下一个 h1 之前
const extractChapter = (html: string, titleLine: string) => {
  const titleEnd = `>${titleLine}</h1>`;
  const titleIndex = html.indexOf(titleEnd);
  assert.notEqual(
    titleIndex,
    -1,
    `未找到章节片段: ${JSON.stringify(titleLine)}`
  );
  const start = html.lastIndexOf("<h1", titleIndex);
  const next = html.indexOf("<h1", titleIndex + titleEnd.length);
  return html.slice(start, next === -1 ? undefined : next);
};

test("切片解析与整篇解析对同一章节产出一致（高亮偏移不漂移）", () => {
  const target = 500;
  assert.ok(lines.length > 10000, "测试书必须走大文件切片解析路径");

  // 场景 B：refreshContent 整篇解析
  const fullHtml = txtToHtml(book, "", { refresh: true });

  // 场景 A：首次打开，阅读位置在目标章节
  const slicedHtml = txtToHtml(book, "", {
    text: makeBody(target, 3),
    chapterTitle: cleanText(makeTitle(target)),
    chapterDocIndex: String(target),
  });

  // 目标章节及其相邻章节的片段必须逐字节一致，
  // 否则按字符偏移存取的高亮会在两种解析版本间错位
  for (const i of [target - 1, target, target + 1]) {
    assert.equal(
      extractChapter(slicedHtml, makeTitle(i)),
      extractChapter(fullHtml, makeTitle(i)),
      `章节 ${i} 在切片解析与整篇解析下的 HTML 不一致`
    );
  }

  // h1 必须使用原始标题行（含 \r），而不是 cleanText 清洗后的文本
  const fragment = extractChapter(fullHtml, makeTitle(target));
  assert.ok(/^<h1[^>]*>/.test(fragment));
  assert.ok(fragment.includes(`>${makeTitle(target)}</h1>`));
});

test("标题行仍能被识别", () => {
  assert.ok(isTitle(makeTitle(1), ""));
  assert.ok(!isTitle(makeBody(1, 1), ""));
});

test("作者有话说不会被识别为章节标题", () => {
  const noteLines = [
    "作者有话说：今天请假一天",
    "作者有话说：",
    "作者的话",
    "作者有話說：明天加更",
    "作者的話",
  ];
  for (const line of noteLines) {
    assert.ok(!isTitle(line, ""), `不应识别为标题: ${line}`);
  }
  const html = txtToHtml(
    "第1章 开始\n正文内容\n作者有话说：今天请假一天\n明天恢复更新\n",
    ""
  );
  assert.equal((html.match(/<h1[\s>]/g) || []).length, 1);
  assert.ok(
    /data-kookit-raw-start="\d+">作者有话说：今天请假一天<\/p>/.test(html)
  );
});

test("正文短句不会被误判为章节标题", () => {
  const prose = [
    "第一节课刚上完，刘长正在休息，盖公便大摇大摆的走了进来。",
    "第二回合开始前，他有好些手下赶到白沙矍，从而助长了元力。",
    "第一回合，珈娄天吃亏。",
    "这第一篇，便是万有引力。",
    "第三部分则是杂胡义从并一些河北军头，他们并无自立的实力。",
    "下午第二节还是张雅的课，陈歌本来蛮开心的。",
    "“你忘了第九章的剧情吗？”",
  ];
  for (const line of prose) {
    assert.ok(!isTitle(line, ""), `不应识别为标题: ${line}`);
  }
});

test("全角数字与无空格标题仍能被识别", () => {
  const titles = [
    "第１０章 霹雳弦动夙夜惊（上）",
    "第10章 霹雳弦动夙夜惊（上）",
    "第一章劫后梦醒世事更",
    "第一百零三章 钢铁是怎样炼成的1",
    "第18章 ：横扫！手握日月摘星辰，天下无我这般人！",
    "第116 目标：解凶渡厄",
    "楔子",
    "第一卷 东林皆石",
    "番外·2018年9月28日晚8点 上海（1）",
  ];
  for (const line of titles) {
    assert.ok(isTitle(line, ""), `应识别为标题: ${line}`);
  }
  const html = txtToHtml("第１０章 霹雳弦动\n正文一行\n第１１章 后续\n正文二行\n", "");
  assert.equal((html.match(/<h1[\s>]/g) || []).length, 2);
});

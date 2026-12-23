import test from "node:test";
import assert from "node:assert/strict";
import {
  extractTxtRawStarts,
  indexTxtLines,
  txtToHtml,
} from "../src/libs/textProcessor.ts";

test("indexTxtLines keeps raw offsets for LF, CRLF and lone CR", () => {
  assert.deepEqual(indexTxtLines("甲\n乙\n").rawStarts, [0, 2, 4]);
  assert.deepEqual(indexTxtLines("甲\r\n乙").rawStarts, [0, 3]);
  assert.deepEqual(indexTxtLines("甲\r乙").rawStarts, [0, 2]);
});

test("txtToHtml slices around the txtRawStart hint in large books", () => {
  const lines: string[] = [];
  for (let i = 0; i < 1000; i++) {
    lines.push(`第${i}章 标题${i}`);
    for (let j = 0; j < 10; j++) {
      lines.push(`正文${i}-${j}`);
    }
  }
  const book = lines.join("\n");
  const { rawStarts } = indexTxtLines(book);
  const targetLine = 500 * 11;
  const html = txtToHtml(book, "", { txtRawStart: rawStarts[targetLine] });
  assert.ok(
    html.includes(
      `<h1 data-kookit-raw-start="${rawStarts[targetLine]}">${lines[targetLine]}</h1>`
    )
  );
});

test("txtToHtml annotates TXT blocks with raw source offsets", () => {
  const text = "\uFEFF第一章 开始\r\n　　他站在窗前，望着街道。\n第二章 夜色\n正文结尾";
  const { lines, rawStarts } = indexTxtLines(text);
  const html = txtToHtml(text, "第.+章");

  assert.ok(
    html.includes(
      `<h1 data-kookit-raw-start="${rawStarts[0]}">${lines[0]}</h1>`
    )
  );
  assert.ok(
    html.includes(
      `<p data-kookit-raw-start="${rawStarts[1]}">${lines[1]}</p>`
    )
  );
  assert.ok(
    html.includes(
      `<h1 data-kookit-raw-start="${rawStarts[2]}">${lines[2]}</h1>`
    )
  );
  assert.ok(
    html.includes(
      `<p data-kookit-raw-start="${rawStarts[3]}">${lines[3]}</p>`
    )
  );
  assert.deepEqual(extractTxtRawStarts(html), [
    rawStarts[0],
    rawStarts[1],
    rawStarts[2],
    rawStarts[3],
  ]);
});

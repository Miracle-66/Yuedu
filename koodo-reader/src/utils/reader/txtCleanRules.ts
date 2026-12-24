export interface TxtCleanRule {
  id: string;
  name: string;
  pattern: string;
  flags: string;
  replacement: string;
  enabled: boolean;
}

const STORAGE_KEY = "yuedu.txtClean.rules";

export function defaultTxtCleanRules(): TxtCleanRule[] {
  return [
    {
      id: "site-ad-lines",
      name: "站点广告整行",
      pattern:
        "^[ \\t　]*(?:免费阅读[.。]?|\\(看完记得收藏书签方便下次阅读[!！]?\\)|\\(本章完[^\\r\\n]*\\)?|\\(\\s*\\))[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "",
      enabled: true,
    },
    {
      id: "chapter-end",
      name: "章末标记",
      pattern: "[（(]本章完[^）)\\r\\n]*[）)]?",
      flags: "g",
      replacement: "",
      enabled: true,
    },
    {
      id: "watermark-lines",
      name: "69书吧/域名水印整行",
      pattern:
        "^[ \\t　]*(?:无错版本在6x9x书x吧读[^\\r\\n]*|无一错一首一发一内一容一在一6一9一书一吧一看[^\\r\\n]*|www[^\\r\\n]*|[^\\r\\n]*￠[^\\r\\n]*)[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "",
      enabled: true,
    },
    {
      id: "divider",
      name: "章节分隔符",
      pattern: "^[ \\t　]*[￥]{3,}[ \\t　]*$",
      flags: "gm",
      replacement: "* * *",
      enabled: true,
    },
    {
      id: "inline-shoufa",
      name: "行内首发水印",
      pattern: "首[+&%\\\[{,^]+\\s*发\\s*",
      flags: "g",
      replacement: "",
      enabled: true,
    },
    {
      id: "ai-markers",
      name: "AI续写标记行",
      pattern:
        "^[ \\t　]*(?:继续续写[:：]?|好的[^\\r\\n]{0,20}续写[^\\r\\n]*[:：])[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "",
      enabled: true,
    },
    {
      id: "duplicate-heading",
      name: "重复章节标题",
      pattern:
        "^([ \\t　]*第\\s*\\d+\\s*章[^\\r\\n]*)\\r?\\n(?:[ \\t　]*\\r?\\n)*[ \\t　]*\\1[ \\t　]*\\r?\\n?",
      flags: "gm",
      replacement: "$1\n",
      enabled: true,
    },
  ];
}

export function getTxtCleanRules(): TxtCleanRule[] {
  try {
    const raw = globalThis.localStorage?.getItem(STORAGE_KEY);
    if (!raw) return defaultTxtCleanRules();
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return defaultTxtCleanRules();
    return parsed.filter(
      (item) =>
        item &&
        typeof item.id === "string" &&
        typeof item.pattern === "string" &&
        typeof item.replacement === "string"
    );
  } catch {
    return defaultTxtCleanRules();
  }
}

export function saveTxtCleanRules(rules: TxtCleanRule[]): void {
  globalThis.localStorage?.setItem(STORAGE_KEY, JSON.stringify(rules));
}

export function resetTxtCleanRules(): TxtCleanRule[] {
  const rules = defaultTxtCleanRules();
  saveTxtCleanRules(rules);
  return rules;
}

export function applyTxtCleanRules(
  text: string,
  rules: TxtCleanRule[] = getTxtCleanRules()
): { text: string; changed: boolean; errors: string[] } {
  let result = text;
  const errors: string[] = [];
  for (const rule of rules) {
    if (!rule || rule.enabled === false || !rule.pattern) continue;
    try {
      const regex = new RegExp(rule.pattern, rule.flags || "g");
      result = result.replace(regex, rule.replacement || "");
    } catch (error) {
      errors.push(rule.name || rule.id || "rule");
    }
  }
  return { text: result, changed: result !== text, errors };
}

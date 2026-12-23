#!/usr/bin/env node
/**
 * 合并所有测试结果，生成高质量书源归档
 */

const fs = require('fs');
const path = require('path');

const archiveDir = './archive';
const outputFile = './archive/all-good-sources.json';

// 读取所有归档的可用书源
function mergeAllGoodSources() {
  const allSources = [];

  if (!fs.existsSync(archiveDir)) {
    console.log('归档目录不存在');
    return allSources;
  }

  const files = fs.readdirSync(archiveDir).filter(f => f.startsWith('good-sources-') && f.endsWith('.json'));

  files.forEach(file => {
    const filePath = path.join(archiveDir, file);
    try {
      const sources = JSON.parse(fs.readFileSync(filePath, 'utf8'));
      if (Array.isArray(sources)) {
        allSources.push(...sources);
        console.log(`${file}: ${sources.length} 个书源`);
      }
    } catch (e) {
      console.error(`读取 ${file} 失败: ${e.message}`);
    }
  });

  return allSources;
}

// 去重
function deduplicateSources(sources) {
  const seen = new Set();
  return sources.filter(s => {
    const key = s.bookSourceUrl || s.name;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

// 主函数
function main() {
  console.log('合并可用书源...\n');

  let allSources = mergeAllGoodSources();
  console.log(`\n总计: ${allSources.length} 个书源`);

  // 去重
  allSources = deduplicateSources(allSources);
  console.log(`去重后: ${allSources.length} 个书源`);

  // 保存合并结果
  fs.writeFileSync(outputFile, JSON.stringify(allSources, null, 2));
  console.log(`\n已保存到: ${outputFile}`);

  // 按分组统计
  const groups = {};
  allSources.forEach(s => {
    const group = s.bookSourceGroup || '未分组';
    groups[group] = (groups[group] || 0) + 1;
  });

  console.log('\n按分组统计:');
  Object.entries(groups).sort((a, b) => b[1] - a[1]).forEach(([name, count]) => {
    console.log(`  ${name}: ${count} 个`);
  });
}

main();

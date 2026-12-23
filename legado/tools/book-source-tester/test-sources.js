#!/usr/bin/env node
/**
 * Legado 书源质量测试工具
 * 测试书源的可用性、响应速度和稳定性
 */

const fs = require('fs');
const https = require('https');
const http = require('http');

// 配置
const CONFIG = {
  timeout: 8000,         // 请求超时时间 (ms)
  maxConcurrent: 10,     // 最大并发数
  testKeywords: ['斗破苍穹', '凡人修仙传', '遮天'],  // 测试搜索关键词
  retryCount: 1,         // 重试次数
};

// 颜色输出
const colors = {
  green: (text) => `\x1b[32m${text}\x1b[0m`,
  red: (text) => `\x1b[31m${text}\x1b[0m`,
  yellow: (text) => `\x1b[33m${text}\x1b[0m`,
  blue: (text) => `\x1b[34m${text}\x1b[0m`,
  gray: (text) => `\x1b[90m${text}\x1b[0m`,
};

// HTTP 请求封装
function request(url, options = {}) {
  return new Promise((resolve, reject) => {
    const startTime = Date.now();
    const protocol = url.startsWith('https') ? https : http;

    const req = protocol.get(url, {
      timeout: CONFIG.timeout,
      headers: {
        'User-Agent': 'Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36',
        ...options.headers,
      },
      rejectUnauthorized: false,
    }, (res) => {
      let data = '';
      res.on('data', chunk => data += chunk);
      res.on('end', () => {
        resolve({
          status: res.statusCode,
          data,
          time: Date.now() - startTime,
          headers: res.headers,
        });
      });
    });

    req.on('error', reject);
    req.on('timeout', () => {
      req.destroy();
      reject(new Error('Request timeout'));
    });
  });
}

// 测试单个书源
async function testSource(source) {
  const result = {
    name: source.bookSourceName,
    url: source.bookSourceUrl,
    group: source.bookSourceGroup,
    status: 'unknown',
    searchWorks: false,
    responseTime: 0,
    errors: [],
    details: {},
  };

  try {
    // 1. 测试基础连通性
    const baseUrl = source.bookSourceUrl;
    const baseResponse = await request(baseUrl);
    result.details.baseStatus = baseResponse.status;
    result.details.baseTime = baseResponse.time;

    if (baseResponse.status >= 400) {
      result.errors.push(`基础访问返回 ${baseResponse.status}`);
    }

    // 2. 测试搜索功能 (如果有搜索URL)
    if (source.searchUrl) {
      const searchUrl = source.searchUrl
        .replace('{{key}}', encodeURIComponent(CONFIG.testKeywords[0]))
        .replace('{{page}}', '1');

      try {
        const searchResponse = await request(searchUrl, {
          headers: source.header ? JSON.parse(source.header) : {},
        });
        result.details.searchStatus = searchResponse.status;
        result.details.searchTime = searchResponse.time;
        result.responseTime = searchResponse.time;

        if (searchResponse.status === 200) {
          result.searchWorks = true;
          // 检查返回内容是否有效
          const content = searchResponse.data;
          if (content.length < 100) {
            result.errors.push('搜索结果内容过短');
          }
          // 检查是否包含验证码关键词
          const verifyKeywords = ['验证码', 'captcha', 'verify', '人机', '滑块', 'robot'];
          if (verifyKeywords.some(kw => content.toLowerCase().includes(kw))) {
            result.errors.push('返回内容包含验证码');
            result.status = 'verify_required';
          }
        } else if (searchResponse.status === 403) {
          result.errors.push('访问被拒绝(403)');
          result.status = 'forbidden';
        } else if (searchResponse.status === 503) {
          result.errors.push('服务不可用(503)');
          result.status = 'unavailable';
        }
      } catch (e) {
        result.errors.push(`搜索请求失败: ${e.message}`);
      }
    }

    // 3. 评估状态
    if (result.status === 'unknown') {
      if (result.errors.length === 0) {
        result.status = 'good';
      } else if (result.errors.length <= 1 && result.details.baseStatus < 400) {
        result.status = 'warning';
      } else {
        result.status = 'bad';
      }
    }

  } catch (error) {
    result.status = 'error';
    result.errors.push(`连接失败: ${error.message}`);
  }

  return result;
}

// 并发测试控制器
async function testSourcesConcurrently(sources) {
  const results = [];
  const queue = [...sources];
  const running = new Set();

  async function runNext() {
    if (queue.length === 0) return;

    const source = queue.shift();
    const promise = testSource(source).then(result => {
      running.delete(promise);
      results.push(result);
      printProgress(results.length, sources.length);
      return runNext();
    });
    running.add(promise);

    if (running.size < CONFIG.maxConcurrent) {
      return runNext();
    }

    return Promise.race([...running]);
  }

  await runNext();
  await Promise.all([...running]);

  return results;
}

// 打印进度
function printProgress(current, total) {
  const percent = Math.round((current / total) * 100);
  const bar = '█'.repeat(Math.round(percent / 5)) + '░'.repeat(20 - Math.round(percent / 5));
  process.stdout.write(`\r[${bar}] ${percent}% (${current}/${total})`);
}

// 打印结果
function printResults(results) {
  console.log('\n\n' + '='.repeat(80));
  console.log('书源测试结果');
  console.log('='.repeat(80));

  // 按状态分组
  const good = results.filter(r => r.status === 'good');
  const warning = results.filter(r => r.status === 'warning');
  const bad = results.filter(r => ['bad', 'error', 'forbidden', 'unavailable', 'verify_required'].includes(r.status));

  // 统计
  console.log(`\n总计: ${results.length} 个书源`);
  console.log(colors.green(`✓ 优秀: ${good.length} 个`));
  console.log(colors.yellow(`⚠ 警告: ${warning.length} 个`));
  console.log(colors.red(`✗ 不可用: ${bad.length} 个`));

  // 详细结果
  console.log('\n' + '-'.repeat(80));
  console.log('优秀书源:');
  console.log('-'.repeat(80));
  good.forEach(r => {
    console.log(colors.green(`  ✓ ${r.name}`));
    console.log(colors.gray(`    ${r.url}`));
    console.log(colors.gray(`    响应时间: ${r.responseTime}ms`));
  });

  if (warning.length > 0) {
    console.log('\n' + '-'.repeat(80));
    console.log('警告书源:');
    console.log('-'.repeat(80));
    warning.forEach(r => {
      console.log(colors.yellow(`  ⚠ ${r.name}`));
      console.log(colors.gray(`    ${r.url}`));
      console.log(colors.yellow(`    问题: ${r.errors.join(', ')}`));
    });
  }

  console.log('\n' + '-'.repeat(80));
  console.log('不可用书源:');
  console.log('-'.repeat(80));
  bad.forEach(r => {
    console.log(colors.red(`  ✗ ${r.name}`));
    console.log(colors.gray(`    ${r.url}`));
    console.log(colors.red(`    状态: ${r.status}`));
    console.log(colors.red(`    问题: ${r.errors.join(', ')}`));
  });

  return { good, warning, bad };
}

// 保存结果
function saveResults(results, outputPath) {
  const output = {
    timestamp: new Date().toISOString(),
    summary: {
      total: results.length,
      good: results.filter(r => r.status === 'good').length,
      warning: results.filter(r => r.status === 'warning').length,
      bad: results.filter(r => ['bad', 'error', 'forbidden', 'unavailable', 'verify_required'].includes(r.status)).length,
    },
    sources: results,
  };

  fs.writeFileSync(outputPath, JSON.stringify(output, null, 2));
  console.log(colors.blue(`\n结果已保存到: ${outputPath}`));
}

// 导出可用书源
function exportGoodSources(results, sourcePath, outputPath) {
  const goodUrls = new Set(results.filter(r => r.status === 'good').map(r => r.url));
  const allSources = JSON.parse(fs.readFileSync(sourcePath, 'utf8'));
  const goodSources = allSources.filter(s => goodUrls.has(s.bookSourceUrl));

  fs.writeFileSync(outputPath, JSON.stringify(goodSources, null, 2));
  console.log(colors.blue(`可用书源已导出到: ${outputPath} (${goodSources.length} 个)`));
}

// 主函数
async function main() {
  const args = process.argv.slice(2);
  const sourcePath = args[0] || 'sources.json';
  const outputDir = args[1] || '.';

  console.log(colors.blue('Legado 书源质量测试工具'));
  console.log('='.repeat(80));
  console.log(`书源文件: ${sourcePath}`);
  console.log(`输出目录: ${outputDir}`);
  console.log(`并发数: ${CONFIG.maxConcurrent}`);
  console.log(`超时时间: ${CONFIG.timeout}ms`);
  console.log('='.repeat(80));

  // 读取书源
  if (!fs.existsSync(sourcePath)) {
    console.error(colors.red(`错误: 找不到书源文件 ${sourcePath}`));
    process.exit(1);
  }

  const sources = JSON.parse(fs.readFileSync(sourcePath, 'utf8'));
  console.log(`\n加载了 ${sources.length} 个书源`);

  // 开始测试
  console.log('\n开始测试...');
  const startTime = Date.now();
  const results = await testSourcesConcurrently(sources);
  const totalTime = Date.now() - startTime;

  // 打印结果
  const { good } = printResults(results);

  // 保存结果
  saveResults(results, `${outputDir}/test-results.json`);

  // 导出可用书源
  if (good.length > 0) {
    exportGoodSources(results, sourcePath, `${outputDir}/good-sources.json`);
  }

  console.log(colors.blue(`\n测试完成，总耗时: ${(totalTime / 1000).toFixed(1)}s`));
}

main().catch(console.error);

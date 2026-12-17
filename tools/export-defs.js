/**
 * 把小程序内置的精简释义表导出成 Android assets 文本。
 * 用法：node tools/export-defs.js [小程序根目录]
 *
 * 数据源：小程序 miniprogram/data/char-defs.js 的 DEF 紧凑字符串。
 * 每行格式「字|拼音|部首|释义|例词」，例词空格分隔；Java 侧按同样规则解析。
 */
const fs = require('fs');
const path = require('path');

const SRC_ROOT = process.argv[2] || 'D:/workbuddy/小程序/嘟嘟阅读';
const OUT = path.resolve(__dirname, '../app/src/main/assets/dict');
fs.mkdirSync(OUT, { recursive: true });

const defs = require(path.join(SRC_ROOT, 'miniprogram/data/char-defs.js'));
const raw = defs.DEF;

// 只保留字段齐全的行，去掉行尾空白与空例词占位
const rows = raw.split('\n').map(line => {
  const parts = line.split('|');
  if (parts.length < 5 || !parts[0]) {
    return '';
  }
  return [parts[0], parts[1] || '', parts[2] || '', parts[3] || '', parts[4] || ''].join('|');
}).filter(Boolean);

fs.writeFileSync(path.join(OUT, 'char_defs.txt'), rows.join('\n'), 'utf8');

const chars = new Set(rows.map(r => r.charAt(0)));
console.log('char_defs: ' + rows.length + ' 条 / ' + chars.size + ' 字');
console.log('done -> ' + OUT);

/**
 * 把小程序的拼音紧凑数据导出成 Android assets 可直接读取的纯文本。
 * 用法：node tools/export-dict.js [小程序根目录]
 *
 * 数据源：小程序 miniprogram/data/pinyin-dict.js（自动生成，勿手改）。
 * 导出后 assets/pinyin/*.txt 与源数据逐字一致，Java 侧 PinyinData 按相同规则解析。
 * 人工优先词组表 MANUAL_WORDS 与上下文规则也在小程序里，一并导出，避免两边维护。
 */
const fs = require('fs');
const path = require('path');

const SRC_ROOT = process.argv[2] || 'D:/workbuddy/小程序/嘟嘟阅读';
const OUT = path.resolve(__dirname, '../app/src/main/assets/pinyin');
fs.mkdirSync(OUT, { recursive: true });

const raw = require(path.join(SRC_ROOT, 'miniprogram/data/pinyin-dict.js'));
const src = fs.readFileSync(path.join(SRC_ROOT, 'miniprogram/data/pinyin-data.js'), 'utf8');

// 1) 紧凑数据原样导出（UTF-8，单行超长文本，Java BufferedReader 逐行读）
for (const key of ['DICT', 'LEVELS', 'MULTI', 'WORDS', 'EXT3']) {
  const val = raw[key] || '';
  fs.writeFileSync(path.join(OUT, key.toLowerCase() + '.txt'), val, 'utf8');
  console.log(key + ': ' + val.length + ' chars');
}

// 2) 人工优先词组：从 pinyin-data.js 的 MANUAL_WORDS 字面量里解析
const m = src.match(/const MANUAL_WORDS\s*=\s*\{([\s\S]*?)\n\};/);
if (!m) throw new Error('MANUAL_WORDS not found');
const pairs = [];
const re = /'([^']+)'\s*:\s*\[([^\]]+)\]/g;
let mm;
while ((mm = re.exec(m[1])) !== null) {
  const word = mm[1];
  const pys = mm[2].split(',').map(s => s.trim().replace(/^'|'$/g, ''));
  pairs.push(word + '|' + pys.join(' '));
}
fs.writeFileSync(path.join(OUT, 'manual_words.txt'), pairs.join('\n'), 'utf8');
console.log('MANUAL_WORDS: ' + pairs.length + ' entries');

// 3) 上下文规则：pattern（JS 正则源码）|at|py —— Java 侧用 Pattern 编译
const rules = [];
const rre = /\{ re: \/([^/]+)\/(\w*),\s*at:\s*(-?\d+),\s*py:\s*'([^']+)' \}/g;
let r;
while ((r = rre.exec(src)) !== null) {
  rules.push(r[1] + '\t' + r[2] + '\t' + r[3] + '\t' + r[4]);
}
fs.writeFileSync(path.join(OUT, 'context_rules.txt'), rules.join('\n'), 'utf8');
console.log('CONTEXT_RULES: ' + rules.length + ' entries');

fs.writeFileSync(path.join(OUT, 'stats.json'), JSON.stringify(raw.STATS), 'utf8');
console.log('done -> ' + OUT);

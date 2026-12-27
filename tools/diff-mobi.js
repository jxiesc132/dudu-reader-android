/**
 * 用小程序 JS 解析器跑 MOBI 样本，导出期望给 Java 差分。
 * 用法：node tools/diff-mobi.js
 * 输出 build/js-mobi.tsv
 *
 * 每行：文件名 \t 书名 \t kind \t 标题条数 \t 标题表(JSON) \t 正文(base64)
 * 正文用 base64 避免 tab / 换行污染字段分隔。
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');
const SAMPLES = path.join(ROOT, 'build/samples');
const OUT = path.join(ROOT, 'build/js-mobi.tsv');
const JS_PARSER = 'D:/workbuddy/小程序/嘟嘟阅读/miniprogram/utils/mobi-parser.js';

const parser = require(JS_PARSER);
const files = ['sample.mobi', 'sample-kf8.azw3', 'sample-dual.mobi', 'sample-tail.mobi',
  'sample-longtoc.azw3'];

const rows = [];
for (const name of files) {
  const buf = fs.readFileSync(path.join(SAMPLES, name));
  const ab = buf.buffer.slice(buf.byteOffset, buf.byteOffset + buf.byteLength);
  const r = parser.parseMobi(ab, name);
  const heads = r.headings.map(h => ({ title: h.title, charOffset: h.charOffset }));
  rows.push([
    name,
    r.title,
    r.kind,
    String(heads.length),
    JSON.stringify(heads),
    Buffer.from(r.text, 'utf8').toString('base64')
  ].join('\t'));
  console.log('  ' + name + '  title=' + r.title + '  kind=' + r.kind +
    '  len=' + r.text.length + '  heads=' + heads.length);
}

fs.writeFileSync(OUT, rows.join('\n') + '\n', 'utf8');
console.log('mobi expectations -> ' + OUT);

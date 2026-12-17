/**
 * 用小程序 JS 跑真实书籍，导出章节期望给 Java 差分。
 * 用法：node tools/diff-books.js <书籍目录>
 * 输出 build/js-books.tsv：文件名 \t 正文长度 \t 章节数 \t 标题表(JSON)
 *
 * 走的是 book-parser.js normalize() 的真实收尾路径，而不是 parseToc 一次性解析：
 *   MOBI  → normalizeMobiHeadings → chaptersFromHeadings → dedupeChapters
 *   TXT   → scanBook(TocScanner)   →                      dedupeChapters
 * 用 parseToc 直接比会得出「Java 全错」的假结论——两条路径的章节来源根本不同。
 *
 * 只跑 mobi/azw3/txt（epub 走另一条 spine 路径，由 ParseCheck 覆盖）。
 */
const fs = require('fs');
const path = require('path');

const MINI = 'D:/workbuddy/小程序/嘟嘟阅读/miniprogram/utils';
const bp = require(path.join(MINI, 'book-parser.js'));
const toc = require(path.join(MINI, 'toc-parser.js'));
const mobi = require(path.join(MINI, 'mobi-parser.js'));

const dir = process.argv[2] || 'D:/workbuddy/小程序/测试书';
const ROOT = path.resolve(__dirname, '..');
const OUT = path.join(ROOT, 'build/js-books.tsv');

/** UTF-16 BOM 优先，其次 UTF-8 / GBK 里替换符最少的 */
function decodeTxt(buf) {
  if (buf.length >= 2 && buf[0] === 0xff && buf[1] === 0xfe) {
    return buf.subarray(2).toString('utf16le');
  }
  if (buf.length >= 2 && buf[0] === 0xfe && buf[1] === 0xff) {
    const swapped = Buffer.from(buf.subarray(2));
    swapped.swap16();
    return swapped.toString('utf16le');
  }
  if (buf.length >= 3 && buf[0] === 0xef && buf[1] === 0xbb && buf[2] === 0xbf) {
    return buf.subarray(3).toString('utf8');
  }
  const utf8 = buf.toString('utf8');
  const bad = (s) => {
    let n = 0;
    for (let i = 0; i < s.length; i++) if (s.charCodeAt(i) === 0xfffd) n++;
    return n;
  };
  if (bad(utf8) === 0) return utf8;
  let gbk = '';
  try {
    gbk = new TextDecoder('gbk').decode(buf);
  } catch (e) {
    return utf8;
  }
  return bad(gbk) < bad(utf8) ? gbk : utf8;
}

const files = fs.readdirSync(dir)
  .filter(f => /\.(mobi|azw3|azw|prc|txt)$/i.test(f))
  .sort();

const rows = [];
for (const name of files) {
  const full = path.join(dir, name);
  let text;
  let headings = [];
  try {
    if (/\.txt$/i.test(name)) {
      text = decodeTxt(fs.readFileSync(full));
    } else {
      const buf = fs.readFileSync(full);
      const parsed = mobi.parseMobi(buf.buffer.slice(buf.byteOffset, buf.byteOffset + buf.byteLength), name);
      const fixed = bp.normalizeMobiHeadings(parsed.text || '', parsed.headings || []);
      text = fixed.text;
      headings = fixed.headings || [];
    }
  } catch (e) {
    console.log('SKIP ' + name + '  ' + e.message);
    continue;
  }
  let chapters;
  if (headings.length >= 2) {
    chapters = bp.chaptersFromHeadings(text, headings);
  } else {
    chapters = toc.parseToc(text);
  }
  chapters = bp.dedupeChapters(chapters);
  const heads = chapters.map(c => ({ title: c.title, charStart: c.charStart }));
  rows.push([name, String(text.length), String(chapters.length), JSON.stringify(heads)].join('\t'));
  console.log('  ' + name + '  len=' + text.length + '  章=' + chapters.length);
}

fs.writeFileSync(OUT, rows.join('\n') + '\n', 'utf8');
console.log('book expectations -> ' + OUT + '  (' + rows.length + ' 本)');

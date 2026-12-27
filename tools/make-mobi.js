/**
 * 生成 MOBI / AZW3 测试样本，供 JS 与 Java 解析器差分使用。
 * 用法：node tools/make-mobi.js
 * 输出 build/samples/*.mobi 与 build/samples/*.azw3
 *
 * 样本覆盖：
 *   sample.mobi      MOBI6 + PalmDOC LZ77 + <a filepos> 规范目录锚点
 *   sample-kf8.azw3  KF8(version 8) + 不压缩 + h1 标题
 *   sample-dual.mobi 双格式合订（EXTH 121 指向 KF8 段）
 *   sample-tail.mobi PalmDOC + trailing flags=1（尾部多字节附加数据）
 *   sample-longtoc.azw3 KF8 + 800 条整页目录（1600 行，超旧的 1500 行扫描上限）
 */
const fs = require('fs');
const path = require('path');

const OUT = path.resolve(__dirname, '../build/samples');
fs.mkdirSync(OUT, { recursive: true });

const PDB_TYPE_BOOK = 'BOOK';
const CREATOR = 'MOBI';
const RECORD_SIZE = 4096;
const MOBI_LENGTH = 232;

/* ───────────── PalmDOC LZ77 压缩 ───────────── */

/** 简单 LZ77：优先回引（距离 ≤ 2047、长度 3~10），否则字面量段（1~8 字节） */
function palmDocCompress(data) {
  const out = [];
  let i = 0;
  while (i < data.length) {
    let bestLen = 0;
    let bestDist = 0;
    const maxDist = Math.min(i, 2047);
    for (let dist = 1; dist <= maxDist && dist <= 256; dist++) {
      let len = 0;
      while (len < 10 && i + len < data.length && data[i + len] === data[i - dist + len]) len++;
      if (len > bestLen) { bestLen = len; bestDist = dist; }
    }
    if (bestLen >= 3) {
      const pair = ((bestDist << 3) | (bestLen - 3)) & 0x3fff;
      out.push(0x80 | (pair >> 8), pair & 0xff);
      i += bestLen;
      continue;
    }
    // 字面量段：攒到下一个能回引的位置，最多 8 字节
    let run = 1;
    while (run < 8 && i + run < data.length) {
      const at = i + run;
      let hit = false;
      for (let dist = 1; dist <= Math.min(at, 256); dist++) {
        let len = 0;
        while (len < 3 && at + len < data.length && data[at + len] === data[at - dist + len]) len++;
        if (len >= 3) { hit = true; break; }
      }
      if (hit) break;
      run++;
    }
    out.push(run);
    for (let k = 0; k < run; k++) out.push(data[i + k]);
    i += run;
  }
  return Buffer.from(out);
}

/* ───────────── PDB 容器打包 ───────────── */

function buildPdb(records) {
  const header = Buffer.alloc(78);
  header.write('Test Book', 0, 'latin1');
  header.write(PDB_TYPE_BOOK, 60, 'latin1');
  header.write(CREATOR, 64, 'latin1');
  // 78 + n*8 之后是 2 字节填充 + 2 字节记录数（标准 PDB 布局）
  header.writeUInt16BE(0, 66);
  header.writeUInt32BE(0, 68);
  header.writeUInt32BE(0, 72);
  header.writeUInt16BE(records.length, 76);

  const table = Buffer.alloc(records.length * 8);
  let offset = 78 + records.length * 8 + 2;
  records.forEach((rec, i) => {
    table.writeUInt32BE(offset, i * 8);
    table.writeUInt32BE(0, i * 8 + 4);
    offset += rec.length;
  });
  return Buffer.concat([header, table, Buffer.alloc(2), ...records]);
}

/* ───────────── 头部记录 ───────────── */

/**
 * 造一条 header 记录。
 * @param {object} o compression/textLength/numTextRecords/encoding/version/title
 *                    /boundary/trailingFlags
 */
function buildHeaderRecord(o) {
  const exth = o.boundary > 0 ? buildExth([{ type: 121, value: int32(o.boundary) }]) : null;
  const titleBuf = Buffer.from(o.title, 'utf8');
  const exthLen = exth ? exth.length : 0;
  const titleOffset = 16 + MOBI_LENGTH + exthLen;

  const rec = Buffer.alloc(titleOffset + titleBuf.length + 2);
  rec.writeUInt16BE(o.compression, 0);
  rec.writeUInt16BE(0, 2);
  rec.writeUInt32BE(o.textLength, 4);
  rec.writeUInt16BE(o.numTextRecords, 8);
  rec.writeUInt16BE(RECORD_SIZE, 10);
  rec.writeUInt16BE(0, 12);
  rec.writeUInt16BE(0, 14);

  rec.write('MOBI', 16, 'latin1');
  rec.writeUInt32BE(MOBI_LENGTH, 20);
  rec.writeUInt32BE(2, 24);
  rec.writeUInt32BE(o.encoding, 28);
  rec.writeUInt32BE(1, 32);
  rec.writeUInt32BE(o.version, 36);
  rec.writeUInt32BE(titleOffset, 84);
  rec.writeUInt32BE(titleBuf.length, 88);
  rec.writeUInt32BE(0, 92);
  rec.writeUInt32BE(0, 96);
  rec.writeUInt32BE(0, 100);
  rec.writeUInt32BE(0, 112);
  rec.writeUInt32BE(0, 116);
  rec.writeUInt32BE(exth ? 64 : 0, 128);
  rec.writeUInt32BE(o.trailingFlags || 0, 240);

  if (exth) exth.copy(rec, 16 + MOBI_LENGTH);
  titleBuf.copy(rec, titleOffset);
  return rec;
}

function buildExth(items) {
  const parts = [];
  for (const item of items) {
    const head = Buffer.alloc(8);
    head.writeUInt32BE(item.type, 0);
    head.writeUInt32BE(8 + item.value.length, 4);
    parts.push(head, item.value);
  }
  const body = Buffer.concat(parts);
  const head = Buffer.alloc(12);
  head.write('EXTH', 0, 'latin1');
  head.writeUInt32BE(12 + body.length, 4);
  head.writeUInt32BE(items.length, 8);
  let out = Buffer.concat([head, body]);
  if (out.length % 4 !== 0) out = Buffer.concat([out, Buffer.alloc(4 - (out.length % 4))]);
  return out;
}

function int32(n) {
  const b = Buffer.alloc(4);
  b.writeUInt32BE(n, 0);
  return b;
}

/* ───────────── 文本记录切分 ───────────── */

/** 按 4096 字节切分；尾部附加数据按 trailingFlags 追加 */
function splitRecords(textBuf, trailingFlags) {
  const records = [];
  for (let at = 0; at < textBuf.length; at += RECORD_SIZE) {
    let piece = textBuf.subarray(at, Math.min(textBuf.length, at + RECORD_SIZE));
    if (trailingFlags & 1) {
      // bit0 = 多字节尾部：末字节低 2 位 + 1 决定要剥掉几字节
      const pad = Buffer.alloc(3, 0xaa);
      pad[pad.length - 1] = 0x02;   // 低 2 位 = 2 → 剥 3 字节
      piece = Buffer.concat([piece, pad]);
    }
    records.push(piece);
  }
  return records;
}

/* ───────────── 样本一：MOBI6 + filepos 锚点 ───────────── */

function buildMobi6Sample() {
  const chapters = [
    ['第一章 雾起', '清晨的雾从溪谷里漫上来，像一匹被水浸过的薄纱，把整片松林都裹了进去。'],
    ['第二章 云涌', '云从山后涌起，压低了整片松林。风声从树梢掠过，像有人在远处低低地说话。'],
    ['第三章 雨落', '雨点落在青石板上，溅起细碎的水花。檐下的灯笼晃了晃，把影子拉得很长。']
  ];

  // 先用等宽占位符，替换后长度不变，字节偏移才不会漂
  const PLACEHOLDER = '0000000000';
  let body = '';
  const marks = [];
  for (const [title, text] of chapters) {
    body += `<mbp:pagebreak/><h2>${title}</h2><p>${text}</p>`;
  }
  // 目录页：整页 <a filepos> 链接（真实 MOBI 常见形态，用来验证目录页锚点剔除）
  let toc = '<div class="toc">';
  for (const [title] of chapters) {
    toc += `<p><a filepos=${PLACEHOLDER}>${title}</a></p>`;
  }
  toc += '</div>';

  let html = `<?xml version="1.0" encoding="utf-8"?>
<html><head><title>雾起时分</title></head><body>${toc}${body}</body></html>`;

  // 每个章节标题在 UTF-8 字节流里的绝对偏移 = filepos 目标
  const buf = Buffer.from(html, 'utf8');
  for (const [title] of chapters) {
    const needle = Buffer.from(`<h2>${title}</h2>`, 'utf8');
    marks.push(buf.indexOf(needle));
  }
  // 逐个替换占位符（顺序与目录条目一致）
  let replaced = html;
  for (let i = 0; i < marks.length; i++) {
    replaced = replaced.replace(PLACEHOLDER, String(marks[i]).padStart(10, '0'));
  }

  const textBuf = Buffer.from(replaced, 'utf8');
  const records = [
    buildHeaderRecord({
      compression: 2,
      textLength: textBuf.length,
      numTextRecords: Math.ceil(textBuf.length / RECORD_SIZE),
      encoding: 65001,
      version: 6,
      title: '雾起时分'
    })
  ];
  for (const piece of splitRecords(textBuf, 0)) records.push(palmDocCompress(piece));
  return buildPdb(records);
}

/* ───────────── 样本二：KF8 + 不压缩 + h1 ───────────── */

function buildKf8Sample() {
  const html = `<?xml version="1.0" encoding="utf-8"?>
<html><head><title>竹梢听雨</title></head><body>
<h1>第1章 竹梢</h1><p>翀背着书笈，衣袂上沾了露水。</p>
<h1>第2章 听雨</h1><p>雨打竹叶，声声入耳。</p>
</body></html>`;
  const textBuf = Buffer.from(html, 'utf8');
  const records = [
    buildHeaderRecord({
      compression: 1,
      textLength: textBuf.length,
      numTextRecords: Math.ceil(textBuf.length / RECORD_SIZE),
      encoding: 65001,
      version: 8,
      title: '竹梢听雨'
    })
  ];
  for (const piece of splitRecords(textBuf, 0)) records.push(piece);
  return buildPdb(records);
}

/* ───────────── 样本三：双格式合订（MOBI6 + KF8） ───────────── */

function buildDualSample() {
  const mobi6Html = `<html><body><h2>第一章 旧版</h2><p>这是 MOBI6 段的正文，不该被选中。</p></body></html>`;
  const kf8Html = `<html><body><h1>第一章 重逢</h1><p>这是 KF8 段的正文，双格式合订应读这一段。</p>
<h1>第二章 别离</h1><p>风从山口吹来，卷起满地落叶。</p></body></html>`;

  const mobi6Buf = Buffer.from(mobi6Html, 'utf8');
  const kf8Buf = Buffer.from(kf8Html, 'utf8');
  const mobi6Records = splitRecords(mobi6Buf, 0);
  const kf8Records = splitRecords(kf8Buf, 0);
  const boundary = 1 + mobi6Records.length;

  const records = [
    buildHeaderRecord({
      compression: 1,
      textLength: mobi6Buf.length,
      numTextRecords: mobi6Records.length,
      encoding: 65001,
      version: 6,
      title: '旧版书名',
      boundary
    }),
    ...mobi6Records,
    buildHeaderRecord({
      compression: 1,
      textLength: kf8Buf.length,
      numTextRecords: kf8Records.length,
      encoding: 65001,
      version: 8,
      title: '合订本'
    }),
    ...kf8Records
  ];
  return buildPdb(records);
}

/* ───────────── 样本四：PalmDOC + trailing flags ───────────── */

function buildTailSample() {
  const html = `<html><body><h1>第一章 带尾巴</h1><p>每条文本记录尾部都多三字节附加数据，必须剥掉。</p>
<h1>第二章 干净</h1><p>剥完之后的正文不应混入乱码。</p></body></html>`;
  const textBuf = Buffer.from(html, 'utf8');
  const pieces = splitRecords(textBuf, 1);
  const records = [
    buildHeaderRecord({
      compression: 2,
      textLength: textBuf.length,
      numTextRecords: pieces.length,
      encoding: 65001,
      version: 6,
      title: '带尾巴的样本',
      trailingFlags: 1
    })
  ];
  for (const piece of pieces) records.push(palmDocCompress(piece));
  return buildPdb(records);
}

/* ───────────── 样本五：超长整页目录（> 1500 行） ───────────── */

/**
 * KF8 正文前放一整页目录：800 条标题逐行 + 每行之间空行 = 1600 行。
 * 旧实现扫到 1500 行就停，只切掉前 750 条，剩下 50 条留在正文里变成「卷首目录」残页；
 * 现在必须整片切干净，正文首行就是第一章标题。
 * 目录片里还故意放两条带页码后缀的行（对不上标题表），验证「片内个别行未命中不打断」。
 */
function buildLongTocSample() {
  const titles = [];
  for (let i = 1; i <= 800; i++) {
    titles.push('第' + i + '章 标题' + i);
  }
  let toc = '';
  for (let i = 1; i <= 800; i++) {
    const t = (i === 500 || i === 501)
      ? '第' + i + '章 标题' + i + ' ' + (i + 12)
      : '第' + i + '章 标题' + i;
    toc += `<dt class="toc2">${t}</dt>`;
  }
  let body = '';
  for (const t of titles) {
    body += `<h1>${t}</h1><p>${t} 的正文内容。</p>`;
  }
  const html = `<?xml version="1.0" encoding="utf-8"?>
<html><head><title>超长目录</title></head><body>${toc}${body}</body></html>`;
  const textBuf = Buffer.from(html, 'utf8');
  const records = [
    buildHeaderRecord({
      compression: 1,
      textLength: textBuf.length,
      numTextRecords: Math.ceil(textBuf.length / RECORD_SIZE),
      encoding: 65001,
      version: 8,
      title: '超长目录'
    })
  ];
  for (const piece of splitRecords(textBuf, 0)) records.push(piece);
  return buildPdb(records);
}

const outputs = [
  ['sample.mobi', buildMobi6Sample()],
  ['sample-kf8.azw3', buildKf8Sample()],
  ['sample-dual.mobi', buildDualSample()],
  ['sample-tail.mobi', buildTailSample()],
  ['sample-longtoc.azw3', buildLongTocSample()]
];
for (const [name, buf] of outputs) {
  fs.writeFileSync(path.join(OUT, name), buf);
  console.log('  ' + name + '  ' + buf.length + ' bytes');
}

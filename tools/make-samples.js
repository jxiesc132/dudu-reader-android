/**
 * 生成 EPUB / DOCX 测试样本，供 Java 解析器差分使用。
 * 用法：node tools/make-samples.js
 * 输出 build/samples/*.epub 与 build/samples/*.docx
 */
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const OUT = path.resolve(__dirname, '../build/samples');
fs.mkdirSync(OUT, { recursive: true });

/** 最小 ZIP 打包（deflate），够测试解析用 */
function makeZip(files) {
  const chunks = [];
  const central = [];
  let offset = 0;
  for (const [name, content] of Object.entries(files)) {
    const nameBuf = Buffer.from(name, 'utf8');
    const data = Buffer.isBuffer(content) ? content : Buffer.from(content, 'utf8');
    const deflated = zlib.deflateRawSync(data);
    const crc = crc32(data);

    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0, 6);
    local.writeUInt16LE(8, 8);
    local.writeUInt16LE(0, 10);
    local.writeUInt16LE(0, 12);
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(deflated.length, 18);
    local.writeUInt32LE(data.length, 22);
    local.writeUInt16LE(nameBuf.length, 26);
    local.writeUInt16LE(0, 28);
    chunks.push(local, nameBuf, deflated);

    const cd = Buffer.alloc(46);
    cd.writeUInt32LE(0x02014b50, 0);
    cd.writeUInt16LE(20, 4);
    cd.writeUInt16LE(20, 6);
    cd.writeUInt16LE(0, 8);
    cd.writeUInt16LE(8, 10);
    cd.writeUInt16LE(0, 12);
    cd.writeUInt16LE(0, 14);
    cd.writeUInt32LE(crc, 16);
    cd.writeUInt32LE(deflated.length, 20);
    cd.writeUInt32LE(data.length, 24);
    cd.writeUInt16LE(nameBuf.length, 28);
    cd.writeUInt16LE(0, 30);
    cd.writeUInt16LE(0, 32);
    cd.writeUInt16LE(0, 34);
    cd.writeUInt16LE(0, 36);
    cd.writeUInt32LE(0, 38);
    cd.writeUInt32LE(offset, 42);
    central.push(cd, nameBuf);

    offset += local.length + nameBuf.length + deflated.length;
  }
  const cdBuf = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(0, 4);
  end.writeUInt16LE(0, 6);
  end.writeUInt16LE(Object.keys(files).length, 8);
  end.writeUInt16LE(Object.keys(files).length, 10);
  end.writeUInt32LE(cdBuf.length, 12);
  end.writeUInt32LE(offset, 16);
  end.writeUInt16LE(0, 20);
  return Buffer.concat([...chunks, cdBuf, end]);
}

let crcTable = null;
function crc32(buf) {
  if (!crcTable) {
    crcTable = new Int32Array(256);
    for (let i = 0; i < 256; i++) {
      let c = i;
      for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
      crcTable[i] = c;
    }
  }
  let crc = -1;
  for (let i = 0; i < buf.length; i++) crc = (crc >>> 8) ^ crcTable[(crc ^ buf[i]) & 0xff];
  return (crc ^ -1) >>> 0;
}

// ===== EPUB 样本：三章 + 一个封面页 + toc.ncx 目录 =====
const chapter = (title, body) => `<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>${title}</title></head>
<body><h2>${title}</h2><p>${body}</p></body></html>`;

const epubFiles = {
  'mimetype': 'application/epub+zip',
  'META-INF/container.xml': `<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>`,
  'OEBPS/content.opf': `<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>雾起时分</dc:title></metadata>
<manifest>
<item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>
<item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
<item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
<item id="c3" href="text/ch3.xhtml" media-type="application/xhtml+xml"/>
<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
</manifest>
<spine toc="ncx">
<itemref idref="cover"/><itemref idref="c1"/><itemref idref="c2"/><itemref idref="c3"/>
</spine>
</package>`,
  'OEBPS/toc.ncx': `<?xml version="1.0" encoding="utf-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><navMap>
<navPoint id="n1"><navLabel><text>第一章 雾起</text></navLabel><content src="text/ch1.xhtml"/></navPoint>
<navPoint id="n2"><navLabel><text>第二章 云涌</text></navLabel><content src="text/ch2.xhtml"/></navPoint>
<navPoint id="n3"><navLabel><text>第三章 雨落</text></navLabel><content src="text/ch3.xhtml"/></navPoint>
</navMap></ncx>`,
  'OEBPS/cover.xhtml': chapter('封面', '本书由嘟嘟阅读生成，仅供测试。'),
  'OEBPS/text/ch1.xhtml': chapter('第一章 雾起', '清晨的雾从溪谷里漫上来，像一匹被水浸过的薄纱。'),
  'OEBPS/text/ch2.xhtml': chapter('第二章 云涌', '云从山后涌起，压低了整片松林。'),
  'OEBPS/text/ch3.xhtml': chapter('第三章 雨落', '雨点落在青石板上，溅起细碎的水花。&#x4e2d;&#38388;&#160;歇一会儿。')
};
fs.writeFileSync(path.join(OUT, 'sample.epub'), makeZip(epubFiles));

// ===== EPUB3 样本：只有 nav.xhtml，没有 ncx =====
const epub3Files = {
  'mimetype': 'application/epub+zip',
  'META-INF/container.xml': `<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>`,
  'EPUB/package.opf': `<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>竹梢听雨</dc:title></metadata>
<manifest>
<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
<item id="a1" href="a1.xhtml" media-type="application/xhtml+xml"/>
<item id="a2" href="a2.xhtml" media-type="application/xhtml+xml"/>
</manifest>
<spine><itemref idref="a1"/><itemref idref="a2"/></spine>
</package>`,
  'EPUB/nav.xhtml': `<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
<nav epub:type="toc"><ol>
<li><a href="a1.xhtml">第1章 竹梢</a></li>
<li><a href="a2.xhtml">第2章 听雨</a></li>
</ol></nav></body></html>`,
  'EPUB/a1.xhtml': chapter('第1章 竹梢', '翀背着书笈，衣袂上沾了露水。'),
  'EPUB/a2.xhtml': chapter('第2章 听雨', '雨打竹叶，声声入耳。')
};
fs.writeFileSync(path.join(OUT, 'sample3.epub'), makeZip(epub3Files));

// ===== DOCX 样本 =====
const docxFiles = {
  '[Content_Types].xml': `<?xml version="1.0" encoding="utf-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>`,
  'word/document.xml': `<?xml version="1.0" encoding="utf-8"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
<w:p><w:r><w:t>第一章 风起</w:t></w:r></w:p>
<w:p><w:r><w:t>风从山口吹来，卷起满地落叶。</w:t></w:r></w:p>
<w:p><w:r><w:t>第二章 云涌</w:t></w:r></w:p>
<w:p><w:r><w:t>云层压得很低。</w:t></w:r></w:p>
</w:body></w:document>`
};
fs.writeFileSync(path.join(OUT, 'sample.docx'), makeZip(docxFiles));

// ===== FB2 样本：两个 section + 书名 + 要丢掉的 base64 图片 =====
const fb2 = `<?xml version="1.0" encoding="utf-8"?>
<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
<description><title-info><genre>prose</genre><book-title>雾港手记</book-title><lang>zh</lang></title-info></description>
<body>
<section>
<title><p>第一章 起雾</p></title>
<epigraph><p>海雾来时，钟声也哑了。</p></epigraph>
<empty-line/>
<p>港口在雾里<emphasis>只剩</emphasis>轮廓。</p>
<p>灯塔的光转了一圈又一圈。</p>
</section>
<section>
<title><p>第二章 退潮</p></title>
<p>潮水退去，滩上留下贝壳。</p>
</section>
</body>
<binary id="cover.jpg" content-type="image/jpeg">AAAAQkJCQ0NDREREREVFRUU=</binary>
</FictionBook>`;
fs.writeFileSync(path.join(OUT, 'sample.fb2'), fb2, 'utf8');

// ===== HTML 样本：title + 样式/脚本要丢掉 + br 换行 + 实体 =====
const html = `<!DOCTYPE html>
<html><head><meta charset="utf-8"><title>灯下漫笔</title>
<style>body{color:red}</style>
<script>var secret="不该出现";</script>
</head>
<body>
<h1>第一章 灯下</h1>
<p>窗外下着细雨，<b>灯影</b>在纸上摇晃。<br>远处传来更声。</p>
<p>他说：&quot;夜还长。&quot;&nbsp;于是又翻了一页。&#x4e2d;&#38388;歇一会儿。</p>
<h2>第二章 夜读</h2>
<p>书页翻动，像风穿过竹林。</p>
</body></html>`;
fs.writeFileSync(path.join(OUT, 'sample.html'), html, 'utf8');

// ===== RTF 样本：中文用 \uN? 转义，另有一处 \'hh 按 GBK 代码页解 =====
function rtfEsc(s) {
  let out = '';
  for (let i = 0; i < s.length; i++) {
    const code = s.charCodeAt(i);
    if (code < 128) {
      const ch = s[i];
      if (ch === '\\' || ch === '{' || ch === '}') out += '\\' + ch;
      else if (ch === '\n') out += '\\par ';
      else out += ch;
    } else {
      const signed = code > 32767 ? code - 65536 : code;
      out += '\\u' + signed + '?';
    }
  }
  return out;
}
const rtf = `{\\rtf1\\ansi\\ansicpg936\\deff0
{\\fonttbl{\\f0\\fnil SimSun;}{\\f1\\fnil Arial;}}
{\\colortbl;\\red0\\green0\\blue0;}
{\\*\\generator DuduTest;}
{\\info{\\title ${rtfEsc('灯下漫笔')}}}
\\pard\\f0\\fs24 ${rtfEsc('第一章 灯下')}\\par
${rtfEsc('窗外下着细雨，灯影在纸上摇晃。')}\\par
${rtfEsc('他说：')}\\'d6\\'d0\\'ce\\'c4${rtfEsc(' 也能解。')}\\par
{\\pict\\pngblip 89504e47}\\par
${rtfEsc('第二章 夜读')}\\par
${rtfEsc('书页翻动，像风穿过竹林。')}\\par
}`;
fs.writeFileSync(path.join(OUT, 'sample.rtf'), rtf, 'utf8');

// ===== ODT 样本：content.xml 的 text:h / text:p，脚注要剔除 =====
const odtFiles = {
  'mimetype': 'application/vnd.oasis.opendocument.text',
  'META-INF/manifest.xml': `<?xml version="1.0" encoding="UTF-8"?>
<manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0">
<manifest:file-entry manifest:full-path="/" manifest:media-type="application/vnd.oasis.opendocument.text"/>
<manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml"/>
</manifest:manifest>`,
  'meta.xml': `<?xml version="1.0" encoding="UTF-8"?>
<office:document-meta xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
 xmlns:dc="http://purl.org/dc/elements/1.1/"><office:meta><dc:title>山行记</dc:title></office:meta></office:document-meta>`,
  'content.xml': `<?xml version="1.0" encoding="UTF-8"?>
<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
 xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
 xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0">
<office:body><office:text>
<text:h text:outline-level="1">第一章 山行</text:h>
<text:p>清晨的露水打湿了鞋面。</text:p>
<text:p>他<text:span>停</text:span>下脚步<text:s/>看了看天色<text:line-break/>继续走。</text:p>
<text:h text:outline-level="2">第二节 溪边</text:h>
<text:p>溪水<text:note text:note-class="footnote"><text:note-body><text:p>这是脚注，不该进正文</text:p></text:note-body></text:note>很清。</text:p>
</office:text></office:body></office:document-content>`
};
fs.writeFileSync(path.join(OUT, 'sample.odt'), makeZip(odtFiles));

// ===== Markdown 样本 =====
const md = [
  '# 星夜札记',
  '',
  '## 第一节 观星',
  '',
  '夜里坐在屋顶上，**风很凉**，*星星*很亮。远处有 `code` 样式的字。',
  '',
  '- 第一颗星',
  '- 第二颗星',
  '',
  '> 引用一句：天上有星。',
  '',
  '[官网](https://example.com) 和 ![插图](img/a.png) 都只是文字。',
  '',
  '---',
  '',
  '### 小标题',
  '',
  '```',
  'let x = 1;',
  '```'
].join('\n');
fs.writeFileSync(path.join(OUT, 'sample.md'), md, 'utf8');


// ===== CBZ / CBR 漫画样本 =====
// 每页一张小 PNG（纯色块 + 序号色带），文件名故意乱序并混入干扰项：
//   __MACOSX/._p1.png（AppleDouble）、.hidden.png（隐藏文件）、notes.txt（非图片）、子目录
function pngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(body), 0);
  return Buffer.concat([len, body, crc]);
}
/** 生成一张 64x96 的 8-bit 调色板 PNG：底色 + 中部横条（用页码决定颜色，页间可区分） */
function makePng(r, g, b, barR, barG, barB) {
  const w = 64, h = 96;
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8;   // bit depth
  ihdr[9] = 3;   // color type: palette
  ihdr[10] = 0; ihdr[11] = 0; ihdr[12] = 0;
  const plte = Buffer.from([r, g, b, barR, barG, barB]);
  const raw = Buffer.alloc((1 + w) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (1 + w)] = 0; // filter none
    for (let x = 0; x < w; x++) {
      raw[y * (1 + w) + 1 + x] = (y >= 40 && y < 56 && x >= 8 && x < 56) ? 1 : 0;
    }
  }
  const idat = zlib.deflateSync(raw);
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  return Buffer.concat([sig, pngChunk('IHDR', ihdr), pngChunk('PLTE', plte),
    pngChunk('IDAT', idat), pngChunk('IEND', Buffer.alloc(0))]);
}

// CBZ：页名故意不按字典序（p10 在 p2 后面靠自然排序），p1 是隐藏文件干扰
const cbzFiles = {
  'comic/__MACOSX/._p1.png': Buffer.from('appledouble'),
  'comic/.hidden.png': Buffer.from('hidden'),
  'comic/notes.txt': 'not an image',
  'comic/p10.png': makePng(10, 20, 30, 250, 250, 250),
  'comic/p2.png': makePng(20, 30, 40, 240, 240, 240),
  'comic/p1.png': makePng(30, 40, 50, 230, 230, 230),
};
fs.writeFileSync(path.join(OUT, 'sample.cbz'), makeZip(cbzFiles));

// CBR：手写 RAR4（store，无压缩）。布局：
//   签名 7B | MainHeader(13B) | FileHeader(7B+34B+name) + 原始数据 ... | EndArc(7B)
// 每个块头 7 字节：crc16(2,LE) type(1) flags(2,LE) headSize(2,LE)，crc16 = crc32(块头[2..]) & 0xffff
const RAR4_SIG = Buffer.from([0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00]);
function rar4Block(type, flags, body) {
  const headSize = 7 + body.length;
  const hdr = Buffer.alloc(7);
  hdr[2] = type;
  hdr.writeUInt16LE(flags, 3);
  hdr.writeUInt16LE(headSize, 5);
  const crc = crc32(Buffer.concat([hdr.subarray(2), body])) & 0xffff;
  hdr.writeUInt16LE(crc, 0);
  return Buffer.concat([hdr, body]);
}
function rar4File(name, data) {
  const nameBuf = Buffer.from(name, 'utf8');
  const body = Buffer.alloc(25 + nameBuf.length);
  body.writeUInt32LE(data.length, 0);       // packSize
  body.writeUInt32LE(data.length, 4);       // unpSize
  body[8] = 2;                              // hostOS = Win32
  body.writeUInt32LE(crc32(data), 9);       // fileCRC
  body.writeUInt32LE(0x3d63036e, 13);       // fileTime（DOS 时间，随便一个固定值）
  body[17] = 29;                            // unpVer 2.9
  body[18] = 0x30;                          // unpMethod = store
  body.writeUInt16LE(nameBuf.length, 19);   // nameSize
  body.writeUInt32LE(0x20, 21);             // fileAttr = archive
  nameBuf.copy(body, 25);
  // flags 0x8020 = LONG_BLOCK | LHD_WINDOW128
  return Buffer.concat([rar4Block(0x74, 0x8020, body), data]);
}
const mainBody = Buffer.alloc(6); // highPosAv(2) + posAv(4)
const cbrPages = [
  ['pages/02.png', makePng(60, 10, 10, 255, 255, 255)],
  ['pages/01.png', makePng(10, 60, 10, 255, 255, 255)],
  ['pages/10.png', makePng(10, 10, 60, 255, 255, 255)],
  ['pages/notes.txt', Buffer.from('not an image')],
  ['pages/__MACOSX/._01.png', Buffer.from('appledouble')],
  ['pages/.hidden.png', Buffer.from('hidden')],
];
const cbrParts = [RAR4_SIG, rar4Block(0x73, 0, mainBody)];
for (const [name, data] of cbrPages) cbrParts.push(rar4File(name, data));
cbrParts.push(rar4Block(0x7b, 0x4000, Buffer.alloc(0)));
fs.writeFileSync(path.join(OUT, 'sample.cbr'), Buffer.concat(cbrParts));

// CBR5：手写 RAR5（store，无压缩），验证 junrar 的 RAR5 路径。
// 布局：签名 8B（52 61 72 21 1a 07 01 00）| MainBlock | FileBlock+数据 ... | EndArc
// 块：crc32(4,LE) 覆盖 [headSizeVint..块尾] | vint headSize（= type..块尾的字节数）| vint type | vint flags
//     [vint dataSize（flags 有 0x0002 时）] | 类型字段...
function rar5Vint(n) {
  const out = [];
  let v = n >>> 0;
  while (true) {
    const b = v & 0x7f;
    v >>>= 7;
    if (v) out.push(b | 0x80); else { out.push(b); break; }
  }
  return Buffer.from(out);
}
function rar5Block(type, flags, body) {
  const hdr = Buffer.concat([rar5Vint(type), rar5Vint(flags), body]);
  const headSize = rar5Vint(hdr.length);
  const crc = Buffer.alloc(4);
  crc.writeUInt32LE(crc32(Buffer.concat([headSize, hdr])), 0);
  return Buffer.concat([crc, headSize, hdr]);
}
function rar5File(name, data) {
  const nameBuf = Buffer.from(name, 'utf8');
  const fields = Buffer.concat([
    rar5Vint(0x0004),                    // fileFlags: FHFL_CRC32
    rar5Vint(data.length),               // unpSize
    rar5Vint(0x20),                      // fileAttr
    (() => { const b = Buffer.alloc(4); b.writeUInt32LE(crc32(data), 0); return b; })(), // fileCRC
    rar5Vint(0),                         // compInfo: method=0 store, algo=0 (RAR5)
    rar5Vint(0),                         // hostOs
    rar5Vint(nameBuf.length),
    nameBuf,
  ]);
  // flags 0x0002 = HFL_DATA → flags 后紧跟 dataSize vint，再是字段
  const hdr = Buffer.concat([rar5Vint(2), rar5Vint(0x0002), rar5Vint(data.length), fields]);
  const headSize = rar5Vint(hdr.length);
  const crc = Buffer.alloc(4);
  crc.writeUInt32LE(crc32(Buffer.concat([headSize, hdr])), 0);
  return Buffer.concat([crc, headSize, hdr, data]);
}
const RAR5_SIG = Buffer.from([0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00]);
const cbr5Pages = [
  ['pics/10.png', makePng(90, 20, 20, 255, 255, 255)],
  ['pics/2.png', makePng(20, 90, 20, 255, 255, 255)],
  ['pics/1.png', makePng(20, 20, 90, 255, 255, 255)],
  ['pics/readme.txt', Buffer.from('not an image')],
  ['pics/__MACOSX/._1.png', Buffer.from('appledouble')],
  ['pics/.hidden.png', Buffer.from('hidden')],
];
const cbr5Parts = [RAR5_SIG, rar5Block(1, 0, rar5Vint(0))];
for (const [name, data] of cbr5Pages) cbr5Parts.push(rar5File(name, data));
cbr5Parts.push(rar5Block(5, 0, rar5Vint(0)));
fs.writeFileSync(path.join(OUT, 'sample-rar5.cbr'), Buffer.concat(cbr5Parts));

// 坏文件：随机字节的 .cbz（导入应报错）
fs.writeFileSync(path.join(OUT, 'broken.cbz'), Buffer.from('this is not a zip file at all'));

console.log('samples -> ' + OUT);
for (const f of fs.readdirSync(OUT)) {
  console.log('  ' + f + '  ' + fs.statSync(path.join(OUT, f)).size + ' bytes');
}

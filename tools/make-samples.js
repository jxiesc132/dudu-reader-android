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

console.log('samples -> ' + OUT);
for (const f of fs.readdirSync(OUT)) {
  console.log('  ' + f + '  ' + fs.statSync(path.join(OUT, f)).size + ' bytes');
}

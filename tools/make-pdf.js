/**
 * 生成 PDF 测试样本：扫描版（每页一张 CCITT G4 传真图，1-bit）+ 简单文字版结构，
 * 供 PdfCheck 自检用。
 * 用法：node tools/make-pdf.js
 * 输出 build/samples/sample-scan.pdf 与 build/samples/sample-scan-g3.pdf
 *
 * 手写 G4（T.6）编码只覆盖测试需要的几种模式：V0 / H（水平）两种就够画出横条图案；
 * 用「整行水平模式」最简单：每行 = H 白游程 + 黑游程（+ 尾白游程）。
 * G4 的 H 模式码是 001，后跟两个一维游程码。
 */
const fs = require('fs');
const path = require('path');

const OUT = path.resolve(__dirname, '../build/samples');
fs.mkdirSync(OUT, { recursive: true });

/* ───────────── CCITT T.4 一维游程码表（编码用） ───────────── */

const WHITE_TERM = {
  0: '00110101', 1: '000111', 2: '0111', 3: '1000', 4: '1011', 5: '1100', 6: '1110', 7: '1111',
  8: '10011', 9: '10100', 10: '00111', 11: '01000', 12: '001000', 13: '000011', 14: '110100', 15: '110101',
  16: '101010', 17: '101011', 18: '0100111', 19: '0001100', 20: '0001000', 21: '0010111', 22: '0000011', 23: '0000100',
  24: '0101000', 25: '0101011', 26: '0010011', 27: '0100100', 28: '0011000', 29: '00000010', 30: '00000011', 31: '00011010',
  32: '00011011', 33: '00010010', 34: '00010011', 35: '00010100', 36: '00010101', 37: '00010110', 38: '00010111', 39: '00101000',
  40: '00101001', 41: '00101010', 42: '00101011', 43: '00101100', 44: '00101101', 45: '00000100', 46: '00000101', 47: '00001010',
  48: '00001011', 49: '01010010', 50: '01010011', 51: '01010100', 52: '01010101', 53: '00100100', 54: '00100101', 55: '01011000',
  56: '01011001', 57: '01011010', 58: '01011011', 59: '01001010', 60: '01001011', 61: '00110010', 62: '00110011', 63: '00110100',
};
const WHITE_MAKEUP = {
  64: '11011', 128: '10010', 192: '010111', 256: '0110111', 320: '00110110', 384: '00110111', 448: '01100100', 512: '01100101',
  576: '01101000', 640: '01100111', 704: '011001100', 768: '011001101', 832: '011010010', 896: '011010011', 960: '011010100', 1024: '011010101',
};
const BLACK_TERM = {
  0: '0000110111', 1: '010', 2: '11', 3: '10', 4: '011', 5: '0011', 6: '0010', 7: '00011',
  8: '000101', 9: '000100', 10: '0000100', 11: '0000101', 12: '0000111', 13: '00000100', 14: '00000111', 15: '000011000',
  16: '0000010111', 17: '0000011000', 18: '0000001000', 19: '00001100111', 20: '00001101000', 21: '00001101100', 22: '00000110111', 23: '00000101000',
  24: '00000010111', 25: '00000011000', 26: '000011001010', 27: '000011001011', 28: '000011001100', 29: '000011001101', 30: '000001101000', 31: '000001101001',
  32: '000001101010', 33: '000001101011', 34: '000011010010', 35: '000011010011', 36: '000011010100', 37: '000011010101', 38: '000011010110', 39: '000011010111',
  40: '000001101100', 41: '000001101101', 42: '000011011010', 43: '000011011011', 44: '000001010100', 45: '000001010101', 46: '000001010110', 47: '000001010111',
  48: '000001100100', 49: '000001100101', 50: '000001010010', 51: '000001010011', 52: '000000100100', 53: '000000110111', 54: '000000111000', 55: '000000100111',
  56: '000000101000', 57: '000001011000', 58: '000001011001', 59: '000000101011', 60: '000000101100', 61: '000001011010', 62: '000001100110', 63: '000001100111',
};
const BLACK_MAKEUP = {
  64: '0000001111', 128: '000011001000', 192: '000011001001', 256: '000001011011', 320: '000000110011', 384: '000000110100', 448: '000000110101', 512: '0000001101100',
};

/** 一个游程长度 → 编码串（>2560 时拆成多个 2560 + 余数） */
function runCode(len, table, makeup) {
  let out = '';
  while (len >= 64) {
    let take = 2560;
    while (take > len || !makeup[take]) {
      take -= 64;
    }
    out += makeup[take];
    len -= take;
  }
  out += table[len];
  return out;
}

/* ───────────── 位写入器 ───────────── */
class BitWriter {
  constructor() { this.bytes = []; this.cur = 0; this.n = 0; }
  write(bits) {
    for (const ch of bits) {
      this.cur = (this.cur << 1) | (ch === '1' ? 1 : 0);
      this.n++;
      if (this.n === 8) { this.bytes.push(this.cur); this.cur = 0; this.n = 0; }
    }
  }
  finish() {
    if (this.n > 0) {
      this.cur <<= (8 - this.n);
      this.bytes.push(this.cur);
      this.cur = 0; this.n = 0;
    }
    return Buffer.from(this.bytes);
  }
}

/* ───────────── G4（T.6）编码：只用 H 模式（整行水平） ───────────── */
/**
 * 把每行「黑段列表」编码成 G4 流。每行：H + 白游程 + 黑游程（可多组），
 * 最后 a0 到 width 用 H 的第二个游程（白）收尾——即每行 1~n 组 H。
 * G4 行首参考行全白，H 模式不依赖参考行，因此可以逐行独立编码。
 */
function encodeG4(rows, width) {
  const bw = new BitWriter();
  for (const spans of rows) {
    // spans: [[s,e], ...] 黑段，已排序不重叠
    let x = 0;
    for (const [s, e] of spans) {
      if (s > x) {
        // 白游程 s-x，然后黑游程 e-s：H 模式（001）+ 白码 + 黑码
        bw.write('001');
        bw.write(runCode(s - x, WHITE_TERM, WHITE_MAKEUP));
        bw.write(runCode(e - s, BLACK_TERM, BLACK_MAKEUP));
        x = e;
      } else {
        // 行首就是黑：先来一个 0 长度的白游程
        bw.write('001');
        bw.write(runCode(0, WHITE_TERM, WHITE_MAKEUP));
        bw.write(runCode(e - s, BLACK_TERM, BLACK_MAKEUP));
        x = e;
      }
    }
    if (x < width) {
      // 收尾白游程：H + 白码 + 黑 0
      bw.write('001');
      bw.write(runCode(width - x, WHITE_TERM, WHITE_MAKEUP));
      bw.write(runCode(0, BLACK_TERM, BLACK_MAKEUP));
    }
  }
  // EOFB
  bw.write('000000000001000000000001');
  return bw.finish();
}

/* ───────────── 极简 PDF 组装 ───────────── */
function buildPdf(pages) {
  // 对象编号从 1 开始：1=Catalog, 2=Pages，之后每页 3 个对象（内容流 / 资源 / 页），最后是图像对象
  const bodies = [null, null]; // 1-based 占位
  const setObj = (num, body) => { bodies[num] = body; };
  const nextNum = () => bodies.length;

  const pageNums = [];
  const imgBodies = []; // {num, dict, data}
  for (const p of pages) {
    const content = `q ${p.width} 0 0 ${p.height} 0 0 cm /Im0 Do Q\n`;
    const contentNum = nextNum();
    setObj(contentNum, `<< /Length ${content.length} >>\nstream\n${content}\nendstream`);
    const resNum = nextNum();
    setObj(resNum, null); // 等图像号定了再回填
    const pageNum = nextNum();
    setObj(pageNum, `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${p.width} ${p.height}]`
      + ` /Resources ${resNum} 0 R /Contents ${contentNum} 0 R >>`);
    const imgNum = nextNum();
    setObj(imgNum, null); // 图像对象单独写（二进制）
    setObj(resNum, `<< /XObject << /Im0 ${imgNum} 0 R >> /ProcSet [/PDF /ImageB] >>`);
    imgBodies.push({ num: imgNum, width: p.width, height: p.height, data: p.g4 });
    pageNums.push(pageNum);
  }
  setObj(1, `<< /Type /Catalog /Pages 2 0 R >>`);
  setObj(2, `<< /Type /Pages /Count ${pageNums.length} /Kids [${pageNums.map(n => n + ' 0 R').join(' ')}] >>`);

  const imgByNum = new Map(imgBodies.map(b => [b.num, b]));
  const chunks = [];
  let offset = 0;
  const offsets = [];
  const push = (buf) => { chunks.push(buf); offset += buf.length; };
  push(Buffer.from('%PDF-1.4\n%\xE2\xE3\xCF\xD3\n', 'latin1'));
  for (let num = 1; num < bodies.length; num++) {
    offsets[num] = offset;
    push(Buffer.from(`${num} 0 obj\n`, 'latin1'));
    const img = imgByNum.get(num);
    if (img) {
      const dict = `<< /Type /XObject /Subtype /Image /Width ${img.width} /Height ${img.height}`
        + ` /ImageMask true /BitsPerComponent 1 /Filter /CCITTFaxDecode`
        + ` /DecodeParms << /K -1 /Columns ${img.width} /Rows ${img.height} >>`
        + ` /Length ${img.data.length} >>\nstream\n`;
      push(Buffer.from(dict, 'latin1'));
      push(img.data);
      push(Buffer.from('\nendstream\n', 'latin1'));
    } else {
      push(Buffer.from(bodies[num] + '\n', 'latin1'));
    }
    push(Buffer.from('endobj\n', 'latin1'));
  }
  const xrefPos = offset;
  const count = bodies.length - 1;
  let xref = `xref\n0 ${count + 1}\n0000000000 65535 f \n`;
  for (let i = 1; i <= count; i++) {
    xref += String(offsets[i]).padStart(10, '0') + ' 00000 n \n';
  }
  const trailer = `trailer\n<< /Size ${count + 1} /Root 1 0 R >>\nstartxref\n${xrefPos}\n%%EOF\n`;
  push(Buffer.from(xref + trailer, 'latin1'));
  return Buffer.concat(chunks);
}

/* ───────────── 画图案 ───────────── */
/** 第 n 页：画一个「页框 + n 条横杠」的图案，黑段列表 */
function makeRows(pageNo, width, height) {
  const rows = [];
  for (let y = 0; y < height; y++) {
    const spans = [];
    if (y < 4 || y >= height - 4) {
      spans.push([0, width]); // 上下粗边
    } else if (y % 40 < 3) {
      spans.push([20, width - 20]); // 横杠
    } else if (y > 60 && y < 60 + pageNo * 18) {
      spans.push([30, 30 + 80 + (pageNo % 7) * 10]); // 随页码变长的黑块，确保每页像素不同
    }
    rows.push(spans);
  }
  return rows;
}

const W = 200, H = 280;
const pages3 = [];
for (let i = 1; i <= 3; i++) {
  const rows = makeRows(i, W, H);
  pages3.push({ width: W, height: H, g4: encodeG4(rows, W) });
}
const pdf = buildPdf(pages3);
fs.writeFileSync(path.join(OUT, 'sample-scan.pdf'), pdf);
console.log('sample-scan.pdf', pdf.length, 'bytes, 3 pages', W + 'x' + H);

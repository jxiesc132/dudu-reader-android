// 手写 DjVu 编码器（只为造测试样本）：ZP / BZZ / JB2 / IW44 灰层 / IFF 容器
'use strict';
const fs = require('fs');

const ZP_TABLE = [
  [[32768,0,84,145],[32768,0,3,4],[32768,0,4,3],[27581,4261,5,1]],
  [[27581,4261,6,2],[23877,7976,7,3],[23877,7976,8,4],[20921,11219,9,5]],
  [[20921,11219,10,6],[18451,14051,11,7],[18451,14051,12,8],[16341,16524,13,9]],
  [[16341,16524,14,10],[14513,18685,15,11],[14513,18685,16,12],[12917,20573,17,13]],
  [[12917,20573,18,14],[11517,22224,19,15],[11517,22224,20,16],[10277,23665,21,17]],
  [[10277,23665,22,18],[9131,24923,23,19],[9131,24923,24,20],[8071,26021,25,21]],
  [[8071,26021,26,22],[7099,26978,27,23],[7099,26978,28,24],[6213,27810,29,25]],
  [[6213,27810,30,26],[5411,28532,31,27],[5411,28532,32,28],[4691,29158,33,29]],
  [[4691,29158,34,30],[4047,29700,35,31],[4047,29700,36,32],[3477,30166,37,33]],
  [[3477,30166,38,34],[2973,30568,39,35],[2973,30568,40,36],[2531,30914,41,37]],
  [[2531,30914,42,38],[2145,31210,43,39],[2145,31210,44,40],[1809,31463,45,41]],
  [[1809,31463,46,42],[1521,31678,47,43],[1521,31678,48,44],[1273,31861,49,45]],
  [[1273,31861,50,46],[1061,32015,51,47],[1061,32015,52,48],[881,32145,53,49]],
  [[881,32145,54,50],[729,32254,55,51],[729,32254,56,52],[601,32346,57,53]],
  [[601,32346,58,54],[493,32422,59,55],[493,32422,60,56],[403,32486,61,57]],
  [[403,32486,62,58],[329,32538,63,59],[329,32538,64,60],[267,32581,65,61]],
  [[267,32581,66,62],[213,32619,67,63],[213,32619,68,64],[165,32653,69,65]],
  [[165,32653,70,66],[123,32682,71,67],[123,32682,72,68],[87,32707,73,69]],
  [[87,32707,74,70],[59,32727,75,71],[59,32727,76,72],[35,32743,77,73]],
  [[35,32743,78,74],[19,32754,79,75],[19,32754,80,76],[7,32762,81,77]],
  [[7,32762,82,78],[1,32767,81,79],[1,32767,82,80],[22165,0,9,85]],
  [[9454,0,86,226],[32768,0,5,6],[3376,0,88,176],[18458,0,89,143]],
  [[1153,0,90,138],[13689,0,91,141],[378,0,92,112],[9455,0,93,135]],
  [[123,0,94,104],[6520,0,95,133],[40,0,96,100],[4298,0,97,129]],
  [[13,0,82,98],[2909,0,99,127],[52,0,76,72],[1930,0,101,125]],
  [[160,0,70,102],[1295,0,103,123],[279,0,66,60],[856,0,105,121]],
  [[490,0,106,110],[564,0,107,119],[324,0,66,108],[371,0,109,117]],
  [[564,0,60,54],[245,0,111,115],[851,0,56,48],[161,0,69,113]],
  [[1477,0,114,134],[282,0,65,59],[975,0,116,132],[426,0,61,55]],
  [[645,0,118,130],[646,0,57,51],[427,0,120,128],[979,0,53,47]],
  [[282,0,122,126],[1477,0,49,41],[186,0,124,62],[2221,0,43,37]],
  [[122,0,72,66],[3276,0,39,31],[491,0,60,54],[4866,0,33,25]],
  [[742,0,56,50],[7041,0,29,131],[1118,0,52,46],[9455,0,23,17]],
  [[1680,0,48,40],[10341,0,23,15],[2526,0,42,136],[14727,0,137,7]],
  [[3528,0,38,32],[11417,0,21,139],[4298,0,140,172],[15199,0,15,9]],
  [[2909,0,142,170],[22165,0,9,85],[1930,0,144,168],[32768,0,141,248]],
  [[1295,0,146,166],[9454,0,147,247],[856,0,148,164],[3376,0,149,197]],
  [[564,0,150,162],[1153,0,151,95],[371,0,152,160],[378,0,153,173]],
  [[245,0,154,158],[123,0,155,165],[161,0,70,156],[40,0,157,161]],
  [[282,0,66,60],[13,0,81,159],[426,0,62,56],[52,0,75,71]],
  [[646,0,58,52],[160,0,69,163],[979,0,54,48],[279,0,65,59]],
  [[1477,0,50,42],[490,0,167,171],[2221,0,44,38],[324,0,65,169]],
  [[3276,0,40,32],[564,0,59,53],[4866,0,34,26],[851,0,55,47]],
  [[7041,0,30,174],[1477,0,175,193],[9455,0,24,18],[975,0,177,191]],
  [[11124,0,178,222],[645,0,179,189],[8221,0,180,218],[427,0,181,187]],
  [[5909,0,182,216],[282,0,183,185],[4023,0,184,214],[186,0,69,61]],
  [[2663,0,186,212],[491,0,59,53],[1767,0,188,210],[742,0,55,49]],
  [[1174,0,190,208],[1118,0,51,45],[781,0,192,206],[1680,0,47,39]],
  [[518,0,194,204],[2526,0,41,195],[341,0,196,202],[3528,0,37,31]],
  [[225,0,198,200],[11124,0,199,243],[148,0,72,64],[8221,0,201,239]],
  [[392,0,62,56],[5909,0,203,237],[594,0,58,52],[4023,0,205,235]],
  [[899,0,54,48],[2663,0,207,233],[1351,0,50,44],[1767,0,209,231]],
  [[2018,0,46,38],[1174,0,211,229],[3008,0,40,34],[781,0,213,227]],
  [[4472,0,36,28],[518,0,215,225],[6618,0,30,22],[341,0,217,223]],
  [[9455,0,26,16],[225,0,219,221],[12814,0,20,220],[148,0,71,63]],
  [[17194,0,14,8],[392,0,61,55],[17533,0,14,224],[594,0,57,51]],
  [[24270,0,8,2],[899,0,53,47],[32768,0,228,87],[1351,0,49,43]],
  [[18458,0,230,246],[2018,0,45,37],[13689,0,232,244],[3008,0,39,33]],
  [[9455,0,234,238],[4472,0,35,27],[6520,0,138,236],[6618,0,29,21]],
  [[10341,0,24,16],[9455,0,25,15],[14727,0,240,8],[12814,0,19,241]],
  [[11417,0,22,242],[17194,0,13,7],[15199,0,16,10],[17533,0,13,245]],
  [[22165,0,10,2],[24270,0,7,1],[32768,0,244,83],[32768,0,249,250]],
  [[22165,0,10,2],[18458,0,89,143],[18458,0,230,246],[32768,0,0,0]],
  [[32768,0,0,0],[32768,0,0,0],[32768,0,0,0],[32768,0,0,0]],
];
const ZP_FLAT = ZP_TABLE.flat();

class ZpEnc {
  constructor() { this.a = 0; this.lo = 0n; this.hi = 0x10000n; this.o = 0n; this.bits = 16; }
  split(z, upper) {
    const bound = BigInt(z) + this.o;
    if (upper) { if (this.lo < bound) this.lo = bound; }
    else { if (this.hi > bound) this.hi = bound; }
    if (this.lo >= this.hi) throw new Error('zpEncoder: empty interval');
  }
  lps(z) {
    this.split(z, false);
    const d = 0x10000 - z;
    this.a += d;
    this.o -= BigInt(d);
  }
  renorm() {
    while (this.a >= 0x8000) {
      this.a = this.a + this.a - 0x10000;
      this.lo <<= 1n; this.hi <<= 1n; this.o <<= 1n;
      this.o += 0x10000n;
      this.bits++;
    }
  }
  encode(ctx, idx, bit) {
    const s = ZP_FLAT[ctx[idx]];
    let z = this.a + s[0];
    const d = 0x6000 + ((z + this.a) >> 2);
    if (z > d) z = d;
    if (bit === (ctx[idx] & 1)) {
      this.split(z, true);
      if (this.a >= s[1] && z >= 0x8000) ctx[idx] = s[2];
      this.a = z;
    } else {
      this.lps(z);
      ctx[idx] = s[3];
    }
    this.renorm();
  }
  encodePass(bit) {
    const z = 0x8000 + (this.a >> 1);
    if (bit === 0) { this.split(z, true); this.a = z; } else { this.lps(z); }
    this.renorm();
  }
  encodePassIW(bit) {
    const z = 0x8000 + ((3 * this.a) >> 3);
    if (bit === 0) { this.split(z, true); this.a = z; } else { this.lps(z); }
    this.renorm();
  }
  bytes() {
    let x = this.lo << 1n;
    const n = this.bits + 1;
    if (x + 1n >= (this.hi << 1n)) throw new Error('zpEncoder: no room for the tail');
    const nbytes = Math.floor((n + 7) / 8);
    const pad = nbytes * 8 - n;
    x = x << BigInt(pad);
    x = x | BigInt((1 << pad) - 1);
    const out = Buffer.alloc(nbytes);
    let hex = x.toString(16);
    if (hex.length % 2) hex = '0' + hex;
    const b = Buffer.from(hex, 'hex');
    b.copy(out, nbytes - b.length);
    return out;
  }
}

// ---------------- BZZ ----------------
function suffixArray(data) {
  const n = data.length + 1;
  const sa = new Array(n), rank = new Array(n), tmp = new Array(n);
  for (let i = 0; i < n; i++) { sa[i] = i; rank[i] = i < data.length ? data[i] + 1 : 0; }
  for (let step = 1; ; step *= 2) {
    const key = (i) => [rank[i], i + step < n ? rank[i + step] : -1];
    const keys = new Array(n);
    for (let i = 0; i < n; i++) keys[i] = key(i);
    sa.sort((a, b) => (keys[a][0] - keys[b][0]) || (keys[a][1] - keys[b][1]));
    tmp[sa[0]] = 0;
    for (let i = 1; i < n; i++) {
      const p = keys[sa[i - 1]], c = keys[sa[i]];
      tmp[sa[i]] = tmp[sa[i - 1]] + ((p[0] !== c[0] || p[1] !== c[1]) ? 1 : 0);
    }
    for (let i = 0; i < n; i++) rank[i] = tmp[i];
    if (rank[sa[n - 1]] === n - 1) return sa;
  }
}
function burrowsWheeler(data) {
  const n = data.length + 1;
  const sa = suffixArray(data);
  const out = Buffer.alloc(n);
  let marker = -1;
  for (let i = 0; i < sa.length; i++) {
    const s = sa[i];
    if (s === 0) { marker = i; continue; }
    out[i] = data[s - 1];
  }
  return { out, marker };
}
class BzzEnc {
  constructor() { this.zp = new ZpEnc(); this.ctx = new Uint8Array(262); }
  raw(b, v) { for (let i = b - 1; i >= 0; i--) this.zp.encodePass((v >> i) & 1); }
  bin(offset, b, v) {
    let n = 1;
    for (let i = b - 1; i >= 0; i--) {
      const bit = (v >> i) & 1;
      this.zp.encode(this.ctx, offset + n - 1, bit);
      n = (n << 1) | bit;
    }
  }
  mtfIndex(idx, prev) {
    let cx = prev < 2 ? prev : 2;
    this.zp.encode(this.ctx, cx, idx === 0 ? 1 : 0);
    if (idx === 0) return;
    this.zp.encode(this.ctx, cx + 3, idx === 1 ? 1 : 0);
    if (idx === 1) return;
    for (let bits = 1, base = 6; bits <= 7; bits++, base += 1 << bits) {
      const in_ = idx < (2 << bits) ? 1 : 0;
      this.zp.encode(this.ctx, base, in_);
      if (in_) { this.bin(base + 1, bits, idx - (1 << bits)); return; }
    }
  }
  block(data) {
    const { out: bwt, marker } = burrowsWheeler(data);
    const size = bwt.length;
    this.raw(24, size);
    this.zp.encodePass(0);
    const mtf = new Array(256), pos = new Array(256);
    for (let i = 0; i < 256; i++) { mtf[i] = i; pos[i] = i; }
    const freq = [0, 0, 0, 0];
    let fadd = 4, idx = 3;
    for (let i = 0; i < bwt.length; i++) {
      if (i === marker) { this.mtfIndex(256, idx); idx = 256; continue; }
      const c = bwt[i];
      const next = pos[c];
      this.mtfIndex(next, idx);
      idx = next;
      fadd += fadd;
      if (fadd > 0x10000000) {
        fadd >>= 24;
        for (let j = 0; j < 4; j++) freq[j] >>= 24;
      }
      let fc = fadd;
      if (idx < 4) fc += freq[idx];
      let k = idx;
      for (; k > 3; k--) { mtf[k] = mtf[k - 1]; pos[mtf[k]] = k; }
      for (; k > 0 && fc >= freq[k - 1]; k--) { mtf[k] = mtf[k - 1]; pos[mtf[k]] = k; freq[k] = freq[k - 1]; }
      mtf[k] = c; pos[c] = k; freq[k] = fc;
    }
  }
  finish() { this.raw(24, 0); return this.zp.bytes(); }
}
function bzzEncode(data) {
  const e = new BzzEnc();
  // 每块 <= 1 MiB，这里样本都很小，一块就够
  if (data.length > 0) e.block(data);
  return e.finish();
}

// ---------------- JB2（只编 nonSymbol 直绘符号） ----------------
const JB2_START = 0, JB2_NON_SYMBOL = 8, JB2_END = 11;
const NUM_RECORD_TYPE = 0, NUM_IMAGE_SIZE = 1, NUM_SYMBOL_WIDTH = 3, NUM_SYMBOL_HEIGHT = 4;
const NUM_COLUMN = 7, NUM_ROW = 8;
const MAX_JB2 = 262142;
class Jb2Enc {
  constructor() { this.e = new ZpEnc(); this.nums = []; this.direct = new Uint8Array(1024); this.refine = new Uint8Array(1); }
  node(c) {
    if (!this.nums[c]) this.nums[c] = { ctx: new Uint8Array(1), kids: [null, null] };
    return this.nums[c];
  }
  kid(n, b) { if (!n.kids[b]) n.kids[b] = { ctx: new Uint8Array(1), kids: [null, null] }; return n.kids[b]; }
  num(c, low, high, v) {
    if (low === high) return;
    let node = this.node(c);
    let neg = high < 0;
    if (low < 0 && high >= 0) {
      const b = v < 0 ? 0 : 1;
      this.e.encode(node.ctx, 0, b);
      neg = v < 0;
    }
    node = this.kid(node, neg ? 0 : 1);
    let vmin = Math.max(low, 0), vmax = high, a = v;
    if (neg) { vmin = -Math.min(high, -1) - 1; vmax = -low - 1; a = -v - 1; }
    for (let k = 0; k <= 18; k++) {
      let lo = (1 << k) - 1, hi = (1 << (k + 1)) - 2;
      let in_;
      if (hi < vmin) in_ = 0;
      else if (hi >= vmax) in_ = 1;
      else { in_ = (a >= lo && a <= hi) ? 1 : 0; this.e.encode(node.ctx, 0, 1 - in_); }
      node = this.kid(node, in_);
      if (in_ === 0) continue;
      while (lo < hi) {
        const mid = (lo + hi) >> 1;
        let bit;
        if (mid < vmin) bit = 1;
        else if (mid + 1 > vmax) bit = 0;
        else { bit = a > mid ? 1 : 0; this.e.encode(node.ctx, 0, bit); }
        node = this.kid(node, bit);
        if (bit === 1) lo = mid + 1; else hi = mid;
      }
      return;
    }
    throw new Error('jb2Encoder: number out of range');
  }
  bitmap(b) {
    const w = b.w, h = b.h;
    const at = (x, y) => (x < 0 || y < 0 || x >= w || y >= h) ? 0 : b.pix[y * w + x];
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
      const cx = at(x - 1, y - 2) << 9 | at(x, y - 2) << 8 | at(x + 1, y - 2) << 7
        | at(x - 2, y - 1) << 6 | at(x - 1, y - 1) << 5 | at(x, y - 1) << 4 | at(x + 1, y - 1) << 3 | at(x + 2, y - 1) << 2
        | at(x - 2, y) << 1 | at(x - 1, y);
      this.e.encode(this.direct, cx, b.pix[y * w + x]);
    }
  }
}
function solid(w, h) { const pix = new Uint8Array(w * h); pix.fill(1); return { w, h, pix }; }
function encodeJB2(w, h, blits) {
  const j = new Jb2Enc();
  j.num(NUM_RECORD_TYPE, JB2_START, JB2_END, JB2_START);
  j.num(NUM_IMAGE_SIZE, 0, MAX_JB2, w);
  j.num(NUM_IMAGE_SIZE, 0, MAX_JB2, h);
  j.e.encode(j.refine, 0, 0);
  for (const b of blits) {
    j.num(NUM_RECORD_TYPE, JB2_START, JB2_END, JB2_NON_SYMBOL);
    j.num(NUM_SYMBOL_WIDTH, 0, MAX_JB2, b.shape.w);
    j.num(NUM_SYMBOL_HEIGHT, 0, MAX_JB2, b.shape.h);
    j.bitmap(b.shape);
    j.num(NUM_COLUMN, 1, Math.max(1, w), b.x + 1);
    j.num(NUM_ROW, 1, Math.max(1, h), h - b.y);
  }
  j.num(NUM_RECORD_TYPE, JB2_START, JB2_END, JB2_END);
  return j.e.bytes();
}

// ---------------- IW44 灰层 ----------------
const INITIAL_STEPS = [0x04000, 0x08000, 0x08000, 0x10000, 0x10000, 0x10000, 0x20000, 0x20000,
  0x20000, 0x40000, 0x40000, 0x40000, 0x80000, 0x40000, 0x40000, 0x80000];
const BAND_BUCKETS = [[0, 1], [1, 1], [2, 1], [3, 1], [4, 4], [8, 4], [12, 4], [16, 16], [32, 16], [48, 16]];
const FLAG_ACTIVE = 1, FLAG_POTENTIAL = 2;
function stepIndex(i) {
  if (i < 4) return i;
  if (i < 16) return 4 + ((i - 4) >> 2);
  if (i < 64) return 7 + ((i - 16) >> 4);
  if (i < 256) return 10 + ((i - 64) >> 6);
  return 13 + ((i - 256) >> 8);
}
class IwComp {
  constructor(w, h) {
    this.blocksWide = (w + 31) >> 5;
    this.blocksHigh = (h + 31) >> 5;
    this.coef = [];
    for (let i = 0; i < this.blocksWide * this.blocksHigh; i++) this.coef.push(new Int32Array(1024));
    this.step = INITIAL_STEPS.slice();
    this.band = 0;
    this.bucketCtx = new Uint8Array(1);
    this.coefCtx = [];
    for (let b = 0; b < 10; b++) { const x = []; for (let a = 0; a < 2; a++) { const y = []; for (let n = 0; n < 4; n++) y.push(new Uint8Array(1)); x.push(y); } this.coefCtx.push(x); }
    this.activateCtx = []; for (let a = 0; a < 2; a++) { const y = []; for (let n = 0; n < 8; n++) y.push(new Uint8Array(1)); this.activateCtx.push(y); }
    this.increaseCtx = new Uint8Array(1);
  }
  endSlice() {
    let lo = 0, hi = 6;
    if (this.band > 0) { lo = 6 + this.band; hi = 6 + this.band; }
    for (let i = lo; i <= hi; i++) this.step[i] >>= 1;
    this.band = (this.band + 1) % 10;
  }
}
/** 编一个 w×h 的灰色 IW44 图层：impulses 里每个 {block,index,negative,maxStep} 在允许时激活一次，之后不再升高 */
function encodeGrayImpulses(w, h, slices, impulses) {
  const c = new IwComp(w, h);
  const e = new ZpEnc();
  const bit = (v) => (v ? 1 : 0);
  for (let s = 0; s < slices; s++) {
    for (let b = 0; b < c.coef.length; b++) {
      const coef = c.coef[b];
      const first = BAND_BUCKETS[c.band][0], n = BAND_BUCKETS[c.band][1];
      const start = first * 16, end = (first + n) * 16;
      const flags = new Uint8Array(1024);
      const bucketFlags = new Uint8Array(64);
      let bandFlags = 0;
      for (let j = start; j < end; j++) {
        const st = c.step[stepIndex(j)];
        if (st > 0 && st < 0x8000) {
          const f = coef[j] !== 0 ? FLAG_ACTIVE : FLAG_POTENTIAL;
          flags[j] = f; bucketFlags[j >> 4] |= f; bandFlags |= f;
        }
      }
      let bandActive = (bandFlags & FLAG_ACTIVE) ? 1 : 0;
      // 当前块、当前波段里可激活的脉冲（每个块每个波段至多一个）
      let hit = null;
      for (const imp of impulses) {
        if (imp.block !== b) continue;
        const i = imp.index;
        if (i >= start && i < end && flags[i] === FLAG_POTENTIAL && c.step[stepIndex(i)] <= imp.maxStep) { hit = imp; break; }
      }
      const i = hit ? hit.index : -1;
      let decodeBuckets = true;
      if (n === 16 && bandActive === 0) {
        decodeBuckets = false;
        if (bandFlags & FLAG_POTENTIAL) { e.encode(c.bucketCtx, 0, bit(hit !== null)); decodeBuckets = hit !== null; }
      }
      if (decodeBuckets) {
        for (let j = first; j < first + n; j++) {
          if (!(bucketFlags[j] & FLAG_POTENTIAL)) continue;
          let n0 = 0;
          if (c.band > 0) {
            for (let q = 4 * j; q < 4 * j + 4; q++) if (coef[q] !== 0) n0++;
            n0 = Math.min(n0, 3);
          }
          e.encode(c.coefCtx[c.band][bandActive][n0], 0, bit(hit !== null && (i >> 4) === j));
        }
        if (hit) {
          const j = i >> 4;
          const active = (bucketFlags[j] & FLAG_ACTIVE) ? 1 : 0;
          let np = 0;
          for (let k = 16 * j; k < 16 * j + 16; k++) if (flags[k] === FLAG_POTENTIAL) np++;
          for (let k = 16 * j; k < 16 * j + 16; k++) {
            if (flags[k] !== FLAG_POTENTIAL) continue;
            e.encode(c.activateCtx[active][Math.min(7, np)], 0, bit(k === i));
            if (k === i) {
              let v = Math.floor(11 * c.step[stepIndex(k)] / 8);
              if (hit.negative) v = -v;
              e.encodePassIW(bit(hit.negative));
              coef[k] = v;
              np = 0;
            }
            if (np > 0) np--;
          }
        }
      }
      for (let j = start; j < end; j++) {
        if (flags[j] !== FLAG_ACTIVE) continue;
        const st = c.step[stepIndex(j)];
        let a = coef[j];
        const neg = a < 0;
        if (neg) a = -a;
        if (a <= 3 * st) e.encode(c.increaseCtx, 0, 0); else e.encodePassIW(0);
        a = Math.floor(a / (2 * st)) * (2 * st) + (st >> 1);
        if (neg) a = -a;
        coef[j] = a;
      }
    }
    c.endSlice();
  }
  return e.bytes();
}
/** 灰色 BG44 / FG44 块：头 7 字节 + 编码数据 */
function grayLayerChunk(w, h, slices, impulses) {
  const data = encodeGrayImpulses(w, h, slices, impulses || []);
  return Buffer.concat([Buffer.from([0, slices & 0xff, 0x81, 2, (w >> 8) & 0xff, w & 0xff, (h >> 8) & 0xff, h & 0xff, 0x80]), data]);
}

// ---------------- IFF 容器 ----------------
function djvuChunk(id, body) {
  const head = Buffer.alloc(8);
  head.write(id, 0, 4, 'ascii');
  head.writeUInt32BE(body.length, 4);
  const parts = [head, body];
  if (body.length % 2 === 1) parts.push(Buffer.from([0]));
  return Buffer.concat(parts);
}
function djvuInfo(w, h, flags) {
  return Buffer.from([(w >> 8) & 0xff, w & 0xff, (h >> 8) & 0xff, h & 0xff, 24, 0, 100, 0, 22, flags & 0xff]);
}
/** 单页 DJVU 的 FORM 内容（不含 "FORM" 头和长度） */
function djvuFormBody(w, h, flags, chunks) {
  const parts = [Buffer.from('DJVU', 'ascii'), djvuChunk('INFO', djvuInfo(w, h, flags))];
  for (const [id, body] of chunks) parts.push(djvuChunk(id, body));
  return Buffer.concat(parts);
}
function djvuPage(w, h, flags, chunks) {
  return djvuChunk('FORM', djvuFormBody(w, h, flags, chunks));
}
function writeDjvu(path, w, h, flags, chunks) {
  fs.writeFileSync(path, Buffer.concat([Buffer.from('AT&T', 'ascii'), djvuPage(w, h, flags, chunks)]));
}
/** FGbz 调色板块：colors 是 [r,g,b] 数组（存 BGR），index 是每个 blit 的颜色下标（可为空） */
function fgbzChunk(colors, index) {
  const head = Buffer.alloc(3);
  head[0] = index ? 0x80 : 0;
  head.writeUInt16BE(colors.length, 1);
  const parts = [head];
  for (const [r, g, b] of colors) parts.push(Buffer.from([b, g, r]));
  if (index) {
    const cnt = Buffer.alloc(3);
    cnt.writeUIntBE(index.length, 0, 3);
    const raw = Buffer.alloc(index.length * 2);
    index.forEach((v, i) => raw.writeUInt16BE(v, i * 2));
    parts.push(cnt, bzzEncode(raw));
  }
  return Buffer.concat(parts);
}
module.exports = { ZpEnc, bzzEncode, encodeJB2, solid, encodeGrayImpulses, grayLayerChunk, djvuChunk, djvuInfo, djvuFormBody, djvuPage, writeDjvu, fgbzChunk };

// ---------------- 测试样本生成（node tools/make-djvu.js） ----------------
if (require.main === module) {
  const path = require('path');
  const OUT = path.resolve(__dirname, '../build/samples');
  fs.mkdirSync(OUT, { recursive: true });
  const write = (name, buf) => fs.writeFileSync(path.join(OUT, name), buf);

  /** 单页 FORM 的 chunk 列表：可选灰底 / 调色板 / 多个 blit */
  function pageChunks(blits, opts) {
    opts = opts || {};
    const chunks = [['Sjbz', encodeJB2(opts.w || 64, opts.h || 96, blits)]];
    if (opts.gray) chunks.push(['BG44', grayLayerChunk(opts.w || 64, opts.h || 96, opts.slices || 1, opts.impulses || [])]);
    if (opts.colors) chunks.push(['FGbz', fgbzChunk(opts.colors, opts.index)]);
    return chunks;
  }
  function writeOne(name, w, h, flags, blits, opts) {
    const o = Object.assign({ w, h }, opts || {});
    writeDjvu(path.join(OUT, name), w, h, flags || 0, pageChunks(blits, o));
  }

  // 1) 纯位图页：白底 + 一块 20x30 实心黑块 @ (10,20)
  writeOne('sample.djvu', 64, 96, 0, [{ shape: solid(20, 30), x: 10, y: 20 }]);
  // 2) 灰底（BG44）：黑块 + 灰背景（无脉冲时灰值 127）
  writeOne('sample-gray.djvu', 64, 96, 0, [{ shape: solid(20, 30), x: 10, y: 20 }],
      { gray: true, slices: 1 });
  // 3) 调色板（FGbz）：红块 @ (10,20) 20x30 + 蓝块 @ (40,60) 10x10
  writeOne('sample-palette.djvu', 64, 96, 0,
      [{ shape: solid(20, 30), x: 10, y: 20 }, { shape: solid(10, 10), x: 40, y: 60 }],
      { gray: true, slices: 1, colors: [[255, 0, 0], [0, 0, 255]], index: [0, 1] });
  // 4) 旋转 180°（INFO 标志 2）：黑块在显示坐标里转到右下
  writeOne('sample-rot180.djvu', 64, 96, 2, [{ shape: solid(20, 30), x: 10, y: 20 }]);
  // 5) 多页 bundled DJVM：3 页，黑块位置逐页右移
  {
    const names = ['p0001.djvu', 'p0002.djvu', 'p0003.djvu'];
    const forms = [0, 1, 2].map((idx) => djvuFormBody(64, 96, 0,
        pageChunks([{ shape: solid(20, 30), x: 5 + idx * 5, y: 10 }], { w: 64, h: 96 })));
    const dir = [];
    for (let i = 0; i < 3; i++) dir.push(0, 0, 0); // sizes（3n 字节，未用）
    for (let i = 0; i < 3; i++) dir.push(1);       // flags：type=1（PageComponent）
    for (const nm of names) { for (const ch of nm) dir.push(ch.charCodeAt(0)); dir.push(0); }
    const bzz = bzzEncode(Buffer.from(dir));
    const dirmBodyLen = 3 + 4 * 3 + bzz.length;
    const headerLen = 4 + 4 + 4 + 4; // AT&T + FORM + size + DJVM
    const base = headerLen + 8 + dirmBodyLen + (dirmBodyLen % 2);
    const pageChunksArr = forms.map((f) => djvuChunk('FORM', f));
    const offs = [];
    let cur = base;
    for (const pc of pageChunksArr) { offs.push(cur); cur += pc.length; }
    const dirmRaw = Buffer.alloc(dirmBodyLen);
    dirmRaw[0] = 0x80; dirmRaw[1] = 0; dirmRaw[2] = 3;
    offs.forEach((o, i) => dirmRaw.writeUInt32BE(o, 3 + 4 * i));
    bzz.copy(dirmRaw, 3 + 12);
    const formBody = Buffer.concat([Buffer.from('DJVM', 'ascii'), djvuChunk('DIRM', dirmRaw), ...pageChunksArr]);
    write('sample-multi.djvu', Buffer.concat([Buffer.from('AT&T', 'ascii'), djvuChunk('FORM', formBody)]));
  }
  // 6) 坏样本：不是 DjVu（导入应报错）
  write('broken.djvu', Buffer.from('this is not a djvu file at all'));
  // 7) 坏样本：截断的 FORM（chunk 长度超出文件）
  {
    const good = fs.readFileSync(path.join(OUT, 'sample.djvu'));
    write('broken-trunc.djvu', good.slice(0, Math.max(12, Math.floor(good.length / 2))));
  }

  console.log('djvu samples -> ' + OUT);
  for (const f of ['sample.djvu', 'sample-gray.djvu', 'sample-palette.djvu', 'sample-rot180.djvu',
    'sample-multi.djvu', 'broken.djvu', 'broken-trunc.djvu']) {
    console.log('  ' + f + '  ' + fs.statSync(path.join(OUT, f)).size + ' bytes');
  }
}

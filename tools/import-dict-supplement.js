/**
 * 从 mapull/chinese-dictionary（MIT）生成两份补充字典数据：
 *   assets/dict/supplement.dat —— 我们拼音表里有读音、但新华字典包没收录的字，补齐释义
 *   assets/dict/glyph.dat      —— 只有部首笔画的字形表，查字弹窗兜底用
 *
 * 用法：node tools/import-dict-supplement.js [数据目录]
 * 数据目录默认 build/dict-cache，需含 char_detail.json 与 char_base.json：
 *   https://cdn.jsdelivr.net/gh/mapull/chinese-dictionary@main/character/char_detail.json
 *   https://cdn.jsdelivr.net/gh/mapull/chinese-dictionary@main/character/char_base.json
 *
 * supplement.dat 格式与 xinhua.dat 相同：DUDU_DICT_V1 头 + 每行「字|拼音|部首|笔画|释义」。
 * 主读音沿用拼音表 dict.txt 的读音（mapull 的首读音不一定和我们一致），其余读音写成「另读 xx：…」。
 * glyph.dat 格式：每行「字|部首|笔画」。
 */
const fs = require('fs');
const path = require('path');

const SRC = process.argv[2] || path.resolve(__dirname, '../build/dict-cache');
const ASSETS = path.resolve(__dirname, '../app/src/main/assets');
const OUT = path.join(ASSETS, 'dict');

/** 释义里用到的圈号，多于 20 条的部分不再编号 */
const CIRCLE = '⒈⒉⒊⒋⒌⒍⒎⒏⒐⒑⒒⒓⒔⒕⒖⒗⒘⒙⒚⒛';
/** 合法拼音：小写拉丁 + 带调元音 + 鼻音 ńňǹ */
const PINYIN_RE = /^[a-zāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜüńňǹ]+$/;
/** 汉字（含扩展 A） */
const HAN_RE = /[\u3400-\u9fff]/;

function isHanOne(s) {
  return typeof s === 'string' && s.length === 1 && s.charCodeAt(0) >= 0x3400 && s.charCodeAt(0) <= 0x9fff;
}

function readJsonLines(file) {
  const out = [];
  for (const line of fs.readFileSync(file, 'utf8').split('\n')) {
    const t = line.trim().replace(/^,|,$/g, '');
    if (!t) {
      continue;
    }
    try {
      out.push(JSON.parse(t));
    } catch (e) {
      // 上游个别行截断或带逗号，跳过这一条，其余继续
    }
  }
  return out;
}

/** 解析拼音表 dict.txt，得到「字 → 主读音」 */
function readMainPinyin() {
  const map = new Map();
  const text = fs.readFileSync(path.join(ASSETS, 'pinyin/dict.txt'), 'utf8');
  for (const line of text.split('\n')) {
    const bar = line.indexOf('|');
    if (bar < 1) {
      continue;
    }
    const py = line.slice(0, bar);
    for (const ch of line.slice(bar + 1)) {
      if (!map.has(ch)) {
        map.set(ch, py);
      }
    }
  }
  return map;
}

/** 读字典包已有字（第一列） */
function readChars(file) {
  const set = new Set();
  const text = fs.readFileSync(file, 'utf8');
  for (const line of text.split('\n').slice(1)) {
    if (line) {
      set.add(line.split('|')[0]);
    }
  }
  return set;
}

/** 清洗一条释义文本：去尾引号句号、合并重复句号、替换竖线 */
function cleanContent(raw) {
  let t = raw.trim();
  if (t.endsWith('”。')) {
    t = t.slice(0, -1);
  }
  return t.replace(/。。/g, '。').replace(/\|/g, '｜');
}

/** 取该释义下的例词（最多 3 个） */
function wordsOf(exp) {
  const out = [];
  for (const w of exp.words || []) {
    if (w && w.word) {
      out.push(w.word);
    }
    if (out.length >= 3) {
      break;
    }
  }
  return out;
}

/**
 * 生成一个字的释义文本。
 * 主读音的解释用圈号编号拼接，其余读音写成「另读 xx：…」，只保留带汉字内容的解释。
 */
function buildDef(entry, mainPy) {
  const groups = new Map();
  for (const p of entry.pronunciations || []) {
    const items = [];
    for (const e of p.explanations || []) {
      if (e.unknown) {
        continue;
      }
      const content = (e.content || '').trim();
      if (!content || !HAN_RE.test(content)) {
        continue;
      }
      let item = cleanContent(content);
      const ws = wordsOf(e);
      if (ws.length > 0) {
        item += ' 如：' + ws.join('、');
      }
      items.push(item);
    }
    if (items.length === 0) {
      continue;
    }
    const key = PINYIN_RE.test(p.pinyin) ? p.pinyin : '';
    if (!groups.has(key)) {
      groups.set(key, []);
    }
    for (const item of items) {
      if (!groups.get(key).includes(item)) {
        groups.get(key).push(item);
      }
    }
  }
  if (groups.size === 0) {
    return '';
  }
  // 主读音优先；主读音没有内容时取第一个合法读音，仍没有则取第一个
  let primary = groups.has(mainPy) ? mainPy : '';
  if (!primary) {
    for (const key of groups.keys()) {
      if (key) {
        primary = key;
        break;
      }
    }
  }
  if (!primary) {
    primary = groups.keys().next().value;
  }
  const items = groups.get(primary);
  let text = items.map((item, i) => (items.length > 1 ? CIRCLE[i] + item : item)).join(' ');
  for (const [py, list] of groups) {
    if (py === primary || !py) {
      continue;
    }
    text += ' 另读' + py + '：' + list.join('；');
  }
  return text;
}

function main() {
  const detail = readJsonLines(path.join(SRC, 'char_detail.json'));
  const baseText = fs.readFileSync(path.join(SRC, 'char_base.json'), 'utf8').trim();
  const base = new Map();
  for (const o of JSON.parse('[' + baseText + ']')) {
    base.set(o.char, o);
  }
  const mainPy = readMainPinyin();
  const full = readChars(path.join(OUT, 'xinhua.dat'));
  const builtin = readChars(path.join(OUT, 'char_defs.txt'));

  const detailMap = new Map();
  for (const o of detail) {
    detailMap.set(o.char, o);
  }

  // 第一档：mapull 有带汉字内容的释义
  const direct = [];
  // 第二档：没有直接释义，只有「同/通/异体/今作」回链，写成「同“X”」
  const refs = [];
  const skipped = [];
  for (const [ch, entry] of detailMap) {
    if (!mainPy.has(ch) || full.has(ch) || builtin.has(ch)) {
      continue;
    }
    const def = buildDef(entry, mainPy.get(ch));
    if (def) {
      direct.push([ch, def]);
      continue;
    }
    const links = [];
    for (const p of entry.pronunciations || []) {
      for (const e of p.explanations || []) {
        if (e.unknown) {
          continue;
        }
        for (const key of ['simplified', 'variant', 'same', 'modern', 'refer']) {
          const v = e[key];
          if (!v || v === ch) {
            continue;
          }
          if (key === 'refer' || isHanOne(v)) {
            links.push(key === 'refer' ? '见“' + v + '”' : '同“' + v + '”');
          }
        }
      }
    }
    if (links.length > 0) {
      refs.push([ch, Array.from(new Set(links)).join('；')]);
    } else {
      // 既没释义也没回链时，用该字头下的例词拼一句，好过整条丢掉
      const ws = [];
      for (const p of entry.pronunciations || []) {
        for (const e of p.explanations || []) {
          for (const w of e.words || []) {
            if (w && w.word && w.word.indexOf(ch) >= 0) {
              ws.push(w.word);
            }
          }
        }
      }
      if (ws.length > 0) {
        refs.push([ch, '例词：' + Array.from(new Set(ws)).slice(0, 4).join('、')]);
      } else {
        skipped.push(ch);
      }
    }
  }

  const rows = [];
  for (const [ch, def] of direct.concat(refs)) {
    const b = base.get(ch) || {};
    const radical = b.radicals || '';
    const strokes = b.strokes ? String(b.strokes) : '';
    rows.push([ch, mainPy.get(ch), radical, strokes, def].join('|'));
  }
  rows.sort((a, b) => a.charCodeAt(0) - b.charCodeAt(0));

  fs.mkdirSync(OUT, { recursive: true });
  fs.writeFileSync(path.join(OUT, 'supplement.dat'),
    'DUDU_DICT_V1\n' + rows.join('\n') + '\n', 'utf8');

  // 字形表：mapull 基础表里带部首与笔画的 BMP 字（Java 侧按 char 索引，非 BMP 的放不进 char）
  const glyphRows = [];
  for (const o of base.values()) {
    if (!o.radicals || !o.strokes || o.char.length !== 1) {
      continue;
    }
    glyphRows.push([o.char, o.radicals, String(o.strokes)].join('|'));
  }
  glyphRows.sort((a, b) => a.charCodeAt(0) - b.charCodeAt(0));
  fs.writeFileSync(path.join(OUT, 'glyph.dat'), glyphRows.join('\n') + '\n', 'utf8');

  console.log('supplement: ' + rows.length + ' 字（释义 ' + direct.length + ' / 回链 ' + refs.length
    + '，跳过 ' + skipped.length + '）');
  console.log('glyph: ' + glyphRows.length + ' 字');
  console.log('done -> ' + OUT);
}

main();

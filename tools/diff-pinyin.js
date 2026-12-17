/**
 * 差分测试：小程序 JS 注音引擎 vs Android Java 注音引擎，结果逐字比对。
 * 用法：
 *   node tools/diff-pinyin.js gen   —— 用 JS 生成期望结果到 build/js-expect.json
 *   java -cp build/classes DiffCheck —— Java 读期望文件并比对（见 tools/DiffCheck.java）
 */
const fs = require('fs');
const path = require('path');
const ROOT = path.resolve(__dirname, '..');
const MP = path.join(ROOT, '../小程序/嘟嘟阅读/miniprogram');
const D = require(path.join(MP, 'data/pinyin-data.js'));
const py = require(path.join(MP, 'utils/pinyin-engine.js'));

const cases = [
  '夜色渐浓，城门紧闭。',
  '重逢重庆的重量，重新重复了一遍。',
  '音乐课上，快乐地弹奏乐曲。',
  '银行行业有行家在行走。',
  '长大的长者和长短不一的头发。',
  '睡觉前觉得感觉很好，的确如此。',
  '很久很慢慢地走着，跑得飞快。',
  '只有应该成为更好的自己。',
  '山雾读清的字，龘靐齾爩是生僻字。',
  '差不多参差血淋淋系鞋带。',
  '一行一行地写，曾祖父曾经来过。',
  '暖和的和面，便宜的大夫在会计室。'
];
const levels = [1, 2, 3, 4, 0];
const out = [];
for (const text of cases) {
  for (const level of levels) {
    for (const once of [false, true]) {
      const segs = py.annotate(text, { level, once, offsetBase: 0 });
      out.push({ text, level, once, segs: segs.map(s => [s.t, s.p || '', s.pos, !!s.ruby]) });
    }
  }
}
fs.mkdirSync(path.join(ROOT, 'build'), { recursive: true });
// 输出 TSV：每行一个用例：text \t level \t once \t seg1;seg2;...
// 每段用 文本=拼音=pos=ruby，段间用 | 分隔；用 JSON 转义保证制表符/换行不串列
const esc = s => JSON.stringify(s);
const lines = out.map(c => [
  esc(c.text), c.level, c.once ? 1 : 0,
  c.segs.map(s => esc(s[0]) + '=' + esc(s[1]) + '=' + s[2] + '=' + (s[3] ? 1 : 0)).join('|')
].join('\t'));
fs.writeFileSync(path.join(ROOT, 'build/js-expect.tsv'), lines.join('\n'), 'utf8');
console.log('generated ' + out.length + ' cases -> build/js-expect.tsv');

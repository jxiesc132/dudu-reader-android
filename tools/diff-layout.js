/**
 * 差分测试：小程序排版引擎 vs Android 排版引擎，逐行比对。
 * 用法：node tools/diff-layout.js
 * 输出 build/js-layout.tsv，由 tools/LayoutCheck.java 读取比对。
 *
 * 覆盖：段首缩进归一化（0/1/2/3/6 全角、4 半角、Tab）、标点禁则（行首/行尾/悬挂）、
 * 标题行容量、四档注音下的单元格宽度、21 档字号、分页边界。
 */
const fs = require('fs');
const path = require('path');
const ROOT = path.resolve(__dirname, '..');
const MP = path.join(ROOT, '../小程序/嘟嘟阅读/miniprogram');
const pag = require(path.join(MP, 'utils/text-paginator.js'));

const SYS = { windowWidth: 375, windowHeight: 667 };

const texts = [
  '夜色渐浓，城门紧闭。他说：「走吧。」然后转身。',
  '　　原文空两格全角。',
  '    原文空四格半角。',
  '　　　原文空三格全角。',
  '　　　　　　原文空六格全角。',
  '	原文用 Tab 起段。',
  '这一行很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长，要在很多位置断行。',
  '标点测试：开头是（括号），中间有《书名》、『引号』，结尾是句号。',
  '　　　　（原文四格加开括号）后面跟着正文，测试行首禁则与悬挂。',
  '第一章 雾起\n清晨的雾从溪谷里漫上来，像一匹被水浸过的薄纱。彧推开木门。',
  '01 竹梢听雨\n翀背着书笈，衣袂上沾了露水，笑说从重庆一路走来。',
  '短。',
  '半角abc混排ABC123与中文混排，测试 0.6 权重换算是否一致。',
  '连续空行\n\n\n段落之间有空行。\n\n结尾。'
];

const cases = [];
// 字号 × 注音档 × 缩进开关 × 行距
const fontSizes = [32, 40, 60, 120, 240];
const levels = [0, 1, 2, 3, 4];
const indents = [true, false];
for (const fontSize of fontSizes) {
  for (const pyLevel of levels) {
    for (const paragraphIndent of indents) {
      for (const text of texts) {
        const settings = {
          fontSize, pyLevel, paragraphIndent,
          lineHeight: 2.0,
          titleFontSize: require(path.join(MP, 'utils/theme.js')).titleFontSizeOf(fontSize)
        };
        const cap = pag.calcCapacity(SYS, settings, { paddingPx: 20, contentHeightPx: 520 });
        const lines = pag.wrapLines(text, cap, { titleFirst: true });
        const pages = pag.splitPages(text, cap, lines);
        cases.push({ text, settings, cap, lines, pages });
      }
    }
  }
}

const esc = s => JSON.stringify(s);
const rows = cases.map(c => {
  const capCols = [
    c.cap.charsPerLine, c.cap.linesPerPage, c.cap.lineHeightPx, c.cap.cellEm,
    c.cap.indentChars, c.cap.titleCharsPerLine, c.cap.titleLineHeightPx,
    c.cap.titleScale, c.cap.pyFontSizeRpx, c.cap.contentWidthPx
  ].join(',');
  const lineCols = c.lines.map(l => [l.start, l.end, l.indent, l.paraEnd ? 1 : 0, l.hang, l.title ? 1 : 0].join(':')).join('|');
  const pageCols = c.pages.map(p => [p.start, p.end, p.lineFrom, p.lineTo].join(':')).join('|');
  return [
    esc(c.text), c.settings.fontSize, c.settings.pyLevel, c.settings.paragraphIndent ? 1 : 0,
    c.settings.titleFontSize, capCols, lineCols, pageCols
  ].join('\t');
});

fs.mkdirSync(path.join(ROOT, 'build'), { recursive: true });
fs.writeFileSync(path.join(ROOT, 'build/js-layout.tsv'), rows.join('\n'), 'utf8');
console.log('generated ' + cases.length + ' layout cases -> build/js-layout.tsv');

// 标题块段落数：两行式标题（编号行 + 副标题）与普通单行标题的判定
const titleCases = [
  ['第1章 雾起\n清晨的雾从溪谷里漫上来。', '第1章 雾起'],
  ['第1章\n我们凭什么说自己是人\n正文从这里开始。', '第1章 我们凭什么说自己是人'],
  ['第一章\n风起云涌的时候\n正文。', '第一章 风起云涌的时候'],
  ['第一章\n短\n正文。', '第一章 短'],
  ['第一章\n这不是副标题\n正文。', '第一章 完全不同的标题'],
  ['　　第1章 雾起\n正文。', '第1章 雾起'],
  ['第1章 雾起\n\n\n正文。', '第1章 雾起'],
  ['序言\n正文。', '序言'],
  ['第1章\n副标题在这里\n正文。', '第1章'],
  ['01 竹梢听雨\n翀背着书笈。', '01 竹梢听雨'],
  ['第1章\n这一行副标题特别特别长超过了十二个字\n正文。', '第1章 这一行副标题特别特别长超过了十二个字']
];
const titleRows = titleCases.map(([text, title]) => [
  JSON.stringify(text), JSON.stringify(title), pag.titleBlockParagraphs(text, title)
].join('\t'));
fs.writeFileSync(path.join(ROOT, 'build/js-title.tsv'), titleRows.join('\n'), 'utf8');
console.log('generated ' + titleCases.length + ' title cases -> build/js-title.tsv');

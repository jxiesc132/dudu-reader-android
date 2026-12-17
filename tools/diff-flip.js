/**
 * 差分测试：小程序 utils/theme.js 的翻页几何 vs 安卓 PageFlip，逐点比对。
 * 用法：node tools/diff-flip.js
 * 输出 build/js-flip.tsv，由 tools/FlipCheck.java 读取比对。
 *
 * 覆盖：slide 两层位移、curl 折线位置 / 翻背带宽 / 镜像位移 / 边缘淡入、
 * 跟手进度换算与松手判定、超大字号自动降级。
 * 小程序多出的 fade 档安卓不支持（只保留平推、翻卷、无动画三档），不参与差分。
 */
const fs = require('fs');
const path = require('path');
const ROOT = path.resolve(__dirname, '..');
const MP = path.join(ROOT, '../小程序/嘟嘟阅读/miniprogram');
const theme = require(path.join(MP, 'utils/theme.js'));

const rows = [];
const push = cols => rows.push(cols.join('\t'));
const n4 = v => String(Math.round(v * 10000) / 10000);

const progressList = [0, 0.1, 0.25, 0.5, 0.75, 0.9, 1];
const fingerList = [0, 0.25, 0.5, 0.75, 1];
const tList = [0, 0.2, 0.5, 0.8, 1];

for (const dir of ['next', 'prev']) {
  for (const p of progressList) {
    push(['slideSheetX', dir, n4(p), '', '', n4(theme.slideSheetX(dir, p))]);
    push(['slideUnderX', dir, n4(p), '', '', n4(theme.slideUnderX(dir, p))]);
    push(['curlFoldBase', dir, n4(p), '', '', n4(theme.curlFoldBase(dir, p))]);
    push(['curlEdgeFade', dir, n4(p), '', '', n4(theme.curlEdgeFade(p))]);
    push(['curlFlapBase', dir, n4(p), '', '', n4(theme.curlFlapBase(dir, p))]);
    for (const finger of fingerList) {
      const shape = theme.curlFoldShape(p, finger);
      push(['shapeTilt', dir, n4(p), n4(finger), '', n4(shape.tilt)]);
      push(['shapeBend', dir, n4(p), n4(finger), '', n4(shape.bend)]);
      push(['shapeCenter', dir, n4(p), n4(finger), '', n4(shape.center)]);
      push(['curlFlapShift', dir, n4(p), n4(finger), '', n4(theme.curlFlapShift(dir, p, shape))]);
      // flapLocalX 没从 theme.js 导出，按同一条公式 (shift - screenX) / s 复算
      const shift = theme.curlFlapShift(dir, p, shape);
      push(['flapLocalX', dir, n4(p), n4(finger), '0.5',
        n4((shift - 0.5) / theme.CURL_FLAP_SCALE)]);
      const fold = theme.curlFoldBase(dir, p);
      const base = theme.curlFlapBase(dir, p);
      for (const t of tList) {
        push(['curlFoldAt', dir, n4(p), n4(finger), n4(t), n4(theme.curlFoldAt(fold, t, shape))]);
        push(['curlFlapWidthAt', dir, n4(p), n4(finger), n4(t),
          n4(theme.curlFlapWidthAt(base, t, shape))]);
      }
    }
  }
}

for (const width of [375, 1080, 0]) {
  for (const dx of [0, 10, 50, 120, 300]) {
    push(['dragProgress', n4(width), n4(dx), '', '', n4(theme.dragProgress(dx, width))]);
  }
}

for (const [p, absDx, ms] of [
  [0, 0, 0], [0.1, 10, 200], [0.22, 20, 500], [0.3, 5, 10], [0.05, 40, 100], [0.05, 10, 100]
]) {
  push(['shouldCommitTurn', n4(p), n4(absDx), n4(ms), '',
    theme.shouldCommitTurn(p, absDx, ms) ? '1' : '0']);
}

for (const key of ['slide', 'curl', 'none', 'flip', 'unknown']) {
  for (const fontSize of [32, 40, 120, 180, 240]) {
    push(['effectivePageAnim', key, String(fontSize), '', '', theme.effectivePageAnim(key, fontSize).key]);
  }
}

fs.mkdirSync(path.join(ROOT, 'build'), { recursive: true });
fs.writeFileSync(path.join(ROOT, 'build/js-flip.tsv'), rows.join('\n'), 'utf8');
console.log('generated ' + rows.length + ' flip cases -> build/js-flip.tsv');

import com.dudu.reader.ui.PageFlip;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/**
 * 差分测试：小程序 utils/theme.js 的翻页几何 vs 安卓 PageFlip。
 * 读 build/js-flip.tsv（由 tools/diff-flip.js 生成），逐点比对。
 *
 * @author AI-Generated
 */
public class FlipCheck {

    private static final float EPS = 0.0002f;
    private static int sPass;
    private static int sFail;
    private static String sFirstError = "";

    public static void main(String[] args) throws Exception {
        String tsv = args.length > 0 ? args[0] : "build/js-flip.tsv";
        List<String> rows = Files.readAllLines(Paths.get(tsv), StandardCharsets.UTF_8);
        for (String row : rows) {
            if (row.isEmpty()) {
                continue;
            }
            String[] cols = row.split("\t", -1);
            String fn = cols[0];
            String dir = cols[1];
            String a = cols[2];
            String b = cols[3];
            String c = cols[4];
            float want;
            float actual;
            // 列序：dir=动画 key，a=字号
            if ("effectivePageAnim".equals(fn)) {
                actual = animCode(PageFlip.effectiveAnim(dir, (int) num(a)));
                want = animCode(cols[5].trim());
                check(fn + " " + dir + " " + a, actual, want);
                continue;
            }
            want = Float.parseFloat(cols[5].trim());
            switch (fn) {
                case "slideSheetX":
                    actual = PageFlip.slideSheetX(dir, num(a));
                    break;
                case "slideUnderX":
                    actual = PageFlip.slideUnderX(dir, num(a));
                    break;
                case "curlFoldBase":
                    actual = PageFlip.curlFoldBase(dir, num(a));
                    break;
                case "curlEdgeFade":
                    actual = PageFlip.curlEdgeFade(num(a));
                    break;
                case "curlFlapBase":
                    actual = PageFlip.curlFlapBase(dir, num(a));
                    break;
                case "shapeTilt":
                    actual = PageFlip.curlFoldShape(num(a), num(b)).mTilt;
                    break;
                case "shapeBend":
                    actual = PageFlip.curlFoldShape(num(a), num(b)).mBend;
                    break;
                case "shapeCenter":
                    actual = PageFlip.curlFoldShape(num(a), num(b)).mCenter;
                    break;
                case "curlFoldAt":
                    actual = PageFlip.curlFoldAt(PageFlip.curlFoldBase(dir, num(a)), num(c),
                            PageFlip.curlFoldShape(num(a), num(b)));
                    break;
                case "curlFlapWidthAt":
                    actual = PageFlip.curlFlapWidthAt(PageFlip.curlFlapBase(dir, num(a)), num(c),
                            PageFlip.curlFoldShape(num(a), num(b)));
                    break;
                case "curlFlapShift":
                    actual = PageFlip.curlFlapShift(dir, num(a),
                            PageFlip.curlFoldShape(num(a), num(b)));
                    break;
                case "flapLocalX":
                    actual = PageFlip.flapLocalX(
                            PageFlip.curlFlapShift(dir, num(a),
                                    PageFlip.curlFoldShape(num(a), num(b))), num(c));
                    break;
                case "dragProgress":
                    // 列序：dir=页宽，a=有效位移
                    actual = PageFlip.dragProgress(num(a), num(dir));
                    break;
                case "shouldCommitTurn":
                    // 列序：dir=进度，a=位移，b=耗时
                    actual = PageFlip.shouldCommitTurn(num(dir), num(a), num(b)) ? 1f : 0f;
                    break;
                default:
                    throw new IllegalArgumentException("未知用例：" + fn);
            }
            check(fn + " " + dir + " " + a + "|" + b + "|" + c, actual, want);
        }
        checkTurnMode();
        System.out.println("===== 翻页几何 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.out.println("首个差异：" + sFirstError);
            System.exit(1);
        }
    }

    /** 翻页方式与滑动方向：tap / swipe / taponly 归一化、点滑开关、三区判定、滑动方向反转 */
    private static void checkTurnMode() {
        check("normalizeTurnMode tap", PageFlip.normalizeTurnMode("tap").equals("tap") ? 1f : 0f, 1f);
        check("normalizeTurnMode swipe", PageFlip.normalizeTurnMode("swipe").equals("swipe") ? 1f : 0f, 1f);
        check("normalizeTurnMode taponly",
                PageFlip.normalizeTurnMode("taponly").equals("taponly") ? 1f : 0f, 1f);
        check("normalizeTurnMode 未知值回落 tap",
                PageFlip.normalizeTurnMode("scroll").equals("tap") ? 1f : 0f, 1f);
        check("normalizeTurnMode null 回落 tap",
                PageFlip.normalizeTurnMode(null).equals("tap") ? 1f : 0f, 1f);
        check("isTapTurn tap", PageFlip.isTapTurn("tap") ? 1f : 0f, 1f);
        check("isTapTurn swipe 不翻", PageFlip.isTapTurn("swipe") ? 1f : 0f, 0f);
        check("isTapTurn taponly 翻", PageFlip.isTapTurn("taponly") ? 1f : 0f, 1f);
        check("isSwipeTurn tap", PageFlip.isSwipeTurn("tap") ? 1f : 0f, 1f);
        check("isSwipeTurn swipe", PageFlip.isSwipeTurn("swipe") ? 1f : 0f, 1f);
        check("isSwipeTurn taponly 不翻", PageFlip.isSwipeTurn("taponly") ? 1f : 0f, 0f);
        check("isCenterZone 左", PageFlip.isCenterZone(50f, 300f) ? 1f : 0f, 0f);
        check("isCenterZone 左边界算中部", PageFlip.isCenterZone(100f, 300f) ? 1f : 0f, 1f);
        check("isCenterZone 中", PageFlip.isCenterZone(150f, 300f) ? 1f : 0f, 1f);
        check("isCenterZone 右", PageFlip.isCenterZone(250f, 300f) ? 1f : 0f, 0f);
        check("isCenterZone 宽为 0", PageFlip.isCenterZone(10f, 0f) ? 1f : 0f, 1f);
        check("tapDir 左", PageFlip.tapDir(50f, 300f).equals(PageFlip.DIR_PREV) ? 1f : 0f, 1f);
        check("tapDir 右", PageFlip.tapDir(260f, 300f).equals(PageFlip.DIR_NEXT) ? 1f : 0f, 1f);
        check("swipeDir 左滑下一页",
                PageFlip.swipeDir(-80f, false).equals(PageFlip.DIR_NEXT) ? 1f : 0f, 1f);
        check("swipeDir 右滑上一页",
                PageFlip.swipeDir(80f, false).equals(PageFlip.DIR_PREV) ? 1f : 0f, 1f);
        check("swipeDir 反向左滑上一页",
                PageFlip.swipeDir(-80f, true).equals(PageFlip.DIR_PREV) ? 1f : 0f, 1f);
        check("swipeDir 反向右滑下一页",
                PageFlip.swipeDir(80f, true).equals(PageFlip.DIR_NEXT) ? 1f : 0f, 1f);
        check("visualDir 正向不变",
                PageFlip.visualDir(PageFlip.DIR_NEXT, false).equals(PageFlip.DIR_NEXT) ? 1f : 0f, 1f);
        check("visualDir 反向翻转",
                PageFlip.visualDir(PageFlip.DIR_NEXT, true).equals(PageFlip.DIR_PREV) ? 1f : 0f, 1f);
    }

    /** 小程序没有 fade 档以外的差异；安卓只有 slide / curl / none 三档，fade 归一到 slide */
    private static float animCode(String key) {
        if (PageFlip.ANIM_CURL.equals(key)) {
            return 2f;
        }
        if (PageFlip.ANIM_NONE.equals(key)) {
            return 0f;
        }
        return 1f;
    }

    private static float num(String s) {
        return Float.parseFloat(s.trim());
    }

    private static void check(String label, float actual, float want) {
        if (Math.abs(actual - want) <= EPS) {
            sPass++;
            return;
        }
        sFail++;
        if (sFirstError.isEmpty()) {
            sFirstError = label + " 实际=" + actual + " 期望=" + want;
        }
    }
}

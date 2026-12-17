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
        System.out.println("===== 翻页几何 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.out.println("首个差异：" + sFirstError);
            System.exit(1);
        }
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

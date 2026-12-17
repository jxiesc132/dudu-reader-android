import com.dudu.reader.service.LayoutEngine;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** 纯 JDK 差分校验：Java 排版结果 vs 小程序 JS 导出的 TSV 期望 */
public class LayoutCheck {
    private static int sPass;
    private static int sFail;
    private static String sFirstError = "";

    public static void main(String[] args) throws Exception {
        String tsv = args.length > 0 ? args[0] : "build/js-layout.tsv";
        String titleTsv = args.length > 1 ? args[1] : "build/js-title.tsv";
        checkLayout(tsv);
        checkTitleBlock(titleTsv);
        System.out.println("===== 排版差分 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.out.println("首个差异：" + sFirstError);
            System.exit(1);
        }
    }

    private static void checkTitleBlock(String tsv) throws Exception {
        List<String> rows = Files.readAllLines(Paths.get(tsv), StandardCharsets.UTF_8);
        for (String row : rows) {
            if (row.isEmpty()) {
                continue;
            }
            String[] cols = row.split("\t", 3);
            String text = unquote(cols[0]);
            String title = unquote(cols[1]);
            int want = Integer.parseInt(cols[2].trim());
            int actual = LayoutEngine.titleBlockParagraphs(text, title);
            String label = "titleBlock title=" + abbrev(title) + " text=" + abbrev(text);
            if (actual == want) {
                sPass++;
            } else {
                sFail++;
                record(label, String.valueOf(actual), String.valueOf(want));
            }
        }
    }

    private static void checkLayout(String tsv) throws Exception {
        int windowWidth = 375;
        List<String> rows = Files.readAllLines(Paths.get(tsv), StandardCharsets.UTF_8);
        for (String row : rows) {
            if (row.isEmpty()) {
                continue;
            }
            String[] cols = row.split("\t", 8);
            String text = unquote(cols[0]);
            float fontSize = Float.parseFloat(cols[1]);
            int pyLevel = Integer.parseInt(cols[2]);
            boolean isIndentOn = "1".equals(cols[3]);
            float titleFontSize = Float.parseFloat(cols[4]);
            String[] capCols = cols[5].split(",");
            String[] lineCols = cols[6].isEmpty() ? new String[0] : cols[6].split("\\|");
            String[] pageCols = cols[7].isEmpty() ? new String[0] : cols[7].split("\\|");

            LayoutEngine.Capacity cap = LayoutEngine.calcCapacity(windowWidth, fontSize, titleFontSize,
                    520f, pyLevel, 2.0f, isIndentOn, 20f);
            List<LayoutEngine.Line> lines = LayoutEngine.wrapLines(text, cap, -1, false, true, 1);
            List<LayoutEngine.Page> pages = LayoutEngine.splitPages(text, cap, lines);

            String label = "font=" + fontSize + " level=" + pyLevel + " indent=" + isIndentOn
                    + " text=" + abbrev(text);
            boolean ok = true;
            ok &= eq(label + " charsPerLine", cap.mCharsPerLine, capCols[0]);
            ok &= near(label + " linesPerPage", cap.mLinesPerPage, capCols[1]);
            ok &= near(label + " lineHeightPx", cap.mLineHeightPx, capCols[2]);
            ok &= near(label + " cellEm", cap.mCellEm, capCols[3]);
            ok &= eq(label + " indentChars", cap.mIndentChars, capCols[4]);
            ok &= eq(label + " titleCharsPerLine", cap.mTitleCharsPerLine, capCols[5]);
            ok &= near(label + " titleLineHeightPx", cap.mTitleLineHeightPx, capCols[6]);
            ok &= near(label + " titleScale", cap.mTitleScale, capCols[7]);
            ok &= near(label + " pyFontSizeRpx", cap.mPyFontSizePx * 750f / windowWidth, capCols[8]);
            ok &= near(label + " contentWidthPx", cap.mContentWidthPx, capCols[9]);

            ok &= eq(label + " lineCount", lines.size(), String.valueOf(lineCols.length));
            int lineLimit = Math.min(lines.size(), lineCols.length);
            for (int i = 0; i < lineLimit; i++) {
                LayoutEngine.Line line = lines.get(i);
                String[] f = lineCols[i].split(":");
                String tag = label + " line#" + i;
                ok &= eq(tag + " start", line.mStart, f[0]);
                ok &= eq(tag + " end", line.mEnd, f[1]);
                ok &= eq(tag + " indent", line.mIndent, f[2]);
                ok &= eq(tag + " paraEnd", line.mIsParaEnd ? 1 : 0, f[3]);
                ok &= eq(tag + " hang", line.mHang, f[4]);
                ok &= eq(tag + " title", line.mIsTitle ? 1 : 0, f[5]);
                if (!ok) {
                    break;
                }
            }

            ok &= eq(label + " pageCount", pages.size(), String.valueOf(pageCols.length));
            int pageLimit = Math.min(pages.size(), pageCols.length);
            for (int i = 0; i < pageLimit; i++) {
                LayoutEngine.Page page = pages.get(i);
                String[] f = pageCols[i].split(":");
                String tag = label + " page#" + i;
                ok &= eq(tag + " start", page.mStart, f[0]);
                ok &= eq(tag + " end", page.mEnd, f[1]);
                ok &= eq(tag + " lineFrom", page.mLineFrom, f[2]);
                ok &= eq(tag + " lineTo", page.mLineTo, f[3]);
                if (!ok) {
                    break;
                }
            }

            if (ok) {
                sPass++;
            } else {
                sFail++;
            }
        }
    }

    private static boolean eq(String label, long actual, String expect) {
        long want = Long.parseLong(expect.trim());
        if (actual == want) {
            return true;
        }
        record(label, String.valueOf(actual), expect);
        return false;
    }

    private static boolean near(String label, double actual, String expect) {
        double want = Double.parseDouble(expect.trim());
        if (Math.abs(actual - want) <= 1e-3) {
            return true;
        }
        record(label, String.format("%.4f", actual), expect);
        return false;
    }

    private static void record(String label, String actual, String expect) {
        if (sFirstError.isEmpty()) {
            sFirstError = label + " 期望=" + expect.trim() + " 实际=" + actual;
        }
    }

    private static String abbrev(String s) {
        String one = s.replace("\n", "\\n").replace("\t", "\\t");
        return one.length() > 16 ? one.substring(0, 16) + "…" : one;
    }

    private static String unquote(String s) {
        if (s.length() < 2 || s.charAt(0) != '"') {
            return s;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 1; i < s.length() - 1; i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case '"': b.append('"'); break;
                    case '\\': b.append('\\'); break;
                    default: b.append(n);
                }
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }
}

import com.dudu.reader.data.DataLoader;
import com.dudu.reader.data.PinyinData;
import com.dudu.reader.data.PinyinEngine;
import com.dudu.reader.service.LayoutEngine;
import com.dudu.reader.service.RubyLine;

import java.util.List;

/** 纯 JDK 校验：注音片段 + 行定义合成单元格后，字符不丢不重、偏移连续、宽度为正 */
public class RenderCheck {
    private static int sPass;
    private static int sFail;
    private static String sFirstError = "";
    /** 当前校验用例的行容量，checkFill 用它算渲染高度 */
    private static LayoutEngine.Capacity mLastCap;

    private static final int WINDOW_WIDTH = 375;
    private static final float CONTENT_HEIGHT = 520f;
    private static final float PADDING = 20f;

    private static final String[] TEXTS = {
            "夜色渐浓，城门紧闭。他说：「走吧。」然后转身。",
            "第一章 雾起\n清晨的雾从溪谷里漫上来，像一匹被水浸过的薄纱。彧推开木门。",
            "　　原文空两格全角。\n    原文空四格半角。\n\t原文用 Tab 起段。",
            "标点测试：开头是（括号），中间有《书名》、『引号』，结尾是句号。",
            "半角abc混排ABC123与中文混排，测试 0.6 权重换算是否一致。",
            "连续空行\n\n\n段落之间有空行。\n\n结尾。",
            "这一行很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长很长，要在很多位置断行。",
            "翀背着书笈，衣袂上沾了露水，笑说从重庆一路走来。",
            "他说：“我……不知道。”然后……走了——再也没回来。",
            "标点连排：……——……——……，句号。"
    };

    private static final int[] FONT_SIZES = {32, 40, 60, 120, 240};
    private static final int[] PY_LEVELS = {0, 1, 2, 3, 4};

    public static void main(String[] args) throws Exception {
        String assets = args.length > 0 ? args[0] : "app/src/main/assets";
        PinyinEngine engine = new PinyinEngine(new PinyinData(new DataLoader.Local(assets)));

        for (int fontSize : FONT_SIZES) {
            for (int pyLevel : PY_LEVELS) {
                for (String text : TEXTS) {
                    checkCase(engine, text, fontSize, pyLevel);
                }
            }
        }
        System.out.println("===== 渲染合成 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.out.println("首个差异：" + sFirstError);
            System.exit(1);
        }
    }

    private static void checkCase(PinyinEngine engine, String text, int fontSize, int pyLevel) {
        float titleSize = titleFontSizeOf(fontSize);
        LayoutEngine.Capacity cap = LayoutEngine.calcCapacity(WINDOW_WIDTH, fontSize, titleSize,
                CONTENT_HEIGHT, pyLevel, 2.0f, true, PADDING);
        mLastCap = cap;
        List<LayoutEngine.Line> lines = LayoutEngine.wrapLines(text, cap, -1, false, true, 1);
        List<LayoutEngine.Page> pages = LayoutEngine.splitPages(text, cap, lines);

        PinyinEngine.Options options = new PinyinEngine.Options();
        options.mLevel = pyLevel;
        List<PinyinEngine.Segment> segments = engine.annotate(text, options);

        String label = "font=" + fontSize + " level=" + pyLevel + " text=" + abbrev(text);
        boolean isOk = true;
        for (int i = 0; i < pages.size(); i++) {
            LayoutEngine.Page page = pages.get(i);
            List<RubyLine> rubyLines = RubyLine.build(segments, lines, page.mLineFrom, page.mLineTo, cap);
            isOk &= checkPage(label + " page#" + i, text, lines, page, rubyLines);
            if (!isOk) {
                break;
            }
        }
        if (isOk) {
            sPass++;
        } else {
            sFail++;
        }
    }

    private static boolean checkPage(String label, String text, List<LayoutEngine.Line> lines,
                                     LayoutEngine.Page page, List<RubyLine> rubyLines) {
        int expectLineCount = page.mLineTo - page.mLineFrom;
        if (rubyLines.size() > expectLineCount) {
            return fail(label, "行数超界 " + rubyLines.size() + " > " + expectLineCount);
        }
        boolean isOk = true;
        for (int i = 0; i < rubyLines.size(); i++) {
            LayoutEngine.Line def = lines.get(page.mLineFrom + i);
            RubyLine rubyLine = rubyLines.get(i);
            isOk &= checkLine(label + " line#" + i, text, def, rubyLine);
            if (!isOk) {
                return false;
            }
        }
        return checkFill(label, page, rubyLines, lines);
    }

    /**
     * 分页预算与渲染口径必须一致：
     * 1) 页内渲染高度（行高 + 同页段末行后的段间距）不超过可用高度；
     * 2) 按分页预算（行高权重 + 同页段末行后的 0.32 行）再放下一行会超出，页面是填满的。
     */
    private static boolean checkFill(String label, LayoutEngine.Page page, List<RubyLine> rubyLines,
                                     List<LayoutEngine.Line> lines) {
        float rendered = 0f;
        for (int i = 0; i < rubyLines.size(); i++) {
            RubyLine line = rubyLines.get(i);
            rendered += line.mIsTitle ? mLastCap.mTitleLineHeightPx : mLastCap.mLineHeightPx;
            if (line.mIsParaEnd && i < rubyLines.size() - 1) {
                rendered += mLastCap.mParaGapPx;
            }
        }
        float limit = mLastCap.mContentHeightPx;
        if (rendered > limit + 1e-2f) {
            return fail(label, "页高溢出 渲染=" + rendered + " > 可用=" + limit);
        }
        float budget = 0f;
        for (int i = page.mLineFrom; i < page.mLineTo; i++) {
            budget += budgetCost(lines.get(i), i > page.mLineFrom && lines.get(i - 1).mIsParaEnd);
        }
        if (budget > mLastCap.mLinesPerPage + 1e-3f) {
            return fail(label, "页预算溢出 " + budget + " > " + mLastCap.mLinesPerPage);
        }
        if (page.mLineTo < lines.size()) {
            float nextCost = budgetCost(lines.get(page.mLineTo),
                    page.mLineTo > page.mLineFrom && lines.get(page.mLineTo - 1).mIsParaEnd);
            if (budget + nextCost <= mLastCap.mLinesPerPage + 1e-3f) {
                return fail(label, "页未填满 预算=" + budget + " 下一行=" + nextCost);
            }
        }
        return true;
    }

    /** 与 LayoutEngine.splitPages 相同的行预算口径：段间距只算同页两行之间 */
    private static float budgetCost(LayoutEngine.Line line, boolean isGapBefore) {
        float cost = line.mIsTitle ? Math.max(1f, mLastCap.mTitleScale) : 1f;
        if (isGapBefore) {
            cost += 0.32f;
        }
        return cost;
    }

    /** 行的单元格必须正好覆盖行区间：偏移连续、字符一致、宽度为正 */
    private static boolean checkLine(String label, String text, LayoutEngine.Line def, RubyLine rubyLine) {
        if (rubyLine.mStart != def.mStart || rubyLine.mEnd != def.mEnd) {
            return fail(label, "行区间不符 期望[" + def.mStart + "," + def.mEnd
                    + ") 实际[" + rubyLine.mStart + "," + rubyLine.mEnd + ")");
        }
        int expectPos = def.mStart;
        for (RubyLine.Unit unit : rubyLine.mUnits) {
            if (unit.mPos != expectPos) {
                return fail(label, "偏移断裂 期望=" + expectPos + " 实际=" + unit.mPos);
            }
            String want = text.substring(expectPos, Math.min(text.length(), expectPos + unit.mText.length()));
            if (!want.equals(unit.mText)) {
                return fail(label, "字符不符 偏移=" + expectPos + " 期望=" + want + " 实际=" + unit.mText);
            }
            if (unit.mWidthEm <= 0f) {
                return fail(label, "宽度非正 偏移=" + expectPos + " 宽度=" + unit.mWidthEm);
            }
            if (unit.mIsRuby && unit.mPinyin.isEmpty()) {
                return fail(label, "注音标记为空 偏移=" + expectPos);
            }
            expectPos += unit.mText.length();
        }
        if (expectPos != def.mEnd) {
            return fail(label, "字符丢失 期望到=" + def.mEnd + " 实际到=" + expectPos);
        }
        return checkSqueeze(label, text, def, rubyLine);
    }

    /**
     * 标点挤压口径：渲染行的单元格宽度之和必须等于 LayoutEngine.lineWidth 的预算宽度，
     * 每个标点的贴边锚点必须与 LayoutEngine.unitAnchor 一致 —— 否则排版算的行宽和画出来的对不上。
     * 连续相同的实心符号（…… / ——）并成一个多字单元，宽度按字数计、锚点居中。
     */
    private static boolean checkSqueeze(String label, String text, LayoutEngine.Line def,
                                        RubyLine rubyLine) {
        String lineText = text.substring(def.mStart, def.mEnd);
        int len = lineText.length();
        double sum = 0;
        int idx = 0;
        for (RubyLine.Unit unit : rubyLine.mUnits) {
            sum += unit.mWidthEm;
            if (unit.mText.length() == 1) {
                int expectAnchor = LayoutEngine.unitAnchor(lineText, idx, 0, len);
                if (unit.mAnchor != expectAnchor) {
                    return fail(label, "锚点不符 偏移=" + (def.mStart + idx) + " 期望=" + expectAnchor
                            + " 实际=" + unit.mAnchor);
                }
            } else {
                char c = unit.mText.charAt(0);
                boolean isSame = LayoutEngine.isSolidPairChar(c);
                for (int k = 1; k < unit.mText.length() && isSame; k++) {
                    isSame = unit.mText.charAt(k) == c;
                }
                if (!isSame) {
                    return fail(label, "多字单元不是同符号连排 偏移=" + (def.mStart + idx)
                            + " 文本=" + unit.mText);
                }
                if (unit.mAnchor != 0) {
                    return fail(label, "连排单元锚点应为居中 偏移=" + (def.mStart + idx)
                            + " 实际=" + unit.mAnchor);
                }
                if (Math.abs(unit.mWidthEm - mLastCap.mCellEm * unit.mText.length()) > 1e-2) {
                    return fail(label, "连排单元宽度应为字数×单元格宽 偏移=" + (def.mStart + idx)
                            + " 实际=" + unit.mWidthEm);
                }
            }
            idx += unit.mText.length();
        }
        double expect = LayoutEngine.lineWidth(lineText, 0, len) * mLastCap.mCellEm;
        if (Math.abs(sum - expect) > 1e-2) {
            return fail(label, "行宽不符 渲染=" + sum + " 预算=" + expect);
        }
        return true;
    }

    private static int titleFontSizeOf(int fontSize) {
        int[] sizes = {32, 36, 40, 44, 48, 52, 56, 60, 68, 76, 84, 92, 100, 110, 120, 140, 160,
                180, 200, 220, 240};
        for (int i = 0; i < sizes.length; i++) {
            if (sizes[i] == fontSize) {
                return i + 1 < sizes.length ? sizes[i + 1] : Math.round(fontSize * 1.15f);
            }
        }
        return Math.round(fontSize * 1.1f);
    }

    private static boolean fail(String label, String detail) {
        if (sFirstError.isEmpty()) {
            sFirstError = label + " " + detail;
        }
        return false;
    }

    private static String abbrev(String s) {
        String one = s.replace("\n", "\\n").replace("\t", "\\t");
        return one.length() > 16 ? one.substring(0, 16) + "…" : one;
    }
}

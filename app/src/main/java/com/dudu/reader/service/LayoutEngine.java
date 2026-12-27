package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 排版引擎：把整章文本切成视觉行，再按行预算分页。
 * 规则与小程序 utils/text-paginator.js 一致：段首缩进归一化、中文标点禁则、
 * 标点挤压（相邻标点 / 行末标点只占半格）、标题行按放大字号单独算行容量、
 * 页预算按标题行高加权。
 */
public class LayoutEngine {

    public static final double HALF_WEIGHT = 0.6;
    /** 标点挤压后的占位：闭标点右侧空白 / 开标点左侧空白压掉后只占半格 */
    public static final double SQUEEZE_WEIGHT = 0.5;
    public static final int INDENT_CHARS = 2;
    private static final double PARA_GAP_LINES = 0.32;
    private static final int MAX_PAGES = 500000;
    private static final int TITLE_TAIL_MAX = 12;
    private static final int TITLE_MIN_LEN = 4;
    private static final String TITLE_STRIP_CHARS = "，,。.、；;：:！!？?（）()[]【】「」『』“”\"'…—-_·";
    /** 行首禁则：这些标点不允许出现在一行开头 */
    private static final String NO_START_CHARS = "，。、；：？！）〕］｝〉》」』】”’…·‰％,.;:?!)]}>～~";
    /** 行尾禁则：开引号与开括号不能留在行末 */
    private static final String NO_END_CHARS = "（《〔［｛〈「『【“‘([{<";
    /** 闭标点：墨迹偏左、右侧留白，可与下一个标点对压 */
    private static final String CLOSE_PUNCT = "，。、；：？！）〕］｝〉》」』】”’";
    /** 开标点：墨迹偏右、左侧留白 */
    private static final String OPEN_PUNCT = "（〔［｛〈《「『【“‘";
    /** 码位在 0x2E80 以下、但字体里是 1em 字面的全角符号（按汉字占位，不能当半角） */
    private static final String FULL_WIDTH_PUNCT = "…—―‘’“”‥‰※";
    /** 实心全角符号：成对相邻时按 1em 字面连排（省略号六点等距、破折号连成一条） */
    private static final String SOLID_PAIR_CHARS = "…—―";
    /** 书内目录链接行尾「 ›」箭头占的宽度（汉字格）：半角空格 0.5 + 箭头 1.0 */
    private static final double LINK_ARROW_EM = 1.5;
    private static final Set<Character> SET_NO_START = new HashSet<>();
    private static final Set<Character> SET_NO_END = new HashSet<>();

    static {
        for (int i = 0; i < NO_START_CHARS.length(); i++) {
            SET_NO_START.add(NO_START_CHARS.charAt(i));
        }
        for (int i = 0; i < NO_END_CHARS.length(); i++) {
            SET_NO_END.add(NO_END_CHARS.charAt(i));
        }
    }

    private LayoutEngine() {
    }

    /** 行容量与行高预算 */
    public static class Capacity {
        public int mCharsPerLine;
        /** 每行可用宽度（汉字格，含小数）：标点挤压后按实际像素放得下就算 */
        public float mLineCapacityEm;
        /** 标题行每行可用宽度（汉字格，含小数） */
        public float mTitleCapacityEm;
        public float mLinesPerPage;
        public float mLineHeightPx;
        public float mFontSizePx;
        public float mPyFontSizePx;
        public float mPyHeightPx;
        public float mContentWidthPx;
        public float mContentHeightPx;
        public float mParaGapPx;
        public float mCellEm;
        public float mPyRatio;
        public int mIndentChars;
        public boolean mIsRubyOn;
        public boolean mIsDense;
        public float mTitleScale;
        public int mTitleCharsPerLine;
        public float mTitleLineHeightPx;
        public float mTitleFontSizePx;
        public float mTitlePyFontSizePx;
    }

    /** 一个视觉行：章内字符区间与排版标记 */
    public static class Line {
        public final int mStart;
        public final int mEnd;
        public final int mIndent;
        public final boolean mIsParaEnd;
        public final int mHang;
        public final boolean mIsTitle;
        /** 本行属于书内目录页第几条链接（按链接区间下标），不在目录条目内为 -1 */
        public final int mLinkId;

        Line(int start, int end, int indent, boolean isParaEnd, int hang, boolean isTitle) {
            this(start, end, indent, isParaEnd, hang, isTitle, -1);
        }

        Line(int start, int end, int indent, boolean isParaEnd, int hang, boolean isTitle,
             int linkId) {
            mStart = start;
            mEnd = end;
            mIndent = indent;
            mIsParaEnd = isParaEnd;
            mHang = hang;
            mIsTitle = isTitle;
            mLinkId = linkId;
        }
    }

    /** 一页：章内字符区间 + 对应的行下标区间 */
    public static class Page {
        public final int mStart;
        public final int mEnd;
        public final int mLineFrom;
        public final int mLineTo;

        Page(int start, int end, int lineFrom, int lineTo) {
            mStart = start;
            mEnd = end;
            mLineFrom = lineFrom;
            mLineTo = lineTo;
        }
    }

    public static float rpxToPx(float rpx, int windowWidthPx) {
        return rpx * windowWidthPx / 750f;
    }

    public static boolean isBreakChar(char c) {
        return c == '\n' || c == '\r';
    }

    /** 单字占用宽度，以一个汉字单元格为 1 */
    public static double charWeight(char c) {
        return c < 0x2E80 && !isFullWidthPunct(c) ? HALF_WEIGHT : 1;
    }

    /**
     * 全角标点：码位在 0x2E80 以下但字体里是 1em 字面，必须按一个汉字占位。
     * 否则省略号 / 破折号会被当成 0.6em 半角，字形越出单元格、六个点挤成一团。
     */
    public static boolean isFullWidthPunct(char c) {
        return FULL_WIDTH_PUNCT.indexOf(c) >= 0;
    }

    /** 闭标点（墨迹在字格左侧，右侧留白） */
    public static boolean isClosePunct(char c) {
        return CLOSE_PUNCT.indexOf(c) >= 0;
    }

    /** 开标点（墨迹在字格右侧，左侧留白） */
    public static boolean isOpenPunct(char c) {
        return OPEN_PUNCT.indexOf(c) >= 0;
    }

    /** 可压缩占位：闭标点右侧空白或开标点左侧空白，最多压掉 0.5 个汉字格 */
    public static boolean isSqueezable(char c) {
        return isClosePunct(c) || isOpenPunct(c);
    }

    /** 实心全角符号：连续相同时合并成一个渲染单元连排（省略号六点等距、破折号连成一条） */
    public static boolean isSolidPairChar(char c) {
        return SOLID_PAIR_CHARS.indexOf(c) >= 0;
    }

    /**
     * 行内第 i 字是否挤压：
     * 1) 与相邻标点挨着（闭标点 + 开标点、或同侧两标点）时两格留白对压；
     * 2) 行末的标点把朝外的空白让掉 —— 闭标点让右侧、开标点让左侧（行末开标点会被行尾禁则
     *    推到下一行，但单独成行时仍按挤压后宽度算，避免行宽预算虚高）。
     *
     * @param from 行首下标（含）
     * @param to   行尾下标（不含）
     */
    public static boolean isSqueezedAt(String text, int i, int from, int to) {
        char c = text.charAt(i);
        if (!isSqueezable(c)) {
            return false;
        }
        if (i == to - 1) {
            return true;
        }
        if (i > from && isSqueezable(text.charAt(i - 1))) {
            return true;
        }
        return i + 1 < to && isSqueezable(text.charAt(i + 1));
    }

    /** 行内第 i 字的占位（含标点挤压） */
    public static double unitWeight(String text, int i, int from, int to) {
        double w = charWeight(text.charAt(i));
        return isSqueezedAt(text, i, from, to) ? w - SQUEEZE_WEIGHT : w;
    }

    /** 挤压后的标点贴哪边画：-1 靠左（闭标点墨迹在左）、1 靠右（开标点墨迹在右）、0 居中 */
    public static int unitAnchor(String text, int i, int from, int to) {
        if (!isSqueezedAt(text, i, from, to)) {
            return 0;
        }
        return isClosePunct(text.charAt(i)) ? -1 : 1;
    }

    /** 一行 [from, to) 的排版宽度（标点挤压后） */
    public static double lineWidth(String text, int from, int to) {
        double w = 0;
        for (int i = from; i < to; i++) {
            w += unitWeight(text, i, from, to);
        }
        return w;
    }

    public static boolean isNoLineStart(char c) {
        return SET_NO_START.contains(c);
    }

    public static boolean isNoLineEnd(char c) {
        return SET_NO_END.contains(c);
    }

    /** 段首缩进空白：只用于识别段落开头连续空白，段落中间的空白照常渲染 */
    public static boolean isIndentSpace(char c) {
        return c == 0x20 || c == 0x09 || c == 0x3000 || c == 0x00A0 || c == 0xFEFF
                || (c >= 0x2000 && c <= 0x200B) || c == 0x202F || c == 0x205F;
    }

    private static String stripTitleChars(String text) {
        StringBuilder buf = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!isIndentSpace(c) && TITLE_STRIP_CHARS.indexOf(c) < 0) {
                buf.append(c);
            }
        }
        return buf.toString();
    }

    /**
     * 反查章节标题块占几个段落：首段是编号行、次段是副标题、两段拼起来与目录标题一致时算两段。
     *
     * @param text  章节正文
     * @param title 目录里的章节标题
     * @return 1 或 2
     */
    public static int titleBlockParagraphs(String text, String title) {
        String normTitle = stripTitleChars(title == null ? "" : title);
        if (normTitle.length() < TITLE_MIN_LEN || text == null || text.isEmpty()) {
            return 1;
        }
        String[] paras = new String[2];
        int count = 0;
        int p = 0;
        int n = text.length();
        while (p < n && count < 2) {
            while (p < n && isBreakChar(text.charAt(p))) {
                p++;
            }
            if (p >= n) {
                break;
            }
            int q = p;
            while (q < n && !isBreakChar(text.charAt(q))) {
                q++;
            }
            String para = stripTitleChars(text.substring(p, q));
            if (!para.isEmpty()) {
                paras[count++] = para;
            }
            p = q;
        }
        if (count < 2) {
            return 1;
        }
        String first = paras[0];
        String second = paras[1];
        if (first.length() < 2 || first.length() > TITLE_TAIL_MAX || second.length() < 2) {
            return 1;
        }
        return (first + second).equals(normTitle) ? 2 : 1;
    }

    /**
     * 计算行容量与行高。
     *
     * @param windowWidthPx   屏幕宽（px），rpx 换算基准
     * @param fontSizeRpx     正文字号（rpx）
     * @param titleFontSizeRpx 章节标题字号（rpx），小于等于 0 时与正文同号
     * @param contentHeightPx 正文可用高度（px）
     * @param pyLevel         注音档：0 关闭 / 1 全注 / 2 高频 / 3 中频 / 4 低频
     * @param lineHeightMul   行距倍数
     * @param isIndentOn      是否启用段首缩进
     * @param paddingPx       正文左右内边距（单侧）
     */
    public static Capacity calcCapacity(int windowWidthPx, float fontSizeRpx, float titleFontSizeRpx,
                                        float contentHeightPx, int pyLevel, float lineHeightMul,
                                        boolean isIndentOn, float paddingPx) {
        Capacity cap = new Capacity();
        float fs = rpxToPx(fontSizeRpx, windowWidthPx);
        boolean isRubyOn = pyLevel != 0;
        boolean isDense = pyLevel == 1;

        cap.mFontSizePx = fs;
        cap.mIsRubyOn = isRubyOn;
        cap.mIsDense = isDense;
        cap.mCellEm = isDense ? 1.36f : (isRubyOn ? 1.24f : 1.0f);
        cap.mPyRatio = isDense ? 0.34f : 0.40f;

        float charWidthPx = fs * cap.mCellEm;
        float minLineHeight = isRubyOn ? fs * 1.62f : fs * 1.25f;
        cap.mLineHeightPx = Math.max(fs * lineHeightMul, minLineHeight);
        cap.mContentWidthPx = Math.max(120f, windowWidthPx - paddingPx * 2);
        cap.mContentHeightPx = Math.max(200f, contentHeightPx);

        // 下限只到 2 字 / 1 行：超大字号下按真实像素算，硬下限会把正文撑出屏幕
        cap.mCharsPerLine = Math.max(2, (int) Math.floor(cap.mContentWidthPx / charWidthPx));
        // 行宽预算按真实像素折算成「汉字格」（含小数）：标点挤压省出来的空白可以多吃进半格
        cap.mLineCapacityEm = Math.max(2f, cap.mContentWidthPx / charWidthPx);
        cap.mLinesPerPage = Math.max(1f, cap.mContentHeightPx / cap.mLineHeightPx);
        cap.mParaGapPx = (float) (PARA_GAP_LINES * cap.mLineHeightPx);
        cap.mPyFontSizePx = rpxToPx(Math.max(11f, Math.round(fontSizeRpx * cap.mPyRatio)), windowWidthPx);
        cap.mPyHeightPx = fs * 0.5f;

        float titleFsRpx = titleFontSizeRpx > 0 ? titleFontSizeRpx : fontSizeRpx;
        cap.mTitleScale = titleFsRpx / fontSizeRpx;
        cap.mTitleFontSizePx = rpxToPx(titleFsRpx, windowWidthPx);
        cap.mTitleCharsPerLine = Math.max(1,
                (int) Math.floor(cap.mContentWidthPx / (cap.mTitleFontSizePx * cap.mCellEm)));
        cap.mTitleCapacityEm = Math.max(1f,
                cap.mContentWidthPx / (cap.mTitleFontSizePx * cap.mCellEm));
        cap.mTitleLineHeightPx = cap.mLineHeightPx * cap.mTitleScale;
        cap.mTitlePyFontSizePx = rpxToPx(Math.max(11f, Math.round(titleFsRpx * cap.mPyRatio)), windowWidthPx);

        // 一行只剩 2~4 字时，再空两格首行就没字了
        cap.mIndentChars = !isIndentOn ? 0 : (cap.mCharsPerLine >= 5 ? INDENT_CHARS : 0);
        return cap;
    }

    public static List<Line> wrapLines(String text, Capacity cap) {
        return wrapLines(text, cap, -1, false, true, 1);
    }

    /**
     * 把整章文本切成视觉行。
     *
     * @param indentOverride 小于 0 时用容量里的缩进值
     * @param isContinued    首段是上一页的续段，不再缩进
     * @param isTitleFirst   章首非空段落是章节标题，不缩进并加粗放大
     * @param titleParagraphs 标题块占几个段落
     */
    public static List<Line> wrapLines(String text, Capacity cap, int indentOverride,
                                       boolean isContinued, boolean isTitleFirst, int titleParagraphs) {
        return wrapLines(text, cap, indentOverride, isContinued, isTitleFirst, titleParagraphs, null);
    }

    /**
     * 把整章文本切成视觉行，并标记书内目录页条目。
     *
     * @param linkStarts 书内目录链接的章内区间（升序、互不重叠，每条 [start, end) 是一条目录）；
     *                   落在区间内的行记下 mLinkId = 该条下标，渲染时整条只画一行链接
     */
    public static List<Line> wrapLines(String text, Capacity cap, int indentOverride,
                                       boolean isContinued, boolean isTitleFirst, int titleParagraphs,
                                       List<int[]> linkStarts) {
        List<Line> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        int cpl = Math.max(2, cap.mCharsPerLine);
        double lineCap = cap.mLineCapacityEm > 0 ? cap.mLineCapacityEm : cpl;
        double titleCap = cap.mTitleCapacityEm > 0 ? cap.mTitleCapacityEm : cpl;
        int rawIndent = indentOverride >= 0 ? indentOverride : cap.mIndentChars;
        int indent = Math.min(rawIndent, Math.max(0, cpl - 1));
        int titleCpl = Math.max(1, cap.mTitleCharsPerLine > 0 ? cap.mTitleCharsPerLine : cpl);
        int titleParas = Math.max(1, Math.min(4, titleParagraphs));
        int n = text.length();
        int p = 0;
        boolean isFirstParagraph = true;
        int paraCount = 0;

        while (p < n) {
            while (p < n && isBreakChar(text.charAt(p))) {
                p++;
            }
            if (p >= n) {
                break;
            }
            int paraEnd = p;
            while (paraEnd < n && !isBreakChar(text.charAt(paraEnd))) {
                paraEnd++;
            }
            // 段首缩进归一化：剥掉原稿前导空白，统一由 indent 表达
            int bodyStart = p;
            if (indent > 0) {
                while (bodyStart < paraEnd && isIndentSpace(text.charAt(bodyStart))) {
                    bodyStart++;
                }
            }
            if (bodyStart >= paraEnd) {
                isFirstParagraph = false;
                p = paraEnd;
                continue;
            }

            boolean isTitle = isTitleFirst && !isContinued && paraCount < titleParas;
            paraCount++;
            int linkId = linkIdAt(linkStarts, bodyStart);
            if (linkId >= 0) {
                // 目录条目不缩进：链接行按自然字距整串绘制（不注音），一格就是一个字号宽
                double full = (isTitle ? titleCap : lineCap) * cap.mCellEm;
                addLinkLines(lines, text, bodyStart, paraEnd, full, Math.max(1, full - LINK_ARROW_EM),
                        linkId);
                isFirstParagraph = false;
                p = paraEnd;
                continue;
            }
            boolean isNeedIndent = indent > 0 && !(isContinued && isFirstParagraph) && !isTitle;
            int lineStart = bodyStart;
            int guard = 0;
            while (lineStart < paraEnd && guard++ < n + 8) {
                double lineCapEm = isTitle ? titleCap : lineCap;
                double limit = Math.max(1, lineCapEm - (isNeedIndent ? indent : 0));

                // 贪心填满：按「含标点挤压」的宽度算，行末标点只占半格
                int b = lineStart;
                while (b < paraEnd) {
                    double cw = lineWidth(text, lineStart, b + 1);
                    if (b > lineStart && cw > limit + 1e-9) {
                        break;
                    }
                    b++;
                }

                if (b >= paraEnd) {
                    // 段落末行也要避免行尾留开括号
                    if (b - 1 > lineStart && isNoLineEnd(text.charAt(b - 1))) {
                        lines.add(makeLine(text, lineStart, b - 1, isNeedIndent ? indent : 0, false, 0,
                                isTitle, linkId));
                        lines.add(makeLine(text, b - 1, b, 0, true, 0, isTitle, linkId));
                    } else {
                        lines.add(makeLine(text, lineStart, b, isNeedIndent ? indent : 0, true, 0,
                                isTitle, linkId));
                    }
                    break;
                }

                // 行尾禁则：开括号/开引号不留在行末
                if (b - 1 > lineStart && isNoLineEnd(text.charAt(b - 1))) {
                    b -= 1;
                }

                int end = b;
                int hang = 0;
                // 行首禁则：整串标点按挤压后的宽度挂到上一行末；仍放不下才追い出し
                if (isNoLineStart(text.charAt(b))) {
                    int runEnd = b;
                    while (runEnd < paraEnd && isNoLineStart(text.charAt(runEnd))) {
                        runEnd++;
                    }
                    double runW = lineWidth(text, lineStart, runEnd);
                    boolean isCanHang = runEnd >= paraEnd || !isNoLineStart(text.charAt(runEnd));
                    if (isCanHang && runW <= limit + 1e-9) {
                        end = runEnd;
                        hang = runEnd - b;
                    } else {
                        int j = b;
                        while (j > lineStart + 1) {
                            int prev = j - 1;
                            if (!isNoLineStart(text.charAt(prev)) && !isNoLineEnd(text.charAt(prev - 1))) {
                                j = prev;
                                break;
                            }
                            j = prev;
                        }
                        end = j;
                    }
                }

                if (end <= lineStart) {
                    end = lineStart + 1;
                }
                lines.add(makeLine(text, lineStart, end, isNeedIndent ? indent : 0, false, hang,
                        isTitle, linkId));
                lineStart = end;
                isNeedIndent = false;
            }

            isFirstParagraph = false;
            p = paraEnd;
        }
        return lines;
    }

    /**
     * 书内目录条目的折行：链接行按自然字距整串绘制（不注音、不占注音格），
     * 一行能放的字比正文多；末行要给「 ›」箭头留位，所以整条放不下箭头时分两行，
     * 优先断在标题空格处（「第七百五十二章」/「男子汉该喝的东西 ›」），否则均分。
     *
     * @param full 一行可用宽度（汉字格，按自然字距）
     * @param tail 末行可用宽度（已扣掉箭头）
     */
    private static void addLinkLines(List<Line> lines, String text, int start, int end,
                                     double full, double tail, int linkId) {
        int pos = start;
        while (true) {
            double rest = lineWidth(text, pos, end);
            if (rest <= tail + 1e-9) {
                lines.add(makeLine(text, pos, end, 0, true, 0, false, linkId));
                return;
            }
            int sp = spaceIn(text, pos, end);
            if (sp > pos && sp + 1 < end && lineWidth(text, pos, sp) <= full + 1e-9
                    && lineWidth(text, sp + 1, end) <= tail + 1e-9) {
                // 标题空格处断开：章号与章名各占一行，空格本身不画
                lines.add(makeLine(text, pos, sp, 0, false, 0, false, linkId));
                lines.add(makeLine(text, sp + 1, end, 0, true, 0, false, linkId));
                return;
            }
            // 一行放得下整条但放不下箭头：对半分，免得末行只剩一两个字
            double first = rest <= full + 1e-9 ? rest / 2 : full;
            int k = pos;
            while (k < end && lineWidth(text, pos, k + 1) <= first + 1e-9) {
                k++;
            }
            if (k <= pos) {
                k = pos + 1;
            }
            lines.add(makeLine(text, pos, k, 0, false, 0, false, linkId));
            pos = k;
        }
    }

    /** 标题里第一个空格的下标（章号与章名之间），没有返回 -1 */
    private static int spaceIn(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (isIndentSpace(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    /** 字符偏移落在哪条书内目录链接区间内，返回该条下标；不在任何区间内返回 -1 */
    private static int linkIdAt(List<int[]> linkStarts, int pos) {
        if (linkStarts == null || linkStarts.isEmpty()) {
            return -1;
        }
        int lo = 0;
        int hi = linkStarts.size() - 1;
        int ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int[] range = linkStarts.get(mid);
            if (pos < range[0]) {
                hi = mid - 1;
            } else if (pos >= range[1]) {
                lo = mid + 1;
            } else {
                ans = mid;
                break;
            }
        }
        return ans;
    }

    private static Line makeLine(String text, int start, int end, int indent,
                                 boolean isParaEnd, int extraHang, boolean isTitle) {
        return makeLine(text, start, end, indent, isParaEnd, extraHang, isTitle, -1);
    }

    private static Line makeLine(String text, int start, int end, int indent,
                                 boolean isParaEnd, int extraHang, boolean isTitle, int linkId) {
        int trailing = 0;
        for (int k = end - 1; k >= start && isNoLineStart(text.charAt(k)); k--) {
            trailing++;
        }
        return new Line(start, end, indent, isParaEnd, Math.max(extraHang, trailing), isTitle, linkId);
    }

    /** 按行预算分页，页只存字符区间与行区间，不复制全文 */
    public static List<Page> splitPages(String text, Capacity cap, List<Line> lineDefs) {
        List<Line> lines = lineDefs != null ? lineDefs : wrapLines(text, cap);
        List<Page> pages = new ArrayList<>();
        float lpp = Math.max(1f, cap.mLinesPerPage);
        float titleScale = Math.max(1f, cap.mTitleScale);
        float used = 0;
        int pageStart = 0;
        int from = 0;
        int i = 0;

        while (i < lines.size() && pages.size() < MAX_PAGES) {
            Line line = lines.get(i);
            float lineCost = line.mIsTitle ? titleScale : 1f;
            // 段间距只算同一页相邻两行之间：页首行前面是上一页，页末行后面没有下一行，
            // 都不扣 —— 与渲染端「页末行不加段距」同一口径，页尾不再白扣 0.32 行
            float cost = lineCost + (i > from && lines.get(i - 1).mIsParaEnd ? (float) PARA_GAP_LINES : 0f);
            if (used + cost > lpp + 1e-9 && used > 0) {
                // 页末落在书内目录条目中间时整条推到下一页：一条目录不会拆到两页
                int breakAt = linkBlockStart(lines, i, from);
                pages.add(new Page(pageStart, lines.get(breakAt).mStart, from, breakAt));
                pageStart = lines.get(breakAt).mStart;
                from = breakAt;
                used = 0;
                for (int k = breakAt; k < i; k++) {
                    used += lines.get(k).mIsTitle ? titleScale : 1f;
                    if (k > from && lines.get(k - 1).mIsParaEnd) {
                        used += (float) PARA_GAP_LINES;
                    }
                }
                cost = lineCost + (i > from && lines.get(i - 1).mIsParaEnd ? (float) PARA_GAP_LINES : 0f);
            }
            used += cost;
            i++;
        }
        pages.add(new Page(pageStart, text == null ? 0 : text.length(), from, lines.size()));
        return pages;
    }

    /**
     * 第 i 行落在某条书内目录条目的中间时返回该条目首行下标，否则返回 i。
     * 条目首行就是本页首行（一条比一页还长）时只能从 i 处断，保证分页有进展。
     */
    private static int linkBlockStart(List<Line> lines, int i, int from) {
        int linkId = lines.get(i).mLinkId;
        if (linkId < 0 || i <= from || lines.get(i - 1).mLinkId != linkId) {
            return i;
        }
        int j = i;
        while (j > from && lines.get(j - 1).mLinkId == linkId) {
            j--;
        }
        return j > from ? j : i;
    }

    /** 由章内字符偏移反查所在页 */
    public static int pageIndexOf(List<Page> pages, int charOffset) {
        for (int i = 0; i < pages.size(); i++) {
            Page page = pages.get(i);
            if (charOffset >= page.mStart && charOffset < page.mEnd) {
                return i;
            }
        }
        return pages.isEmpty() ? 0 : pages.size() - 1;
    }
}

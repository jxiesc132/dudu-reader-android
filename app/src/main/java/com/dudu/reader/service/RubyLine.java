package com.dudu.reader.service;

import com.dudu.reader.data.PinyinEngine;

import java.util.ArrayList;
import java.util.List;

/**
 * 把注音片段与行定义合成渲染行：每行一组单元格，单元格宽度以「汉字格」为单位。
 * 非段落末行两端对齐，标题行单独标记，段首缩进按单元格宽度换算。
 * 段落末行带标记：分页预算在同页两行之间扣 0.32 行段距，渲染端按同样口径画（页末行不画）。
 */
public class RubyLine {

    /** 一个渲染单元格：拼音槽 + 汉字槽，宽度固定保证长拼音不压相邻字 */
    public static class Unit {
        public final String mText;
        public final String mPinyin;
        public final int mPos;
        public final boolean mIsRuby;
        public final boolean mIsMulti;
        public final float mWidthEm;
        /** 挤压后的标点贴哪边画：-1 靠左、1 靠右、0 居中（未挤压） */
        public final int mAnchor;

        Unit(String text, String pinyin, int pos, boolean isRuby, boolean isMulti, float widthEm,
             int anchor) {
            mText = text;
            mPinyin = pinyin;
            mPos = pos;
            mIsRuby = isRuby;
            mIsMulti = isMulti;
            mWidthEm = widthEm;
            mAnchor = anchor;
        }
    }

    public final List<Unit> mUnits;
    public final boolean mIsJustify;
    public final float mIndentEm;
    public final boolean mIsTitle;
    /** 段落末行：渲染时行后要加一段段间距，和分页预算的 0.32 行对应（页末行除外） */
    public final boolean mIsParaEnd;
    public final int mStart;
    public final int mEnd;
    /** 书内目录页链接指向的章下标，非链接行为 -1 */
    public final int mLinkChapterIndex;
    /** 本行是某条目录条目的最后一行：箭头与下划线画在这一行，前面的折行只画文字 */
    public final boolean mIsLinkTail;

    RubyLine(List<Unit> units, boolean isJustify, float indentEm, boolean isTitle,
             boolean isParaEnd, int start, int end, int linkChapterIndex, boolean isLinkTail) {
        mUnits = units;
        mIsJustify = isJustify;
        mIndentEm = indentEm;
        mIsTitle = isTitle;
        mIsParaEnd = isParaEnd;
        mStart = start;
        mEnd = end;
        mLinkChapterIndex = linkChapterIndex;
        mIsLinkTail = isLinkTail;
    }

    /**
     * 合成渲染行。
     *
     * @param segments 整章的注音片段，pos 为章内字符偏移
     * @param lines    整章的行定义
     * @param from     起始行下标（含）
     * @param to       结束行下标（不含）
     * @param cap      行容量，提供单元格宽度与缩进换算
     */
    public static List<RubyLine> build(List<PinyinEngine.Segment> segments, List<LayoutEngine.Line> lines,
                                       int from, int to, LayoutEngine.Capacity cap) {
        return build(segments, lines, from, to, cap, null, 0);
    }

    /**
     * 合成渲染行，并按行区间匹配书内目录页链接。
     *
     * @param cursor       目录链接游标，可为 null
     * @param chapterBase  本章首字在全文中的字符偏移
     */
    public static List<RubyLine> build(List<PinyinEngine.Segment> segments, List<LayoutEngine.Line> lines,
                                       int from, int to, LayoutEngine.Capacity cap,
                                       TocLinks.Cursor cursor, int chapterBase) {
        List<RubyLine> out = new ArrayList<>();
        for (int i = from; i < to && i < lines.size(); i++) {
            LayoutEngine.Line def = lines.get(i);
            List<Unit> units = new ArrayList<>();
            for (PinyinEngine.Segment seg : segments) {
                if (seg.mPos + seg.mText.length() <= def.mStart || seg.mPos >= def.mEnd) {
                    continue;
                }
                if (seg.mIsRuby) {
                    // 注音片段按单字产出，跨行不会拆分
                    if (seg.mPos >= def.mStart && seg.mPos < def.mEnd) {
                        units.add(new Unit(seg.mText, seg.mPinyin, seg.mPos, true, seg.mIsMulti,
                                cap.mCellEm, 0));
                    }
                    continue;
                }
                int off = 0;
                for (int k = 0; k < seg.mText.length(); k++) {
                    int pos = seg.mPos + off;
                    off++;
                    if (pos < def.mStart || pos >= def.mEnd) {
                        continue;
                    }
                    String ch = String.valueOf(seg.mText.charAt(k));
                    float w = cap.mCellEm * (float) LayoutEngine.charWeight(seg.mText.charAt(k));
                    units.add(new Unit(ch, "", pos, false, false, w, 0));
                }
            }
            if (units.isEmpty()) {
                continue;
            }
            units = mergeSolidPairs(units, cap);
            applySqueeze(units, cap);
            int linkChapter = -1;
            boolean isLinkTail = true;
            if (cursor != null) {
                TocLinks.Link link = cursor.at(chapterBase + def.mStart, chapterBase + def.mEnd);
                if (link != null) {
                    linkChapter = link.mChapterIndex;
                    // 一条目录被折成多行时，只有最后一行带箭头与下划线（行偏移是章内的，要加章起点）
                    int nextStart = i + 1 < lines.size() ? lines.get(i + 1).mStart : -1;
                    isLinkTail = nextStart < 0 || chapterBase + nextStart >= link.mEnd;
                }
            }
            out.add(new RubyLine(units, linkChapter < 0 && !def.mIsParaEnd, def.mIndent * cap.mCellEm,
                    def.mIsTitle, def.mIsParaEnd, def.mStart, def.mEnd, linkChapter, isLinkTail));
        }
        return out;
    }

    /**
     * 标点挤压：行末标点、与相邻标点挨着的标点，把右侧/左侧空白让掉半格，
     * 并让闭标点贴左、开标点贴右画 —— 与 LayoutEngine.lineWidth 的预算口径一致。
     */
    private static void applySqueeze(List<Unit> units, LayoutEngine.Capacity cap) {
        int size = units.size();
        char[] chars = new char[size];
        for (int i = 0; i < size; i++) {
            String t = units.get(i).mText;
            chars[i] = t.length() == 1 ? t.charAt(0) : 0;
        }
        String line = new String(chars);
        for (int i = 0; i < size; i++) {
            Unit u = units.get(i);
            if (u.mIsRuby || u.mText.length() != 1) {
                continue;
            }
            if (!LayoutEngine.isSqueezedAt(line, i, 0, size)) {
                continue;
            }
            float w = cap.mCellEm * (float) LayoutEngine.unitWeight(line, i, 0, size);
            units.set(i, new Unit(u.mText, u.mPinyin, u.mPos, false, false, w,
                    LayoutEngine.unitAnchor(line, i, 0, size)));
        }
    }

    /**
     * 实心符号连排：连续相同的「…」「—」并成一个单元格，按字形自身的 1em 步进画。
     * 注音单元格比字面宽 0.24em，两个「…」各占一格、各自居中时，跨字界那一跳会比
     * 字内点距多出 0.24em（六个点看着不均）；并成一格后字形按 1em 连排，六个点等距。
     */
    private static List<Unit> mergeSolidPairs(List<Unit> units, LayoutEngine.Capacity cap) {
        boolean isAny = false;
        for (int i = 0; i + 1 < units.size(); i++) {
            if (isSameSolid(units.get(i), units.get(i + 1))) {
                isAny = true;
                break;
            }
        }
        if (!isAny) {
            return units;
        }
        List<Unit> out = new ArrayList<>(units.size());
        int i = 0;
        while (i < units.size()) {
            Unit first = units.get(i);
            int j = i + 1;
            while (j < units.size() && isSameSolid(first, units.get(j))) {
                j++;
            }
            int run = j - i;
            if (run < 2) {
                out.add(first);
                i++;
                continue;
            }
            StringBuilder text = new StringBuilder();
            for (int k = i; k < j; k++) {
                text.append(units.get(k).mText);
            }
            out.add(new Unit(text.toString(), "", first.mPos, false, false,
                    cap.mCellEm * run, 0));
            i = j;
        }
        return out;
    }

    /** 两个单元是否是同一个实心全角符号（… 或 —） */
    private static boolean isSameSolid(Unit a, Unit b) {
        return !a.mIsRuby && !b.mIsRuby && a.mText.length() == 1
                && a.mText.equals(b.mText)
                && LayoutEngine.isSolidPairChar(a.mText.charAt(0));
    }
}

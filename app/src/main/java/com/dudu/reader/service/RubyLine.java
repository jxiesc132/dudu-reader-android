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

        Unit(String text, String pinyin, int pos, boolean isRuby, boolean isMulti, float widthEm) {
            mText = text;
            mPinyin = pinyin;
            mPos = pos;
            mIsRuby = isRuby;
            mIsMulti = isMulti;
            mWidthEm = widthEm;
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

    RubyLine(List<Unit> units, boolean isJustify, float indentEm, boolean isTitle,
             boolean isParaEnd, int start, int end, int linkChapterIndex) {
        mUnits = units;
        mIsJustify = isJustify;
        mIndentEm = indentEm;
        mIsTitle = isTitle;
        mIsParaEnd = isParaEnd;
        mStart = start;
        mEnd = end;
        mLinkChapterIndex = linkChapterIndex;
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
                        units.add(new Unit(seg.mText, seg.mPinyin, seg.mPos, true, seg.mIsMulti, cap.mCellEm));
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
                    boolean isHalf = seg.mText.charAt(k) < 0x2E80;
                    float w = cap.mCellEm * (isHalf ? (float) LayoutEngine.HALF_WEIGHT : 1f);
                    units.add(new Unit(ch, "", pos, false, false, w));
                }
            }
            if (units.isEmpty()) {
                continue;
            }
            int linkChapter = -1;
            if (cursor != null) {
                TocLinks.Link link = cursor.at(chapterBase + def.mStart, chapterBase + def.mEnd);
                if (link != null) {
                    linkChapter = link.mChapterIndex;
                }
            }
            out.add(new RubyLine(units, linkChapter < 0 && !def.mIsParaEnd, def.mIndent * cap.mCellEm,
                    def.mIsTitle, def.mIsParaEnd, def.mStart, def.mEnd, linkChapter));
        }
        return out;
    }
}

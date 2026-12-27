package com.dudu.reader.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import com.dudu.reader.service.LayoutEngine;
import com.dudu.reader.service.RubyLine;

import java.util.ArrayList;
import java.util.List;

/**
 * 注音正文 View：按行渲染「拼音槽 + 汉字槽」单元格。
 * 非段落末行两端对齐，段首缩进按单元格宽度占位，章节标题行加粗放大。
 * 翻页时改为绘制 {@link TurnLayer} 的两张位图，翻页过程不重排文字。
 *
 * @author AI-Generated
 */
public class RubyTextView extends View {

    private static final int COLOR_TEXT = 0xFF2B2B2B;
    private static final int COLOR_PINYIN = 0xFF5B7A6B;
    private static final int COLOR_MULTI = 0xFF8A6A3B;
    private static final int COLOR_LINK = 0xFF8A5A2B;
    private static final int COLOR_HIGHLIGHT = 0x33F5A623;
    private static final float PY_GAP_RATIO = 0.06f;
    private static final float MULTI_LINE_OFFSET = 2f;
    private static final float HIGHLIGHT_PAD_RATIO = 0.08f;
    private static final float HIGHLIGHT_RADIUS_RATIO = 0.16f;
    private static final String LINK_ARROW = " ›";

    private final Paint mCharPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mPyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mMultiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLinkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics mCharMetrics = new Paint.FontMetrics();
    private final Paint.FontMetrics mPyMetrics = new Paint.FontMetrics();
    private final TurnLayer mTurn = new TurnLayer();

    private List<RubyLine> mLines = new ArrayList<>();
    private LayoutEngine.Capacity mCap;
    private Typeface mTypeface;
    private int mPageBg = 0xFFF6F0E2;
    /** 朗读高亮的章内字符区间 [mHighlightStart, mHighlightEnd)，-1 表示不高亮 */
    private int mHighlightStart = -1;
    private int mHighlightEnd = -1;
    private float mFontSizePx = 40f;
    private float mLineHeightPx = 80f;
    private float mTitleLineHeightPx = 88f;

    public RubyTextView(Context context) {
        super(context);
        init();
    }

    public RubyTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        mCharPaint.setTextAlign(Paint.Align.CENTER);
        mPyPaint.setTextAlign(Paint.Align.CENTER);
        mMultiPaint.setTextAlign(Paint.Align.CENTER);
        mLinkPaint.setTextAlign(Paint.Align.LEFT);
        mCharPaint.setColor(COLOR_TEXT);
        mPyPaint.setColor(COLOR_PINYIN);
        mMultiPaint.setColor(COLOR_MULTI);
        mMultiPaint.setStrokeWidth(1.2f);
        mLinkPaint.setColor(COLOR_LINK);
        mLinkPaint.setStrokeWidth(1.2f);
        mHighlightPaint.setColor(COLOR_HIGHLIGHT);
    }

    /** 设置书内目录页链接行的颜色 */
    public void setLinkColor(int color) {
        mLinkPaint.setColor(color);
        invalidate();
    }

    /** 设置正文颜色 */
    public void setTextColor(int color) {
        mCharPaint.setColor(color);
        invalidate();
    }

    /** 设置拼音颜色 */
    public void setRubyColor(int color) {
        mPyPaint.setColor(color);
        mMultiPaint.setColor(color);
        invalidate();
    }

    /** 设置正文字形；传 null 回到系统默认字体 */
    public void setTypeface(Typeface typeface) {
        mTypeface = typeface;
        invalidate();
    }

    /** 设置纸页底色：翻页时两张位图要铺上同样的纸色，否则翻开会透出底下的背景 */
    public void setPageBackground(int color) {
        mPageBg = color;
        invalidate();
    }

    /** 设置朗读高亮的章内字符区间 [start, end) */
    public void setHighlight(int start, int end) {
        if (mHighlightStart == start && mHighlightEnd == end) {
            return;
        }
        mHighlightStart = start;
        mHighlightEnd = end;
        invalidate();
    }

    /** 只换朗读高亮底色，区间不变 */
    public void setHighlightColor(int color) {
        mHighlightPaint.setColor(color);
        invalidate();
    }

    /** 清除朗读高亮 */
    public void clearHighlight() {
        if (mHighlightStart < 0 && mHighlightEnd < 0) {
            return;
        }
        mHighlightStart = -1;
        mHighlightEnd = -1;
        invalidate();
    }

    /** 设置一页内容与排版参数 */
    public void setPage(List<RubyLine> lines, LayoutEngine.Capacity cap) {
        mLines = lines == null ? new ArrayList<>() : lines;
        mCap = cap;
        if (cap != null) {
            mFontSizePx = cap.mFontSizePx;
            mLineHeightPx = cap.mLineHeightPx;
            mTitleLineHeightPx = cap.mTitleLineHeightPx;
        }
        invalidate();
    }

    public List<RubyLine> getLines() {
        return mLines;
    }

    /**
     * 起手翻页：把当前页与目标页各画进一张（可复用的）位图，再交给 TurnLayer 逐帧裁切/平移。
     * 之后每帧只画位图，翻页过程不再重排文字，也不分配新内存。
     *
     * @param underLines 目标页的渲染行；当前页用本 View 现有的 mLines
     * @return 起手是否成功（尺寸为 0 或还没排版时返回 false）
     */
    public boolean beginTurn(List<RubyLine> underLines, String dir, String anim) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0 || mCap == null) {
            return false;
        }
        Bitmap sheet = mTurn.bitmapFor(true, width, height);
        Bitmap under = mTurn.bitmapFor(false, width, height);
        drawInto(sheet, mLines, mCap);
        drawInto(under, underLines, mCap);
        mTurn.begin(width, height, dir, anim);
        invalidate();
        return true;
    }

    private void drawInto(Bitmap bitmap, List<RubyLine> lines, LayoutEngine.Capacity cap) {
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(mPageBg);
        drawPage(canvas, lines, cap);
    }

    /** 翻页进度 0~1 */
    public void setTurnProgress(float progress) {
        mTurn.setProgress(progress);
        invalidate();
    }

    /** 手指在页面上的高度比例，决定折线鼓包落在哪儿 */
    public void setTurnFingerFrac(float fingerFrac) {
        mTurn.setFingerFrac(fingerFrac);
    }

    /** 结束翻页：位图留着下次复用 */
    public void endTurn() {
        mTurn.clear();
        invalidate();
    }

    /** 页面销毁时放掉位图 */
    public void releaseTurn() {
        mTurn.release();
    }

    public boolean isTurning() {
        return mTurn.isActive();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mTurn.isActive()) {
            mTurn.draw(canvas);
            return;
        }
        drawPage(canvas, mLines, mCap);
    }

    private void drawPage(Canvas canvas, List<RubyLine> lines, LayoutEngine.Capacity cap) {
        if (lines == null || lines.isEmpty() || cap == null) {
            return;
        }
        float left = getPaddingLeft();
        float avail = getWidth() - getPaddingRight() - left;
        float top = getPaddingTop();
        for (int i = 0; i < lines.size(); i++) {
            RubyLine line = lines.get(i);
            float lineHeight = line.mIsTitle ? cap.mTitleLineHeightPx : cap.mLineHeightPx;
            if (top >= getHeight()) {
                return;
            }
            drawLine(canvas, line, left, avail, top, lineHeight, cap);
            // 段末行后留 0.32 行段间距，与分页预算的 PARA_GAP_LINES 对齐；页末行不加（分页预算也不扣）
            if (line.mIsParaEnd && i < lines.size() - 1) {
                top += cap.mParaGapPx;
            }
            top += lineHeight;
        }
    }

    private void drawLine(Canvas canvas, RubyLine line, float left, float avail, float top,
                          float lineHeight, LayoutEngine.Capacity cap) {
        if (line.mLinkChapterIndex >= 0) {
            drawLinkLine(canvas, line, left, avail, top, lineHeight, cap);
            return;
        }
        float unitScale = line.mIsTitle ? Math.max(1f, cap.mTitleScale) : 1f;
        float charSize = cap.mFontSizePx * unitScale;
        float pySize = line.mIsTitle ? cap.mTitlePyFontSizePx : cap.mPyFontSizePx;
        mCharPaint.setTextSize(charSize);
        mCharPaint.setTypeface(typefaceOf(line.mIsTitle));
        mPyPaint.setTextSize(pySize);
        mPyPaint.setTypeface(typefaceOf(line.mIsTitle));
        mCharPaint.getFontMetrics(mCharMetrics);
        mPyPaint.getFontMetrics(mPyMetrics);

        float indentWidth = line.mIndentEm * cap.mFontSizePx;
        float gap = calcGap(line, avail, indentWidth, cap);
        float charBaseline = top + lineHeight - mCharMetrics.descent;
        float pyBaseline = charBaseline + mCharMetrics.ascent
                - pySize * PY_GAP_RATIO - mPyMetrics.descent;
        float x = left + indentWidth;
        drawLineHighlight(canvas, line, x, gap, top, lineHeight, cap);
        for (RubyLine.Unit unit : line.mUnits) {
            float cellWidth = unit.mWidthEm * cap.mFontSizePx;
            float centerX = x + cellWidth / 2f;
            if (unit.mIsRuby && !unit.mPinyin.isEmpty()) {
                canvas.drawText(unit.mPinyin, centerX, pyBaseline, mPyPaint);
                if (unit.mIsMulti) {
                    drawMultiUnderline(canvas, unit.mPinyin, centerX, pyBaseline);
                }
            }
            drawChar(canvas, unit, x, cellWidth, centerX, charBaseline);
            x += cellWidth + gap;
        }
    }

    /**
     * 画一个汉字格：挤压后的标点贴边画（闭标点贴左、开标点贴右），其余居中。
     * 挤压只去掉标点一侧的空白，字形本身的左侧/右侧边距保持不变。
     */
    private void drawChar(Canvas canvas, RubyLine.Unit unit, float x, float cellWidth,
                          float centerX, float baseline) {
        if (unit.mAnchor == 0) {
            canvas.drawText(unit.mText, centerX, baseline, mCharPaint);
            return;
        }
        mCharPaint.setTextAlign(unit.mAnchor < 0 ? Paint.Align.LEFT : Paint.Align.RIGHT);
        float drawX = unit.mAnchor < 0 ? x : x + cellWidth;
        canvas.drawText(unit.mText, drawX, baseline, mCharPaint);
        mCharPaint.setTextAlign(Paint.Align.CENTER);
    }

    /** 先画本行的朗读高亮底色，再画文字，避免底色盖住已画好的字 */
    private void drawLineHighlight(Canvas canvas, RubyLine line, float startX, float gap,
                                   float top, float lineHeight, LayoutEngine.Capacity cap) {
        if (mHighlightStart < 0) {
            return;
        }
        float x = startX;
        float runStart = -1f;
        for (RubyLine.Unit unit : line.mUnits) {
            float cellWidth = unit.mWidthEm * cap.mFontSizePx;
            boolean isHit = isHighlighted(unit);
            if (isHit && runStart < 0f) {
                runStart = x;
            } else if (!isHit && runStart >= 0f) {
                drawHighlight(canvas, runStart, x - gap, top, lineHeight, cap.mFontSizePx);
                runStart = -1f;
            }
            x += cellWidth + gap;
        }
        if (runStart >= 0f) {
            drawHighlight(canvas, runStart, x - gap, top, lineHeight, cap.mFontSizePx);
        }
    }

    /** 单元格是否落在朗读高亮区间内 */
    private boolean isHighlighted(RubyLine.Unit unit) {
        return mHighlightStart >= 0 && unit.mPos >= mHighlightStart && unit.mPos < mHighlightEnd;
    }

    /** 画朗读高亮底色：圆角矩形覆盖一段连续单元格的拼音槽与汉字槽 */
    private void drawHighlight(Canvas canvas, float startX, float endX, float top, float lineHeight,
                               float fontSizePx) {
        if (endX <= startX) {
            return;
        }
        float pad = fontSizePx * HIGHLIGHT_PAD_RATIO;
        float radius = fontSizePx * HIGHLIGHT_RADIUS_RATIO;
        canvas.drawRoundRect(startX - pad, top + pad, endX + pad, top + lineHeight - pad,
                radius, radius, mHighlightPaint);
    }

    /** 标题行加粗；装了用户字库就基于它派生粗体，否则用系统粗体 */
    private Typeface typefaceOf(boolean isTitle) {
        if (mTypeface == null) {
            return isTitle ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        }
        return isTitle ? Typeface.create(mTypeface, Typeface.BOLD) : mTypeface;
    }

    /**
     * 书内目录页条目：整条左对齐单行文字 + 右箭头，底部一条细分隔线。
     * 一条目录被折成多行时，前面几行只画文字（无箭头、无分隔线），
     * 只有最后一行带箭头与分隔线 —— 否则一条目录会被画成好几条链接。
     */
    private void drawLinkLine(Canvas canvas, RubyLine line, float left, float avail, float top,
                              float lineHeight, LayoutEngine.Capacity cap) {
        mLinkPaint.setTextSize(cap.mFontSizePx);
        mLinkPaint.setTypeface(typefaceOf(false));
        mLinkPaint.getFontMetrics(mCharMetrics);
        StringBuilder label = new StringBuilder();
        for (RubyLine.Unit unit : line.mUnits) {
            label.append(unit.mText);
        }
        String text = label.toString();
        float maxTextWidth = line.mIsLinkTail
                ? Math.max(0f, avail - mLinkPaint.measureText(LINK_ARROW)) : avail;
        String shown = ellipsize(text, maxTextWidth);
        float baseline = top + lineHeight - mCharMetrics.descent;
        canvas.drawText(shown, left, baseline, mLinkPaint);
        if (!line.mIsLinkTail) {
            return;
        }
        float textWidth = mLinkPaint.measureText(shown);
        canvas.drawText(LINK_ARROW, left + textWidth, baseline, mLinkPaint);
        float lineY = top + lineHeight - 1f;
        canvas.drawLine(left, lineY, left + avail, lineY, mLinkPaint);
    }

    private String ellipsize(String text, float maxWidth) {
        if (maxWidth <= 0f || mLinkPaint.measureText(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        float limit = maxWidth - mLinkPaint.measureText(ellipsis);
        int end = text.length();
        while (end > 0 && mLinkPaint.measureText(text, 0, end) > limit) {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }

    /** 多音字拼音下画虚线，提示可点换读音 */
    private void drawMultiUnderline(Canvas canvas, String pinyin, float centerX, float pyBaseline) {
        float halfWidth = mPyPaint.measureText(pinyin) / 2f;
        float y = pyBaseline + mPyMetrics.descent + MULTI_LINE_OFFSET;
        float startX = centerX - halfWidth;
        float endX = centerX + halfWidth;
        float step = 4f;
        for (float px = startX; px < endX; px += step) {
            canvas.drawLine(px, y, Math.min(px + step / 2f, endX), y, mMultiPaint);
        }
    }

    private float calcGap(RubyLine line, float avail, float indentWidth, LayoutEngine.Capacity cap) {
        int gapCount = line.mUnits.size() - 1;
        if (!line.mIsJustify || gapCount <= 0) {
            return 0f;
        }
        float used = indentWidth;
        for (RubyLine.Unit unit : line.mUnits) {
            used += unit.mWidthEm * cap.mFontSizePx;
        }
        return avail > used ? (avail - used) / gapCount : 0f;
    }

    /** 命中的单元格字符偏移，未命中返回 -1 */
    public int hitTestCell(float touchX, float touchY) {
        if (mLines.isEmpty() || mCap == null) {
            return -1;
        }
        float left = getPaddingLeft();
        float avail = getWidth() - getPaddingRight() - left;
        float top = getPaddingTop();
        for (int i = 0; i < mLines.size(); i++) {
            RubyLine line = mLines.get(i);
            float lineHeight = line.mIsTitle ? mTitleLineHeightPx : mLineHeightPx;
            if (touchY >= top && touchY < top + lineHeight) {
                if (line.mLinkChapterIndex >= 0) {
                    return -1;
                }
                return hitInLine(line, touchX - left, avail);
            }
            top += lineHeight;
            // 段间距落在两行之间，点到这里不算任何一行
            if (line.mIsParaEnd && i < mLines.size() - 1) {
                top += mCap.mParaGapPx;
            }
        }
        return -1;
    }

    /** 命中书内目录页链接行的章下标，未命中返回 -1 */
    public int hitTestLink(float touchX, float touchY) {
        if (mLines.isEmpty() || mCap == null) {
            return -1;
        }
        float top = getPaddingTop();
        for (int i = 0; i < mLines.size(); i++) {
            RubyLine line = mLines.get(i);
            float lineHeight = line.mIsTitle ? mTitleLineHeightPx : mLineHeightPx;
            if (touchY >= top && touchY < top + lineHeight) {
                return line.mLinkChapterIndex;
            }
            top += lineHeight;
            if (line.mIsParaEnd && i < mLines.size() - 1) {
                top += mCap.mParaGapPx;
            }
        }
        return -1;
    }

    private int hitInLine(RubyLine line, float localX, float avail) {
        float indentWidth = line.mIndentEm * mFontSizePx;
        float gap = calcGap(line, avail, indentWidth, mCap);
        float x = indentWidth;
        for (RubyLine.Unit unit : line.mUnits) {
            float cellWidth = unit.mWidthEm * mFontSizePx;
            if (localX >= x && localX < x + cellWidth + gap) {
                return unit.mPos;
            }
            x += cellWidth + gap;
        }
        return -1;
    }

    /** 当前页渲染所需总高度：行高累加 + 段末行后的段间距 */
    public float measureContentHeight() {
        float total = 0;
        for (int i = 0; i < mLines.size(); i++) {
            RubyLine line = mLines.get(i);
            total += line.mIsTitle ? mTitleLineHeightPx : mLineHeightPx;
            if (line.mIsParaEnd && i < mLines.size() - 1 && mCap != null) {
                total += mCap.mParaGapPx;
            }
        }
        return total;
    }
}

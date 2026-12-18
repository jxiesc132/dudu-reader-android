package com.dudu.reader.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * 页脚电池图标：圆角外框 + 正极帽 + 框内电量数字（不带宽高百分号，免得和阅读进度混淆）。
 *
 * @author AI-Generated
 */
public class BatteryView extends View {

    /** 图标总宽（dp，含正极帽） */
    private static final int ICON_WIDTH_DP = 32;
    /** 图标总高（dp） */
    private static final int ICON_HEIGHT_DP = 17;
    /** 正极帽宽度（dp） */
    private static final int CAP_WIDTH_DP = 3;
    /** 正极帽高度占图标高度的比例 */
    private static final float CAP_HEIGHT_RATIO = 0.46f;
    /** 外框线宽（dp） */
    private static final float STROKE_DP = 1.2f;
    /** 外框圆角占图标高度的比例 */
    private static final float CORNER_RATIO = 0.2f;
    /** 电量填充色透明度 */
    private static final int FILL_ALPHA = 0x3A;
    /** 数字字号占图标高度的比例 */
    private static final float TEXT_RATIO = 0.68f;
    /** 数字与框内壁的间距（dp） */
    private static final float TEXT_PAD_DP = 1f;

    private final Paint mFramePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics mFontMetrics = new Paint.FontMetrics();
    private final RectF mBodyRect = new RectF();
    private final RectF mCapRect = new RectF();
    private final RectF mFillRect = new RectF();

    /** 电量百分比 0~100，-1 表示未知 */
    private int mLevel = -1;
    /** 图标与数字的颜色 */
    private int mColor = 0xFF8A8578;

    public BatteryView(Context context) {
        super(context);
        init();
    }

    public BatteryView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        mFramePaint.setStyle(Paint.Style.STROKE);
        mFramePaint.setStrokeWidth(STROKE_DP * getResources().getDisplayMetrics().density);
        mFillPaint.setStyle(Paint.Style.FILL);
        mTextPaint.setTextAlign(Paint.Align.CENTER);
        mTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
        mFramePaint.setColor(mColor);
        mTextPaint.setColor(mColor);
    }

    /** 设置电量百分比（0~100，传 -1 表示未知） */
    public void setLevel(int level) {
        int clamped = level < 0 ? -1 : Math.min(100, level);
        mLevel = clamped;
        setContentDescription(clamped < 0 ? "" : "电量 " + clamped + "%");
        invalidate();
    }

    /** 设置图标颜色 */
    public void setColor(int color) {
        mColor = color;
        mFramePaint.setColor(color);
        mTextPaint.setColor(color);
        mFillPaint.setColor((color & 0x00FFFFFF) | (FILL_ALPHA << 24));
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        float density = getResources().getDisplayMetrics().density;
        int wantW = Math.round(ICON_WIDTH_DP * density);
        int wantH = Math.round(ICON_HEIGHT_DP * density);
        setMeasuredDimension(resolveSize(wantW, widthSpec), resolveSize(wantH, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float width = getWidth();
        float height = getHeight();
        float stroke = STROKE_DP * density;
        float capW = CAP_WIDTH_DP * density;
        float bodyRight = width - capW;
        float corner = height * CORNER_RATIO;

        // 外框
        mFramePaint.setStrokeWidth(stroke);
        mBodyRect.set(stroke / 2f, stroke / 2f, bodyRight - stroke / 2f, height - stroke / 2f);
        canvas.drawRoundRect(mBodyRect, corner, corner, mFramePaint);

        // 正极帽
        float capH = height * CAP_HEIGHT_RATIO;
        float capTop = (height - capH) / 2f;
        mCapRect.set(bodyRight, capTop, width, capTop + capH);
        mFillPaint.setColor(mColor);
        canvas.drawRoundRect(mCapRect, stroke, stroke, mFillPaint);

        // 按电量从框内左侧向右填充
        float inset = stroke + density;
        mFillRect.set(mBodyRect.left + inset, mBodyRect.top + inset,
                mBodyRect.right - inset, mBodyRect.bottom - inset);
        if (mLevel > 0 && !mFillRect.isEmpty()) {
            float fillRight = mFillRect.left + mFillRect.width() * mLevel / 100f;
            canvas.save();
            canvas.clipRect(mFillRect.left, mFillRect.top, fillRight, mFillRect.bottom);
            mFillPaint.setColor((mColor & 0x00FFFFFF) | (FILL_ALPHA << 24));
            canvas.drawRoundRect(mFillRect, corner / 2f, corner / 2f, mFillPaint);
            canvas.restore();
        }

        // 框内电量数字
        String text = mLevel < 0 ? "--" : String.valueOf(mLevel);
        float textSize = height * TEXT_RATIO;
        mTextPaint.setTextSize(textSize);
        float avail = mBodyRect.width() - stroke - 2f * TEXT_PAD_DP * density;
        float textWidth = mTextPaint.measureText(text);
        if (textWidth > avail && textWidth > 0f) {
            mTextPaint.setTextSize(textSize * avail / textWidth);
        }
        mTextPaint.getFontMetrics(mFontMetrics);
        float centerX = (mBodyRect.left + mBodyRect.right) / 2f;
        float baseline = height / 2f - (mFontMetrics.ascent + mFontMetrics.descent) / 2f;
        canvas.drawText(text, centerX, baseline, mTextPaint);
    }
}

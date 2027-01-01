package com.dudu.reader.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/**
 * 「单行优先」的工具条：第 0 个子 View 是标题块，第 1 个子 View 是按钮排。
 * 宽度够时标题在左、按钮在右同一行；不够时（窄屏 / 大字号）自动折成上下两行，按钮均分整行。
 *
 * @author AI-Generated
 */
public class FlowBarLayout extends LinearLayout {

    /** 标题块最小宽度（dp），比这窄就折行 */
    private static final int MIN_TITLE_DP = FlowBarMath.MIN_TITLE_DP;
    /** 折行后按钮排与标题块的间距（dp） */
    private static final int ROW_GAP_DP = 6;

    /** 当前是不是单行；-1 表示还没量过 */
    private int mSingle = -1;

    public FlowBarLayout(Context context) {
        super(context);
    }

    public FlowBarLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (getChildCount() < 2 || width <= 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        View buttons = getChildAt(1);
        int available = width - getPaddingLeft() - getPaddingRight();
        // 按每个按钮的自然宽度（不看 weight）量出按钮排一行要占多宽，再决定要不要折行
        int rowWidth = naturalRowWidth(buttons, available);
        float density = getResources().getDisplayMetrics().density;
        boolean single = FlowBarMath.singleRow(available, rowWidth,
                Math.round(MIN_TITLE_DP * density));
        applyMode(single ? 1 : 0);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    /** 按钮排一行时的自然宽度：各子 View 按 wrap_content 量出来的宽度 + 左右 margin 之和 */
    private static int naturalRowWidth(View row, int available) {
        if (!(row instanceof ViewGroup)) {
            return row.getMeasuredWidth();
        }
        ViewGroup group = (ViewGroup) row;
        int total = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            child.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            total += child.getMeasuredWidth();
            if (child.getLayoutParams() instanceof MarginLayoutParams) {
                MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
                total += lp.leftMargin + lp.rightMargin;
            }
        }
        return total;
    }

    /** 切换单行 / 两行布局；只改 LayoutParams 字段（不调 setLayoutParams，免得量布局时反复 requestLayout） */
    private void applyMode(int single) {
        if (mSingle == single) {
            return;
        }
        mSingle = single;
        View title = getChildAt(0);
        View buttons = getChildAt(1);
        if (single == 1) {
            setOrientation(HORIZONTAL);
            LayoutParams titleLp = (LayoutParams) title.getLayoutParams();
            titleLp.width = 0;
            titleLp.weight = 1;
            titleLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            LayoutParams rowLp = (LayoutParams) buttons.getLayoutParams();
            rowLp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            rowLp.weight = 0;
            rowLp.topMargin = 0;
            setButtonWeights(buttons, false);
        } else {
            setOrientation(VERTICAL);
            LayoutParams titleLp = (LayoutParams) title.getLayoutParams();
            titleLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            titleLp.weight = 0;
            LayoutParams rowLp = (LayoutParams) buttons.getLayoutParams();
            rowLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            rowLp.weight = 0;
            rowLp.topMargin = Math.round(ROW_GAP_DP * getResources().getDisplayMetrics().density);
            setButtonWeights(buttons, true);
        }
    }

    /** 折行时按钮均分整行，单行时各按文字自然宽度 */
    private static void setButtonWeights(View row, boolean even) {
        if (!(row instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) row;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!(child.getLayoutParams() instanceof LayoutParams)) {
                continue;
            }
            LayoutParams lp = (LayoutParams) child.getLayoutParams();
            if (even) {
                lp.width = 0;
                lp.weight = 1;
            } else {
                lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                lp.weight = 0;
            }
        }
    }
}

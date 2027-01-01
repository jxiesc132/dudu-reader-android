package com.dudu.reader.ui;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.widget.Button;

import com.dudu.reader.data.Theme;
import com.google.android.material.button.MaterialButton;

/**
 * 把默认 Material 按钮刷成与当前主题协调的圆角胶囊按钮。
 *
 * @author AI-Generated
 */
public final class PillButton {

    /** 胶囊圆角，与设置面板里的选项胶囊一致 */
    private static final int RADIUS_DP = 18;
    /** 按钮左右内边距 */
    private static final int PAD_H_DP = 12;
    /** 按钮上下内边距 */
    private static final int PAD_V_DP = 6;
    /** 描边宽度（普通态） */
    private static final int STROKE_DP = 1;
    /** 描边宽度（强调态：选中 / 主操作） */
    private static final int ACCENT_STROKE_DP = 2;
    /** 不可用态透明度 */
    private static final float DISABLED_ALPHA = 0.45f;
    /** 文字字号 */
    private static final int TEXT_SP = 12;
    /** 顶栏小胶囊左右内边距 */
    private static final int COMPACT_PAD_H_DP = 10;
    /** 顶栏小胶囊上下内边距：只留一点点，整颗按钮不超过标题四个字的高度 */
    private static final int COMPACT_PAD_V_DP = 2;

    private PillButton() {
    }

    /**
     * 按主题配色刷一个胶囊按钮。v1.9.6 起所有按钮统一为「浅底 + 深色字 + 胶囊描边」，
     * 与顶栏按钮同一风格；isSolid（选中 / 主操作）只把描边换成强调色并加粗，不再用深底浅字。
     *
     * @param btn       目标按钮
     * @param palette   当前主题配色
     * @param isSolid   是否强调（选中或主操作）
     * @param isEnabled 是否可用
     */
    public static void style(Button btn, Theme.Palette palette, boolean isSolid, boolean isEnabled) {
        style(btn, palette, isSolid, isEnabled, 0);
    }

    /**
     * 同上，并指定最小高度（dp）。底部的「导入书籍」这种主操作按钮给足高度，
     * 墨水屏上按不准、小屏手机上也更好点；0 表示不限制，按文字自然高度。
     *
     * @param minHeightDp 最小高度（dp），0 表示不限制
     */
    public static void style(Button btn, Theme.Palette palette, boolean isSolid, boolean isEnabled,
                             int minHeightDp) {
        style(btn, palette, isSolid, isEnabled, minHeightDp, PAD_H_DP, PAD_V_DP, TEXT_SP);
    }

    /**
     * 顶栏小胶囊：比普通胶囊更扁，高度贴着「嘟嘟阅读」四个字的字高（约 19dp），
     * 放在标题右边不把顶栏撑高。
     *
     * @param btn       目标按钮
     * @param palette   当前主题配色
     * @param isSolid   是否强调（主操作；v1.9.6 起只换强调色描边，底色仍浅）
     * @param isEnabled 是否可用
     */
    public static void styleCompact(Button btn, Theme.Palette palette, boolean isSolid,
                                    boolean isEnabled) {
        style(btn, palette, isSolid, isEnabled, 0, COMPACT_PAD_H_DP, COMPACT_PAD_V_DP, TEXT_SP);
    }

    /**
     * 顶栏小胶囊，可单独指定上下内边距：「导入书籍」比「关于」稍大一点，
     * 但仍不超过标题四个字的高度。
     *
     * @param padVDp 上下内边距（dp）
     */
    public static void styleCompact(Button btn, Theme.Palette palette, boolean isSolid,
                                    boolean isEnabled, int padVDp) {
        style(btn, palette, isSolid, isEnabled, 0, COMPACT_PAD_H_DP, padVDp, TEXT_SP);
    }

    /**
     * 按主题配色刷胶囊按钮，内边距、字号、最小高度可调。
     */
    public static void style(Button btn, Theme.Palette palette, boolean isSolid, boolean isEnabled,
                             int minHeightDp, int padHDp, int padVDp, int textSp) {
        if (btn == null || palette == null) {
            return;
        }
        float density = btn.getResources().getDisplayMetrics().density;
        int radius = Math.round(RADIUS_DP * density);
        int padH = Math.round(padHDp * density);
        int padV = Math.round(padVDp * density);
        // 所有按钮统一「浅底 + 深色字」：强调态只把底色微微加深、描边换成强调色并加粗，
        // 文字永远是主题前景色，不再出现深底浅字
        int fill = Theme.mix(palette.mFg, palette.mBg, isSolid ? 0.10f : 0.05f);
        int textColor = palette.mFg;
        int strokeDp = isSolid ? ACCENT_STROKE_DP : STROKE_DP;
        int strokeColor = isSolid ? palette.mRuby : palette.mBorder;
        int strokeWidth = Math.max(1, Math.round(strokeDp * density));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        btn.setTextColor(textColor);
        btn.setAllCaps(false);
        if (btn instanceof MaterialButton) {
            MaterialButton material = (MaterialButton) btn;
            material.setCornerRadius(radius);
            material.setBackgroundTintList(ColorStateList.valueOf(fill));
            material.setStrokeWidth(strokeWidth);
            material.setStrokeColor(ColorStateList.valueOf(strokeColor));
            material.setRippleColor(ColorStateList.valueOf(Theme.mix(palette.mFg, palette.mBg, 0.2f)));
            material.setInsetTop(0);
            material.setInsetBottom(0);
            material.setElevation(0f);
            material.setStateListAnimator(null);
        } else {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(radius);
            bg.setColor(fill);
            bg.setStroke(strokeWidth, strokeColor);
            btn.setBackground(bg);
        }
        // 内边距放在 inset 归零之后设，免得被 MaterialButton 的 inset 调整覆盖
        btn.setPadding(padH, padV, padH, padV);
        btn.setMinWidth(0);
        btn.setMinHeight(0);
        btn.setMinimumWidth(0);
        btn.setMinimumHeight(0);
        if (minHeightDp > 0) {
            int minHeight = Math.round(minHeightDp * density);
            btn.setMinimumHeight(minHeight);
            btn.setMinHeight(minHeight);
        }
        btn.setEnabled(isEnabled);
        btn.setAlpha(isEnabled ? 1f : DISABLED_ALPHA);
    }
}

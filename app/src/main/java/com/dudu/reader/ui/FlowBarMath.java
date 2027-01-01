package com.dudu.reader.ui;

/**
 * 顶栏「单行优先」的排布计算（纯 Java，不依赖 Android，方便自检）。
 *
 * <p>顶栏一行里放「标题块 + 一排按钮」：标题块吃掉按钮以外的剩余宽度，按钮靠右。
 * 只有剩余宽度小于 {@link #MIN_TITLE_DP} 时才把按钮折到第二行。
 *
 * @author AI-Generated
 */
public final class FlowBarMath {

    /** 标题块至少要有这么宽才值得和按钮挤在同一行（dp） */
    public static final int MIN_TITLE_DP = 96;

    private FlowBarMath() {
    }

    /**
     * 一行放得下吗：留给标题的宽度（总宽 - 按钮排宽）≥ 最小标题宽。
     *
     * @param available  一行可用宽度（已扣掉左右内边距）
     * @param rowWidth   按钮排的自然宽度
     * @param minTitleWidth 最小标题宽
     */
    public static boolean singleRow(int available, int rowWidth, int minTitleWidth) {
        return available - rowWidth >= minTitleWidth;
    }

    /**
     * 单行时标题块拿到的宽度：总宽减去按钮排宽（不小于 0）。
     */
    public static int singleTitleWidth(int available, int rowWidth) {
        return Math.max(0, available - rowWidth);
    }
}

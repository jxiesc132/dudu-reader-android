package com.dudu.reader.ui;

/**
 * 翻页动画的几何与进度换算，逐条对应小程序 utils/theme.js。
 * 纯 Java，不依赖 Android，可放进本地自检做数值差分。
 *
 * 三档动画：
 *   slide —— 整页水平平移：当前页移出，目标页从另一侧平移进来；
 *   curl  —— 纯 2D 仿真翻页：一条弯曲折线从页边扫到另一边，
 *            折线一侧是还没翻走的纸，另一侧是翻到背面的那一段（镜像 + 折痕明暗 + 投影）；
 *   none  —— 无动画：直接换页，不经过本类几何。
 *
 * @author AI-Generated
 */
public final class PageFlip {

    public static final String DIR_NEXT = "next";
    public static final String DIR_PREV = "prev";
    public static final String ANIM_SLIDE = "slide";
    public static final String ANIM_CURL = "curl";
    public static final String ANIM_NONE = "none";

    /** 点击翻页整段时长（平移） */
    public static final int TAP_TURN_MS = 520;
    /** 点击翻页整段时长（仿真） */
    public static final int TAP_CURL_MS = 620;
    /** 跟手松手后补到终点的时长 */
    public static final int SETTLE_TURN_MS = 320;
    /** 跟手松手不足阈值时回弹的时长 */
    public static final int CANCEL_TURN_MS = 260;
    /** 字号达到该档（rpx）后自动关掉动画：超大字号下一页只有两三行，平移反而突兀 */
    public static final int ANIM_DEGRADE_FONT = 180;

    /** 跟手起手阈值：位移超过它才进入跟手，避免点按手抖触发 */
    public static final float DRAG_START_PX = 4f;
    /** 有效位移 / 页宽 达到此比例 → 整整一屏 */
    public static final float DRAG_FULL_RATIO = 0.6f;
    /** 松手时已平移过该比例即完成翻页，否则回弹 */
    public static final float DRAG_COMMIT_RATIO = 0.22f;
    /** 快速轻扫的最小位移 */
    public static final float FLICK_MIN_DX = 30f;
    /** 轻扫速度阈值（px/ms） */
    public static final float FLICK_SPEED = 0.3f;

    /** 翻背最大宽度（占页宽），折线在正中时最宽 */
    public static final float CURL_FOLD_RATIO = 0.34f;
    /** 折线倾斜：上下端水平落差（占页宽） */
    public static final float CURL_TILT_RATIO = 0.022f;
    /** 折线弧度：手指高度处的鼓包（占页宽） */
    public static final float CURL_BEND_RATIO = 0.028f;
    /** 曲线采样段数 */
    public static final int CURL_POINTS = 10;
    /** 翻背横向压扁系数：弧顶纸面透视缩短 */
    public static final float CURL_FLAP_SCALE = 0.75f;
    /** 翻背压过折线的一丁点，吃掉亚像素白缝 */
    public static final float CURL_SEAM_OVERLAP = 0.004f;
    /** 折痕投在露出页上的阴影宽度（占页宽） */
    public static final float CURL_SHADOW_RATIO = 0.055f;

    private PageFlip() {
    }

    public static float clamp01(float value) {
        if (!(value > 0f)) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }

    /** 翻页方向符号：往后翻当前页向左走（负），往前翻当前页向右走（正） */
    public static float turnDirSign(String dir) {
        return DIR_PREV.equals(dir) ? 1f : -1f;
    }

    /** 上层「当前页」的平移量（百分比，相对页宽） */
    public static float slideSheetX(String dir, float progress) {
        return turnDirSign(dir) * 100f * clamp01(progress);
    }

    /** 下层「目标页」的平移量（百分比，相对页宽） */
    public static float slideUnderX(String dir, float progress) {
        return turnDirSign(dir) * -100f * (1f - clamp01(progress));
    }

    /** 折线基准位置（占页宽）：next 从右缘扫到左缘，prev 从左缘扫回右缘 */
    public static float curlFoldBase(String dir, float progress) {
        float p = clamp01(progress);
        return DIR_PREV.equals(dir) ? p : 1f - p;
    }

    /** 折线的倾斜 / 弧度随进度淡入淡出，起手和收尾都归零 */
    public static float curlEdgeFade(float progress) {
        float p = clamp01(progress);
        if (p <= 0f || p >= 1f) {
            return 0f;
        }
        return (float) Math.pow(Math.sin(Math.PI * p), 0.7);
    }

    /** 折线形状参数：倾斜、弧度、鼓包中心（手指高度） */
    public static class Shape {
        public final float mTilt;
        public final float mBend;
        public final float mCenter;

        Shape(float tilt, float bend, float center) {
            mTilt = tilt;
            mBend = bend;
            mCenter = center;
        }
    }

    public static Shape curlFoldShape(float progress, float fingerFrac) {
        float fade = curlEdgeFade(progress);
        float c = fingerFrac >= 0f && fingerFrac <= 1f ? fingerFrac : 0.5f;
        return new Shape(CURL_TILT_RATIO * fade, CURL_BEND_RATIO * fade, c);
    }

    /** 折线在高度 t（0=顶，1=底）处的 x（占页宽） */
    public static float curlFoldAt(float fold, float t, Shape shape) {
        float tilt = shape.mTilt * (0.5f - t) * 2f;
        float k = (t - shape.mCenter) / 0.42f;
        float bend = shape.mBend * (float) Math.exp(-k * k);
        return fold + tilt + bend;
    }

    /** 翻背在高度 t 处的基准带宽：折线越靠页面中间越宽，贴到页边时收成 0 */
    public static float curlFlapBase(String dir, float progress) {
        float fold = curlFoldBase(dir, progress);
        return Math.min(fold, 1f - fold) * 2f * CURL_FOLD_RATIO;
    }

    /** 翻背在高度 t 处的实际带宽：近等宽柱状带，手指那一带略鼓 */
    public static float curlFlapWidthAt(float base, float t, Shape shape) {
        float k = (t - shape.mCenter) / 0.58f;
        float bell = (float) Math.exp(-k * k);
        return base * (0.82f + 0.18f * bell);
    }

    /** 翻背镜像变换的横向位移（占页宽）：取实测折线位置，接缝才不错位 */
    public static float curlFlapShift(String dir, float progress, Shape shape) {
        float fold = curlFoldBase(dir, progress);
        return curlFoldAt(fold, shape.mCenter, shape) * (1f + CURL_FLAP_SCALE);
    }

    /** 屏幕 x → 翻背本地 x */
    public static float flapLocalX(float shift, float screenX) {
        return (shift - screenX) / CURL_FLAP_SCALE;
    }

    /** 沿翻页方向的有效位移（px）：next 左滑为正，prev 右滑为正 */
    public static float effectiveDxFor(String dir, float dx) {
        return DIR_NEXT.equals(dir) ? -dx : dx;
    }

    /** 有效位移 → 0~1 的翻页进度 */
    public static float dragProgress(float effectiveDx, float width) {
        float full = (width > 0f ? width : 375f) * DRAG_FULL_RATIO;
        return Math.min(1f, Math.max(0f, effectiveDx / full));
    }

    /** 松手是否完成翻页：平移过阈值，或是一次够快的轻扫 */
    public static boolean shouldCommitTurn(float progress, float absDx, float elapsedMs) {
        if (progress >= DRAG_COMMIT_RATIO) {
            return true;
        }
        return absDx >= FLICK_MIN_DX && elapsedMs > 0f && absDx / elapsedMs >= FLICK_SPEED;
    }

    /**
     * 实际生效的动画档位。
     * 超大字号下一页只有两三行，平移时两页并排会挤掉阅读空间，这里自动降级为无动画。
     */
    public static String effectiveAnim(String key, int fontSizeRpx) {
        String want = key == null || key.isEmpty() ? ANIM_SLIDE : key;
        if (!ANIM_SLIDE.equals(want) && !ANIM_CURL.equals(want) && !ANIM_NONE.equals(want)) {
            want = ANIM_SLIDE;
        }
        if (fontSizeRpx >= ANIM_DEGRADE_FONT && !ANIM_NONE.equals(want)) {
            return ANIM_NONE;
        }
        return want;
    }

    /** 归一化翻页方式：tap 点击+滑动 / swipe 仅滑动 / taponly 仅点击，未知值回落 tap */
    public static String normalizeTurnMode(String mode) {
        if ("swipe".equals(mode) || "taponly".equals(mode)) {
            return mode;
        }
        return "tap";
    }

    /** 当前翻页方式下点屏幕左右两侧是否翻页（仅滑动档不翻） */
    public static boolean isTapTurn(String mode) {
        return !"swipe".equals(normalizeTurnMode(mode));
    }

    /** 当前翻页方式下左右滑动是否翻页（仅点击档不翻） */
    public static boolean isSwipeTurn(String mode) {
        return !"taponly".equals(normalizeTurnMode(mode));
    }

    /** 屏幕横向三等分：x 在中间 1/3 返回 true（呼出顶栏 / 设置，不翻页） */
    public static boolean isCenterZone(float x, float width) {
        if (width <= 0f) {
            return true;
        }
        return x >= width / 3f && x <= width * 2f / 3f;
    }

    /** 点屏幕左 1/3 上一页、右 1/3 下一页 */
    public static String tapDir(float x, float width) {
        return x < width / 3f ? DIR_PREV : DIR_NEXT;
    }

    /** 滑动方向：默认右→左下一页、左→右上一页；isReverse 时整体反转 */
    public static String swipeDir(float dx, boolean isReverse) {
        boolean isForward = dx < 0f;
        boolean isNext = isReverse ? !isForward : isForward;
        return isNext ? DIR_NEXT : DIR_PREV;
    }

    /** 滑动反向时的动画方向：手指往哪边划，纸页就往哪边走 */
    public static String visualDir(String dir, boolean isReverse) {
        if (!isReverse) {
            return dir;
        }
        return DIR_NEXT.equals(dir) ? DIR_PREV : DIR_NEXT;
    }
}

package com.dudu.reader.ui;

/**
 * PDF 页视图的缩放 / 平移几何：纯 Java，不依赖 Android，可放进 tools/check.sh 做自检。
 *
 * <p>状态只有三个数：放大倍数 zoom、视图中心落在页面里的归一化位置 (centerU, centerV)。
 * 用归一化坐标（0~1，相对位图宽高）而不是像素，是因为换页时位图尺寸会变
 * （例如《印度对华战争》第 0/1 页 832×1192，其余页 736×1142），
 * 用像素存位置翻页就会错位，用归一化坐标才能「翻到下一页还看同一块」。</p>
 *
 * <p>「适配屏幕」按内容框 frame（页面里有字的那块，归一化）算：zoom = 1 时内容框正好放进视图。</p>
 *
 * @author AI-Generated
 */
public final class PdfViewGeometry {

    /** 最大放大倍数（相对适配） */
    public static final float MAX_ZOOM = 4.0f;
    /** 最小缩小倍数（相对适配）：双指还能把页面缩到适配的 0.4 倍（整页模式下就是缩小页面） */
    public static final float MIN_ZOOM = 0.4f;
    /** 与 1 相差不超过它算「正好适配」：回弹回 1，翻页回到框中心 */
    public static final float ZOOM_EPS = 0.02f;
    /** 内容框至少要有这么大，否则当无效退回整页 */
    public static final float MIN_FRAME = 0.05f;

    private float mZoom = 1f;
    private float mCenterU = 0.5f;
    private float mCenterV = 0.5f;
    private final float[] mFrame = {0f, 0f, 1f, 1f};

    public float zoom() {
        return mZoom;
    }

    public float centerU() {
        return mCenterU;
    }

    public float centerV() {
        return mCenterV;
    }

    public float frameL() {
        return mFrame[0];
    }

    public float frameT() {
        return mFrame[1];
    }

    public float frameR() {
        return mFrame[2];
    }

    public float frameB() {
        return mFrame[3];
    }

    /**
     * 是否偏离适配大小（放大或缩小都算）：偏离时单指拖动画面，翻页保持当前比例与位置；
     * 正好适配（|zoom-1| ≤ ZOOM_EPS）时翻页回到框中心。
     */
    public boolean isZoomed() {
        return Math.abs(mZoom - 1f) > ZOOM_EPS;
    }

    /** 设置内容框（归一化）；无效则退回整页。正好适配时重新居中到内容框中心 */
    public void setFrame(float l, float t, float r, float b) {
        if (r - l < MIN_FRAME || b - t < MIN_FRAME) {
            mFrame[0] = 0f;
            mFrame[1] = 0f;
            mFrame[2] = 1f;
            mFrame[3] = 1f;
        } else {
            mFrame[0] = clamp01(l);
            mFrame[1] = clamp01(t);
            mFrame[2] = clamp01(r);
            mFrame[3] = clamp01(b);
        }
        if (!isZoomed()) {
            mZoom = 1f;
            centerOnFrame();
        }
    }

    /** 换页 / 换位图：保留 zoom 与归一化中心；正好适配就回到内容框居中 */
    public void onBitmapChanged() {
        if (!isZoomed()) {
            mZoom = 1f;
            centerOnFrame();
        }
    }

    /**
     * 切换版面（去留白 ↔ 整页）：换框并复位，回到新框的适配大小。
     * 光调 {@link #setFrame} 在放大状态下会保留旧位置，切版式必须显式复位。
     */
    public void setFrameAndReset(float l, float t, float r, float b) {
        setFrame(l, t, r, b);
        reset();
    }

    /** 复位：回到内容框适配 */
    public void reset() {
        mZoom = 1f;
        centerOnFrame();
    }

    /** 内容框适配的基准缩放（位图 px → 视图 px） */
    public float baseScale(int viewW, int viewH, int bmpW, int bmpH) {
        if (viewW <= 0 || viewH <= 0 || bmpW <= 0 || bmpH <= 0) {
            return 1f;
        }
        float cw = bmpW * (mFrame[2] - mFrame[0]);
        float ch = bmpH * (mFrame[3] - mFrame[1]);
        if (cw <= 0f || ch <= 0f) {
            return 1f;
        }
        return Math.min(viewW / cw, viewH / ch);
    }

    /** 画面在视图里的尺寸：{dw, dh} */
    public float[] displaySize(int viewW, int viewH, int bmpW, int bmpH) {
        float s = baseScale(viewW, viewH, bmpW, bmpH) * mZoom;
        return new float[]{bmpW * s, bmpH * s};
    }

    /** 画面左上角在视图里的坐标：{left, top}（dw、dh 见 displaySize） */
    public float[] displayOrigin(int viewW, int viewH, int bmpW, int bmpH) {
        float[] size = displaySize(viewW, viewH, bmpW, bmpH);
        return new float[]{viewW / 2f - mCenterU * size[0], viewH / 2f - mCenterV * size[1]};
    }

    /**
     * 在焦点 (fx, fy) 处把缩放调到 zoom，保持焦点下的画面不动。
     * zoom 范围 [MIN_ZOOM, MAX_ZOOM]：能放大到 4 倍，也能缩小到适配的 0.4 倍。
     * viewW/viewH 是视图尺寸，bmpW/bmpH 是当前位图尺寸。
     */
    public void setZoomAt(float zoom, float fx, float fy,
                          int viewW, int viewH, int bmpW, int bmpH) {
        if (viewW <= 0 || viewH <= 0 || bmpW <= 0 || bmpH <= 0) {
            return;
        }
        float next = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        if (next == mZoom) {
            return;
        }
        float[] size = displaySize(viewW, viewH, bmpW, bmpH);
        float cx = viewW / 2f;
        float cy = viewH / 2f;
        // 焦点下的页面归一化点，缩放前后保持同一个点
        float u = mCenterU + (fx - cx) / size[0];
        float v = mCenterV + (fy - cy) / size[1];
        mZoom = next;
        float[] ns = displaySize(viewW, viewH, bmpW, bmpH);
        mCenterU = u - (fx - cx) / ns[0];
        mCenterV = v - (fy - cy) / ns[1];
        clamp(viewW, viewH, bmpW, bmpH);
    }

    /** 单指拖动 (dx, dy) 像素：手指往右 → 画面往右 → 视图中心在页面里往左挪 */
    public void panBy(float dx, float dy, int viewW, int viewH, int bmpW, int bmpH) {
        if (viewW <= 0 || viewH <= 0 || bmpW <= 0 || bmpH <= 0) {
            return;
        }
        float[] size = displaySize(viewW, viewH, bmpW, bmpH);
        if (size[0] <= 0f || size[1] <= 0f) {
            return;
        }
        mCenterU -= dx / size[0];
        mCenterV -= dy / size[1];
        clamp(viewW, viewH, bmpW, bmpH);
    }

    /** 限制中心点：画面边缘不能拖进视图内部；画面比视图小时居中 */
    public void clamp(int viewW, int viewH, int bmpW, int bmpH) {
        if (viewW <= 0 || viewH <= 0 || bmpW <= 0 || bmpH <= 0) {
            return;
        }
        float[] size = displaySize(viewW, viewH, bmpW, bmpH);
        if (size[0] <= 0f || size[1] <= 0f) {
            return;
        }
        float halfU = viewW / (2f * size[0]);
        float halfV = viewH / (2f * size[1]);
        mCenterU = halfU >= 0.5f ? 0.5f : Math.max(halfU, Math.min(1f - halfU, mCenterU));
        mCenterV = halfV >= 0.5f ? 0.5f : Math.max(halfV, Math.min(1f - halfV, mCenterV));
    }

    /** 松手回弹：接近适配大小（|zoom-1| ≤ ZOOM_EPS）就吸附回 1 并回到内容框居中；明显放大 / 缩小则保持 */
    public void settle(int viewW, int viewH, int bmpW, int bmpH) {
        if (!isZoomed()) {
            mZoom = 1f;
            centerOnFrame();
            clamp(viewW, viewH, bmpW, bmpH);
        }
    }

    private void centerOnFrame() {
        mCenterU = (mFrame[0] + mFrame[2]) / 2f;
        mCenterV = (mFrame[1] + mFrame[3]) / 2f;
    }

    private static float clamp01(float v) {
        if (!(v > 0f)) {
            return 0f;
        }
        return v > 1f ? 1f : v;
    }
}

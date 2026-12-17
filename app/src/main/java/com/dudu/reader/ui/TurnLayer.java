package com.dudu.reader.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/**
 * 翻页动画的绘制层。
 *
 * 起手时把「被翻动的那一页」与「垫在下面的那一页」各渲成一张位图，
 * 之后每帧只做 drawBitmap + clipPath，翻页过程不再重排文字。
 *
 * 两套几何都来自 {@link PageFlip}（与小程序 utils/theme.js 同一套公式）：
 *   slide —— 两层互补平移，手滑多远新页就露出多少；
 *   curl  —— 折线裁纸页 + 镜像压扁的翻背 + 折痕投影。
 *
 * @author AI-Generated
 */
class TurnLayer {

    private static final int STEPS = PageFlip.CURL_POINTS;
    /** 折痕侧最暗 rgba(0,0,0,0.44) */
    private static final int SHADE_FOLD = 0x70000000;
    /** 弧顶提亮 rgba(255,255,255,0.22) */
    private static final int SHADE_LIGHT = 0x38FFFFFF;
    /** 外缘再压暗 rgba(0,0,0,0.30) */
    private static final int SHADE_EDGE = 0x4D000000;
    /** 折痕投在露出页上的影子 rgba(0,0,0,0.40) */
    private static final int SHADOW_COLOR = 0x66000000;

    /** 翻卷档要把纸页压扁到 0.75 倍，必须开 filterBitmap 才不会有锯齿 */
    private final Paint mBitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mClipPath = new Path();
    private final Path mFlapPath = new Path();
    private final Path mShadowPath = new Path();

    private Bitmap mSheet;
    private Bitmap mUnder;
    private String mDir = PageFlip.DIR_NEXT;
    private String mAnim = PageFlip.ANIM_SLIDE;
    private float mProgress;
    private float mFingerFrac = 0.5f;
    private int mWidth;
    private int mHeight;
    /** 是否正在翻页。位图会留着重用，所以不能拿「有没有位图」当判据 */
    private boolean mIsTurning;

    /**
     * 取一张可复用的位图。翻页是高频动作，每次翻页都新建两张 1080×1800 的位图
     * 就是 15MB 的瞬时垃圾，GC 一抖就掉帧，所以按尺寸留一份反复用。
     */
    Bitmap bitmapFor(boolean isSheet, int width, int height) {
        Bitmap cached = isSheet ? mSheet : mUnder;
        if (cached != null && cached.getWidth() == width && cached.getHeight() == height
                && !cached.isRecycled()) {
            return cached;
        }
        if (cached != null && !cached.isRecycled()) {
            cached.recycle();
        }
        Bitmap fresh = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        if (isSheet) {
            mSheet = fresh;
        } else {
            mUnder = fresh;
        }
        return fresh;
    }

    /** 起手：两张位图已由调用方画好 */
    void begin(int width, int height, String dir, String anim) {
        mWidth = width;
        mHeight = height;
        mDir = dir;
        mAnim = anim;
        mProgress = 0f;
        mIsTurning = true;
    }

    boolean isActive() {
        return mIsTurning && mSheet != null && mUnder != null && mWidth > 0 && mHeight > 0;
    }

    void setProgress(float progress) {
        mProgress = PageFlip.clamp01(progress);
    }

    /** 手指在页面上的高度比例，决定折线鼓包落在哪儿 */
    void setFingerFrac(float fingerFrac) {
        mFingerFrac = fingerFrac >= 0f && fingerFrac <= 1f ? fingerFrac : 0.5f;
    }

    /** 收手：只把状态复位，位图留着下次复用 */
    void clear() {
        mIsTurning = false;
        mProgress = 0f;
    }

    /** 页面销毁时真正放掉位图 */
    void release() {
        mIsTurning = false;
        if (mSheet != null) {
            mSheet.recycle();
            mSheet = null;
        }
        if (mUnder != null) {
            mUnder.recycle();
            mUnder = null;
        }
        mProgress = 0f;
        mWidth = 0;
        mHeight = 0;
    }

    void draw(Canvas canvas) {
        if (!isActive()) {
            return;
        }
        if (PageFlip.ANIM_CURL.equals(mAnim)) {
            drawCurl(canvas);
        } else {
            drawSlide(canvas);
        }
    }

    /** 平推：两层 translate，百分比相对页宽 */
    private void drawSlide(Canvas canvas) {
        float sheetX = PageFlip.slideSheetX(mDir, mProgress) * mWidth / 100f;
        float underX = PageFlip.slideUnderX(mDir, mProgress) * mWidth / 100f;
        canvas.save();
        canvas.translate(underX, 0f);
        canvas.drawBitmap(mUnder, 0f, 0f, mBitmapPaint);
        canvas.restore();
        canvas.save();
        canvas.translate(sheetX, 0f);
        canvas.drawBitmap(mSheet, 0f, 0f, mBitmapPaint);
        canvas.restore();
    }

    /**
     * 翻卷：
     *   往后翻 —— 垫底的是下一页，当前页（被掀走的那张）裁到折线左边，翻背是当前页的镜像；
     *   往前翻 —— 垫底的是前一页，当前页裁到折线右边（左边已被前页盖住），翻背是前一页的镜像。
     * 两种方向都再叠一道折痕投影。
     */
    private void drawCurl(Canvas canvas) {
        PageFlip.Shape shape = PageFlip.curlFoldShape(mProgress, mFingerFrac);
        float foldBase = PageFlip.curlFoldBase(mDir, mProgress);
        boolean isPrev = PageFlip.DIR_PREV.equals(mDir);

        canvas.drawBitmap(mUnder, 0f, 0f, mBitmapPaint);

        // 往前翻时当前页只留折线右边那块，左边留给翻回来的前一页
        buildSideClip(isPrev, foldBase, shape);
        canvas.save();
        canvas.clipPath(mClipPath);
        canvas.drawBitmap(mSheet, 0f, 0f, mBitmapPaint);
        canvas.restore();

        drawFoldShadow(canvas, foldBase, shape);

        // 翻背画的是「正在被翻动的那一页」：往后翻是当前页，往前翻是翻回来的前一页
        drawFlap(canvas, foldBase, shape, isPrev ? mUnder : mSheet);
    }

    /** 折线左边（isRight=false）或右边（isRight=true）那块纸页的裁切多边形 */
    private void buildSideClip(boolean isRight, float foldBase, PageFlip.Shape shape) {
        float w = mWidth;
        float h = mHeight;
        mClipPath.reset();
        mClipPath.moveTo(isRight ? w : 0f, 0f);
        for (int i = 0; i <= STEPS; i++) {
            float t = i / (float) STEPS;
            mClipPath.lineTo(PageFlip.curlFoldAt(foldBase, t, shape) * w, t * h);
        }
        mClipPath.lineTo(isRight ? w : 0f, h);
        mClipPath.close();
    }

    /** 折痕投在露出页上的影子：从折线向右由浓到淡 */
    private void drawFoldShadow(Canvas canvas, float foldBase, PageFlip.Shape shape) {
        float shadowWidth = PageFlip.CURL_SHADOW_RATIO * mWidth;
        if (shadowWidth <= 0f) {
            return;
        }
        float w = mWidth;
        float h = mHeight;
        mShadowPath.reset();
        mShadowPath.moveTo(PageFlip.curlFoldAt(foldBase, 0f, shape) * w, 0f);
        for (int i = 1; i <= STEPS; i++) {
            float t = i / (float) STEPS;
            mShadowPath.lineTo(PageFlip.curlFoldAt(foldBase, t, shape) * w, t * h);
        }
        for (int i = STEPS; i >= 0; i--) {
            float t = i / (float) STEPS;
            mShadowPath.lineTo(PageFlip.curlFoldAt(foldBase, t, shape) * w + shadowWidth, t * h);
        }
        mShadowPath.close();
        float centerX = PageFlip.curlFoldAt(foldBase, 0.5f, shape) * w;
        mShadowPaint.setShader(new LinearGradient(centerX, 0f, centerX + shadowWidth, 0f,
                SHADOW_COLOR, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawPath(mShadowPath, mShadowPaint);
        mShadowPaint.setShader(null);
    }

    /**
     * 翻背：把被翻动的那一页镜像过来，裁成折线旁的一条柱状纸带。
     * 屏幕坐标与本地坐标的关系是 x_screen = shift − s·x_local，
     * 所以先 translate 再 scaleX(-s)，裁切多边形按本地坐标算。
     */
    private void drawFlap(Canvas canvas, float foldBase, PageFlip.Shape shape, Bitmap source) {
        float base = PageFlip.curlFlapBase(mDir, mProgress);
        if (base <= 0.0001f) {
            return;
        }
        float shift = PageFlip.curlFlapShift(mDir, mProgress, shape);
        float w = mWidth;
        float h = mHeight;

        mFlapPath.reset();
        for (int i = 0; i <= STEPS; i++) {
            float t = i / (float) STEPS;
            float screenX = PageFlip.curlFoldAt(foldBase, t, shape) + PageFlip.CURL_SEAM_OVERLAP;
            float localX = PageFlip.flapLocalX(shift, screenX) * w;
            if (i == 0) {
                mFlapPath.moveTo(localX, 0f);
            } else {
                mFlapPath.lineTo(localX, t * h);
            }
        }
        for (int i = STEPS; i >= 0; i--) {
            float t = i / (float) STEPS;
            float screenX = PageFlip.curlFoldAt(foldBase, t, shape)
                    - PageFlip.curlFlapWidthAt(base, t, shape);
            mFlapPath.lineTo(PageFlip.flapLocalX(shift, screenX) * w, t * h);
        }
        mFlapPath.close();

        canvas.save();
        canvas.translate(shift * w, 0f);
        canvas.scale(-PageFlip.CURL_FLAP_SCALE, 1f, 0f, 0f);
        canvas.clipPath(mFlapPath);
        canvas.drawBitmap(source, 0f, 0f, mBitmapPaint);
        drawFlapShade(canvas, base, shift, foldBase, shape);
        canvas.restore();
    }

    /** 翻背上的三段明暗：折痕最暗 → 弧顶提亮 → 外缘压暗，位置随折线扫动 */
    private void drawFlapShade(Canvas canvas, float base, float shift,
                               float foldBase, PageFlip.Shape shape) {
        float lo = 1f;
        float hi = 0f;
        for (int i = 0; i <= STEPS; i++) {
            float t = i / (float) STEPS;
            float local = PageFlip.flapLocalX(shift, PageFlip.curlFoldAt(foldBase, t, shape));
            lo = Math.min(lo, local);
            hi = Math.max(hi, local);
        }
        float localWidth = PageFlip.curlFlapWidthAt(base, shape.mCenter, shape)
                / PageFlip.CURL_FLAP_SCALE;
        float from = Math.max(0f, Math.min(1f, lo));
        float end = Math.max(0f, Math.min(1f, hi + localWidth));
        if (end - from < 0.002f) {
            return;
        }
        float mid = from + (end - from) * 0.42f;
        float[] positions = {0f, from, mid, end, 1f};
        int[] colors = {SHADE_FOLD, SHADE_FOLD, SHADE_LIGHT, SHADE_EDGE, SHADE_EDGE};
        mShadePaint.setShader(new LinearGradient(0f, 0f, mWidth, 0f, colors, positions,
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, mWidth, mHeight, mShadePaint);
        mShadePaint.setShader(null);
    }
}

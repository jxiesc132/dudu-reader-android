package com.dudu.reader.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * PDF 整页位图视图：把一页的位图按「适配屏幕」等比缩放居中画出来。
 * 支持双指放大、放大后拖动、双击复位；点击（不拖动不缩放）交给外部处理翻页/呼出工具栏。
 *
 * 只持有一张位图（当前页），不缓存历史页，内存占用恒定。
 *
 * @author AI-Generated
 */
public class PdfPageView extends View {

    /** 缩放回弹动画时长 */
    private static final long ZOOM_ANIM_MS = 160;
    /** 最大放大倍数（相对适配屏幕） */
    private static final float MAX_ZOOM = 4.0f;

    private Bitmap mBitmap;
    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Matrix mMatrix = new Matrix();
    private final RectF mDst = new RectF();

    /** 当前相对「适配屏幕」的缩放倍数：1 = 整页适配 */
    private float mZoom = 1f;
    /** 放大后的平移量（像素） */
    private float mTx;
    private float mTy;
    /** 适配屏幕时的基准缩放（位图 → 视图） */
    private float mBaseScale = 1f;

    private GestureDetector mGesture;
    private ScaleGestureDetector mScale;
    private OnTapListener mTapListener;

    /** 单击/双击回调 */
    public interface OnTapListener {
        void onTap(float x, float y);

        void onDoubleTap(float x, float y);
    }

    public PdfPageView(Context context) {
        super(context);
        init();
    }

    public PdfPageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setFocusable(true);
        mGesture = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (mTapListener != null) {
                    mTapListener.onTap(e.getX(), e.getY());
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (mTapListener != null) {
                    mTapListener.onDoubleTap(e.getX(), e.getY());
                }
                return true;
            }
        });
        mScale = new ScaleGestureDetector(getContext(),
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        float factor = detector.getScaleFactor();
                        setZoom(mZoom * factor, detector.getFocusX(), detector.getFocusY());
                        return true;
                    }
                });
    }

    public void setOnTapListener(OnTapListener listener) {
        mTapListener = listener;
    }

    /** 换页：给新位图并复位缩放/平移 */
    public void setBitmap(Bitmap bitmap) {
        if (mBitmap != null && mBitmap != bitmap) {
            mBitmap.recycle();
        }
        mBitmap = bitmap;
        mZoom = 1f;
        mTx = 0f;
        mTy = 0f;
        recomputeBaseScale();
        invalidate();
    }

    /** 当前是否处于放大状态（放大时滑动拖动画面而不是翻页） */
    public boolean isZoomed() {
        return mZoom > 1.02f;
    }

    /** 复位缩放 */
    public void resetZoom() {
        mZoom = 1f;
        mTx = 0f;
        mTy = 0f;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        recomputeBaseScale();
    }

    private void recomputeBaseScale() {
        if (mBitmap == null || getWidth() <= 0 || getHeight() <= 0) {
            mBaseScale = 1f;
            return;
        }
        float sx = (float) getWidth() / mBitmap.getWidth();
        float sy = (float) getHeight() / mBitmap.getHeight();
        mBaseScale = Math.min(sx, sy);
        clampTranslation();
    }

    /** 在焦点 (fx, fy) 处把缩放调到 zoom，并保持焦点下的画面不动 */
    private void setZoom(float zoom, float fx, float fy) {
        if (mBitmap == null) {
            return;
        }
        float next = Math.max(1f, Math.min(MAX_ZOOM, zoom));
        if (next == mZoom) {
            return;
        }
        // 焦点处相对位图中心的偏移，按缩放差补偿平移
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float ratio = next / mZoom;
        mTx = (fx - cx) - (fx - cx - mTx) * ratio;
        mTy = (fy - cy) - (fy - cy - mTy) * ratio;
        mZoom = next;
        clampTranslation();
        invalidate();
    }

    /** 限制平移量：放大后画面边缘不能拖进视图内部 */
    private void clampTranslation() {
        if (mBitmap == null || getWidth() <= 0) {
            return;
        }
        float dw = mBitmap.getWidth() * mBaseScale * mZoom;
        float dh = mBitmap.getHeight() * mBaseScale * mZoom;
        float maxTx = Math.max(0f, (dw - getWidth()) / 2f);
        float maxTy = Math.max(0f, (dh - getHeight()) / 2f);
        if (mTx > maxTx) {
            mTx = maxTx;
        }
        if (mTx < -maxTx) {
            mTx = -maxTx;
        }
        if (mTy > maxTy) {
            mTy = maxTy;
        }
        if (mTy < -maxTy) {
            mTy = -maxTy;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mBitmap == null || mBitmap.isRecycled()) {
            return;
        }
        float dw = mBitmap.getWidth() * mBaseScale * mZoom;
        float dh = mBitmap.getHeight() * mBaseScale * mZoom;
        float left = (getWidth() - dw) / 2f + mTx;
        float top = (getHeight() - dh) / 2f + mTy;
        mDst.set(left, top, left + dw, top + dh);
        canvas.drawBitmap(mBitmap, null, mDst, mPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        mScale.onTouchEvent(event);
        // 缩放中不触发点击
        if (!mScale.isInProgress()) {
            mGesture.onTouchEvent(event);
        }
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                mLastX = event.getX();
                mLastY = event.getY();
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 1 && isZoomed() && !mScale.isInProgress()) {
                    float dx = event.getX() - mLastX;
                    float dy = event.getY() - mLastY;
                    mTx += dx;
                    mTy += dy;
                    clampTranslation();
                    invalidate();
                }
                mLastX = event.getX();
                mLastY = event.getY();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mZoom < 1.02f) {
                    mZoom = 1f;
                    mTx = 0f;
                    mTy = 0f;
                    invalidate();
                }
                break;
            default:
                break;
        }
        return true;
    }

    private float mLastX;
    private float mLastY;
}

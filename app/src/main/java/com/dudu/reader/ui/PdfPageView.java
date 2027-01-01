package com.dudu.reader.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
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
 * <p>v1.9.3 起两处变化：</p>
 * <ul>
 *   <li>「适配屏幕」按<b>内容框</b>（{@link #setFrame}，页面里有字的那块，归一化坐标）算，
 *       而不是整页算——四周留白自动被裁到屏幕外，有字的部分占满屏幕；</li>
 *   <li>放大倍数与位置按<b>页面归一化坐标</b>保存（几何全在 {@link PdfViewGeometry}），
 *       {@link #setBitmap} 换页时不再复位：翻到下一页仍是同一块区域、同一个放大比例。</li>
 * </ul>
 *
 * 只持有一张位图（当前页），不缓存历史页，内存占用恒定。
 *
 * @author AI-Generated
 */
public class PdfPageView extends View {

    private Bitmap mBitmap;
    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF mDst = new RectF();
    private final PdfViewGeometry mGeo = new PdfViewGeometry();
    private final float[] mSize = new float[2];
    private final float[] mOrigin = new float[2];

    private GestureDetector mGesture;
    private ScaleGestureDetector mScale;
    private OnTapListener mTapListener;
    private float mLastX;
    private float mLastY;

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
                        mGeo.setZoomAt(mGeo.zoom() * detector.getScaleFactor(),
                                detector.getFocusX(), detector.getFocusY(),
                                getWidth(), getHeight(), bmpW(), bmpH());
                        invalidate();
                        return true;
                    }
                });
    }

    public void setOnTapListener(OnTapListener listener) {
        mTapListener = listener;
    }

    /**
     * 全书统一的内容框（归一化页面坐标）。null 或无效 → 退回整页适配。
     * 没放大时重新居中到内容框；放大状态下保持当前看到的区域不动。
     */
    public void setFrame(RectF frame) {
        if (frame == null) {
            mGeo.setFrame(0f, 0f, 1f, 1f);
        } else {
            mGeo.setFrame(frame.left, frame.top, frame.right, frame.bottom);
        }
        if (mBitmap != null) {
            mGeo.clamp(getWidth(), getHeight(), bmpW(), bmpH());
        }
        invalidate();
    }

    /**
     * 切换版面（去留白 ↔ 整页）：换框并复位缩放，回到新框的适配大小。
     * 换框本身在放大状态下会保留旧位置，所以这里必须显式复位。
     */
    public void setFrameAndReset(RectF frame) {
        if (frame == null) {
            mGeo.setFrameAndReset(0f, 0f, 1f, 1f);
        } else {
            mGeo.setFrameAndReset(frame.left, frame.top, frame.right, frame.bottom);
        }
        if (mBitmap != null) {
            mGeo.clamp(getWidth(), getHeight(), bmpW(), bmpH());
        }
        invalidate();
    }

    /**
     * 换页：给新位图。<b>保留</b>放大倍数与归一化位置——翻到下一页仍看同一块区域、同一个比例；
     * 没放大时回到内容框居中。传 null 清空并复位。
     */
    public void setBitmap(Bitmap bitmap) {
        if (mBitmap != null && mBitmap != bitmap) {
            mBitmap.recycle();
        }
        mBitmap = bitmap;
        if (mBitmap == null) {
            mGeo.setFrame(0f, 0f, 1f, 1f);
            mGeo.reset();
        } else {
            mGeo.onBitmapChanged();
            // 新页位图尺寸可能不同，中心点按新页面夹一遍（放大状态也保证画面不露边）
            mGeo.clamp(getWidth(), getHeight(), bmpW(), bmpH());
        }
        invalidate();
    }

    /** 当前是否处于放大状态（放大时单指拖动画面，不翻页） */
    public boolean isZoomed() {
        return mGeo.isZoomed();
    }

    /** 复位缩放：回到内容框适配 */
    public void resetZoom() {
        mGeo.reset();
        invalidate();
    }

    /** 当前放大倍数（自检 / 调试用） */
    public float zoom() {
        return mGeo.zoom();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (mBitmap != null) {
            mGeo.clamp(w, h, bmpW(), bmpH());
        }
        invalidate();
    }

    private int bmpW() {
        return mBitmap == null ? 0 : mBitmap.getWidth();
    }

    private int bmpH() {
        return mBitmap == null ? 0 : mBitmap.getHeight();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mBitmap == null || mBitmap.isRecycled()) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        float[] size = mGeo.displaySize(w, h, bmpW(), bmpH());
        mSize[0] = size[0];
        mSize[1] = size[1];
        float[] origin = mGeo.displayOrigin(w, h, bmpW(), bmpH());
        mOrigin[0] = origin[0];
        mOrigin[1] = origin[1];
        mDst.set(mOrigin[0], mOrigin[1], mOrigin[0] + mSize[0], mOrigin[1] + mSize[1]);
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
                    mGeo.panBy(dx, dy, getWidth(), getHeight(), bmpW(), bmpH());
                    invalidate();
                }
                mLastX = event.getX();
                mLastY = event.getY();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mGeo.settle(getWidth(), getHeight(), bmpW(), bmpH());
                invalidate();
                break;
            default:
                break;
        }
        return true;
    }
}

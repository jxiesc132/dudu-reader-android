package com.dudu.reader.service;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;

/**
 * 整页渲染器：系统自带 {@link PdfRenderer}（Android 5.0+，底层 PDFium），把 PDF 某一页直接画成位图。
 *
 * <p>用在哪：v1.9.2 起，纯文字 PDF、图文混排 PDF、Form XObject 包装的 PDF、带滤镜链的 PDF
 * 都走这里；扫描版「整页一张图」仍走 {@link PdfDoc} + {@link CcittFax} 的快速路径
 * （见 PdfReaderActivity.renderPage），显示质量与 v1.9.1 一致。</p>
 *
 * <p>线程：PdfRenderer 不是线程安全的，所有方法都 synchronized；调用方用单线程 executor 串行调用。</p>
 *
 * @author AI-Generated
 */
public class PdfPageRenderer {

    /** 渲染目标长边像素：A4 页面（595×842pt）按它换算约 1554×2200，字够清楚 */
    public static final int TARGET_LONG_SIDE = 2200;
    /** 单页位图内存上限，超了就把尺寸减半 */
    private static final long MAX_BITMAP_BYTES = 32L * 1024 * 1024;

    private final File mFile;
    private ParcelFileDescriptor mPfd;
    private PdfRenderer mRenderer;
    private boolean mClosed;

    public PdfPageRenderer(File file) {
        mFile = file;
    }

    /** 总页数（顺便完成首次打开）；打不开/加密会抛 IOException */
    public synchronized int pageCount() throws IOException {
        openIfNeeded();
        return mRenderer.getPageCount();
    }

    /**
     * 把第 index 页渲染成位图（白底 ARGB_8888）。
     * 位图尺寸按 longSide 换算，且不超过 {@link #MAX_BITMAP_BYTES}。
     */
    public synchronized Bitmap renderPage(int index, int longSide) throws IOException {
        openIfNeeded();
        PdfRenderer.Page page = mRenderer.openPage(index);
        try {
            int pw = Math.max(1, page.getWidth());
            int ph = Math.max(1, page.getHeight());
            float scale = (float) Math.max(1, longSide) / Math.max(pw, ph);
            int bw = Math.max(1, Math.round(pw * scale));
            int bh = Math.max(1, Math.round(ph * scale));
            while ((long) bw * bh * 4 > MAX_BITMAP_BYTES && bw > 1 && bh > 1) {
                bw = Math.max(1, bw / 2);
                bh = Math.max(1, bh / 2);
            }
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            // PDF 页面背景是透明的，先擦成白纸
            bmp.eraseColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bmp;
        } finally {
            page.close();
        }
    }

    /** 关闭（幂等）：PdfRenderer 不会自己关 ParcelFileDescriptor，这里一起关 */
    public synchronized void close() {
        mClosed = true;
        if (mRenderer != null) {
            try {
                mRenderer.close();
            } catch (Exception ignored) {
                // 关不掉也无所谓
            }
            mRenderer = null;
        }
        if (mPfd != null) {
            try {
                mPfd.close();
            } catch (Exception ignored) {
                // 同上
            }
            mPfd = null;
        }
    }

    private void openIfNeeded() throws IOException {
        if (mClosed) {
            throw new IOException("已关闭");
        }
        if (mRenderer != null) {
            return;
        }
        ParcelFileDescriptor pfd = ParcelFileDescriptor.open(mFile, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
            mRenderer = new PdfRenderer(pfd);
            mPfd = pfd;
        } catch (SecurityException e) {
            // 加密/需要密码的 PDF
            closeQuietly(pfd);
            throw new IOException("加密的 PDF 打不开");
        } catch (IOException | RuntimeException e) {
            closeQuietly(pfd);
            String msg = e.getMessage();
            throw new IOException(msg == null ? e.getClass().getSimpleName() : msg);
        }
    }

    private static void closeQuietly(ParcelFileDescriptor pfd) {
        try {
            pfd.close();
        } catch (Exception ignored) {
            // 忽略
        }
    }
}

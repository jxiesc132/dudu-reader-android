package com.dudu.reader.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.dudu.reader.R;
import com.dudu.reader.data.ReaderSettings;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.BookService;
import com.dudu.reader.service.PdfContentFrame;
import com.dudu.reader.service.PdfDoc;
import com.dudu.reader.service.PdfPageRenderer;

import java.io.File;
import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * PDF 阅读页：整页位图显示，点左/右翻页、点中间呼出顶栏，
 * 底部显示「当前页/总页数 · 百分比」，进度按页码存进 BookService（复用 Progress.mChapterIndex 存页号）。
 *
 * 两条渲染路径（v1.9.2 起）：
 * 1. 扫描版「一页一张整页图」（CCITT G4 传真 / JPEG 整页图）：走 PdfDoc 自带解码，
 *    与 v1.9.1 一致（《印度对华战争》《004东郭先生》这类）。
 * 2. 其余所有页（纯文字、图文混排、Form XObject、滤镜链……）：交给系统 PdfRenderer（PDFium）整页渲染。
 *
 * 预取相邻一页，翻页不卡。
 *
 * @author AI-Generated
 */
public class PdfReaderActivity extends AppCompatActivity {

    private static final String TAG = "PdfReader";
    /** 顶栏自动收回时间 */
    private static final int TOP_BAR_SHOW_MS = 3000;

    private BookService mBookService;
    private BookService.Book mBook;
    private ReaderSettings mSettings;

    private FrameLayout mRoot;
    private PdfPageView mPageView;
    private TextView mLoading;
    private LinearLayout mTopBar;
    private TextView mBookLabel;
    private TextView mInfoLabel;
    private Button mPrevBtn;
    private Button mNextBtn;
    private Button mJumpBtn;
    private Button mModeBtn;
    private LinearLayout mBottomBar;
    private TextView mTimeLabel;
    private TextView mPageLabel;
    private BatteryView mBatteryLabel;

    private PdfDoc mDoc;
    /** 当前 PDF 原文件（系统整页渲染要用） */
    private File mPdfFile;
    /** 系统整页渲染器（PDFium），按需创建；只在解码线程里用 */
    private PdfPageRenderer mPageRenderer;
    private int mPageCount;
    private int mPageIndex;
    private boolean mIsTopBarShown;
    private boolean mIsLoading;
    /** 全书统一内容框是否已探测（只探一次，与版式无关）。解码线程写、UI 线程读 */
    private volatile boolean mFrameProbed;
    /** 全书统一内容框（归一化）；null = 这本书没有可裁的留白。解码线程写、UI 线程读 */
    private volatile RectF mFrame;
    /** 当前生效的内容框：去留白且 mFrame 非空才有；null = 按整页适配 */
    private RectF mActiveFrame;
    private BroadcastReceiver mBatteryReceiver;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    /** 单线程解码：一页一页来，避免多张大位图同时占内存 */
    private final ExecutorService mDecodeExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pdf-decode");
        t.setDaemon(true);
        return t;
    });
    private final Runnable mHideTopBar = new Runnable() {
        @Override
        public void run() {
            if (mIsTopBarShown) {
                mIsTopBarShown = false;
                mTopBar.setVisibility(View.GONE);
            }
        }
    };
    private final Runnable mClockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            mHandler.postDelayed(this, 60 * 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_pdf_reader);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String bookId = getIntent().getStringExtra("bookId");
        mBookService = new BookService(getFilesDir().getAbsolutePath());
        mBook = bookId == null ? null : mBookService.getBook(bookId);
        if (mBook == null) {
            finish();
            return;
        }
        mSettings = new ReaderSettings(this);
        bindViews();
        setupWindow();
        applyTheme();
        setupListeners();

        File pdf = mBookService.pdfFileOf(mBook.mId);
        if (!pdf.isFile()) {
            Toast.makeText(this, R.string.pdf_reimport, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // 恢复上次读到的页
        BookService.Progress saved = mBookService.getProgress(mBook.mId);
        int openAt = Math.max(0, saved.mChapterIndex);
        openPdf(pdf, openAt);
        startClock();
        registerBattery();
    }

    private void bindViews() {
        mRoot = findViewById(R.id.pdfRoot);
        mPageView = findViewById(R.id.pdfPage);
        mLoading = findViewById(R.id.pdfLoading);
        mTopBar = findViewById(R.id.pdfTopBar);
        mBookLabel = findViewById(R.id.pdfBookLabel);
        mInfoLabel = findViewById(R.id.pdfInfoLabel);
        mPrevBtn = findViewById(R.id.pdfPrevBtn);
        mNextBtn = findViewById(R.id.pdfNextBtn);
        mJumpBtn = findViewById(R.id.pdfJumpBtn);
        mModeBtn = findViewById(R.id.pdfModeBtn);
        mBottomBar = findViewById(R.id.pdfBottomBar);
        mTimeLabel = findViewById(R.id.pdfTimeLabel);
        mPageLabel = findViewById(R.id.pdfPageLabel);
        mBatteryLabel = findViewById(R.id.pdfBatteryLabel);
    }

    /** 沉浸式 + 系统栏避让：底栏让出导航条 */
    private void setupWindow() {
        ViewCompat.setOnApplyWindowInsetsListener(mRoot, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            mTopBar.setPadding(dp(8), dp(6) + bars.top, dp(16), dp(8));
            mBottomBar.setPadding(bars.left, dp(2), bars.right, dp(2) + bars.bottom + dp(6));
            return insets;
        });
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.hide(WindowInsetsCompat.Type.systemBars());
    }

    private void applyTheme() {
        Theme.Palette palette = mSettings.palette();
        mRoot.setBackgroundColor(palette.mBg);
        mTopBar.setBackgroundColor(palette.mBorder);
        mBookLabel.setTextColor(Theme.mix(palette.mSub, palette.mBg, 0.78f));
        mInfoLabel.setTextColor(palette.mSub);
        mPageLabel.setTextColor(palette.mSub);
        mTimeLabel.setTextColor(palette.mSub);
        mBatteryLabel.setColor(palette.mSub);
        mLoading.setTextColor(palette.mSub);
        styleButton(mPrevBtn, palette);
        styleButton(mNextBtn, palette);
        styleButton(mJumpBtn, palette);
        styleButton(mModeBtn, palette);
    }

    /** 顶栏按钮：与截图同风格（浅底深字胶囊，12sp），高度在截图（Leaf3 上 28px）基础上 +20% ≈ 34px（18dp），
     *  比主界面「关于」略高一点，Leaf3 上手指能触发 */
    private void styleButton(Button button, Theme.Palette palette) {
        PillButton.style(button, palette, false, true, 18, 10, 2, 12);
    }

    private void setupListeners() {
        mPrevBtn.setOnClickListener(v -> {
            scheduleHideTopBar();
            goToPage(mPageIndex - 1);
        });
        mNextBtn.setOnClickListener(v -> {
            scheduleHideTopBar();
            goToPage(mPageIndex + 1);
        });
        mJumpBtn.setOnClickListener(v -> {
            scheduleHideTopBar();
            showJumpDialog();
        });
        mModeBtn.setOnClickListener(v -> {
            scheduleHideTopBar();
            showModeDialog();
        });
        mBottomBar.setOnClickListener(v -> toggleTopBar());
        mPageView.setOnTapListener(new PdfPageView.OnTapListener() {
            @Override
            public void onTap(float x, float y) {
                onScreenTap(x);
            }

            @Override
            public void onDoubleTap(float x, float y) {
                // 双击复位缩放
                if (mPageView.isZoomed()) {
                    mPageView.resetZoom();
                }
            }
        });
    }

    /** 点屏幕：左 1/3 上一页、右 1/3 下一页、中间 1/3 呼出/收起顶栏 */
    private void onScreenTap(float x) {
        int w = mPageView.getWidth();
        if (w <= 0) {
            return;
        }
        if (x < w / 3f) {
            goToPage(mPageIndex - 1);
        } else if (x > w * 2 / 3f) {
            goToPage(mPageIndex + 1);
        } else {
            toggleTopBar();
        }
    }

    private void toggleTopBar() {
        if (mIsTopBarShown) {
            mIsTopBarShown = false;
            mHandler.removeCallbacks(mHideTopBar);
            mTopBar.setVisibility(View.GONE);
        } else {
            mIsTopBarShown = true;
            mTopBar.setVisibility(View.VISIBLE);
            scheduleHideTopBar();
        }
    }

    private void scheduleHideTopBar() {
        mHandler.removeCallbacks(mHideTopBar);
        mHandler.postDelayed(mHideTopBar, TOP_BAR_SHOW_MS);
    }

    private void openPdf(File file, int openAt) {
        mPdfFile = file;
        // 页数以系统 PdfRenderer（PDFium）为准：翻页最终是它在画，页码和它对得上才不会错页
        try {
            mPageRenderer = new PdfPageRenderer(file);
            mPageCount = mPageRenderer.pageCount();
        } catch (IOException | RuntimeException e) {
            mPageRenderer = null;
            mPageCount = 0;
        }
        // 自带解析器另开一份，只用来判断「整页一张图」的扫描页走快速解码
        try {
            mDoc = PdfDoc.open(file);
            if (mPageCount <= 0) {
                mPageCount = mDoc.pageCount();
            }
        } catch (IOException | PdfDoc.PdfException e) {
            mDoc = null;
        }
        if (mPageCount <= 0) {
            Toast.makeText(this, getString(R.string.pdf_open_failed, "文件已损坏或格式不支持"),
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        mBookLabel.setText(mBook.mTitle);
        mInfoLabel.setText(getString(R.string.pdf_info, mPageCount));
        mPageIndex = Math.min(Math.max(0, openAt), mPageCount - 1);
        showPage(mPageIndex);
    }

    /** 翻到指定页（越界忽略）；立刻保存进度 */
    private void goToPage(int index) {
        if (mPageCount <= 0 || index < 0 || index >= mPageCount || index == mPageIndex) {
            return;
        }
        mPageIndex = index;
        saveProgress();
        showPage(mPageIndex);
    }

    private void showPage(int index) {
        if (mPageCount <= 0) {
            return;
        }
        mLoading.setVisibility(View.VISIBLE);
        mPageLabel.setText(getString(R.string.pdf_page_label, index + 1, mPageCount,
                percentOf(index)));
        updateInfoLabel();
        final int want = index;
        mDecodeExecutor.execute(() -> {
            // 第一页：先探一次全书内容框（只有整页 CCITT 扫描书才做），后面每页共用同一个框
            ensureFrame();
            Bitmap bmp = null;
            String error = null;
            try {
                bmp = renderPage(mDoc, want);
                if (bmp == null) {
                    error = getString(R.string.pdf_no_page);
                }
            } catch (Exception | OutOfMemoryError e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final Bitmap result = bmp;
            final String err = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    if (result != null) {
                        result.recycle();
                    }
                    return;
                }
                if (want != mPageIndex) {
                    // 用户已经翻到别的页了，这张丢掉
                    if (result != null) {
                        result.recycle();
                    }
                    return;
                }
                // 版式以此刻的设置和已探好的内容框为准：没变就不动，保住放大状态
                applyActiveFrame(mSettings.isPdfCropOn() ? mFrame : null, false);
                updateInfoLabel();
                mLoading.setVisibility(View.GONE);
                if (result != null) {
                    mPageView.setBitmap(result);
                } else if (err != null) {
                    Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    /**
     * 把当前生效的内容框交给视图。
     * 内容框没变且不强制时什么都不做——翻页时 {@link PdfPageView#setBitmap} 已负责保持缩放与位置，
     * 这里不能每页都 setFrame（放大状态下 setFrame 会重新夹紧中心，白白丢掉一点位置）。
     *
     * @param frame 生效的内容框；null = 整页适配
     * @param force 版式切换时为 true：换框并复位缩放，回到新框的适配大小
     */
    private void applyActiveFrame(RectF frame, boolean force) {
        boolean changed = !sameFrame(mActiveFrame, frame);
        mActiveFrame = frame;
        if (force || changed) {
            mPageView.setFrameAndReset(frame);
        }
    }

    private static boolean sameFrame(RectF a, RectF b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom;
    }

    /** 全书统一内容框：只在解码线程第一次调用时探一次（null = 不做内容框，按整页适配） */
    private RectF ensureFrame() {
        if (!mFrameProbed) {
            mFrameProbed = true;
            try {
                PdfContentFrame.Box box = PdfContentFrame.probe(mDoc, mPageCount,
                        getResources().getDisplayMetrics().widthPixels,
                        getResources().getDisplayMetrics().heightPixels);
                mFrame = box == null ? null : new RectF(box.l, box.t, box.r, box.b);
            } catch (RuntimeException | OutOfMemoryError e) {
                mFrame = null;
            }
        }
        return mFrame;
    }

    /**
     * 把一页变成位图。
     * 扫描版「整页一张图」走自带解码（快、与 v1.9.1 一致）；其余页交给系统 PdfRenderer 整页渲染。
     */
    private Bitmap renderPage(PdfDoc doc, int index) throws PdfDoc.PdfException {
        if (doc != null) {
            List<PdfDoc.ImageInfo> images = doc.imagesOfPage(index);
            if (PdfContentFrame.isScanPage(doc, index, images)) {
                try {
                    return decodeScanImage(images.get(0));
                } catch (RuntimeException | PdfDoc.PdfException | OutOfMemoryError e) {
                    // 自带解码失败（滤镜链、参数缺失等）→ 退回系统整页渲染
                }
            }
        }
        try {
            return renderWithSystem(index);
        } catch (IOException e) {
            throw new PdfDoc.PdfException(e.getMessage() == null ? "渲染失败" : e.getMessage());
        }
    }

    /** 自带解码：CCITT 1-bit 传真 / JPEG / Flate 灰度与 RGB */
    private Bitmap decodeScanImage(PdfDoc.ImageInfo img) throws PdfDoc.PdfException {
        byte[] pixels = img.decode();
        if (img.mFilter.startsWith("CCITT") || img.mFilter.startsWith("CCF")) {
            // 1bpp 打包位图：每字节 8 像素、高位在前，1 = 墨（黑）→ 黑字白底
            int w = img.mColumns;
            int h = img.mRows;
            int[] argb = new int[w * h];
            int rowBytes = (w + 7) / 8;
            for (int y = 0; y < h; y++) {
                int base = y * rowBytes;
                int outBase = y * w;
                for (int x = 0; x < w; x++) {
                    boolean ink = (pixels[base + (x >> 3)] & (0x80 >> (x & 7))) != 0;
                    argb[outBase + x] = ink ? 0xFF000000 : 0xFFFFFFFF;
                }
            }
            return Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        }
        if ("DCTDecode".equals(img.mFilter) || "DCT".equals(img.mFilter)) {
            return android.graphics.BitmapFactory.decodeByteArray(pixels, 0, pixels.length);
        }
        // Flate 灰度 / RGB：按 8bpp 处理
        return renderGrayOrRgb(img, pixels);
    }

    /** 系统 PdfRenderer（PDFium）整页渲染：纯文字、图文混排、Form XObject、滤镜链都靠它 */
    private Bitmap renderWithSystem(int index) throws IOException {
        if (mPageRenderer == null) {
            mPageRenderer = new PdfPageRenderer(mDoc != null ? mDoc.file() : mPdfFile);
        }
        int longSide = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        // 屏幕长边 ×2 左右够清晰（HONOR 300 Pro 2700 → 5400 太大，封顶 2200）
        longSide = Math.min(PdfPageRenderer.TARGET_LONG_SIDE, Math.max(1400, longSide));
        return mPageRenderer.renderPage(index, longSide);
    }

    private Bitmap renderGrayOrRgb(PdfDoc.ImageInfo img, byte[] pixels) {
        int w = img.mWidth;
        int h = img.mHeight;
        int[] argb = new int[w * h];
        if (img.mColorSpace == 1) {
            for (int i = 0; i < w * h && i * 3 + 2 < pixels.length; i++) {
                int r = pixels[i * 3] & 0xFF;
                int g = pixels[i * 3 + 1] & 0xFF;
                int b = pixels[i * 3 + 2] & 0xFF;
                argb[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        } else {
            for (int i = 0; i < w * h && i < pixels.length; i++) {
                int v = pixels[i] & 0xFF;
                argb[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
        }
        return Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
    }

    private void updateInfoLabel() {
        if (mFrame != null) {
            boolean crop = mSettings.isPdfCropOn();
            mInfoLabel.setText(getString(crop ? R.string.pdf_info_crop : R.string.pdf_info_full,
                    mPageCount));
        } else {
            mInfoLabel.setText(getString(R.string.pdf_info, mPageCount));
        }
    }

    /**
     * 「版式」菜单：自动去留白 / 整页。
     * 只有整页 CCITT 扫描书才探得出内容框，其余书两种版式一样，会提示一句。
     */
    private void showModeDialog() {
        if (mPageCount <= 0) {
            return;
        }
        final String[] items = {
                getString(R.string.pdf_mode_crop),
                getString(R.string.pdf_mode_full),
        };
        int checked = mSettings.isPdfCropOn() ? 0 : 1;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.pdf_mode_title)
                .setSingleChoiceItems(items, checked, (d, which) -> {
                    d.dismiss();
                    setPdfCrop(which == 0);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, mSettings.palette());
    }

    /** 切换版式：立刻按新框重排当前页（复位缩放），并记住选择 */
    private void setPdfCrop(boolean crop) {
        if (mSettings.isPdfCropOn() == crop) {
            return;
        }
        mSettings.setPdfCropOn(crop);
        if (crop && mFrame == null && mFrameProbed) {
            Toast.makeText(this, R.string.pdf_mode_no_frame, Toast.LENGTH_SHORT).show();
        }
        applyActiveFrame(crop ? mFrame : null, true);
        updateInfoLabel();
    }

    private double percentOf(int index) {
        if (mPageCount <= 1) {
            return 100.0;
        }
        return (index + 1) * 100.0 / mPageCount;
    }

    private void saveProgress() {
        if (mBook == null || mPageCount <= 0) {
            return;
        }
        BookService.Progress progress = new BookService.Progress();
        progress.mChapterIndex = mPageIndex;
        progress.mCharOffset = 0;
        progress.mPercent = percentOf(mPageIndex);
        mBookService.saveProgress(mBook.mId, progress);
    }

    private void showJumpDialog() {
        if (mPageCount <= 0) {
            return;
        }
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint(getString(R.string.pdf_jump_hint, mPageCount));
        input.setText(String.valueOf(mPageIndex + 1));
        input.setSelectAllOnFocus(true);
        Theme.Palette palette = mSettings.palette();
        input.setTextColor(palette.mFg);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.pdf_jump)
                .setView(input)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    int page;
                    try {
                        page = Integer.parseInt(input.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        page = -1;
                    }
                    if (page < 1 || page > mPageCount) {
                        Toast.makeText(this, getString(R.string.pdf_jump_invalid, mPageCount),
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    dialog.dismiss();
                    goToPage(page - 1);
                }));
        dialog.show();
        UiStyle.styleDialog(dialog, palette);
    }

    private void updateClock() {
        if (mTimeLabel != null) {
            mTimeLabel.setText(DateFormat.format("HH:mm", new Date()));
        }
    }

    private void startClock() {
        mHandler.removeCallbacks(mClockTick);
        mHandler.post(mClockTick);
    }

    private void registerBattery() {
        mBatteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                updateBattery(intent);
            }
        };
        Intent battery = ContextCompat.registerReceiver(this, mBatteryReceiver,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        updateBattery(battery);
    }

    private void updateBattery(Intent intent) {
        if (mBatteryLabel == null || intent == null) {
            return;
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) {
            mBatteryLabel.setLevel(-1);
            return;
        }
        mBatteryLabel.setLevel(Math.round(level * 100f / scale));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveProgress();
        mBookService.flushBooks();
    }

    @Override
    protected void onDestroy() {
        mHandler.removeCallbacksAndMessages(null);
        mDecodeExecutor.shutdownNow();
        // 解码线程可能还卡在 renderPage 里，等它退出再关 PdfRenderer（否则 close 时正在渲染会崩）
        try {
            mDecodeExecutor.awaitTermination(800, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        if (mBatteryReceiver != null) {
            unregisterReceiver(mBatteryReceiver);
            mBatteryReceiver = null;
        }
        if (mPageRenderer != null) {
            mPageRenderer.close();
            mPageRenderer = null;
        }
        if (mDoc != null) {
            mDoc.close();
            mDoc = null;
        }
        if (mPageView != null) {
            mPageView.setBitmap(null);
        }
        super.onDestroy();
    }
}

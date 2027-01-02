package com.dudu.reader.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import com.dudu.reader.service.ComicDoc;

import java.io.File;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * CBZ / CBR 漫画阅读页：把压缩包里的图片按文件名排序，一页一张整页位图显示。
 * 交互与 {@link PdfReaderActivity} 完全一致：点左/右翻页、点中间呼出顶栏、双指缩放、双击复位；
 * 底部显示「当前页/总页数 · 百分比」，进度按页码存进 BookService（复用 Progress.mChapterIndex 存页号）。
 *
 * <p>解码：单线程按需解当前页（{@link ComicDoc#pageBytes} → BitmapFactory），
 * 按屏幕长边采样（{@code inSampleSize}）把位图长边控制在 2200 以内，避免整页原图撑爆内存。</p>
 *
 * @author AI-Generated
 */
public class ComicReaderActivity extends AppCompatActivity {

    private static final String TAG = "ComicReader";
    /** 顶栏自动收回时间 */
    private static final int TOP_BAR_SHOW_MS = 3000;
    /** 解码后位图长边上限（与 PDF 渲染一致） */
    private static final int MAX_BITMAP_SIDE = 2200;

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

    private ComicDoc mDoc;
    private int mPageCount;
    private int mPageIndex;
    private boolean mIsTopBarShown;
    private BroadcastReceiver mBatteryReceiver;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    /** 单线程解码：一页一页来，避免多张大位图同时占内存 */
    private final ExecutorService mDecodeExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "comic-decode");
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
        mLoading.setText(R.string.comic_loading);
        // 漫画没有「去留白」版式，这个按钮用不上
        mModeBtn.setVisibility(View.GONE);

        File file = mBookService.comicFileOf(mBook.mId);
        if (!file.isFile()) {
            Toast.makeText(this, R.string.comic_reimport, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        BookService.Progress saved = mBookService.getProgress(mBook.mId);
        int openAt = Math.max(0, saved.mChapterIndex);
        openComic(file, openAt);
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

    /** 顶栏按钮：与 PDF 阅读页同一风格（浅底深字胶囊，12sp） */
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

    /** 打开压缩包：探页数，然后显示 openAt 那一页 */
    private void openComic(File file, int openAt) {
        try {
            mDoc = ComicDoc.open(file);
            mPageCount = mDoc.pageCount();
        } catch (ComicDoc.ComicException e) {
            mDoc = null;
            mPageCount = 0;
            String reason = e.getMessage();
            if (reason == null || reason.isEmpty()) {
                reason = getString(R.string.comic_unknown_error);
            }
            Toast.makeText(this, getString(R.string.comic_open_failed, reason),
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (mPageCount <= 0) {
            Toast.makeText(this, getString(R.string.comic_open_failed,
                    getString(R.string.comic_no_page)), Toast.LENGTH_LONG).show();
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
        if (mPageCount <= 0 || mDoc == null) {
            return;
        }
        mLoading.setVisibility(View.VISIBLE);
        mPageLabel.setText(getString(R.string.pdf_page_label, index + 1, mPageCount,
                percentOf(index)));
        final int want = index;
        mDecodeExecutor.execute(() -> {
            Bitmap bmp = null;
            String error = null;
            try {
                byte[] bytes = mDoc.pageBytes(want);
                bmp = decodeBitmap(bytes);
                if (bmp == null) {
                    error = getString(R.string.comic_no_page);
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
     * 字节 → 位图：先只读尺寸算采样率（长边不超过 {@link #MAX_BITMAP_SIDE}），再真正解码。
     * 手机屏幕长边一般 2200~2900，采样到 2200 够清晰又不占内存；小图不放大（inSampleSize=1）。
     */
    private Bitmap decodeBitmap(byte[] bytes) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int w = bounds.outWidth;
        int h = bounds.outHeight;
        int sample = 1;
        int longSide = Math.max(w, h);
        while (longSide / sample > MAX_BITMAP_SIDE) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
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
        // 解码线程可能还卡在读压缩包，等它退出再关文件（否则关的时候正在读会抛异常）
        try {
            mDecodeExecutor.awaitTermination(800, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        if (mBatteryReceiver != null) {
            unregisterReceiver(mBatteryReceiver);
            mBatteryReceiver = null;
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

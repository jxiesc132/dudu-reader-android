package com.dudu.reader.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.format.DateFormat;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.dudu.reader.R;
import com.dudu.reader.data.AssetsDataLoader;
import com.dudu.reader.data.DictData;
import com.dudu.reader.data.FontFiles;
import com.dudu.reader.data.FontService;
import com.dudu.reader.data.PinyinData;
import com.dudu.reader.data.PinyinEngine;
import com.dudu.reader.data.ReaderSettings;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.BookmarkService;
import com.dudu.reader.service.BookService;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.ChapterBuilder;
import com.dudu.reader.service.ChapterResolver;
import com.dudu.reader.service.LayoutEngine;
import com.dudu.reader.service.RubyLine;
import com.dudu.reader.service.TocLinks;
import com.dudu.reader.service.VocabService;
import com.dudu.reader.tts.SpeechCursor;
import com.dudu.reader.tts.SpeechHighlight;
import com.dudu.reader.tts.TtsController;
import com.dudu.reader.tts.TtsLog;
import com.dudu.reader.tts.TtsModels;
import com.dudu.reader.tts.VoiceStore;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 阅读页：章节分页、四档注音、多音字点选、字号与主题切换、点击三区翻页、翻页动画、
 * 字库管理、自定义前景背景色、进度保存、按音色朗读。
 *
 * 翻页交互与小程序一致：点屏幕左 1/3 上一页、右 1/3 下一页、中间 1/3 打开设置；
 * 左右滑动也能翻页；长按正文单字弹注音菜单。
 *
 * @author AI-Generated
 */
public class ReaderActivity extends AppCompatActivity {

    private static final String TAG = "ReaderActivity";
    private static final int SWIPE_MIN_DP = 60;
    /** 顶栏呼出后自动收回的等待时间 */
    private static final int TOP_BAR_SHOW_MS = 3000;
    private static final int TOP_BAR_ANIM_MS = 180;
    /** 底部时间刷新的间隔：一分钟 */
    private static final int CLOCK_TICK_MS = 60 * 1000;
    /** 底部信息行与导航条 / 屏幕底边的间距（dp） */
    private static final int BOTTOM_BAR_GAP_DP = 10;
    /** 打开书后延迟预装载朗读模型的时长 */
    private static final int PRELOAD_TTS_DELAY_MS = 1200;
    /** 底部信息行文字高度兜底（dp），布局还没量出来时用 */
    private static final int BOTTOM_BAR_TEXT_DP = 18;
    /** 朗读高亮的刷新间隔 */
    private static final int HIGHLIGHT_TICK_MS = 60;
    /** 其他章节的缓存上限（章数） */
    private static final int CACHE_CHAPTERS = 5;
    /** 字表等级文案：0 一级 / 1 二级 / 2 三级 / 3 表外 */
    private static final String[] RARE_LEVEL_NAMES = {"一级字", "二级字", "三级字", "表外字"};
    private static final int[] BG_SWATCHES = {
            0xFFF6F0E2, 0xFFC7EDCC, 0xFFDCE7D8, 0xFFEADFC8, 0xFFFFFFFF, 0xFF1C1E1F,
            0xFFF2F2F7, 0xFFE8F0FE, 0xFFFDF2E9, 0xFFEDE7F6, 0xFFE0F2F1, 0xFF212121
    };
    private static final int[] FG_SWATCHES = {
            0xFF3A3228, 0xFF22372A, 0xFF33382F, 0xFF43372A, 0xFF2B2B2B, 0xFFB9B4AA,
            0xFF5D4037, 0xFF1A237E, 0xFF263238, 0xFF4E342E, 0xFF7B1FA2, 0xFFE8E8E8
    };

    private BookService mBookService;
    private BookService.Book mBook;
    private BookmarkService mBookmark;
    private VocabService mVocab;
    private DictData mDict;
    private ReaderSettings mSettings;
    private FontService mFonts;
    private PinyinEngine mEngine;
    private PinyinData mPinyinData;
    private RubyTextView mContentView;
    private TextView mChapterLabel;
    /** 顶栏第一行的书名：只在呼出顶栏时显示，与章节标题同生命周期 */
    private TextView mBookLabel;
    /** 顶栏左侧标题块（书名 + 章节），点它打开目录 */
    private View mTitleBlock;
    private TextView mPageLabel;
    private View mRoot;
    private LinearLayout mTopBar;
    private LinearLayout mBottomBar;
    private Button mSpeakBtn;
    private Button mBookmarkBtn;
    private Button mSettingsBtn;
    private TtsController mTts;
    private VoiceRecordPanel mVoicePanel;

    private List<Chapter> mChapters = new ArrayList<>();
    private String mChapterText = "";
    private List<LayoutEngine.Line> mLineDefs = new ArrayList<>();
    private List<LayoutEngine.Page> mPages = new ArrayList<>();
    private Map<Integer, String> mManualPinyin = new HashMap<>();
    /** 书内目录页链接，后台识别完成后生效 */
    private List<TocLinks.Link> mTocLinks = new ArrayList<>();
    /** 各章错别字修订缓存，按章下标索引 */
    private final Map<Integer, Map<Integer, String>> mTypoCache = new HashMap<>();
    private LayoutEngine.Capacity mCap;
    private int mChapterIndex;
    private int mPageIndex;
    private GestureDetector mGesture;
    private boolean mIsBookLoaded = false;
    private String mVoiceId;
    /** 设置底部弹层，防止连点中部叠出多个 */
    private SettingsSheet mSettingsSheet;

    /** 顶栏当前是否显示着（自动隐藏模式下默认不显示） */
    private boolean mIsTopBarShown = false;
    /** 顶栏自动收回的定时任务 */
    private Runnable mHideTopBar;
    /** 系统栏占位（px）：正文与底栏按它避让挖孔与手势条 */
    private int mInsetLeft;
    private int mInsetTop;
    private int mInsetRight;
    /** 正文当前左右内边距（px），重排时读，避让刘海横屏时用 */
    private int mBasePadLeft;
    private int mBasePadTop;
    private int mBasePadBottom;
    /** 顶栏基础内边距（px），避让状态栏 / 刘海时在上沿叠加 */
    private int mTopBarPad;
    /** 底部页码条高度（px），正文下沿要留出这么多，免得最后一行被页码盖住 */
    private int mBottomBarPad;
    /** 底部信息行：时间与电量 */
    private TextView mTimeLabel;
    private BatteryView mBatteryLabel;
    /** 电量变化广播接收器 */
    private BroadcastReceiver mBatteryReceiver;
    /** 整分钟刷新时间的定时任务 */
    private Runnable mClockTick;
    /** 底部信息行下沿额外留白（px） */
    private int mBottomGap;
    /** 导航栏高度（px），非全屏时底栏要让出它 */
    private int mNavBottom;
    /** 底部信息行实测高度（px），正文下沿按它避让 */
    private int mBottomBarHeight;

    /** 全书正文，朗读跨章时按章节区间取文 */
    private String mFullText = "";
    /** 朗读自动翻页 */
    private AutoTurner mAutoTurner;
    /** 是否处于朗读状态：按钮文案、屏幕常亮与正文高亮都跟着它 */
    private boolean mIsSpeaking = false;
    /** 朗读高亮：按句子区间与播放时刻推算当前读到的位置 */
    private final SpeechHighlight mSpeechHighlight = new SpeechHighlight();
    /** 朗读高亮刷新任务 */
    private Runnable mHighlightTick;
    /** 打开书后延迟执行的朗读预装载任务 */
    private final Runnable mPreloadTask = this::preloadTts;
    /** 其他章节的行定义缓存，按章下标索引 */
    private final Map<Integer, List<LayoutEngine.Line>> mLineCache = new HashMap<>();
    /** 其他章节的手动注音缓存，按章下标索引 */
    private final Map<Integer, Map<Integer, String>> mManualCache = new HashMap<>();
    /** 其他章节的分页缓存，按章下标索引，超出上限时淘汰最久未用的章 */
    private final Map<Integer, List<LayoutEngine.Page>> mPageCache =
            new LinkedHashMap<Integer, List<LayoutEngine.Page>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, List<LayoutEngine.Page>> eldest) {
                    if (size() <= CACHE_CHAPTERS) {
                        return false;
                    }
                    mLineCache.remove(eldest.getKey());
                    mManualCache.remove(eldest.getKey());
                    return true;
                }
            };
    /** 预排邻章的单线程池 */
    private final ExecutorService mPrefetchExecutor =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "reader-prefetch"));
    /** 预排代号：每次重排自增，后台结果回来时代号不符就丢弃 */
    private volatile int mPrefetchGen = 0;

    /** 翻页动画进行中：这段时间里忽略点击，避免连点翻两页 */
    private boolean mIsTurning = false;
    /** 翻页动画的帧循环 */
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Runnable mTurnFrame;
    private long mTurnStartAt;
    private int mTurnDuration;
    private float mTurnFrom;
    private float mTurnTo;
    private int mTurnTargetPage;
    /** 翻页动画的目标章 */
    private int mTurnTargetChapter;
    /** 这次动画结束后要不要落到目标页（false = 回弹，页面不动） */
    private boolean mTurnCommit;
    /** 跨章翻页起点章号，-1 表示当前没有待收尾的跨章翻页统计 */
    private int mTurnFromChapter = -1;
    /** 跨章翻页起手时刻，-1 表示不统计 */
    private long mTurnAt = -1;
    /** 跨章翻页起手时排目标章（wrapLines + splitPages）的耗时 */
    private long mTurnLayoutMs;
    /** 跨章翻页起手时渲目标页位图的耗时 */
    private long mTurnPreviewMs;

    /** 跟手拖动的起手点与方向 */
    private float mDownX;
    private float mDownY;
    private long mDownAt;
    private boolean mDragBegun = false;
    private String mDragDir = PageFlip.DIR_NEXT;

    private final ActivityResultLauncher<String[]> mOpenFont =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    importFont(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        long openAt = SystemClock.uptimeMillis();
        super.onCreate(savedInstanceState);
        // 沉浸式：正文铺到系统栏下面，系统栏占位由 insets 回调自己补
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_reader);
        String bookId = getIntent().getStringExtra("bookId");
        mBookService = new BookService(getFilesDir().getAbsolutePath());
        mBook = mBookService.getBook(bookId);
        if (mBook == null) {
            finish();
            return;
        }
        long tBook = SystemClock.uptimeMillis();
        mSettings = new ReaderSettings(this);
        mFonts = new FontService(this);
        mVoiceId = mSettings.getVoiceId().isEmpty() ? null : mSettings.getVoiceId();
        bindViews();
        setupWindow();
        applyTheme();
        long tTheme = SystemClock.uptimeMillis();
        syncBottomStatus();
        String rootDir = getFilesDir().getAbsolutePath();
        mBookmark = new BookmarkService(rootDir);
        mDict = new DictData(new AssetsDataLoader(getAssets()));
        mVocab = new VocabService(rootDir, mDict);
        mPinyinData = new PinyinData(new AssetsDataLoader(getAssets()));
        mEngine = new PinyinEngine(mPinyinData);
        mTts = new TtsController(this, mPinyinData);
        mTts.setPace(mSettings.getSpeechSpeed(), mSettings.getSpeechPause());
        long tTts = SystemClock.uptimeMillis();
        TtsLog.i(TAG, "onCreate book=" + (tBook - openAt) + "ms theme=" + (tTheme - tBook)
                + "ms tts=" + (tTts - tTheme) + "ms");
        mAutoTurner = new AutoTurner(new AutoTurner.Host() {
            @Override
            public List<LayoutEngine.Page> pagesOf(int chapterIndex) {
                return pagesOfChapter(chapterIndex);
            }

            @Override
            public void showOffset(int chapterIndex, int offset) {
                showOffsetPage(chapterIndex, offset);
            }

            @Override
            public boolean isTurning() {
                return mIsTurning;
            }
        });
        mSettingsSheet = new SettingsSheet(this, mSettings, mFonts, mVocab, new SettingsSheet.Host() {
            @Override
            public void onRepaginate() {
                repaginate(currentCharOffset());
            }

            @Override
            public void onRender() {
                render();
            }

            @Override
            public void onThemeChanged() {
                applyTheme();
            }

            @Override
            public void onPickFont() {
                showFontPicker();
            }

            @Override
            public void onPickColor() {
                showColorDialog();
            }

            @Override
            public void onOpenVocab() {
                startActivity(new Intent(ReaderActivity.this, VocabActivity.class));
            }

            @Override
            public void onFullscreenChanged() {
                applyFullscreen();
            }

            @Override
            public void onTopBarAutoHideChanged() {
                syncTopBarMode();
            }

            @Override
            public void onBottomStatusChanged() {
                syncBottomStatus();
            }

            @Override
            public void onSpeechPaceChanged() {
                mTts.setPace(mSettings.getSpeechSpeed(), mSettings.getSpeechPause());
            }
        });

        // 读正文、解析目录与拼音预热放后台线程，主线程先上屏
        startLoadBook(openAt);

        setupGesture();
        setupButtons();
        startClock();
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
        updateClock();
    }

    /** 启动整分钟刷新时间的定时任务 */
    private void startClock() {
        stopClock();
        mClockTick = new Runnable() {
            @Override
            public void run() {
                updateClock();
                mHandler.postDelayed(this, CLOCK_TICK_MS);
            }
        };
        mHandler.postDelayed(mClockTick, CLOCK_TICK_MS);
    }

    private void stopClock() {
        if (mClockTick != null) {
            mHandler.removeCallbacks(mClockTick);
            mClockTick = null;
        }
    }

    /** 按当前时间写底部时间标签 */
    private void updateClock() {
        if (mTimeLabel == null) {
            return;
        }
        mTimeLabel.setText(DateFormat.format("HH:mm", new Date()));
    }

    /** 按电量广播刷新底部电池图标 */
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

    /** 按设置显示或隐藏底部的时间与电量 */
    private void syncBottomStatus() {
        int visibility = mSettings.isBottomStatusOn() ? View.VISIBLE : View.INVISIBLE;
        mTimeLabel.setVisibility(visibility);
        mBatteryLabel.setVisibility(visibility);
        if (mSettings.isBottomStatusOn()) {
            updateClock();
        }
    }

    private void bindViews() {
        mRoot = findViewById(R.id.readerRoot);
        mTopBar = findViewById(R.id.topBar);
        mBottomBar = findViewById(R.id.bottomBar);
        mContentView = findViewById(R.id.contentView);
        mChapterLabel = findViewById(R.id.chapterLabel);
        mBookLabel = findViewById(R.id.bookLabel);
        mTitleBlock = findViewById(R.id.titleBlock);
        mPageLabel = findViewById(R.id.pageLabel);
        mSpeakBtn = findViewById(R.id.speakBtn);
        mBookmarkBtn = findViewById(R.id.bookmarkBtn);
        mSettingsBtn = findViewById(R.id.settingsBtn);
        mTimeLabel = findViewById(R.id.timeLabel);
        mBatteryLabel = findViewById(R.id.batteryLabel);
        mBasePadLeft = mContentView.getPaddingLeft();
        mBasePadTop = mContentView.getPaddingTop();
        mBasePadBottom = mContentView.getPaddingBottom();
        mTopBarPad = mTopBar.getPaddingTop();
        mBottomBarPad = mBottomBar.getPaddingTop();
        mBottomGap = dp(BOTTOM_BAR_GAP_DP);
        mContentView.addOnLayoutChangeListener((v, left, top, right, bottom,
                                                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (mIsBookLoaded && (right - left != oldRight - oldLeft
                    || bottom - top != oldBottom - oldTop)) {
                // 屏幕尺寸或内边距变了（转屏、刘海避让变化），必须按新高度重排
                repaginate(mPages.isEmpty() ? 0 : mPages.get(Math.min(mPageIndex,
                        mPages.size() - 1)).mStart);
            }
        });
        mTopBar.addOnLayoutChangeListener((v, left, top, right, bottom,
                                           oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop) {
                refreshContentInsets();
            }
        });
        mBottomBar.addOnLayoutChangeListener((v, left, top, right, bottom,
                                              oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop) {
                mBottomBarHeight = bottom - top;
                refreshContentInsets();
            }
        });
    }

    /** 系统栏与刘海避让：正文上沿让出状态栏、下沿让出导航条，顶栏与底栏贴到系统栏下方 */
    private void setupWindow() {
        View root = findViewById(R.id.readerRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            mInsetLeft = bars.left;
            mInsetTop = bars.top;
            mInsetRight = bars.right;
            mNavBottom = bars.bottom;
            mTopBar.setPadding(mTopBarPad, mTopBarPad + mInsetTop, mTopBarPad, mTopBarPad);
            applyBottomBarPadding();
            refreshContentInsets();
            return insets;
        });
        applyFullscreen();
        syncTopBarMode();
    }

    /** 底部信息行内边距：全屏时贴到屏幕底边只留一道缝，非全屏时让出导航栏 */
    private void applyBottomBarPadding() {
        int bottom = mBottomGap + (mSettings.isFullscreenOn() ? 0 : mNavBottom);
        int padBottom = bottom + mBottomBarPad;
        if (mBottomBar.getPaddingBottom() == padBottom
                && mBottomBar.getPaddingLeft() == mInsetLeft
                && mBottomBar.getPaddingRight() == mInsetRight) {
            return;
        }
        mBottomBar.setPadding(mInsetLeft, mBottomBarPad, mInsetRight, padBottom);
    }

    /** 底部信息行高度：布局还没量出来时按一行文字加内边距估 */
    private int bottomBarHeight() {
        if (mBottomBarHeight > 0) {
            return mBottomBarHeight;
        }
        int bottom = mBottomGap + (mSettings.isFullscreenOn() ? 0 : mNavBottom);
        return mBottomBarPad * 2 + dp(BOTTOM_BAR_TEXT_DP) + bottom;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * 按系统栏占位与顶栏模式重算正文内边距：自动隐藏时正文铺到状态栏下面，
     * 固定顶栏时上沿再让出顶栏高度，免得第一行被盖住。变了就重排。
     */
    private void refreshContentInsets() {
        int extraTop = 0;
        if (!mSettings.isTopBarAutoHide() && mTopBar.getVisibility() == View.VISIBLE) {
            extraTop = mTopBar.getHeight();
        }
        int left = mBasePadLeft + mInsetLeft;
        int top = mBasePadTop + mInsetTop + extraTop;
        int right = mBasePadLeft + mInsetRight;
        int bottom = mBasePadBottom + bottomBarHeight();
        if (mContentView.getPaddingLeft() == left && mContentView.getPaddingTop() == top
                && mContentView.getPaddingRight() == right
                && mContentView.getPaddingBottom() == bottom) {
            return;
        }
        mContentView.setPadding(left, top, right, bottom);
        if (mIsBookLoaded && mContentView.getWidth() > 0) {
            mContentView.post(() -> repaginate(currentCharOffset()));
        }
    }

    /** 按设置开/关沉浸式全屏：开就隐藏状态栏与导航栏，关就都放出来 */
    private void applyFullscreen() {
        Window window = getWindow();
        // AppCompat 的 setContentView 会把 decor 重新收进系统栏，这里每次焦点变化都再关一次
        WindowCompat.setDecorFitsSystemWindows(window, false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 15+ 窗口是否铺满由 fitInsetsTypes 决定，只关 decorFits 不够，
            // 这里直接告诉系统：全屏时窗口不避让任何 insets，关全屏时恢复避让系统栏
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.setFitInsetsTypes(mSettings.isFullscreenOn()
                    ? 0 : WindowInsets.Type.systemBars());
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            window.setAttributes(lp);
        }
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window,
                window.getDecorView());
        if (mSettings.isFullscreenOn()) {
            controller.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars());
        }
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setNavigationBarContrastEnforced(false);
            window.setStatusBarContrastEnforced(false);
        }
        applyBottomBarPadding();
        refreshContentInsets();
    }

    /** 顶栏显示模式：自动隐藏模式默认收起、点中部呼出；关闭自动隐藏则固定显示 */
    private void syncTopBarMode() {
        if (mSettings.isTopBarAutoHide()) {
            hideTopBar();
            refreshContentInsets();
            return;
        }
        cancelHideTopBar();
        showTopBarNow();
        // 等顶栏量出高度再让正文上沿让位
        mTopBar.post(this::refreshContentInsets);
    }

    /** 呼出顶栏：从上方滑下来，3 秒无操作自动收回 */
    private void showTopBar() {
        if (mIsTopBarShown) {
            scheduleHideTopBar();
            return;
        }
        mIsTopBarShown = true;
        mTopBar.setVisibility(View.VISIBLE);
        if (mTopBar.getHeight() > 0) {
            mTopBar.setTranslationY(-mTopBar.getHeight());
            mTopBar.animate().translationY(0f).setDuration(TOP_BAR_ANIM_MS).start();
        } else {
            // 还没量过高度：等一帧拿到高度再决定从多高滑下来
            mTopBar.setTranslationY(-mTopBar.getResources().getDisplayMetrics().density * 56);
            mTopBar.post(() -> mTopBar.animate().translationY(0f)
                    .setDuration(TOP_BAR_ANIM_MS).start());
        }
        scheduleHideTopBar();
    }

    /** 立刻显示顶栏（关闭自动隐藏时用，不排定时器） */
    private void showTopBarNow() {
        mIsTopBarShown = true;
        mTopBar.animate().cancel();
        mTopBar.setTranslationY(0f);
        mTopBar.setVisibility(View.VISIBLE);
    }

    /** 收起顶栏（自动隐藏模式） */
    private void hideTopBar() {
        cancelHideTopBar();
        if (!mIsTopBarShown || !mSettings.isTopBarAutoHide()) {
            return;
        }
        mIsTopBarShown = false;
        mTopBar.animate().translationY(-mTopBar.getHeight())
                .setDuration(TOP_BAR_ANIM_MS)
                .withEndAction(() -> {
                    if (!mIsTopBarShown) {
                        mTopBar.setVisibility(View.GONE);
                    }
                }).start();
    }

    private void scheduleHideTopBar() {
        cancelHideTopBar();
        if (!mSettings.isTopBarAutoHide()) {
            return;
        }
        mHideTopBar = () -> hideTopBar();
        mHandler.postDelayed(mHideTopBar, TOP_BAR_SHOW_MS);
    }

    private void cancelHideTopBar() {
        if (mHideTopBar != null) {
            mHandler.removeCallbacks(mHideTopBar);
            mHideTopBar = null;
        }
    }

    private void setupButtons() {
        mSettingsBtn.setOnClickListener(v -> {
            showSettings();
        });
        mTitleBlock.setOnClickListener(v -> {
            scheduleHideTopBar();
            showChapterPicker();
        });
        mBookmarkBtn.setOnClickListener(v -> {
            scheduleHideTopBar();
            showBookmarkPicker();
        });
        mBookmarkBtn.setOnLongClickListener(v -> {
            scheduleHideTopBar();
            toggleBookmark();
            return true;
        });
        mSpeakBtn.setOnClickListener(v -> {
            scheduleHideTopBar();
            toggleSpeak();
        });
        mSpeakBtn.setOnLongClickListener(v -> {
            scheduleHideTopBar();
            showVoicePanel();
            return true;
        });
        mBottomBar.setOnClickListener(v -> {
            if (mSettings.isTopBarAutoHide()) {
                showTopBar();
            }
        });
    }

    private void setupGesture() {
        mGesture = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null || mIsTurning) {
                    return false;
                }
                if (!PageFlip.isSwipeTurn(mSettings.getTurnMode())) {
                    return false;
                }
                float dx = e2.getX() - e1.getX();
                float minPx = SWIPE_MIN_DP * getResources().getDisplayMetrics().density;
                if (Math.abs(dx) < minPx || Math.abs(dx) < Math.abs(vy)) {
                    return false;
                }
                // 滑动方向由设置决定：默认右→左下一页、左→右上一页
                boolean isReverse = mSettings.isSwipeReverse();
                String dir = PageFlip.swipeDir(dx, isReverse);
                turnPage(dir, PageFlip.visualDir(dir, isReverse));
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (mIsTurning) {
                    return;
                }
                int pos = mContentView.hitTestCell(e.getX(), e.getY());
                if (pos >= 0) {
                    showCharMenu(pos);
                }
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                // 用 onSingleTapUp 而不是 onSingleTapConfirmed：后者要等 300ms 确认不是双击，
                // 翻页会有明显延迟；onSingleTapUp 在抬起瞬间就给结果，长按已被系统吃掉不会误触发
                if (mIsTurning || mDragBegun) {
                    // 拖动起手阈值（4dp）小于系统 touch slop，手滑一下会同时命中点按，必须挡掉
                    return true;
                }
                int linkChapter = mContentView.hitTestLink(e.getX(), e.getY());
                if (linkChapter >= 0) {
                    jumpToTocLink(linkChapter);
                    return true;
                }
                if (mSettings.isPrecise()) {
                    // 点字不翻页：点到正文单元格就拦下，汉字弹单字菜单，标点等非汉字不动作
                    int pos = mContentView.hitTestCell(e.getX(), e.getY());
                    if (pos >= 0) {
                        if (pos < mChapterText.length()
                                && PinyinEngine.isCjk(mChapterText.charAt(pos))) {
                            showCharMenu(pos);
                        }
                        return true;
                    }
                }
                onScreenTap(e.getX());
                return true;
            }
        });
        mContentView.setOnTouchListener((v, e) -> {
            mGesture.onTouchEvent(e);
            handleDrag(e);
            return true;
        });
    }

    /**
     * 跟手拖动翻页：手指滑到哪，纸页就翻到哪。
     *
     * 与点击翻页共用同一套 TurnLayer：起手时把当前页与目标页各渲一张位图，
     * 之后只改进度。位移不到 DRAG_START_PX 不算拖动（那是点按，交给 GestureDetector）。
     * 跨章同样起手，目标页取下一章第一页 / 上一章最后一页。
     */
    private void handleDrag(MotionEvent e) {
        if (mPages.isEmpty()) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = e.getX();
                mDownY = e.getY();
                mDownAt = SystemClock.uptimeMillis();
                mDragBegun = false;
                break;
            case MotionEvent.ACTION_MOVE:
                // 已经起手就继续跟手；没起手且没在播动画时才尝试起手
                // （tryBeginDrag 会把 mIsTurning 置真，所以这两个判断的顺序不能反）
                if (!mDragBegun && !mIsTurning) {
                    tryBeginDrag(e.getX(), e.getY(), density);
                }
                if (mDragBegun) {
                    updateDrag(e.getX(), e.getY());
                }
                break;
            case MotionEvent.ACTION_UP:
                if (mDragBegun) {
                    settleDrag(e.getX(), e.getY());
                }
                mDragBegun = false;
                break;
            case MotionEvent.ACTION_CANCEL:
                // 手势被系统打断（来电、通知栏拉下）：一律回弹，不按当前位移判完成
                if (mDragBegun) {
                    animateTurn(dragProgressOf(e.getX()), 0f, PageFlip.CANCEL_TURN_MS, false);
                }
                mDragBegun = false;
                break;
            default:
                break;
        }
    }

    private void tryBeginDrag(float x, float y, float density) {
        if (!PageFlip.isSwipeTurn(mSettings.getTurnMode())) {
            return;
        }
        float dx = x - mDownX;
        float dy = y - mDownY;
        // 起手阈值取「小程序 4dp」与「系统 touch slop」里更大的那个：
        // 低于 touch slop 的位移在系统眼里还是点击，这时起手会让轻点也闪一下纸页
        float threshold = Math.max(PageFlip.DRAG_START_PX * density,
                ViewConfiguration.get(this).getScaledTouchSlop());
        if (Math.abs(dx) < threshold || Math.abs(dx) <= Math.abs(dy)) {
            return;
        }
        boolean isReverse = mSettings.isSwipeReverse();
        String dir = PageFlip.swipeDir(dx, isReverse);
        String anim = PageFlip.effectiveAnim(mSettings.getPageAnim(), mSettings.getFontSize());
        if (PageFlip.ANIM_NONE.equals(anim)) {
            return;
        }
        int target = PageFlip.DIR_NEXT.equals(dir) ? mPageIndex + 1 : mPageIndex - 1;
        int targetChapter = mChapterIndex;
        if (target < 0 || target >= mPages.size()) {
            // 跨章：目标页取下一章第一页 / 上一章最后一页
            targetChapter = PageFlip.DIR_NEXT.equals(dir) ? mChapterIndex + 1 : mChapterIndex - 1;
            if (targetChapter < 0 || targetChapter >= mChapters.size()) {
                return;
            }
            List<LayoutEngine.Page> pages = pagesOfChapter(targetChapter);
            if (pages.isEmpty()) {
                return;
            }
            target = PageFlip.DIR_NEXT.equals(dir) ? 0 : pages.size() - 1;
        }
        int width = mContentView.getWidth();
        int height = mContentView.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        String visual = PageFlip.visualDir(dir, isReverse);
        if (!mContentView.beginTurn(linesOfChapterPage(targetChapter, target), visual, anim)) {
            return;
        }
        stopSpeakIfNeeded();
        mIsTurning = true;
        mDragDir = visual;
        mTurnTargetChapter = targetChapter;
        mTurnTargetPage = target;
        mDragBegun = true;
    }

    private void updateDrag(float x, float y) {
        mContentView.setTurnProgress(dragProgressOf(x));
        int height = mContentView.getHeight();
        mContentView.setTurnFingerFrac(height > 0 ? y / height : 0.5f);
    }

    /** 当前手指位置对应的翻页进度 0~1 */
    private float dragProgressOf(float x) {
        float effectiveDx = PageFlip.effectiveDxFor(mDragDir, x - mDownX);
        return PageFlip.dragProgress(effectiveDx, mContentView.getWidth());
    }

    /** 松手：够远就补完到终点，不够就回弹 */
    private void settleDrag(float x, float y) {
        float effectiveDx = PageFlip.effectiveDxFor(mDragDir, x - mDownX);
        float progress = dragProgressOf(x);
        float elapsed = Math.max(0f, SystemClock.uptimeMillis() - mDownAt);
        boolean isCommit = PageFlip.shouldCommitTurn(progress, Math.abs(effectiveDx), elapsed);
        if (isCommit) {
            animateTurn(progress, 1f, PageFlip.SETTLE_TURN_MS, true);
        } else {
            animateTurn(progress, 0f, PageFlip.CANCEL_TURN_MS, false);
        }
    }

    /** 把进度从 from 补到 to，到位后按 commit 决定落到目标页还是拆掉动画层 */
    private void animateTurn(float from, float to, int maxMs, boolean commit) {
        if (Math.abs(to - from) < 0.0001f) {
            // 没位移可补（进度正好在端点），直接收尾，别空跑一帧动画
            mTurnCommit = commit;
            finishTurnAnim();
            return;
        }
        float frac = Math.min(1f, Math.abs(to - from));
        mTurnDuration = Math.max(140, Math.round(maxMs * Math.max(0.2f, frac)));
        mTurnFrom = from;
        mTurnTo = to;
        mTurnCommit = commit;
        mTurnStartAt = SystemClock.uptimeMillis();
        scheduleTurnFrame();
    }

    /**
     * 点屏幕：按窗口宽三等分。
     * 左 1/3 上一页、右 1/3 下一页、中间 1/3 呼出顶栏（顶栏已显示或关闭自动隐藏时直接打开设置）。
     * 翻页方式为「仅滑动」时点左右两侧不翻页。
     */
    private void onScreenTap(float x) {
        float w = mContentView.getWidth();
        if (w <= 0f) {
            return;
        }
        if (PageFlip.isCenterZone(x, w)) {
            onCenterTap();
            return;
        }
        if (!PageFlip.isTapTurn(mSettings.getTurnMode())) {
            return;
        }
        if (mIsTopBarShown && mSettings.isTopBarAutoHide()) {
            // 顶栏开着时点两侧只收顶栏，不翻页，免得误翻
            hideTopBar();
            return;
        }
        turnPage(PageFlip.tapDir(x, w));
    }

    /** 点中部：自动隐藏模式下先呼出顶栏，顶栏已显示再点就打开设置；固定顶栏模式直接开设置 */
    private void onCenterTap() {
        if (!mSettings.isTopBarAutoHide()) {
            showSettings();
            return;
        }
        if (!mIsTopBarShown) {
            showTopBar();
            return;
        }
        showSettings();
    }

    /** 后台读正文并解析目录，完成后回主线程排版上屏 */
    private void startLoadBook(long openAt) {
        mPageLabel.setText(R.string.opening);
        new Thread(() -> {
            long tStart = SystemClock.uptimeMillis();
            String text = mBookService.readBookText(mBook.mId);
            long tRead = SystemClock.uptimeMillis();
            List<Chapter> chapters = ChapterResolver.forReader(mBookService, mBook.mId, text);
            long tParse = SystemClock.uptimeMillis();
            // 预热失败不能让线程静默退出，否则界面永远停在空白页
            try {
                mEngine.annotate("预热", new PinyinEngine.Options());
            } catch (RuntimeException e) {
                TtsLog.w(TAG, "warmup failed: " + e);
            }
            if (isFinishing() || isDestroyed()) {
                return;
            }
            long readMs = tRead - tStart;
            long parseMs = tParse - tRead;
            runOnUiThread(() -> loadBook(openAt, text, chapters, readMs, parseMs));
            // 书内目录页链接在后台识别，识别完刷新当前页
            try {
                List<TocLinks.Link> links = TocLinks.build(text, chapters);
                if (!isFinishing() && !isDestroyed()) {
                    runOnUiThread(() -> applyTocLinks(links));
                }
            } catch (RuntimeException e) {
                TtsLog.w(TAG, "toc links failed: " + e);
            }
            // 字典预热放最后，不挡首屏
            try {
                mDict.warmUp();
            } catch (RuntimeException e) {
                TtsLog.w(TAG, "dict warmup failed: " + e);
            }
        }, "reader-warmup").start();
    }

    private void loadBook(long openAt, String text, List<Chapter> chapters, long readMs, long parseMs) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        long tLayout = SystemClock.uptimeMillis();
        mFullText = text;
        mChapters = chapters;
        syncChapterCount();
        if (mChapters.isEmpty()) {
            TtsLog.i(TAG, "loadBook chars=" + text.length() + " chapters=0 id=" + mBook.mId);
            Toast.makeText(this, "这本书没有解析出内容", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        syncTotalChars(text.length());
        BookService.Progress progress = mBookService.getProgress(mBook.mId);
        mChapterIndex = Math.min(Math.max(0, progress.mChapterIndex), mChapters.size() - 1);
        mIsBookLoaded = true;
        loadChapter(mChapterIndex, progress.mCharOffset);
        long tRender = SystemClock.uptimeMillis();
        TtsLog.i(TAG, "loadBook chars=" + text.length() + " chapters=" + mChapters.size()
                + " id=" + mBook.mId + " read=" + readMs + "ms parse=" + parseMs + "ms layout="
                + (tRender - tLayout) + "ms total=" + (tRender - openAt) + "ms");
        mHandler.postDelayed(mPreloadTask, PRELOAD_TTS_DELAY_MS);
    }

    /**
     * 进度百分比的分母是全书字数，书架里存的 totalChars 可能因为旧版数据损坏变成 0
     * 或错值（百分比会一直 0 或乱跳）。打开书时以刚解析出来的正文长度为准，对不上就回写。
     */
    private void syncTotalChars(int totalChars) {
        if (totalChars <= 0 || totalChars == mBook.mTotalChars) {
            return;
        }
        mBook.mTotalChars = totalChars;
        Map<String, Object> patch = new HashMap<>();
        patch.put("totalChars", totalChars);
        mBookService.updateBook(mBook.mId, patch);
    }

    /**
     * 标题判定规则更新后，老书的章数可能跟书架里存的不一致：
     * 解析出的章数变了就回写 books.json，书架下次刷新显示新章数。
     */
    private void syncChapterCount() {
        int count = mChapters.size();
        if (count == mBook.mChapterCount) {
            return;
        }
        mBook.mChapterCount = count;
        Map<String, Object> patch = new HashMap<>();
        patch.put("chapterCount", count);
        mBookService.updateBook(mBook.mId, patch);
    }

    /**
     * 模型就绪且已有可用音色（内置女声/男声或用户录的）时预装载。
     * 模型常驻约 250MB，装载约 1.8 秒；有音色说明大概率会点朗读，把装载耗时提前吃掉才划算。
     */
    private void preloadTts() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (!mTts.isModelReady() || mTts.isModelLoaded()) {
            return;
        }
        if (mTts.voices().latest() == null) {
            // 没有任何音色（内置音频也没拷到）就先不占内存
            return;
        }
        TtsLog.i(TAG, "preload tts requested");
        mTts.preload(new TtsController.Listener() {
            @Override
            public void onDownload(int percent) {
                // 预装载不涉及下载
            }

            @Override
            public void onLoading() {
                // 预装载静默进行，不打扰阅读
            }

            @Override
            public void onModelReady() {
                // 装载完就可以直接朗读，无需提示
            }

            @Override
            public void onSentence(int index, int total, String text) {
                // 预装载不涉及播放
            }

            @Override
            public void onSentenceAt(int chapterIndex, int start, int end, int durationMs,
                                     int leadMs) {
                // 预装载不涉及播放
            }

            @Override
            public void onDone() {
                // 预装载不涉及读完
            }

            @Override
            public void onError(String message) {
                // 预装载失败不影响阅读，等用户点朗读时再报错
                TtsLog.w(TAG, "预装载朗读模型失败：" + message);
            }
        });
    }

    /** 载入章节并重排，charOffset 为章内字符偏移；缓存里有该章排版时直接复用 */
    private void loadChapter(int chapterIndex, int charOffset) {
        int idx = Math.min(Math.max(0, chapterIndex), mChapters.size() - 1);
        List<LayoutEngine.Page> cached = idx == mChapterIndex ? null : mPageCache.get(idx);
        if (cached != null) {
            int page = LayoutEngine.pageIndexOf(cached, Math.max(0, charOffset));
            if (switchToCachedChapter(idx, page)) {
                return;
            }
        }
        mChapterIndex = idx;
        mChapterText = chapterTextOf(mChapterIndex);
        repaginate(charOffset);
    }

    /** 取某章正文 */
    private String chapterTextOf(int chapterIndex) {
        Chapter chapter = mChapters.get(chapterIndex);
        String full = mFullText.isEmpty() ? mBookService.readBookText(mBook.mId) : mFullText;
        int start = Math.min(chapter.mCharStart, full.length());
        int end = Math.min(chapter.mCharEnd, full.length());
        String text = full.substring(start, Math.max(start, end));
        Map<Integer, String> fixes = mTypoCache.get(chapterIndex);
        if (fixes == null) {
            fixes = mBookService.typoFixesOf(mBook.mId, chapterIndex);
            mTypoCache.put(chapterIndex, fixes);
        }
        return BookService.applyTypoFixes(text, fixes);
    }

    /** 按当前设置重排本章，定位到包含 charOffset 的页 */
    private void repaginate(int charOffset) {
        mCap = buildCapacity();
        mPageCache.clear();
        mLineCache.clear();
        mManualCache.clear();
        mTypoCache.clear();
        mPrefetchGen++;
        Chapter chapter = mChapters.get(mChapterIndex);
        ChapterLayout layout = layoutChapter(mChapterIndex, chapter.mTitle, mChapterText,
                mCap, mBook.mId, mTocLinks);
        mLineDefs = layout.mLines;
        mPages = layout.mPages;
        mManualPinyin = layout.mManual;
        mPageIndex = LayoutEngine.pageIndexOf(mPages, Math.max(0, charOffset));
        render();
        prefetchNeighbor();
    }

    /** 排一章：行定义、分页与手动注音；书内目录条目按链接区间整条折行、不拆页 */
    private ChapterLayout layoutChapter(int chapterIndex, String title, String text,
                                        LayoutEngine.Capacity cap, String bookId,
                                        List<TocLinks.Link> links) {
        int titleParagraphs = LayoutEngine.titleBlockParagraphs(text, title);
        boolean isTitleFirst = !ChapterBuilder.FRONT_TOC_TITLE.equals(title);
        int base = chapterIndex >= 0 && chapterIndex < mChapters.size()
                ? mChapters.get(chapterIndex).mCharStart : 0;
        List<int[]> ranges = linkRangesOf(links, base, base + text.length(), text.length());
        List<LayoutEngine.Line> lines = LayoutEngine.wrapLines(text, cap, -1, false, isTitleFirst,
                titleParagraphs, ranges);
        List<LayoutEngine.Page> pages = LayoutEngine.splitPages(text, cap, lines);
        Map<Integer, String> manual = mBookService.manualPinyinOf(bookId, chapterIndex);
        return new ChapterLayout(lines, pages, manual);
    }

    /** 把全书目录链接裁到本章，换算成章内字符区间（升序、互不重叠）；没有返回 null */
    private static List<int[]> linkRangesOf(List<TocLinks.Link> links, int chapterBase,
                                            int chapterEnd, int textLen) {
        if (links == null || links.isEmpty()) {
            return null;
        }
        List<int[]> out = new ArrayList<>();
        for (TocLinks.Link link : links) {
            if (link.mEnd <= chapterBase || link.mStart >= chapterEnd) {
                continue;
            }
            int start = Math.max(0, link.mStart - chapterBase);
            int end = Math.min(textLen, link.mEnd - chapterBase);
            if (end > start) {
                out.add(new int[]{start, end});
            }
        }
        return out.isEmpty() ? null : out;
    }

    /** 后台预排当前章的相邻两章 */
    private void prefetchNeighbor() {
        prefetchAround(mChapterIndex);
    }

    /** 后台预排某章前后各一章，翻章时直接命中缓存 */
    private void prefetchAround(int center) {
        if (mChapters.isEmpty() || mFullText.isEmpty() || mCap == null
                || mPrefetchExecutor.isShutdown()) {
            return;
        }
        int gen = mPrefetchGen;
        LayoutEngine.Capacity cap = mCap;
        String fullText = mFullText;
        String bookId = mBook.mId;
        List<TocLinks.Link> links = mTocLinks;
        for (int delta = 1; delta >= -1; delta -= 2) {
            int chapterIndex = center + delta;
            if (chapterIndex < 0 || chapterIndex >= mChapters.size()
                    || chapterIndex == mChapterIndex || mPageCache.containsKey(chapterIndex)) {
                continue;
            }
            Chapter chapter = mChapters.get(chapterIndex);
            mPrefetchExecutor.execute(
                    () -> prefetchChapter(gen, chapterIndex, chapter, cap, fullText, bookId, links));
        }
    }

    /** 后台排一章，排完交回主线程写入缓存 */
    private void prefetchChapter(int gen, int chapterIndex, Chapter chapter,
                                 LayoutEngine.Capacity cap, String fullText, String bookId,
                                 List<TocLinks.Link> links) {
        if (gen != mPrefetchGen) {
            return;
        }
        int start = Math.min(chapter.mCharStart, fullText.length());
        int end = Math.min(chapter.mCharEnd, fullText.length());
        String text = BookService.applyTypoFixes(fullText.substring(start, Math.max(start, end)),
                mBookService.typoFixesOf(bookId, chapterIndex));
        ChapterLayout layout = layoutChapter(chapterIndex, chapter.mTitle, text, cap, bookId, links);
        mHandler.post(() -> onPrefetched(gen, chapterIndex, layout));
    }

    /** 后台预排结果回到主线程，代号相符且该章尚未缓存才放入 */
    private void onPrefetched(int gen, int chapterIndex, ChapterLayout layout) {
        if (gen != mPrefetchGen || isFinishing() || isDestroyed()
                || chapterIndex == mChapterIndex || mPageCache.containsKey(chapterIndex)) {
            return;
        }
        mPageCache.put(chapterIndex, layout.mPages);
        mLineCache.put(chapterIndex, layout.mLines);
        mManualCache.put(chapterIndex, layout.mManual);
    }

    /** 某章的排版结果：行定义、分页与手动注音 */
    private static class ChapterLayout {
        final List<LayoutEngine.Line> mLines;
        final List<LayoutEngine.Page> mPages;
        final Map<Integer, String> mManual;

        ChapterLayout(List<LayoutEngine.Line> lines, List<LayoutEngine.Page> pages,
                      Map<Integer, String> manual) {
            mLines = lines;
            mPages = pages;
            mManual = manual;
        }
    }

    private LayoutEngine.Capacity buildCapacity() {
        int viewWidth = mContentView.getWidth();
        int widthPx = viewWidth > 0
                ? viewWidth
                : getResources().getDisplayMetrics().widthPixels;
        // 正文现在铺满整屏，系统栏与刘海占位算在 View 内边距里，可用高度要扣掉上下内边距
        int heightPx = mContentView.getHeight() > 0
                ? mContentView.getHeight() - mContentView.getPaddingTop()
                - mContentView.getPaddingBottom()
                : getResources().getDisplayMetrics().heightPixels / 2;
        // 布局已给正文左右 padding，容量里按 View 内边距扣，避免二次扣减
        float paddingPx = mContentView.getPaddingLeft();
        return LayoutEngine.calcCapacity(widthPx, mSettings.getFontSize(),
                Theme.titleFontSizeOf(mSettings.getFontSize()), heightPx,
                mSettings.getPyLevel(), mSettings.getLineHeight(), mSettings.isIndentOn(), paddingPx);
    }

    /** 取某一页的渲染行（翻页动画要提前把目标页画出来） */
    private List<RubyLine> linesOfPage(int pageIndex) {
        if (mPages.isEmpty() || mCap == null) {
            return new ArrayList<>();
        }
        LayoutEngine.Page page = mPages.get(Math.min(Math.max(0, pageIndex), mPages.size() - 1));
        return buildRubyLines(mChapterText, mLineDefs, mManualPinyin, page, mChapterIndex);
    }

    /** 取某章某页的渲染行（跨章翻页动画要提前把目标章的目标页画出来） */
    private List<RubyLine> linesOfChapterPage(int chapterIndex, int pageIndex) {
        if (chapterIndex == mChapterIndex) {
            return linesOfPage(pageIndex);
        }
        List<LayoutEngine.Page> pages = pagesOfChapter(chapterIndex);
        List<LayoutEngine.Line> lines = mLineCache.get(chapterIndex);
        if (pages.isEmpty() || lines == null || mCap == null) {
            return new ArrayList<>();
        }
        LayoutEngine.Page page = pages.get(Math.min(Math.max(0, pageIndex), pages.size() - 1));
        Map<Integer, String> manual = mManualCache.get(chapterIndex);
        if (manual == null) {
            manual = mBookService.manualPinyinOf(mBook.mId, chapterIndex);
            mManualCache.put(chapterIndex, manual);
        }
        return buildRubyLines(chapterTextOf(chapterIndex), lines, manual, page, chapterIndex);
    }

    /** 按页区间注音并组装成渲染行，按章下标匹配书内目录页链接 */
    private List<RubyLine> buildRubyLines(String text, List<LayoutEngine.Line> lines,
                                          Map<Integer, String> manual, LayoutEngine.Page page,
                                          int chapterIndex) {
        String pageText = text.substring(
                Math.min(page.mStart, text.length()),
                Math.min(page.mEnd, text.length()));
        PinyinEngine.Options options = new PinyinEngine.Options();
        options.mLevel = mSettings.getPyLevel();
        options.mManual = manual;
        options.mOffsetBase = page.mStart;
        options.mIsOnce = mSettings.isOncePerPage();
        List<PinyinEngine.Segment> segments = mEngine.annotate(pageText, options);
        TocLinks.Cursor cursor = mTocLinks.isEmpty() ? null : new TocLinks.Cursor(mTocLinks);
        int chapterBase = chapterIndex >= 0 && chapterIndex < mChapters.size()
                ? mChapters.get(chapterIndex).mCharStart : 0;
        return RubyLine.build(segments, lines, page.mLineFrom, page.mLineTo, mCap, cursor, chapterBase);
    }

    /** 后台识别出的书内目录页链接生效：当前章有链接就按链接重排并停在原页 */
    private void applyTocLinks(List<TocLinks.Link> links) {
        mTocLinks = links == null ? new ArrayList<>() : links;
        TtsLog.i(TAG, "tocLinks count=" + mTocLinks.size());
        if (mTocLinks.isEmpty() || mChapters.isEmpty() || mPages.isEmpty()) {
            return;
        }
        Chapter chapter = mChapters.get(mChapterIndex);
        for (TocLinks.Link link : mTocLinks) {
            if (link.mEnd > chapter.mCharStart && link.mStart < chapter.mCharEnd) {
                repaginate(currentCharOffset());
                return;
            }
        }
    }

    private void render() {
        if (mPages.isEmpty() || mCap == null) {
            return;
        }
        mPageIndex = Math.min(Math.max(0, mPageIndex), mPages.size() - 1);
        LayoutEngine.Page page = mPages.get(mPageIndex);
        Chapter chapter = mChapters.get(mChapterIndex);
        mContentView.setPage(linesOfPage(mPageIndex), mCap);
        refreshSpeechHighlight();

        int globalOffset = chapter.mCharStart + page.mStart;
        double percent = mBook.mTotalChars > 0 ? (double) globalOffset / mBook.mTotalChars * 100 : 0;
        mChapterLabel.setText(chapter.mTitle);
        mBookLabel.setText(mBook.mTitle);
        refreshBookmarkBtn();
        // 朗读中保留「朗读 n/m」进度，不被翻页标签覆盖
        if (!mIsSpeaking && !mTts.isPlaying()) {
            updatePageLabel(percent);
        }

        BookService.Progress progress = new BookService.Progress();
        progress.mChapterIndex = mChapterIndex;
        progress.mCharOffset = page.mStart;
        progress.mPercent = percent;
        mBookService.saveProgress(mBook.mId, progress);
    }

    /** 写页码标签「n/m · 百分比」 */
    private void updatePageLabel(double percent) {
        mPageLabel.setText(String.format(Locale.ROOT, "%d/%d · %.1f%%",
                mPageIndex + 1, mPages.size(), percent));
    }

    /** 停止朗读后把页码标签从「朗读 n/m」改回「n/m · 百分比」 */
    private void refreshPageLabel() {
        if (mPages.isEmpty() || mChapters.isEmpty() || mBook == null) {
            return;
        }
        LayoutEngine.Page page = mPages.get(Math.min(Math.max(0, mPageIndex), mPages.size() - 1));
        int globalOffset = mChapters.get(mChapterIndex).mCharStart + page.mStart;
        double percent = mBook.mTotalChars > 0 ? (double) globalOffset / mBook.mTotalChars * 100 : 0;
        updatePageLabel(percent);
    }

    /**
     * 翻一页：本章内与跨章都走翻页动画，无动画档直接换页。
     * 动画档位由设置决定：slide 平推 / curl 翻卷；超大字号自动降级为无动画。
     */
    private void turnPage(String dir) {
        turnPage(dir, dir);
    }

    /** 翻一页：dir 决定翻到哪一页，visualDir 决定纸页往哪边动 */
    private void turnPage(String dir, String visualDir) {
        if (mIsTurning || mPages.isEmpty()) {
            return;
        }
        stopSpeakIfNeeded();
        boolean isNext = PageFlip.DIR_NEXT.equals(dir);
        int targetPage = isNext ? mPageIndex + 1 : mPageIndex - 1;
        String anim = PageFlip.effectiveAnim(mSettings.getPageAnim(), mSettings.getFontSize());
        if (targetPage >= 0 && targetPage < mPages.size()) {
            if (PageFlip.ANIM_NONE.equals(anim)) {
                mPageIndex = targetPage;
                render();
                return;
            }
            startTurnAnim(visualDir, mChapterIndex, targetPage, anim);
            return;
        }
        int targetChapter = isNext ? mChapterIndex + 1 : mChapterIndex - 1;
        if (targetChapter < 0 || targetChapter >= mChapters.size()) {
            Toast.makeText(this, isNext ? "已是最后一页" : "已是第一页", Toast.LENGTH_SHORT).show();
            return;
        }
        if (PageFlip.ANIM_NONE.equals(anim)) {
            long tTurn = SystemClock.uptimeMillis();
            int fromChapter = mChapterIndex;
            loadChapter(targetChapter, isNext ? 0 : Integer.MAX_VALUE);
            logTurnChapter(fromChapter, targetChapter, 0, 0, SystemClock.uptimeMillis() - tTurn, tTurn);
            if (isNext) {
                Toast.makeText(this, mChapters.get(targetChapter).mTitle,
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }
        long tTurn = SystemClock.uptimeMillis();
        List<LayoutEngine.Page> pages = pagesOfChapter(targetChapter);
        long layoutMs = SystemClock.uptimeMillis() - tTurn;
        if (pages.isEmpty()) {
            int fromChapter = mChapterIndex;
            loadChapter(targetChapter, isNext ? 0 : Integer.MAX_VALUE);
            logTurnChapter(fromChapter, targetChapter, 0, 0, SystemClock.uptimeMillis() - tTurn, tTurn);
            return;
        }
        if (isNext) {
            Toast.makeText(this, mChapters.get(targetChapter).mTitle, Toast.LENGTH_SHORT).show();
        }
        mTurnFromChapter = mChapterIndex;
        mTurnAt = tTurn;
        mTurnLayoutMs = layoutMs;
        startTurnAnim(visualDir, targetChapter, isNext ? 0 : pages.size() - 1, anim);
    }

    /** 打一条跨章翻页耗时：layout 排目标章、preview 渲目标页位图、land 动画结束落页、total 起手到落页 */
    private void logTurnChapter(int fromChapter, int toChapter, long layoutMs, long previewMs,
                                long landMs, long startAt) {
        TtsLog.i(TAG, "turnChapter from=" + fromChapter + " to=" + toChapter + " layout=" + layoutMs
                + "ms preview=" + previewMs + "ms land=" + landMs + "ms block="
                + (layoutMs + previewMs + landMs) + "ms total="
                + (SystemClock.uptimeMillis() - startAt) + "ms");
    }

    /** 起手翻页动画：先把当前页与目标页各渲成一张位图，再逐帧推进度 */
    private void startTurnAnim(String dir, int chapterIndex, int targetPage, String anim) {
        int width = mContentView.getWidth();
        int height = mContentView.getHeight();
        long tPreview = SystemClock.uptimeMillis();
        boolean began = width > 0 && height > 0
                && mContentView.beginTurn(linesOfChapterPage(chapterIndex, targetPage), dir, anim);
        if (mTurnAt > 0) {
            mTurnPreviewMs = SystemClock.uptimeMillis() - tPreview;
        }
        if (!began) {
            landOnPage(chapterIndex, targetPage);
            return;
        }
        mIsTurning = true;
        mTurnTargetChapter = chapterIndex;
        mTurnTargetPage = targetPage;
        animateTurn(0f, 1f,
                PageFlip.ANIM_CURL.equals(anim) ? PageFlip.TAP_CURL_MS : PageFlip.TAP_TURN_MS, true);
    }

    /** 落到某章某页：跨章时复用缓存里的排版，缓存未命中再切章重排 */
    private void landOnPage(int chapterIndex, int targetPage) {
        if (chapterIndex != mChapterIndex) {
            long tLand = SystemClock.uptimeMillis();
            List<LayoutEngine.Page> pages = pagesOfChapter(chapterIndex);
            if (!switchToCachedChapter(chapterIndex, targetPage)) {
                int offset = pages.isEmpty() ? 0 : pages.get(
                        Math.min(Math.max(0, targetPage), pages.size() - 1)).mStart;
                loadChapter(chapterIndex, offset);
            }
            if (mTurnAt > 0) {
                logTurnChapter(mTurnFromChapter, chapterIndex, mTurnLayoutMs, mTurnPreviewMs,
                        SystemClock.uptimeMillis() - tLand, mTurnAt);
                resetTurnStat();
            }
            return;
        }
        mPageIndex = targetPage;
        render();
    }

    /** 用缓存里的排版切到目标章并把原章存回缓存，命中返回 true */
    private boolean switchToCachedChapter(int chapterIndex, int targetPage) {
        List<LayoutEngine.Page> pages = mPageCache.remove(chapterIndex);
        List<LayoutEngine.Line> lines = mLineCache.remove(chapterIndex);
        Map<Integer, String> manual = mManualCache.remove(chapterIndex);
        if (pages == null || lines == null || pages.isEmpty()) {
            return false;
        }
        if (manual == null) {
            manual = mBookService.manualPinyinOf(mBook.mId, chapterIndex);
        }
        mPageCache.put(mChapterIndex, mPages);
        mLineCache.put(mChapterIndex, mLineDefs);
        mManualCache.put(mChapterIndex, mManualPinyin);
        mChapterIndex = chapterIndex;
        mChapterText = chapterTextOf(chapterIndex);
        mPages = pages;
        mLineDefs = lines;
        mManualPinyin = manual;
        mPageIndex = Math.min(Math.max(0, targetPage), pages.size() - 1);
        render();
        prefetchNeighbor();
        return true;
    }

    /** 跨章翻页统计归零，下一次翻页重新计时 */
    private void resetTurnStat() {
        mTurnFromChapter = -1;
        mTurnAt = -1;
        mTurnLayoutMs = 0;
        mTurnPreviewMs = 0;
    }

    private void scheduleTurnFrame() {
        mTurnFrame = new Runnable() {
            @Override
            public void run() {
                long elapsed = SystemClock.uptimeMillis() - mTurnStartAt;
                float k = Math.min(1f, elapsed / (float) mTurnDuration);
                float eased = k < 0.5f ? 2f * k * k : 1f - (float) Math.pow(-2f * k + 2f, 2f) / 2f;
                mContentView.setTurnProgress(mTurnFrom + (mTurnTo - mTurnFrom) * eased);
                if (k < 1f) {
                    mHandler.postDelayed(this, 16);
                    return;
                }
                finishTurnAnim();
            }
        };
        mHandler.post(mTurnFrame);
    }

    private void finishTurnAnim() {
        mIsTurning = false;
        if (mTurnFrame != null) {
            mHandler.removeCallbacks(mTurnFrame);
            mTurnFrame = null;
        }
        mContentView.endTurn();
        if (mTurnCommit) {
            landOnPage(mTurnTargetChapter, mTurnTargetPage);
        }
        // 回弹时页面从未变过，只需把动画层拆掉
    }

    /** 手动翻页时停掉朗读，否则会继续念已经翻过去的内容 */
    private void stopSpeakIfNeeded() {
        if (mAutoTurner != null) {
            mAutoTurner.cancel();
        }
        if (mIsSpeaking || (mTts != null && mTts.isPlaying())) {
            mTts.stop();
            setSpeaking(false);
        }
    }

    /** 点书内目录页链接：跳到对应章节开头 */
    private void jumpToTocLink(int chapterIndex) {
        if (chapterIndex < 0 || chapterIndex >= mChapters.size()) {
            return;
        }
        stopSpeakIfNeeded();
        Toast.makeText(this, "跳到 " + mChapters.get(chapterIndex).mTitle, Toast.LENGTH_SHORT).show();
        loadChapter(chapterIndex, 0);
    }

    /** 单字菜单：选候选读音、关闭本字注音、收进生字本、查字义、修订错别字 */
    private void showCharMenu(int charOffset) {
        if (charOffset < 0 || charOffset >= mChapterText.length()) {
            return;
        }
        char ch = mChapterText.charAt(charOffset);
        List<String> candidates = mEngine.candidatesOf(ch);
        List<String> items = new ArrayList<>();
        for (String py : candidates) {
            items.add("读作 " + py);
        }
        items.add("不注音");
        items.add(mVocab.has(ch) ? "已在生字本" : "收进生字本");
        items.add("查字义");
        items.add("修订错别字（改这个字）");
        String title = ch + "（" + (candidates.isEmpty() ? "无读音" : join(candidates)) + "）";
        showThemed(new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items.toArray(new String[0]), (dialog, which) -> {
                    if (which < candidates.size()) {
                        applyManualPinyin(charOffset, candidates.get(which));
                    } else if (which == candidates.size()) {
                        applyManualPinyin(charOffset, PinyinEngine.Options.MANUAL_OFF);
                    } else if (which == candidates.size() + 1) {
                        addToVocab(ch, charOffset);
                    } else if (which == candidates.size() + 2) {
                        showCharDef(ch);
                    } else if (which == candidates.size() + 3) {
                        showTypoDialog(ch, charOffset);
                    }
                })
                .create());
    }

    /** 修订错别字：输入一个替换字，等长替换后重排本章 */
    private void showTypoDialog(char ch, int charOffset) {
        View panel = getLayoutInflater().inflate(R.layout.dialog_typo_edit, null);
        EditText input = panel.findViewById(R.id.typoInput);
        TextView sub = panel.findViewById(R.id.dialogSubLabel);
        sub.setText("把「" + ch + "」改成（一字换一字，目录与进度不受影响）");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("修订错别字")
                .setView(panel)
                .setPositiveButton("保存", (d, which) -> applyTypoFix(ch, charOffset,
                        input.getText().toString()))
                .setNegativeButton("取消", null)
                .setNeutralButton("恢复原字", (d, which) -> applyTypoFix(ch, charOffset, ""))
                .create();
        showThemed(dialog);
        input.requestFocus();
    }

    /** 写入或撤销错别字修订，空串表示恢复原字 */
    private void applyTypoFix(char from, int charOffset, String rawTo) {
        String to = rawTo == null ? "" : rawTo.trim();
        if (!to.isEmpty() && to.length() != 1) {
            Toast.makeText(this, "只能改一个字（一字换一字）", Toast.LENGTH_SHORT).show();
            return;
        }
        if (to.equals(String.valueOf(from))) {
            to = "";
        }
        mBookService.setTypoFix(mBook.mId, mChapterIndex, charOffset, to);
        mTypoCache.remove(mChapterIndex);
        mChapterText = chapterTextOf(mChapterIndex);
        repaginate(currentCharOffset());
        if (to.isEmpty()) {
            Toast.makeText(this, "已恢复原字：" + from, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "已修订：" + from + " → " + to, Toast.LENGTH_SHORT).show();
        }
    }

    /** 查字义：弹窗显示拼音、部首、笔画与释义；字典没收录时用拼音表与字形表兜底 */
    private void showCharDef(char ch) {
        DictData.Entry entry = mDict.lookup(ch);
        View panel = getLayoutInflater().inflate(R.layout.dialog_char_def, null);
        TextView sub = panel.findViewById(R.id.dialogSubLabel);
        TextView defView = panel.findViewById(R.id.charDefText);
        if (entry != null && !entry.mDef.isEmpty()) {
            sub.setText(defSummary(ch, entry));
            defView.setText(entry.mDef);
        } else {
            sub.setText(fallbackSummary(ch));
            defView.setText(fallbackText(ch));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(String.valueOf(ch))
                .setView(panel)
                .setPositiveButton("关闭", null);
        if (!mVocab.has(ch)) {
            builder.setNegativeButton("收进生字本", (d, w) -> addToVocab(ch, 0));
        }
        showThemed(builder.create());
    }

    /** 有释义时的副标题：拼音 · 部首 · 笔画 · 来源 */
    private String defSummary(char ch, DictData.Entry entry) {
        StringBuilder buf = new StringBuilder();
        if (!entry.mPinyin.isEmpty()) {
            buf.append(entry.mPinyin);
        }
        appendGlyph(buf, entry.mRadical, entry.mStrokes);
        buf.append(" · ").append(sourceName(mDict.sourceOf(ch)));
        return buf.toString();
    }

    /** 没释义时的副标题：拼音表的读音 · 字形表的部首笔画 · 字表等级 */
    private String fallbackSummary(char ch) {
        StringBuilder buf = new StringBuilder();
        String py = mPinyinData.lookup(ch);
        if (!py.isEmpty()) {
            buf.append(py);
        }
        String[] glyph = mDict.glyphOf(ch);
        if (glyph != null) {
            appendGlyph(buf, glyph[0], glyph[1]);
        }
        int level = mPinyinData.rareLevel(ch);
        buf.append(buf.length() > 0 ? " · " : "").append(RARE_LEVEL_NAMES[level]);
        return buf.toString();
    }

    /** 没释义时的正文：说明未收录，并指路到生字本补释义 */
    private String fallbackText(char ch) {
        String tail = mVocab.has(ch) ? "可在生字本里点它补充释义。" : "可先收进生字本，再补释义。";
        return "字典暂未收录「" + ch + "」的释义。" + tail;
    }

    /** 副标题里拼「部首 X · N 画」 */
    private static void appendGlyph(StringBuilder buf, String radical, String strokes) {
        if (!radical.isEmpty()) {
            buf.append(buf.length() > 0 ? " · " : "").append("部首 ").append(radical);
        }
        if (!strokes.isEmpty()) {
            buf.append(buf.length() > 0 ? " · " : "").append(strokes).append(" 画");
        }
    }

    /** 释义来源文案 */
    private static String sourceName(int source) {
        if (source == DictData.SOURCE_FULL) {
            return "新华字典";
        }
        if (source == DictData.SOURCE_SUPPLEMENT) {
            return "补充字典";
        }
        return "内置简表";
    }

    private void applyManualPinyin(int charOffset, String pinyin) {
        mBookService.setManualPinyin(mBook.mId, mChapterIndex, charOffset, pinyin);
        repaginate(currentCharOffset());
        if (mSettings.isAutoVocab() && pinyin != null && !PinyinEngine.Options.MANUAL_OFF.equals(pinyin)
                && charOffset >= 0 && charOffset < mChapterText.length()) {
            char ch = mChapterText.charAt(charOffset);
            if (PinyinEngine.isCjk(ch)) {
                boolean isNew = mVocab.add(ch, pinyin, mBook.mTitle);
                Toast.makeText(this, isNew ? "已记入生字本：" + ch : "生字本里已有：" + ch,
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** 把字收进生字本，拼音取当前渲染用的读音 */
    private void addToVocab(char ch, int charOffset) {
        String pinyin = mEngine.lookupPinyin(ch);
        if (pinyin.isEmpty()) {
            pinyin = mEngine.candidatesOf(ch).isEmpty() ? "" : mEngine.candidatesOf(ch).get(0);
        }
        boolean isNew = mVocab.add(ch, pinyin, mBook.mTitle);
        String msg = isNew ? "已收进生字本：" + ch : "生字本里已有：" + ch;
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private static String join(List<String> list) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                b.append(" / ");
            }
            b.append(list.get(i));
        }
        return b.toString();
    }

    /** 当前位置加/取消书签 */
    private void toggleBookmark() {
        if (mPages.isEmpty()) {
            return;
        }
        LayoutEngine.Page page = mPages.get(mPageIndex);
        String chapterTitle = mChapters.get(mChapterIndex).mTitle;
        if (mBookmark.hasAt(mBook.mId, mChapterIndex, page.mStart)) {
            mBookmark.removeAt(mBook.mId, mChapterIndex, page.mStart);
            refreshBookmarkBtn();
            Toast.makeText(this, "已取消本页书签", Toast.LENGTH_SHORT).show();
            return;
        }
        int end = Math.min(page.mEnd, mChapterText.length());
        String excerpt = mChapterText.substring(Math.min(page.mStart, end), end);
        double percent = mBook.mTotalChars > 0
                ? (double) (mChapters.get(mChapterIndex).mCharStart + page.mStart)
                / mBook.mTotalChars * 100
                : 0;
        mBookmark.add(mBook.mId, mChapterIndex, page.mStart, percent, chapterTitle, excerpt);
        refreshBookmarkBtn();
        Toast.makeText(this, "已加书签", Toast.LENGTH_SHORT).show();
    }

    /** 当前页有书签时按钮上带圆点 */
    private void refreshBookmarkBtn() {
        mBookmarkBtn.setText(hasBookmarkAtPage()
                ? getString(R.string.bookmark) + " ●" : getString(R.string.bookmark));
        styleTopBarButtons();
    }

    /** 按当前主题刷顶栏三个胶囊按钮：有书签 / 正在朗读用强调描边，其余普通描边（都是浅底深字） */
    private void styleTopBarButtons() {
        Theme.Palette palette = mSettings.palette();
        PillButton.style(mBookmarkBtn, palette, mBookmark != null && hasBookmarkAtPage(), true);
        PillButton.style(mSpeakBtn, palette, mIsSpeaking || (mTts != null && mTts.isPlaying()), true);
        PillButton.style(mSettingsBtn, palette, false, true);
    }

    /**
     * 书签面板：第一行固定是「本页加 / 取消书签」，下面列这本书的全部书签；
     * 点一条跳过去，长按一条确认删除。没有书签时也照样打开，不再只弹 Toast。
     */
    private void showBookmarkPicker() {
        List<BookmarkService.Bookmark> list = mBookmark.list(mBook.mId);
        List<String> names = new ArrayList<>();
        boolean isAtPage = hasBookmarkAtPage();
        names.add(isAtPage ? "－ 取消本页书签" : "＋ 在本页加书签");
        for (BookmarkService.Bookmark bookmark : list) {
            names.add(String.format(Locale.ROOT, "%s · %.1f%% · %s",
                    bookmark.mChapterTitle, bookmarkPercent(bookmark), bookmark.mExcerpt));
        }
        if (list.isEmpty()) {
            names.add(getString(R.string.bookmark_empty));
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("书签 · 共 " + list.size() + " 条")
                .setItems(names.toArray(new String[0]), null)
                .setNegativeButton("关闭", null)
                .create();
        dialog.setOnShowListener(d -> {
            ListView lv = dialog.getListView();
            lv.setOnItemClickListener((parent, view, position, id) -> {
                if (position == 0) {
                    toggleBookmark();
                    dialog.dismiss();
                    showBookmarkPicker();
                    return;
                }
                int index = position - 1;
                if (index >= 0 && index < list.size()) {
                    BookmarkService.Bookmark bookmark = list.get(index);
                    dialog.dismiss();
                    loadChapter(bookmark.mChapterIndex, bookmark.mCharOffset);
                }
            });
            lv.setOnItemLongClickListener((parent, view, position, id) -> {
                int index = position - 1;
                if (index < 0 || index >= list.size()) {
                    return true;
                }
                confirmDeleteBookmark(list.get(index), dialog);
                return true;
            });
        });
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /**
     * 书签的进度百分比：旧版数据损坏时存进去的 percent 是 0 或越界值，
     * 这里按「章节起始偏移 + 章内偏移」重算，位置本身是好的。
     */
    private double bookmarkPercent(BookmarkService.Bookmark bookmark) {
        if (bookmark.mPercent > 0 && bookmark.mPercent <= 100) {
            return bookmark.mPercent;
        }
        if (mChapters.isEmpty() || mFullText.isEmpty()) {
            return 0;
        }
        int index = Math.min(Math.max(0, bookmark.mChapterIndex), mChapters.size() - 1);
        Chapter chapter = mChapters.get(index);
        int offset = Math.min(Math.max(0, bookmark.mCharOffset), chapter.mCharEnd - chapter.mCharStart);
        return (double) (chapter.mCharStart + offset) / mFullText.length() * 100;
    }

    /** 当前页是否已有书签 */
    private boolean hasBookmarkAtPage() {
        if (mPages.isEmpty()) {
            return false;
        }
        return mBookmark.hasAt(mBook.mId, mChapterIndex, mPages.get(mPageIndex).mStart);
    }

    /** 长按书签：问一句再删 */
    private void confirmDeleteBookmark(BookmarkService.Bookmark bookmark, AlertDialog dialog) {
        showThemed(new AlertDialog.Builder(this)
                .setTitle("删除书签")
                .setMessage(bookmark.mChapterTitle + " · " + bookmark.mExcerpt)
                .setPositiveButton("删除", (d, w) -> {
                    mBookmark.remove(mBook.mId, bookmark.mId);
                    refreshBookmarkBtn();
                    dialog.dismiss();
                    showBookmarkPicker();
                })
                .setNegativeButton("取消", null)
                .create());
    }

    private void showChapterPicker() {
        if (mChapters.isEmpty()) {
            return;
        }
        ChapterPager pager = new ChapterPager(this, mChapters, mChapterIndex,
                chapterIndex -> loadChapter(chapterIndex, 0));
        pager.show();
    }

    /** 打开设置底部弹层（中部点击）：顶栏一并收起，别留在设置层后面 */
    private void showSettings() {
        hideTopBar();
        mSettingsSheet.show();
    }

    /** 字库面板：选系统默认、选已导入字体、导入新字体、删字体 */
    private void showFontPicker() {
        List<FontService.Font> fonts = mFonts.list();
        List<String> names = new ArrayList<>();
        names.add("系统默认" + ("system".equals(mSettings.getFontFamily()) ? " ✓" : ""));
        for (FontService.Font font : fonts) {
            boolean isCurrent = font.mId.equals(mSettings.getFontFamily());
            names.add(font.mName + " · " + FontFiles.sizeText(font.mSize) + (isCurrent ? " ✓" : ""));
        }
        names.add("＋ 导入字体文件");
        if (!fonts.isEmpty()) {
            names.add("－ 删除字体");
        }
        showThemed(new AlertDialog.Builder(this)
                .setTitle("字库")
                .setItems(names.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        applyFontFamily("system");
                        refreshSheet();
                        return;
                    }
                    int fontIndex = which - 1;
                    if (fontIndex < fonts.size()) {
                        applyFontFamily(fonts.get(fontIndex).mId);
                        refreshSheet();
                        return;
                    }
                    if (fontIndex == fonts.size()) {
                        mOpenFont.launch(new String[]{"*/*"});
                        return;
                    }
                    showFontDeletePicker();
                })
                .setNegativeButton("关闭", null)
                .create());
    }

    private void showFontDeletePicker() {
        List<FontService.Font> fonts = mFonts.list();
        if (fonts.isEmpty()) {
            return;
        }
        String[] names = new String[fonts.size()];
        for (int i = 0; i < fonts.size(); i++) {
            names[i] = fonts.get(i).mName + " · " + FontFiles.sizeText(fonts.get(i).mSize);
        }
        showThemed(new AlertDialog.Builder(this)
                .setTitle("删除字体")
                .setItems(names, (dialog, which) -> {
                    FontService.Font font = fonts.get(which);
                    if (font.mId.equals(mSettings.getFontFamily())) {
                        applyFontFamily("system");
                    }
                    mFonts.remove(font.mId);
                    Toast.makeText(this, "已删除 " + font.mName, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .create());
    }

    /** 把用户挑的字体文件复制进 App 目录并立刻生效 */
    private void importFont(Uri uri) {
        String fileName = "font.ttf";
        long size = 0;
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0) {
                    fileName = cursor.getString(nameIndex);
                }
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIndex >= 0) {
                    size = cursor.getLong(sizeIndex);
                }
            }
        } catch (RuntimeException ignored) {
            // 取不到文件名就用默认名，不影响导入
        }
        String[] reason = new String[1];
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                Toast.makeText(this, "打不开这个文件", Toast.LENGTH_SHORT).show();
                return;
            }
            FontService.Font font = mFonts.importFont(in, fileName, size, reason);
            if (font == null) {
                Toast.makeText(this, reason[0], Toast.LENGTH_LONG).show();
                return;
            }
            applyFontFamily(font.mId);
            Toast.makeText(this, "已导入并启用：" + font.mName, Toast.LENGTH_SHORT).show();
            refreshSheet();
        } catch (IOException e) {
            Toast.makeText(this, "读取字体文件失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void applyFontFamily(String key) {
        mSettings.setFontFamily(key);
        mContentView.setTypeface(mFonts.typefaceOf(key));
    }

    /** 设置层开着就把面板文案刷一遍 */
    private void refreshSheet() {
        if (mSettingsSheet != null && mSettingsSheet.isShowing()) {
            mSettingsSheet.refresh();
        }
    }

    /** 自定义前景 / 背景色面板：预设色块 + 手填色值 */
    private void showColorDialog() {
        View panel = getLayoutInflater().inflate(R.layout.dialog_custom_color, null);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(panel).create();
        LinearLayout bgRow = panel.findViewById(R.id.bgRow);
        LinearLayout fgRow = panel.findViewById(R.id.fgRow);
        EditText hexInput = panel.findViewById(R.id.hexInput);
        Button applyHex = panel.findViewById(R.id.applyHex);
        Button reset = panel.findViewById(R.id.resetColor);
        fillSwatches(bgRow, BG_SWATCHES, true);
        fillSwatches(fgRow, FG_SWATCHES, false);
        applyHex.setOnClickListener(v -> {
            String hex = hexInput.getText().toString().trim();
            Integer color = parseHexColor(hex);
            if (color == null) {
                Toast.makeText(this, "色值格式： #RRGGBB", Toast.LENGTH_SHORT).show();
                return;
            }
            mSettings.setCustomBg(color);
            applyTheme();
            refreshSheet();
            dialog.dismiss();
        });
        reset.setOnClickListener(v -> {
            mSettings.clearCustomTheme();
            applyTheme();
            refreshSheet();
            dialog.dismiss();
        });
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    private void fillSwatches(LinearLayout row, int[] colors, boolean isBg) {
        float density = getResources().getDisplayMetrics().density;
        int size = (int) (44 * density);
        int margin = (int) (4 * density);
        float radius = 12 * density;
        for (int color : colors) {
            View swatch = new View(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            params.setMargins(margin, margin, margin, margin);
            swatch.setLayoutParams(params);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(color);
            shape.setCornerRadius(radius);
            shape.setStroke(Math.max(1, Math.round(density)), palette().mBorder);
            swatch.setBackground(shape);
            swatch.setOnClickListener(v -> {
                if (isBg) {
                    mSettings.setCustomBg(color);
                } else {
                    mSettings.setCustomFg(color);
                }
                applyTheme();
                refreshSheet();
            });
            row.addView(swatch);
        }
    }

    /** 解析 #RRGGBB / RRGGBB，失败返回 null */
    private static Integer parseHexColor(String text) {
        if (text == null) {
            return null;
        }
        String hex = text.startsWith("#") ? text.substring(1) : text;
        if (hex.length() != 6) {
            return null;
        }
        try {
            return 0xFF000000 | Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private int currentCharOffset() {
        if (mPages.isEmpty()) {
            return 0;
        }
        return mPages.get(mPageIndex).mStart;
    }

    /** 当前主题配色，供目录等对话框取色 */
    Theme.Palette palette() {
        return mSettings.palette();
    }

    /** 弹出对话框并套上当前主题（圆角底、主题文字色、胶囊按钮） */
    private void showThemed(AlertDialog dialog) {
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    private void applyTheme() {
        Theme.Palette palette = mSettings.palette();
        mRoot.setBackgroundColor(palette.mBg);
        mTopBar.setBackgroundColor(palette.mBorder);
        // 底栏是悬浮页码，不铺底色，免得盖住正文最后一行
        mBottomBar.setBackgroundColor(Color.TRANSPARENT);
        mContentView.setTextColor(palette.mFg);
        mContentView.setRubyColor(palette.mRuby);
        mContentView.setLinkColor(palette.mRuby);
        mContentView.setPageBackground(palette.mBg);
        mContentView.setHighlightColor(Theme.highlightColorOf(palette));
        mChapterLabel.setTextColor(palette.mSub);
        // 书名比章节标题再淡一点：同色系、弱一级，不抢正文
        mBookLabel.setTextColor(Theme.mix(palette.mSub, palette.mBg, 0.78f));
        mPageLabel.setTextColor(palette.mSub);
        mTimeLabel.setTextColor(palette.mSub);
        mBatteryLabel.setColor(palette.mSub);
        mContentView.setTypeface(mFonts.typefaceOf(mSettings.getFontFamily()));
        styleTopBarButtons();
        // 设置层开着时跟着换色，不然弹层还是旧主题
        refreshSheet();
    }

    /** 朗读按钮：未在播就从头读本章，正在播就停下 */
    private void toggleSpeak() {
        if (mIsSpeaking || mTts.isPlaying()) {
            mTts.stop();
            mAutoTurner.cancel();
            setSpeaking(false);
            return;
        }
        if (!mTts.isModelReady()) {
            askDownloadModel();
            return;
        }
        if (mTts.voices().latest() == null) {
            showVoicePanel();
            return;
        }
        if (mPages.isEmpty()) {
            return;
        }
        // 预装载还没完，先给个提示，装载线程会在这里被 speak 等住，不必让用户重试
        if (mTts.isBusy() && !mTts.isModelLoaded()) {
            Toast.makeText(this, R.string.model_loading, Toast.LENGTH_SHORT).show();
        }
        speakCurrentPage();
    }

    /** 从当前页开头读起，跨页跨章连续读，自动翻页跟随 */
    private void speakCurrentPage() {
        if (mPages.isEmpty() || mPageIndex >= mPages.size()) {
            return;
        }
        int offset = mPages.get(mPageIndex).mStart;
        SpeechCursor cursor = new SpeechCursor(mFullText, mChapters, mChapterIndex, offset,
                chapterIndex -> mBookService.manualPinyinOf(mBook.mId, chapterIndex));
        setSpeaking(true);
        mTts.speak(cursor, mVoiceId, new TtsController.Listener() {
            @Override
            public void onDownload(int percent) {
                // 朗读路径不涉及下载
            }

            @Override
            public void onLoading() {
                // 朗读路径不涉及装载，预装载已在打开阅读页时做过
            }

            @Override
            public void onModelReady() {
                // 朗读路径不涉及装载完成
            }

            @Override
            public void onSentence(int index, int total, String sentence) {
                mPageLabel.setText(String.format(Locale.ROOT, "朗读 %d/%d", index + 1, total));
            }

            @Override
            public void onSentenceAt(int chapterIndex, int start, int end, int durationMs,
                                     int leadMs) {
                mAutoTurner.onSentenceAt(chapterIndex, start, end, durationMs, leadMs);
                if (!mIsSpeaking) {
                    return;
                }
                mSpeechHighlight.add(chapterIndex, start, end, durationMs,
                        SystemClock.uptimeMillis() + Math.max(0, leadMs));
                refreshSpeechHighlight();
            }

            @Override
            public void onDone() {
                setSpeaking(false);
                mAutoTurner.cancel();
                render();
            }

            @Override
            public void onError(String message) {
                setSpeaking(false);
                mAutoTurner.cancel();
                Toast.makeText(ReaderActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** 取某章的分页；其他章节按当前容量现排并缓存 */
    private List<LayoutEngine.Page> pagesOfChapter(int chapterIndex) {
        if (chapterIndex == mChapterIndex && !mPages.isEmpty()) {
            return mPages;
        }
        List<LayoutEngine.Page> cached = mPageCache.get(chapterIndex);
        if (cached != null) {
            return cached;
        }
        if (chapterIndex < 0 || chapterIndex >= mChapters.size() || mCap == null
                || mFullText.isEmpty()) {
            return new ArrayList<>();
        }
        Chapter chapter = mChapters.get(chapterIndex);
        int start = Math.min(chapter.mCharStart, mFullText.length());
        int end = Math.min(chapter.mCharEnd, mFullText.length());
        String text = BookService.applyTypoFixes(mFullText.substring(start, Math.max(start, end)),
                mBookService.typoFixesOf(mBook.mId, chapterIndex));
        ChapterLayout layout = layoutChapter(chapterIndex, chapter.mTitle, text, mCap, mBook.mId,
                mTocLinks);
        mPageCache.put(chapterIndex, layout.mPages);
        mLineCache.put(chapterIndex, layout.mLines);
        mManualCache.put(chapterIndex, layout.mManual);
        return layout.mPages;
    }

    /** 显示某章某偏移所在的页，朗读时自动翻页走这里 */
    private void showOffsetPage(int chapterIndex, int offset) {
        if (chapterIndex < 0 || chapterIndex >= mChapters.size()) {
            return;
        }
        if (chapterIndex != mChapterIndex) {
            TtsLog.i(TAG, "auto turn chapter=" + chapterIndex + " offset=" + offset);
            List<LayoutEngine.Page> pages = pagesOfChapter(chapterIndex);
            String anim = PageFlip.effectiveAnim(mSettings.getPageAnim(), mSettings.getFontSize());
            if (pages.isEmpty() || PageFlip.ANIM_NONE.equals(anim)) {
                loadChapter(chapterIndex, offset);
                return;
            }
            int page = LayoutEngine.pageIndexOf(pages, offset);
            // 跨章翻页的目标页按新章偏移画，先撤掉旧章高亮，落页后按新进度重画
            mContentView.clearHighlight();
            startTurnAnim(PageFlip.DIR_NEXT, chapterIndex, page, anim);
            return;
        }
        int page = LayoutEngine.pageIndexOf(mPages, offset);
        if (page == mPageIndex) {
            return;
        }
        TtsLog.i(TAG, "auto turn page=" + page + " offset=" + offset);
        String anim = PageFlip.effectiveAnim(mSettings.getPageAnim(), mSettings.getFontSize());
        if (page == mPageIndex + 1 && !PageFlip.ANIM_NONE.equals(anim)) {
            startTurnAnim(PageFlip.DIR_NEXT, mChapterIndex, page, anim);
            return;
        }
        mPageIndex = page;
        render();
    }

    /** 切换朗读状态：按钮文案、页码标签、屏幕常亮与正文高亮 */
    private void setSpeaking(boolean isSpeaking) {
        mIsSpeaking = isSpeaking;
        mSpeakBtn.setText(isSpeaking ? R.string.speak_stop : R.string.speak);
        styleTopBarButtons();
        if (isSpeaking) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            mSpeechHighlight.clear();
            startHighlightTick();
            return;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        stopHighlightTick();
        mSpeechHighlight.clear();
        mContentView.clearHighlight();
        refreshPageLabel();
    }

    /** 按当前朗读进度刷新正文高亮 */
    private void refreshSpeechHighlight() {
        SpeechHighlight.Mark mark = mIsSpeaking
                ? mSpeechHighlight.markAt(SystemClock.uptimeMillis()) : null;
        if (mark == null || mark.mChapterIndex != mChapterIndex) {
            mContentView.clearHighlight();
            return;
        }
        mContentView.setHighlight(mark.mStart, mark.highlightEnd());
    }

    /** 启动朗读高亮的定时刷新 */
    private void startHighlightTick() {
        stopHighlightTick();
        mHighlightTick = new Runnable() {
            @Override
            public void run() {
                refreshSpeechHighlight();
                if (mIsSpeaking && mHighlightTick == this) {
                    mHandler.postDelayed(this, HIGHLIGHT_TICK_MS);
                }
            }
        };
        mHandler.postDelayed(mHighlightTick, HIGHLIGHT_TICK_MS);
    }

    private void stopHighlightTick() {
        if (mHighlightTick != null) {
            mHandler.removeCallbacks(mHighlightTick);
            mHighlightTick = null;
        }
    }

    /** 没下载模型时先问一句 */
    private void askDownloadModel() {
        long done = mTts.downloadedBytes();
        String detail = done > 0
                ? String.format(Locale.ROOT, "已下载 %d MB / %d MB", done / 1048576,
                TtsModels.totalBytes() / 1048576)
                : getString(R.string.model_size);
        showThemed(new AlertDialog.Builder(this)
                .setTitle(R.string.model_download)
                .setMessage(detail)
                .setPositiveButton("开始下载", (d, w) -> downloadModel())
                .setNegativeButton("取消", null)
                .create());
    }

    /** 下载模型并显示进度，下完就地装载，装载期间进度框继续留着 */
    private void downloadModel() {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle(R.string.model_download)
                .setMessage(getString(R.string.model_downloading, 0))
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> mTts.cancelDownload())
                .create();
        progress.show();
        UiStyle.styleDialog(progress, palette());
        mTts.download(new TtsController.Listener() {
            @Override
            public void onDownload(int percent) {
                progress.setMessage(getString(R.string.model_downloading, percent));
            }

            @Override
            public void onLoading() {
                // 装载约两秒，把取消按钮收掉并提示正在装载
                progress.setMessage(getString(R.string.model_loading));
                Button cancel = progress.getButton(AlertDialog.BUTTON_NEGATIVE);
                cancel.setEnabled(false);
                // setEnabled 不会自己变灰，按禁用态重刷一遍胶囊样式
                PillButton.style(cancel, palette(), false, false);
            }

            @Override
            public void onModelReady() {
                progress.dismiss();
                Toast.makeText(ReaderActivity.this, R.string.model_ready, Toast.LENGTH_SHORT).show();
                toggleSpeak();
            }

            @Override
            public void onSentence(int index, int total, String text) {
                // 下载路径不涉及播放
            }

            @Override
            public void onSentenceAt(int chapterIndex, int start, int end, int durationMs,
                                     int leadMs) {
                // 下载路径不涉及播放
            }

            @Override
            public void onDone() {
                // 下载路径不涉及读完
            }

            @Override
            public void onError(String message) {
                progress.dismiss();
                Toast.makeText(ReaderActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** 音色面板：录音色、选音色（含内置女声/男声）、删音色 */
    private void showVoicePanel() {
        List<VoiceStore.Voice> voices = mTts.voices().list();
        String currentId = currentVoiceId();
        List<String> names = new ArrayList<>();
        names.add(getString(R.string.voice_record));
        for (VoiceStore.Voice voice : voices) {
            String mark = voice.mId.equals(currentId) ? " ✓" : "";
            names.add(voiceLabel(voice) + mark);
        }
        if (hasDeletableVoice(voices)) {
            names.add("－ 删除音色");
        }
        showThemed(new AlertDialog.Builder(this)
                .setTitle(R.string.voice)
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    if (which == 0) {
                        startRecordVoice();
                        return;
                    }
                    int voiceIndex = which - 1;
                    if (voiceIndex < voices.size()) {
                        VoiceStore.Voice voice = voices.get(voiceIndex);
                        selectVoice(voice.mId);
                        Toast.makeText(this, "已切换到 " + voice.mName, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showVoiceDeletePicker();
                })
                .setPositiveButton("关闭", null)
                .create());
    }

    /** 音色面板里的一行：内置的标「内置」，录的带时长 */
    private String voiceLabel(VoiceStore.Voice voice) {
        if (voice.mIsBuiltin) {
            return voice.mName + "（内置）";
        }
        return voice.mName + String.format(Locale.ROOT, "（%.1f 秒）", voice.mSeconds);
    }

    /** 当前生效的音色 id：没手动选过就是最新的那个（录的优先，没有就是内置默认） */
    private String currentVoiceId() {
        if (mVoiceId != null) {
            for (VoiceStore.Voice voice : mTts.voices().list()) {
                if (voice.mId.equals(mVoiceId)) {
                    return mVoiceId;
                }
            }
        }
        VoiceStore.Voice latest = mTts.voices().latest();
        return latest == null ? null : latest.mId;
    }

    /** 是否有可以删的音色（内置女声/男声不能删） */
    private boolean hasDeletableVoice(List<VoiceStore.Voice> voices) {
        for (VoiceStore.Voice voice : voices) {
            if (!voice.mIsBuiltin) {
                return true;
            }
        }
        return false;
    }

    /** 删除音色：只列用户录的，内置女声/男声不在删除范围 */
    private void showVoiceDeletePicker() {
        List<VoiceStore.Voice> voices = new ArrayList<>();
        for (VoiceStore.Voice voice : mTts.voices().list()) {
            if (!voice.mIsBuiltin) {
                voices.add(voice);
            }
        }
        if (voices.isEmpty()) {
            Toast.makeText(this, "内置音色不能删除", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[voices.size()];
        for (int i = 0; i < voices.size(); i++) {
            VoiceStore.Voice voice = voices.get(i);
            names[i] = voice.mName + String.format(Locale.ROOT, "（%.1f 秒）", voice.mSeconds);
        }
        showThemed(new AlertDialog.Builder(this)
                .setTitle("删除音色")
                .setItems(names, (d, which) -> {
                    VoiceStore.Voice voice = voices.get(which);
                    mTts.voices().remove(voice.mId);
                    if (voice.mId.equals(mVoiceId)) {
                        selectVoice(null);
                    }
                    Toast.makeText(this, "已删除 " + voice.mName, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .create());
    }

    /** 录音色 */
    private void startRecordVoice() {
        mVoicePanel = new VoiceRecordPanel(this);
        mVoicePanel.show(voice -> selectVoice(voice.mId));
    }

    /** 选定音色并记住；id 为 null 表示回到默认（录的优先，没有就是内置女声） */
    private void selectVoice(String id) {
        mVoiceId = id;
        mSettings.setVoiceId(id == null ? "" : id);
    }

    /** 供录音面板取音素 */
    public String[] tokensOf(String text) {
        return mTts.tokensOf(text);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (mVoicePanel != null) {
            mVoicePanel.onRequestPermissionsResult(requestCode, grantResults);
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 转屏不重建页面：尺寸变化由 contentView 的布局监听触发重排，
        // 这里只收掉进行中的翻页动画，免得动画层还拿着旧尺寸的位图
        if (mIsTurning) {
            mIsTurning = false;
            mDragBegun = false;
            if (mTurnFrame != null) {
                mHandler.removeCallbacks(mTurnFrame);
                mTurnFrame = null;
            }
            if (mContentView != null) {
                mContentView.endTurn();
            }
            resetTurnStat();
        }
        if (mSettings != null) {
            applyFullscreen();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 退后台把顶栏收回去，免得回来时还挂着计时器
        cancelHideTopBar();
        if (mIsTopBarShown && mSettings != null && mSettings.isTopBarAutoHide()) {
            hideTopBar();
        }
        if (mIsTurning) {
            // 退到后台时正在翻页：动画层收掉，页面回到原位（进度从未改过）
            mIsTurning = false;
            mDragBegun = false;
            if (mTurnFrame != null) {
                mHandler.removeCallbacks(mTurnFrame);
                mTurnFrame = null;
            }
            mContentView.endTurn();
            // 动画被打断，跨章统计也作废，免得下一次翻页把旧起手时刻算进去
            resetTurnStat();
        }
        if (mAutoTurner != null) {
            mAutoTurner.cancel();
        }
        if (mTts != null) {
            mTts.stop();
            setSpeaking(false);
        }
        if (mBook != null && !mPages.isEmpty() && !mChapters.isEmpty()) {
            BookService.Progress progress = new BookService.Progress();
            progress.mChapterIndex = mChapterIndex;
            progress.mCharOffset = mPages.get(mPageIndex).mStart;
            progress.mPercent = mBook.mTotalChars > 0
                    ? (double) (mChapters.get(mChapterIndex).mCharStart + progress.mCharOffset)
                    / mBook.mTotalChars * 100
                    : 0;
            mBookService.saveProgress(mBook.mId, progress);
            // 翻页时 books.json 的写入被节流过，离开阅读页前把攒下的改动落盘，书架回来能看到最新进度
            mBookService.flushBooks();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mTts == null) {
            return;
        }
        // 回到前台先撤销回收预约，否则刚回来模型就被后台计时器放掉了
        mTts.cancelIdleRelease();
        // 上一次切后台待久了模型已被回收，这里静默补装，点朗读不用再等。
        // 书还没解析出来时先不装，免得打开一本坏书也白占 250MB
        if (mIsBookLoaded) {
            preloadTts();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        mHandler.removeCallbacks(mPreloadTask);
        // 切后台不立刻回收，先预约 30 秒：回个消息就回来的话模型还在，点朗读即读。
        // 真的走远了才释放那约 250MB，下次朗读重新装载约 1.8 秒
        if (!isChangingConfigurations() && mTts != null) {
            mTts.scheduleIdleRelease();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // 弹过对话框或切回前台后系统可能把状态栏放出来，重新按设置收回去
        if (hasFocus && mSettings != null) {
            applyFullscreen();
        }
    }

    @Override
    protected void onDestroy() {
        cancelHideTopBar();
        stopClock();
        stopHighlightTick();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        mPrefetchExecutor.shutdownNow();
        mHandler.removeCallbacksAndMessages(null);
        if (mBatteryReceiver != null) {
            unregisterReceiver(mBatteryReceiver);
            mBatteryReceiver = null;
        }
        if (mAutoTurner != null) {
            mAutoTurner.cancel();
        }
        if (mTurnFrame != null) {
            mHandler.removeCallbacks(mTurnFrame);
            mTurnFrame = null;
        }
        if (mContentView != null) {
            mContentView.releaseTurn();
        }
        if (mTts != null) {
            mTts.release();
        }
        if (mVoicePanel != null) {
            mVoicePanel.dismiss();
        }
        if (mSettingsSheet != null) {
            mSettingsSheet.dismiss();
        }
        super.onDestroy();
    }
}

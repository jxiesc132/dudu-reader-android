package com.dudu.reader.data;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 阅读设置：字号、注音档、段首缩进、同字一页只注一次、行距、主题、翻页动画、字体、
 * 翻页方式、滑动方向、点字不翻页、注音自动记生字本。
 * 存 SharedPreferences，跨会话保留。
 *
 * 主题配色：预设走 themeKey；用户自己调过前景色 / 背景色后，customFg / customBg 生效，
 * 此时 themeKey 保留最后选的预设（「恢复预设」时回到它）。
 *
 * @author AI-Generated
 */
public class ReaderSettings {

    private static final String PREFS = "dudu_reader_settings";
    private static final String KEY_FONT_SIZE = "fontSize";
    private static final String KEY_PY_LEVEL = "pyLevel";
    private static final String KEY_INDENT = "paragraphIndent";
    private static final String KEY_ONCE = "oncePerPage";
    private static final String KEY_LINE_HEIGHT = "lineHeight";
    private static final String KEY_THEME = "theme";
    private static final String KEY_PAGE_ANIM = "pageAnim";
    private static final String KEY_FONT_FAMILY = "fontFamily";
    private static final String KEY_CUSTOM_BG = "customBg";
    private static final String KEY_CUSTOM_FG = "customFg";
    private static final String KEY_VOICE_ID = "voiceId";
    private static final String KEY_FULLSCREEN = "fullscreen";
    private static final String KEY_TOP_BAR_AUTO_HIDE = "topBarAutoHide";
    private static final String KEY_BOTTOM_STATUS = "bottomStatus";
    private static final String KEY_TURN_MODE = "turnMode";
    private static final String KEY_SWIPE_REVERSE = "swipeReverse";
    private static final String KEY_PRECISE = "precise";
    private static final String KEY_AUTO_VOCAB = "autoVocab";
    private static final String KEY_SPEECH_SPEED = "speechSpeed";
    private static final String KEY_SPEECH_PAUSE = "speechPause";
    private static final String KEY_UPDATE_CHECKED_AT = "updateCheckedAt";
    private static final String KEY_UPDATE_SKIP_VERSION = "updateSkipVersion";
    /** PDF 版面：true = 自动去页边留白（内容框适配），false = 整页（保留留白） */
    private static final String KEY_PDF_CROP = "pdfCrop";
    private static final int DEFAULT_FONT_SIZE = 40;
    private static final int DEFAULT_PY_LEVEL = 3;
    private static final float DEFAULT_LINE_HEIGHT = 2.0f;
    private static final int NO_COLOR = 0;

    private final SharedPreferences mPrefs;
    private int mFontSize = DEFAULT_FONT_SIZE;
    private int mPyLevel = DEFAULT_PY_LEVEL;
    private boolean mIsIndentOn = true;
    private boolean mIsOncePerPage = false;
    private float mLineHeight = DEFAULT_LINE_HEIGHT;
    private String mThemeKey = "paper";
    private String mPageAnim = "slide";
    private String mFontFamily = "system";
    private int mCustomBg = NO_COLOR;
    private int mCustomFg = NO_COLOR;
    private String mVoiceId = "";
    private boolean mIsFullscreenOn = true;
    private boolean mIsTopBarAutoHide = true;
    private boolean mIsBottomStatusOn = true;
    private String mTurnMode = "tap";
    private boolean mIsSwipeReverse = false;
    private boolean mIsPrecise = false;
    private boolean mIsAutoVocab = true;
    private float mSpeechSpeed = 1.0f;
    private float mSpeechPause = 1.0f;
    private long mUpdateCheckedAt = 0L;
    private String mUpdateSkipVersion = "";
    private boolean mIsPdfCropOn = true;

    public ReaderSettings(Context context) {
        mPrefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    private void load() {
        mFontSize = mPrefs.getInt(KEY_FONT_SIZE, DEFAULT_FONT_SIZE);
        mPyLevel = mPrefs.getInt(KEY_PY_LEVEL, DEFAULT_PY_LEVEL);
        mIsIndentOn = mPrefs.getBoolean(KEY_INDENT, true);
        mIsOncePerPage = mPrefs.getBoolean(KEY_ONCE, false);
        mLineHeight = mPrefs.getFloat(KEY_LINE_HEIGHT, DEFAULT_LINE_HEIGHT);
        mThemeKey = mPrefs.getString(KEY_THEME, "paper");
        mPageAnim = mPrefs.getString(KEY_PAGE_ANIM, "slide");
        mFontFamily = mPrefs.getString(KEY_FONT_FAMILY, "system");
        mCustomBg = mPrefs.getInt(KEY_CUSTOM_BG, NO_COLOR);
        mCustomFg = mPrefs.getInt(KEY_CUSTOM_FG, NO_COLOR);
        mVoiceId = mPrefs.getString(KEY_VOICE_ID, "");
        mIsFullscreenOn = mPrefs.getBoolean(KEY_FULLSCREEN, true);
        mIsTopBarAutoHide = mPrefs.getBoolean(KEY_TOP_BAR_AUTO_HIDE, true);
        mIsBottomStatusOn = mPrefs.getBoolean(KEY_BOTTOM_STATUS, true);
        mTurnMode = mPrefs.getString(KEY_TURN_MODE, "tap");
        mIsSwipeReverse = mPrefs.getBoolean(KEY_SWIPE_REVERSE, false);
        mIsPrecise = mPrefs.getBoolean(KEY_PRECISE, false);
        mIsAutoVocab = mPrefs.getBoolean(KEY_AUTO_VOCAB, true);
        mSpeechSpeed = mPrefs.getFloat(KEY_SPEECH_SPEED, 1.0f);
        mSpeechPause = mPrefs.getFloat(KEY_SPEECH_PAUSE, 1.0f);
        mUpdateCheckedAt = mPrefs.getLong(KEY_UPDATE_CHECKED_AT, 0L);
        mUpdateSkipVersion = mPrefs.getString(KEY_UPDATE_SKIP_VERSION, "");
        mIsPdfCropOn = mPrefs.getBoolean(KEY_PDF_CROP, true);
    }

    public int getFontSize() {
        return mFontSize;
    }

    public void setFontSize(int fontSize) {
        mFontSize = fontSize;
        mPrefs.edit().putInt(KEY_FONT_SIZE, fontSize).apply();
    }

    public int getPyLevel() {
        return mPyLevel;
    }

    public void setPyLevel(int pyLevel) {
        mPyLevel = pyLevel;
        mPrefs.edit().putInt(KEY_PY_LEVEL, pyLevel).apply();
    }

    public boolean isIndentOn() {
        return mIsIndentOn;
    }

    public void setIndentOn(boolean isIndentOn) {
        mIsIndentOn = isIndentOn;
        mPrefs.edit().putBoolean(KEY_INDENT, isIndentOn).apply();
    }

    public boolean isOncePerPage() {
        return mIsOncePerPage;
    }

    public void setOncePerPage(boolean isOncePerPage) {
        mIsOncePerPage = isOncePerPage;
        mPrefs.edit().putBoolean(KEY_ONCE, isOncePerPage).apply();
    }

    public float getLineHeight() {
        return mLineHeight;
    }

    public void setLineHeight(float lineHeight) {
        mLineHeight = lineHeight;
        mPrefs.edit().putFloat(KEY_LINE_HEIGHT, lineHeight).apply();
    }

    public String getThemeKey() {
        return mThemeKey;
    }

    public void setThemeKey(String themeKey) {
        mThemeKey = themeKey;
        mPrefs.edit().putString(KEY_THEME, themeKey).apply();
    }

    /** 翻页动画：slide 平推 / curl 翻卷 / none 无动画 */
    public String getPageAnim() {
        return mPageAnim;
    }

    public void setPageAnim(String pageAnim) {
        mPageAnim = pageAnim;
        mPrefs.edit().putString(KEY_PAGE_ANIM, pageAnim).apply();
    }

    /** 字体 key：system 或用户字体的 id */
    public String getFontFamily() {
        return mFontFamily;
    }

    public void setFontFamily(String fontFamily) {
        mFontFamily = fontFamily;
        mPrefs.edit().putString(KEY_FONT_FAMILY, fontFamily).apply();
    }

    /** 用户自定义背景色；0 表示没设过，走预设 */
    public int getCustomBg() {
        return mCustomBg;
    }

    public void setCustomBg(int color) {
        mCustomBg = color;
        mPrefs.edit().putInt(KEY_CUSTOM_BG, color).apply();
    }

    /** 用户自定义前景色；0 表示没设过，走预设 */
    public int getCustomFg() {
        return mCustomFg;
    }

    public void setCustomFg(int color) {
        mCustomFg = color;
        mPrefs.edit().putInt(KEY_CUSTOM_FG, color).apply();
    }

    /** 是否在用自定义配色 */
    public boolean isCustomTheme() {
        return mCustomBg != NO_COLOR || mCustomFg != NO_COLOR;
    }

    /** 上次选的音色 id；空串表示没选过（用默认音色） */
    public String getVoiceId() {
        return mVoiceId;
    }

    public void setVoiceId(String voiceId) {
        mVoiceId = voiceId == null ? "" : voiceId;
        mPrefs.edit().putString(KEY_VOICE_ID, mVoiceId).apply();
    }

    /** 是否沉浸式全屏（隐藏状态栏与导航栏） */
    public boolean isFullscreenOn() {
        return mIsFullscreenOn;
    }

    public void setFullscreenOn(boolean isFullscreenOn) {
        mIsFullscreenOn = isFullscreenOn;
        mPrefs.edit().putBoolean(KEY_FULLSCREEN, isFullscreenOn).apply();
    }

    /** 顶栏是否自动隐藏（关掉后顶栏固定显示并占位） */
    public boolean isTopBarAutoHide() {
        return mIsTopBarAutoHide;
    }

    public void setTopBarAutoHide(boolean isTopBarAutoHide) {
        mIsTopBarAutoHide = isTopBarAutoHide;
        mPrefs.edit().putBoolean(KEY_TOP_BAR_AUTO_HIDE, isTopBarAutoHide).apply();
    }

    /** 底部是否显示时间与电量 */
    public boolean isBottomStatusOn() {
        return mIsBottomStatusOn;
    }

    public void setBottomStatusOn(boolean isBottomStatusOn) {
        mIsBottomStatusOn = isBottomStatusOn;
        mPrefs.edit().putBoolean(KEY_BOTTOM_STATUS, isBottomStatusOn).apply();
    }

    /** 清掉自定义配色，回到预设主题 */
    public void clearCustomTheme() {
        mCustomBg = NO_COLOR;
        mCustomFg = NO_COLOR;
        mPrefs.edit().remove(KEY_CUSTOM_BG).remove(KEY_CUSTOM_FG).apply();
    }

    /** 翻页方式：tap 点击+滑动 / swipe 仅滑动 / taponly 仅点击 */
    public String getTurnMode() {
        return mTurnMode;
    }

    public void setTurnMode(String turnMode) {
        mTurnMode = turnMode == null ? "tap" : turnMode;
        mPrefs.edit().putString(KEY_TURN_MODE, mTurnMode).apply();
    }

    /** 滑动方向是否反向：默认右→左下一页，反向则左→右下一页 */
    public boolean isSwipeReverse() {
        return mIsSwipeReverse;
    }

    public void setSwipeReverse(boolean isSwipeReverse) {
        mIsSwipeReverse = isSwipeReverse;
        mPrefs.edit().putBoolean(KEY_SWIPE_REVERSE, isSwipeReverse).apply();
    }

    /** 点字不翻页（选字模式）：点正文单字弹注音菜单，不翻页 */
    public boolean isPrecise() {
        return mIsPrecise;
    }

    public void setPrecise(boolean isPrecise) {
        mIsPrecise = isPrecise;
        mPrefs.edit().putBoolean(KEY_PRECISE, isPrecise).apply();
    }

    /** 注音时是否自动记入生字本 */
    public boolean isAutoVocab() {
        return mIsAutoVocab;
    }

    public void setAutoVocab(boolean isAutoVocab) {
        mIsAutoVocab = isAutoVocab;
        mPrefs.edit().putBoolean(KEY_AUTO_VOCAB, isAutoVocab).apply();
    }

    /** 朗读语速倍率，1.0 为原速 */
    public float getSpeechSpeed() {
        return mSpeechSpeed;
    }

    public void setSpeechSpeed(float speechSpeed) {
        mSpeechSpeed = speechSpeed;
        mPrefs.edit().putFloat(KEY_SPEECH_SPEED, speechSpeed).apply();
    }

    /** 朗读停顿倍率，1.0 为标准 */
    public float getSpeechPause() {
        return mSpeechPause;
    }

    public void setSpeechPause(float speechPause) {
        mSpeechPause = speechPause;
        mPrefs.edit().putFloat(KEY_SPEECH_PAUSE, speechPause).apply();
    }

    /** 上次检查更新的时间戳，毫秒；0 表示还没检查过 */
    public long getUpdateCheckedAt() {
        return mUpdateCheckedAt;
    }

    public void setUpdateCheckedAt(long checkedAt) {
        mUpdateCheckedAt = checkedAt;
        mPrefs.edit().putLong(KEY_UPDATE_CHECKED_AT, checkedAt).apply();
    }

    /** 用户点过「跳过此版本」的版本名，空串表示没跳过 */
    public String getUpdateSkipVersion() {
        return mUpdateSkipVersion;
    }

    public void setUpdateSkipVersion(String version) {
        mUpdateSkipVersion = version == null ? "" : version;
        mPrefs.edit().putString(KEY_UPDATE_SKIP_VERSION, mUpdateSkipVersion).apply();
    }

    /** PDF 版面：true = 自动去掉页边留白（按内容框适配），false = 整页显示（保留四周留白） */
    public boolean isPdfCropOn() {
        return mIsPdfCropOn;
    }

    public void setPdfCropOn(boolean isCropOn) {
        mIsPdfCropOn = isCropOn;
        mPrefs.edit().putBoolean(KEY_PDF_CROP, isCropOn).apply();
    }

    /**
     * 当前生效的配色。
     * 自定义只改前景 / 背景，拼音色与辅助色按预设的比例从新配色派生，保持整套协调。
     */
    public Theme.Palette palette() {
        Theme.Palette base = Theme.paletteOf(mThemeKey);
        if (!isCustomTheme()) {
            return base;
        }
        int bg = mCustomBg != NO_COLOR ? mCustomBg : base.mBg;
        int fg = mCustomFg != NO_COLOR ? mCustomFg : base.mFg;
        return Theme.derive(base, bg, fg);
    }
}

package com.dudu.reader.ui;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.dudu.reader.R;
import com.dudu.reader.data.FontService;
import com.dudu.reader.data.ReaderSettings;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.VocabService;
import com.dudu.reader.tts.SpeechPace;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.Locale;

/**
 * 阅读设置底部弹层：仿 Legado 的排版设置。
 * 顶部一排胶囊开关，字号 / 行距用滑杆，翻页动画、注音、主题各一排可点选项。
 *
 * @author AI-Generated
 */
public class SettingsSheet {

    /** 宿主回调：设置改了由阅读页负责重排、重画 */
    public interface Host {
        void onRepaginate();
        void onRender();
        void onThemeChanged();
        void onPickFont();
        void onPickColor();
        void onOpenVocab();
        void onFullscreenChanged();
        void onTopBarAutoHideChanged();
        void onBottomStatusChanged();
        void onSpeechPaceChanged();
    }

    private static final int CHIP_RADIUS_DP = 18;
    /** 字号快捷档每行最多放几个 chip */
    private static final int PRESETS_PER_ROW = 3;
    private static final int SWATCH_SIZE_DP = 40;
    private static final int SHEET_RADIUS_DP = 20;
    /** 按住 −/＋ 的首次重复延迟与重复间隔 */
    private static final int STEP_REPEAT_DELAY_MS = 400;
    private static final int STEP_REPEAT_INTERVAL_MS = 120;

    private final ReaderActivity mActivity;
    private final ReaderSettings mSettings;
    private final FontService mFonts;
    private final VocabService mVocab;
    private final Host mHost;
    private BottomSheetDialog mDialog;
    private View mSheet;
    private View mHandle;
    private LinearLayout mChipRow;
    private TextView mFontChip;
    private TextView mIndentChip;
    private TextView mOnceChip;
    private TextView mColorChip;
    private TextView mVocabChip;
    private TextView mFullscreenChip;
    private TextView mTopBarChip;
    private TextView mBottomStatusChip;
    private TextView mFontTitle;
    private TextView mLineTitle;
    private TextView mFontValue;
    private TextView mLineValue;
    private TextView mFontMinus;
    private TextView mFontPlus;
    private TextView mLineMinus;
    private TextView mLinePlus;
    private TextView mAnimTitle;
    private TextView mPyTitle;
    private TextView mThemeTitle;
    private TextView mTurnTitle;
    private TextView mSpeechTitle;
    private TextView mGestureHint;
    private TextView mHint;
    private View mDivider1;
    private View mDivider2;
    private View mDivider3;
    private SeekBar mFontSeek;
    private SeekBar mLineSeek;
    private LinearLayout mAnimRow;
    private LinearLayout mPyRow;
    private LinearLayout mThemeRow;
    private LinearLayout mFontPresetRow;
    private LinearLayout mTurnRow;
    private LinearLayout mGestureRow;
    private LinearLayout mSpeechRow;
    private Theme.Palette mPalette;
    private final Handler mStepHandler = new Handler(Looper.getMainLooper());
    private Runnable mStepRepeat;

    public SettingsSheet(ReaderActivity activity, ReaderSettings settings, FontService fonts,
                         VocabService vocab, Host host) {
        mActivity = activity;
        mSettings = settings;
        mFonts = fonts;
        mVocab = vocab;
        mHost = host;
    }

    /** 设置层是否正开着 */
    public boolean isShowing() {
        return mDialog != null && mDialog.isShowing();
    }

    /** 弹出设置层 */
    public void show() {
        if (isShowing()) {
            return;
        }
        View root = mActivity.getLayoutInflater().inflate(R.layout.dialog_reader_settings, null);
        bindViews(root);
        buildChipRow();
        bindSeeks();
        bindSteps();
        mDialog = new BottomSheetDialog(mActivity);
        mDialog.setContentView(root);
        mSheet = root.getParent() instanceof View ? (View) root.getParent() : null;
        mDialog.show();
        if (mSheet != null) {
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(mSheet);
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }
        // 必须等 show() 之后再刷：BottomSheetDialog 会在显示时把 sheet 背景重设成 Material 默认色
        refresh();
    }

    /** 关掉设置层并释放对话框引用 */
    public void dismiss() {
        stopStepRepeat();
        if (mDialog != null) {
            mDialog.dismiss();
            mDialog = null;
        }
        mSheet = null;
    }

    /** 按当前设置与配色把面板整个刷一遍 */
    public void refresh() {
        if (mDialog == null) {
            return;
        }
        mPalette = mSettings.palette();
        applyPalette();

        mFontChip.setText("字库：" + mFonts.nameOf(mSettings.getFontFamily()));
        styleChip(mFontChip, false);
        mIndentChip.setText(mSettings.isIndentOn() ? "段首缩进：开" : "段首缩进：关");
        styleChip(mIndentChip, mSettings.isIndentOn());
        mOnceChip.setText(mSettings.isOncePerPage() ? "同字一页只注一次：开" : "同字一页只注一次：关");
        styleChip(mOnceChip, mSettings.isOncePerPage());
        mColorChip.setText(mSettings.isCustomTheme() ? "自定义颜色：已启用" : "自定义颜色");
        styleChip(mColorChip, mSettings.isCustomTheme());
        mVocabChip.setText("生字本（" + mVocab.list().size() + " 字）");
        styleChip(mVocabChip, false);
        mFullscreenChip.setText(mSettings.isFullscreenOn() ? "全屏阅读：开" : "全屏阅读：关");
        styleChip(mFullscreenChip, mSettings.isFullscreenOn());
        mTopBarChip.setText(mSettings.isTopBarAutoHide() ? "顶栏自动隐藏：开" : "顶栏自动隐藏：关");
        styleChip(mTopBarChip, mSettings.isTopBarAutoHide());
        mBottomStatusChip.setText(mSettings.isBottomStatusOn() ? "时间电量：开" : "时间电量：关");
        styleChip(mBottomStatusChip, mSettings.isBottomStatusOn());

        mFontSeek.setProgress(Theme.indexOfFontSize(mSettings.getFontSize()));
        mFontValue.setText(mSettings.getFontSize() + " rpx");
        buildFontPresetRow();
        int lineIdx = lineIndexOf(mSettings.getLineHeight());
        mLineSeek.setProgress(lineIdx);
        mLineValue.setText(String.format(Locale.ROOT, "%.1f×", Theme.LINE_HEIGHTS[lineIdx]));
        refreshStepButtons();

        buildAnimRow();
        buildTurnRow();
        buildGestureRow();
        buildSpeechRow();
        buildPyRow();
        buildThemeRow();
    }

    private void bindViews(View root) {
        mHandle = root.findViewById(R.id.sheetHandle);
        mChipRow = root.findViewById(R.id.chipRow);
        mFontTitle = root.findViewById(R.id.fontTitle);
        mFontSeek = root.findViewById(R.id.fontSeek);
        mFontPresetRow = root.findViewById(R.id.fontPresetRow);
        mFontValue = root.findViewById(R.id.fontValue);
        mFontMinus = root.findViewById(R.id.fontMinus);
        mFontPlus = root.findViewById(R.id.fontPlus);
        mLineTitle = root.findViewById(R.id.lineTitle);
        mLineSeek = root.findViewById(R.id.lineSeek);
        mLineValue = root.findViewById(R.id.lineValue);
        mLineMinus = root.findViewById(R.id.lineMinus);
        mLinePlus = root.findViewById(R.id.linePlus);
        mAnimTitle = root.findViewById(R.id.animTitle);
        mAnimRow = root.findViewById(R.id.animRow);
        mTurnTitle = root.findViewById(R.id.turnTitle);
        mTurnRow = root.findViewById(R.id.turnRow);
        mSpeechTitle = root.findViewById(R.id.speechTitle);
        mSpeechRow = root.findViewById(R.id.speechRow);
        mGestureRow = root.findViewById(R.id.gestureRow);
        mGestureHint = root.findViewById(R.id.gestureHint);
        mPyTitle = root.findViewById(R.id.pyTitle);
        mPyRow = root.findViewById(R.id.pyRow);
        mThemeTitle = root.findViewById(R.id.themeTitle);
        mThemeRow = root.findViewById(R.id.themeRow);
        mDivider1 = root.findViewById(R.id.divider1);
        mDivider2 = root.findViewById(R.id.divider2);
        mDivider3 = root.findViewById(R.id.divider3);
        mHint = root.findViewById(R.id.sheetHint);
    }

    /** 顶部一排快捷开关：字库、段首缩进、同字只注一次、自定义颜色、生字本 */
    private void buildChipRow() {
        mFontChip = addChip(mChipRow, v -> mHost.onPickFont());
        mIndentChip = addChip(mChipRow, v -> {
            mSettings.setIndentOn(!mSettings.isIndentOn());
            mHost.onRepaginate();
            refresh();
        });
        mOnceChip = addChip(mChipRow, v -> {
            mSettings.setOncePerPage(!mSettings.isOncePerPage());
            mHost.onRender();
            refresh();
        });
        mColorChip = addChip(mChipRow, v -> mHost.onPickColor());
        mVocabChip = addChip(mChipRow, v -> mHost.onOpenVocab());
        mFullscreenChip = addChip(mChipRow, v -> {
            mSettings.setFullscreenOn(!mSettings.isFullscreenOn());
            mHost.onFullscreenChanged();
            refresh();
        });
        mTopBarChip = addChip(mChipRow, v -> {
            mSettings.setTopBarAutoHide(!mSettings.isTopBarAutoHide());
            mHost.onTopBarAutoHideChanged();
            refresh();
        });
        mBottomStatusChip = addChip(mChipRow, v -> {
            mSettings.setBottomStatusOn(!mSettings.isBottomStatusOn());
            mHost.onBottomStatusChanged();
            refresh();
        });
    }

    private TextView addChip(LinearLayout row, View.OnClickListener listener) {
        TextView chip = new TextView(mActivity);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        chip.setPadding(dp(12), dp(7), dp(12), dp(7));
        chip.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginEnd(dp(8));
        chip.setLayoutParams(params);
        chip.setOnClickListener(listener);
        row.addView(chip);
        return chip;
    }

    private void bindSeeks() {
        mFontSeek.setMax(Theme.FONT_SIZES.length - 1);
        mFontSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                applyFontIndex(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        mLineSeek.setMax(Theme.LINE_HEIGHTS.length - 1);
        mLineSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                applyLineIndex(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    /** 滑杆两头的 −/＋：点一下走一档，按住连续走 */
    private void bindSteps() {
        bindStep(mFontMinus, -1, true);
        bindStep(mFontPlus, 1, true);
        bindStep(mLineMinus, -1, false);
        bindStep(mLinePlus, 1, false);
    }

    private void bindStep(TextView btn, int delta, boolean isFont) {
        btn.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    stopStepRepeat();
                    v.setPressed(true);
                    stepOnce(delta, isFont);
                    startStepRepeat(delta, isFont);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    stopStepRepeat();
                    return true;
                default:
                    return true;
            }
        });
    }

    /** 按住不放时：等一会后按固定间隔连发，直到松手 */
    private void startStepRepeat(int delta, boolean isFont) {
        mStepRepeat = new Runnable() {
            @Override
            public void run() {
                stepOnce(delta, isFont);
                mStepHandler.postDelayed(this, STEP_REPEAT_INTERVAL_MS);
            }
        };
        mStepHandler.postDelayed(mStepRepeat, STEP_REPEAT_DELAY_MS);
    }

    private void stopStepRepeat() {
        if (mStepRepeat != null) {
            mStepHandler.removeCallbacks(mStepRepeat);
            mStepRepeat = null;
        }
    }

    /** 按一次 −/＋：字号 / 行距走一档 */
    private void stepOnce(int delta, boolean isFont) {
        if (isFont) {
            int index = Theme.indexOfFontSize(mSettings.getFontSize()) + delta;
            applyFontIndex(Math.min(Math.max(0, index), Theme.FONT_SIZES.length - 1));
            return;
        }
        int index = lineIndexOf(mSettings.getLineHeight()) + delta;
        applyLineIndex(Math.min(Math.max(0, index), Theme.LINE_HEIGHTS.length - 1));
    }

    /** 字号落到指定档位：存设置、刷文案与滑杆、通知阅读页重排 */
    private void applyFontIndex(int index) {
        int size = Theme.FONT_SIZES[Math.min(Math.max(0, index), Theme.FONT_SIZES.length - 1)];
        if (size == mSettings.getFontSize()) {
            refreshStepButtons();
            return;
        }
        mSettings.setFontSize(size);
        mFontValue.setText(size + " rpx");
        mFontSeek.setProgress(index);
        refreshStepButtons();
        buildFontPresetRow();
        mHost.onRepaginate();
        buildAnimRow();
    }

    /** 行距落到指定档位 */
    private void applyLineIndex(int index) {
        int safe = Math.min(Math.max(0, index), Theme.LINE_HEIGHTS.length - 1);
        float lineHeight = Theme.LINE_HEIGHTS[safe];
        if (lineHeight == mSettings.getLineHeight()) {
            refreshStepButtons();
            return;
        }
        mSettings.setLineHeight(lineHeight);
        mLineValue.setText(String.format(Locale.ROOT, "%.1f×", lineHeight));
        mLineSeek.setProgress(safe);
        refreshStepButtons();
        mHost.onRepaginate();
    }

    /** 到头的 −/＋ 变灰，提示已经到最小 / 最大档 */
    private void refreshStepButtons() {
        int fontIndex = Theme.indexOfFontSize(mSettings.getFontSize());
        int lineIndex = lineIndexOf(mSettings.getLineHeight());
        styleStep(mFontMinus, fontIndex > 0);
        styleStep(mFontPlus, fontIndex < Theme.FONT_SIZES.length - 1);
        styleStep(mLineMinus, lineIndex > 0);
        styleStep(mLinePlus, lineIndex < Theme.LINE_HEIGHTS.length - 1);
    }

    private void styleStep(TextView btn, boolean isEnabled) {
        if (mPalette == null) {
            return;
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Theme.mix(mPalette.mFg, mPalette.mBg, 0.05f));
        bg.setStroke(dp(1), mPalette.mBorder);
        btn.setBackground(bg);
        btn.setTextColor(isEnabled ? mPalette.mFg : Theme.mix(mPalette.mFg, mPalette.mBg, 0.6f));
        btn.setAlpha(isEnabled ? 1f : 0.45f);
    }

    /** 字号快捷档：标准 / 舒适 / 大字 / 特大 / 超大，点一下直接切到对应档位（每行最多 3 个） */
    private void buildFontPresetRow() {
        if (mFontPresetRow == null) {
            return;
        }
        mFontPresetRow.removeAllViews();
        int current = mSettings.getFontSize();
        LinearLayout row = null;
        for (int i = 0; i < Theme.FONT_PRESETS.length; i++) {
            if (i % PRESETS_PER_ROW == 0) {
                row = new LinearLayout(mActivity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                mFontPresetRow.addView(row);
            }
            int size = Theme.FONT_PRESETS[i];
            String name = i < Theme.FONT_PRESET_NAMES.length ? Theme.FONT_PRESET_NAMES[i] : String.valueOf(size);
            TextView chip = addChip(row, v -> applyFontIndex(Theme.indexOfFontSize(size)));
            chip.setText(name + " " + size);
            styleChip(chip, size == current);
        }
    }

    private void buildAnimRow() {
        mAnimRow.removeAllViews();
        boolean isDegraded = !PageFlip.effectiveAnim(mSettings.getPageAnim(), mSettings.getFontSize())
                .equals(mSettings.getPageAnim());
        mAnimTitle.setText(isDegraded ? "翻页动画 · 超大字号已自动关闭" : "翻页动画");
        mAnimTitle.setTextColor(mPalette.mSub);
        for (int i = 0; i < Theme.PAGE_ANIMS.length; i++) {
            String key = Theme.PAGE_ANIMS[i];
            TextView chip = addChip(mAnimRow, v -> {
                mSettings.setPageAnim(key);
                refresh();
            });
            chip.setText(Theme.PAGE_ANIM_NAMES[i]);
            styleChip(chip, key.equals(mSettings.getPageAnim()));
        }
    }

    /** 翻页方式三档：点击+滑动 / 仅滑动 / 仅点击 */
    private void buildTurnRow() {
        mTurnRow.removeAllViews();
        String current = PageFlip.normalizeTurnMode(mSettings.getTurnMode());
        for (int i = 0; i < Theme.TURN_MODES.length; i++) {
            String key = Theme.TURN_MODES[i];
            TextView chip = addChip(mTurnRow, v -> {
                mSettings.setTurnMode(key);
                refresh();
            });
            chip.setText(Theme.TURN_MODE_NAMES[i]);
            styleChip(chip, key.equals(current));
        }
        mTurnTitle.setTextColor(mPalette.mSub);
    }

    /** 手势开关：滑动方向 / 点字不翻页 / 注音自动记生字本 */
    private void buildGestureRow() {
        mGestureRow.removeAllViews();
        boolean isSwipeTurn = PageFlip.isSwipeTurn(mSettings.getTurnMode());
        LinearLayout row = addGestureRow();
        TextView reverse = addChip(row, v -> {
            mSettings.setSwipeReverse(!mSettings.isSwipeReverse());
            refresh();
        });
        reverse.setText(mSettings.isSwipeReverse() ? "滑动：左→右下一页" : "滑动：右→左下一页");
        styleChip(reverse, mSettings.isSwipeReverse());
        reverse.setAlpha(isSwipeTurn ? 1f : 0.45f);

        row = addGestureRow();
        TextView precise = addChip(row, v -> {
            mSettings.setPrecise(!mSettings.isPrecise());
            refresh();
        });
        precise.setText(mSettings.isPrecise() ? "点字不翻页：开" : "点字不翻页：关");
        styleChip(precise, mSettings.isPrecise());

        TextView autoVocab = addChip(row, v -> {
            mSettings.setAutoVocab(!mSettings.isAutoVocab());
            refresh();
        });
        autoVocab.setText(mSettings.isAutoVocab() ? "注音记生字本：开" : "注音记生字本：关");
        styleChip(autoVocab, mSettings.isAutoVocab());

        String mode = PageFlip.normalizeTurnMode(mSettings.getTurnMode());
        String hint;
        if ("swipe".equals(mode)) {
            hint = "仅滑动：点左右两侧不翻页，点中间仍可呼出顶栏与设置。";
        } else if ("taponly".equals(mode)) {
            hint = "仅点击：左右滑动不翻页，点左 1/3 前翻、右 1/3 后翻。";
        } else {
            hint = "点击+滑动：点左右两侧与左右滑动都能翻页。";
        }
        hint = hint + (mSettings.isSwipeReverse()
                ? " 方向：左→右下一页、右→左上一页。" : " 方向：右→左下一页、左→右上一页。");
        mGestureHint.setText(hint);
        mGestureHint.setTextColor(mPalette.mSub);
    }

    /** 手势区新建一行横向 chip 容器 */
    private LinearLayout addGestureRow() {
        LinearLayout row = new LinearLayout(mActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mGestureRow.addView(row);
        return row;
    }

    /** 朗读：语速档 + 停顿档，各一行 chip */
    private void buildSpeechRow() {
        mSpeechRow.removeAllViews();
        mSpeechTitle.setTextColor(mPalette.mSub);
        float speed = mSettings.getSpeechSpeed();
        LinearLayout row = addSpeechRow();
        addSpeechLabel(row, "语速");
        for (int i = 0; i < SpeechPace.SPEED_VALUES.length; i++) {
            float value = SpeechPace.SPEED_VALUES[i];
            TextView chip = addChip(row, v -> {
                mSettings.setSpeechSpeed(value);
                mHost.onSpeechPaceChanged();
                refresh();
            });
            chip.setText(SpeechPace.SPEED_NAMES[i]);
            styleChip(chip, Math.abs(value - speed) < 0.001f);
        }
        float pause = mSettings.getSpeechPause();
        row = addSpeechRow();
        addSpeechLabel(row, "停顿");
        for (int i = 0; i < SpeechPace.PAUSE_VALUES.length; i++) {
            float value = SpeechPace.PAUSE_VALUES[i];
            TextView chip = addChip(row, v -> {
                mSettings.setSpeechPause(value);
                mHost.onSpeechPaceChanged();
                refresh();
            });
            chip.setText(SpeechPace.PAUSE_NAMES[i]);
            styleChip(chip, Math.abs(value - pause) < 0.001f);
        }
    }

    /** 朗读区新建一行横向 chip 容器 */
    private LinearLayout addSpeechRow() {
        LinearLayout row = new LinearLayout(mActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mSpeechRow.addView(row);
        return row;
    }

    /** 朗读区行首的小标签 */
    private void addSpeechLabel(LinearLayout row, String text) {
        TextView label = new TextView(mActivity);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setTextColor(mPalette.mSub);
        label.setPadding(0, dp(7), dp(8), dp(7));
        row.addView(label);
    }

    private void buildPyRow() {
        mPyRow.removeAllViews();
        for (int i = 0; i < Theme.PY_LEVELS.length; i++) {
            int level = Theme.PY_LEVELS[i];
            TextView chip = addChip(mPyRow, v -> {
                mSettings.setPyLevel(level);
                mHost.onRepaginate();
                refresh();
            });
            chip.setText(Theme.PY_LEVEL_NAMES[i]);
            styleChip(chip, level == mSettings.getPyLevel());
        }
    }

    private void buildThemeRow() {
        mThemeRow.removeAllViews();
        boolean isCustom = mSettings.isCustomTheme();
        for (Theme.Palette palette : Theme.PALETTES) {
            boolean isSelected = !isCustom && palette.mKey.equals(mSettings.getThemeKey());
            mThemeRow.addView(buildSwatch(palette, isSelected));
        }
        mThemeTitle.setText("主题配色 · " + (isCustom ? "自定义" : mSettings.palette().mName));
        mThemeTitle.setTextColor(mPalette.mSub);
    }

    private View buildSwatch(Theme.Palette palette, boolean isSelected) {
        LinearLayout item = new LinearLayout(mActivity);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginEnd(dp(10));
        item.setLayoutParams(params);

        View circle = new View(mActivity);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(palette.mBg);
        bg.setStroke(dp(isSelected ? 3 : 1), isSelected ? mPalette.mRuby : palette.mBorder);
        circle.setBackground(bg);
        int size = dp(SWATCH_SIZE_DP);
        item.addView(circle, new LinearLayout.LayoutParams(size, size));

        TextView name = new TextView(mActivity);
        name.setText(palette.mName);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        name.setTextColor(isSelected ? mPalette.mFg : mPalette.mSub);
        item.addView(name);

        item.setOnClickListener(v -> {
            mSettings.setThemeKey(palette.mKey);
            mSettings.clearCustomTheme();
            mHost.onThemeChanged();
            refresh();
        });
        return item;
    }

    private void styleChip(TextView chip, boolean isSelected) {
        // v1.9.6 起所有按钮统一「浅底深字」：选中态只把底色微加深、描边换强调色并加粗，
        // 不再用深底浅字（与顶栏胶囊按钮同一风格）
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(CHIP_RADIUS_DP));
        bg.setColor(Theme.mix(mPalette.mFg, mPalette.mBg, isSelected ? 0.10f : 0.05f));
        bg.setStroke(dp(isSelected ? 2 : 1), isSelected ? mPalette.mRuby : mPalette.mBorder);
        chip.setTextColor(mPalette.mFg);
        chip.setBackground(bg);
    }

    private void applyPalette() {
        if (mSheet != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(mPalette.mBg);
            float r = dp(SHEET_RADIUS_DP);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            mSheet.setBackground(bg);
        }
        mHandle.setBackgroundColor(Theme.mix(mPalette.mFg, mPalette.mBg, 0.25f));
        mFontTitle.setTextColor(mPalette.mFg);
        mLineTitle.setTextColor(mPalette.mFg);
        mFontValue.setTextColor(mPalette.mSub);
        mLineValue.setTextColor(mPalette.mSub);
        mAnimTitle.setTextColor(mPalette.mSub);
        mTurnTitle.setTextColor(mPalette.mSub);
        mSpeechTitle.setTextColor(mPalette.mSub);
        mGestureHint.setTextColor(mPalette.mSub);
        mPyTitle.setTextColor(mPalette.mSub);
        mThemeTitle.setTextColor(mPalette.mSub);
        mHint.setTextColor(mPalette.mSub);
        mDivider1.setBackgroundColor(mPalette.mBorder);
        mDivider2.setBackgroundColor(mPalette.mBorder);
        mDivider3.setBackgroundColor(mPalette.mBorder);
        tintSeek(mFontSeek);
        tintSeek(mLineSeek);
        refreshStepButtons();
    }

    private void tintSeek(SeekBar seek) {
        ColorStateList tint = ColorStateList.valueOf(mPalette.mRuby);
        seek.setProgressTintList(tint);
        seek.setThumbTintList(tint);
    }

    private static int lineIndexOf(float lineHeight) {
        int best = 0;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < Theme.LINE_HEIGHTS.length; i++) {
            float diff = Math.abs(Theme.LINE_HEIGHTS[i] - lineHeight);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }

    private int dp(int value) {
        return Math.round(value * mActivity.getResources().getDisplayMetrics().density);
    }
}

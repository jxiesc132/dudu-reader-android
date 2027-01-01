package com.dudu.reader.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.dudu.reader.R;
import com.dudu.reader.data.Theme;

/**
 * 把书架、生字本、对话框刷成与阅读页同一套羊皮纸风格：
 * 圆角卡片、主题文字色、胶囊按钮、透明系统栏。
 *
 * @author AI-Generated
 */
public final class UiStyle {

    private static final int CARD_RADIUS_DP = 14;
    private static final int TILE_RADIUS_DP = 12;
    private static final int DIALOG_RADIUS_DP = 16;
    private static final int DIALOG_INSET_DP = 16;
    private static final float CARD_LIGHT_MIX = 0.55f;
    private static final float CARD_DARK_MIX = 0.55f;
    private static final float TILE_MIX = 0.16f;
    private static final float DARK_LUMINANCE = 0.4f;
    private static final float LIGHT_STATUS_LUMINANCE = 0.45f;

    private UiStyle() {
    }

    /**
     * 卡片底：浅色主题往白色提亮，深色主题往边框色提亮，带 1dp 描边；
     * 可点时叠一层 Ripple。
     *
     * @param context     取密度用
     * @param palette     当前主题
     * @param isClickable 是否加点击水波
     * @return 卡片背景 drawable
     */
    public static Drawable card(Context context, Theme.Palette palette, boolean isClickable) {
        float density = context.getResources().getDisplayMetrics().density;
        float radius = CARD_RADIUS_DP * density;
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(cardFill(palette));
        shape.setCornerRadius(radius);
        shape.setStroke(Math.max(1, Math.round(density)), palette.mBorder);
        if (!isClickable) {
            return shape;
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(Theme.mix(palette.mFg, palette.mBg, 0.12f)),
                shape, mask);
    }

    /** 书架书本图标的底衬：强调色的浅混色圆角小方块 */
    public static Drawable tile(Context context, Theme.Palette palette) {
        float density = context.getResources().getDisplayMetrics().density;
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Theme.mix(palette.mRuby, palette.mBg, TILE_MIX));
        shape.setCornerRadius(TILE_RADIUS_DP * density);
        return shape;
    }

    /** 卡片填充色：浅色主题偏白，深色主题偏边框色 */
    private static int cardFill(Theme.Palette palette) {
        if (Theme.luminance(palette.mBg) < DARK_LUMINANCE) {
            return Theme.mix(palette.mBorder, palette.mBg, CARD_DARK_MIX);
        }
        return Theme.mix(0xFFFFFFFF, palette.mBg, CARD_LIGHT_MIX);
    }

    /**
     * 让页面铺到系统栏下面：状态栏 / 导航栏透明，图标深浅按底色亮度切换。
     *
     * @param activity 页面
     * @param palette  当前主题
     */
    public static void edgeToEdge(Activity activity, Theme.Palette palette) {
        Window window = activity.getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        boolean isLight = Theme.luminance(palette.mBg) > LIGHT_STATUS_LUMINANCE;
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window,
                window.getDecorView());
        controller.setAppearanceLightStatusBars(isLight);
        controller.setAppearanceLightNavigationBars(isLight);
    }

    /**
     * 系统栏与刘海避让：根布局左右下按 insets 留白，顶栏上内边距叠加状态栏高度，
     * 顶栏底色才能一直铺到状态栏下面。
     *
     * @param root   根布局
     * @param topBar 顶栏
     */
    public static void applyInsets(final View root, final View topBar) {
        // 重复调用时基准取第一次记下的原值，否则每次 onResume 都会再叠一次状态栏高度
        int[] base = (int[]) root.getTag(R.id.tag_insets_base);
        if (base == null) {
            base = new int[]{root.getPaddingLeft(), root.getPaddingTop(),
                    root.getPaddingRight(), root.getPaddingBottom(),
                    topBar.getPaddingLeft(), topBar.getPaddingTop(),
                    topBar.getPaddingRight(), topBar.getPaddingBottom()};
            root.setTag(R.id.tag_insets_base, base);
        }
        final int rootLeft = base[0];
        final int rootTop = base[1];
        final int rootRight = base[2];
        final int rootBottom = base[3];
        final int barLeft = base[4];
        final int barTop = base[5];
        final int barRight = base[6];
        final int barBottom = base[7];
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            root.setPadding(rootLeft + bars.left, rootTop, rootRight + bars.right,
                    rootBottom + bars.bottom);
            topBar.setPadding(barLeft, barTop + bars.top, barRight, barBottom);
            return insets;
        });
        // 回调要等下一次布局才来，这里主动请求一次，免得沿用上次的 padding
        ViewCompat.requestApplyInsets(root);
    }

    /**
     * 把已 show() 的 AlertDialog 刷成当前主题：圆角主题底、主题文字色、胶囊按钮、列表项文字色。
     *
     * @param dialog  已显示的对话框
     * @param palette 当前主题
     */
    public static void styleDialog(AlertDialog dialog, Theme.Palette palette) {
        if (dialog == null || palette == null) {
            return;
        }
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(dialogBackground(dialog.getContext(), palette));
        }
        Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        View decor = window == null ? null : window.getDecorView();
        if (decor != null) {
            tintDialogView(decor, palette, positive, negative, neutral);
        }
        if (positive != null) {
            PillButton.style(positive, palette, true, positive.isEnabled());
        }
        if (negative != null) {
            PillButton.style(negative, palette, false, negative.isEnabled());
        }
        if (neutral != null) {
            PillButton.style(neutral, palette, false, neutral.isEnabled());
        }
        tintList(dialog, palette);
    }

    /** 对话框窗口背景：16dp 留白 + 圆角主题底 + 1dp 描边 */
    private static Drawable dialogBackground(Context context, Theme.Palette palette) {
        float density = context.getResources().getDisplayMetrics().density;
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(palette.mBg);
        shape.setCornerRadius(DIALOG_RADIUS_DP * density);
        shape.setStroke(Math.max(1, Math.round(density)), palette.mBorder);
        int inset = Math.round(DIALOG_INSET_DP * density);
        return new InsetDrawable(shape, inset, inset, inset, inset);
    }

    /** 递归刷对话框里的文字、输入框与自定义布局按钮 */
    private static void tintDialogView(View view, Theme.Palette palette,
                                       Button positive, Button negative, Button neutral) {
        if (view instanceof Button) {
            if (view != positive && view != negative && view != neutral) {
                PillButton.style((Button) view, palette, false, view.isEnabled());
            }
            return;
        }
        if (view instanceof EditText) {
            EditText edit = (EditText) view;
            edit.setTextColor(palette.mFg);
            edit.setHintTextColor(palette.mSub);
            edit.setBackgroundTintList(ColorStateList.valueOf(palette.mRuby));
            return;
        }
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            boolean isSub = text.getId() == android.R.id.message
                    || text.getId() == R.id.dialogSubLabel
                    || text.getId() == R.id.dialogSubLabel2
                    || text.getId() == R.id.recordStatus;
            text.setTextColor(isSub ? palette.mSub : palette.mFg);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintDialogView(group.getChildAt(i), palette, positive, negative, neutral);
            }
        }
    }

    /** 给 setItems 的列表套一层文字色代理，滚动复用时颜色不丢 */
    private static void tintList(AlertDialog dialog, Theme.Palette palette) {
        ListView list = dialog.getListView();
        if (list == null) {
            return;
        }
        ListAdapter inner = list.getAdapter();
        if (inner == null || inner instanceof TintAdapter) {
            return;
        }
        // setAdapter 会把 ListView 的单选状态清掉，先记下来，换完适配器再恢复
        int checkedPos = list.getCheckedItemPosition();
        list.setAdapter(new TintAdapter(inner, palette.mFg));
        if (checkedPos >= 0) {
            list.setItemChecked(checkedPos, true);
        }
    }

    /** 列表适配器代理：原样转发，只把每一项的文字刷成主题色 */
    private static final class TintAdapter extends BaseAdapter {

        private final ListAdapter mInner;
        private final int mColor;

        TintAdapter(ListAdapter inner, int color) {
            mInner = inner;
            mColor = color;
        }

        @Override
        public int getCount() {
            return mInner.getCount();
        }

        @Override
        public Object getItem(int position) {
            return mInner.getItem(position);
        }

        @Override
        public long getItemId(int position) {
            return mInner.getItemId(position);
        }

        @Override
        public int getItemViewType(int position) {
            return mInner.getItemViewType(position);
        }

        @Override
        public int getViewTypeCount() {
            return mInner.getViewTypeCount();
        }

        @Override
        public boolean hasStableIds() {
            return mInner.hasStableIds();
        }

        @Override
        public boolean isEmpty() {
            return mInner.isEmpty();
        }

        @Override
        public boolean areAllItemsEnabled() {
            return mInner.areAllItemsEnabled();
        }

        @Override
        public boolean isEnabled(int position) {
            return mInner.isEnabled(position);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = mInner.getView(position, convertView, parent);
            if (view instanceof TextView) {
                ((TextView) view).setTextColor(mColor);
            }
            return view;
        }
    }
}

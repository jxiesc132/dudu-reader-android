package com.dudu.reader.data;

/**
 * 阅读主题与字号档位。配色沿用小程序 theme.js 的低蓝光取向。
 */
public final class Theme {

    /** 主题配色：背景、正文、辅助文字、拼音、边框 */
    public static class Palette {
        public final String mKey;
        public final String mName;
        public final int mBg;
        public final int mFg;
        public final int mSub;
        public final int mRuby;
        public final int mBorder;

        Palette(String key, String name, int bg, int fg, int sub, int ruby, int border) {
            mKey = key;
            mName = name;
            mBg = bg;
            mFg = fg;
            mSub = sub;
            mRuby = ruby;
            mBorder = border;
        }
    }

    public static final Palette[] PALETTES = {
            new Palette("paper", "羊皮纸", 0xFFF6F0E2, 0xFF3A3228, 0xFF8B7E6B, 0xFFA0522D, 0xFFE3D8C2),
            new Palette("green", "护眼绿", 0xFFC7EDCC, 0xFF22372A, 0xFF5B7A63, 0xFFB2591F, 0xFFA9D9B1),
            new Palette("eyecare", "豆沙绿", 0xFFDCE7D8, 0xFF33382F, 0xFF6E7A69, 0xFFA2542A, 0xFFC6D4C0),
            new Palette("sepia", "复古棕", 0xFFEADFC8, 0xFF43372A, 0xFF8A7960, 0xFFA0522D, 0xFFDCCDB0),
            new Palette("white", "纯白", 0xFFFFFFFF, 0xFF2B2B2B, 0xFF8C8C8C, 0xFFA0522D, 0xFFECECEC),
            new Palette("night", "夜间", 0xFF1C1E1F, 0xFFB9B4AA, 0xFF76736C, 0xFFD0A273, 0xFF333638)
    };

    /** 21 档字号（rpx）：前 8 档沿用原版，末三档为长辈超大字号 */
    public static final int[] FONT_SIZES = {
            32, 36, 40, 44, 48, 52, 56, 60,
            68, 76, 84, 92, 100, 110, 120,
            140, 160, 180, 200, 220, 240
    };

    /** 字号快捷档：标准 / 舒适 / 大字 / 特大 / 超大，与小程序预设一致并补上中间两档 */
    public static final String[] FONT_PRESET_NAMES = {"标准", "舒适", "大字", "特大", "超大"};
    public static final int[] FONT_PRESETS = {40, 60, 120, 180, 240};

    /** 翻页动画三档：平推（整页平移）、翻卷（纯 2D 仿真翻页）、无动画 */
    public static final String[] PAGE_ANIMS = {"slide", "curl", "none"};
    public static final String[] PAGE_ANIM_NAMES = {"平推", "翻卷", "无动画"};

    /** 翻页方式三档：点击+滑动 / 仅滑动 / 仅点击 */
    public static final String[] TURN_MODES = {"tap", "swipe", "taponly"};
    public static final String[] TURN_MODE_NAMES = {"点击+滑动", "仅滑动", "仅点击"};

    /** 行距档位 */
    public static final float[] LINE_HEIGHTS = {1.6f, 1.8f, 2.0f, 2.2f, 2.4f};

    /** 注音档：0 关闭 / 1 全注 / 2 高频 / 3 中频 / 4 低频 */
    public static final int[] PY_LEVELS = {1, 2, 3, 4, 0};
    public static final String[] PY_LEVEL_NAMES = {"全注", "高频", "中频", "低频", "关闭"};

    private Theme() {
    }

    public static Palette paletteOf(String key) {
        for (Palette p : PALETTES) {
            if (p.mKey.equals(key)) {
                return p;
            }
        }
        return PALETTES[0];
    }

    /**
     * 用用户挑的背景 / 前景色派生一整套配色。
     * 拼音色、辅助色、边框都按原预设与背景的相对关系换算：
     *   · 拼音色沿用原预设的拼音色，只按「新背景的亮度」压一点，保证在深色底上也能看清；
     *   · 辅助文字色 = 前景色与背景色 35% 混合，天然带对比又不会抢正文；
     *   · 边框色 = 背景色与前景色 12% 混合，和背景几乎同调。
     */
    public static Palette derive(Palette base, int bg, int fg) {
        int sub = blend(fg, bg, 0.35f);
        int border = blend(fg, bg, 0.12f);
        int ruby = adjustRuby(base.mRuby, bg);
        return new Palette("custom", "自定义", bg, fg, sub, ruby, border);
    }

    /** 把前景色以 ratio 的比例混进背景色 */
    private static int blend(int from, int to, float ratio) {
        float r = ratio < 0f ? 0f : Math.min(1f, ratio);
        int a = 0xFF;
        int rr = Math.round(channel(from, 16) * r + channel(to, 16) * (1f - r));
        int gg = Math.round(channel(from, 8) * r + channel(to, 8) * (1f - r));
        int bb = Math.round(channel(from, 0) * r + channel(to, 0) * (1f - r));
        return (a << 24) | (rr << 16) | (gg << 8) | bb;
    }

    /** 公开的混色入口：界面拿它算选中态底色 */
    public static int mix(int from, int to, float ratio) {
        return blend(from, to, ratio);
    }

    /** 朗读高亮底色：强调色按比例混进背景，浅底暖黄、深底暗金 */
    public static int highlightColorOf(Palette palette) {
        return blend(palette.mRuby, palette.mBg, 0.24f);
    }

    private static int channel(int color, int shift) {
        return (color >> shift) & 0xFF;
    }

    /** 拼音色：深色底上提亮，浅色底上压暗，避免夜间模式下拼音糊成一片 */
    private static int adjustRuby(int ruby, int bg) {
        float luminance = luminance(bg);
        if (luminance < 0.4f) {
            return blend(0xFFFFFFFF, ruby, 0.28f);
        }
        return blend(0xFF000000, ruby, 0.18f);
    }

    /** 感知亮度 0~1（sRGB 加权） */
    public static float luminance(int color) {
        return (0.299f * channel(color, 16) + 0.587f * channel(color, 8)
                + 0.114f * channel(color, 0)) / 255f;
    }

    /** 章节标题字号：按档位索引加一档，末档按 1.15 倍放大 */
    public static int titleFontSizeOf(int fontSize) {
        for (int i = 0; i < FONT_SIZES.length; i++) {
            if (FONT_SIZES[i] == fontSize) {
                return i + 1 < FONT_SIZES.length
                        ? FONT_SIZES[i + 1]
                        : Math.round(fontSize * 1.15f);
            }
        }
        return Math.round(fontSize * 1.1f);
    }

    /** 字号在档位表中的下标，非标准值时返回最接近档位 */
    public static int indexOfFontSize(int fontSize) {
        int best = 0;
        int bestDiff = Integer.MAX_VALUE;
        for (int i = 0; i < FONT_SIZES.length; i++) {
            int diff = Math.abs(FONT_SIZES[i] - fontSize);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }

    public static String pyLevelName(int level) {
        for (int i = 0; i < PY_LEVELS.length; i++) {
            if (PY_LEVELS[i] == level) {
                return PY_LEVEL_NAMES[i];
            }
        }
        return "中频";
    }
}

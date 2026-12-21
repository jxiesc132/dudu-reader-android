package com.dudu.reader.tts;

/**
 * 朗读语速与停顿档位：设置页选档，合成与播放时按档换算。
 * 语速交给 ZipVoice 的 speed 参数，句间停顿按句尾标点分档后再乘停顿倍率。
 *
 * @author AI-Generated
 */
public final class SpeechPace {

    /** 语速档位取值，与 {@link #SPEED_NAMES} 一一对应 */
    public static final float[] SPEED_VALUES = {0.85f, 1.0f, 1.2f};
    /** 语速档位名称 */
    public static final String[] SPEED_NAMES = {"0.85×", "1.0×", "1.2×"};
    /** 停顿档位倍率，与 {@link #PAUSE_NAMES} 一一对应 */
    public static final float[] PAUSE_VALUES = {0.6f, 1.0f, 1.8f};
    /** 停顿档位名称 */
    public static final String[] PAUSE_NAMES = {"短", "标准", "长"};
    /** 默认语速与默认停顿倍率 */
    public static final float DEFAULT_SPEED = 1.0f;
    public static final float DEFAULT_PAUSE = 1.0f;
    /** 句末标点后的停顿毫秒数（标准倍率） */
    private static final int SENTENCE_GAP_MS = 260;
    /** 段末停顿毫秒数（标准倍率） */
    private static final int PARAGRAPH_GAP_MS = 520;
    /** 逗号类标点或长句硬切后的停顿毫秒数（标准倍率） */
    private static final int CLAUSE_GAP_MS = 130;
    /** 停顿下限，倍率调小后也留一点气口 */
    private static final int MIN_GAP_MS = 40;
    /** 模型内部停顿的基础压缩比例 */
    private static final float BASE_SILENCE_SCALE = 0.2f;
    /** 模型内部停顿压缩比例的上下限，落在 sherpa-onnx 允许的 [0.01, 10] 内 */
    private static final float MIN_SILENCE_SCALE = 0.05f;
    private static final float MAX_SILENCE_SCALE = 1.0f;

    private SpeechPace() {
    }

    /**
     * 按句尾标点算句间停顿毫秒数。
     *
     * @param sentenceText     句子原文
     * @param isParagraphEnd   是否段落末句
     * @param pauseScale       停顿倍率，见 {@link #PAUSE_VALUES}
     * @return 停顿毫秒数
     */
    public static int gapMs(String sentenceText, boolean isParagraphEnd, float pauseScale) {
        int base;
        if (isParagraphEnd) {
            base = PARAGRAPH_GAP_MS;
        } else {
            char tail = tailChar(sentenceText);
            base = tail != 0 && TextSplitter.END_PUNCT.indexOf(tail) >= 0
                    ? SENTENCE_GAP_MS : CLAUSE_GAP_MS;
        }
        int gap = Math.round(base * pauseScale);
        return Math.max(MIN_GAP_MS, gap);
    }

    /** 模型内部停顿的压缩比例，随停顿档位缩放 */
    public static float silenceScaleOf(float pauseScale) {
        float scale = BASE_SILENCE_SCALE * pauseScale;
        return Math.max(MIN_SILENCE_SCALE, Math.min(MAX_SILENCE_SCALE, scale));
    }

    /** 句尾最后一个有效字符，跳过收尾引号、括号与空白 */
    private static char tailChar(String text) {
        if (text == null) {
            return 0;
        }
        for (int i = text.length() - 1; i >= 0; i--) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch) || TextSplitter.CLOSERS.indexOf(ch) >= 0) {
                continue;
            }
            return ch;
        }
        return 0;
    }
}

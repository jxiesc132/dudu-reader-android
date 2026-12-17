package com.dudu.reader.tts;

/**
 * 参考音裁剪：把录音首尾的静音切掉，只留真正说话的那一段。
 * 用户点下录音后往往要愣一两秒才开口，句末又会多留一截空白，
 * 这些静音会被算进 prompt 特征里，让每一步 decoder 都多算一截空帧，
 * 还会把模型的语速预测整体拉慢，所以合成前先裁掉。
 * 只切首尾静音，不动中间的字音对应，参考文本的音素仍然覆盖整段音频。
 *
 * @author AI-Generated
 */
public final class VoiceTrim {

    /** 静音判定的窗长，20ms 一窗，足够区分说话与呼吸 */
    private static final int WINDOW_MS = 20;
    /** 相对峰值低于此比例算静音，避开底噪 */
    private static final float RELATIVE_THRESHOLD = 0.03f;
    /** 绝对下限，整段都很轻时也不至于把语音判成静音 */
    private static final float ABSOLUTE_THRESHOLD = 0.002f;
    /** 前后各留一点余量，免得把字头字尾的辅音切掉 */
    private static final int PAD_MS = 100;

    private VoiceTrim() {
    }

    /**
     * 裁掉首尾静音。
     *
     * @param samples 单声道采样，范围 [-1, 1]
     * @param rate    采样率
     * @return 裁剪后的采样；整段都静音或过短时原样返回
     */
    public static float[] trim(float[] samples, int rate) {
        if (samples == null || samples.length == 0 || rate <= 0) {
            return samples == null ? new float[0] : samples;
        }
        int step = Math.max(1, rate * WINDOW_MS / 1000);
        int windows = samples.length / step;
        if (windows < 2) {
            return samples;
        }
        float peak = 0f;
        float[] rms = new float[windows];
        for (int w = 0; w < windows; w++) {
            float sum = 0f;
            int base = w * step;
            for (int i = 0; i < step; i++) {
                float v = samples[base + i];
                sum += v * v;
            }
            rms[w] = (float) Math.sqrt(sum / step);
            if (rms[w] > peak) {
                peak = rms[w];
            }
        }
        float threshold = Math.max(peak * RELATIVE_THRESHOLD, ABSOLUTE_THRESHOLD);
        int first = -1;
        int last = -1;
        for (int w = 0; w < windows; w++) {
            if (rms[w] > threshold) {
                if (first < 0) {
                    first = w;
                }
                last = w;
            }
        }
        if (first < 0) {
            return samples;
        }
        int pad = rate * PAD_MS / 1000;
        int from = Math.max(0, first * step - pad);
        int to = Math.min(samples.length, (last + 1) * step + pad);
        if (to - from >= samples.length) {
            return samples;
        }
        float[] out = new float[to - from];
        System.arraycopy(samples, from, out, 0, out.length);
        return out;
    }
}

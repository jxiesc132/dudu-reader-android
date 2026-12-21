package com.dudu.reader.tts;


import com.k2fsa.sherpa.onnx.GenerationConfig;
import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig;
import com.k2fsa.sherpa.onnx.WaveData;
import com.k2fsa.sherpa.onnx.WaveReader;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * 本地零样本克隆朗读引擎，基于 sherpa-onnx + ZipVoice-Distill INT8。
 * 一次装载模型后可反复合成；音色由 {@link #setVoice} 指定，合成时把参考音特征一起送进 decoder。
 * 文本读音完全由传入的音素序列决定，因此多音字走 App 自己的注音引擎，不依赖模型自带词典。
 *
 * @author AI-Generated
 */
public class LocalTts {

    private static final String TAG = "LocalTts";
    /** 采样率固定 24kHz，由 vocos_24khz 决定 */
    public static final int SAMPLE_RATE = 24000;
    /** 参考音频最短时长，短于此长度克隆不稳定 */
    private static final float MIN_REF_SECONDS = 2.0f;
    /** 参考音频最长时长，超出部分截断，避免 prompt 特征过长拖慢每一步 */
    private static final float MAX_REF_SECONDS = 12.0f;
    /** 线程数：4 线程实测 RTF 0.87，再高收益递减 */
    private static final int NUM_THREADS = 4;
    /** flow-matching 步数：4 步音质已可用，8 步约翻倍耗时 */
    private static final int DEFAULT_STEPS = 4;
    /**
     * 模型内部再按逗号切子句的阈值，单位是 token。
     * 取一个远大于单句的 token 数，等于让模型别切：句子已经由 {@link TextSplitter} 切好，
     * 模型再按逗号切会让每个子句各自跑一遍 encoder+decoder+vocoder，耗时接近翻倍且停顿生硬。
     */
    private static final int MIN_WORDS = 100000;
    /** 参考音最短时长，裁掉首尾静音后短于此长度就拒绝，模型对短参考音克隆不稳定 */
    private static final float MIN_TRIMMED_SECONDS = 1.5f;
    /** 语速倍率下限与上限 */
    private static final float MIN_SPEED = 0.5f;
    private static final float MAX_SPEED = 2.0f;

    private final File mModelDir;
    private OfflineTts mTts;
    private float[] mRefSamples;
    private int mRefRate;
    private String mRefText = "";
    private String[] mRefTokens = new String[0];
    /** 合成语速，1.0 为原速 */
    private volatile float mSpeed = SpeechPace.DEFAULT_SPEED;
    /** 模型内部停顿的压缩比例 */
    private volatile float mSilenceScale = SpeechPace.silenceScaleOf(SpeechPace.DEFAULT_PAUSE);

    public LocalTts(File modelDir) {
        mModelDir = modelDir;
    }

    /** 模型文件是否齐备 */
    public static boolean isReady(File modelDir) {
        for (TtsModels.Entry entry : TtsModels.ALL) {
            File file = new File(modelDir, entry.mName);
            if (!file.exists() || file.length() != entry.mBytes) {
                return false;
            }
        }
        return true;
    }

    /** 装载模型，耗时约 1.5~2s，需放在后台线程 */
    public synchronized void load() {
        if (mTts != null) {
            return;
        }
        // data_dir 与 lexicon 留空：文本读音全部由音素序列给出，不经过模型自带词典
        OfflineTtsZipVoiceModelConfig zipvoice = new OfflineTtsZipVoiceModelConfig(
                new File(mModelDir, TtsModels.TOKENS.mName).getAbsolutePath(),
                new File(mModelDir, TtsModels.ENCODER.mName).getAbsolutePath(),
                new File(mModelDir, TtsModels.DECODER.mName).getAbsolutePath(),
                new File(mModelDir, TtsModels.VOCODER.mName).getAbsolutePath(),
                "", "", 0.1f, 0.5f, 0.1f, 1.0f);
        OfflineTtsModelConfig model = new OfflineTtsModelConfig(
                new OfflineTtsVitsModelConfig(),
                new OfflineTtsMatchaModelConfig(),
                new OfflineTtsKokoroModelConfig(),
                zipvoice,
                new OfflineTtsKittenModelConfig(),
                new OfflineTtsPocketModelConfig(),
                new OfflineTtsSupertonicModelConfig(),
                NUM_THREADS, false, "cpu");
        mTts = new OfflineTts(null, new OfflineTtsConfig(model, "", "", 1, 0.2f));
        TtsLog.i(TAG, "model loaded, sampleRate=" + mTts.sampleRate());
    }

    /**
     * 设置克隆用的音色。
     *
     * @param wavPath   16bit wav，多声道按首声道取用
     * @param text      与音频内容逐字对应的文本，必须一致，否则音质明显下降
     * @param refTokens 该文本的音素序列，必须覆盖整段音频，不能只给一部分
     */
    public synchronized void setVoice(String wavPath, String text, String[] refTokens) {
        WaveData wave = WaveReader.Companion.readWave(wavPath);
        float[] samples = wave.getSamples();
        int rate = wave.getSampleRate();
        int minLen = (int) (MIN_REF_SECONDS * rate);
        int maxLen = (int) (MAX_REF_SECONDS * rate);
        if (samples.length < minLen) {
            throw new IllegalArgumentException("参考音频太短：" + samples.length + " 采样，至少需要 " + minLen);
        }
        // 截断会让音素与音频长度脱钩，模型按错误的字音比推时长，语速整体被拉慢。
        // 录音入口已限制在 MAX_REF_SECONDS 内，这里只做兜底，宁可拒绝也不出畸形音频
        if (samples.length > maxLen) {
            throw new IllegalArgumentException("参考音频超长：" + (samples.length / rate)
                    + "s，最长支持 " + (int) MAX_REF_SECONDS + "s");
        }
        // 首尾静音会被算进 prompt 特征，每一步 decoder 都要多算这些空帧，还会把语速预测拉慢
        int rawLength = samples.length;
        samples = VoiceTrim.trim(samples, rate);
        if (samples.length < (int) (MIN_TRIMMED_SECONDS * rate)) {
            throw new IllegalArgumentException("参考音频有效语音太短："
                    + (samples.length / rate) + "s，至少需要 " + MIN_TRIMMED_SECONDS + "s");
        }
        mRefSamples = samples;
        mRefRate = rate;
        mRefText = text == null ? "" : text.trim();
        mRefTokens = refTokens == null ? new String[0] : refTokens;
        TtsLog.i(TAG, "voice set, " + samples.length + " samples @" + rate
                + " Hz (trimmed from " + rawLength + "), text=" + mRefText.length()
                + " chars, tokens=" + mRefTokens.length);
    }

    /** 是否已设置音色 */
    public synchronized boolean hasVoice() {
        return mRefSamples != null && mRefSamples.length > 0 && mRefTokens.length > 0;
    }

    /**
     * 设置语速与停顿档。
     *
     * @param speed      语速倍率，1.0 为原速
     * @param pauseScale 停顿倍率，见 {@link SpeechPace#PAUSE_VALUES}
     */
    public void setPace(float speed, float pauseScale) {
        float safeSpeed = speed > 0 ? speed : SpeechPace.DEFAULT_SPEED;
        mSpeed = Math.max(MIN_SPEED, Math.min(MAX_SPEED, safeSpeed));
        mSilenceScale = SpeechPace.silenceScaleOf(pauseScale);
    }

    /**
     * 合成一句话。
     *
     * @param tokens 待朗读文本的音素序列
     * @return 单声道 float 采样，范围 [-1, 1]；失败返回空数组
     */
    public synchronized float[] speak(String[] tokens) {
        if (mTts == null || !hasVoice() || tokens == null || tokens.length == 0) {
            return new float[0];
        }
        Map<String, String> extra = new HashMap<>();
        extra.put("min_words_in_sentence", String.valueOf(MIN_WORDS));
        // tokens[0] 是参考文本的音素，必须覆盖整段参考音频；tokens[1..] 才是待生成文本。
        // 只给参考文本的一部分会让模型按错误的字音比推时长，语速会被拉慢数倍
        String[][] all = new String[2][];
        all[0] = mRefTokens;
        all[1] = toHalfWidthPunct(tokens);
        GenerationConfig config = new GenerationConfig(
                mSilenceScale, mSpeed, 0,
                mRefSamples, mRefRate, mRefText,
                DEFAULT_STEPS, extra, null, all);
        GeneratedAudio audio = mTts.generateWithConfig(mRefText, config);
        if (audio.getSamples().length == 0) {
            TtsLog.w(TAG, "generate returned empty audio, tokens=" + tokens.length);
        }
        return audio.getSamples();
    }

    /**
     * tokens 路径只认半角标点做断句，全角标点会被当成未知 token 丢弃。
     * 这里先统一成半角，让标点真正起到停顿作用。
     */
    private static String[] toHalfWidthPunct(String[] tokens) {
        String[] out = new String[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            switch (token) {
                case "，":
                case "、":
                case "：":
                    out[i] = ",";
                    break;
                case "。":
                    out[i] = ".";
                    break;
                case "！":
                    out[i] = "!";
                    break;
                case "？":
                    out[i] = "?";
                    break;
                case "；":
                    out[i] = ";";
                    break;
                default:
                    out[i] = token;
                    break;
            }
        }
        return out;
    }

    /** 释放底层模型 */
    public synchronized void release() {
        if (mTts != null) {
            mTts.release();
            mTts = null;
        }
        mRefSamples = null;
        mRefTokens = new String[0];
    }
}

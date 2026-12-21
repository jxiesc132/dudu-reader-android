package com.dudu.reader.tts;

/**
 * 录音引导语。
 * 用户照着这句话念，录下的音频与这句话逐字对应，作为 ZipVoice 的参考音色。
 * 放在纯 Java 层是为了让自检能直接校验它的音素，不必起 Android 环境。
 *
 * @author AI-Generated
 */
public final class VoiceGuide {

    /** 引导语：21 字，带叙事语气，正常语速约 3.5~4 秒念完，落在 2~12 秒的可用区间内 */
    public static final String TEXT = "那天下午，阳光很好，他慢慢翻开了那本旧书。";

    private VoiceGuide() {
    }
}

package com.dudu.reader.tts;

/**
 * 录音引导语。
 * 用户照着这句话念，录下的音频与这句话逐字对应，作为 ZipVoice 的参考音色。
 * 放在纯 Java 层是为了让自检能直接校验它的音素，不必起 Android 环境。
 *
 * @author AI-Generated
 */
public final class VoiceGuide {

    /** 引导语：16 字，正常语速约 3 秒念完，落在 2~12 秒的可用区间内 */
    public static final String TEXT = "今天天气很好，我读一段书给你听。";

    private VoiceGuide() {
    }
}

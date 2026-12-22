package com.dudu.reader.tts;

import com.dudu.reader.data.PinyinData;
import com.dudu.reader.data.PinyinEngine;

import java.util.HashMap;
import java.util.Map;

/**
 * 朗读用的整句注音：给每个汉字定出唯一读音，供 {@link PinyinPhones} 转音素。
 * 与阅读页的四档注音共用同一套多音字定音（词组优先 + 上下文规则 + 用户手改），
 * 但这里不按稀有度跳字——朗读必须每个字都出声。
 * 送进模型前先用 {@link SpeechNormalizer} 把数字、字母转成汉字读法，
 * 否则模型只认单字符 0~9 与拉丁字母，会把「809」读成零散字母音或直接漏掉。
 *
 * @author AI-Generated
 */
public class SpeechAnnotator {

    private final PinyinEngine mEngine;

    public SpeechAnnotator(PinyinData data) {
        mEngine = new PinyinEngine(data);
    }

    /**
     * 给一句话里的每个汉字定音。
     * 返回与输入等长的数组：汉字位放带调拼音，非汉字位放原字符（标点、字母、数字）。
     */
    public String[] annotate(String text) {
        return annotate(text, null);
    }

    /**
     * 同上，并叠加用户手改读音。{@code manual} 的键是句内字符下标。
     */
    public String[] annotate(String text, Map<Integer, String> manual) {
        String[] out = new String[text.length()];
        for (int i = 0; i < text.length(); i++) {
            out[i] = String.valueOf(text.charAt(i));
        }
        // 走四档注音的最高档：多音字词组与上下文规则都在这条路径里
        PinyinEngine.Options options = new PinyinEngine.Options();
        options.mLevel = 1;
        options.mIsPrecise = true;
        if (manual != null) {
            options.mManual.putAll(manual);
        }
        for (PinyinEngine.Segment segment : mEngine.annotate(text, options)) {
            int pos = segment.mPos;
            if (pos < 0 || pos >= out.length) {
                continue;
            }
            if (segment.mIsRuby && !segment.mPinyin.isEmpty()) {
                out[pos] = segment.mPinyin;
            }
        }
        return out;
    }

    /**
     * 给一句话生成音素 token 列表。
     * 数字与字母先转成汉字读法，汉字转音素，标点原样保留（模型按标点切子句并决定停顿）。
     * 零声母（儿、哦这类）转出的首段为空，直接跳过。
     */
    public String[] toTokens(String text, Map<Integer, String> manual) {
        SpeechNormalizer.Result norm = SpeechNormalizer.normalize(text);
        String normalized = norm.mText;
        String[] chars = annotate(normalized, remapManual(manual, norm.mMap));
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < chars.length; i++) {
            // 判汉字看规范文本，chars[i] 对汉字位已经是拼音串了
            if (isHan(normalized.charAt(i))) {
                for (String token : PinyinPhones.tokens(chars[i])) {
                    append(buf, token);
                }
            } else if (!Character.isWhitespace(normalized.charAt(i))) {
                append(buf, chars[i]);
            }
        }
        return buf.length() == 0 ? new String[0] : buf.toString().split(" ");
    }

    /** 读音覆盖按原文字符下标存，规范化后要换算到规范文本的下标 */
    private static Map<Integer, String> remapManual(Map<Integer, String> manual, int[] map) {
        if (manual == null || manual.isEmpty() || map.length == 0) {
            return null;
        }
        Map<Integer, String> out = new HashMap<>();
        for (Map.Entry<Integer, String> entry : manual.entrySet()) {
            int key = entry.getKey();
            if (key >= 0 && key < map.length) {
                out.put(map[key], entry.getValue());
            }
        }
        return out.isEmpty() ? null : out;
    }

    private static void append(StringBuilder buf, String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        if (buf.length() > 0) {
            buf.append(' ');
        }
        buf.append(token);
    }

    private static boolean isHan(char ch) {
        return (ch >= 0x3400 && ch <= 0x4DBF) || (ch >= 0x4E00 && ch <= 0x9FFF)
                || (ch >= 0xF900 && ch <= 0xFAFF);
    }
}

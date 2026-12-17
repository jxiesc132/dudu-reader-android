package com.dudu.reader.tts;

import java.util.HashMap;
import java.util.Map;

/**
 * 带调拼音到 ZipVoice 音素串的转换。
 * 模型 tokens.txt 用的是「声母+0」与「韵母+调号」两段式，例如 银 → y0 in2、行 → h0 ang2。
 * 转换结果直接喂 GenerationConfig.tokens，绕开 lexicon 的单读音限制，实现多音字定音。
 *
 * @author AI-Generated
 */
public final class PinyinPhones {

    /** 声母表，长的排前面，保证 zh/ch/sh 先于 z/c/s 命中 */
    private static final String[] INITIALS = {
            "zh", "ch", "sh", "b", "p", "m", "f", "d", "t", "n", "l",
            "g", "k", "h", "j", "q", "x", "r", "z", "c", "s", "y", "w"
    };
    /** 带调元音到「元音 + 调号」的映射 */
    private static final Map<Character, String> TONE_MARKS = new HashMap<>();

    static {
        TONE_MARKS.put('ā', "a1");
        TONE_MARKS.put('á', "a2");
        TONE_MARKS.put('ǎ', "a3");
        TONE_MARKS.put('à', "a4");
        TONE_MARKS.put('ē', "e1");
        TONE_MARKS.put('é', "e2");
        TONE_MARKS.put('ě', "e3");
        TONE_MARKS.put('è', "e4");
        TONE_MARKS.put('ī', "i1");
        TONE_MARKS.put('í', "i2");
        TONE_MARKS.put('ǐ', "i3");
        TONE_MARKS.put('ì', "i4");
        TONE_MARKS.put('ō', "o1");
        TONE_MARKS.put('ó', "o2");
        TONE_MARKS.put('ǒ', "o3");
        TONE_MARKS.put('ò', "o4");
        TONE_MARKS.put('ū', "u1");
        TONE_MARKS.put('ú', "u2");
        TONE_MARKS.put('ǔ', "u3");
        TONE_MARKS.put('ù', "u4");
        TONE_MARKS.put('ǖ', "v1");
        TONE_MARKS.put('ǘ', "v2");
        TONE_MARKS.put('ǚ', "v3");
        TONE_MARKS.put('ǜ', "v4");
        TONE_MARKS.put('ń', "n2");
        TONE_MARKS.put('ň', "n3");
        TONE_MARKS.put('ǹ', "n4");
        TONE_MARKS.put('ḿ', "m2");
    }

    private PinyinPhones() {
    }

    /**
     * 把一个带调拼音转成音素串，用空格分隔。
     * 例：{@code yín} → {@code "y0 in2"}，{@code èr} → {@code " er2"}（零声母留空段）。
     */
    public static String of(String pinyin) {
        if (pinyin == null || pinyin.isEmpty()) {
            return "";
        }
        StringBuilder buf = new StringBuilder();
        int tone = 0;
        for (int i = 0; i < pinyin.length(); i++) {
            char ch = pinyin.charAt(i);
            String marked = TONE_MARKS.get(ch);
            if (marked != null) {
                buf.append(marked.charAt(0));
                tone = marked.charAt(1) - '0';
            } else if (ch >= '1' && ch <= '5') {
                tone = ch - '0';
            } else {
                buf.append(ch);
            }
        }
        String plain = buf.toString().replace('ü', 'v');
        if (plain.isEmpty()) {
            return "";
        }
        if (tone == 0) {
            tone = 5;
        }
        // 声化韵母：lexicon 把 嗯(ńg) 记作 n0 n2、呣(ḿ) 记作 m0 m2，韵母一律并成单字母
        if (plain.equals("n") || plain.equals("ng") || plain.equals("hng")) {
            return "n0 n" + tone;
        }
        if (plain.equals("m")) {
            return "m0 m" + tone;
        }
        for (String initial : INITIALS) {
            if (plain.length() > initial.length() && plain.startsWith(initial)) {
                return initial + "0 " + plain.substring(initial.length()) + tone;
            }
        }
        // 零声母：lexicon 里写作「空格 + 韵母」，例如 儿 → " er2"、哦 → " o2"
        return " " + plain + tone;
    }

    /**
     * 把一个拼音转成音素 token 数组，零声母会拆出空段，由调用方过滤。
     */
    public static String[] tokens(String pinyin) {
        String phones = of(pinyin);
        if (phones.isEmpty()) {
            return new String[0];
        }
        return phones.split(" ");
    }
}

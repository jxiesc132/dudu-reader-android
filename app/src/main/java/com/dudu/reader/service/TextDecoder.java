package com.dudu.reader.service;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * TXT 编码探测：按 BOM 优先，其次在候选编码里挑可疑字符最少的一种；
 * 已按错编码解出来的乱码文本按 UTF-16LE → UTF-8 还原。
 *
 * @author AI-Generated
 */
public final class TextDecoder {

    private static final String CHARSET_GBK = "GBK";
    private static final String CHARSET_GB18030 = "GB18030";
    private static final char REPLACEMENT = '\uFFFD';
    /** 候选编码在得分相同时的优先级，靠前的优先 */
    private static final String[] CANDIDATES = {
            "UTF-8", CHARSET_GB18030, CHARSET_GBK, "Big5", "UTF-16LE", "UTF-16BE"
    };
    /** 乱码判定最多检查的字符数 */
    private static final int SAMPLE_CHARS = 4096;
    /** 可疑字符占比上限（千分之） */
    private static final int BROKEN_PERMILLE = 50;
    private static final char PUA_START = '\uE000';
    private static final char PUA_END = '\uF8FF';

    private TextDecoder() {
    }

    /**
     * 解码字节为字符串。
     *
     * @param bytes 原始字节
     * @return 解码后的文本，永不为 null
     */
    public static String decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        String byBom = decodeByBom(bytes);
        if (byBom != null) {
            return byBom;
        }
        String best = "";
        int bestBad = Integer.MAX_VALUE;
        for (String name : CANDIDATES) {
            String text;
            try {
                text = new String(bytes, Charset.forName(name));
            } catch (RuntimeException e) {
                continue;
            }
            int bad = badScore(text);
            if (bad == 0) {
                return text;
            }
            if (bad < bestBad) {
                best = text;
                bestBad = bad;
            }
        }
        return best;
    }

    /** 文本是否像按错编码解出来的乱码 */
    public static boolean isBroken(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        int len = Math.min(text.length(), SAMPLE_CHARS);
        int bad = 0;
        for (int i = 0; i < len; i++) {
            if (isSuspicious(text, i)) {
                bad++;
            }
        }
        return (long) bad * 1000 > (long) len * BROKEN_PERMILLE;
    }

    /** 还原乱码文本；不像乱码或还原后仍像乱码时原样返回 */
    public static String repair(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        if (!isBroken(text)) {
            return text;
        }
        String fixed;
        try {
            fixed = new String(text.getBytes(StandardCharsets.UTF_16LE), StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            return text;
        }
        return isBroken(fixed) ? text : fixed;
    }

    /** 按 BOM 判定编码；无 BOM 返回 null */
    private static String decodeByBom(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        return null;
    }

    /** 可疑字符总数：替换符、私用区、控制字符、未配对代理项 */
    private static int badScore(String text) {
        int bad = 0;
        for (int i = 0; i < text.length(); i++) {
            if (isSuspicious(text, i)) {
                bad++;
            }
        }
        return bad;
    }

    /** 统计替换符数量 */
    public static int countReplacement(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == REPLACEMENT) {
                count++;
            }
        }
        return count;
    }

    /** 第 index 个字符是否可疑 */
    private static boolean isSuspicious(String text, int index) {
        char c = text.charAt(index);
        if (c == REPLACEMENT || (c >= PUA_START && c <= PUA_END)) {
            return true;
        }
        if (c < 0x20 && c != '\n' && c != '\r' && c != '\t') {
            return true;
        }
        if (Character.isHighSurrogate(c)) {
            return index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1));
        }
        if (Character.isLowSurrogate(c)) {
            return index == 0 || !Character.isHighSurrogate(text.charAt(index - 1));
        }
        return false;
    }
}

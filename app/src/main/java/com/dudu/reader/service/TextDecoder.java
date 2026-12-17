package com.dudu.reader.service;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * TXT 编码探测：按 BOM 优先，其次在 UTF-8 / GBK / UTF-16 之间挑替换符最少的一种。
 *
 * <p>只靠「UTF-8 有替换符就试 GBK」不够：中文 TXT 里有 UTF-16LE（带 BOM）、
 * UTF-16BE、GB18030 等情况，UTF-16 按单字节解码后替换符反而比 GBK 少，
 * 会被误判成 GBK 而整本乱码。BOM 是最可靠的信号，必须最先判断。
 *
 * @author AI-Generated
 */
public final class TextDecoder {

    private static final String CHARSET_GBK = "GBK";
    private static final String CHARSET_GB18030 = "GB18030";
    private static final char REPLACEMENT = '\uFFFD';
    /** 候选编码在替换符数量相同时的优先级，靠前的优先 */
    private static final String[] CANDIDATES = {
            "UTF-8", CHARSET_GB18030, CHARSET_GBK, "Big5", "UTF-16LE", "UTF-16BE"
    };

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
            int bad = countReplacement(text);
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

    /** 统计替换符数量，作为编码是否选对的度量 */
    public static int countReplacement(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == REPLACEMENT) {
                count++;
            }
        }
        return count;
    }
}

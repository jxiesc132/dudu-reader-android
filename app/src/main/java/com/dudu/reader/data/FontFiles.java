package com.dudu.reader.data;

import java.util.Locale;

/**
 * 字体文件识别与命名（纯 Java，不依赖 Android，可放进本地自检）。
 *
 * @author AI-Generated
 */
public final class FontFiles {

    /** 单个字体文件体积上限，与小程序 font-service 一致 */
    public static final long MAX_BYTES = 64L * 1024 * 1024;
    /** 名称显示宽度上限：中文算 2 格、西文算 1 格 */
    private static final int NAME_WIDTH = 24;
    private static final String[] STYLE_SUFFIX = {
            "regular", "book", "normal", "roman", "bold", "italic", "oblique", "light",
            "medium", "semibold", "demibold", "black", "heavy", "thin", "extralight",
            "ultralight", "condensed", "expanded"
    };

    private FontFiles() {
    }

    /**
     * 按文件头魔数判断字体容器格式。
     * 返回 ttf / otf / woff / woff2 / ttc，认不出来返回空串。
     */
    public static String sniff(byte[] head) {
        if (head == null || head.length < 4) {
            return "";
        }
        int b0 = head[0] & 0xFF;
        int b1 = head[1] & 0xFF;
        int b2 = head[2] & 0xFF;
        int b3 = head[3] & 0xFF;
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) {
            return "ttf";
        }
        String tag = "" + (char) b0 + (char) b1 + (char) b2 + (char) b3;
        if ("true".equals(tag)) {
            return "ttf";
        }
        if ("OTTO".equals(tag)) {
            return "otf";
        }
        if ("wOFF".equals(tag)) {
            return "woff";
        }
        if ("wOF2".equals(tag)) {
            return "woff2";
        }
        if ("ttcf".equals(tag)) {
            return "ttc";
        }
        return "";
    }

    /**
     * 字体文件名 → 可读名字。
     * 先剥掉字重 / 字形后缀（Regular / Bold / Italic…），再把连接符换成空格，最后按显示宽度截断。
     */
    public static String prettyName(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return "自选字体";
        }
        String name = fileName.trim();
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        name = name.replaceAll("[_\\-]+", " ").replaceAll("\\s+", " ").trim();
        for (int i = 0; i < 3; i++) {
            String next = stripStyle(name);
            if (next.equals(name)) {
                break;
            }
            name = next;
        }
        if (name.isEmpty()) {
            name = "自选字体";
        }
        int width = 0;
        int cut = name.length();
        for (int i = 0; i < name.length(); i++) {
            width += name.charAt(i) > 0x2E80 ? 2 : 1;
            if (width > NAME_WIDTH) {
                cut = i;
                break;
            }
        }
        return cut < name.length() ? name.substring(0, cut).trim() + "…" : name;
    }

    /** 剥掉一个结尾的字重后缀；后缀前必须有空格，否则会把 Bolden 这类名字削掉半个词 */
    private static String stripStyle(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String style : STYLE_SUFFIX) {
            if (!lower.endsWith(style)) {
                continue;
            }
            int cut = name.length() - style.length();
            if (cut > 0 && name.charAt(cut - 1) == ' ') {
                return name.substring(0, cut).trim();
            }
        }
        return name;
    }

    /** 体积文案：1.2MB / 320KB */
    public static String sizeText(long bytes) {
        if (bytes >= 1048576L) {
            return String.format(Locale.ROOT, "%.1fMB", bytes / 1048576f);
        }
        return Math.max(0, bytes / 1024) + "KB";
    }
}

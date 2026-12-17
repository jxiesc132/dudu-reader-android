package com.dudu.reader.service;

import java.util.*;

/**
 * 分页器 —— 小程序 utils/text-paginator.js 的 Java 移植（简化版）。
 * 按「每行字数 × 每页行数」把章节文本切成页，页内保留字符偏移用于注音/进度。
 */
public class Paginator {
    public static class Page {
        public final int start, end;      // 章内字符偏移 [start, end)
        public final String text;
        public Page(int start, int end, String text) {
            this.start = start; this.end = end; this.text = text;
        }
    }

    /**
     * @param text 整章文本
     * @param charsPerLine 每行字数
     * @param linesPerPage 每页行数
     */
    public static List<Page> paginate(String text, int charsPerLine, int linesPerPage) {
        List<Page> pages = new ArrayList<>();
        if (text == null || text.isEmpty()) return pages;
        int cap = Math.max(1, charsPerLine) * Math.max(1, linesPerPage);
        for (int start = 0; start < text.length(); start += cap) {
            int end = Math.min(text.length(), start + cap);
            // 尽量在换行/句号处收尾，避免断句难看（只在页内留有余量时）
            if (end < text.length()) {
                int cut = findBreak(text, start + cap / 2, end);
                if (cut > start + cap / 3) end = cut;
            }
            pages.add(new Page(start, end, text.substring(start, end)));
        }
        return pages;
    }

    private static int findBreak(String text, int from, int to) {
        for (int i = to - 1; i >= from; i--) {
            char c = text.charAt(i);
            if (c == '\n' || c == '。' || c == '！' || c == '？') return i + 1;
        }
        return to;
    }

    /** 由字符偏移反查所在页 */
    public static int pageIndexOf(List<Page> pages, int charOffset) {
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            if (charOffset >= p.start && charOffset < p.end) return i;
        }
        return pages.isEmpty() ? 0 : pages.size() - 1;
    }
}

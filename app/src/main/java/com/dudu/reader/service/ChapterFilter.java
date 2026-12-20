package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 目录检索：按标题文字、章号或两位序号过滤章节。
 * 标题文字命中优先；标题都没命中时，再按章节序号 / 两位序号匹配。
 *
 * @author AI-Generated
 */
public final class ChapterFilter {

    private ChapterFilter() {
    }

    /**
     * 过滤章节，返回命中的章节下标；关键词为空时返回全部下标。
     *
     * @param chapters 全部章节
     * @param keyword  关键词：标题片段 / 章号 / 两位序号
     * @return 命中的章节下标列表
     */
    public static List<Integer> filter(List<Chapter> chapters, String keyword) {
        List<Integer> out = new ArrayList<>();
        if (chapters == null) {
            return out;
        }
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        if (kw.isEmpty()) {
            for (int i = 0; i < chapters.size(); i++) {
                out.add(i);
            }
            return out;
        }
        for (int i = 0; i < chapters.size(); i++) {
            String title = chapters.get(i).mTitle;
            if (title != null && title.toLowerCase(Locale.ROOT).contains(kw)) {
                out.add(i);
            }
        }
        if (!out.isEmpty()) {
            return out;
        }
        for (int i = 0; i < chapters.size(); i++) {
            if (matchesOrdinal(i, kw)) {
                out.add(i);
            }
        }
        return out;
    }

    /** 关键词是否等于章节序号（1 起算，兼容 3 与 03 两种写法） */
    private static boolean matchesOrdinal(int index, String kw) {
        String no = String.valueOf(index + 1);
        return kw.equals(no) || kw.equals(no.length() < 2 ? "0" + no : no);
    }
}

package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 书内目录页跳转链接：把正文里的目录行反查到章节下标，产出全文字符偏移区间。
 * 规则与小程序 utils/toc-links.js 一致：连续成片 ≥3 条才算目录页，章标题行排除，
 * 同名标题取行后最近的一章，两行式目录合并，片内回扫卷名 / 书名短行，相邻同章区间合并。
 *
 * @author AI-Generated
 */
public final class TocLinks {

    /** 一条目录链接：全文字符区间 [mStart, mEnd) 指向 mChapterIndex */
    public static class Link {
        public final int mStart;
        public int mEnd;
        public final int mChapterIndex;

        Link(int start, int end, int chapterIndex) {
            mStart = start;
            mEnd = end;
            mChapterIndex = chapterIndex;
        }
    }

    /** 一行命中信息：行区间 + 行号 + 归一化键 + 原行文本 */
    private static final class Row {
        final int mStart;
        final int mEnd;
        final int mLine;
        final String mKey;
        final String mRaw;

        Row(int start, int end, int line, String key, String raw) {
            mStart = start;
            mEnd = end;
            mLine = line;
            mKey = key;
            mRaw = raw;
        }
    }

    /** 一条命中：行 + 目标章 */
    private static final class Hit {
        final Row mRow;
        final int mChapterIndex;

        Hit(Row row, int chapterIndex) {
            mRow = row;
            mChapterIndex = chapterIndex;
        }
    }

    private static final String SPACE = "[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]";
    private static final Pattern RE_STRIP = Pattern.compile(
            "[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff"
                    + "，,。.、；;：:！!？?（）()\\[\\]【】「」『』《》〈〉“”\"'…—\\-_·•]");
    private static final Pattern RE_DOTS = Pattern.compile("[.．·•…⋯_\\-—=]+");
    private static final Pattern RE_TAIL_PAGE = Pattern.compile(
            "[.．·•…⋯_\\-—=" + SPACE + "]*\\d{1,4}[" + SPACE + "]*$");
    private static final Pattern RE_SENTENCE = Pattern.compile("[。！？!?；;]");
    /** 连续命中几条以上才认作目录页 */
    private static final int MIN_RUN = 3;
    /** 目录行不会太长，长段落直接跳过 */
    private static final int MAX_ROW_CHARS = 80;
    /** 链接条数上限，防止异常文本生成天量链接 */
    private static final int MAX_LINK_ROWS = 4000;
    /** 全书正文长度上限 */
    private static final int MAX_TEXT_CHARS = 40 * 1024 * 1024;

    private TocLinks() {
    }

    /** 目录行 → 比对键：去尾部页码、引导点线、空白与常见标点 */
    public static String normTocKey(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        String out = RE_TAIL_PAGE.matcher(s).replaceAll("");
        out = RE_DOTS.matcher(out).replaceAll("");
        return RE_STRIP.matcher(out).replaceAll("");
    }

    /**
     * 从全书正文里识别目录页条目并反查章节。
     *
     * @param text     全书正文
     * @param chapters 章节表，按 charStart 升序
     * @return 链接列表，按 start 升序、区间互不重叠
     */
    public static List<Link> build(String text, List<Chapter> chapters) {
        String src = text == null ? "" : text;
        List<Chapter> list = validChapters(chapters);
        List<Link> empty = new ArrayList<>();
        if (src.isEmpty() || list.size() < MIN_RUN || src.length() > MAX_TEXT_CHARS) {
            return empty;
        }
        Index index = new Index(list);
        List<Hit> hits = collectHits(src, index, src.length());
        if (hits.size() < MIN_RUN) {
            return empty;
        }
        List<List<Hit>> runs = splitRuns(hits);
        if (runs.isEmpty()) {
            return empty;
        }
        runs.sort((a, b) -> a.get(0).mRow.mLine - b.get(0).mRow.mLine);
        Map<Integer, Row> rowByLine = collectRunRows(src, runs);
        List<Link> out = buildLinks(runs, rowByLine, index.mByKey, index.mStarts);
        out.sort((a, b) -> a.mStart != b.mStart ? a.mStart - b.mStart : a.mEnd - b.mEnd);
        return mergeLinks(out);
    }

    /**
     * 首章之前是否有成片的目录行（书首目录页）。
     *
     * @param text     全书正文
     * @param chapters 章节表，按 charStart 升序
     * @return 首章之前有成片目录行返回 true
     */
    public static boolean hasFrontToc(String text, List<Chapter> chapters) {
        String src = text == null ? "" : text;
        List<Chapter> list = validChapters(chapters);
        if (src.isEmpty() || list.size() < MIN_RUN || src.length() > MAX_TEXT_CHARS) {
            return false;
        }
        int first = list.get(0).mCharStart;
        if (first <= 0) {
            return false;
        }
        Index index = new Index(list);
        List<Hit> hits = collectHits(src, index, Math.min(first, src.length()));
        return !splitRuns(hits).isEmpty();
    }

    /** 过滤出标题非空的章节 */
    private static List<Chapter> validChapters(List<Chapter> chapters) {
        List<Chapter> list = new ArrayList<>();
        if (chapters != null) {
            for (Chapter chapter : chapters) {
                if (chapter != null && chapter.mTitle != null && !chapter.mTitle.isEmpty()) {
                    list.add(chapter);
                }
            }
        }
        return list;
    }

    /** 章节标题索引：标题比对键 → 章下标列表 + 起点数组 */
    private static final class Index {
        private final Map<String, List<Integer>> mByKey = new HashMap<>();
        private final String[] mTitleKey;
        private final int[] mStarts;

        Index(List<Chapter> list) {
            mTitleKey = new String[list.size()];
            mStarts = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                mStarts[i] = list.get(i).mCharStart;
                String key = normTocKey(list.get(i).mTitle);
                mTitleKey[i] = key;
                if (key.length() < 2) {
                    continue;
                }
                addKey(mByKey, key, i);
                if (key.length() >= 6) {
                    addKey(mByKey, key.substring(0, 4), i);
                }
                if (key.length() >= 9) {
                    addKey(mByKey, key.substring(0, 6), i);
                }
                if (key.length() >= 12) {
                    addKey(mByKey, key.substring(0, 8), i);
                }
            }
        }
    }

    private static void addKey(Map<String, List<Integer>> byKey, String key, int index) {
        if (key == null || key.isEmpty()) {
            return;
        }
        List<Integer> ids = byKey.get(key);
        if (ids == null) {
            ids = new ArrayList<>();
            byKey.put(key, ids);
        }
        ids.add(index);
    }

    /** 同名标题取「行之后最近」的那一章 */
    private static int resolve(Map<String, List<Integer>> byKey, int[] starts, String key, int pos) {
        List<Integer> ids = byKey.get(key);
        if (ids == null || ids.isEmpty()) {
            return -1;
        }
        int lo = 0;
        int hi = ids.size();
        while (lo < hi) {
            int mid = (lo + hi) >> 1;
            if (starts[ids.get(mid)] < pos) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return ids.get(Math.min(lo, ids.size() - 1));
    }

    private static int chapterAt(int[] starts, int pos) {
        int lo = 0;
        int hi = starts.length;
        while (lo < hi) {
            int mid = (lo + hi) >> 1;
            if (starts[mid] <= pos) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo - 1;
    }

    /** 章节起点处的标题行不算目录条目 */
    private static boolean isChapterHead(int[] starts, String[] titleKey, int pos, String key) {
        int i = chapterAt(starts, pos);
        if (i < 0) {
            return false;
        }
        String tk = titleKey[i];
        if (tk == null || tk.isEmpty()) {
            return false;
        }
        boolean related = key.equals(tk) || tk.startsWith(key)
                || (key.length() >= 4 && key.startsWith(tk.substring(0, Math.min(4, tk.length()))));
        return related && pos <= starts[i] + Math.max(8, tk.length() + 12);
    }

    /** 第一遍：逐行找命中（单行条目或两行式目录），最多扫到 limit */
    private static List<Hit> collectHits(String src, Index index, int limit) {
        int[] starts = index.mStarts;
        String[] titleKey = index.mTitleKey;
        List<Hit> hits = new ArrayList<>();
        Row prev = null;
        int lineNo = 0;
        int p = 0;
        int stop = Math.min(src.length(), limit);
        while (p < stop && hits.size() < MAX_LINK_ROWS) {
            int q = src.indexOf('\n', p);
            if (q < 0) {
                q = src.length();
            }
            int lineStart = p;
            String raw = src.substring(p, q);
            int line = lineNo++;
            p = q + 1;
            String key = normTocKey(raw);
            if (key.length() < 2 || raw.length() > MAX_ROW_CHARS) {
                prev = null;
                continue;
            }
            Row row = new Row(lineStart, q, line, key, raw);
            int idx = resolve(index.mByKey, starts, key, row.mStart);
            if (idx >= 0 && !isChapterHead(starts, titleKey, row.mStart, key)) {
                hits.add(new Hit(row, idx));
            } else if (prev != null) {
                String joined = prev.mKey + key;
                int j = resolve(index.mByKey, starts, joined, prev.mStart);
                if (j >= 0 && !isChapterHead(starts, titleKey, prev.mStart, joined)) {
                    hits.add(new Hit(prev, j));
                    hits.add(new Hit(row, j));
                }
            }
            prev = row;
        }
        return hits;
    }

    /** 连续成片：相邻命中行号差 ≤ 4（容忍空行 / 分隔装饰行） */
    private static List<List<Hit>> splitRuns(List<Hit> hits) {
        List<List<Hit>> runs = new ArrayList<>();
        List<Hit> run = new ArrayList<>();
        for (Hit hit : hits) {
            if (!run.isEmpty() && hit.mRow.mLine - run.get(run.size() - 1).mRow.mLine > 4) {
                if (run.size() >= MIN_RUN) {
                    runs.add(run);
                }
                run = new ArrayList<>();
            }
            run.add(hit);
        }
        if (run.size() >= MIN_RUN) {
            runs.add(run);
        }
        return runs;
    }

    /** 第二遍：只回扫目录片内的短行，用于补齐卷名 / 书名级条目 */
    private static Map<Integer, Row> collectRunRows(String src, List<List<Hit>> runs) {
        Map<Integer, Row> rowByLine = new HashMap<>();
        int ri = 0;
        int lineNo = 0;
        int p = 0;
        while (p < src.length() && ri < runs.size()) {
            int q = src.indexOf('\n', p);
            if (q < 0) {
                q = src.length();
            }
            int lineStart = p;
            int line = lineNo++;
            String raw = src.substring(p, q);
            p = q + 1;
            while (ri < runs.size() && line > runs.get(ri).get(runs.get(ri).size() - 1).mRow.mLine) {
                ri++;
            }
            if (ri >= runs.size()) {
                break;
            }
            int first = runs.get(ri).get(0).mRow.mLine;
            int last = runs.get(ri).get(runs.get(ri).size() - 1).mRow.mLine;
            if (line < first || line > last) {
                continue;
            }
            if (jsTrim(raw).isEmpty() || raw.length() > MAX_ROW_CHARS) {
                continue;
            }
            rowByLine.put(line, new Row(lineStart, q, line, jsTrim(raw), raw));
        }
        return rowByLine;
    }

    /** 片内补齐：非章节标题的卷名 / 书名行，点到它跳到紧随其后的那一章 */
    private static List<Link> buildLinks(List<List<Hit>> runs, Map<Integer, Row> rowByLine,
                                         Map<String, List<Integer>> byKey, int[] starts) {
        List<Link> out = new ArrayList<>();
        for (List<Hit> run : runs) {
            int first = run.get(0).mRow.mLine;
            int last = run.get(run.size() - 1).mRow.mLine;
            Map<Integer, Hit> hitByLine = new HashMap<>();
            for (Hit hit : run) {
                hitByLine.put(hit.mRow.mLine, hit);
            }
            int nextIdx = -1;
            for (int ln = last; ln >= first; ln--) {
                Hit hit = hitByLine.get(ln);
                if (hit != null) {
                    nextIdx = hit.mChapterIndex;
                }
                Row row = hit != null ? hit.mRow : rowByLine.get(ln);
                if (row == null || nextIdx < 0) {
                    continue;
                }
                String key = hit != null ? hit.mRow.mKey : jsTrim(row.mRaw);
                if (key.isEmpty()) {
                    continue;
                }
                // 目录条目按标题全文匹配，长度不设限；只有「卷名 / 书名」补齐行才要求短行
                if (hit == null && (key.length() > 16 || RE_SENTENCE.matcher(key).find())) {
                    continue;
                }
                int target = hit != null ? hit.mChapterIndex : nextIdx;
                if (hit == null) {
                    int own = resolve(byKey, starts, normTocKey(row.mRaw), row.mStart);
                    if (own >= 0) {
                        target = own;
                    }
                }
                out.add(new Link(row.mStart, row.mEnd, target));
            }
        }
        return out;
    }

    /** 合并重叠 / 相邻且指向同一章的区间 */
    private static List<Link> mergeLinks(List<Link> out) {
        List<Link> links = new ArrayList<>();
        for (Link link : out) {
            Link last = links.isEmpty() ? null : links.get(links.size() - 1);
            if (last != null && last.mChapterIndex == link.mChapterIndex
                    && link.mStart <= last.mEnd + 1) {
                if (link.mEnd > last.mEnd) {
                    last.mEnd = link.mEnd;
                }
            } else if (last == null || link.mStart >= last.mEnd) {
                links.add(new Link(link.mStart, link.mEnd, link.mChapterIndex));
            }
            if (links.size() >= MAX_LINK_ROWS) {
                break;
            }
        }
        return links;
    }

    private static boolean isJsSpace(char c) {
        return c <= ' ' || c == '\u00a0' || c == '\u1680' || (c >= '\u2000' && c <= '\u200a')
                || c == '\u2028' || c == '\u2029' || c == '\u202f' || c == '\u205f'
                || c == '\u3000' || c == '\ufeff';
    }

    private static String jsTrim(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && isJsSpace(s.charAt(start))) {
            start++;
        }
        while (end > start && isJsSpace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(start, end);
    }

    /** 渲染层按「本行全局区间」顺序查链接的游标 */
    public static final class Cursor {

        private final List<Link> mLinks;
        private int mIndex;

        public Cursor(List<Link> links) {
            mLinks = links == null ? new ArrayList<>() : links;
        }

        /** 查与本行区间相交的链接，未命中返回 null */
        public Link at(int lo, int hi) {
            while (mIndex < mLinks.size() && mLinks.get(mIndex).mEnd <= lo) {
                mIndex++;
            }
            if (mIndex >= mLinks.size()) {
                return null;
            }
            Link link = mLinks.get(mIndex);
            return link.mStart < hi && link.mEnd > lo ? link : null;
        }
    }
}

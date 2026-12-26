package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 章节表后处理 —— 小程序 utils/book-parser.js 里三个关键步骤的 Java 移植：
 * {@link #chaptersFromHeadings}、{@link #dedupeChapters}、{@link #normalizeMobiHeadings}。
 *
 * <p>这三步缺一不可：
 * <ul>
 *   <li>chaptersFromHeadings 决定「用标题表还是用行首规则」——有 ≥2 个标题就必须用标题表，
 *       否则正文里提到的「第三章」会被当成章节（实测《绍宋》扫描出 868 章，实际 436 章）；</li>
 *   <li>dedupeChapters 合并「第一卷…第1章 / 第1章」这类相邻重复，以及
 *       「第一回 / 古道腾驹惊白发」两行式标题；</li>
 *   <li>normalizeMobiHeadings 用目录标题反查校准章节起点，修掉 filepos 换算的固定偏差。</li>
 * </ul>
 * 阅读页用的合并管线见 {@link ChapterRefiner}，由 {@link #buildForReader} 接在 {@link #build} 之后。
 *
 * @author AI-Generated
 */
public final class ChapterBuilder {

    private static final int DEDUPE_GAP = 2;
    private static final int DEDUPE_MERGE_BYTES = 400;
    private static final int STUB_MAX_BYTES = 200;
    private static final int HEADING_CUT_LIMIT = 8000;
    private static final int NORMALIZE_WINDOW = 160;
    private static final int BLOCK_GAP_MAX = 8;
    private static final int BLOCK_HEAD_MAX = 12;
    private static final int PIN_TOLERANCE = 2;
    private static final int SINGLE_BACK_MAX = 120;
    private static final int SINGLE_FORWARD_MAX = 40;
    private static final int COVERED_MIN = 4;
    private static final double COVERED_RATIO = 0.6;
    private static final int JOINED_MIN = 6;
    private static final int JOINED_SLACK = 12;
    private static final double SIMILARITY_REORDER = 0.9;
    private static final double SIMILARITY_FALLBACK = 0.5;
    private static final int FALLBACK_MAX_SHIFT = 48;
    private static final int FALLBACK_SLACK = 8;
    private static final int FIRST_HEADING_SNAP = 300;
    private static final int MIN_TITLE_LEN = 2;
    /** 书首目录页所在章节的标题 */
    public static final String FRONT_TOC_TITLE = "卷首目录";

    private static final Pattern RE_SITE_WATERMARK = Pattern.compile(
            "[（(\\[【][^）)\\]】]*(?:www\\.|\\.com|\\.net|\\.org|小说网|书屋|书吧|文学网|中文网|网)"
                    + "[^）)\\]】]*[）)\\]】]", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_URL = Pattern.compile("www\\.[a-z0-9.\\-]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_MULTI_SPACE = Pattern.compile("[ \t\u3000]{2,}");
    /** ECMAScript 的 \\s 集合：Java 的 \\s 只有 ASCII 空白，不含 U+2003 / U+3000 这类排版空格 */
    private static final String JS_SPACE = "[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]";
    /** 去空白 */
    static final Pattern RE_STRIP_ALL_SPACE = Pattern.compile(JS_SPACE + "+");
    private static final Pattern RE_STRIP_PUNCT = Pattern.compile(
            JS_SPACE + "|" + "[，,。.、；;：:！!？?（）()\\[\\]【】「」『』“”\"'…—\\-_·]");
    /** 句末标点 */
    static final Pattern RE_SENTENCE_END = Pattern.compile("[。！？!?；;]");
    /** 只有章号的短标题 */
    static final Pattern RE_STUB_TITLE = Pattern.compile(
            "^\\s*(?:第\\s*[0-9零〇一二三四五六七八九十百千两廿卅OoIVXLCDM]+\\s*(?:章|回|节|篇|卷|部|集|册)"
                    + "|Chapter\\s*\\d+|CHAPTER\\s*\\d+|卷\\s*[0-9一二三四五六七八九十]+|\\d{1,4})\\s*$");

    private ChapterBuilder() {
    }

    /**
     * 章节表总入口，等价于 book-parser.js 的 normalize() 收尾两步：
     * 标题 ≥2 条用标题表，否则退回行首规则，最后统一做相邻去重。
     *
     * @param text     全文
     * @param headings 标题表，可含重复与越界项
     * @return 章节列表，可能为空（标题表全部无效时）
     */
    /**
     * 章节表总入口，严格等价于 book-parser.js 的 normalize() 收尾两步：
     * 标题 ≥2 条用标题表，否则退回行首规则，最后统一做相邻去重。
     *
     * @param text     全文
     * @param headings 标题表，可含重复与越界项
     * @return 章节列表，可能为空（标题表全部越界时）
     */
    public static List<Chapter> build(String text, List<BookParser.Heading> headings) {
        List<Chapter> chapters = headings != null && headings.size() >= 2
                ? chaptersFromHeadings(text, headings)
                : TextParser.parse(text);
        return dedupeChapters(text, chapters);
    }

    /**
     * App 侧入口：在 {@link #build} 之上补一层兜底与合并管线。
     * 标题表全部越界或互相重复时 {@code build} 会返回空表，
     * 阅读页拿到 0 章就是白屏，这里退回行首规则。
     *
     * @param text     全文
     * @param headings 标题表
     * @return 至少一章的章节列表
     */
    public static List<Chapter> buildForReader(String text, List<BookParser.Heading> headings) {
        List<Chapter> chapters = build(text, headings);
        if (chapters.isEmpty()) {
            chapters = dedupeChapters(text, TextParser.parse(text));
        }
        return ChapterRefiner.refine(text, chapters);
    }

    /**
     * 首章之前有书首目录页时，在最前面补一个「卷首目录」章，让目录链接落在可渲染的章节里。
     *
     * @param text     全文
     * @param chapters 章节表，按 charStart 升序
     * @return 阅读页用的章节表；首章前没有目录页时原样返回
     */
    public static List<Chapter> withFrontToc(String text, List<Chapter> chapters) {
        if (chapters == null || chapters.isEmpty()) {
            return chapters == null ? new ArrayList<>() : chapters;
        }
        if (!TocLinks.hasFrontToc(text, chapters)) {
            return chapters;
        }
        List<Chapter> out = new ArrayList<>(chapters.size() + 1);
        out.add(new Chapter(FRONT_TOC_TITLE, 0, chapters.get(0).mCharStart));
        out.addAll(chapters);
        return out;
    }

    /**
     * 用「标题 + 字符偏移」合成章节目录。
     *
     * <p>刻意不为第一章之前的内容造「序言」章节：小程序这一步不造，
     * 造了会让章节数与目录条目对不上（多出来的条目点开是封面/版权页）。
     *
     * @param text     全文
     * @param headings 标题表，可含重复与越界项
     * @return 章节列表；标题全部无效时返回空列表
     */
    public static List<Chapter> chaptersFromHeadings(String text, List<BookParser.Heading> headings) {
        List<Chapter> out = new ArrayList<>();
        if (text == null || text.isEmpty() || headings == null) {
            return out;
        }
        List<BookParser.Heading> sorted = new ArrayList<>();
        for (BookParser.Heading heading : headings) {
            if (heading == null || heading.mTitle == null || heading.mTitle.isEmpty()) {
                continue;
            }
            if (heading.mCharOffset < 0 || heading.mCharOffset >= text.length()) {
                continue;
            }
            sorted.add(heading);
        }
        sorted.sort((a, b) -> Integer.compare(a.mCharOffset, b.mCharOffset));

        List<BookParser.Heading> uniq = new ArrayList<>();
        for (BookParser.Heading heading : sorted) {
            if (!uniq.isEmpty() && heading.mCharOffset <= uniq.get(uniq.size() - 1).mCharOffset) {
                continue;
            }
            uniq.add(heading);
        }
        for (int i = 0; i < uniq.size(); i++) {
            BookParser.Heading cur = uniq.get(i);
            int end = i + 1 < uniq.size() ? uniq.get(i + 1).mCharOffset : text.length();
            out.add(new Chapter(cur.mTitle, cur.mCharOffset, end));
        }
        return out;
    }

    /**
     * 合并相邻重复章节。
     *
     * <p>来源一：转换工具给每章生成「第一卷…第1章 / 第1章」两行，标题互相包含。
     * <p>来源二：古籍把章标题拆两行——「第一回」独占一行，下一行才是回目。
     * 两种都只在两章起点相距 &lt;400 <b>字节</b> 时才合并（与 JS 一致，
     * 按字符算会把 400 字≈1200 字节的区间也吞掉，误伤正文里引用标题的段落）。
     *
     * @param text 全文，用于把字符偏移换算成 UTF-8 字节偏移
     * @param list 原始章节表
     * @return 去重后的章节表
     */
    public static List<Chapter> dedupeChapters(String text, List<Chapter> list) {
        List<Chapter> out = new ArrayList<>();
        if (list == null || list.isEmpty()) {
            return out;
        }
        String full = text == null ? "" : text;
        int[] byteStart = new int[list.size()];
        int cursorChar = 0;
        int cursorByte = 0;
        for (int i = 0; i < list.size(); i++) {
            int cs = Math.max(0, Math.min(full.length(), list.get(i).mCharStart));
            if (cs >= cursorChar) {
                cursorByte += utf8Length(full, cursorChar, cs);
            } else {
                cursorByte = utf8Length(full, 0, cs);
            }
            cursorChar = cs;
            byteStart[i] = cursorByte;
        }

        List<Seg> segs = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Chapter chapter = list.get(i);
            String title = cleanChapterTitle(chapter.mTitle);
            segs.add(new Seg(title.isEmpty() ? chapter.mTitle : title,
                    chapter.mCharStart, chapter.mCharEnd, byteStart[i],
                    i + 1 < list.size() ? byteStart[i + 1] : utf8Length(full, 0, full.length())));
        }

        List<Seg> merged = new ArrayList<>();
        for (Seg cur : segs) {
            if (!merged.isEmpty()) {
                Seg prev = merged.get(merged.size() - 1);
                if (cur.mByteStart - prev.mByteStart < DEDUPE_MERGE_BYTES) {
                    String a = jsTrim(prev.mTitle);
                    String b = jsTrim(cur.mTitle);
                    if (!a.isEmpty() && !b.isEmpty() && (a.contains(b) || b.contains(a))) {
                        // 保留信息更全的标题，位置取更早的那个（章节应从标题开始）
                        prev.mTitle = b.length() > a.length() ? cur.mTitle : prev.mTitle;
                        prev.mCharEnd = cur.mCharEnd;
                        prev.mByteEnd = cur.mByteEnd;
                        continue;
                    }
                    if (!a.isEmpty() && !b.isEmpty() && RE_STUB_TITLE.matcher(a).matches()
                            && prev.mByteEnd - prev.mByteStart < STUB_MAX_BYTES) {
                        // 两行式标题：短编号行 + 紧随其后的回目，合成一个完整章节名
                        prev.mTitle = a + " " + b;
                        prev.mCharEnd = cur.mCharEnd;
                        prev.mByteEnd = cur.mByteEnd;
                        continue;
                    }
                }
            }
            merged.add(cur);
        }

        for (Seg seg : merged) {
            out.add(new Chapter(seg.mTitle, seg.mCharStart, seg.mCharEnd));
        }
        return out;
    }

    /** 清洗章节标题里的站点水印，否则「第2章(%绿色小说网%)」与「第2章」去重会失效 */
    static String cleanChapterTitle(String title) {
        if (title == null) {
            return "";
        }
        String out = RE_SITE_WATERMARK.matcher(title).replaceAll("");
        out = RE_URL.matcher(out).replaceAll("");
        out = RE_MULTI_SPACE.matcher(out).replaceAll(" ");
        return TextParser.jsTrim(out);
    }

    /** 去重过程中的可变章节段：字符偏移 + UTF-8 字节偏移 */
    private static final class Seg {
        private String mTitle;
        private final int mCharStart;
        private int mCharEnd;
        private final int mByteStart;
        private int mByteEnd;

        Seg(String title, int charStart, int charEnd, int byteStart, int byteEnd) {
            mTitle = title;
            mCharStart = charStart;
            mCharEnd = charEnd;
            mByteStart = byteStart;
            mByteEnd = byteEnd;
        }
    }

    /** 子串的 UTF-8 字节长度，代理对算 4 字节 */
    private static int utf8Length(String text, int from, int to) {
        int start = Math.max(0, Math.min(from, text.length()));
        int end = Math.max(start, Math.min(to, text.length()));
        int bytes = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < end
                    && Character.isLowSurrogate(text.charAt(i + 1))) {
                bytes += 4;
                i++;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }

    private static String jsTrim(String text) {
        return TextParser.jsTrim(text);
    }

    /**
     * 用目录标题反查校准章节起点。
     *
     * <p>filepos / &lt;h&gt; 换算出的 charOffset 是「HTML 字节偏移 → 清洗后文本」的坐标，
     * 换行归一化与去标签会留下几个字符的固定偏差；少数精排书还把章号排在回目之后。
     * 目录标题是权威值，用它把章节起点钉到标题行行首即可，不必猜偏差是几个字节。
     *
     * @param text     全文
     * @param headings 标题表
     * @return 校准后的文本与标题表
     */
    public static Normalized normalizeMobiHeadings(String text, List<BookParser.Heading> headings) {
        if (text == null || headings == null || headings.size() < 2) {
            return new Normalized(text == null ? "" : text, headings == null
                    ? new ArrayList<>() : headings);
        }
        int[] aligned = new int[headings.size()];
        for (int i = 0; i < headings.size(); i++) {
            int offset = headings.get(i).mCharOffset;
            aligned[i] = Math.max(0, Math.min(text.length(), offset));
        }
        List<int[]> edits = new ArrayList<>();
        List<String> editTexts = new ArrayList<>();

        for (int i = 0; i < headings.size(); i++) {
            String title = headings.get(i).mTitle == null ? "" : headings.get(i).mTitle.trim();
            if (title.length() < MIN_TITLE_LEN) {
                continue;
            }
            int at = aligned[i];
            List<Row> rows = rowsIn(text, Math.max(0, at - NORMALIZE_WINDOW),
                    Math.min(text.length(), at + NORMALIZE_WINDOW));
            String normTitle = norm(title);
            Row best = null;

            // ⓪ 两行式标题块：编号行 + 副标题行，目录标题是合起来的一行
            List<Row> solid = new ArrayList<>();
            for (Row row : rows) {
                if (!norm(row.mText).isEmpty()) {
                    solid.add(row);
                }
            }
            for (int k = 0; k + 1 < solid.size(); k++) {
                Row a = solid.get(k);
                Row b = solid.get(k + 1);
                if (b.mStart - a.mEnd > BLOCK_GAP_MAX) {
                    continue;
                }
                String na = norm(a.mText);
                String nb = norm(b.mText);
                if (na.length() < MIN_TITLE_LEN || na.length() > BLOCK_HEAD_MAX
                        || nb.length() < MIN_TITLE_LEN) {
                    continue;
                }
                String joined = na + nb;
                if (!joined.equals(normTitle) && !stripPunct(joined).equals(stripPunct(normTitle))) {
                    continue;
                }
                if (at < a.mStart - PIN_TOLERANCE || at > b.mEnd + PIN_TOLERANCE) {
                    continue;
                }
                if (isNearer(a.mStart, at, best)) {
                    best = new Row(a.mStart, b.mEnd, "", true, false);
                }
            }

            // ① 单行就是完整标题（绝大多数书）：把起点钉到该行行首
            if (best == null || !best.mIsPin) {
                for (Row row : rows) {
                    String nr = norm(row.mText);
                    if (nr.isEmpty()) {
                        continue;
                    }
                    boolean same = nr.equals(normTitle);
                    boolean covered = normTitle.length() >= COVERED_MIN
                            && (nr.contains(normTitle)
                            || (normTitle.contains(nr) && nr.length() >= normTitle.length() * COVERED_RATIO));
                    if ((same || covered) && row.mStart >= at - SINGLE_BACK_MAX
                            && row.mStart <= at + SINGLE_FORWARD_MAX && isNearer(row.mStart, at, best)) {
                        best = new Row(row.mStart, row.mEnd, "", false, false);
                    }
                }
            }

            // ② 两行拼起来才是标题（章号排在回目之后）
            if (best == null) {
                for (int k = 0; k + 1 < solid.size(); k++) {
                    Row a = solid.get(k);
                    Row b = solid.get(k + 1);
                    if (b.mStart - a.mEnd > BLOCK_GAP_MAX) {
                        continue;
                    }
                    String joined = norm(a.mText) + norm(b.mText);
                    if (joined.length() < JOINED_MIN
                            || joined.length() > normTitle.length() + JOINED_SLACK) {
                        continue;
                    }
                    if (similarity(joined, normTitle) < SIMILARITY_REORDER) {
                        continue;
                    }
                    boolean reorder = !joined.equals(normTitle);
                    if (isNearer(a.mStart, at, best)) {
                        best = new Row(a.mStart, b.mEnd, "", false, reorder);
                    }
                }
            }

            // ③ 兜底：只偏几个字、且当前行确实与目录标题同源时才回退到行首
            if (best == null) {
                int lineStart = text.lastIndexOf('\n', Math.max(0, at - 1)) + 1;
                int lineEnd = text.indexOf('\n', at);
                if (lineEnd < 0) {
                    lineEnd = text.length();
                }
                // at 落在第 0 个字符、而首字符恰好是换行时 lineEnd 会小于 lineStart：
                // JS 的 slice(1, 0) 返回空串，Java 的 substring 直接抛越界，这里按空串处理
                String line = lineEnd > lineStart
                        ? text.substring(lineStart, Math.min(lineEnd, text.length())) : "";
                String nl = norm(line);
                if (lineStart <= at && at - lineStart <= FALLBACK_MAX_SHIFT && !nl.isEmpty()
                        && nl.length() <= normTitle.length() + FALLBACK_SLACK
                        && !RE_SENTENCE_END.matcher(line).find()
                        && similarity(nl, normTitle) >= SIMILARITY_FALLBACK) {
                    best = new Row(lineStart, lineEnd, "", false, false);
                }
            }

            if (best == null) {
                // 第一个标题在正文里找不到（卷级导航节点）：把起点放回全文开头
                if (i == 0 && aligned[0] > 0 && aligned[0] < FIRST_HEADING_SNAP) {
                    aligned[0] = 0;
                }
                continue;
            }
            aligned[i] = best.mStart;
            if (best.mIsReorder) {
                edits.add(new int[]{best.mStart, best.mEnd});
                editTexts.add(title);
            }
        }

        String out = text;
        if (!edits.isEmpty()) {
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < edits.size(); i++) {
                order.add(i);
            }
            order.sort((a, b) -> Integer.compare(edits.get(a)[0], edits.get(b)[0]));
            List<Integer> clean = new ArrayList<>();
            int lastEnd = -1;
            for (int idx : order) {
                if (edits.get(idx)[0] >= lastEnd) {
                    clean.add(idx);
                    lastEnd = edits.get(idx)[1];
                }
            }
            // 从后往前替换，后续标题偏移按原文本坐标同步增减
            for (int k = clean.size() - 1; k >= 0; k--) {
                int idx = clean.get(k);
                int start = edits.get(idx)[0];
                int end = edits.get(idx)[1];
                String replacement = editTexts.get(idx);
                int delta = replacement.length() - (end - start);
                out = out.substring(0, start) + replacement + out.substring(end);
                for (int j = 0; j < aligned.length; j++) {
                    if (aligned[j] > start) {
                        aligned[j] += delta;
                    }
                }
            }
        }

        List<BookParser.Heading> fixed = new ArrayList<>(headings.size());
        for (int i = 0; i < headings.size(); i++) {
            BookParser.Heading old = headings.get(i);
            fixed.add(new BookParser.Heading(old.mTitle, aligned[i], old.mLevel));
        }
        return new Normalized(out, fixed);
    }

    /** 校准结果 */
    public static final class Normalized {
        public final String mText;
        public final List<BookParser.Heading> mHeadings;

        Normalized(String text, List<BookParser.Heading> headings) {
            mText = text;
            mHeadings = headings;
        }
    }

    /** 一行文本在全文里的区间 */
    private static final class Row {
        private final int mStart;
        private final int mEnd;
        private final String mText;
        /** ⓪ 命中：起点钉在两行标题块的首行，① 不再覆盖 */
        private final boolean mIsPin;
        /** ② 命中：正文行序与目录标题不同序，需要整块替换 */
        private final boolean mIsReorder;

        Row(int start, int end, String text, boolean isPin, boolean isReorder) {
            mStart = start;
            mEnd = end;
            mText = text;
            mIsPin = isPin;
            mIsReorder = isReorder;
        }
    }

    private static List<Row> rowsIn(String text, int from, int to) {
        List<Row> rows = new ArrayList<>();
        int start = Math.max(0, Math.min(from, text.length()));
        int end = Math.max(start, Math.min(to, text.length()));
        int p = start;
        while (p < end) {
            int q = text.indexOf('\n', p);
            if (q < 0 || q > end) {
                q = end;
            }
            rows.add(new Row(p, q, text.substring(p, q), false, false));
            p = q + 1;
        }
        return rows;
    }

    private static boolean isNearer(int candidate, int at, Row best) {
        return best == null || Math.abs(candidate - at) < Math.abs(best.mStart - at);
    }

    private static String norm(String text) {
        return RE_STRIP_ALL_SPACE.matcher(text == null ? "" : text).replaceAll("");
    }

    private static String stripPunct(String text) {
        return RE_STRIP_PUNCT.matcher(text == null ? "" : text).replaceAll("");
    }

    /** 字符多重集相似度：顺序无关，用来识别「回目在前、章号在后」的乱序标题 */
    private static double similarity(String a, String b) {
        String left = stripPunct(a);
        String right = stripPunct(b);
        if (left.isEmpty() || right.isEmpty()) {
            return 0;
        }
        int[] bag = new int[0x10000];
        for (int i = 0; i < left.length(); i++) {
            bag[left.charAt(i)]++;
        }
        int inter = 0;
        for (int i = 0; i < right.length(); i++) {
            char c = right.charAt(i);
            if (bag[c] > 0) {
                bag[c]--;
                inter++;
            }
        }
        return 2.0 * inter / (left.length() + right.length());
    }
}

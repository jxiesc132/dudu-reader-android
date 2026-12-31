package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MOBI / KF8 的 HTML 正文清洗：转纯文本、抽 &lt;a filepos&gt; 规范目录锚点、还原镜像目录。
 *
 * <p>KF8 的骨架与片段在文本流里按阅读顺序交错，顺序拼接即完整 HTML；
 * 这里不再按 SKEL/FRAG 索引重排。
 *
 * @author AI-Generated
 */
final class MobiText {

    /** 章节哨兵，与标题标记 \u0001 区分 */
    private static final char SENTINEL = '\u0003';
    /** 标题行标记 */
    private static final char MARK = '\u0001';

    private static final int BYTE_MARK_STEP = 1024;
    private static final int TRIM_LOOKBACK = 200;
    private static final int FRONT_TRIM_LINK_MAX = 65536;
    private static final int FRONT_TRIM_SKIP_MAX = 8;
    private static final int FRONT_TRIM_LINK_MIN = 3;
    private static final int ANCHOR_TITLE_MAX = 80;
    /** 目录页最多扫多少行：整本书 900+ 条目录约 1800 行，不能再按 1500 行截断 */
    private static final int TOC_SCAN_LINES = 40000;
    private static final int TOC_RUN_MIN = 8;
    private static final int TOC_FIRST_MAX = 300;
    /** 目录片内连续多少个非空非标题行才算结束（空行不计，容忍个别行对不上） */
    private static final int TOC_GAP_BREAK = 3;
    private static final int HEAD_CUT_LIMIT = 3000;
    private static final int MIRROR_MIN_LEN = 2000;
    private static final int MIRROR_TAIL_WINDOW = 6000;
    private static final int MIRROR_TITLE_MAX = 30;
    private static final int MIRROR_TITLE_MIN_COUNT = 8;
    private static final int MIRROR_SCAN_AHEAD = 400;
    private static final int MIRROR_MERGE_GAP = 40;
    private static final double MIRROR_SPREAD_RATIO = 0.2;
    private static final double MIRROR_HIT_RATIO = 0.7;

    private static final Pattern RE_FILEPOS_ANCHOR = Pattern.compile(
            "<a\\s+filepos\\s*=\\s*[\"']?(\\d{1,10})[\"']?\\s*>([\\s\\S]*?)</a>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_FILEPOS_PREFIX = Pattern.compile("<a\\s+filepos", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_FOOTNOTE_ANCHOR = Pattern.compile(
            "^(?:\\[\\s*\\d{1,4}\\s*\\]|［\\s*\\d{1,4}\\s*］|\\(\\s*\\d{1,4}\\s*\\)"
                    + "|（\\s*\\d{1,4}\\s*）|〔\\s*\\d{1,4}\\s*〕|【\\s*\\d{1,4}\\s*】"
                    + "|注(?:释)?\\s*\\d{1,4}|\\*+|†+|‡+|※)$");
    private static final Pattern RE_XML_DECL = Pattern.compile("<\\?xml[\\s\\S]*?\\?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_SCRIPT = Pattern.compile("<script\\b[\\s\\S]*?</script>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_STYLE = Pattern.compile("<style\\b[\\s\\S]*?</style>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_HEAD = Pattern.compile("<head\\b[\\s\\S]*?</head>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_HEADING_TAG = Pattern.compile(
            "<h([1-6])\\b([^>]*)>([\\s\\S]*?)</h\\1>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_TOC_ATTR = Pattern.compile(
            "\\b(class|id)\\s*=\\s*[\"'][^\"']*toc", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_TOC_BLOCK = Pattern.compile(
            "<(div|dl|ul|ol|nav|table)\\b[^>]*class\\s*=\\s*[\"'][^\"']*\\btoc\\b[^\"']*[\"'][^>]*>"
                    + "[\\s\\S]*?</\\1>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_BLOCK_TAG = Pattern.compile(
            "</?(?:p|div|li|tr|blockquote|section|article|dd|dt|br|mbp:pagebreak)\\b[^>]*/?>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern RE_ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);");
    private static final Pattern RE_SPACES = Pattern.compile("[\\t\\n\\u000B\\f\\r \\u00A0\\u1680"
            + "\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+");
    private static final Pattern RE_LINE_TAIL_SPACE = Pattern.compile("(?m)[ \t\u3000]+$");
    private static final Pattern RE_MULTI_NEWLINE = Pattern.compile("\n{3,}");
    private static final Pattern RE_LEADING_NEWLINE = Pattern.compile("^\n+");
    private static final Pattern RE_CRLF = Pattern.compile("\r\n?");
    private static final Pattern RE_NULL_TAIL = Pattern.compile("\u0000[\\s\\S]*$");
    private static final Pattern RE_WS_RUN = Pattern.compile("[\\r\\n\\t]+");
    private static final Pattern RE_MIRROR_SKIP = Pattern.compile(
            "^(table of contents|contents|目录|目次)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_MIRROR_PUNCT = Pattern.compile("[。！？，；]");
    private static final Pattern RE_PURE_NUMBER = Pattern.compile("^\\d{1,4}$");
    private static final Pattern RE_NEWLINE_SPLIT = Pattern.compile("\r?\n");
    private static final Pattern RE_TOC_HEAD_HINT = Pattern.compile(
            "目录|contents|table of contents", Pattern.CASE_INSENSITIVE);

    private MobiText() {
    }

    /** 清洗结果：纯文本 + 标题锚点 + 规范目录锚点 */
    static final class Result {
        final String mText;
        final List<BookParser.Heading> mHeadings;
        final List<Anchor> mAnchors;

        Result(String text, List<BookParser.Heading> headings, List<Anchor> anchors) {
            mText = text;
            mHeadings = headings;
            mAnchors = anchors;
        }
    }

    /** 规范目录锚点：解压后字节流里的绝对偏移 + 标题 */
    static final class Anchor {
        final int mPos;
        final String mTitle;

        Anchor(int pos, String title) {
            mPos = pos;
            mTitle = title;
        }
    }

    /* ───────────────── 实体解码 ───────────────── */

    /**
     * 一次遍历解实体。链式 replace 在十几 MB 正文上每条都要完整扫一遍，内存峰值明显。
     */
    static String decodeEntities(String text) {
        if (text == null || text.indexOf('&') < 0) {
            return text == null ? "" : text;
        }
        Matcher matcher = RE_ENTITY.matcher(text);
        StringBuilder buf = new StringBuilder(text.length());
        int last = 0;
        while (matcher.find()) {
            buf.append(text, last, matcher.start());
            buf.append(entityOf(matcher.group(1), matcher.group()));
            last = matcher.end();
        }
        buf.append(text, last, text.length());
        return buf.toString();
    }

    private static String entityOf(String body, String raw) {
        if (body.isEmpty()) {
            return raw;
        }
        if (body.charAt(0) == '#') {
            int code;
            try {
                code = body.length() > 1 && (body.charAt(1) == 'x' || body.charAt(1) == 'X')
                        ? Integer.parseInt(body.substring(2), 16)
                        : Integer.parseInt(body.substring(1));
            } catch (NumberFormatException e) {
                return raw;
            }
            if (code <= 0 || code > 0x10FFFF) {
                return raw;
            }
            return new String(Character.toChars(code));
        }
        switch (body) {
            case "nbsp":
                return " ";
            case "lt":
                return "<";
            case "gt":
                return ">";
            case "quot":
                return "\"";
            case "apos":
                return "'";
            case "amp":
                return "&";
            default:
                return raw;
        }
    }

    /* ───────────────── 规范目录锚点 ───────────────── */

    /**
     * 抽出 &lt;a filepos=0000007697&gt;第一章 重逢&lt;/a&gt; 形式的章节跳转点。
     * 同一目标常被总目录与分册细目录重复链接，取最后出现的标题（细目录更精确）；
     * 整行只是脚注标记的链接不算章节。
     */
    static List<Anchor> collectFileposAnchors(String html) {
        List<Anchor> out = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return out;
        }
        List<Integer> order = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        Matcher matcher = RE_FILEPOS_ANCHOR.matcher(html);
        while (matcher.find()) {
            String title = decodeEntities(RE_TAG.matcher(matcher.group(2)).replaceAll(""));
            title = jsTrim(RE_SPACES.matcher(title).replaceAll(" "));
            int pos;
            try {
                pos = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (title.isEmpty() || pos <= 0 || title.length() > ANCHOR_TITLE_MAX) {
                continue;
            }
            if (RE_FOOTNOTE_ANCHOR.matcher(title).matches()) {
                continue;
            }
            int at = order.indexOf(pos);
            if (at < 0) {
                order.add(pos);
                titles.add(title);
            } else {
                titles.set(at, title);
            }
        }
        List<Anchor> sorted = new ArrayList<>(order.size());
        for (int i = 0; i < order.size(); i++) {
            sorted.add(new Anchor(order.get(i), titles.get(i)));
        }
        sorted.sort((a, b) -> Integer.compare(a.mPos, b.mPos));
        out.addAll(sorted);
        return out;
    }

    /**
     * 剔除目录页锚点：目录页区间塞满 &lt;a filepos&gt;，正文区间一个都没有。
     * 只看开头、最多丢 8 个、区间 &lt;64KB、至少留 2 章。
     */
    static List<Anchor> trimFrontAnchors(List<Anchor> anchors, String html, ByteLocator locator) {
        if (anchors == null || anchors.size() < 3 || locator == null) {
            return anchors;
        }
        int i = 0;
        while (i < anchors.size() - 2 && i < FRONT_TRIM_SKIP_MAX
                && anchors.get(i + 1).mPos - anchors.get(i).mPos < FRONT_TRIM_LINK_MAX
                && countLinks(html, locator.locate(anchors.get(i).mPos),
                locator.locate(anchors.get(i + 1).mPos)) >= FRONT_TRIM_LINK_MIN) {
            i++;
        }
        return i > 0 ? new ArrayList<>(anchors.subList(i, anchors.size())) : anchors;
    }

    private static int countLinks(String html, int from, int to) {
        int start = Math.max(0, Math.min(from, html.length()));
        int end = Math.max(start, Math.min(to, html.length()));
        Matcher matcher = RE_FILEPOS_PREFIX.matcher(html.substring(start, end));
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    /**
     * 「UTF-8 字节偏移 → 字符索引」采样表：每 1024 个字符记一个采样点，
     * 查询时二分到区间再局部推进，整体 O(n)。
     */
    static final class ByteLocator {

        private final String mHtml;
        private final int[] mChars;
        private final int[] mBytes;

        ByteLocator(String html) {
            mHtml = html == null ? "" : html;
            int cap = mHtml.length() / BYTE_MARK_STEP + 2;
            int[] chars = new int[cap];
            int[] bytes = new int[cap];
            int count = 1;
            int i = 0;
            int n = 0;
            int total = 0;
            while (i < mHtml.length()) {
                int c = mHtml.charAt(i);
                int step = 1;
                if (c < 0x80) {
                    total += 1;
                } else if (c < 0x800) {
                    total += 2;
                } else if (c >= 0xD800 && c <= 0xDBFF && i + 1 < mHtml.length()) {
                    total += 4;
                    step = 2;
                } else {
                    total += 3;
                }
                i += step;
                n++;
                if (n % BYTE_MARK_STEP == 0) {
                    if (count >= chars.length) {
                        int[] biggerChars = new int[chars.length * 2];
                        int[] biggerBytes = new int[bytes.length * 2];
                        System.arraycopy(chars, 0, biggerChars, 0, count);
                        System.arraycopy(bytes, 0, biggerBytes, 0, count);
                        chars = biggerChars;
                        bytes = biggerBytes;
                    }
                    chars[count] = i;
                    bytes[count] = total;
                    count++;
                }
            }
            mChars = new int[count];
            mBytes = new int[count];
            System.arraycopy(chars, 0, mChars, 0, count);
            System.arraycopy(bytes, 0, mBytes, 0, count);
        }

        /** 字节偏移 → 字符索引 */
        int locate(long target) {
            int lo = 0;
            int hi = mChars.length - 1;
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                if (mBytes[mid] <= target) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            int at = mChars[lo];
            long bytes = mBytes[lo];
            int len = mHtml.length();
            while (at < len && bytes < target) {
                int c = mHtml.charAt(at);
                if (c < 0x80) {
                    bytes += 1;
                    at += 1;
                } else if (c < 0x800) {
                    bytes += 2;
                    at += 1;
                } else if (c >= 0xD800 && c <= 0xDBFF && at + 1 < len) {
                    bytes += 4;
                    at += 2;
                } else {
                    bytes += 3;
                    at += 1;
                }
            }
            return at;
        }
    }

    /* ───────────────── HTML → 纯文本 ───────────────── */

    /** 清洗 MOBI/KF8 的 HTML 正文，同时记录标题位置 */
    static Result toText(String raw) {
        String html = RE_CRLF.matcher(raw == null ? "" : raw).replaceAll("\n");

        List<Anchor> allAnchors = collectFileposAnchors(html);
        List<Anchor> anchors = allAnchors;
        List<Anchor> sentinels = new ArrayList<>();
        if (allAnchors.size() >= 2) {
            ByteLocator locator = new ByteLocator(html);
            anchors = trimFrontAnchors(allAnchors, html, locator);
            if (anchors.size() >= 2) {
                List<int[]> placed = new ArrayList<>();
                List<String> placedTitles = new ArrayList<>();
                for (Anchor anchor : anchors) {
                    int at = locator.locate(anchor.mPos);
                    if (at > 0 && at < html.length()) {
                        placed.add(new int[]{at, placed.size()});
                        placedTitles.add(anchor.mTitle);
                    }
                }
                placed.sort((a, b) -> Integer.compare(a[0], b[0]));
                html = insertSentinels(html, placed, placedTitles, sentinels);
            }
        }

        html = RE_XML_DECL.matcher(html).replaceAll("");
        html = RE_SCRIPT.matcher(html).replaceAll("");
        html = RE_STYLE.matcher(html).replaceAll("");
        html = RE_HEAD.matcher(html).replaceAll("");

        // 先给标题打标记：后面块级标签统一换行会把 <h1> 本身吃掉
        html = replaceAll(RE_HEADING_TAG, html, matcher -> {
            if (RE_TOC_ATTR.matcher(matcher.group(2)).find()) {
                return "\n";
            }
            String text = decodeEntities(RE_TAG.matcher(matcher.group(3)).replaceAll(""));
            text = jsTrim(RE_SPACES.matcher(text).replaceAll(" "));
            return text.isEmpty() ? "\n" : "\n" + MARK + text + "\n";
        });

        // 目录页容器整块剔除
        html = RE_TOC_BLOCK.matcher(html).replaceAll("\n");
        // 块级边界统一成换行
        html = RE_BLOCK_TAG.matcher(html).replaceAll("\n");

        String text = RE_TAG.matcher(html).replaceAll("");
        text = decodeEntities(text);
        text = text.replace('\u00A0', ' ');
        text = RE_LINE_TAIL_SPACE.matcher(text).replaceAll("");
        text = RE_MULTI_NEWLINE.matcher(text).replaceAll("\n\n");
        text = RE_LEADING_NEWLINE.matcher(text).replaceAll("");

        String[] lines = text.split("\n", -1);
        lines = dropTocPage(lines);

        List<BookParser.Heading> headings = new ArrayList<>();
        StringBuilder out = new StringBuilder(text.length());
        int offset = 0;
        for (String rawLine : lines) {
            String line = rawLine;
            if (!line.isEmpty() && line.charAt(0) == MARK) {
                headings.add(new BookParser.Heading(jsTrim(line.substring(1)), offset, 1));
                line = line.substring(1);
            }
            out.append(line).append('\n');
            offset += line.length() + 1;
        }
        text = jsTrim(out.toString());

        // 回收哨兵：split 一次同时得到干净正文与每个锚点的字符位置
        if (sentinels.size() >= 2) {
            String[] parts = text.split(String.valueOf(SENTINEL), -1);
            List<BookParser.Heading> fromAnchors = new ArrayList<>();
            int acc = 0;
            for (int k = 0; k < parts.length; k++) {
                if (k > 0 && k - 1 < sentinels.size() && acc < text.length()) {
                    fromAnchors.add(new BookParser.Heading(
                            sentinels.get(k - 1).mTitle, acc, 1));
                }
                acc += parts[k].length();
            }
            // String.join 是 API 26 才有的，minSdk 24 上会缺方法，这里手写拼接
            StringBuilder joined = new StringBuilder(text.length());
            for (String part : parts) {
                joined.append(part);
            }
            text = joined.toString();
            headings = fromAnchors;
        }

        text = cutCoverBeforeFirstHeading(text, headings, !sentinels.isEmpty());
        return new Result(text, headings, anchors);
    }

    /**
     * 从后往前插哨兵会让每次插入都复制整串；改成一次正序构建，输出完全一致。
     * 落点若在标签内部，退到该标签的 '&lt;' 之前，避免切断标签。
     */
    private static String insertSentinels(String html, List<int[]> placed, List<String> titles,
                                          List<Anchor> sentinels) {
        StringBuilder buf = new StringBuilder(html.length() + placed.size());
        int cursor = 0;
        int i = 0;
        while (i < placed.size()) {
            int at = placed.get(i)[0];
            int titleIndex = placed.get(i)[1];
            int cut = resolveCut(html, at);
            if (cut < cursor) {
                cut = cursor;
            }
            buf.append(html, cursor, cut);
            buf.append(SENTINEL);
            sentinels.add(new Anchor(0, titles.get(titleIndex)));
            cursor = cut;
            // 同一位置的多条锚点共享一个落点，逐个记下标题
            int next = i + 1;
            while (next < placed.size() && resolveCut(html, placed.get(next)[0]) == cut) {
                buf.append(SENTINEL);
                sentinels.add(new Anchor(0, titles.get(placed.get(next)[1])));
                next++;
            }
            i = next;
        }
        buf.append(html, cursor, html.length());
        return buf.toString();
    }

    /** 落点若在标签内部，退到该标签的 '&lt;' 之前 */
    private static int resolveCut(String html, int at) {
        int from = Math.max(0, at - TRIM_LOOKBACK);
        String back = html.substring(from, Math.min(html.length(), at + 1));
        int lt = back.lastIndexOf('<');
        int gt = back.lastIndexOf('>');
        return lt > gt ? from + lt : at;
    }

    /**
     * 剔除「整页目录」：开头连续 ≥8 行、内容与标题行完全相同的，就是目录列表。
     * 正文里章节标题之间隔着正文，不会连续成这样。
     * 目录片可以很长（整本 900+ 条、近 1800 行），要一直扫到真正的标题行（带标记的正文标题）
     * 或连续 3 个非标题行才收尾；片内个别行对不上（分页后缀不同）也不打断。
     */
    private static String[] dropTocPage(String[] lines) {
        Set<String> titleSet = new HashSet<>();
        for (String line : lines) {
            if (!line.isEmpty() && line.charAt(0) == MARK) {
                titleSet.add(jsTrim(line.substring(1)));
            }
        }
        int tocFirst = -1;
        int tocLast = -1;
        int run = 0;
        int miss = 0;
        int limit = Math.min(lines.length, TOC_SCAN_LINES);
        for (int i = 0; i < limit; i++) {
            String raw = lines[i];
            boolean isMark = !raw.isEmpty() && raw.charAt(0) == MARK;
            String t = jsTrim(raw.replace("\u0001", ""));
            if (t.isEmpty()) {
                continue;
            }
            if (titleSet.contains(t)) {
                if (isMark && run >= TOC_RUN_MIN) {
                    // 目录片之后的第一条正文标题，目录到此结束
                    break;
                }
                if (tocFirst < 0) {
                    tocFirst = i;
                }
                run++;
                tocLast = i;
                miss = 0;
            } else if (++miss >= TOC_GAP_BREAK) {
                if (run >= TOC_RUN_MIN) {
                    break;
                }
                tocFirst = -1;
                tocLast = -1;
                run = 0;
                miss = 0;
            }
        }
        if (run >= TOC_RUN_MIN && tocFirst >= 0 && tocFirst < TOC_FIRST_MAX) {
            String[] kept = new String[lines.length - (tocLast + 1)];
            System.arraycopy(lines, tocLast + 1, kept, 0, kept.length);
            return kept;
        }
        return lines;
    }

    /**
     * 丢掉第一个标题之前的内容（封面 / 版权页残留），只在前 3000 字内且含目录特征时才丢。
     * 有规范锚点时不能切：目录页之后的真实正文也在这一段里。
     */
    private static String cutCoverBeforeFirstHeading(String text, List<BookParser.Heading> headings,
                                                     boolean hasSentinels) {
        if (hasSentinels || headings.size() < 2) {
            return text;
        }
        int first = headings.get(0).mCharOffset;
        if (first <= 0 || first >= HEAD_CUT_LIMIT) {
            return text;
        }
        String head = text.substring(0, first);
        if (!RE_TOC_HEAD_HINT.matcher(head).find()) {
            return text;
        }
        for (int i = 0; i < headings.size(); i++) {
            BookParser.Heading old = headings.get(i);
            headings.set(i, new BookParser.Heading(old.mTitle, old.mCharOffset - first, old.mLevel));
        }
        return text.substring(first);
    }

    /* ───────────────── 镜像目录兜底 ───────────────── */

    /** 找「整行恰好等于 title」的位置（不是正文里的一个词） */
    static int findTitleLine(String text, String title, int from, int until) {
        if (title == null || title.isEmpty()) {
            return -1;
        }
        int limit = Math.min(until, text.length());
        int p = Math.max(0, from);
        while (p + title.length() <= limit) {
            int i = text.indexOf(title, p);
            if (i < 0 || i + title.length() > limit) {
                return -1;
            }
            char before = i == 0 ? '\n' : text.charAt(i - 1);
            char after = i + title.length() >= text.length() ? '\n' : text.charAt(i + title.length());
            if ((before == '\n' || before == '\r') && (after == '\n' || after == '\r')) {
                return i;
            }
            p = i + 1;
        }
        return -1;
    }

    /**
     * 有些 KF8 正文里既没有 h1~h6 也没有 filepos 锚点，但文末附了一页 NCX 风格目录、
     * 正文开头又镜像了同一份列表。用文末目录拿到真标题，再按文档顺序回正文定位每条标题，
     * 还原出与 calibre 的 NCX 一致的章节表。只在镜像目录确实存在且逐条对得上时启用。
     */
    static List<BookParser.Heading> headingsFromMirrorToc(String text) {
        if (text == null || text.length() < MIRROR_MIN_LEN) {
            return null;
        }
        int tailIdx = text.lastIndexOf("Table of Contents");
        if (tailIdx < 0 || text.length() - tailIdx > MIRROR_TAIL_WINDOW) {
            return null;
        }
        List<String> titles = new ArrayList<>();
        for (String raw : RE_NEWLINE_SPLIT.split(text.substring(tailIdx), -1)) {
            String s = jsTrim(raw);
            if (s.isEmpty() || RE_MIRROR_SKIP.matcher(s).matches()) {
                continue;
            }
            if (s.length() > MIRROR_TITLE_MAX || RE_MIRROR_PUNCT.matcher(s).find()
                    || RE_PURE_NUMBER.matcher(s).matches()) {
                continue;
            }
            titles.add(s);
        }
        if (titles.size() < MIRROR_TITLE_MIN_COUNT) {
            return null;
        }

        int cursor = 0;
        int frontEnd = 0;
        for (String title : titles) {
            int p = findTitleLine(text, title, cursor, cursor + MIRROR_SCAN_AHEAD);
            if (p < 0) {
                return null;
            }
            cursor = p + title.length();
            frontEnd = cursor;
        }

        List<BookParser.Heading> headings = new ArrayList<>();
        int c = frontEnd;
        for (String title : titles) {
            int p = findTitleLine(text, title, c, tailIdx);
            if (p < 0) {
                continue;
            }
            headings.add(new BookParser.Heading(title, p, 1));
            c = p + title.length();
        }
        int need = Math.max(MIRROR_TITLE_MIN_COUNT, (int) Math.floor(titles.size() * MIRROR_HIT_RATIO));
        if (headings.size() < need) {
            return null;
        }
        int span = headings.get(headings.size() - 1).mCharOffset - headings.get(0).mCharOffset;
        if (span < text.length() * MIRROR_SPREAD_RATIO) {
            return null;
        }

        // 卷名与紧随其后的年份常各占一行、相隔不到 40 字，合并成一条
        List<BookParser.Heading> merged = new ArrayList<>();
        for (int i = 0; i < headings.size(); i++) {
            BookParser.Heading cur = headings.get(i);
            BookParser.Heading next = i + 1 < headings.size() ? headings.get(i + 1) : null;
            if (next != null && next.mCharOffset - cur.mCharOffset < MIRROR_MERGE_GAP) {
                merged.add(new BookParser.Heading(cur.mTitle + " " + next.mTitle, cur.mCharOffset, 1));
                i++;
            } else {
                merged.add(cur);
            }
        }
        return merged;
    }

    /* ───────────────── 小工具 ───────────────── */

    /**
     * 与 JS 的 String.prototype.trim 等价：只剥 \s 集合，不剥 \u0001 / \u0003 这类控制符。
     * Java 的 trim() 会剥掉所有 &lt;= 0x20 的字符，把哨兵一起吃掉，导致锚点偏移整体前移。
     */
    static String jsTrim(String text) {
        if (text == null) {
            return "";
        }
        int start = 0;
        int end = text.length();
        while (start < end && isJsSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isJsSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static boolean isJsSpace(char c) {
        if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000B' || c == '\f') {
            return true;
        }
        return c == '\u00A0' || c == '\u1680' || (c >= '\u2000' && c <= '\u200A')
                || c == '\u2028' || c == '\u2029' || c == '\u202F' || c == '\u205F'
                || c == '\u3000' || c == '\uFEFF';
    }

    /** 带回调的 replaceAll */
    private static String replaceAll(Pattern pattern, String input, Replacer replacer) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder buf = new StringBuilder(input.length());
        int last = 0;
        while (matcher.find()) {
            buf.append(input, last, matcher.start());
            buf.append(replacer.apply(matcher));
            last = matcher.end();
        }
        buf.append(input, last, input.length());
        return buf.toString();
    }

    /** 单参替换回调 */
    private interface Replacer {
        String apply(Matcher matcher);
    }

    /** 去掉字符串末尾的 \0 及其后内容，折叠空白 */
    static String cleanTitle(String title) {
        if (title == null) {
            return "";
        }
        String out = RE_NULL_TAIL.matcher(title).replaceAll("");
        out = RE_WS_RUN.matcher(out).replaceAll(" ");
        return jsTrim(out);
    }
}

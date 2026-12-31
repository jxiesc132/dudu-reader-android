package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * TXT 智能目录 —— 小程序 utils/toc-parser.js 的完整 Java 移植。
 *
 * <p>支持关键词式（第X章/节/回/部/卷、卷X、序章/楔子/番外、Chapter N、Part N、一、标题）、
 * 纯数字式（01 XXX、1. 标题、1、标题、1.1 小节、01 独占一行）。
 * 数字候选做「序列一致性」校验，正文里的年份与步骤编号会被剔除；
 * 正文前的目录页会被 stripFrontToc 剔掉。
 *
 * <p>注意：Java 正则的 {@code \s} 只匹配 ASCII 空白，中文 TXT 的行首缩进是全角空格
 * U+3000，必须用 {@link #WS} 显式列出，否则所有带缩进的章节标题全部漏识别。
 *
 * @author AI-Generated
 */
public class TextParser {

    /** 行首行尾空白：Java 的 \s 不含全角空格与不换行空格，必须显式列出 */
    private static final String WS = "[ \\t\\u3000\\u00A0\\u000B\\f\\r\\n]";
    private static final String NUM = "[0-9零〇一二三四五六七八九十百千两廿卅OoIVXLCDM]+";
    private static final String UNIT = "(篇|季|部|卷|集|册|章|节|回|折|幕|出)";

    /** 章号与标题之间的分隔符；JS 的 \s 含全角空格/不换行空格，Java 的 \s 不含，这里补齐 */
    private static final String DI_SEP = "[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A"
            + "\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF：:、.·—\\-]";

    private static final Pattern RE_DI = Pattern.compile(
            "^" + WS + "*第" + WS + "*" + NUM + WS + "*" + UNIT + "(" + DI_SEP + "*)(.*)$");
    private static final Pattern RE_JUAN = Pattern.compile(
            "^" + WS + "*(卷|部|篇|集|册)" + WS + "*" + NUM + "(?:[\\s：:、.·—\\-]*)?(.*)$");
    private static final Pattern RE_SPECIAL = Pattern.compile(
            "^" + WS + "*(序章|楔子|序言|自序|前言|引言|导言|引子|引章|后记|尾声|终章|番外|外传|题记)"
                    + "(?:[\\s：:、.·—\\-]*)?(.*)$");
    private static final Pattern RE_CHAPTER_EN = Pattern.compile(
            "^" + WS + "*(?:[Cc]hapter|CHAPTER|Chap|CHAP)" + WS + "*[0-9IVXLCDMivxlcdm]+"
                    + WS + "*[.:、]?" + WS + "*(.*)$");
    private static final Pattern RE_PART = Pattern.compile(
            "^" + WS + "*Part" + WS + "*(\\d{1,4})" + WS + "*[-–—.]?" + WS + "*(.+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_NUMBERED_CN = Pattern.compile(
            "^" + WS + "*([一二三四五六七八九十]{1,4})" + WS + "*[、.．]" + WS + "*(.+)$");
    private static final Pattern RE_NUM_HEAD = Pattern.compile(
            "^" + WS + "*(\\d{1,4}(?:\\.\\d{1,2})?)" + WS + "*([\\s.．、:：\\-—]+)" + WS + "*(.+)$");
    private static final Pattern RE_NUM_ONLY = Pattern.compile("^" + WS + "*(\\d{1,4})" + WS + "*$");
    /** 「书名+第X卷」式标题：前缀是 2~8 个汉字，后接「第X卷 …」（如「警世通言第一卷　俞伯牙摔琴谢知音」） */
    private static final Pattern RE_BOOK_PREFIX = Pattern.compile(
            "^([\\u4E00-\\u9FA5]{2,8})第" + WS + "*" + NUM + WS + "*" + UNIT
                    + "(" + DI_SEP + "*)(.*)$");
    /**
     * 标题后缀里又出现一个「第X卷/章」，说明这行是目录里并排的两卷
     * （「第一卷　… 第二卷　…」）；要求「第」前面是空白，避免误伤
     * 「第62回 申辰之乱 【第二卷完】」「第146回 倒数第二章…」这类正常回目。
     */
    private static final Pattern RE_INNER_DI = Pattern.compile(
            "[ \\t\\u3000]第" + WS + "*" + NUM + WS + "*" + UNIT);
    /** 纯文字小标题允许的标点：只允许一个逗号，且不能在首尾 */
    private static final char PLAIN_COMMA = '，';
    private static final Pattern RE_BAD_REST = Pattern.compile(
            "^(?:年|月|日|时|分|秒|元|岁|米|斤|里|度|块|只|条|个|次|步|遍|层|页|载|旬|成|折|倍)");
    private static final Pattern RE_SENTENCE_END = Pattern.compile("[。！？!?；;]$");
    /** 「第X章」后缀里的句读判定：JS 用不带 $ 的 test，任意位置命中即否决 */
    private static final Pattern RE_SENTENCE_ANY = Pattern.compile("[。！？!?；;]");
    private static final Pattern RE_COMMA = Pattern.compile("[，,]");
    private static final Pattern RE_LEADING_ZERO = Pattern.compile("^0\\d");
    /** ECMAScript 的 \s 集合：Java 的 \s 只有 ASCII 空白，不含 U+2003 / U+3000 这类排版空格 */
    private static final String JS_SPACE = "[\\t\\n\\u000B\\f\\r \\u00A0\\u1680"
            + "\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]";
    private static final Pattern RE_STRIP_SPACE = Pattern.compile(JS_SPACE + "+");
    private static final Pattern RE_BOM = Pattern.compile("^\\uFEFF");
    private static final Pattern RE_CR_TAIL = Pattern.compile("\\r$");
    private static final Pattern RE_LEADING_SPACE = Pattern.compile("^" + JS_SPACE + "+");

    private static final int MAX_TITLE_LEN = 60;
    private static final int MAX_REST_LEN = 40;
    private static final int MAX_DI_REST_LEN = 20;
    private static final int MAX_PART_REST_LEN = 30;
    private static final int MAX_JUMP = 3;
    private static final int CHAIN_START_TRIES = 12;
    private static final int FRONT_TOC_MIN_CHAPTERS = 6;
    private static final int FRONT_TOC_MIN_RUN = 4;
    private static final int FRONT_TOC_MAX_MISSES = 2;
    private static final int FRONT_TOC_SHORT_MIN = 256;
    private static final int FRONT_TOC_SHORT_MAX = 4096;
    private static final int FRONT_TOC_FRONT_MIN = 4096;
    private static final int FRONT_TOC_FRONT_MAX = 65536;
    private static final double FRONT_TOC_PERCENT = 0.02;
    private static final double FRONT_TOC_TYPICAL_RATIO = 0.9;
    /** 常规规则命中少于这个数时，才启用兜底规则（纯文字小标题 / 书名前缀卷 / BOM 回界） */
    private static final int SPARSE_MAX_HITS = 12;
    /** 纯文字小标题至少要有这么多条才采信 */
    private static final int MIN_PLAIN_HITS = 8;
    /** 纯文字小标题长度范围 */
    private static final int MIN_PLAIN_LEN = 2;
    private static final int MAX_PLAIN_LEN = 14;
    /** 书名前缀卷：同一个书名前缀至少出现这么多次才算标题行 */
    private static final int MIN_BOOK_PREFIX_REPEAT = 5;
    /** BOM 回界：BOM 与分隔线各至少这么多条才认 */
    private static final int MIN_BOM_BOUNDARIES = 8;
    /** 分隔线最少字符数（连续 - — ─ ═ =） */
    private static final int MIN_SEP_LEN = 20;

    private static final int LEVEL_TOP = 1;
    private static final int LEVEL_CHAPTER = 2;
    private static final int LEVEL_SECTION = 3;

    private TextParser() {
    }

    /** 章节候选：标题 + 全文字符区间 + 层级 + 是否数字候选 */
    private static final class Hit {
        private final String mTitle;
        private final int mStart;
        private final int mEnd;
        private final int mLevel;
        private final boolean mIsCandidate;
        private final Numeric mNumeric;
        private int mId;

        Hit(String title, int start, int end, int level, boolean isCandidate, Numeric numeric) {
            mTitle = title;
            mStart = start;
            mEnd = end;
            mLevel = level;
            mIsCandidate = isCandidate;
            mNumeric = numeric;
        }
    }

    /** 数字编号解析结果 */
    private static final class Numeric {
        private final int mNum;
        private final int[] mParts;
        private final boolean mIsDotted;
        private final boolean mIsZero;
        private final int mLevel;

        Numeric(int num, int[] parts, boolean isDotted, boolean isZero, int level) {
            mNum = num;
            mParts = parts;
            mIsDotted = isDotted;
            mIsZero = isZero;
            mLevel = level;
        }
    }

    /** 行匹配结果 */
    private static final class Match {
        private final String mTitle;
        private final int mLevel;
        private final boolean mIsCandidate;
        private final Numeric mNumeric;

        Match(String title, int level, boolean isCandidate, Numeric numeric) {
            mTitle = title;
            mLevel = level;
            mIsCandidate = isCandidate;
            mNumeric = numeric;
        }
    }

    /**
     * 解析全文为章节列表；至少返回 1 章（整本当一章）。
     *
     * @param text 全文
     * @return 章节列表，区间连续覆盖全文
     */
    public static List<Chapter> parse(String text) {
        List<Chapter> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        List<Hit> hits = new ArrayList<>();
        List<Hit> numeric = new ArrayList<>();
        scanLines(text, hits, numeric);

        Set<Integer> keep = filterNumericSeries(numeric);
        List<Hit> kept = new ArrayList<>(hits.size());
        for (Hit hit : hits) {
            if (!hit.mIsCandidate || keep.contains(hit.mId)) {
                kept.add(hit);
            }
        }
        kept = stripFrontToc(kept, text.length());

        if (kept.size() < SPARSE_MAX_HITS) {
            List<Hit> fallback = fallbackHits(text, kept);
            if (!fallback.isEmpty()) {
                kept = fallback;
            }
        }

        if (kept.isEmpty()) {
            out.add(new Chapter("全文", 0, text.length()));
            return out;
        }
        for (int i = 0; i < kept.size(); i++) {
            Hit cur = kept.get(i);
            int end = i + 1 < kept.size() ? kept.get(i + 1).mStart : text.length();
            out.add(new Chapter(cur.mTitle, cur.mStart, end));
        }
        return out;
    }

    /** 逐行扫描，收集章节命中与数字候选 */
    private static void scanLines(String text, List<Hit> hits, List<Hit> numeric) {
        int offset = 0;
        int len = text.length();
        int lineStart = 0;
        for (int i = 0; i <= len; i++) {
            if (i < len && text.charAt(i) != '\n') {
                continue;
            }
            if (mayBeTitleLine(text, lineStart, i)) {
                String raw = text.substring(lineStart, i);
                Match matched = matchChapterLine(raw);
                if (matched != null) {
                    Hit hit = new Hit(matched.mTitle, offset, offset + raw.length(),
                            matched.mLevel, matched.mIsCandidate, matched.mNumeric);
                    hit.mId = hits.size();
                    hits.add(hit);
                    if (matched.mIsCandidate) {
                        numeric.add(hit);
                    }
                }
            }
            offset += i - lineStart + 1;
            lineStart = i + 1;
        }
    }

    // ---------------------------------------------------------------- 兜底规则
    //
    // 常规规则（第X章 / 卷X / 序章 …）对三类 txt 完全无能为力，命中数少到只剩个位数：
    //   1. 纯文字小标题：聊斋志异每篇就是「考城隍」「耳中人」独占一行，前后空行、不缩进；
    //      橘生淮南每节是「岁月静好」「凭什么甘心」；首字符都不在 isTitleHead 白名单里。
    //   2. 书名前缀卷：警世通言正文 40 行都是「警世通言第一卷　俞伯牙摔琴谢知音」，
    //      行首不是「第」，整行被 mayBeTitleLine 拒掉；目录页里一行两卷的「第一卷… 第二卷…」
    //      反而被 acceptDiTitle 放过，切出 5 个目录伪章节。
    //   3. BOM 回界：三国演义毛评本 120 回没有任何「第X回」文字，回与回之间用
    //      U+FEFF 段落头 + 80 个 '-' 分隔线划界。
    //
    // 三条都只在「常规命中 < SPARSE_MAX_HITS」时才跑，避免把正常书切碎。

    /**
     * 兜底：常规命中稀少时，尝试纯文字小标题 / 书名前缀卷 / BOM 回界。
     *
     * @param text  全文
     * @param kept  常规规则已命中的章节（可能为空）
     * @return 兜底命中（升序、无重复）；没有可用兜底时返回空表
     */
    private static List<Hit> fallbackHits(String text, List<Hit> kept) {
        List<Hit> extra = fallbackBookPrefix(text);
        if (extra.isEmpty()) {
            extra = fallbackBomBoundary(text);
        }
        if (extra.isEmpty()) {
            extra = fallbackPlainTitle(text);
        }
        if (extra.isEmpty()) {
            return new ArrayList<>();
        }
        // 常规命中（楔子 / 番外 / 自序 / 卷一…）要保留，不能整体替换掉
        List<Hit> merged = new ArrayList<>(kept.size() + extra.size());
        merged.addAll(kept);
        merged.addAll(extra);
        merged.sort((a, b) -> Integer.compare(a.mStart, b.mStart));
        List<Hit> out = new ArrayList<>(merged.size());
        for (Hit hit : merged) {
            if (!out.isEmpty() && hit.mStart == out.get(out.size() - 1).mStart) {
                continue;
            }
            out.add(hit);
        }
        return out;
    }

    /**
     * 兜底一：书名前缀卷。行形如「警世通言第一卷　俞伯牙摔琴谢知音」，
     * 同一个 2~8 字书名前缀重复出现 ≥ MIN_BOOK_PREFIX_REPEAT 次才采信；
     * 目录页一行并排两卷（后缀里还带「第X卷」）的行不算。
     */
    private static List<Hit> fallbackBookPrefix(String text) {
        List<Hit> out = new ArrayList<>();
        Map<String, Integer> prefixCount = new HashMap<>();
        List<int[]> lineStarts = lineOffsets(text);
        List<String> lines = new ArrayList<>(lineStarts.size());
        for (int[] range : lineStarts) {
            lines.add(text.substring(range[0], range[1]));
        }
        for (String raw : lines) {
            String line = cleanLine(raw);
            if (line.length() > MAX_TITLE_LEN) {
                continue;
            }
            Matcher m = RE_BOOK_PREFIX.matcher(line);
            if (!m.matches()) {
                continue;
            }
            String rest = jsTrim(m.group(4));
            if (rest.isEmpty() || rest.length() > MAX_DI_REST_LEN || RE_INNER_DI.matcher(rest).find()) {
                continue;
            }
            prefixCount.merge(m.group(1), 1, Integer::sum);
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = cleanLine(lines.get(i));
            if (line.length() > MAX_TITLE_LEN) {
                continue;
            }
            Matcher m = RE_BOOK_PREFIX.matcher(line);
            if (!m.matches()) {
                continue;
            }
            Integer count = prefixCount.get(m.group(1));
            if (count == null || count < MIN_BOOK_PREFIX_REPEAT) {
                continue;
            }
            String rest = jsTrim(m.group(4));
            if (rest.isEmpty() || rest.length() > MAX_DI_REST_LEN || RE_INNER_DI.matcher(rest).find()) {
                continue;
            }
            if (!acceptDiTitle(m.group(3), rest)) {
                continue;
            }
            out.add(new Hit(line, lineStarts.get(i)[0], lineStarts.get(i)[1],
                    levelOf(m.group(2)), false, null));
        }
        return out.size() >= MIN_BOOK_PREFIX_REPEAT ? out : new ArrayList<>();
    }

    /**
     * 兜底二：BOM 回界。U+FEFF 出现在行中（上一句句末之后）或行首、且后随全角缩进，
     * 同时全文有 ≥ MIN_BOM_BOUNDARIES 条纯分隔线（连续 - — ─ ═ =）时，
     * 把「BOM 所在位置」与「分隔线之后的第一段正文」都当回界，标题自动编号「第 N 回」。
     */
    private static List<Hit> fallbackBomBoundary(String text) {
        List<int[]> lines = lineOffsets(text);
        int sepCount = 0;
        for (int[] range : lines) {
            if (isSeparatorLine(text.substring(range[0], range[1]))) {
                sepCount++;
            }
        }
        if (sepCount < MIN_BOM_BOUNDARIES) {
            return new ArrayList<>();
        }
        List<Integer> marks = new ArrayList<>();
        boolean hasSepBeforeFirst = false;
        for (int[] range : lines) {
            String raw = text.substring(range[0], range[1]);
            int bom = raw.indexOf('\uFEFF');
            if (bom < 0) {
                if (marks.isEmpty() && isSeparatorLine(raw)) {
                    hasSepBeforeFirst = true;
                }
                continue;
            }
            if (bom == 0) {
                marks.add(range[0]);
                continue;
            }
            // 行中 BOM：前一句句末（「…分解。」）之后，或 BOM 后紧跟全角缩进 → 新一回的回前评开头
            char prev = raw.charAt(bom - 1);
            char next = bom + 1 < raw.length() ? raw.charAt(bom + 1) : '\n';
            boolean prevIsEnd = prev == ' ' || prev == '\u3000' || prev == '。' || prev == '！' || prev == '？';
            boolean nextIsIndent = next == ' ' || next == '\u3000' || next == '\t' || next == '\n';
            if (prevIsEnd || nextIsIndent) {
                marks.add(range[0] + bom);
            }
        }
        List<Integer> bounds = new ArrayList<>();
        for (int mark : marks) {
            if (bounds.isEmpty() || bounds.get(bounds.size() - 1) != mark) {
                bounds.add(mark);
            }
        }
        // 文件头 BOM 被解码器剥掉时，第一回的回前评落在 offset 0：补一个起点，章号才对得上
        if (!bounds.isEmpty() && bounds.get(0) > 0 && hasSepBeforeFirst) {
            bounds.add(0, 0);
        }
        // 只有 BOM 不足以定界时，才退回「分隔线之后的第一段正文」当界
        if (bounds.size() < MIN_BOM_BOUNDARIES) {
            for (int[] range : lines) {
                if (!isSeparatorLine(text.substring(range[0], range[1]))) {
                    continue;
                }
                int next = nextContentStart(text, range[1]);
                if (next >= 0 && (bounds.isEmpty() || bounds.get(bounds.size() - 1) != next)) {
                    bounds.add(next);
                }
            }
        }
        Collections.sort(bounds);
        if (bounds.size() < MIN_BOM_BOUNDARIES) {
            return new ArrayList<>();
        }
        List<Hit> out = new ArrayList<>();
        int no = 0;
        for (int start : bounds) {
            no++;
            int lineEnd = text.indexOf('\n', start);
            if (lineEnd < 0) {
                lineEnd = text.length();
            }
            out.add(new Hit("第" + no + "回", start, lineEnd, LEVEL_CHAPTER, false, null));
        }
        return out;
    }

    /**
     * 兜底三：纯文字小标题。不缩进、前后都是空行、长度 2~14 字、整行没有句读/引号/括号、
     * 首字符是汉字（可带一个中文逗号，但不在首尾）；至少 MIN_PLAIN_HITS 条才采信。
     */
    private static List<Hit> fallbackPlainTitle(String text) {
        List<int[]> lines = lineOffsets(text);
        List<Hit> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            int[] range = lines.get(i);
            String raw = text.substring(range[0], range[1]);
            if (!isPlainTitleLine(raw)) {
                continue;
            }
            if (i > 0 && !jsTrim(text.substring(lines.get(i - 1)[0], lines.get(i - 1)[1])).isEmpty()) {
                continue;
            }
            if (i + 1 < lines.size()
                    && !jsTrim(text.substring(lines.get(i + 1)[0], lines.get(i + 1)[1])).isEmpty()) {
                continue;
            }
            out.add(new Hit(jsTrim(raw), range[0], range[1], LEVEL_CHAPTER, false, null));
        }
        return out.size() >= MIN_PLAIN_HITS ? out : new ArrayList<>();
    }

    /** 纯文字小标题判定：不缩进、2~14 字、无句读引号括号、首字汉字 */
    private static boolean isPlainTitleLine(String raw) {
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        char first = raw.charAt(0);
        if (first == ' ' || first == '\t' || first == '\u3000' || first == '\u00A0'
                || first == '\uFEFF') {
            return false;
        }
        String s = jsTrim(raw);
        if (s.length() < MIN_PLAIN_LEN || s.length() > MAX_PLAIN_LEN) {
            return false;
        }
        char c0 = s.charAt(0);
        if (c0 < '\u4E00' || c0 > '\u9FFF') {
            return false;
        }
        int commas = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == PLAIN_COMMA) {
                commas++;
                if (i == 0 || i == s.length() - 1) {
                    return false;
                }
                continue;
            }
            if (c == ' ' || c == '\t' || c == '\u3000' || c == '\u00A0') {
                return false;
            }
            if (c < '\u4E00' || c > '\u9FFF') {
                return false;
            }
        }
        return commas <= 1;
    }

    /** 逐行起止偏移（含行尾换行前的最后一个字符下标，右闭） */
    private static List<int[]> lineOffsets(String text) {
        List<int[]> out = new ArrayList<>();
        int start = 0;
        int len = text.length();
        for (int i = 0; i <= len; i++) {
            if (i == len || text.charAt(i) == '\n') {
                out.add(new int[]{start, i});
                start = i + 1;
            }
        }
        return out;
    }

    /** 去掉行首 BOM / 行尾 CR 后 jsTrim */
    private static String cleanLine(String raw) {
        String line = RE_BOM.matcher(raw).replaceAll("");
        line = RE_CR_TAIL.matcher(line).replaceAll("");
        return jsTrim(line);
    }

    /** 是否纯分隔线：整行只有 - — ─ ═ = 且长度 ≥ MIN_SEP_LEN */
    private static boolean isSeparatorLine(String raw) {
        String s = jsTrim(raw);
        if (s.length() < MIN_SEP_LEN) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '-' && c != '\u2014' && c != '\u2500' && c != '\u2550' && c != '=') {
                return false;
            }
        }
        return true;
    }

    /** 从 offset 起找下一个非空行行首；没有返回 -1 */
    private static int nextContentStart(String text, int offset) {
        int p = offset;
        int len = text.length();
        while (p < len) {
            if (text.charAt(p) == '\n') {
                p++;
                continue;
            }
            int q = text.indexOf('\n', p);
            if (q < 0) {
                q = len;
            }
            if (!jsTrim(text.substring(p, q)).isEmpty()) {
                return p;
            }
            p = q;
        }
        return -1;
    }

    /** 行裁剪空白后非空、不超标题长度上限，且首字符能作标题开头 */
    private static boolean mayBeTitleLine(String text, int start, int end) {
        int p = start;
        while (p < end && isJsSpace(text.charAt(p))) {
            p++;
        }
        int q = end;
        while (q > p && isJsSpace(text.charAt(q - 1))) {
            q--;
        }
        if (q <= p || q - p > MAX_TITLE_LEN) {
            return false;
        }
        return isTitleHead(text.charAt(p));
    }

    /** 首字符是否可能出现在章节标题开头 */
    private static boolean isTitleHead(char ch) {
        switch (ch) {
            case '第':
            case '卷':
            case '部':
            case '篇':
            case '集':
            case '册':
            case '序':
            case '自':
            case '前':
            case '导':
            case '楔':
            case '引':
            case '后':
            case '尾':
            case '终':
            case '番':
            case '外':
            case '题':
            case 'C':
            case 'c':
            case 'P':
            case 'p':
            case '一':
            case '二':
            case '三':
            case '四':
            case '五':
            case '六':
            case '七':
            case '八':
            case '九':
            case '十':
                return true;
            default:
                return ch >= '0' && ch <= '9';
        }
    }

    /** 判断一行是否为章节标题；数字编号以候选形式返回，留给序列校验 */
    static Match matchChapterLine(String rawLine) {
        String line = RE_BOM.matcher(rawLine).replaceAll("");
        line = RE_CR_TAIL.matcher(line).replaceAll("");
        line = jsTrim(line);
        if (line.isEmpty() || line.length() > MAX_TITLE_LEN) {
            return null;
        }

        Matcher matcher = RE_DI.matcher(line);
        if (matcher.matches()) {
            String sep = matcher.group(2);
            String rest = jsTrim(matcher.group(3));
            if (acceptDiTitle(sep, rest)) {
                return new Match(line, levelOf(matcher.group(1)), false, null);
            }
        }
        if (RE_SENTENCE_END.matcher(line).find()) {
            return null;
        }

        matcher = RE_JUAN.matcher(line);
        if (matcher.matches()) {
            return new Match(line, levelOf(matcher.group(1)), false, null);
        }

        matcher = RE_SPECIAL.matcher(line);
        if (matcher.matches()) {
            return new Match(line, LEVEL_TOP, false, null);
        }

        matcher = RE_CHAPTER_EN.matcher(line);
        if (matcher.matches()) {
            return new Match(line, LEVEL_CHAPTER, false, null);
        }

        matcher = RE_PART.matcher(line);
        if (matcher.matches()) {
            String rest = jsTrim(matcher.group(2));
            if (!rest.isEmpty() && !Character.isDigit(rest.charAt(0))
                    && rest.length() <= MAX_PART_REST_LEN && !RE_SENTENCE_END.matcher(rest).find()) {
                return new Match(line, LEVEL_CHAPTER, false, null);
            }
        }

        matcher = RE_NUMBERED_CN.matcher(line);
        if (matcher.matches()) {
            return new Match(line, LEVEL_CHAPTER, false, null);
        }

        matcher = RE_NUM_ONLY.matcher(line);
        if (matcher.matches()) {
            Numeric value = parseNumericLine(matcher.group(1), "");
            if (value != null) {
                return new Match(line, value.mLevel, true, value);
            }
        }

        matcher = RE_NUM_HEAD.matcher(line);
        if (matcher.matches()) {
            Numeric value = parseNumericLine(matcher.group(1), matcher.group(3));
            if (value != null) {
                return new Match(line, value.mLevel, true, value);
            }
        }
        return null;
    }

    /**
     * 「第X章」后缀是否像标题：短、逗号不超过 1 个；行尾最多一个句末标点，
     * 且必须「章号与标题之间有分隔符」才认（正文里的「第55章逃过了…」无分隔符，仍拒）。
     *
     * @param sep  章号与标题之间的分隔符，可为空串
     * @param rest 去掉分隔符后的后缀，已 jsTrim
     * @return true 表示这一行是章节标题
     */
    private static boolean acceptDiTitle(String sep, String rest) {
        if (rest.length() > MAX_DI_REST_LEN || commaCount(rest) >= 2) {
            return false;
        }
        // 目录页一行并排两卷（「第一卷　… 第二卷　…」）：后缀里还带一个「第X卷」就拒掉
        if (RE_INNER_DI.matcher(rest).find()) {
            return false;
        }
        if (!RE_SENTENCE_ANY.matcher(rest).find()) {
            return true;
        }
        if (sep.isEmpty()) {
            return false;
        }
        // 句末标点只能出现在最后一位，前面不能再有句读
        String body = rest.substring(0, rest.length() - 1);
        return !body.isEmpty() && RE_SENTENCE_END.matcher(rest).find()
                && !RE_SENTENCE_ANY.matcher(body).find();
    }

    private static int levelOf(String unit) {
        switch (unit) {
            case "篇":
            case "季":
            case "部":
            case "卷":
            case "集":
            case "册":
                return LEVEL_TOP;
            case "节":
                return LEVEL_SECTION;
            default:
                return LEVEL_CHAPTER;
        }
    }

    private static int commaCount(String text) {
        Matcher matcher = RE_COMMA.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    /** 把一行里的阿拉伯数字编号解析成候选；不是目录行返回 null */
    private static Numeric parseNumericLine(String numText, String rest) {
        String[] pieces = numText.split("\\.");
        int[] parts = new int[pieces.length];
        for (int i = 0; i < pieces.length; i++) {
            try {
                parts[i] = Integer.parseInt(pieces[i]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        int head = parts[0];
        if (head < 0) {
            return null;
        }
        boolean isDotted = parts.length > 1;
        boolean isZero = RE_LEADING_ZERO.matcher(pieces[0]).find();

        String title = jsTrim(rest);
        if (!title.isEmpty()) {
            if (title.length() > MAX_REST_LEN) {
                return null;
            }
            if (RE_BAD_REST.matcher(title).find()) {
                return null;
            }
            if (RE_SENTENCE_END.matcher(title).find()) {
                return null;
            }
            if (commaCount(title) >= 2) {
                return null;
            }
        }
        return new Numeric(head, parts, isDotted, isZero, isDotted ? LEVEL_SECTION : LEVEL_CHAPTER);
    }

    /**
     * 数字编号「序列一致性」校验：从多个起点各找一条最长递增链，链外候选丢弃。
     * 新卷重新从 01 编号时允许另起一条链；带点编号需存在同级父编号才采信。
     */
    static Set<Integer> filterNumericSeries(List<Hit> candidates) {
        Set<Integer> accepted = new HashSet<>();
        List<Hit> plain = new ArrayList<>();
        List<Hit> dotted = new ArrayList<>();
        for (Hit hit : candidates) {
            if (hit.mNumeric == null) {
                continue;
            }
            if (hit.mNumeric.mIsDotted) {
                dotted.add(hit);
            } else {
                plain.add(hit);
            }
        }
        List<Hit> best = new ArrayList<>();
        int n = plain.size();
        if (n > 0) {
            for (int s = 0; s < Math.min(n, CHAIN_START_TRIES); s++) {
                List<Hit> chain = new ArrayList<>();
                chain.add(plain.get(s));
                int expected = plain.get(s).mNumeric.mNum;
                for (int i = s + 1; i < n; i++) {
                    Hit cur = plain.get(i);
                    int num = cur.mNumeric.mNum;
                    if (num == expected + 1 || (num > expected + 1 && num <= expected + MAX_JUMP)) {
                        chain.add(cur);
                        expected = num;
                    } else if (num <= expected && cur.mNumeric.mIsZero && num <= 3) {
                        break;
                    }
                }
                if (chain.size() > best.size()
                        || (chain.size() == best.size() && !best.isEmpty()
                        && plain.get(s).mNumeric.mIsZero && !best.get(0).mNumeric.mIsZero)) {
                    best = chain;
                }
            }
            if (best.size() >= 2 || (best.size() == 1 && best.get(0).mNumeric.mIsZero)) {
                for (Hit hit : best) {
                    accepted.add(hit.mId);
                }
            }
        }

        Set<Integer> parents = new HashSet<>();
        for (Hit hit : plain) {
            if (accepted.contains(hit.mId)) {
                parents.add(hit.mNumeric.mNum);
            }
        }
        for (Hit hit : dotted) {
            if (parents.contains(hit.mNumeric.mParts[0])) {
                accepted.add(hit.mId);
            }
        }
        return accepted;
    }

    /**
     * 剔除正文前「目录页」产生的伪章节：目录页的章节区间远短于全书章节长度中位数，
     * 且标题在后面还会出现。连续命中 ≥4 章才动手，否则原样返回。
     */
    static List<Hit> stripFrontToc(List<Hit> chapters, int totalChars) {
        if (chapters.size() < FRONT_TOC_MIN_CHAPTERS) {
            return chapters;
        }
        int[] gaps = new int[chapters.size()];
        for (int i = 0; i < chapters.size(); i++) {
            int next = i + 1 < chapters.size() ? chapters.get(i + 1).mStart : totalChars;
            gaps[i] = next - chapters.get(i).mStart;
        }
        int[] sorted = gaps.clone();
        Arrays.sort(sorted);
        int typical = sorted[(int) Math.floor(sorted.length * FRONT_TOC_TYPICAL_RATIO)];
        int shortLimit = Math.max(FRONT_TOC_SHORT_MIN,
                Math.min(FRONT_TOC_SHORT_MAX, typical / 4));
        int frontLimit = Math.max(FRONT_TOC_FRONT_MIN,
                Math.min((int) Math.floor(totalChars * FRONT_TOC_PERCENT), FRONT_TOC_FRONT_MAX));

        Map<String, Integer> times = new HashMap<>();
        for (Hit hit : chapters) {
            String key = RE_STRIP_SPACE.matcher(hit.mTitle).replaceAll("");
            times.merge(key, 1, Integer::sum);
        }

        int run = 0;
        int misses = 0;
        for (int i = 0; i < chapters.size(); i++) {
            Hit cur = chapters.get(i);
            if (cur.mStart > frontLimit || gaps[i] > shortLimit) {
                break;
            }
            String key = RE_STRIP_SPACE.matcher(cur.mTitle).replaceAll("");
            Integer count = times.get(key);
            if (count != null && count >= 2) {
                run = i + 1;
            } else if (++misses > FRONT_TOC_MAX_MISSES) {
                break;
            }
        }
        if (run < FRONT_TOC_MIN_RUN || run >= chapters.size()) {
            return chapters;
        }
        return new ArrayList<>(chapters.subList(run, chapters.size()));
    }

    /**
     * 与 JS 的 String.prototype.trim 等价：只剥 ECMAScript 空白集合。
     * Java 的 trim() 会剥掉所有 &lt;= 0x20 的字符，与 JS 行为不一致。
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

    /**
     * 段首缩进归一化：去掉原有空白，统一两个全角空格。
     *
     * @param text 原文
     * @return 归一化后的文本
     */
    public static String normalizeIndent(String text) {
        StringBuilder buf = new StringBuilder(text.length() + 64);
        for (String line : text.split("\n", -1)) {
            String stripped = RE_LEADING_SPACE.matcher(line).replaceFirst("");
            if (!stripped.isEmpty()) {
                buf.append("　　").append(stripped);
            }
            buf.append('\n');
        }
        return buf.toString();
    }

    /**
     * 按外部给出的标题锚点建章：用于 EPUB / MOBI 这类自带目录的格式。
     * 锚点已排序且偏移有效，重叠或越界的锚点被丢弃；
     * 没有任何有效锚点时退回行首规则，避免整本书退化成单独一章。
     *
     * @param text     全文
     * @param headings 标题与字符偏移
     * @return 章节列表，至少一章
     */
    public static List<Chapter> fromHeadings(String text, List<BookParser.Heading> headings) {
        List<Chapter> chapters = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return chapters;
        }
        List<BookParser.Heading> valid = new ArrayList<>();
        int last = -1;
        for (BookParser.Heading heading : headings) {
            if (heading.mCharOffset <= last || heading.mCharOffset >= text.length()) {
                continue;
            }
            if (heading.mTitle == null || jsTrim(heading.mTitle).isEmpty()) {
                continue;
            }
            valid.add(heading);
            last = heading.mCharOffset;
        }
        if (valid.isEmpty()) {
            return parse(text);
        }
        int firstOffset = valid.get(0).mCharOffset;
        if (firstOffset > 0 && !jsTrim(text.substring(0, firstOffset)).isEmpty()) {
            chapters.add(new Chapter("序言", 0, firstOffset));
        }
        for (int i = 0; i < valid.size(); i++) {
            BookParser.Heading heading = valid.get(i);
            int end = i + 1 < valid.size() ? valid.get(i + 1).mCharOffset : text.length();
            chapters.add(new Chapter(jsTrim(heading.mTitle), heading.mCharOffset, end));
        }
        return chapters;
    }
}

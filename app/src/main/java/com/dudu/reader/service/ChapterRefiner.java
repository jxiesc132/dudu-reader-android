package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 章节表合并管线：两行式标题合副标题、删书尾连续碎章与镜像目录、删书首空章、
 * 给被吞进大章的番外补切章节。整条管线幂等，可对已落盘的章节表重复调用。
 *
 * @author AI-Generated
 */
public final class ChapterRefiner {

    /** 像章节标题的行首 */
    private static final Pattern RE_CHAPTER_LIKE = Pattern.compile(
            "^\\s*(?:第\\s*[0-9零〇一二三四五六七八九十百千两廿卅OoIVXLCDM]+\\s*(?:章|回|卷|部|篇|集|册)"
                    + "|卷\\s*[0-9一二三四五六七八九十]+|番外|外传|序章|楔子|尾声|终章"
                    + "|Chapter\\s*\\d+|CHAPTER\\s*\\d+|Part\\s*\\d+)");
    /** 附录、后记、目录这类非正文章节 */
    private static final Pattern RE_APPENDIX_TITLE = Pattern.compile(
            "^\\s*(?:附\\s*录|附\\s*记|后\\s*记|序\\s*言|前\\s*言|目\\s*录|版\\s*权|简\\s*介|介\\s*绍)");
    /** 目录页章标题 */
    private static final Pattern RE_TOC_TITLE = Pattern.compile(
            "(?i)^(table of contents|contents|目\\s*录)$");
    /** 独立成章的番外标题 */
    private static final Pattern RE_EXTRA_TITLE = Pattern.compile("^\\s*(?:番\\s*外|外\\s*传|篇\\s*外)");
    /** 「一、xxx」式中文编号标题 */
    private static final Pattern RE_NUMBERED_TITLE = Pattern.compile(
            "^\\s*[一二三四五六七八九十]{1,4}\\s*[、.．]\\s*(.+)$");
    /** 正文句子的句末标点与省略号 */
    private static final Pattern RE_SENTENCE_MARK = Pattern.compile("[。；;…]|\\.{2,}");
    /** 书尾镜像目录章最多算到倒数第几章 */
    private static final int TAIL_TOC_LAST_N = 2;
    /** 书尾镜像目录章里至少要有这么多行像章节标题 */
    private static final int TAIL_TOC_MIN_ROWS = 5;
    /** 副标题行长度上限 */
    private static final int SUBTITLE_MAX_LEN = 24;
    /** 副标题行不能以这些字符开头 */
    private static final String SUBTITLE_BAD_HEAD = "“「『（(—-…";
    /** 副标题行不能以这些字符结尾 */
    private static final String SUBTITLE_BAD_TAIL = "，,：:、";
    /** 扫描书首空章时看前多少章 */
    private static final int FRONT_SCAN_MAX = 12;
    /** 书尾连续碎章至少多少条才删 */
    private static final int TINY_RUN_MIN = 5;
    /** 碎章非空白字数上限 */
    private static final int TINY_MAX_CHARS = 80;
    /** 只扫描全书后 40% 的碎章 */
    private static final double TINY_TAIL_FROM = 0.6;
    /** 补切番外的最小章长（字符） */
    private static final int SPLIT_MIN_CHARS = 12000;
    /** 补切番外的章长需达到中位数的倍数 */
    private static final double SPLIT_RATIO = 3.0;
    /** 补切番外的最小非空白字数 */
    private static final int EXTRA_MIN_BODY = 400;
    /** 大章被切开后剩余段落的标题后缀 */
    private static final String CONTINUE_SUFFIX = "（续）";

    private ChapterRefiner() {
    }

    /**
     * 跑一遍合并管线。
     *
     * @param text     全文
     * @param chapters 章节表，按 charStart 升序
     * @return 处理后的章节表；入参为空时返回空表
     */
    public static List<Chapter> refine(String text, List<Chapter> chapters) {
        if (chapters == null || chapters.isEmpty()) {
            return new ArrayList<>();
        }
        String full = text == null ? "" : text;
        List<Chapter> out = dropBogusNumbered(full, chapters);
        out = mergeSubtitle(full, out);
        out = dropTinyTail(full, out);
        out = dropTailToc(full, out);
        out = dropFrontEmpty(full, out);
        out = splitExtras(full, out);
        return out;
    }

    /** 删「一、正文句子……」这类被行首规则误当章节的编号行，区间并入上一章 */
    private static List<Chapter> dropBogusNumbered(String text, List<Chapter> list) {
        boolean[] drop = new boolean[list.size()];
        for (int i = 1; i < list.size(); i++) {
            Matcher matcher = RE_NUMBERED_TITLE.matcher(list.get(i).mTitle);
            if (matcher.matches() && RE_SENTENCE_MARK.matcher(matcher.group(1)).find()) {
                drop[i] = true;
            }
        }
        return applyDrop(list, drop, false);
    }

    /** 两行式标题：独占一行的「第X章」标题 + 下一行的回目，合成一个完整章节名 */
    private static List<Chapter> mergeSubtitle(String text, List<Chapter> list) {
        List<Chapter> out = new ArrayList<>(list.size());
        for (Chapter chapter : list) {
            if (!ChapterBuilder.RE_STUB_TITLE.matcher(chapter.mTitle).matches()) {
                out.add(chapter);
                continue;
            }
            String subtitle = subtitleAt(text, chapter);
            if (subtitle == null) {
                out.add(chapter);
                continue;
            }
            String title = jsTrim(chapter.mTitle) + " " + subtitle;
            out.add(new Chapter(title, chapter.mCharStart, chapter.mCharEnd));
        }
        return out;
    }

    /** 取标题下一行的副标题；不像副标题时返回 null */
    private static String subtitleAt(String text, Chapter chapter) {
        int start = clampStart(text, chapter.mCharStart);
        int lineEnd = text.indexOf('\n', start);
        if (lineEnd < 0 || !jsTrim(text.substring(start, lineEnd)).equals(jsTrim(chapter.mTitle))) {
            return null;
        }
        int nextEnd = text.indexOf('\n', lineEnd + 1);
        int end = nextEnd < 0 ? text.length() : nextEnd;
        String line = text.substring(lineEnd + 1, end);
        if (line.endsWith("\r")) {
            line = line.substring(0, line.length() - 1);
        }
        if (line.isEmpty() || !line.equals(jsTrim(line)) || line.length() > SUBTITLE_MAX_LEN) {
            return null;
        }
        if (ChapterBuilder.RE_SENTENCE_END.matcher(line).find()
                || SUBTITLE_BAD_HEAD.indexOf(line.charAt(0)) >= 0
                || SUBTITLE_BAD_TAIL.indexOf(line.charAt(line.length() - 1)) >= 0
                || ChapterBuilder.RE_STUB_TITLE.matcher(line).matches()) {
            return null;
        }
        if (nextEnd >= 0 && nextEnd + 1 < text.length() && text.charAt(nextEnd + 1) != '\n') {
            return null;
        }
        return line;
    }

    /** 删书尾连续碎章：末段 5 条以上连续、像章节标题、正文不足 80 字的章，区间从上一章截掉 */
    private static List<Chapter> dropTinyTail(String text, List<Chapter> list) {
        int count = list.size();
        if (count < TINY_RUN_MIN) {
            return list;
        }
        boolean[] drop = new boolean[count];
        int i = (int) Math.floor(count * TINY_TAIL_FROM);
        while (i < count) {
            if (!isTinyChapter(text, list.get(i))) {
                i++;
                continue;
            }
            int j = i;
            while (j < count && isTinyChapter(text, list.get(j))) {
                j++;
            }
            if (j - i >= TINY_RUN_MIN) {
                for (int k = i; k < j; k++) {
                    drop[k] = true;
                }
            }
            i = j;
        }
        return applyDrop(list, drop, true);
    }

    /** 碎章：标题像章节名且正文非空白字数不足上限 */
    private static boolean isTinyChapter(String text, Chapter chapter) {
        return RE_CHAPTER_LIKE.matcher(chapter.mTitle).find()
                && nonWsChars(text, chapter.mCharStart, chapter.mCharEnd) < TINY_MAX_CHARS;
    }

    /** 删书尾镜像目录章：标题是目录页且正文里成片的章节行，区间从上一章截掉 */
    private static List<Chapter> dropTailToc(String text, List<Chapter> list) {
        boolean[] drop = new boolean[list.size()];
        for (int i = Math.max(0, list.size() - TAIL_TOC_LAST_N); i < list.size(); i++) {
            Chapter chapter = list.get(i);
            if (!RE_TOC_TITLE.matcher(jsTrim(chapter.mTitle)).matches()) {
                continue;
            }
            if (countChapterLikeRows(text, chapter) >= TAIL_TOC_MIN_ROWS) {
                drop[i] = true;
            }
        }
        return applyDrop(list, drop, true);
    }

    /** 章内像章节标题的行数 */
    private static int countChapterLikeRows(String text, Chapter chapter) {
        int from = clampStart(text, chapter.mCharStart);
        int to = Math.max(from, Math.min(text.length(), chapter.mCharEnd));
        int rows = 0;
        for (String line : text.substring(from, to).split("\n")) {
            if (RE_CHAPTER_LIKE.matcher(line.trim()).find()) {
                rows++;
            }
        }
        return rows;
    }

    /** 删书首空章：首个像章节标题的章之前、正文为空的章并入上一章 */
    private static List<Chapter> dropFrontEmpty(String text, List<Chapter> list) {
        boolean[] drop = new boolean[list.size()];
        int limit = Math.min(list.size(), FRONT_SCAN_MAX);
        for (int i = 0; i < limit; i++) {
            Chapter chapter = list.get(i);
            if (RE_CHAPTER_LIKE.matcher(chapter.mTitle).find()) {
                break;
            }
            int body = nonWsChars(text, chapter.mCharStart, chapter.mCharEnd)
                    - nonWsChars(chapter.mTitle, 0, chapter.mTitle.length());
            if (body <= 0) {
                drop[i] = true;
            }
        }
        return applyDrop(list, drop, false);
    }

    /**
     * 按标记删章。
     *
     * @param list       章节表
     * @param drop       要删的章下标
     * @param isTruncate true 把被删章的区间从上一章截掉，false 并入上一章
     * @return 处理后的章节表
     */
    private static List<Chapter> applyDrop(List<Chapter> list, boolean[] drop, boolean isTruncate) {
        boolean isAny = false;
        for (boolean flag : drop) {
            if (flag) {
                isAny = true;
                break;
            }
        }
        if (!isAny) {
            return list;
        }
        List<Chapter> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Chapter chapter = list.get(i);
            if (!drop[i]) {
                out.add(chapter);
                continue;
            }
            if (out.isEmpty()) {
                continue;
            }
            Chapter prev = out.get(out.size() - 1);
            if (isTruncate) {
                if (chapter.mCharStart > prev.mCharStart && chapter.mCharStart < prev.mCharEnd) {
                    out.set(out.size() - 1, new Chapter(prev.mTitle, prev.mCharStart, chapter.mCharStart));
                }
            } else if (chapter.mCharEnd > prev.mCharEnd) {
                out.set(out.size() - 1, new Chapter(prev.mTitle, prev.mCharStart, chapter.mCharEnd));
            }
        }
        return out;
    }

    /** 给被吞进大章的番外补切章节：章长达到中位数 3 倍且像章节标题时，用行首规则找章内番外 */
    private static List<Chapter> splitExtras(String text, List<Chapter> list) {
        int count = list.size();
        if (count == 0) {
            return list;
        }
        int[] lens = new int[count];
        for (int i = 0; i < count; i++) {
            lens[i] = list.get(i).mCharEnd - list.get(i).mCharStart;
        }
        int[] sorted = lens.clone();
        Arrays.sort(sorted);
        int median = sorted[count / 2];
        boolean isAnyHuge = false;
        for (int len : lens) {
            if (len >= SPLIT_MIN_CHARS && len >= median * SPLIT_RATIO) {
                isAnyHuge = true;
                break;
            }
        }
        if (!isAnyHuge) {
            return list;
        }
        Set<String> titles = new HashSet<>();
        for (Chapter chapter : list) {
            titles.add(titleKey(chapter.mTitle));
        }
        List<Chapter> rules = TextParser.parse(text);
        List<Chapter> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Chapter chapter = list.get(i);
            boolean isHuge = lens[i] >= SPLIT_MIN_CHARS && lens[i] >= median * SPLIT_RATIO
                    && RE_CHAPTER_LIKE.matcher(chapter.mTitle).find()
                    && !RE_APPENDIX_TITLE.matcher(chapter.mTitle).find();
            List<Chapter> inner = isHuge ? extrasIn(text, chapter, rules, titles) : new ArrayList<>();
            if (inner.isEmpty()) {
                out.add(chapter);
                continue;
            }
            splitParent(text, chapter, inner, out);
        }
        return out;
    }

    /** 大章区间内、行首规则识别出的番外章；非番外、空壳、重名、正文过短的不算 */
    private static List<Chapter> extrasIn(String text, Chapter parent, List<Chapter> rules,
                                          Set<String> titles) {
        List<Chapter> inner = new ArrayList<>();
        for (Chapter rule : rules) {
            if (rule.mCharStart <= parent.mCharStart + 2 || rule.mCharStart >= parent.mCharEnd) {
                continue;
            }
            if (!RE_EXTRA_TITLE.matcher(rule.mTitle).find()
                    || ChapterBuilder.RE_STUB_TITLE.matcher(rule.mTitle).matches()
                    || titles.contains(titleKey(rule.mTitle))) {
                continue;
            }
            int end = Math.min(rule.mCharEnd, parent.mCharEnd);
            if (nonWsChars(text, rule.mCharStart, end) < EXTRA_MIN_BODY) {
                continue;
            }
            inner.add(new Chapter(rule.mTitle, rule.mCharStart, end));
        }
        return inner;
    }

    /** 按番外切分大章：父章前段 + 各番外 + 父章尾段（尾段过短时并回最后一个番外） */
    private static void splitParent(String text, Chapter parent, List<Chapter> inner, List<Chapter> out) {
        int cursor = parent.mCharStart;
        boolean isSplit = false;
        for (Chapter extra : inner) {
            if (cursor < extra.mCharStart) {
                String title = isSplit ? parent.mTitle + CONTINUE_SUFFIX : parent.mTitle;
                out.add(new Chapter(title, cursor, extra.mCharStart));
                isSplit = true;
            }
            out.add(extra);
            cursor = extra.mCharEnd;
        }
        if (cursor >= parent.mCharEnd) {
            return;
        }
        if (nonWsChars(text, cursor, parent.mCharEnd) < EXTRA_MIN_BODY) {
            Chapter last = out.get(out.size() - 1);
            out.set(out.size() - 1, new Chapter(last.mTitle, last.mCharStart, parent.mCharEnd));
            return;
        }
        out.add(new Chapter(parent.mTitle + CONTINUE_SUFFIX, cursor, parent.mCharEnd));
    }

    /** 非空白字符数 */
    private static int nonWsChars(String text, int from, int to) {
        int count = 0;
        int start = Math.max(0, Math.min(from, text.length()));
        int end = Math.max(start, Math.min(to, text.length()));
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c != ' ' && c != '\n' && c != '\t' && c != '\u3000' && c != '\u00a0'
                    && c != '\r' && c != '\uFEFF') {
                count++;
            }
        }
        return count;
    }

    /** 标题比对键：去空白 */
    private static String titleKey(String title) {
        return ChapterBuilder.RE_STRIP_ALL_SPACE.matcher(title == null ? "" : title).replaceAll("");
    }

    /** 章节起点钳到全文范围 */
    private static int clampStart(String text, int start) {
        return Math.max(0, Math.min(start, text.length()));
    }

    private static String jsTrim(String text) {
        return TextParser.jsTrim(text);
    }
}

package com.dudu.reader.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 章节表解析与落盘：导入的书用落盘章节表，老书按正文重建，
 * 章节表变化时按全文字符偏移迁移进度、书签、手动注音与错别字修订。
 *
 * @author AI-Generated
 */
public final class ChapterResolver {

    /** 旧章节表章数少于这个数、且重解析后明显更多时，按新规则重建（v1.8.9 的兜底规则） */
    private static final int SPARSE_STORED_MAX = 12;
    /** 重解析后至少多出这么多章才替换旧表 */
    private static final int REBUILD_MIN_GAIN = 4;

    private ChapterResolver() {
    }

    /**
     * 阅读页取章节表。
     *
     * @param books  书架服务
     * @param bookId 书籍 id
     * @param text   全书正文
     * @return 阅读页用章节表，书首有目录页时首章为「卷首目录」
     */
    public static List<Chapter> forReader(BookService books, String bookId, String text) {
        List<Chapter> stored = books.readChapters(bookId);
        List<Chapter> old;
        List<Chapter> base;
        if (stored.isEmpty()) {
            old = TextParser.parse(text);
            base = ChapterBuilder.buildForReader(text, null);
        } else {
            old = stored;
            base = ChapterRefiner.refine(text, stored);
            List<Chapter> rebuilt = rebuildIfSparse(text, stored);
            if (rebuilt != null) {
                base = rebuilt;
            }
        }
        List<Chapter> next = ChapterBuilder.withFrontToc(text, base);
        if (stored.isEmpty() || !sameTable(old, next)) {
            swap(books, bookId, old, next);
        }
        syncChapterCount(books, bookId, next.size());
        return next;
    }

    /** 章数变了回写 books.json，书架下次刷新显示新章数 */
    private static void syncChapterCount(BookService books, String bookId, int count) {
        BookService.Book book = books.getBook(bookId);
        if (book == null || book.mChapterCount == count) {
            return;
        }
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("chapterCount", count);
        books.updateBook(bookId, patch);
    }

    /**
     * 旧章节表明显稀疏（章数 ≤ SPARSE_STORED_MAX，就是当年只切出个位数章的老表）时，
     * 用当前规则重解析一次；重解析章数明显更多（多出 ≥ REBUILD_MIN_GAIN 章）才替换。
     *
     * <p>这是给 v1.8.9 三条兜底规则（纯文字小标题 / 书名前缀卷 / BOM 回界）用的：
     * 老书落盘的是旧规则的章节表，不重建就永远看不到修好的目录。
     *
     * @return 重解析后的章节表；不需要或没明显变多时返回 null
     */
    private static List<Chapter> rebuildIfSparse(String text, List<Chapter> stored) {
        if (stored == null || stored.size() > SPARSE_STORED_MAX) {
            return null;
        }
        List<Chapter> fresh = ChapterBuilder.buildForReader(text, null);
        if (fresh.size() < stored.size() + REBUILD_MIN_GAIN) {
            return null;
        }
        return fresh;
    }

    /**
     * 导入完成写入章节表，旧表存在时迁移进度与标注。
     *
     * @param books  书架服务
     * @param bookId 书籍 id
     * @param text   全书正文
     * @param base   导入时解析出的章节表
     * @return 阅读页用章节表
     */
    public static List<Chapter> onImported(BookService books, String bookId, String text,
                                           List<Chapter> base) {
        List<Chapter> old = books.readChapters(bookId);
        List<Chapter> next = ChapterBuilder.withFrontToc(text, base);
        swap(books, bookId, old, next);
        return next;
    }

    /** 写新章节表，并把旧表下的进度与标注迁移到新表 */
    private static void swap(BookService books, String bookId, List<Chapter> old, List<Chapter> next) {
        books.saveChapters(bookId, next);
        ChapterRemap remap = ChapterRemap.of(old, next);
        if (remap == null) {
            return;
        }
        books.remapPositions(bookId, remap);
        new BookmarkService(books.rootDir().getAbsolutePath()).remap(bookId, remap);
    }

    /** 两张章节表是否逐章一致 */
    private static boolean sameTable(List<Chapter> a, List<Chapter> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            Chapter x = a.get(i);
            Chapter y = b.get(i);
            if (!x.mTitle.equals(y.mTitle) || x.mCharStart != y.mCharStart || x.mCharEnd != y.mCharEnd) {
                return false;
            }
        }
        return true;
    }
}

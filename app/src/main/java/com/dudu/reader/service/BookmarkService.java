package com.dudu.reader.service;

import com.dudu.reader.util.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 书签：按书分组，定位用「章节下标 + 章内字符偏移」，换字号后仍然有效。
 * 同一位置只保留一个书签，存 bookmark_&lt;bookId&gt;.json。
 *
 * @author AI-Generated
 */
public class BookmarkService {

    /** 一条书签 */
    public static class Bookmark {
        public String mId;
        public int mChapterIndex;
        public int mCharOffset;
        public double mPercent;
        public String mChapterTitle = "";
        public String mExcerpt = "";
        public long mCreatedAt;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", mId);
            map.put("chapterIndex", mChapterIndex);
            map.put("charOffset", mCharOffset);
            map.put("percent", mPercent);
            map.put("chapterTitle", mChapterTitle);
            map.put("excerpt", mExcerpt);
            map.put("createdAt", mCreatedAt);
            return map;
        }

        public static Bookmark fromMap(Map<String, Object> map) {
            Bookmark bookmark = new Bookmark();
            bookmark.mId = Json.str(map.get("id"));
            bookmark.mChapterIndex = (int) Json.num(map.get("chapterIndex"));
            bookmark.mCharOffset = (int) Json.num(map.get("charOffset"));
            bookmark.mPercent = Json.dbl(map.get("percent"));
            bookmark.mChapterTitle = Json.str(map.get("chapterTitle"));
            bookmark.mExcerpt = Json.str(map.get("excerpt"));
            bookmark.mCreatedAt = Json.num(map.get("createdAt"));
            return bookmark;
        }

        /** 是否与另一位置重合 */
        public boolean isAt(int chapterIndex, int charOffset) {
            return mChapterIndex == chapterIndex && mCharOffset == charOffset;
        }
    }

    private static final int EXCERPT_MAX = 40;

    private final Path mRoot;

    public BookmarkService(String rootDir) {
        mRoot = Paths.get(rootDir);
    }

    private Path fileOf(String bookId) {
        return mRoot.resolve("bookmark_" + bookId + ".json");
    }

    private List<Bookmark> read(String bookId) {
        List<Bookmark> out = new ArrayList<>();
        Path path = fileOf(bookId);
        try {
            if (!Files.exists(path)) {
                return out;
            }
            Object parsed = Json.parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
            for (Object item : Json.asList(parsed)) {
                out.add(Bookmark.fromMap(Json.asMap(item)));
            }
        } catch (IOException ignored) {
            // 书签文件损坏时按无书签处理，不影响阅读
        }
        return out;
    }

    private void write(String bookId, List<Bookmark> list) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Bookmark bookmark : list) {
            rows.add(bookmark.toMap());
        }
        try {
            Files.createDirectories(mRoot);
            Files.write(fileOf(bookId), Json.stringify(rows).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("书签写入失败", e);
        }
    }

    /** 某书的书签，最近添加的在前 */
    public List<Bookmark> list(String bookId) {
        List<Bookmark> list = read(bookId);
        list.sort((a, b) -> Long.compare(b.mCreatedAt, a.mCreatedAt));
        return list;
    }

    public int countOf(String bookId) {
        return read(bookId).size();
    }

    /** 当前位置是否已有书签 */
    public boolean hasAt(String bookId, int chapterIndex, int charOffset) {
        for (Bookmark bookmark : read(bookId)) {
            if (bookmark.isAt(chapterIndex, charOffset)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 添加书签；同一位置已存在时返回 false。
     *
     * @param excerpt 书签摘要，按空白折叠后截断
     */
    public boolean add(String bookId, int chapterIndex, int charOffset, double percent,
                       String chapterTitle, String excerpt) {
        if (hasAt(bookId, chapterIndex, charOffset)) {
            return false;
        }
        List<Bookmark> list = read(bookId);
        Bookmark bookmark = new Bookmark();
        bookmark.mId = "bm_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
        bookmark.mChapterIndex = chapterIndex;
        bookmark.mCharOffset = charOffset;
        bookmark.mPercent = percent;
        bookmark.mChapterTitle = chapterTitle == null ? "" : chapterTitle;
        bookmark.mExcerpt = normalizeExcerpt(excerpt);
        bookmark.mCreatedAt = System.currentTimeMillis();
        list.add(bookmark);
        write(bookId, list);
        return true;
    }

    private static String normalizeExcerpt(String excerpt) {
        if (excerpt == null) {
            return "";
        }
        String one = excerpt.replaceAll("\\s+", " ").trim();
        return one.length() > EXCERPT_MAX ? one.substring(0, EXCERPT_MAX) : one;
    }

    /** 删除指定书签 */
    public void remove(String bookId, String bookmarkId) {
        List<Bookmark> list = read(bookId);
        List<Bookmark> next = new ArrayList<>();
        for (Bookmark bookmark : list) {
            if (!bookmark.mId.equals(bookmarkId)) {
                next.add(bookmark);
            }
        }
        write(bookId, next);
    }

    /** 删除指定位置的书签 */
    public void removeAt(String bookId, int chapterIndex, int charOffset) {
        List<Bookmark> list = read(bookId);
        List<Bookmark> next = new ArrayList<>();
        for (Bookmark bookmark : list) {
            if (!bookmark.isAt(chapterIndex, charOffset)) {
                next.add(bookmark);
            }
        }
        write(bookId, next);
    }

    /** 删书时清掉整组书签 */
    public void removeBookOf(String bookId) {
        try {
            Files.deleteIfExists(fileOf(bookId));
        } catch (IOException ignored) {
            // 残留文件不影响书架，下次删书会再尝试
        }
    }

    /** 章节表变化后按迁移器换算书签位置，迁移后重合的书签只留一条 */
    public void remap(String bookId, ChapterRemap remap) {
        if (remap == null) {
            return;
        }
        List<Bookmark> list = read(bookId);
        if (list.isEmpty()) {
            return;
        }
        List<Bookmark> next = new ArrayList<>();
        boolean changed = false;
        for (Bookmark bookmark : list) {
            int[] pos = remap.map(bookmark.mChapterIndex, bookmark.mCharOffset);
            if (pos == null) {
                changed = true;
                continue;
            }
            if (pos[0] != bookmark.mChapterIndex || pos[1] != bookmark.mCharOffset) {
                bookmark.mChapterIndex = pos[0];
                bookmark.mCharOffset = pos[1];
                changed = true;
            }
            boolean isDup = false;
            for (Bookmark kept : next) {
                if (kept.isAt(bookmark.mChapterIndex, bookmark.mCharOffset)) {
                    isDup = true;
                    break;
                }
            }
            if (isDup) {
                changed = true;
                continue;
            }
            next.add(bookmark);
        }
        if (changed) {
            write(bookId, next);
        }
    }
}

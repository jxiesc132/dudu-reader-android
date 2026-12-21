package com.dudu.reader.service;

import java.util.List;

/**
 * 章节表变化后的定位迁移：把「章节下标 + 章内偏移」按全文字符偏移换算到新章节表。
 *
 * @author AI-Generated
 */
public final class ChapterRemap {

    private final List<Chapter> mOld;
    private final List<Chapter> mNew;

    private ChapterRemap(List<Chapter> oldChapters, List<Chapter> newChapters) {
        mOld = oldChapters;
        mNew = newChapters;
    }

    /**
     * 旧表到新表的迁移器。
     *
     * @param oldChapters 旧章节表，按 charStart 升序
     * @param newChapters 新章节表，按 charStart 升序
     * @return 任一为空时返回 null
     */
    public static ChapterRemap of(List<Chapter> oldChapters, List<Chapter> newChapters) {
        if (oldChapters == null || oldChapters.isEmpty()) {
            return null;
        }
        if (newChapters == null || newChapters.isEmpty()) {
            return null;
        }
        return new ChapterRemap(oldChapters, newChapters);
    }

    /**
     * 把旧位置换算成新位置。
     *
     * @param chapterIndex 旧章节下标
     * @param charOffset   旧章内字符偏移
     * @return 新「章节下标 + 章内偏移」，旧下标越界返回 null
     */
    public int[] map(int chapterIndex, int charOffset) {
        if (chapterIndex < 0 || chapterIndex >= mOld.size()) {
            return null;
        }
        Chapter old = mOld.get(chapterIndex);
        int len = Math.max(0, old.mCharEnd - old.mCharStart);
        int offset = Math.min(Math.max(0, charOffset), len);
        return locate(old.mCharStart + offset);
    }

    /**
     * 换算「章节下标:章内偏移」键。
     *
     * @param key 旧键
     * @return 新键，格式不对或旧下标越界返回 null
     */
    public String mapKey(String key) {
        if (key == null) {
            return null;
        }
        int sep = key.indexOf(':');
        if (sep <= 0 || sep >= key.length() - 1) {
            return null;
        }
        int chapterIndex;
        int charOffset;
        try {
            chapterIndex = Integer.parseInt(key.substring(0, sep));
            charOffset = Integer.parseInt(key.substring(sep + 1));
        } catch (NumberFormatException e) {
            return null;
        }
        int[] pos = map(chapterIndex, charOffset);
        return pos == null ? null : pos[0] + ":" + pos[1];
    }

    /** 按全文字符偏移找新表里的章与章内偏移 */
    private int[] locate(int global) {
        if (global < mNew.get(0).mCharStart) {
            return new int[]{0, 0};
        }
        int lo = 0;
        int hi = mNew.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (mNew.get(mid).mCharStart <= global) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        int index = lo - 1;
        Chapter chapter = mNew.get(index);
        int len = Math.max(0, chapter.mCharEnd - chapter.mCharStart);
        int offset = Math.min(Math.max(0, global - chapter.mCharStart), len);
        return new int[]{index, offset};
    }
}

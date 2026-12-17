package com.dudu.reader.tts;

import com.dudu.reader.service.Chapter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 朗读游标：从某一章的某个偏移起逐章产出待读文本，供合成线程连续取用。
 * 每段带章下标、章内起始偏移与段内相对偏移的读音覆盖，读完返回 null。
 *
 * @author AI-Generated
 */
public final class SpeechCursor {

    /** 读音覆盖加载器：按章下标取「章内偏移到拼音」的映射 */
    public interface ManualLoader {
        Map<Integer, String> load(int chapterIndex);
    }

    /** 一段待合成文本：本章从 mStart 起的剩余部分 */
    public static final class Segment {
        public final int mChapterIndex;
        public final int mStart;
        public final String mText;
        /** 段内偏移到拼音的映射 */
        public final Map<Integer, String> mManual;

        public Segment(int chapterIndex, int start, String text, Map<Integer, String> manual) {
            mChapterIndex = chapterIndex;
            mStart = start;
            mText = text;
            mManual = manual;
        }
    }

    private final String mFullText;
    private final List<Chapter> mChapters;
    private final ManualLoader mLoader;
    private int mChapterIndex;
    private int mCharOffset;

    public SpeechCursor(String fullText, List<Chapter> chapters, int chapterIndex, int charOffset,
                        ManualLoader loader) {
        mFullText = fullText == null ? "" : fullText;
        mChapters = chapters;
        mLoader = loader;
        mChapterIndex = chapterIndex;
        mCharOffset = charOffset;
    }

    /** 取下一章待读文本，全书读完返回 null */
    public Segment next() {
        if (mChapters == null) {
            return null;
        }
        while (mChapterIndex < mChapters.size()) {
            Chapter chapter = mChapters.get(mChapterIndex);
            int start = Math.min(chapter.mCharStart, mFullText.length());
            int end = Math.min(chapter.mCharEnd, mFullText.length());
            int offset = Math.min(Math.max(0, mCharOffset), Math.max(0, end - start));
            int from = start + offset;
            int index = mChapterIndex;
            mChapterIndex++;
            mCharOffset = 0;
            if (from >= end) {
                continue;
            }
            String text = mFullText.substring(from, end);
            return new Segment(index, offset, text, loadManual(index, offset));
        }
        return null;
    }

    /** 取本章读音覆盖并换算成段内偏移 */
    private Map<Integer, String> loadManual(int chapterIndex, int offset) {
        if (mLoader == null) {
            return null;
        }
        Map<Integer, String> all = mLoader.load(chapterIndex);
        if (all == null || all.isEmpty()) {
            return null;
        }
        Map<Integer, String> out = new HashMap<>();
        for (Map.Entry<Integer, String> entry : all.entrySet()) {
            if (entry.getKey() >= offset) {
                out.put(entry.getKey() - offset, entry.getValue());
            }
        }
        return out.isEmpty() ? null : out;
    }
}

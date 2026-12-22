package com.dudu.reader.tts;

import java.util.ArrayDeque;

/**
 * 朗读高亮进度：记录每句的章内区间、音频时长与开始播放时刻，换算某一时刻应高亮的字符区间。
 *
 * @author AI-Generated
 */
public final class SpeechHighlight {

    /** 某一时刻的高亮结果：章下标、句首偏移与当前读到的位置 */
    public static final class Mark {
        public final int mChapterIndex;
        public final int mStart;
        public final int mPos;
        public final int mEnd;

        Mark(int chapterIndex, int start, int pos, int end) {
            mChapterIndex = chapterIndex;
            mStart = start;
            mPos = pos;
            mEnd = end;
        }

        /** 当前要画高亮的区间终点：包含正在读的那个字，不超过句尾 */
        public int highlightEnd() {
            return Math.min(mPos + 1, mEnd);
        }
    }

    /** 一句的朗读区间与开始播放时刻 */
    private static final class Span {
        final int mChapterIndex;
        final int mStart;
        final int mEnd;
        final int mDurationMs;
        final long mStartAtMs;

        Span(int chapterIndex, int start, int end, int durationMs, long startAtMs) {
            mChapterIndex = chapterIndex;
            mStart = start;
            mEnd = end;
            mDurationMs = durationMs;
            mStartAtMs = startAtMs;
        }
    }

    /** 最多保留几句，够覆盖当前句与播放缓冲里排队的句子 */
    private static final int MAX_SPANS = 8;

    private final ArrayDeque<Span> mSpans = new ArrayDeque<>();

    /** 清空全部句子 */
    public void clear() {
        mSpans.clear();
    }

    /**
     * 加入一句。
     *
     * @param chapterIndex 章下标
     * @param start        句首章内偏移
     * @param end          句尾章内偏移（不含）
     * @param durationMs   该句音频时长
     * @param startAtMs    该句开始播放的时刻
     */
    public void add(int chapterIndex, int start, int end, int durationMs, long startAtMs) {
        mSpans.addLast(new Span(chapterIndex, start, end, durationMs, startAtMs));
        while (mSpans.size() > MAX_SPANS) {
            mSpans.pollFirst();
        }
    }

    /**
     * 取某一时刻应高亮的区间。
     *
     * @param nowMs 当前时刻，与 {@link #add} 同一时钟
     * @return 高亮结果；还没开始读或没有句子时返回 null
     */
    public Mark markAt(long nowMs) {
        Span current = null;
        for (Span span : mSpans) {
            if (span.mStartAtMs <= nowMs
                    && (current == null || span.mStartAtMs >= current.mStartAtMs)) {
                current = span;
            }
        }
        if (current == null) {
            return null;
        }
        int elapsed = (int) Math.min(Integer.MAX_VALUE, nowMs - current.mStartAtMs);
        int pos = progressAt(current.mStart, current.mEnd, current.mDurationMs, elapsed);
        return new Mark(current.mChapterIndex, current.mStart, pos, current.mEnd);
    }

    /**
     * 按已读时长把句内区间换算成已读到的位置。
     *
     * @param start      句首章内偏移
     * @param end        句尾章内偏移（不含）
     * @param durationMs 该句音频时长
     * @param elapsedMs  句子开始播放后经过的毫秒数
     * @return 已读到的章内偏移，范围 [start, end]
     */
    public static int progressAt(int start, int end, int durationMs, int elapsedMs) {
        if (end <= start) {
            return end;
        }
        if (durationMs <= 0 || elapsedMs <= 0) {
            return start;
        }
        if (elapsedMs >= durationMs) {
            return end;
        }
        return start + (int) ((long) (end - start) * elapsedMs / durationMs);
    }
}

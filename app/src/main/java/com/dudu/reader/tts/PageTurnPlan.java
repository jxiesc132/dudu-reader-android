package com.dudu.reader.tts;

import com.dudu.reader.service.LayoutEngine;

import java.util.ArrayList;
import java.util.List;

/**
 * 朗读自动翻页计划：按句子的字符区间与音频时长，算出朗读过程中何时翻到哪一页。
 *
 * @author AI-Generated
 */
public final class PageTurnPlan {

    /** 一次自动翻页：句子开始后 mDelayMs 毫秒翻到 mPageIndex */
    public static final class Turn {
        public final int mDelayMs;
        public final int mPageIndex;

        Turn(int delayMs, int pageIndex) {
            mDelayMs = delayMs;
            mPageIndex = pageIndex;
        }

        @Override
        public String toString() {
            return mDelayMs + "ms->p" + mPageIndex;
        }
    }

    private PageTurnPlan() {
    }

    /**
     * 计算一句朗读期间的翻页计划。
     *
     * @param pages      当前章节的分页
     * @param from       句子起始的章内偏移
     * @param to         句子结束的章内偏移（不含）
     * @param durationMs 该句音频时长
     * @param leadMs     音频缓冲提前量，播放线程已写入但还没播到的时间
     * @return 按延迟升序的翻页计划，第一项为句子起始所在页
     */
    public static List<Turn> plan(List<LayoutEngine.Page> pages, int from, int to,
                                  int durationMs, int leadMs) {
        List<Turn> out = new ArrayList<>();
        if (pages == null || pages.isEmpty()) {
            return out;
        }
        int lead = Math.max(0, leadMs);
        int startPage = LayoutEngine.pageIndexOf(pages, from);
        out.add(new Turn(lead, startPage));
        int span = to - from;
        if (span <= 0 || durationMs <= 0) {
            return out;
        }
        for (int p = startPage; p < pages.size() - 1; p++) {
            int boundary = pages.get(p).mEnd;
            if (boundary >= to) {
                break;
            }
            if (boundary <= from) {
                continue;
            }
            int delay = lead + (int) ((long) durationMs * (boundary - from) / span);
            out.add(new Turn(delay, p + 1));
        }
        return out;
    }
}

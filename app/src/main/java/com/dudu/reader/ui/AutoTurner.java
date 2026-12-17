package com.dudu.reader.ui;

import android.os.Handler;
import android.os.Looper;

import com.dudu.reader.service.LayoutEngine;
import com.dudu.reader.tts.PageTurnPlan;

import java.util.ArrayList;
import java.util.List;

/**
 * 朗读自动翻页：按播放线程报来的句子位置与时长，定时把阅读页翻到正在念的那一页。
 * 句内跨页时在句中翻；翻页动画未结束时稍后重试。
 *
 * @author AI-Generated
 */
public class AutoTurner {

    /** 翻页回调 */
    public interface Host {
        /** 取某章的分页，可能触发计算 */
        List<LayoutEngine.Page> pagesOf(int chapterIndex);

        /** 显示某章某偏移所在页 */
        void showOffset(int chapterIndex, int offset);

        /** 翻页动画是否进行中 */
        boolean isTurning();
    }

    /** 翻页比音频到达页边界提前的毫秒数 */
    private static final int TURN_EARLY_MS = 300;
    /** 翻页动画未结束时的重试间隔 */
    private static final int RETRY_MS = 80;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Host mHost;
    private final List<Runnable> mTasks = new ArrayList<>();
    private int mGen = 0;

    public AutoTurner(Host host) {
        mHost = host;
    }

    /** 一句开始播放：按句内跨页位置排定翻页时间 */
    public void onSentenceAt(int chapterIndex, int start, int end, int durationMs, int leadMs) {
        List<LayoutEngine.Page> pages = mHost.pagesOf(chapterIndex);
        if (pages == null || pages.isEmpty()) {
            return;
        }
        int gen = mGen;
        List<PageTurnPlan.Turn> turns = PageTurnPlan.plan(pages, start, end, durationMs, leadMs);
        for (PageTurnPlan.Turn turn : turns) {
            int pageStart = pages.get(turn.mPageIndex).mStart;
            post(gen, Math.max(0, turn.mDelayMs - TURN_EARLY_MS), chapterIndex, pageStart);
        }
    }

    /** 停止朗读：撤掉还没执行的翻页 */
    public void cancel() {
        mGen++;
        for (Runnable task : mTasks) {
            mHandler.removeCallbacks(task);
        }
        mTasks.clear();
    }

    private void post(int gen, int delayMs, int chapterIndex, int offset) {
        Runnable task = new Runnable() {
            @Override
            public void run() {
                mTasks.remove(this);
                if (gen != mGen) {
                    return;
                }
                if (mHost.isTurning()) {
                    post(gen, RETRY_MS, chapterIndex, offset);
                    return;
                }
                mHost.showOffset(chapterIndex, offset);
            }
        };
        mTasks.add(task);
        mHandler.postDelayed(task, delayMs);
    }
}

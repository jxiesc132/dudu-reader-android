package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.List;

/**
 * 生字本复习抽卡：一轮内按未学会队列逐张过，认识了标记学会并累计复习次数，再练一次只累计复习次数。
 *
 * @author AI-Generated
 */
public class VocabReview {

    private final VocabService mVocab;
    private final List<VocabService.Entry> mQueue;
    private int mPos;
    private int mLearnedCount;

    public VocabReview(VocabService vocab) {
        mVocab = vocab;
        mQueue = new ArrayList<>(vocab.reviewQueue());
    }

    /** 本轮卡片总数 */
    public int total() {
        return mQueue.size();
    }

    /** 当前卡片下标（从 0 起），已结束返回总数 */
    public int position() {
        return mPos;
    }

    /** 本轮是否已走完 */
    public boolean isDone() {
        return mPos >= mQueue.size();
    }

    /** 当前卡片，已结束返回 null */
    public VocabService.Entry current() {
        return isDone() ? null : mQueue.get(mPos);
    }

    /** 本轮已认识的字数 */
    public int learnedCount() {
        return mLearnedCount;
    }

    /** 认识了：标记学会、记一次复习，进入下一张 */
    public void markLearned() {
        VocabService.Entry entry = current();
        if (entry == null) {
            return;
        }
        if (!entry.mChar.isEmpty()) {
            char ch = entry.mChar.charAt(0);
            mVocab.setLearned(ch, true);
            mVocab.review(ch);
            mLearnedCount++;
        }
        mPos++;
    }

    /** 再练一次：记一次复习，进入下一张 */
    public void practiceAgain() {
        VocabService.Entry entry = current();
        if (entry == null) {
            return;
        }
        if (!entry.mChar.isEmpty()) {
            mVocab.review(entry.mChar.charAt(0));
        }
        mPos++;
    }
}

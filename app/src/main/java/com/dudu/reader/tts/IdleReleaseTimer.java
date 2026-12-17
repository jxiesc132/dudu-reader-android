package com.dudu.reader.tts;

/**
 * 空闲回收计时器：预约一次延迟动作，期间可撤销。
 * 反复预约只保留最后一次，避免多个回收任务叠加。
 * 调度器从外部注入，Android 侧用 Handler，校验时用假实现。
 *
 * @author AI-Generated
 */
public class IdleReleaseTimer {

    /** 调度器，把「延迟执行」与「撤销」抽出来，便于脱离 Android 校验 */
    public interface Scheduler {
        /**
         * 延迟执行。
         *
         * @return 可交给 {@link #removeCallbacks} 撤销的凭据
         */
        Object postDelayed(Runnable task, long delayMs);

        /** 撤销一个已投递的任务 */
        void removeCallbacks(Object token);
    }

    private final Scheduler mScheduler;
    private final long mDelayMs;
    private final Runnable mOnFire;
    private Object mToken;

    public IdleReleaseTimer(Scheduler scheduler, long delayMs, Runnable onFire) {
        mScheduler = scheduler;
        mDelayMs = delayMs;
        mOnFire = onFire;
    }

    /** 预约一次延迟动作；已有预约会先撤销 */
    public synchronized void schedule() {
        cancel();
        mToken = mScheduler.postDelayed(this::fire, mDelayMs);
    }

    /** 撤销预约，撤销后不会触发 */
    public synchronized void cancel() {
        if (mToken != null) {
            mScheduler.removeCallbacks(mToken);
            mToken = null;
        }
    }

    /** 是否有待执行的预约 */
    public synchronized boolean isPending() {
        return mToken != null;
    }

    private void fire() {
        synchronized (this) {
            // 已经触发就清掉凭据，之后 cancel 不会误删别人的任务
            mToken = null;
        }
        mOnFire.run();
    }
}

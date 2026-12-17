import com.dudu.reader.tts.IdleReleaseTimer;
import com.dudu.reader.tts.PrepareGate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * 朗读侧的并发与计时校验：PrepareGate 的装载互斥、IdleReleaseTimer 的延迟回收。
 * 都是「预装载 / 朗读请求 / 切后台回收」这几条路径的核心时序，纯 JDK 可测。
 */
public class TtsControllerCheck {

    private static int pass = 0;
    private static int fail = 0;

    private static void ok(String name, boolean cond, String detail) {
        if (cond) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL " + name + (detail.isEmpty() ? "" : " | " + detail));
        }
    }

    public static void main(String[] args) throws Exception {
        checkMutualExclusion();
        checkErrorPropagation();
        checkAwaitIdle();
        checkIdleTimerScheduleAndCancel();
        checkIdleTimerRepeatKeepsLast();
        checkIdleTimerRealClock();
        System.out.println("===== 朗读并发 通过 " + pass + " / 失败 " + fail + " =====");
        if (fail > 0) {
            System.exit(1);
        }
    }

    /** 多个线程抢闸门，同一时刻只允许一个在临界区 */
    private static void checkMutualExclusion() throws Exception {
        PrepareGate gate = new PrepareGate();
        AtomicInteger active = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            final String name = "T" + i;
            new Thread(() -> {
                try {
                    start.await();
                    if (!gate.acquire()) {
                        return;
                    }
                    try {
                        int now = active.incrementAndGet();
                        peak.updateAndGet(prev -> Math.max(prev, now));
                        order.add("in-" + name);
                        Thread.sleep(80);
                        order.add("out-" + name);
                    } finally {
                        active.decrementAndGet();
                        gate.finish(null);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }, name).start();
        }
        start.countDown();
        boolean isAllDone = done.await(10, TimeUnit.SECONDS);

        ok("四个请求全部结束", isAllDone, String.valueOf(done.getCount()));
        ok("临界区不重叠", peak.get() == 1, "峰值并发 " + peak.get());
        ok("闸门最终空闲", !gate.isBusy(), "仍占用");
        // 进出必须成对，不允许有进无出
        int inCount = 0;
        int outCount = 0;
        for (String item : order) {
            if (item.startsWith("in-")) {
                inCount++;
            } else {
                outCount++;
            }
        }
        ok("进出成对", inCount == threads && outCount == threads, "进 " + inCount + " 出 " + outCount);
    }

    /** 失败原因要传给后来者，不能把失败当成成功 */
    private static void checkErrorPropagation() {
        PrepareGate gate = new PrepareGate();
        ok("初始无错误", gate.lastError() == null, String.valueOf(gate.lastError()));

        gate.acquire();
        gate.finish("模型下载失败：网络不可达");
        ok("失败原因可读", "模型下载失败：网络不可达".equals(gate.lastError()), gate.lastError());

        // 下一次成功要把旧错误清掉，否则后来者会拿到过期错误
        gate.acquire();
        ok("重新占位后错误已清", gate.lastError() == null, String.valueOf(gate.lastError()));
        gate.finish(null);
        ok("成功后无错误", gate.lastError() == null, String.valueOf(gate.lastError()));
    }

    /** awaitIdle 要一直等到闸门放开 */
    private static void checkAwaitIdle() throws Exception {
        PrepareGate gate = new PrepareGate();
        gate.acquire();
        CountDownLatch released = new CountDownLatch(1);
        CountDownLatch woke = new CountDownLatch(1);
        AtomicInteger sawBusy = new AtomicInteger(-1);

        new Thread(() -> {
            try {
                Thread.sleep(60);
                sawBusy.set(gate.isBusy() ? 1 : 0);
                gate.finish(null);
                released.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "releaser").start();

        new Thread(() -> {
            try {
                gate.awaitIdle();
                woke.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "waiter").start();

        boolean isWoke = woke.await(5, TimeUnit.SECONDS);
        released.await(5, TimeUnit.SECONDS);
        ok("等待者被唤醒", isWoke, "未唤醒");
        ok("唤醒前闸门确实被占用", sawBusy.get() == 1, "状态 " + sawBusy.get());
        ok("唤醒后闸门空闲", !gate.isBusy(), "仍占用");
    }

    /** 假调度器：投递只记账，由用例决定何时触发，便于验证撤销 */
    private static final class FakeScheduler implements IdleReleaseTimer.Scheduler {

        private final List<Runnable> mPending = new ArrayList<>();
        private final List<Runnable> mPosted = new ArrayList<>();
        private int mRemoved;

        @Override
        public synchronized Object postDelayed(Runnable task, long delayMs) {
            mPending.add(task);
            mPosted.add(task);
            return task;
        }

        @Override
        public synchronized void removeCallbacks(Object token) {
            if (mPending.remove((Runnable) token)) {
                mRemoved++;
            }
        }

        synchronized int pendingCount() {
            return mPending.size();
        }

        synchronized int postedCount() {
            return mPosted.size();
        }

        synchronized int removedCount() {
            return mRemoved;
        }

        /** 模拟超时到达：把当前待执行的都跑掉 */
        void fireAll() {
            List<Runnable> copy;
            synchronized (this) {
                copy = new ArrayList<>(mPending);
                mPending.clear();
            }
            for (Runnable task : copy) {
                task.run();
            }
        }
    }

    /** 预约后撤销，就不该再触发 */
    private static void checkIdleTimerScheduleAndCancel() {
        FakeScheduler scheduler = new FakeScheduler();
        AtomicInteger fired = new AtomicInteger();
        IdleReleaseTimer timer = new IdleReleaseTimer(scheduler, 30000, fired::incrementAndGet);

        ok("初始无预约", !timer.isPending(), "已有预约");

        timer.schedule();
        ok("预约后处于待执行", timer.isPending(), "未记录预约");
        ok("投递一次任务", scheduler.postedCount() == 1, "投递 " + scheduler.postedCount());

        timer.cancel();
        ok("撤销后不再待执行", !timer.isPending(), "仍有预约");
        ok("撤销确实移除任务", scheduler.removedCount() == 1, "移除 " + scheduler.removedCount());
        ok("撤销后调度器无残留", scheduler.pendingCount() == 0, "残留 " + scheduler.pendingCount());

        scheduler.fireAll();
        ok("撤销后不会触发回收", fired.get() == 0, "触发 " + fired.get());
    }

    /** 反复预约只保留最后一次，触发后状态要复位 */
    private static void checkIdleTimerRepeatKeepsLast() {
        FakeScheduler scheduler = new FakeScheduler();
        AtomicInteger fired = new AtomicInteger();
        IdleReleaseTimer timer = new IdleReleaseTimer(scheduler, 30000, fired::incrementAndGet);

        timer.schedule();
        timer.schedule();
        timer.schedule();
        ok("投递三次", scheduler.postedCount() == 3, "投递 " + scheduler.postedCount());
        ok("只留最后一次待执行", scheduler.pendingCount() == 1, "待执行 " + scheduler.pendingCount());
        ok("前两次被撤销", scheduler.removedCount() == 2, "撤销 " + scheduler.removedCount());

        scheduler.fireAll();
        ok("只回收一次", fired.get() == 1, "触发 " + fired.get());
        ok("触发后预约已清空", !timer.isPending(), "仍标记待执行");

        // 触发后再 cancel 不该动别人的任务，也不该抛异常
        timer.cancel();
        ok("触发后撤销无副作用", scheduler.removedCount() == 2, "撤销 " + scheduler.removedCount());
    }

    /** 用真实定时器跑一遍：到点会回收，撤销后不再回收 */
    private static void checkIdleTimerRealClock() throws Exception {
        ScheduledExecutorService pool = Executors.newSingleThreadScheduledExecutor();
        try {
            AtomicInteger fired = new AtomicInteger();
            IdleReleaseTimer timer = new IdleReleaseTimer(new IdleReleaseTimer.Scheduler() {
                @Override
                public Object postDelayed(Runnable task, long delayMs) {
                    return pool.schedule(task, delayMs, TimeUnit.MILLISECONDS);
                }

                @Override
                public void removeCallbacks(Object token) {
                    ((ScheduledFuture<?>) token).cancel(false);
                }
            }, 80, fired::incrementAndGet);

            timer.schedule();
            ok("真实定时器预约中", timer.isPending(), "未记录预约");
            boolean isFired = waitUntil(() -> fired.get() == 1, 3000);
            ok("到点触发回收", isFired, "触发 " + fired.get());
            ok("触发后不再待执行", !timer.isPending(), "仍标记待执行");

            timer.schedule();
            timer.cancel();
            Thread.sleep(300);
            ok("撤销后真实定时器也不触发", fired.get() == 1, "触发 " + fired.get());
        } finally {
            pool.shutdownNow();
        }
    }

    /** 轮询等待条件成立，避免固定 sleep 造成偶发失败 */
    private static boolean waitUntil(BooleanSupplier cond, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) {
                return true;
            }
            Thread.sleep(10);
        }
        return cond.getAsBoolean();
    }
}

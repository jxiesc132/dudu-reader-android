package com.dudu.reader.tts;

/**
 * 准备闸门：保证模型下载与装载同一时刻只有一件在做，后到的请求排队等前一个结束。
 * 抽出来是为了能脱离 Android 环境单独校验时序，TtsController 只负责回调。
 *
 * @author AI-Generated
 */
public class PrepareGate {

    private final Object mLock = new Object();
    private boolean mIsBusy;
    private String mError;

    /**
     * 占住闸门。已被占用时排队等待，直到前一个 {@link #finish(String)} 放行。
     *
     * @return true 表示占到了，可以开始干活；false 表示等待被中断
     */
    public boolean acquire() {
        synchronized (mLock) {
            while (mIsBusy) {
                try {
                    mLock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            mIsBusy = true;
            mError = null;
            return true;
        }
    }

    /** 放行并记录本次结果，error 为 null 表示成功 */
    public void finish(String error) {
        synchronized (mLock) {
            mIsBusy = false;
            mError = error;
            mLock.notifyAll();
        }
    }

    /** 是否有准备正在进行 */
    public boolean isBusy() {
        synchronized (mLock) {
            return mIsBusy;
        }
    }

    /** 上一次准备失败的原因，成功为 null */
    public String lastError() {
        synchronized (mLock) {
            return mError;
        }
    }

    /** 等闸门空闲，用于把后来者挂到正在进行的准备上 */
    public void awaitIdle() throws InterruptedException {
        synchronized (mLock) {
            while (mIsBusy) {
                mLock.wait();
            }
        }
    }
}

package com.dudu.reader.tts;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.dudu.reader.data.PinyinData;

import java.io.File;
import java.io.IOException;

/**
 * 朗读总控：模型下载、装载、音色切换、逐句播放，对界面只暴露 start / stop / 状态回调。
 * 模型装载与合成都在后台线程，回调统一切回主线程。
 * 模型文件就绪后会预装载一次，把装载耗时挪到下载完成时，首次点朗读不再干等。
 * 切后台后延迟回收模型，短暂离开再回来不必重新装载。
 *
 * @author AI-Generated
 */
public class TtsController {

    private static final String TAG = "TtsController";
    /** 切后台后多久回收模型。太短会让「回个消息」也要重装，太长则白占内存 */
    private static final long IDLE_RELEASE_MS = 30000;

    /** 界面状态回调，全部在主线程 */
    public interface Listener {
        /** 模型下载进度，percent 0~100 */
        void onDownload(int percent);

        /** 模型文件已齐备，正在装载到内存，装载完会回调 onModelReady */
        void onLoading();

        /** 模型已装载，可以朗读 */
        void onModelReady();

        /** 开始朗读第 index 句（从 0 起） */
        void onSentence(int index, int total, String text);

        /**
         * 一句开始写入播放缓冲，带章节与原文位置，供界面自动翻页
         *
         * @param chapterIndex 章下标
         * @param start        句首在章内的字符偏移
         * @param end          句尾在章内的字符偏移（不含）
         * @param durationMs   该句音频时长
         * @param leadMs       已写进缓冲但还没播到的时长
         */
        void onSentenceAt(int chapterIndex, int start, int end, int durationMs, int leadMs);

        /** 全部读完 */
        void onDone();

        /** 出错，message 可直接展示 */
        void onError(String message);
    }

    private final Context mContext;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final VoiceStore mVoiceStore;
    private final SpeechAnnotator mAnnotator;
    private final File mModelDir;
    /** 串行化模型装载与释放，避免装载到一半被释放 */
    private final Object mLoadLock = new Object();
    /** 下载与装载互斥，后到的请求排队等前一个结束 */
    private final PrepareGate mGate = new PrepareGate();
    /** 切后台后的延迟回收，超时未撤销才真正释放模型 */
    private final IdleReleaseTimer mIdleTimer;
    private volatile LocalTts mTts;
    private TtsPlayer mPlayer;
    private TtsDownloader mDownloader;
    /** 已请求停止，准备线程落地后不再开播 */
    private volatile boolean mIsStopRequested;
    /** 已释放，装载线程收尾时据此丢弃刚装好的实例 */
    private volatile boolean mIsReleased;
    /** 每次 speak 递增，用来丢弃过期的准备结果 */
    private volatile int mSpeakToken;
    /** 朗读语速倍率 */
    private volatile float mSpeed = SpeechPace.DEFAULT_SPEED;
    /** 朗读停顿倍率 */
    private volatile float mPauseScale = SpeechPace.DEFAULT_PAUSE;

    public TtsController(Context context, PinyinData pinyinData) {
        mContext = context.getApplicationContext();
        // 荣耀/华为把第三方应用 logcat 加密，关键时序另存文件，adb pull 才看得到
        TtsLog.init(mContext);
        mAnnotator = new SpeechAnnotator(pinyinData);
        mModelDir = TtsDownloader.dirOf(mContext);
        mVoiceStore = new VoiceStore(VoiceStore.dirOf(mContext));
        // 内置女声/男声随 APK 带参考音频，首次启动拷进音色目录
        mVoiceStore.installBuiltins(mContext.getAssets());
        mIdleTimer = new IdleReleaseTimer(new IdleReleaseTimer.Scheduler() {
            @Override
            public Object postDelayed(Runnable task, long delayMs) {
                mMain.postDelayed(task, delayMs);
                return task;
            }

            @Override
            public void removeCallbacks(Object token) {
                mMain.removeCallbacks((Runnable) token);
            }
        }, IDLE_RELEASE_MS, this::releaseModel);
    }

    /** 音色库 */
    public VoiceStore voices() {
        return mVoiceStore;
    }

    /** 模型文件是否齐备 */
    public boolean isModelReady() {
        return LocalTts.isReady(mModelDir);
    }

    /** 模型是否已装载到内存，装载后首次朗读无需等待 */
    public boolean isModelLoaded() {
        return mTts != null;
    }

    /** 已下载体积，用于显示进度 */
    public long downloadedBytes() {
        return TtsDownloader.downloadedBytes(mModelDir);
    }

    /** 是否正在朗读 */
    public boolean isPlaying() {
        return mPlayer != null && mPlayer.isPlaying();
    }

    /**
     * 设置语速与停顿档，下一次朗读生效；正在播时对下一句生效。
     *
     * @param speed      语速倍率，1.0 为原速
     * @param pauseScale 停顿倍率，见 {@link SpeechPace#PAUSE_VALUES}
     */
    public void setPace(float speed, float pauseScale) {
        mSpeed = speed > 0 ? speed : SpeechPace.DEFAULT_SPEED;
        mPauseScale = pauseScale > 0 ? pauseScale : SpeechPace.DEFAULT_PAUSE;
        LocalTts tts = mTts;
        if (tts != null) {
            tts.setPace(mSpeed, mPauseScale);
        }
        TtsPlayer player = mPlayer;
        if (player != null) {
            player.setPauseScale(mPauseScale);
        }
    }

    /** 当前是否正在下载或装载 */
    public boolean isBusy() {
        return mGate.isBusy();
    }

    /**
     * 下载模型，下完立刻装载。装载完才回调 {@link Listener#onModelReady}。
     * 文件已齐备时跳过下载，只补装载；已有准备在进行时排队等它结束。
     */
    public void download(Listener listener) {
        if (isModelReady()) {
            // 文件已在，直接走装载；已装载过就连装载都省掉
            if (mTts != null) {
                listener.onModelReady();
            } else {
                preload(listener);
            }
            return;
        }
        new Thread(() -> {
            if (!mGate.acquire()) {
                return;
            }
            String error = null;
            try {
                mDownloader = new TtsDownloader(mModelDir);
                boolean isOk = mDownloader.download(new TtsDownloader.Listener() {
                    @Override
                    public void onProgress(String name, long doneBytes, long allBytes) {
                        int percent = allBytes <= 0 ? 0 : (int) (doneBytes * 100 / allBytes);
                        mMain.post(() -> listener.onDownload(percent));
                    }

                    @Override
                    public void onFileDone(String name) {
                        Log.i(TAG, "downloaded " + name);
                    }
                });
                if (!isOk) {
                    error = "模型下载已取消";
                } else {
                    mMain.post(listener::onLoading);
                    if (ensureTts() == null) {
                        error = "朗读模型不可用";
                    }
                }
            } catch (IOException e) {
                Log.e(TAG, "download failed", e);
                error = "模型下载失败：" + e.getMessage();
            } catch (RuntimeException e) {
                Log.e(TAG, "load after download failed", e);
                error = "模型装载失败：" + e.getMessage();
            } finally {
                mGate.finish(error);
            }
            if (error != null) {
                String message = error;
                mMain.post(() -> listener.onError(message));
                return;
            }
            mMain.post(listener::onModelReady);
        }, "tts-download").start();
    }

    /**
     * 预装载模型。文件未就绪时什么都不做，已装载时直接回调 onModelReady。
     * 模型常驻约 250MB，因此只在用户真要用朗读时才调，别在打开阅读页时无条件调。
     */
    public void preload(Listener listener) {
        if (!isModelReady()) {
            return;
        }
        if (mTts != null) {
            listener.onModelReady();
            return;
        }
        new Thread(() -> {
            if (!mGate.acquire()) {
                return;
            }
            String error = null;
            try {
                mMain.post(listener::onLoading);
                if (ensureTts() == null) {
                    error = "朗读模型不可用";
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "preload failed", e);
                error = "模型装载失败：" + e.getMessage();
            } finally {
                mGate.finish(error);
            }
            if (error != null) {
                String message = error;
                mMain.post(() -> listener.onError(message));
                return;
            }
            mMain.post(listener::onModelReady);
        }, "tts-preload").start();
    }

    /** 中断下载 */
    public void cancelDownload() {
        if (mDownloader != null) {
            mDownloader.cancel();
        }
    }

    /**
     * 用指定音色朗读游标里的全部文本。模型未就绪或没录过音色时回调错误。
     *
     * @param cursor  待读文本游标
     * @param voiceId 音色 id，null 表示用最近一次录的
     */
    public void speak(SpeechCursor cursor, String voiceId, Listener listener) {
        if (!isModelReady()) {
            listener.onError("朗读模型还没下载");
            return;
        }
        VoiceStore.Voice voice = findVoice(voiceId);
        if (voice == null) {
            listener.onError("还没录音色，先录一段自己的声音");
            return;
        }
        stop();
        final int token = ++mSpeakToken;
        mIsStopRequested = false;
        new Thread(() -> {
            try {
                // 预装载还没结束时这里会等它完成，不必让用户重试
                LocalTts tts = ensureTts();
                if (tts == null) {
                    if (token == mSpeakToken) {
                        mMain.post(() -> listener.onError("朗读模型不可用"));
                    }
                    return;
                }
                // 等装载期间可能已经被停止或切页，先确认这一枪还有效再设音色
                if (token != mSpeakToken || mIsStopRequested) {
                    return;
                }
                File wav = mVoiceStore.wavOf(voice.mId);
                tts.setVoice(wav.getAbsolutePath(), voice.mText, voice.mTokens);
                if (token != mSpeakToken || mIsStopRequested) {
                    return;
                }
                mMain.post(() -> {
                    if (token != mSpeakToken || mIsStopRequested) {
                        return;
                    }
                    startPlayer(tts, cursor, listener);
                });
            } catch (RuntimeException e) {
                Log.e(TAG, "prepare failed", e);
                if (token == mSpeakToken) {
                    mMain.post(() -> listener.onError("朗读准备失败：" + e.getMessage()));
                }
            }
        }, "tts-prepare").start();
    }

    /** 停止朗读 */
    public void stop() {
        mSpeakToken++;
        mIsStopRequested = true;
        if (mPlayer != null) {
            mPlayer.stop();
        }
    }

    /** 暂停 */
    public void pause() {
        if (mPlayer != null) {
            mPlayer.pause();
        }
    }

    /** 继续 */
    public void resume() {
        if (mPlayer != null) {
            mPlayer.resume();
        }
    }

    /** 释放模型与播放器，Activity 销毁时调用。释放放后台，避免卡住主线程 */
    public void release() {
        // 先撤掉延迟回收，否则 Activity 已销毁还会被计时器回拖一次
        mIdleTimer.cancel();
        stop();
        mIsReleased = true;
        new Thread(this::releaseNow, "tts-release").start();
    }

    /**
     * 释放模型但保留控制器，供切到后台时回收约 250MB 常驻内存。
     * 下次朗读会自动重新装载，代价是约 1.8 秒。
     */
    public void releaseModel() {
        if (isPlaying()) {
            // 还在播就不动，等播完或用户主动停
            TtsLog.i(TAG, "idle release skipped, still playing");
            return;
        }
        if (isBusy()) {
            // 正在装载，这会儿放掉会留下半成品；重新预约，等装载结束后再收
            mIdleTimer.schedule();
            TtsLog.i(TAG, "idle release deferred, prepare busy");
            return;
        }
        TtsLog.i(TAG, "idle release fired");
        new Thread(this::releaseNow, "tts-release-model").start();
    }

    /**
     * 切到后台时预约回收模型：{@link #IDLE_RELEASE_MS} 内没回来才真正释放。
     * 短暂切出去回个消息不必重新装载，长期留在后台也不白占内存。
     */
    public void scheduleIdleRelease() {
        if (!isModelLoaded() && !isBusy()) {
            // 没装载也没在装载，不必排队等一次空释放
            TtsLog.i(TAG, "idle release skipped, model not loaded");
            return;
        }
        mIdleTimer.schedule();
        TtsLog.i(TAG, "idle release scheduled in " + IDLE_RELEASE_MS + "ms, loaded=" + isModelLoaded());
    }

    /** 回到前台撤销回收预约，模型继续留在内存里 */
    public void cancelIdleRelease() {
        boolean isPending = mIdleTimer.isPending();
        mIdleTimer.cancel();
        if (isPending) {
            // 只在真的撤掉了才打，避免每次回到前台都刷一条无用日志
            TtsLog.i(TAG, "idle release cancelled, model kept=" + isModelLoaded());
        }
    }

    private void releaseNow() {
        // 先断开播放器对模型的引用，否则 TtsPlayer 还握着 LocalTts，GC 收不掉
        TtsPlayer player = mPlayer;
        mPlayer = null;
        if (player != null) {
            player.stop();
        }
        LocalTts tts;
        synchronized (mLoadLock) {
            tts = mTts;
            mTts = null;
        }
        if (tts != null) {
            tts.release();
            TtsLog.i(TAG, "model released");
        }
    }

    private void startPlayer(LocalTts tts, SpeechCursor cursor, Listener listener) {
        if (mPlayer == null) {
            mPlayer = new TtsPlayer(tts, mAnnotator);
        }
        mPlayer.setPauseScale(mPauseScale);
        mPlayer.play(cursor, new TtsPlayer.Listener() {
            @Override
            public void onSentence(int index, int total, String sentence) {
                mMain.post(() -> listener.onSentence(index, total, sentence));
            }

            @Override
            public void onSentenceAt(int chapterIndex, int start, int end, int durationMs,
                                     int leadMs) {
                mMain.post(() -> listener.onSentenceAt(chapterIndex, start, end, durationMs, leadMs));
            }

            @Override
            public void onDone() {
                mMain.post(listener::onDone);
            }

            @Override
            public void onError(String message) {
                mMain.post(() -> listener.onError(message));
            }
        });
    }

    /**
     * 装载模型，已装载则直接返回。装载期间其他线程会在这里等待。
     *
     * @return 已释放或装载失败时返回 null
     */
    private LocalTts ensureTts() {
        synchronized (mLoadLock) {
            if (mTts != null) {
                return mTts;
            }
            if (mIsReleased) {
                return null;
            }
            LocalTts tts = new LocalTts(mModelDir);
            tts.load();
            tts.setPace(mSpeed, mPauseScale);
            if (mIsReleased) {
                tts.release();
                return null;
            }
            mTts = tts;
            TtsLog.i(TAG, "model loaded");
            return mTts;
        }
    }

    private VoiceStore.Voice findVoice(String voiceId) {
        if (voiceId != null) {
            for (VoiceStore.Voice voice : mVoiceStore.list()) {
                if (voice.mId.equals(voiceId)) {
                    return voice;
                }
            }
        }
        // 没指定或指定的音色已被删掉，回到默认音色（录的优先，没有就是内置女声）
        return mVoiceStore.latest();
    }

    /** 把一段文本转成音素，供录音时同步保存参考文本用 */
    public String[] tokensOf(String text) {
        return mAnnotator.toTokens(text, null);
    }
}

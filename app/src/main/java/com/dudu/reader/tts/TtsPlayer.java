package com.dudu.reader.tts;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.SystemClock;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 朗读播放器：按 {@link SpeechCursor} 逐段取文，切句后合成与播放分两条线程并行。
 * 合成线程把下一句提前算好放进队列，播放线程只管往 AudioTrack 写，
 * 一句读完时下一句已经在缓冲里，跨页跨章也不会断。
 * 队列容量固定为 {@link #PREFETCH} 句，最多提前合成两句。
 *
 * @author AI-Generated
 */
public class TtsPlayer {

    private static final String TAG = "TtsPlayer";
    /** 播放缓冲倍数，越大越抗卡顿但首字延迟越高 */
    private static final int BUFFER_FACTOR = 4;
    /** 单次写入的采样数，太小会频繁进内核，太大首字延迟高 */
    private static final int WRITE_CHUNK = 4096;
    /** 停止时等待播放线程退出的上限，超时说明还卡在 AudioTrack 写入里 */
    private static final int STOP_JOIN_MS = 800;
    /** 最多提前合成几句，队列满了合成线程就等播放线程取走 */
    private static final int PREFETCH = 2;

    /** 播放状态回调，全部在后台线程触发 */
    public interface Listener {
        /**
         * 开始朗读第 index 句
         *
         * @param index 本章剩余文本里的句序号
         * @param total 本章剩余文本的总句数
         * @param text  当前句原文
         */
        void onSentence(int index, int total, String text);

        /**
         * 一句开始写入播放缓冲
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

        /** 出错，参数为可直接展示的原因 */
        void onError(String message);
    }

    /** 一句待播的音频 */
    private static final class Chunk {
        final int mIndex;
        final int mTotal;
        final TextSplitter.Sentence mSentence;
        final float[] mSamples;
        final int mChapterIndex;
        final int mChapterOffset;

        Chunk(int index, int total, TextSplitter.Sentence sentence, float[] samples,
              int chapterIndex, int chapterOffset) {
            mIndex = index;
            mTotal = total;
            mSentence = sentence;
            mSamples = samples;
            mChapterIndex = chapterIndex;
            mChapterOffset = chapterOffset;
        }
    }

    /**
     * 一次播放的合成到播放队列。每次 play 新建一个，停止时整条废弃，
     * 旧线程手里的队列已经取消，不会再往新一次播放里塞数据。
     */
    private static final class Pipe {
        private final ArrayDeque<Chunk> mQueue = new ArrayDeque<>();
        private boolean mIsProducerDone;
        private volatile boolean mIsCancelled;

        synchronized boolean offer(Chunk chunk) throws InterruptedException {
            while (mQueue.size() >= PREFETCH && !mIsCancelled) {
                wait();
            }
            if (mIsCancelled) {
                return false;
            }
            mQueue.addLast(chunk);
            notifyAll();
            return true;
        }

        synchronized Chunk take() throws InterruptedException {
            while (mQueue.isEmpty() && !mIsProducerDone && !mIsCancelled) {
                wait();
            }
            if (mIsCancelled) {
                return null;
            }
            Chunk chunk = mQueue.pollFirst();
            notifyAll();
            return chunk;
        }

        synchronized void finish() {
            mIsProducerDone = true;
            notifyAll();
        }

        void cancel() {
            mIsCancelled = true;
            synchronized (this) {
                mQueue.clear();
                notifyAll();
            }
        }

        boolean isCancelled() {
            return mIsCancelled;
        }
    }

    private final LocalTts mTts;
    private final SpeechAnnotator mAnnotator;
    /** 播放线程 */
    private Thread mWorker;
    /** 合成线程 */
    private Thread mSynth;
    private volatile Pipe mPipe;
    private volatile boolean mIsPlaying;
    private volatile boolean mIsPaused;
    /** 仅用于暂停与继续，生命周期由播放线程管理 */
    private volatile AudioTrack mTrack;
    /** 停顿倍率，播放线程每句取一次 */
    private volatile float mPauseScale = SpeechPace.DEFAULT_PAUSE;

    public TtsPlayer(LocalTts tts, SpeechAnnotator annotator) {
        mTts = tts;
        mAnnotator = annotator;
    }

    /** 设置停顿倍率，见 {@link SpeechPace#PAUSE_VALUES} */
    public void setPauseScale(float pauseScale) {
        mPauseScale = pauseScale > 0 ? pauseScale : SpeechPace.DEFAULT_PAUSE;
    }

    /** 是否正在朗读 */
    public boolean isPlaying() {
        return mIsPlaying;
    }

    /**
     * 开始朗读游标里的全部文本，读到游标取不出下一段为止。
     *
     * @param cursor   待读文本游标
     * @param listener 状态回调
     */
    public void play(SpeechCursor cursor, Listener listener) {
        stop();
        Pipe pipe = new Pipe();
        mPipe = pipe;
        mIsPlaying = true;
        mIsPaused = false;
        mSynth = new Thread(() -> runSynth(pipe, cursor), "tts-synth");
        mWorker = new Thread(() -> runPlay(pipe, listener), "tts-player");
        mSynth.start();
        mWorker.start();
    }

    /** 暂停播放，已合成的缓冲保留 */
    public void pause() {
        mIsPaused = true;
        AudioTrack track = mTrack;
        if (track != null && track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
            track.pause();
        }
    }

    /** 从暂停处继续 */
    public void resume() {
        mIsPaused = false;
        AudioTrack track = mTrack;
        if (track != null && track.getPlayState() == AudioTrack.PLAYSTATE_PAUSED) {
            track.play();
        }
    }

    /**
     * 停止朗读。合成线程若正卡在 native 合成里就不等它，算完的结果直接丢掉；
     * 播放线程写完手里这一块就会退出并释放 AudioTrack。
     */
    public void stop() {
        mIsPlaying = false;
        mIsPaused = false;
        Pipe pipe = mPipe;
        mPipe = null;
        if (pipe != null) {
            pipe.cancel();
        }
        Thread worker = mWorker;
        Thread synth = mSynth;
        mWorker = null;
        mSynth = null;
        if (worker != null) {
            worker.interrupt();
        }
        if (synth != null) {
            synth.interrupt();
        }
        if (worker == Thread.currentThread() || synth == Thread.currentThread()) {
            // 由线程自己的 finally 收尾
            return;
        }
        if (worker == null) {
            releaseTrack(null);
            return;
        }
        try {
            worker.join(STOP_JOIN_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (worker.isAlive()) {
            // 还卡在 AudioTrack 写入里，track 交给它的 finally 释放，避免踩到已释放对象
            TtsLog.w(TAG, "worker still alive after stop, release deferred");
        }
    }

    /** 合成线程：逐段取文、逐句合成塞进队列，队列满就等播放线程取走 */
    private void runSynth(Pipe pipe, SpeechCursor cursor) {
        try {
            while (!pipe.isCancelled()) {
                SpeechCursor.Segment segment = cursor.next();
                if (segment == null) {
                    break;
                }
                List<TextSplitter.Sentence> sentences = TextSplitter.splitWithOffset(segment.mText);
                for (int i = 0; i < sentences.size(); i++) {
                    if (!synthOne(pipe, segment, sentences, i)) {
                        return;
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            TtsLog.i(TAG, "synth interrupted");
        } finally {
            pipe.finish();
        }
    }

    /** 合成一句并放进队列；返回 false 表示播放已取消 */
    private boolean synthOne(Pipe pipe, SpeechCursor.Segment segment,
                             List<TextSplitter.Sentence> sentences, int index)
            throws InterruptedException {
        if (pipe.isCancelled()) {
            return false;
        }
        TextSplitter.Sentence sentence = sentences.get(index);
        String[] tokens = mAnnotator.toTokens(sentence.mText, sliceManual(segment.mManual, sentence));
        if (tokens.length == 0) {
            return true;
        }
        long synthStart = SystemClock.elapsedRealtime();
        float[] samples = mTts.speak(tokens);
        if (pipe.isCancelled()) {
            return false;
        }
        if (samples.length == 0) {
            TtsLog.w(TAG, "sentence " + index + " produced no audio");
            return true;
        }
        TtsLog.i(TAG, "synth #" + index + " " + tokens.length + " tokens -> "
                + (samples.length / LocalTts.SAMPLE_RATE) + "s audio in "
                + (SystemClock.elapsedRealtime() - synthStart) + "ms");
        Chunk chunk = new Chunk(index, sentences.size(), sentence, samples,
                segment.mChapterIndex, segment.mStart + sentence.mStart);
        return pipe.offer(chunk);
    }

    /** 播放线程：从队列取合成好的句子，写进 AudioTrack */
    private void runPlay(Pipe pipe, Listener listener) {
        AudioTrack track = null;
        try {
            track = createTrack();
            mTrack = track;
            long writtenFrames = 0;
            int played = 0;
            while (true) {
                Chunk chunk = pipe.take();
                if (chunk == null) {
                    break;
                }
                played++;
                listener.onSentence(chunk.mIndex, chunk.mTotal, chunk.mSentence.mText);
                int durationMs = chunk.mSamples.length * 1000 / LocalTts.SAMPLE_RATE;
                int leadMs = leadMsOf(track, writtenFrames);
                listener.onSentenceAt(chunk.mChapterIndex, chunk.mChapterOffset,
                        chunk.mChapterOffset + chunk.mSentence.mText.length(), durationMs, leadMs);
                writtenFrames += writeSamples(track, chunk.mSamples, pipe);
                // 逐句合成时句末没有停顿，按句尾标点与停顿倍率补静音
                int gap = SpeechPace.gapMs(chunk.mSentence.mText,
                        chunk.mSentence.mIsParagraphEnd, mPauseScale);
                writtenFrames += writeSilence(track, gap, pipe);
            }
            if (!pipe.isCancelled()) {
                if (played == 0) {
                    listener.onError("这一段没有可朗读的文字");
                } else {
                    listener.onDone();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            TtsLog.i(TAG, "playback interrupted");
        } finally {
            if (mTrack == track) {
                mTrack = null;
            }
            releaseTrack(track);
            if (mPipe == pipe) {
                mPipe = null;
                mIsPlaying = false;
            }
        }
    }

    /** 把整段采样写进 AudioTrack，返回写入的帧数 */
    private int writeSamples(AudioTrack track, float[] samples, Pipe pipe)
            throws InterruptedException {
        short[] pcm = new short[samples.length];
        for (int i = 0; i < samples.length; i++) {
            float v = Math.max(-1.0f, Math.min(1.0f, samples[i]));
            pcm[i] = (short) (v * 32767);
        }
        int offset = 0;
        while (offset < pcm.length && !pipe.isCancelled()) {
            waitWhilePaused(pipe);
            int written = track.write(pcm, offset, Math.min(pcm.length - offset, WRITE_CHUNK));
            if (written <= 0) {
                break;
            }
            offset += written;
        }
        return offset;
    }

    /** 写一段静音，返回写入的帧数 */
    private int writeSilence(AudioTrack track, int millis, Pipe pipe) throws InterruptedException {
        if (millis <= 0) {
            return 0;
        }
        short[] zeros = new short[LocalTts.SAMPLE_RATE * millis / 1000];
        int offset = 0;
        while (offset < zeros.length && !pipe.isCancelled()) {
            waitWhilePaused(pipe);
            int written = track.write(zeros, offset, Math.min(zeros.length - offset, WRITE_CHUNK));
            if (written <= 0) {
                break;
            }
            offset += written;
        }
        return offset;
    }

    /** 已写进缓冲但还没播到的时长 */
    private static int leadMsOf(AudioTrack track, long writtenFrames) {
        long head = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
        long leadFrames = writtenFrames - head;
        if (leadFrames <= 0) {
            return 0;
        }
        return (int) (leadFrames * 1000 / LocalTts.SAMPLE_RATE);
    }

    private void waitWhilePaused(Pipe pipe) throws InterruptedException {
        while (mIsPaused && !pipe.isCancelled()) {
            Thread.sleep(50);
        }
    }

    private static AudioTrack createTrack() {
        int minBuf = AudioTrack.getMinBufferSize(LocalTts.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) {
            throw new IllegalStateException("设备不支持 24kHz 播放");
        }
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        AudioFormat format = new AudioFormat.Builder()
                .setSampleRate(LocalTts.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build();
        AudioTrack track = new AudioTrack(attributes, format, minBuf * BUFFER_FACTOR,
                AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
        track.play();
        return track;
    }

    /** 释放指定 track；传 null 时释放当前 track */
    private void releaseTrack(AudioTrack track) {
        AudioTrack target = track != null ? track : mTrack;
        if (track == null) {
            mTrack = null;
        }
        if (target == null) {
            return;
        }
        try {
            target.stop();
        } catch (IllegalStateException e) {
            TtsLog.w(TAG, "track already stopped: " + e.getMessage());
        }
        target.release();
    }

    /**
     * 整章的读音覆盖按章内偏移存，切句后换算成句内偏移。
     * 落在句外的键直接丢弃。
     */
    private static Map<Integer, String> sliceManual(Map<Integer, String> manual,
                                                    TextSplitter.Sentence sentence) {
        if (manual == null || manual.isEmpty()) {
            return null;
        }
        Map<Integer, String> out = new HashMap<>();
        int end = sentence.mStart + sentence.mText.length();
        for (Map.Entry<Integer, String> entry : manual.entrySet()) {
            int key = entry.getKey();
            if (key >= sentence.mStart && key < end) {
                out.put(key - sentence.mStart, entry.getValue());
            }
        }
        return out.isEmpty() ? null : out;
    }
}

package com.dudu.reader.tts;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * 采集用户声音：录一段 16bit 单声道 PCM，再封成 wav。
 * 采样率固定 24kHz，与 ZipVoice 的输出采样率一致，省掉重采样。
 *
 * @author AI-Generated
 */
public class VoiceRecorder {

    private static final String TAG = "VoiceRecorder";
    /** 录音采样率，与模型输出一致 */
    public static final int SAMPLE_RATE = 24000;
    /** 单声道 */
    private static final int CHANNEL = AudioFormat.CHANNEL_IN_MONO;
    /** 16bit */
    private static final int ENCODING = AudioFormat.ENCODING_PCM_16BIT;
    /** 参考音建议时长上限，超过自动停止。与 LocalTts 的 MAX_REF_SECONDS 对齐 */
    public static final int MAX_SECONDS = 12;

    private AudioRecord mRecord;
    private Thread mThread;
    private volatile boolean mIsRecording;
    private File mOutFile;
    private long mBytesWritten;

    /** 录音结束回调 */
    public interface Listener {
        /**
         * @param file    录好的 wav 文件
         * @param seconds 实际时长
         */
        void onDone(File file, float seconds);

        /** 录音出错，参数为可直接展示的原因 */
        void onError(String message);

        /**
         * 录音进行中，每满 0.1 秒报一次。
         *
         * @param seconds 已录时长
         * @param isMax   是否已到时长上限，本次之后自动停止
         */
        void onProgress(float seconds, boolean isMax);
    }

    /** 是否正在录音 */
    public boolean isRecording() {
        return mIsRecording;
    }

    /**
     * 开始录音。
     *
     * @param outFile 输出 wav 路径，父目录需已存在
     */
    @SuppressLint("MissingPermission")
    public void start(File outFile, Listener listener) {
        if (mIsRecording) {
            return;
        }
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING);
        if (minBuf <= 0) {
            listener.onError("设备不支持 24kHz 录音");
            return;
        }
        int bufSize = Math.max(minBuf * 2, SAMPLE_RATE);
        mRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, CHANNEL, ENCODING, bufSize);
        if (mRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            mRecord.release();
            mRecord = null;
            listener.onError("麦克风初始化失败，检查录音权限");
            return;
        }
        mOutFile = outFile;
        mBytesWritten = 0;
        mIsRecording = true;
        mRecord.startRecording();
        mThread = new Thread(() -> recordLoop(bufSize, listener), "voice-recorder");
        mThread.start();
    }

    /** 停止录音，线程收尾后回调 */
    public void stop() {
        mIsRecording = false;
    }

    private void recordLoop(int bufSize, Listener listener) {
        byte[] buf = new byte[bufSize];
        long maxBytes = (long) MAX_SECONDS * SAMPLE_RATE * 2;
        // 每满 0.1 秒回调一次，用来显示已录时长
        long reportStep = SAMPLE_RATE / 10;
        long nextReport = reportStep;
        try (RandomAccessFile out = new RandomAccessFile(mOutFile, "rw")) {
            out.setLength(0);
            // 先占位 44 字节 wav 头，录完回填
            out.write(new byte[44]);
            while (mIsRecording && mBytesWritten < maxBytes) {
                int len = mRecord.read(buf, 0, buf.length);
                if (len <= 0) {
                    continue;
                }
                out.write(buf, 0, len);
                mBytesWritten += len;
                long samples = mBytesWritten / 2;
                if (samples >= nextReport) {
                    nextReport = samples + reportStep;
                    boolean isMax = mBytesWritten >= maxBytes;
                    listener.onProgress(samples / (float) SAMPLE_RATE, isMax);
                }
            }
            out.seek(0);
            out.write(wavHeader((int) mBytesWritten));
            mRecord.stop();
            mRecord.release();
            mRecord = null;
            mIsRecording = false;
            float seconds = mBytesWritten / 2.0f / SAMPLE_RATE;
            Log.i(TAG, "record done, " + mBytesWritten + " bytes, " + seconds + " s");
            listener.onDone(mOutFile, seconds);
        } catch (IOException e) {
            mIsRecording = false;
            if (mRecord != null) {
                mRecord.release();
                mRecord = null;
            }
            Log.e(TAG, "record failed", e);
            listener.onError("录音写入失败：" + e.getMessage());
        }
    }

    /** 生成 44 字节标准 wav 头，单声道 16bit */
    private static byte[] wavHeader(int dataLen) {
        byte[] header = new byte[44];
        int byteRate = SAMPLE_RATE * 2;
        header[0] = 'R';
        header[1] = 'I';
        header[2] = 'F';
        header[3] = 'F';
        writeInt(header, 4, 36 + dataLen);
        header[8] = 'W';
        header[9] = 'A';
        header[10] = 'V';
        header[11] = 'E';
        header[12] = 'f';
        header[13] = 'm';
        header[14] = 't';
        header[15] = ' ';
        writeInt(header, 16, 16);
        header[20] = 1;
        header[22] = 1;
        writeInt(header, 24, SAMPLE_RATE);
        writeInt(header, 28, byteRate);
        header[32] = 2;
        header[34] = 16;
        header[36] = 'd';
        header[37] = 'a';
        header[38] = 't';
        header[39] = 'a';
        writeInt(header, 40, dataLen);
        return header;
    }

    private static void writeInt(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >> 24) & 0xFF);
    }
}

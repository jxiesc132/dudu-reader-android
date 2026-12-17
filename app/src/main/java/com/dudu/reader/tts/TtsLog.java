package com.dudu.reader.tts;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 朗读侧日志：同时写 logcat 与文件。
 * 荣耀/华为把第三方应用的 logcat 加密成 (HKS) 块，用 adb 读出来只有密文，
 * 所以关键时序另存一份文件，用 adb pull 取出来看。
 *
 * @author AI-Generated
 */
public final class TtsLog {

    private static final String TAG = "TtsLog";
    /** 单个日志文件上限，超了就滚成 .old，避免长期积累 */
    private static final long MAX_BYTES = 256 * 1024;
    private static final String FILE_NAME = "tts.log";

    private static final Object LOCK = new Object();
    private static final SimpleDateFormat FORMAT =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT);
    private static File sFile;

    private TtsLog() {
    }

    /** 决定日志文件位置，重复调用只生效一次 */
    public static void init(Context context) {
        synchronized (LOCK) {
            if (sFile != null) {
                return;
            }
            File dir = context.getExternalFilesDir(null);
            if (dir == null) {
                // 没有外部存储就退回私有目录，adb run-as 同样能取
                dir = context.getFilesDir();
            }
            sFile = new File(dir, FILE_NAME);
        }
    }

    public static void i(String tag, String message) {
        Log.i(tag, message);
        write("I", tag, message);
    }

    public static void w(String tag, String message) {
        Log.w(tag, message);
        write("W", tag, message);
    }

    /** 日志文件，尚未 init 时为 null */
    public static File file() {
        synchronized (LOCK) {
            return sFile;
        }
    }

    private static void write(String level, String tag, String message) {
        synchronized (LOCK) {
            if (sFile == null) {
                return;
            }
            rotateIfNeeded();
            String line = FORMAT.format(new Date()) + " " + level + "/" + tag + ": " + message + "\n";
            Writer writer = null;
            try {
                writer = new OutputStreamWriter(new FileOutputStream(sFile, true), "UTF-8");
                writer.write(line);
            } catch (IOException e) {
                // 写日志失败不能影响朗读，只在 logcat 留一句
                Log.w(TAG, "write failed: " + e.getMessage());
            } finally {
                if (writer != null) {
                    try {
                        writer.close();
                    } catch (IOException e) {
                        // 关闭失败不影响已写入的内容
                        Log.w(TAG, "close failed: " + e.getMessage());
                    }
                }
            }
        }
    }

    private static void rotateIfNeeded() {
        if (sFile.length() <= MAX_BYTES) {
            return;
        }
        File old = new File(sFile.getParentFile(), FILE_NAME + ".old");
        if (old.exists() && !old.delete()) {
            // 删不掉就继续往原文件追加，宁可文件变大也不丢日志
            return;
        }
        if (!sFile.renameTo(old)) {
            Log.w(TAG, "rotate failed");
        }
    }
}

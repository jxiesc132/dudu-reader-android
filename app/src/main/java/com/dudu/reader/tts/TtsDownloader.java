package com.dudu.reader.tts;

import android.content.Context;
import android.util.Log;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * 朗读模型下载与校验。
 * 声学模型打成一个 tar.bz2，里面只有 tokens / encoder / decoder 三个文件有用，
 * 边解压边落盘，避免把 109MB 的压缩包和 130MB 的解压结果同时留在磁盘上。
 *
 * @author AI-Generated
 */
public class TtsDownloader {

    private static final String TAG = "TtsDownloader";
    /** 单次读取的缓冲区大小 */
    private static final int BUF_SIZE = 64 * 1024;
    /** 连接超时 */
    private static final int CONNECT_TIMEOUT = 15000;
    /** 读超时，模型文件大，给足时间 */
    private static final int READ_TIMEOUT = 30000;
    /** 进度回调节奏：每下载 1% 报一次 */
    private static final int PROGRESS_STEP = 100;

    /** 下载进度回调，全部在后台线程触发 */
    public interface Listener {
        /**
         * @param name      当前文件名
         * @param doneBytes 已完成的字节数（跨文件累计）
         * @param allBytes  总字节数
         */
        void onProgress(String name, long doneBytes, long allBytes);

        /** 单个文件完成 */
        void onFileDone(String name);
    }

    /** 下载被中断 */
    public static class CancelledException extends IOException {
        public CancelledException() {
            super("下载已取消");
        }
    }

    private final File mDir;
    private volatile boolean mIsCancelled;

    public TtsDownloader(File dir) {
        mDir = dir;
    }

    /** 请求中断，下一次读循环时退出 */
    public void cancel() {
        mIsCancelled = true;
    }

    /**
     * 下载并校验全部模型文件。已存在且校验通过的文件会跳过。
     *
     * @return 全部成功返回 true；中断返回 false；网络或校验失败抛 IOException
     */
    public boolean download(Listener listener) throws IOException {
        if (!mDir.exists() && !mDir.mkdirs()) {
            throw new IOException("模型目录创建失败：" + mDir);
        }
        long allBytes = TtsModels.totalBytes();
        long doneBytes = 0;
        for (TtsModels.Entry entry : TtsModels.ALL) {
            File target = new File(mDir, entry.mName);
            if (target.exists() && target.length() == entry.mBytes && entry.mSha256.equals(sha256(target))) {
                doneBytes += entry.mBytes;
                if (listener != null) {
                    listener.onProgress(entry.mName, doneBytes, allBytes);
                    listener.onFileDone(entry.mName);
                }
                continue;
            }
            if (mIsCancelled) {
                return false;
            }
            if (entry.mIsInArchive) {
                doneBytes = fetchFromArchive(entry, target, doneBytes, allBytes, listener);
            } else {
                doneBytes = fetchSingle(entry, target, doneBytes, allBytes, listener);
            }
            if (doneBytes < 0) {
                return false;
            }
        }
        return true;
    }

    /** 直接下载单文件，先落 .part 再改名，避免半截文件被当成完整模型 */
    private long fetchSingle(TtsModels.Entry entry, File target, long doneBytes,
                             long allBytes, Listener listener) throws IOException {
        File part = new File(mDir, entry.mName + ".part");
        long copied = 0;
        HttpURLConnection conn = open(entry.mUrl);
        try (InputStream in = new BufferedInputStream(conn.getInputStream(), BUF_SIZE);
             OutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[BUF_SIZE];
            int len;
            int tick = 0;
            while ((len = in.read(buf)) >= 0) {
                if (mIsCancelled) {
                    throw new CancelledException();
                }
                out.write(buf, 0, len);
                copied += len;
                if (listener != null && ++tick % PROGRESS_STEP == 0) {
                    listener.onProgress(entry.mName, doneBytes + copied, allBytes);
                }
            }
        } catch (CancelledException e) {
            part.delete();
            return -1;
        } finally {
            conn.disconnect();
        }
        if (copied != entry.mBytes) {
            part.delete();
            throw new IOException(entry.mName + " 体积不符：期望 " + entry.mBytes + "，实际 " + copied);
        }
        String digest = sha256(part);
        if (!entry.mSha256.equals(digest)) {
            part.delete();
            throw new IOException(entry.mName + " 校验失败：期望 " + entry.mSha256 + "，实际 " + digest);
        }
        if (!part.renameTo(target)) {
            throw new IOException(entry.mName + " 落盘失败");
        }
        if (listener != null) {
            listener.onProgress(entry.mName, doneBytes + entry.mBytes, allBytes);
            listener.onFileDone(entry.mName);
        }
        return doneBytes + entry.mBytes;
    }

    /** 从 tar.bz2 里挑出目标文件解压落盘，只读一遍压缩流 */
    private long fetchFromArchive(TtsModels.Entry entry, File target, long doneBytes,
                                  long allBytes, Listener listener) throws IOException {
        // 同一个压缩包可能供给多个文件：先看还有没有别的文件缺
        boolean isNeeded = false;
        for (TtsModels.Entry other : TtsModels.ALL) {
            if (!other.mIsInArchive) {
                continue;
            }
            File file = new File(mDir, other.mName);
            if (!file.exists() || file.length() != other.mBytes) {
                isNeeded = true;
                break;
            }
        }
        if (!isNeeded) {
            return doneBytes;
        }
        File part = new File(mDir, entry.mName + ".part");
        HttpURLConnection conn = open(TtsModels.ARCHIVE_URL);
        long total = 0;
        try (InputStream raw = new BufferedInputStream(conn.getInputStream(), BUF_SIZE);
             BZip2CompressorInputStream bz = new BZip2CompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(bz)) {
            TarArchiveEntry item;
            while ((item = tar.getNextEntry()) != null) {
                if (mIsCancelled) {
                    throw new CancelledException();
                }
                String name = item.getName();
                if (!name.startsWith(TtsModels.ARCHIVE_PREFIX) || item.isDirectory()) {
                    continue;
                }
                String base = name.substring(TtsModels.ARCHIVE_PREFIX.length());
                TtsModels.Entry match = findEntry(base);
                if (match == null || !match.mIsInArchive) {
                    continue;
                }
                File out = new File(mDir, match.mName);
                if (out.exists() && out.length() == match.mBytes) {
                    continue;
                }
                File tmp = new File(mDir, match.mName + ".part");
                writeStream(tar, tmp, doneBytes + total, allBytes, match.mName, listener);
                total += tmp.length();
                if (tmp.length() != match.mBytes) {
                    tmp.delete();
                    throw new IOException(match.mName + " 解压体积不符：" + tmp.length() + " vs " + match.mBytes);
                }
                if (!tmp.renameTo(out)) {
                    throw new IOException(match.mName + " 落盘失败");
                }
                if (listener != null) {
                    listener.onFileDone(match.mName);
                }
                if (match == entry) {
                    break;
                }
            }
        } catch (CancelledException e) {
            part.delete();
            return -1;
        } finally {
            conn.disconnect();
        }
        File result = new File(mDir, entry.mName);
        if (!result.exists()) {
            throw new IOException("压缩包里没找到 " + entry.mName);
        }
        String digest = sha256(result);
        if (!entry.mSha256.equals(digest)) {
            result.delete();
            throw new IOException(entry.mName + " 校验失败：实际 " + digest);
        }
        if (listener != null) {
            listener.onProgress(entry.mName, doneBytes + entry.mBytes, allBytes);
        }
        return doneBytes + entry.mBytes;
    }

    /** 把流写到临时文件，期间上报进度 */
    private void writeStream(InputStream in, File out, long base, long allBytes,
                             String name, Listener listener) throws IOException {
        long copied = 0;
        try (OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[BUF_SIZE];
            int len;
            int tick = 0;
            while ((len = in.read(buf)) >= 0) {
                if (mIsCancelled) {
                    throw new CancelledException();
                }
                os.write(buf, 0, len);
                copied += len;
                if (listener != null && ++tick % PROGRESS_STEP == 0) {
                    listener.onProgress(name, base + copied, allBytes);
                }
            }
        }
    }

    private static TtsModels.Entry findEntry(String name) {
        for (TtsModels.Entry entry : TtsModels.ALL) {
            if (entry.mName.equals(name)) {
                return entry;
            }
        }
        return null;
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT);
        conn.setReadTimeout(READ_TIMEOUT);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "DuduReader");
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            conn.disconnect();
            throw new IOException("HTTP " + code + "：" + url);
        }
        return conn;
    }

    /** 计算文件 SHA-256，返回小写十六进制串 */
    public static String sha256(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 不可用", e);
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[BUF_SIZE];
            int len;
            while ((len = in.read(buf)) >= 0) {
                digest.update(buf, 0, len);
            }
        }
        return toHex(digest.digest());
    }

    private static String toHex(byte[] bytes) {
        StringBuilder buf = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            buf.append(String.format(Locale.ROOT, "%02x", b));
        }
        return buf.toString();
    }

    /** 已下载体积，用于界面显示进度 */
    public static long downloadedBytes(File dir) {
        long sum = 0;
        for (TtsModels.Entry entry : TtsModels.ALL) {
            File file = new File(dir, entry.mName);
            if (file.exists() && file.length() == entry.mBytes) {
                sum += entry.mBytes;
            }
        }
        return sum;
    }

    /** 模型目录：放私有目录，卸载时随 App 一起清掉 */
    public static File dirOf(Context context) {
        return new File(context.getNoBackupFilesDir(), TtsModels.DIR);
    }

    static {
        // 提前触发压缩库的类加载，避免首次下载时才暴露缺库
        Log.i(TAG, "commons-compress " + TarArchiveInputStream.class.getSimpleName() + " ready");
    }
}

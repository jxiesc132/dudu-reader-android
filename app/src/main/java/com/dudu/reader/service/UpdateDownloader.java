package com.dudu.reader.service;

import com.dudu.reader.util.Digest;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 应用内更新的网络部分：拉最新 release、下载 APK 并校验体积与 SHA-256。
 * 纯 JDK，可在桌面自检里编译。
 *
 * @author AI-Generated
 */
public class UpdateDownloader {

    /** 单次读取的缓冲区大小 */
    private static final int BUF_SIZE = 64 * 1024;
    /** 连接超时 */
    private static final int CONNECT_TIMEOUT = 15000;
    /** 读超时 */
    private static final int READ_TIMEOUT = 30000;
    /** release 接口响应上限，正常只有几 KB */
    private static final int MAX_JSON = 1024 * 1024;

    /** 下载进度回调，在下载线程触发 */
    public interface Listener {
        /** 已下载百分比 0~100 */
        void onProgress(int percent);
    }

    /** 下载被取消 */
    public static class CancelledException extends IOException {
        public CancelledException() {
            super("下载已取消");
        }
    }

    private volatile boolean mIsCancelled;

    /** 请求中断，下一次读循环时退出 */
    public void cancel() {
        mIsCancelled = true;
    }

    /**
     * 拉取最新 release 并解析。
     *
     * @return 解析结果
     * @throws IOException 网络失败、非 200 或响应不是合法 release
     */
    public static UpdateChecker.Release fetchLatest() throws IOException {
        HttpURLConnection conn = open(UpdateChecker.API_URL);
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[BUF_SIZE];
            int len;
            while ((len = in.read(buf)) >= 0) {
                out.write(buf, 0, len);
                if (out.size() > MAX_JSON) {
                    throw new IOException("更新信息过大");
                }
            }
            String body = new String(out.toByteArray(), StandardCharsets.UTF_8);
            UpdateChecker.Release release = UpdateChecker.parse(body);
            if (release == null) {
                throw new IOException("更新信息看不懂");
            }
            return release;
        } finally {
            conn.disconnect();
        }
    }

    /**
     * 下载安装包：先写 .part，体积与摘要都通过后再改名。
     *
     * @param release  最新版本信息
     * @param target   目标文件
     * @param listener 进度回调，可空
     * @return 下载完成返回 true，被取消返回 false
     * @throws IOException 网络失败或校验失败
     */
    public boolean download(UpdateChecker.Release release, File target, Listener listener)
            throws IOException {
        if (!release.isDownloadable()) {
            throw new IOException("这个版本没有安装包");
        }
        File part = new File(target.getParentFile(), target.getName() + ".part");
        long copied = 0;
        HttpURLConnection conn = open(release.mUrl);
        try (InputStream in = new BufferedInputStream(conn.getInputStream(), BUF_SIZE);
             OutputStream out = new FileOutputStream(part)) {
            long total = release.mSize > 0 ? release.mSize : conn.getContentLength();
            byte[] buf = new byte[BUF_SIZE];
            int len;
            int lastPercent = -1;
            while ((len = in.read(buf)) >= 0) {
                if (mIsCancelled) {
                    throw new CancelledException();
                }
                out.write(buf, 0, len);
                copied += len;
                int percent = total > 0 ? (int) Math.min(100, copied * 100 / total) : 0;
                if (listener != null && percent != lastPercent) {
                    lastPercent = percent;
                    listener.onProgress(percent);
                }
            }
        } catch (CancelledException e) {
            part.delete();
            return false;
        } finally {
            conn.disconnect();
        }
        verify(part, release, copied);
        if (target.exists() && !target.delete()) {
            part.delete();
            throw new IOException("旧安装包删不掉：" + target.getName());
        }
        if (!part.renameTo(target)) {
            part.delete();
            throw new IOException("安装包落盘失败");
        }
        if (listener != null) {
            listener.onProgress(100);
        }
        return true;
    }

    /** 校验体积与 SHA-256，不通过就删掉临时文件并抛错 */
    private static void verify(File part, UpdateChecker.Release release, long copied)
            throws IOException {
        if (release.mSize > 0 && copied != release.mSize) {
            part.delete();
            throw new IOException("安装包体积不符：期望 " + release.mSize + "，实际 " + copied);
        }
        if (!release.mSha256.isEmpty()) {
            String digest = Digest.sha256(part);
            if (!release.mSha256.equals(digest)) {
                part.delete();
                throw new IOException("安装包校验失败：实际 " + digest);
            }
        }
    }

    /** 打开连接，非 200 直接抛错 */
    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT);
        conn.setReadTimeout(READ_TIMEOUT);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "DuduReader");
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            conn.disconnect();
            throw new IOException("HTTP " + code + "：" + url);
        }
        return conn;
    }
}

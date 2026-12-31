package com.dudu.reader.util;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 文件读写小工具：用 java.io.File 实现，不碰 java.nio.file（那套是 API 26 才有的，
 * minSdk 24 的 Android 7.x 上会 NoSuchMethodError）。
 *
 * @author AI-Generated
 */
public final class FileIo {

    /** 单次读取的缓冲区大小 */
    private static final int BUF_SIZE = 64 * 1024;

    private FileIo() {
    }

    /** 整个文件读成字节数组 */
    public static byte[] readAllBytes(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            long size = file.length();
            ByteArrayOutputStream out = size > 0 && size < Integer.MAX_VALUE
                    ? new ByteArrayOutputStream((int) size)
                    : new ByteArrayOutputStream();
            byte[] buf = new byte[BUF_SIZE];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** 整个文件读成 UTF-8 文本 */
    public static String readText(File file) throws IOException {
        return new String(readAllBytes(file), StandardCharsets.UTF_8);
    }

    /** 字节数组写进文件（覆盖写），父目录不存在会先建 */
    public static void writeBytes(File file, byte[] bytes) throws IOException {
        File parent = file.getParentFile();
        if (parent != null) {
            ensureDir(parent);
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
    }

    /** UTF-8 文本写进文件（覆盖写），父目录不存在会先建 */
    public static void writeText(File file, String text) throws IOException {
        writeBytes(file, text.getBytes(StandardCharsets.UTF_8));
    }

    /** 确保目录存在；建不出来抛 IOException */
    public static void ensureDir(File dir) throws IOException {
        if (dir == null || dir.isDirectory()) {
            return;
        }
        if (!dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("建不了目录：" + dir);
        }
    }
}

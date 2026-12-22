package com.dudu.reader.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * 文件摘要：SHA-256 小写十六进制串。
 *
 * @author AI-Generated
 */
public final class Digest {

    /** 单次读取的缓冲区大小 */
    private static final int BUF_SIZE = 64 * 1024;

    private Digest() {
    }

    /**
     * 计算文件 SHA-256。
     *
     * @param file 目标文件
     * @return 小写十六进制摘要
     * @throws IOException 读取失败或摘要算法不可用
     */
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

    /** 字节数组转小写十六进制串 */
    private static String toHex(byte[] bytes) {
        StringBuilder buf = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            buf.append(String.format(Locale.ROOT, "%02x", b));
        }
        return buf.toString();
    }
}

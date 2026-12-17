package com.dudu.reader.service;

/**
 * MOBI 二进制读取原语：大端无符号整数与 ASCII 串，越界一律返回 0。
 *
 * @author AI-Generated
 */
final class MobiBytes {

    private MobiBytes() {
    }

    /** 读一个无符号字节，越界返回 0 */
    static int u8(byte[] data, int off) {
        return off >= 0 && off < data.length ? data[off] & 0xFF : 0;
    }

    /** 读大端无符号 16 位 */
    static int u16(byte[] data, int off) {
        return (u8(data, off) << 8) | u8(data, off + 1);
    }

    /** 读大端无符号 32 位，用 long 承载避免符号位问题 */
    static long u32(byte[] data, int off) {
        return ((long) u8(data, off) << 24) | ((long) u8(data, off + 1) << 16)
                | ((long) u8(data, off + 2) << 8) | u8(data, off + 3);
    }

    /** 读定长 ASCII 串（按字节直转字符） */
    static String ascii(byte[] data, int off, int len) {
        StringBuilder buf = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            buf.append((char) u8(data, off + i));
        }
        return buf.toString();
    }
}

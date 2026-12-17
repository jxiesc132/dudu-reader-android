package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.List;

/**
 * MOBI 文本解压：PalmDOC LZ77、HUFF/CDIC 字典压缩，以及记录尾部附加数据剥离。
 *
 * @author AI-Generated
 */
final class MobiDecompress {

    /** PalmDOC 单条记录的输出上限，用于预分配 */
    static final int RECORD_EXPECT_MAX = 65536;
    /** 单条记录解压后的安全上限，防止损坏字典链放大成 GB 级数组 */
    private static final int MAX_MERGED = 2 * 1024 * 1024;
    /** 词组递归解压深度上限，防止自引用链死循环 */
    private static final int MAX_DEPTH = 12;
    /** 词组长度字段的 bit15：1 = 明文，0 = 仍需 HUFF 解压 */
    private static final int PHRASE_PLAIN_BIT = 32768;
    private static final int PHRASE_LEN_MASK = 32767;

    private MobiDecompress() {
    }

    /* ───────────────── PalmDOC LZ77 ───────────────── */

    /**
     * PalmDOC LZ77 解压。
     * 0x00 原样、0x01~0x08 字面量段、0x09~0x7F 单字节、
     * 0x80~0xBF 距离-长度对、0xC0~0xFF 空格 + 字符。
     */
    static byte[] palmDoc(byte[] input, int expect) {
        int n = input.length;
        Growable out = new Growable(Math.max(64, expect > 0 ? expect : n * 2));
        for (int i = 0; i < n; i++) {
            int b = input[i] & 0xFF;
            if (b == 0) {
                out.push(0);
            } else if (b <= 8) {
                int end = Math.min(n, i + 1 + b);
                out.ensure(end - i - 1);
                for (int k = i + 1; k < end; k++) {
                    out.write(input[k]);
                }
                i += b;
            } else if (b <= 0x7F) {
                out.push((byte) b);
            } else if (b <= 0xBF) {
                int next = i + 1 < n ? input[i + 1] & 0xFF : 0;
                int pair = (b << 8) | next;
                i++;
                int distance = (pair & 16383) >>> 3;
                int length = (pair & 7) + 3;
                int from = out.length() - distance;
                out.ensure(length);
                for (int k = 0; k < length; k++) {
                    out.write(from + k >= 0 ? out.at(from + k) : 0);
                }
            } else {
                out.ensure(2);
                out.write((byte) 32);
                out.write((byte) (b ^ 0x80));
            }
        }
        return out.toByteArray();
    }

    /* ───────────────── HUFF/CDIC ───────────────── */

    /**
     * HUFF/CDIC 字典解压器。
     *
     * <p>实现对齐 MOBI 规范与 calibre 的 huffcdic.Reader：
     * dict1 每项 uint32 的低 5 位是码长、bit7 是终止标志、>>8 是 maxcode 基数；
     * dict2 是 32 对 (mincode, maxcode)，第 L 对对应码长 L+1；
     * CDIC 头 8..11 是全局累计词条数，偏移表从 16 开始且偏移相对 16；
     * 词条长度 uint16 的 bit15 为 1 表示明文。
     */
    static final class HuffCdic {

        private static final int TABLE1_SIZE = 256;
        private static final int TABLE2_SIZE = 32;
        private static final int HUFF_OFF1 = 8;
        private static final int HUFF_OFF2 = 12;
        private static final int CDIC_HEAD_LEN = 16;
        private static final int CDIC_PHRASES_OFF = 8;
        private static final int CDIC_BITS_OFF = 12;

        private final int[] mCodeLengths = new int[TABLE1_SIZE];
        private final boolean[] mIsTerminal = new boolean[TABLE1_SIZE];
        private final long[] mMaxCodes = new long[TABLE1_SIZE];
        private final long[] mMinCodes2 = new long[TABLE2_SIZE + 1];
        private final long[] mMaxCodes2 = new long[TABLE2_SIZE + 1];
        private final List<byte[]> mPhrases = new ArrayList<>();
        private final List<Boolean> mIsPlain = new ArrayList<>();

        private HuffCdic() {
        }

        /**
         * 从 HUFF 记录与随后的 CDIC 记录建字典。
         *
         * @param pdb        容器
         * @param huffIndex  HUFF 记录号
         * @param numRecords HUFF 起始的记录总数（含 HUFF 自身）
         */
        static HuffCdic build(MobiPdb pdb, int huffIndex, int numRecords) {
            if (huffIndex < 0 || huffIndex >= pdb.recordCount()) {
                return null;
            }
            if (!"HUFF".equals(pdb.asciiIn(huffIndex, 0, 4))) {
                return null;
            }
            HuffCdic huff = new HuffCdic();
            huff.readHuffTable(pdb, huffIndex);
            huff.readPhrases(pdb, huffIndex, numRecords);
            return huff.mPhrases.isEmpty() ? null : huff;
        }

        private void readHuffTable(MobiPdb pdb, int huffIndex) {
            int off1 = (int) pdb.u32In(huffIndex, HUFF_OFF1);
            int off2 = (int) pdb.u32In(huffIndex, HUFF_OFF2);
            for (int i = 0; i < TABLE1_SIZE; i++) {
                long x = pdb.u32In(huffIndex, off1 + i * 4);
                mCodeLengths[i] = (int) (x & 31);
                mIsTerminal[i] = (x & 128) != 0;
                mMaxCodes[i] = x >>> 8;
            }
            for (int i = 0; i < TABLE2_SIZE; i++) {
                mMinCodes2[i + 1] = pdb.u32In(huffIndex, off2 + i * 8);
                mMaxCodes2[i + 1] = pdb.u32In(huffIndex, off2 + i * 8 + 4);
            }
        }

        /** 逐条 CDIC 记录收集词组；phrases 是全局累计条数 */
        private void readPhrases(MobiPdb pdb, int huffIndex, int numRecords) {
            for (int i = 1; i < numRecords; i++) {
                int index = huffIndex + i;
                if (index >= pdb.recordCount()) {
                    break;
                }
                if (!"CDIC".equals(pdb.asciiIn(index, 0, 4))) {
                    break;
                }
                long totalPhrases = pdb.u32In(index, CDIC_PHRASES_OFF);
                int bits = (int) pdb.u32In(index, CDIC_BITS_OFF);
                long slot = 1L << Math.min(bits, 24);
                long remain = totalPhrases - mPhrases.size();
                int count = (int) Math.max(0, Math.min(slot, remain));
                int recLen = pdb.lengthOf(index);
                for (int k = 0; k < count; k++) {
                    int off = pdb.u16In(index, CDIC_HEAD_LEN + k * 2);
                    int pos = CDIC_HEAD_LEN + off;
                    if (pos + 2 > recLen) {
                        break;
                    }
                    int blen = pdb.u16In(index, pos);
                    int length = blen & PHRASE_LEN_MASK;
                    boolean isPlain = (blen & PHRASE_PLAIN_BIT) != 0;
                    mPhrases.add(pdb.slice(index, pos + 2, pos + 2 + length));
                    mIsPlain.add(isPlain);
                }
            }
        }

        /** 解压一条文本记录 */
        byte[] decompress(byte[] input) {
            return walk(input, 0);
        }

        private byte[] walk(byte[] input, int depth) {
            List<byte[]> parts = new ArrayList<>();
            int bitLength = input.length * 8;
            int i = 0;
            while (i < bitLength) {
                long bits = read32Bits(input, i);
                int slot = (int) (bits >>> 24);
                int codeLength = mCodeLengths[slot];
                long maxCode = mMaxCodes[slot];
                if (!mIsTerminal[slot]) {
                    while (codeLength + 1 < mMinCodes2.length
                            && (bits >>> Math.max(0, 32 - codeLength)) < mMinCodes2[codeLength]) {
                        codeLength++;
                    }
                    if (codeLength <= 0 || codeLength >= mMinCodes2.length) {
                        break;
                    }
                    maxCode = mMaxCodes2[codeLength];
                }
                if (codeLength <= 0 || codeLength > 32) {
                    break;
                }
                i += codeLength;
                if (i > bitLength) {
                    break;
                }
                long scaled = codeLength >= 32 ? bits : (bits >>> (32 - codeLength));
                long idx = maxCode - scaled;
                if (idx < 0 || idx >= mPhrases.size()) {
                    break;
                }
                byte[] data = phraseAt((int) idx, depth);
                if (data.length > MAX_MERGED) {
                    break;
                }
                parts.add(data);
            }
            return merge(parts);
        }

        /** 取第 idx 个词组；未解压的递归解压后回填缓存 */
        private byte[] phraseAt(int idx, int depth) {
            if (!mIsPlain.get(idx)) {
                byte[] raw = mPhrases.get(idx);
                mPhrases.set(idx, new byte[0]);
                byte[] decoded = depth >= MAX_DEPTH ? new byte[0] : walk(raw, depth + 1);
                mPhrases.set(idx, decoded);
                mIsPlain.set(idx, Boolean.TRUE);
            }
            return mPhrases.get(idx);
        }

        private static byte[] merge(List<byte[]> parts) {
            int total = 0;
            int kept = 0;
            for (int i = 0; i < parts.size(); i++) {
                int len = parts.get(i).length;
                if (total + len > MAX_MERGED) {
                    break;
                }
                total += len;
                kept++;
            }
            byte[] out = new byte[total];
            int at = 0;
            for (int i = 0; i < kept; i++) {
                byte[] part = parts.get(i);
                System.arraycopy(part, 0, out, at, part.length);
                at += part.length;
            }
            return out;
        }
    }

    /**
     * 从任意 bit 偏移读 32 位（位流跨字节）。
     * 用 40 位窗口 + long 移位实现，等价于 JS 版的浮点除法。
     */
    static long read32Bits(byte[] data, int from) {
        int byteIdx = from >> 3;
        int bitOff = from & 7;
        long b0 = MobiBytes.u8(data, byteIdx);
        long b1 = MobiBytes.u8(data, byteIdx + 1);
        long b2 = MobiBytes.u8(data, byteIdx + 2);
        long b3 = MobiBytes.u8(data, byteIdx + 3);
        long b4 = MobiBytes.u8(data, byteIdx + 4);
        if (bitOff == 0) {
            return (b0 << 24) | (b1 << 16) | (b2 << 8) | b3;
        }
        long v40 = ((b0 << 8) | b1) * 16777216L + ((b2 << 16) | (b3 << 8) | b4);
        return (v40 >>> (8 - bitOff)) & 0xFFFFFFFFL;
    }

    /* ───────────────── 尾部附加数据 ───────────────── */

    /**
     * 去掉每条文本记录尾部的附加数据（多字节重叠 / 索引偏移），否则正文会混入乱码。
     * flags 的 bit0 表示多字节尾部，其余位每置一位就有一条变长尾记录。
     */
    static byte[] removeTrailing(byte[] input, long flags) {
        boolean multibyte = (flags & 1) != 0;
        int count = Long.bitCount(flags >>> 1);
        int end = input.length;
        for (int i = 0; i < count; i++) {
            int len = varLenFromEnd(input, end);
            if (len <= 0 || len > end) {
                break;
            }
            end -= len;
        }
        if (multibyte && end > 0) {
            int len = (input[end - 1] & 3) + 1;
            if (len <= end) {
                end -= len;
            }
        }
        if (end == input.length) {
            return input;
        }
        byte[] out = new byte[Math.max(0, end)];
        System.arraycopy(input, 0, out, 0, out.length);
        return out;
    }

    /** 从尾部读变长整数（尾随记录长度是倒着编码的） */
    private static int varLenFromEnd(byte[] data, int end) {
        int value = 0;
        int start = Math.max(0, end - 4);
        for (int i = start; i < end; i++) {
            int b = data[i] & 0xFF;
            if ((b & 128) != 0) {
                value = 0;
            }
            value = value * 128 + (b & 127);
        }
        return value;
    }

    /* ───────────────── 可增长字节缓冲 ───────────────── */

    /** 预分配 + 按需翻倍，避免上千万次扩容 */
    private static final class Growable {

        private byte[] mBuf;
        private int mLen;

        Growable(int initial) {
            mBuf = new byte[Math.max(64, initial)];
        }

        int length() {
            return mLen;
        }

        byte at(int index) {
            return mBuf[index];
        }

        void ensure(int extra) {
            if (mLen + extra <= mBuf.length) {
                return;
            }
            int cap = mBuf.length;
            while (cap < mLen + extra) {
                cap *= 2;
            }
            byte[] next = new byte[cap];
            System.arraycopy(mBuf, 0, next, 0, mLen);
            mBuf = next;
        }

        void write(byte value) {
            if (mLen >= mBuf.length) {
                ensure(1);
            }
            mBuf[mLen++] = value;
        }

        void push(int value) {
            write((byte) value);
        }

        byte[] toByteArray() {
            byte[] out = new byte[mLen];
            System.arraycopy(mBuf, 0, out, 0, mLen);
            return out;
        }
    }
}

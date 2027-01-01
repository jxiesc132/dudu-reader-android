package com.dudu.reader.service;

/**
 * CCITT 传真压缩解码（ITU-T T.4 / T.6），扫描版 PDF 里最常见的一种图像编码：
 * <ul>
 *   <li>G4（/K -1，MMR 二维编码）—— 绝大多数扫描书都是这种；</li>
 *   <li>G3 1D（/K 0 或 /K 1，一维 MH 编码 + 每行可选 EOL）。</li>
 * </ul>
 * 输出为按行打包的 1 位位图：每字节 8 个像素，高位在前，1 = 墨（黑），0 = 纸（白）。
 * 纯 Java，无 Android 依赖，方便离线自检。
 *
 * @author AI-Generated
 */
public class CcittFax {

    /** 白 / 黑游程的终结码（0~63）与组成码（64~2560），索引即游程长度 */
    private static final String[] WHITE_TERM = {
            "00110101", "000111", "0111", "1000", "1011", "1100", "1110", "1111",
            "10011", "10100", "00111", "01000", "001000", "000011", "110100", "110101",
            "101010", "101011", "0100111", "0001100", "0001000", "0010111", "0000011", "0000100",
            "0101000", "0101011", "0010011", "0100100", "0011000", "00000010", "00000011", "00011010",
            "00011011", "00010010", "00010011", "00010100", "00010101", "00010110", "00010111", "00101000",
            "00101001", "00101010", "00101011", "00101100", "00101101", "00000100", "00000101", "00001010",
            "00001011", "01010010", "01010011", "01010100", "01010101", "00100100", "00100101", "01011000",
            "01011001", "01011010", "01011011", "01001010", "01001011", "00110010", "00110011", "00110100"
    };

    private static final String[] WHITE_MAKEUP = {
            "11011", "10010", "010111", "0110111", "00110110", "00110111", "01100100", "01100101",
            "01101000", "01100111", "011001100", "011001101", "011010010", "011010011", "011010100", "011010101",
            "011010110", "011010111", "011011000", "011011001", "011011010", "011011011", "010011000", "010011001",
            "010011010", "011000", "010011011"
    };

    private static final String[] BLACK_TERM = {
            "0000110111", "010", "11", "10", "011", "0011", "0010", "00011",
            "000101", "000100", "0000100", "0000101", "0000111", "00000100", "00000111", "000011000",
            "0000010111", "0000011000", "0000001000", "00001100111", "00001101000", "00001101100", "00000110111", "00000101000",
            "00000010111", "00000011000", "000011001010", "000011001011", "000011001100", "000011001101", "000001101000", "000001101001",
            "000001101010", "000001101011", "000011010010", "000011010011", "000011010100", "000011010101", "000011010110", "000011010111",
            "000001101100", "000001101101", "000011011010", "000011011011", "000001010100", "000001010101", "000001010110", "000001010111",
            "000001100100", "000001100101", "000001010010", "000001010011", "000000100100", "000000110111", "000000111000", "000000100111",
            "000000101000", "000001011000", "000001011001", "000000101011", "000000101100", "000001011010", "000001100110", "000001100111"
    };

    private static final String[] BLACK_MAKEUP = {
            "0000001111", "000011001000", "000011001001", "000001011011", "000000110011", "000000110100", "000000110101", "0000001101100",
            "0000001101101", "0000001001010", "0000001001011", "0000001001100", "0000001001101", "0000001110010", "0000001110011", "0000001110100",
            "0000001110101", "0000001110110", "0000001110111", "0000001010010", "0000001010011", "0000001010100", "0000001010101", "0000001011010",
            "0000001011011", "0000001100100", "0000001100101"
    };

    /** 白/黑共用的扩展组成码 1792~2560 */
    private static final String[] EXT_MAKEUP = {
            "00000001000", "00000001100", "00000001101", "000000010010", "000000010011", "000000010100",
            "000000010101", "000000010110", "000000010111", "000000011100", "000000011101", "000000011110",
            "000000011111"
    };

    /** 二维模式码：值约定 P=1000 H=1001 V0=0 VR1..3=1..3 VL1..3=-1..-3 */
    private static final int MODE_PASS = 1000;
    private static final int MODE_HORIZ = 1001;

    private static final int WHITE = 0;
    private static final int BLACK = 1;

    /** 前缀树节点：child0/child1 为子节点下标，value 为叶子值（非叶子为 Integer.MIN_VALUE） */
    private static final class Tree {
        int[] child0 = new int[256];
        int[] child1 = new int[256];
        int[] value = new int[256];
        int size = 1;

        Tree() {
            value[0] = Integer.MIN_VALUE;
        }

        void add(String code, int val) {
            int node = 0;
            for (int i = 0; i < code.length(); i++) {
                int bit = code.charAt(i) == '1' ? 1 : 0;
                int next = bit == 0 ? child0[node] : child1[node];
                if (next == 0) {
                    next = size++;
                    if (size > child0.length) {
                        child0 = grow(child0);
                        child1 = grow(child1);
                        value = grow(value);
                    }
                    child0[next] = 0;
                    child1[next] = 0;
                    value[next] = Integer.MIN_VALUE;
                    if (bit == 0) {
                        child0[node] = next;
                    } else {
                        child1[node] = next;
                    }
                }
                node = next;
            }
            value[node] = val;
        }

        private static int[] grow(int[] src) {
            int[] dst = new int[src.length * 2];
            System.arraycopy(src, 0, dst, 0, src.length);
            return dst;
        }
    }

    private static final Tree WHITE_TREE = buildTree(true);
    private static final Tree BLACK_TREE = buildTree(false);
    private static final Tree MODE_TREE = buildModeTree();

    private static Tree buildTree(boolean white) {
        Tree t = new Tree();
        String[] term = white ? WHITE_TERM : BLACK_TERM;
        String[] makeup = white ? WHITE_MAKEUP : BLACK_MAKEUP;
        for (int i = 0; i < term.length; i++) {
            t.add(term[i], i);
        }
        for (int i = 0; i < makeup.length; i++) {
            t.add(makeup[i], (i + 1) * 64);
        }
        for (int i = 0; i < EXT_MAKEUP.length; i++) {
            t.add(EXT_MAKEUP[i], 1792 + i * 64);
        }
        return t;
    }

    private static Tree buildModeTree() {
        Tree t = new Tree();
        // ITU-T T.6 二维模式码
        t.add("1", 0);           // V0
        t.add("011", 1);         // VR1
        t.add("000011", 2);      // VR2
        t.add("0000011", 3);     // VR3
        t.add("010", -1);        // VL1
        t.add("000010", -2);     // VL2
        t.add("0000010", -3);    // VL3
        t.add("001", MODE_HORIZ); // 水平
        t.add("0001", MODE_PASS); // 直通
        return t;
    }

    private CcittFax() {
    }

    /**
     * 解码为按行打包的 1 位位图：每字节 8 像素、高位在前，1 = 墨（黑），0 = 纸（白）。
     * 行宽向上取整到字节。
     *
     * @param data     压缩数据（已去掉 PDF 滤镜外壳）
     * @param width    像素宽（/Columns）
     * @param height   行数（/Height）
     * @param group4   true=G4（K&lt;0），false=G3 一维（K&gt;=0）
     */
    public static byte[] decode(byte[] data, int width, int height, boolean group4) {
        if (width <= 0 || height <= 0 || data == null || data.length == 0) {
            return new byte[0];
        }
        int rowBytes = (width + 7) / 8;
        byte[] out = new byte[rowBytes * height];
        Bits bits = new Bits(data);
        if (group4) {
            decodeG4(bits, out, width, height, rowBytes);
        } else {
            decodeG3(bits, out, width, height, rowBytes);
        }
        return out;
    }

    /**
     * G4（T.6）：二维编码。参考行初始为全白。
     * 每行的「变色点」数组 ref：下标偶数 = 白→黑（黑段开始），奇数 = 黑→白（黑段结束），
     * 位置为像素列号，严格递增。当前行的黑段区间收集在 cur[0..curLen) 里（成对的起止）。
     *
     * 关键细节：b1 的取法跟当前颜色有关——
     * 白段取参考行上「从白变黑」的变色点（偶数下标），黑段取「从黑变白」的变色点（奇数下标），
     * 也就是「位置在 a0 之后、且从该点起颜色与当前颜色相反」的那个点。
     */
    private static void decodeG4(Bits bits, byte[] out, int width, int height, int rowBytes) {
        int[] ref = new int[0];
        int[] cur = new int[width * 2 + 8];
        for (int row = 0; row < height; row++) {
            int a0 = 0;
            int color = WHITE;
            int curLen = 0;
            int guard = 0;
            while (a0 < width && guard++ < 40000) {
                int mode = readMode(bits);
                if (mode == Integer.MIN_VALUE) {
                    return;
                }
                if (mode == MODE_PASS) {
                    // 直通：a0 跳到 b2（参考行 b1 之后的下一个变色点）
                    int b1 = findB1(ref, ref.length, a0, color);
                    int b2 = b1 + 1 < ref.length ? ref[b1 + 1] : width;
                    if (b2 > width) {
                        b2 = width;
                    }
                    if (b2 <= a0) {
                        break;
                    }
                    if (color == BLACK) {
                        addRun(cur, curLen, a0, b2);
                        curLen += 2;
                        fillBlack(out, row, rowBytes, a0, b2);
                    }
                    a0 = b2;
                } else if (mode == MODE_HORIZ) {
                    // 水平：两个游程（当前色 + 反色），各自读一个游程长度
                    int run1 = readRun(bits, color);
                    int run2 = readRun(bits, 1 - color);
                    if (run1 < 0 || run2 < 0) {
                        return;
                    }
                    int a1 = (int) Math.min((long) width, (long) a0 + run1);
                    int a2 = (int) Math.min((long) width, (long) a1 + run2);
                    if (color == BLACK) {
                        if (a1 > a0) {
                            addRun(cur, curLen, a0, a1);
                            curLen += 2;
                            fillBlack(out, row, rowBytes, a0, a1);
                        }
                    } else {
                        if (a2 > a1) {
                            addRun(cur, curLen, a1, a2);
                            curLen += 2;
                            fillBlack(out, row, rowBytes, a1, a2);
                        }
                    }
                    a0 = a2;
                } else {
                    // 垂直：a1 = b1 + mode（V0 为 0），本段颜色不变，之后翻色
                    int b1 = findB1(ref, ref.length, a0, color);
                    int b1pos = b1 < ref.length ? ref[b1] : width;
                    int a1 = b1pos + mode;
                    if (a1 < a0) {
                        a1 = a0;
                    }
                    if (a1 > width) {
                        a1 = width;
                    }
                    if (color == BLACK && a1 > a0) {
                        addRun(cur, curLen, a0, a1);
                        curLen += 2;
                        fillBlack(out, row, rowBytes, a0, a1);
                    }
                    a0 = a1;
                    color = 1 - color;
                }
                if (!bits.hasMore()) {
                    break;
                }
            }
            if (!bits.hasMore()) {
                return;
            }
            ref = changesOf(cur, curLen, width);
        }
    }

    private static void addRun(int[] cur, int at, int from, int to) {
        if (at + 1 >= cur.length) {
            return;
        }
        cur[at] = from;
        cur[at + 1] = to;
    }

    /**
     * 把当前行的黑段区间 [cur[0],cur[1]) [cur[2],cur[3]) ... 整理成变色点数组。
     * 相邻/重叠的区间先合并成连续黑段（同一颜色被拆成多段时，中间那些端点不是真的变色点），
     * 再只保留 0 &lt; x &lt; width 的端点，递增。偶数下标 = 白→黑，奇数下标 = 黑→白。
     */
    private static int[] changesOf(int[] cur, int len, int width) {
        if (len <= 0) {
            return new int[0];
        }
        int pairs = len / 2;
        int[] out = new int[pairs * 2];
        int n = 0;
        int i = 0;
        while (i < pairs) {
            int s = cur[i * 2];
            int e = cur[i * 2 + 1];
            if (e <= s) {
                i++;
                continue;
            }
            // 合并后面与 [s,e) 相邻或重叠的区间
            int j = i + 1;
            while (j < pairs) {
                int s2 = cur[j * 2];
                int e2 = cur[j * 2 + 1];
                if (s2 <= e) {
                    if (e2 > e) {
                        e = e2;
                    }
                    j++;
                } else {
                    break;
                }
            }
            if (s > 0 && s < width) {
                out[n++] = s;
            }
            if (e > 0 && e < width) {
                out[n++] = e;
            }
            i = j;
        }
        int[] trimmed = new int[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    /**
     * 在参考行的变色点里找 b1：位置大于 a0、且从该点起颜色与当前颜色相反的第一个变色点。
     * 下标偶数 = 黑段开始（白→黑），奇数 = 黑段结束（黑→白）。
     * 返回数组下标，找不到返回 ref.length。
     */
    private static int findB1(int[] ref, int n, int a0, int color) {
        for (int i = 0; i < n; i++) {
            if (ref[i] <= a0) {
                continue;
            }
            boolean startsBlack = (i % 2) == 0;
            if (color == WHITE && startsBlack) {
                return i;
            }
            if (color == BLACK && !startsBlack) {
                return i;
            }
        }
        return n;
    }

    private static void fillBlack(byte[] out, int row, int rowBytes, int from, int to) {
        int base = row * rowBytes;
        for (int x = from; x < to; x++) {
            out[base + (x >> 3)] |= (byte) (0x80 >> (x & 7));
        }
    }

    /** G3 一维（T.4 MH）：每行一串白/黑交替的游程，行首可选 EOL（≥11 个 0 + 1） */
    private static void decodeG3(Bits bits, byte[] out, int width, int height, int rowBytes) {
        for (int row = 0; row < height; row++) {
            skipEol(bits);
            int x = 0;
            int color = WHITE;
            int guard = 0;
            while (x < width && guard++ < 40000) {
                int run = readRun(bits, color);
                if (run < 0) {
                    return;
                }
                int to = (int) Math.min(width, (long) x + run);
                if (color == BLACK && to > x) {
                    fillBlack(out, row, rowBytes, x, to);
                }
                x = to;
                color = 1 - color;
                if (!bits.hasMore()) {
                    break;
                }
            }
        }
    }

    private static void skipEol(Bits bits) {
        int zeros = 0;
        while (true) {
            int save = bits.pos();
            int b = bits.read();
            if (b < 0) {
                return;
            }
            if (b == 0) {
                zeros++;
                continue;
            }
            if (zeros >= 11) {
                return; // 刚读掉 EOL 的那个 1
            }
            bits.seek(save);
            return;
        }
    }

    /** 读一个游程（先读组成码 64 的倍数，再读终结码 0~63 并相加） */
    private static int readRun(Bits bits, int color) {
        Tree tree = color == BLACK ? BLACK_TREE : WHITE_TREE;
        int total = 0;
        while (true) {
            int node = 0;
            int guard = 0;
            while (guard++ < 20) {
                int b = bits.read();
                if (b < 0) {
                    return -1;
                }
                node = b == 0 ? tree.child0[node] : tree.child1[node];
                if (node == 0) {
                    return -1;
                }
                if (tree.value[node] != Integer.MIN_VALUE) {
                    break;
                }
            }
            int v = tree.value[node];
            if (v == Integer.MIN_VALUE) {
                return -1;
            }
            total += v;
            if (v < 64) {
                return total; // 终结码，游程结束
            }
        }
    }

    /** 读一个二维模式码；码流结束/损坏返回 Integer.MIN_VALUE */
    private static int readMode(Bits bits) {
        int node = 0;
        for (int i = 0; i < 16; i++) {
            int b = bits.read();
            if (b < 0) {
                return Integer.MIN_VALUE;
            }
            node = b == 0 ? MODE_TREE.child0[node] : MODE_TREE.child1[node];
            if (node == 0) {
                return Integer.MIN_VALUE;
            }
            int v = MODE_TREE.value[node];
            if (v != Integer.MIN_VALUE) {
                return v;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** 位读取器：高位在前，越界返回 -1 */
    private static final class Bits {
        private final byte[] mData;
        private int mBit;

        Bits(byte[] data) {
            mData = data;
        }

        int read() {
            int byteIdx = mBit >> 3;
            if (byteIdx >= mData.length) {
                return -1;
            }
            int bit = (mData[byteIdx] >> (7 - (mBit & 7))) & 1;
            mBit++;
            return bit;
        }

        boolean hasMore() {
            return (mBit >> 3) < mData.length;
        }

        int pos() {
            return mBit;
        }

        void seek(int bit) {
            mBit = bit;
        }
    }
}

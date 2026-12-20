package com.dudu.reader.service;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * MOBI / AZW3 解析：PDB 容器 + PalmDOC LZ77 / HUFF-CDIC 解压 + HTML 转纯文本。
 *
 * <p>覆盖 compression 1（不压缩）/ 2（PalmDOC）/ 17480（HUFF-CDIC）；
 * 双格式合订本按 EXTH 121 切到 KF8 段读取；带 DRM 的文件直接报错。
 * 目录优先用 &lt;a filepos&gt; 规范锚点，其次 h1~h6，最后文末镜像目录页反查。
 *
 * @author AI-Generated
 */
public final class MobiParser {

    /** MOBI 的 encoding 只允许 1252 与 65001 两种 */
    private static final long ENCODING_UTF8 = 65001L;
    private static final String PDB_TYPE_BOOK = "BOOK";
    private static final int TEXT_BLOCK_MAX = 256 * 1024 * 1024;

    private MobiParser() {
    }

    /** 解析结果：正文 + 书名 + 章节锚点 + 格式 + 提示 */
    public static final class Result {
        public final String mText;
        public final String mTitle;
        public final List<BookParser.Heading> mHeadings;
        public final boolean mIsKf8;
        public final List<String> mWarnings;

        Result(String text, String title, List<BookParser.Heading> headings,
               boolean isKf8, List<String> warnings) {
            mText = text;
            mTitle = title;
            mHeadings = headings;
            mIsKf8 = isKf8;
            mWarnings = warnings;
        }
    }

    /** 是否为本解析器支持的扩展名 */
    public static boolean isMobi(String fileName) {
        String ext = BookParser.extOf(fileName);
        return "mobi".equals(ext) || "azw".equals(ext) || "azw3".equals(ext) || "prc".equals(ext);
    }

    /**
     * 解析一本 MOBI / AZW3。
     *
     * @param file     整本文件
     * @param fileName 用于兜底书名
     * @throws IllegalStateException 文件损坏、带 DRM 或压缩方式不支持
     */
    public static Result parse(File file, String fileName) {
        byte[] data;
        try {
            data = readAll(file);
        } catch (IOException e) {
            throw new IllegalStateException("MOBI 读取失败", e);
        }
        return parse(data, fileName);
    }

    /** 解析已在内存里的整本文件 */
    public static Result parse(byte[] data, String fileName) {
        MobiPdb pdb = MobiPdb.read(data);
        if (pdb == null) {
            throw new IllegalStateException("不是有效的 MOBI 文件（记录表异常）");
        }
        if (!PDB_TYPE_BOOK.equals(pdb.type())) {
            throw new IllegalStateException("不是 MOBI 电子书（PDB type=" + pdb.type() + "）");
        }
        MobiHeader header = MobiHeader.read(pdb, 0);
        if (header == null) {
            throw new IllegalStateException("缺少 MOBI 头，文件可能损坏");
        }
        List<String> warnings = new ArrayList<>();
        if (header.encryption() != 0) {
            throw new IllegalStateException("这本 MOBI/AZW3 带 DRM 加密（encryption="
                    + header.encryption() + "），本地无法解密。请用已授权的阅读器导出，或改用 EPUB / TXT");
        }

        int hdrRec = 0;
        int boundary = header.boundary();
        if (boundary > 0 && boundary < pdb.recordCount()) {
            MobiHeader kf8 = MobiHeader.read(pdb, boundary);
            if (kf8 != null) {
                if (kf8.encryption() != 0) {
                    throw new IllegalStateException("这本 MOBI 的 KF8 段带 DRM 加密（encryption="
                            + kf8.encryption() + "），本地无法解密");
                }
                if (kf8.numTextRecords() > 0 && kf8.textLength() > 0) {
                    hdrRec = boundary;
                    header = kf8;
                    warnings.add("双格式 MOBI，已读取 KF8 段（正文更完整）");
                }
            }
        }

        int numText = header.numTextRecords();
        if (numText <= 0 || numText > pdb.recordCount() - hdrRec - 1) {
            throw new IllegalStateException("MOBI 记录表异常（文本记录数 " + numText + "）");
        }

        byte[] merged = readText(pdb, hdrRec, header, warnings);
        String raw = decodeBytes(merged, header.encoding());
        merged = null;

        String title = readTitle(pdb, hdrRec, header);
        if (title.isEmpty()) {
            title = stripExtension(fileName);
        }
        MobiText.Result out = MobiText.toText(raw);
        List<BookParser.Heading> headings = out.mHeadings;
        if (headings.size() < 2 && out.mAnchors.isEmpty()) {
            List<BookParser.Heading> mirrored = MobiText.headingsFromMirrorToc(out.mText);
            if (mirrored != null) {
                headings = mirrored;
                warnings.add("正文无标题标签，已按文末目录页还原章节");
            }
        }
        // 既没有 h 标签也没有 filepos 锚点（老式 PalmDOC 转换件常见）：正文里只剩
        // 一行行纯文本，交回上层用 toc-parser 的行首规则切章，否则整本只能算一章。
        if (headings.isEmpty()) {
            warnings.add("正文无标题标签与规范锚点，改用行首规则识别章节");
        }
        return new Result(out.mText, title, headings, header.isKf8(), warnings);
    }

    /** 逐条解压并拼接正文；总量超限视为损坏 */
    private static byte[] readText(MobiPdb pdb, int hdrRec, MobiHeader header, List<String> warnings) {
        Decompressor decompressor = buildDecompressor(pdb, header, warnings);
        int expect = (int) Math.min(MobiDecompress.RECORD_EXPECT_MAX, header.textLength());
        List<byte[]> pieces = new ArrayList<>();
        long total = 0;
        for (int i = 0; i < header.numTextRecords(); i++) {
            int index = hdrRec + 1 + i;
            int start = pdb.startOf(index);
            int end = pdb.endOf(index);
            if (start < 0 || end <= start) {
                break;
            }
            byte[] raw = pdb.slice(index, 0, end - start);
            byte[] stripped = MobiDecompress.removeTrailing(raw, header.trailingFlags());
            byte[] piece = decompressor.apply(stripped, expect);
            pieces.add(piece);
            total += piece.length;
            if (total > TEXT_BLOCK_MAX) {
                throw new IllegalStateException(
                        "MOBI 解压结果异常（超过 256MB），文件可能损坏或使用了不支持的压缩字典");
            }
        }
        if (total == 0) {
            throw new IllegalStateException("MOBI 正文为空，文件可能已损坏");
        }
        byte[] out = new byte[(int) total];
        int at = 0;
        for (byte[] piece : pieces) {
            System.arraycopy(piece, 0, out, at, piece.length);
            at += piece.length;
        }
        return out;
    }

    private static Decompressor buildDecompressor(MobiPdb pdb, MobiHeader header, List<String> warnings) {
        int compression = header.compression();
        if (compression == MobiHeader.COMPRESSION_NONE) {
            return (input, expect) -> input;
        }
        if (compression == MobiHeader.COMPRESSION_PALMDOC) {
            return MobiDecompress::palmDoc;
        }
        if (compression == MobiHeader.COMPRESSION_HUFFCDIC) {
            MobiDecompress.HuffCdic huff = MobiDecompress.HuffCdic.build(
                    pdb, header.huffcdic(), header.numHuffcdic());
            if (huff == null) {
                throw new IllegalStateException("HUFF/CDIC 字典缺失或损坏，无法解压正文");
            }
            warnings.add("HUFF/CDIC 压缩，已按内置字典解码");
            return (input, expect) -> huff.decompress(input);
        }
        throw new IllegalStateException("不支持的压缩方式（compression=" + compression + "）");
    }

    /** 单条记录解压函数 */
    private interface Decompressor {
        byte[] apply(byte[] input, int expect);
    }

    /** 书名必须从当前 header 所在的那条记录读：KF8 段的 titleOffset 相对它自己的 rec0 */
    private static String readTitle(MobiPdb pdb, int hdrRec, MobiHeader header) {
        int length = header.titleLength();
        int offset = header.titleOffset();
        if (length <= 0 || offset < 0) {
            return "";
        }
        byte[] bytes = pdb.slice(hdrRec, offset, offset + length);
        if (bytes.length == 0) {
            return "";
        }
        return MobiText.cleanTitle(decodeBytes(bytes, header.encoding()));
    }

    /** MOBI 的 encoding 只有 1252 与 65001 两种；中文书几乎都是 65001 */
    private static String decodeBytes(byte[] bytes, long encoding) {
        if (encoding == ENCODING_UTF8) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        char[] out = new char[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            out[i] = (char) (bytes[i] & 0xFF);
        }
        return new String(out);
    }

    private static String stripExtension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot <= 0 ? fileName : fileName.substring(0, dot);
    }

    private static byte[] readAll(File file) throws IOException {
        long size = file.length();
        if (size <= 0 || size > Integer.MAX_VALUE) {
            throw new IOException("文件大小异常：" + size);
        }
        byte[] data = new byte[(int) size];
        try (InputStream in = new FileInputStream(file)) {
            int off = 0;
            while (off < data.length) {
                int len = in.read(data, off, data.length - off);
                if (len < 0) {
                    break;
                }
                off += len;
            }
            if (off == data.length) {
                return data;
            }
            byte[] shorter = new byte[off];
            System.arraycopy(data, 0, shorter, 0, off);
            return shorter;
        }
    }
}

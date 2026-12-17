package com.dudu.reader.service;

/**
 * MOBI 头部记录（rec0 或双格式合订本里 KF8 段的 rec0）字段解析。
 * 所有偏移都是「记录内绝对偏移」，EXTH 紧随 MOBI 头之后。
 *
 * @author AI-Generated
 */
final class MobiHeader {

    private static final int COMPRESSION_OFF = 0;
    private static final int TEXT_LENGTH_OFF = 4;
    private static final int NUM_TEXT_RECORDS_OFF = 8;
    private static final int ENCRYPTION_OFF = 12;
    private static final int MOBI_MAGIC_OFF = 16;
    private static final int MOBI_LENGTH_OFF = 20;
    private static final int ENCODING_OFF = 28;
    private static final int VERSION_OFF = 36;
    private static final int TITLE_OFFSET_OFF = 84;
    private static final int TITLE_LENGTH_OFF = 88;
    private static final int HUFFCDIC_OFF = 112;
    private static final int NUM_HUFFCDIC_OFF = 116;
    private static final int EXTH_FLAGS_OFF = 128;
    private static final int TRAILING_FLAGS_OFF = 240;

    private static final int EXTH_MAGIC_GAP = 16;
    private static final int EXTH_FLAG_PRESENT = 64;
    private static final int EXTH_HEAD_LEN = 12;
    private static final int EXTH_ITEM_HEAD_LEN = 8;
    private static final int EXTH_TYPE_BOUNDARY = 121;
    private static final int BOUNDARY_NONE = -1;

    /** 压缩方式：不压缩 / PalmDOC LZ77 / HUFF-CDIC */
    static final int COMPRESSION_NONE = 1;
    static final int COMPRESSION_PALMDOC = 2;
    static final int COMPRESSION_HUFFCDIC = 17480;

    private final int mCompression;
    private final long mTextLength;
    private final int mNumTextRecords;
    private final int mEncryption;
    private final long mEncoding;
    private final long mVersion;
    private final int mTitleOffset;
    private final int mTitleLength;
    private final int mHuffcdic;
    private final int mNumHuffcdic;
    private final long mTrailingFlags;
    private final int mBoundary;

    private MobiHeader(int compression, long textLength, int numTextRecords, int encryption,
                       long encoding, long version, int titleOffset, int titleLength,
                       int huffcdic, int numHuffcdic, long trailingFlags, int boundary) {
        mCompression = compression;
        mTextLength = textLength;
        mNumTextRecords = numTextRecords;
        mEncryption = encryption;
        mEncoding = encoding;
        mVersion = version;
        mTitleOffset = titleOffset;
        mTitleLength = titleLength;
        mHuffcdic = huffcdic;
        mNumHuffcdic = numHuffcdic;
        mTrailingFlags = trailingFlags;
        mBoundary = boundary;
    }

    /**
     * 读一条头部记录。缺 MOBI 魔数返回 null。
     *
     * @param pdb   容器
     * @param index 头部记录号
     */
    static MobiHeader read(MobiPdb pdb, int index) {
        if (!"MOBI".equals(pdb.asciiIn(index, MOBI_MAGIC_OFF, 4))) {
            return null;
        }
        int compression = pdb.u16In(index, COMPRESSION_OFF);
        long textLength = pdb.u32In(index, TEXT_LENGTH_OFF);
        int numTextRecords = pdb.u16In(index, NUM_TEXT_RECORDS_OFF);
        int encryption = pdb.u16In(index, ENCRYPTION_OFF);
        long mobiLength = pdb.u32In(index, MOBI_LENGTH_OFF);
        long encoding = pdb.u32In(index, ENCODING_OFF);
        long version = pdb.u32In(index, VERSION_OFF);
        int titleOffset = (int) pdb.u32In(index, TITLE_OFFSET_OFF);
        int titleLength = (int) pdb.u32In(index, TITLE_LENGTH_OFF);
        int huffcdic = (int) pdb.u32In(index, HUFFCDIC_OFF);
        int numHuffcdic = (int) pdb.u32In(index, NUM_HUFFCDIC_OFF);
        long exthFlags = pdb.u32In(index, EXTH_FLAGS_OFF);
        long trailingFlags = pdb.u32In(index, TRAILING_FLAGS_OFF);
        int boundary = (exthFlags & EXTH_FLAG_PRESENT) != 0
                ? readBoundary(pdb, index, (int) mobiLength)
                : BOUNDARY_NONE;
        return new MobiHeader(compression, textLength, numTextRecords, encryption, encoding,
                version, titleOffset, titleLength, huffcdic, numHuffcdic, trailingFlags, boundary);
    }

    /** 扫 EXTH，取 type 121（双格式合订本的 KF8 段起始记录号） */
    private static int readBoundary(MobiPdb pdb, int index, int mobiLength) {
        int exthOff = EXTH_MAGIC_GAP + mobiLength;
        if (!"EXTH".equals(pdb.asciiIn(index, exthOff, 4))) {
            return BOUNDARY_NONE;
        }
        long count = pdb.u32In(index, exthOff + 8);
        int recLen = pdb.lengthOf(index);
        int pos = exthOff + EXTH_HEAD_LEN;
        for (long i = 0; i < count; i++) {
            if (pos + EXTH_ITEM_HEAD_LEN > recLen) {
                break;
            }
            long type = pdb.u32In(index, pos);
            long len = pdb.u32In(index, pos + 4);
            if (len < EXTH_ITEM_HEAD_LEN) {
                break;
            }
            if (type == EXTH_TYPE_BOUNDARY) {
                long value = pdb.u32In(index, pos + 8);
                if (value > 0 && value < pdb.recordCount()) {
                    return (int) value;
                }
            }
            pos += (int) len;
        }
        return BOUNDARY_NONE;
    }

    int compression() {
        return mCompression;
    }

    long textLength() {
        return mTextLength;
    }

    int numTextRecords() {
        return mNumTextRecords;
    }

    int encryption() {
        return mEncryption;
    }

    long encoding() {
        return mEncoding;
    }

    long version() {
        return mVersion;
    }

    int titleOffset() {
        return mTitleOffset;
    }

    int titleLength() {
        return mTitleLength;
    }

    int huffcdic() {
        return mHuffcdic;
    }

    int numHuffcdic() {
        return mNumHuffcdic;
    }

    long trailingFlags() {
        return mTrailingFlags;
    }

    int boundary() {
        return mBoundary;
    }

    boolean isKf8() {
        return mVersion >= 8;
    }
}

package com.dudu.reader.service;

/**
 * PalmDB（PDB）容器：记录表与记录切片。MOBI / AZW3 都是这个容器。
 *
 * @author AI-Generated
 */
final class MobiPdb {

    private static final int NAME_LEN = 32;
    private static final int TYPE_OFF = 60;
    private static final int NUM_RECORDS_OFF = 76;
    private static final int RECORD_TABLE_OFF = 78;
    private static final int RECORD_ENTRY_LEN = 8;

    private final byte[] mData;
    private final int[] mStarts;

    private MobiPdb(byte[] data, int[] starts) {
        mData = data;
        mStarts = starts;
    }

    /**
     * 读记录表。记录数异常或表越界时返回 null。
     *
     * @param data 整本文件
     */
    static MobiPdb read(byte[] data) {
        if (data == null || data.length < RECORD_TABLE_OFF) {
            return null;
        }
        int numRecords = MobiBytes.u16(data, NUM_RECORDS_OFF);
        if (numRecords <= 0 || RECORD_TABLE_OFF + numRecords * RECORD_ENTRY_LEN > data.length) {
            return null;
        }
        int[] starts = new int[numRecords];
        for (int i = 0; i < numRecords; i++) {
            long start = MobiBytes.u32(data, RECORD_TABLE_OFF + i * RECORD_ENTRY_LEN);
            if (start < 0 || start > data.length) {
                return null;
            }
            starts[i] = (int) start;
        }
        return new MobiPdb(data, starts);
    }

    int recordCount() {
        return mStarts.length;
    }

    /** PDB 类型标识，正常电子书为 "BOOK" */
    String type() {
        return MobiBytes.ascii(mData, TYPE_OFF, 4);
    }

    /** 记录起始偏移，越界返回 -1 */
    int startOf(int index) {
        return index >= 0 && index < mStarts.length ? mStarts[index] : -1;
    }

    /** 记录结束偏移（下一条记录起点或文件末尾），越界返回 -1 */
    int endOf(int index) {
        if (index < 0 || index >= mStarts.length) {
            return -1;
        }
        return index + 1 < mStarts.length ? mStarts[index + 1] : mData.length;
    }

    /** 记录长度，越界返回 0 */
    int lengthOf(int index) {
        int start = startOf(index);
        int end = endOf(index);
        return start < 0 || end < start ? 0 : end - start;
    }

    /** 记录内单字节读取（相对记录起点） */
    int u8In(int index, int off) {
        int start = startOf(index);
        return start < 0 ? 0 : MobiBytes.u8(mData, start + off);
    }

    /** 记录内大端 16 位读取 */
    int u16In(int index, int off) {
        int start = startOf(index);
        return start < 0 ? 0 : MobiBytes.u16(mData, start + off);
    }

    /** 记录内大端 32 位读取 */
    long u32In(int index, int off) {
        int start = startOf(index);
        return start < 0 ? 0 : MobiBytes.u32(mData, start + off);
    }

    /** 记录内 ASCII 读取 */
    String asciiIn(int index, int off, int len) {
        int start = startOf(index);
        return start < 0 ? "" : MobiBytes.ascii(mData, start + off, len);
    }

    /** 拷出记录的一段字节；越界自动夹紧 */
    byte[] slice(int index, int from, int to) {
        int start = startOf(index);
        int end = endOf(index);
        if (start < 0 || end <= start) {
            return new byte[0];
        }
        int begin = start + Math.max(0, from);
        int stop = start + Math.min(end - start, Math.max(0, to));
        if (stop <= begin) {
            return new byte[0];
        }
        byte[] out = new byte[stop - begin];
        System.arraycopy(mData, begin, out, 0, out.length);
        return out;
    }
}

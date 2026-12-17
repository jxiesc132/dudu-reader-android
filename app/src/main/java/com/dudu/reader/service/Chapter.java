package com.dudu.reader.service;

/** 章节索引：标题 + 全文字符起止偏移 */
public class Chapter {
    public final String mTitle;
    public final int mCharStart;
    public final int mCharEnd;
    public Chapter(String title, int charStart, int charEnd) {
        mTitle = title;
        mCharStart = charStart;
        mCharEnd = charEnd;
    }
    @Override
    public String toString() {
        return mTitle + "[" + mCharStart + "," + mCharEnd + "]";
    }
}

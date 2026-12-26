package com.dudu.reader.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 字典释义：内置精简表打底，可再导入完整字典包覆盖。
 * 完整字典包格式为 DUDU_DICT_V1 头 + 每行「字|拼音|部首|笔画|释义」。
 * 完整包（xinhua.dat）之外还有一份补充包（supplement.dat）与字形表（glyph.dat）：
 * 补充包收新华字典没收录、拼音表里有读音的字；字形表只存部首笔画，给查字弹窗兜底。
 *
 * @author AI-Generated
 */
public class DictData {

    /** 完整字典包文件头 */
    public static final String MAGIC = "DUDU_DICT_V1";
    /** 完整字典包文件名（assets/dict 下） */
    public static final String PACK_NAME = "dict/xinhua.dat";
    /** 补充字典包：拼音表有读音但新华字典没收录的字 */
    public static final String SUPPLEMENT_NAME = "dict/supplement.dat";
    /** 字形表：字|部首|笔画 */
    public static final String GLYPH_NAME = "dict/glyph.dat";

    /** 释义来源：完整字典包 */
    public static final int SOURCE_FULL = 0;
    /** 释义来源：补充字典包 */
    public static final int SOURCE_SUPPLEMENT = 1;
    /** 释义来源：内置精简表 */
    public static final int SOURCE_BUILTIN = 2;
    /** 释义来源：无（只有字形信息） */
    public static final int SOURCE_NONE = 3;

    /** 一个字的释义 */
    public static class Entry {
        public final String mChar;
        public final String mPinyin;
        public final String mRadical;
        public final String mStrokes;
        public final String mDef;
        public final List<String> mWords;

        Entry(String ch, String pinyin, String radical, String strokes, String def, List<String> words) {
            mChar = ch;
            mPinyin = pinyin;
            mRadical = radical;
            mStrokes = strokes;
            mDef = def;
            mWords = words;
        }
    }

    private final DataLoader mLoader;
    private Map<Character, Entry> mBuiltin;
    private Map<Character, Entry> mFull;
    private Map<Character, Entry> mSupplement;
    private Map<Character, String[]> mGlyph;
    private boolean mIsLoaded = false;

    public DictData(DataLoader loader) {
        mLoader = loader;
    }

    private synchronized void ensure() {
        if (mIsLoaded) {
            return;
        }
        mBuiltin = new HashMap<>();
        String raw = mLoader.read("dict/char_defs.txt");
        if (raw != null) {
            for (String line : raw.split("\n")) {
                Entry entry = parseBuiltin(line);
                if (entry != null) {
                    mBuiltin.putIfAbsent(entry.mChar.charAt(0), entry);
                }
            }
        }
        mFull = parsePack(mLoader.read(PACK_NAME));
        mSupplement = parsePack(mLoader.read(SUPPLEMENT_NAME));
        mGlyph = parseGlyph(mLoader.read(GLYPH_NAME));
        fillGlyphInfo(mFull);
        fillGlyphInfo(mSupplement);
        if (!mFull.isEmpty()) {
            mergeBuiltinWords();
        }
        mIsLoaded = true;
    }

    /** 完整包里部首为空的行，用字形表补上部首与笔画 */
    private void fillGlyphInfo(Map<Character, Entry> map) {
        for (Map.Entry<Character, Entry> item : map.entrySet()) {
            Entry entry = item.getValue();
            if (!entry.mRadical.isEmpty()) {
                continue;
            }
            String[] glyph = mGlyph.get(item.getKey());
            if (glyph == null) {
                continue;
            }
            item.setValue(new Entry(entry.mChar, entry.mPinyin, glyph[0], glyph[1],
                    entry.mDef, entry.mWords));
        }
    }

    /** 完整包没有例词，内置表里有的字把例词并进来 */
    private void mergeBuiltinWords() {
        for (Map.Entry<Character, Entry> item : mFull.entrySet()) {
            Entry full = item.getValue();
            Entry builtin = mBuiltin.get(item.getKey());
            if (full.mWords.isEmpty() && builtin != null && !builtin.mWords.isEmpty()) {
                item.setValue(new Entry(full.mChar, full.mPinyin, full.mRadical, full.mStrokes,
                        full.mDef, builtin.mWords));
            }
        }
    }

    private static Entry parseBuiltin(String line) {
        if (line == null || line.isEmpty()) {
            return null;
        }
        String[] parts = line.split("\\|", 5);
        if (parts.length < 5 || parts[0].isEmpty()) {
            return null;
        }
        List<String> words = new ArrayList<>();
        for (String word : parts[4].split("\\s+")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return new Entry(parts[0], parts[1], parts[2], "", parts[3], words);
    }

    /** 解析完整字典包，格式不对时返回空表 */
    private static Map<Character, Entry> parsePack(String text) {
        Map<Character, Entry> map = new HashMap<>();
        if (text == null || !text.startsWith(MAGIC)) {
            return map;
        }
        String[] lines = text.split("\n");
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\|", 5);
            if (parts.length < 5 || parts[0].isEmpty()) {
                continue;
            }
            char ch = parts[0].charAt(0);
            String pinyin = parts[1].replace('ɡ', 'g');
            String def = parts[4].replace('～', ch);
            map.put(ch, new Entry(parts[0], pinyin, parts[2], parts[3], def, Collections.emptyList()));
        }
        return map;
    }

    /** 解析字形表「字|部首|笔画」，格式不对时返回空表 */
    private static Map<Character, String[]> parseGlyph(String text) {
        Map<Character, String[]> map = new HashMap<>();
        if (text == null) {
            return map;
        }
        for (String line : text.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\|", 3);
            if (parts.length < 3 || parts[0].isEmpty()) {
                continue;
            }
            map.put(parts[0].charAt(0), new String[]{parts[1], parts[2]});
        }
        return map;
    }

    /** 预加载字典：放到后台线程调用，避免首次查字义时卡顿 */
    public void warmUp() {
        ensure();
    }

    /** 是否已导入完整字典包 */
    public boolean hasFullPack() {
        ensure();
        return !mFull.isEmpty();
    }

    /** 完整字典包收录字数 */
    public int fullPackSize() {
        ensure();
        return mFull.size();
    }

    /** 补充字典包收录字数 */
    public int supplementSize() {
        ensure();
        return mSupplement.size();
    }

    /** 字形表收录字数 */
    public int glyphSize() {
        ensure();
        return mGlyph.size();
    }

    /** 内置精简表收录字数 */
    public int builtinSize() {
        ensure();
        return mBuiltin.size();
    }

    /** 查释义：完整包 → 补充包 → 内置精简表；都没有返回 null */
    public Entry lookup(char ch) {
        ensure();
        Entry entry = mFull.get(ch);
        if (entry == null) {
            entry = mSupplement.get(ch);
        }
        return entry != null ? entry : mBuiltin.get(ch);
    }

    /** 该字是否有释义（不含只有字形的情况） */
    public boolean hasDef(char ch) {
        return lookup(ch) != null;
    }

    /** 释义来源：SOURCE_FULL / SOURCE_SUPPLEMENT / SOURCE_BUILTIN / SOURCE_NONE */
    public int sourceOf(char ch) {
        ensure();
        if (mFull.containsKey(ch)) {
            return SOURCE_FULL;
        }
        if (mSupplement.containsKey(ch)) {
            return SOURCE_SUPPLEMENT;
        }
        return mBuiltin.containsKey(ch) ? SOURCE_BUILTIN : SOURCE_NONE;
    }

    /** 该释义是否来自完整字典包 */
    public boolean isFromFullPack(char ch) {
        ensure();
        return mFull.containsKey(ch);
    }

    /** 字形信息「部首|笔画」，没收录返回 null */
    public String[] glyphOf(char ch) {
        ensure();
        return mGlyph.get(ch);
    }
}

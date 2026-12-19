package com.dudu.reader.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 字典释义：内置精简表打底，可再导入完整字典包覆盖。
 * 完整字典包格式为 DUDU_DICT_V1 头 + 每行「字|拼音|部首|笔画|释义」。
 *
 * @author AI-Generated
 */
public class DictData {

    /** 完整字典包文件头 */
    public static final String MAGIC = "DUDU_DICT_V1";
    /** 完整字典包文件名（assets/dict 下） */
    public static final String PACK_NAME = "dict/xinhua.dat";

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
        if (!mFull.isEmpty()) {
            mergeBuiltinWords();
        }
        mIsLoaded = true;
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

    /** 内置精简表收录字数 */
    public int builtinSize() {
        ensure();
        return mBuiltin.size();
    }

    /** 查释义：完整字典优先，回落到内置精简表；都没有返回 null */
    public Entry lookup(char ch) {
        ensure();
        Entry entry = mFull.get(ch);
        return entry != null ? entry : mBuiltin.get(ch);
    }

    /** 该释义是否来自完整字典包 */
    public boolean isFromFullPack(char ch) {
        ensure();
        return mFull.containsKey(ch);
    }
}

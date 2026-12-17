package com.dudu.reader.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 拼音字典：单字主读音、生僻等级、多音候选、词组定音表、上下文规则。
 * 数据文件由 tools/export-dict.js 从小程序源数据导出，格式：
 * dict.txt 每行「拼音|该读音的汉字串」，levels.txt 按 CJK 基本区码点顺序存 0~3，
 * multi.txt 每行「汉字|候选读音」，words.txt 每行「词|逐字拼音」，context_rules.txt 制表符分隔。
 * 首次查询时整体解析一次，之后按字查表。
 */
public class PinyinData {

    public static class WordEntry {
        public final String mWord;
        public final String[] mPinyins;

        public WordEntry(String word, String[] pinyins) {
            mWord = word;
            mPinyins = pinyins;
        }
    }

    public static class ContextRule {
        public final Pattern mRe;
        public final int mAt;
        public final String mPinyin;

        public ContextRule(Pattern re, int at, String pinyin) {
            mRe = re;
            mAt = at;
            mPinyin = pinyin;
        }
    }

    private final DataLoader mLoader;
    private Map<Character, String> mCharIndex;
    private Map<Character, String[]> mMultiIndex;
    private Map<Character, List<WordEntry>> mWordIndex;
    private List<ContextRule> mContextRules;
    private String mLevels = "";
    private String mExt3 = "";
    private boolean mIsLoaded = false;

    public PinyinData(DataLoader loader) {
        mLoader = loader;
    }

    private synchronized void ensure() {
        if (mIsLoaded) {
            return;
        }
        mCharIndex = new HashMap<>();
        mMultiIndex = new HashMap<>();
        mWordIndex = new HashMap<>();
        mContextRules = new ArrayList<>();

        // 单字主读音：先出现的读音优先
        String dict = mLoader.read("dict.txt");
        if (dict != null) {
            for (String line : dict.split("\n")) {
                int bar = line.indexOf('|');
                if (bar < 1) {
                    continue;
                }
                String py = line.substring(0, bar);
                String chars = line.substring(bar + 1);
                for (int j = 0; j < chars.length(); j++) {
                    mCharIndex.putIfAbsent(chars.charAt(j), py);
                }
            }
        }
        String multi = mLoader.read("multi.txt");
        if (multi != null) {
            for (String line : multi.split("\n")) {
                int bar = line.indexOf('|');
                if (bar < 1 || line.isEmpty()) {
                    continue;
                }
                mMultiIndex.put(line.charAt(0), line.substring(bar + 1).split(" "));
            }
        }
        // 词组表：自动生成在前，人工表覆盖同名词条
        Map<String, String[]> wordMap = new LinkedHashMap<>();
        String words = mLoader.read("words.txt");
        if (words != null) {
            for (String line : words.split("\n")) {
                int bar = line.indexOf('|');
                if (bar < 1) {
                    continue;
                }
                String[] pys = line.substring(bar + 1).split(" ");
                if (pys.length != bar) {
                    continue;
                }
                wordMap.put(line.substring(0, bar), pys);
            }
        }
        String manual = mLoader.read("manual_words.txt");
        if (manual != null) {
            for (String line : manual.split("\n")) {
                int bar = line.indexOf('|');
                if (bar < 1) {
                    continue;
                }
                wordMap.put(line.substring(0, bar), line.substring(bar + 1).split(" "));
            }
        }
        for (Map.Entry<String, String[]> e : wordMap.entrySet()) {
            WordEntry entry = new WordEntry(e.getKey(), e.getValue());
            char first = e.getKey().charAt(0);
            mWordIndex.computeIfAbsent(first, k -> new ArrayList<>()).add(entry);
        }
        for (List<WordEntry> list : mWordIndex.values()) {
            list.sort((a, b) -> Integer.compare(b.mWord.length(), a.mWord.length()));
        }
        String rules = mLoader.read("context_rules.txt");
        if (rules != null) {
            for (String line : rules.split("\n")) {
                String[] parts = line.split("\t", 4);
                if (parts.length != 4) {
                    continue;
                }
                int flags = parts[1].contains("m") ? Pattern.MULTILINE : 0;
                try {
                    mContextRules.add(new ContextRule(Pattern.compile(parts[0], flags),
                            Integer.parseInt(parts[2]), parts[3]));
                } catch (RuntimeException ignored) {
                    // 单条规则写坏时跳过，不影响其余定音
                }
            }
        }
        String levels = mLoader.read("levels.txt");
        mLevels = levels == null ? "" : levels;
        String ext3 = mLoader.read("ext3.txt");
        mExt3 = ext3 == null ? "" : ext3.trim();
        mIsLoaded = true;
    }

    /** 单字主读音，查不到返回空串 */
    public String lookup(char ch) {
        ensure();
        String py = mCharIndex.get(ch);
        return py == null ? "" : py;
    }

    /** 生僻等级：0 一级 3500 / 1 二级 / 2 三级 / 3 表外 */
    public int rareLevel(char ch) {
        ensure();
        if (ch >= 0x4E00 && ch <= 0x9FFF) {
            int idx = ch - 0x4E00;
            if (idx >= mLevels.length()) {
                return 3;
            }
            int v = mLevels.charAt(idx) - '0';
            return (v >= 0 && v <= 3) ? v : 3;
        }
        if (mExt3.indexOf(ch) >= 0) {
            return 2;
        }
        return 3;
    }

    /** 候选读音，含主读音 */
    public List<String> allPinyin(char ch) {
        ensure();
        String[] list = mMultiIndex.get(ch);
        if (list != null && list.length > 0) {
            List<String> out = new ArrayList<>(list.length);
            Collections.addAll(out, list);
            return out;
        }
        String main = mCharIndex.get(ch);
        if (main == null) {
            return new ArrayList<>();
        }
        List<String> out = new ArrayList<>(1);
        out.add(main);
        return out;
    }

    public List<WordEntry> wordsStartingWith(char ch) {
        ensure();
        List<WordEntry> list = mWordIndex.get(ch);
        return list == null ? Collections.emptyList() : list;
    }

    public List<ContextRule> contextRules() {
        ensure();
        return mContextRules;
    }
}

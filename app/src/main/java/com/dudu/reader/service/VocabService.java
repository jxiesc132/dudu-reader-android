package com.dudu.reader.service;

import com.dudu.reader.data.DictData;
import com.dudu.reader.util.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生字本：按字去重，记录拼音、释义、来源书名与复习状态，存 vocab.json。
 * 释义优先取完整字典包，回落到内置精简表；用户手改过的释义不被覆盖。
 *
 * @author AI-Generated
 */
public class VocabService {

    /** 一个生字条目 */
    public static class Entry {
        public String mChar;
        public String mPinyin = "";
        public String mDef = "";
        public String mRadical = "";
        public List<String> mWords = new ArrayList<>();
        public List<String> mSources = new ArrayList<>();
        public long mAddedAt;
        public int mReviewCount;
        public long mLastReviewAt;
        public long mLearnedAt;
        public boolean mIsLearned;
        public boolean mIsCustomDef;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("ch", mChar);
            map.put("py", mPinyin);
            map.put("def", mDef);
            map.put("radical", mRadical);
            map.put("words", new ArrayList<Object>(mWords));
            map.put("sources", new ArrayList<Object>(mSources));
            map.put("addedAt", mAddedAt);
            map.put("reviewCount", mReviewCount);
            map.put("lastReviewAt", mLastReviewAt);
            map.put("learnedAt", mLearnedAt);
            map.put("learned", mIsLearned);
            map.put("customDef", mIsCustomDef);
            return map;
        }

        public static Entry fromMap(Map<String, Object> map) {
            Entry entry = new Entry();
            entry.mChar = Json.str(map.get("ch"));
            entry.mPinyin = Json.str(map.get("py"));
            entry.mDef = Json.str(map.get("def"));
            entry.mRadical = Json.str(map.get("radical"));
            entry.mWords = stringList(map.get("words"));
            entry.mSources = stringList(map.get("sources"));
            entry.mAddedAt = Json.num(map.get("addedAt"));
            entry.mReviewCount = (int) Json.num(map.get("reviewCount"));
            entry.mLastReviewAt = Json.num(map.get("lastReviewAt"));
            entry.mLearnedAt = Json.num(map.get("learnedAt"));
            entry.mIsLearned = Json.bool(map.get("learned"));
            entry.mIsCustomDef = Json.bool(map.get("customDef"));
            return entry;
        }

        private static List<String> stringList(Object value) {
            List<String> out = new ArrayList<>();
            for (Object item : Json.asList(value)) {
                String text = Json.str(item);
                if (!text.isEmpty()) {
                    out.add(text);
                }
            }
            return out;
        }

        /** 释义来源：用户手改 / 内置或字典 / 无释义 */
        public String defSource() {
            if (mIsCustomDef) {
                return "custom";
            }
            return mDef.isEmpty() ? "none" : "builtin";
        }

        /** 来源书名的展示文本，最多三本 */
        public String sourceText() {
            List<String> head = mSources.size() > 3 ? mSources.subList(0, 3) : mSources;
            StringBuilder buf = new StringBuilder();
            for (int i = 0; i < head.size(); i++) {
                if (i > 0) {
                    buf.append('、');
                }
                buf.append(head.get(i));
            }
            return buf.toString();
        }
    }

    private final Path mFile;
    private final DictData mDict;

    public VocabService(String rootDir, DictData dict) {
        mFile = Paths.get(rootDir).resolve("vocab.json");
        mDict = dict;
    }

    private Map<String, Entry> read() {
        Map<String, Entry> out = new LinkedHashMap<>();
        try {
            if (!Files.exists(mFile)) {
                return out;
            }
            Object parsed = Json.parse(new String(Files.readAllBytes(mFile), StandardCharsets.UTF_8));
            for (Map.Entry<String, Object> item : Json.asMap(parsed).entrySet()) {
                Entry entry = Entry.fromMap(Json.asMap(item.getValue()));
                if (entry.mChar.isEmpty()) {
                    entry.mChar = item.getKey();
                }
                out.put(item.getKey(), entry);
            }
        } catch (IOException ignored) {
            // 生字本损坏时按空表处理，不影响阅读
        }
        return out;
    }

    private void write(Map<String, Entry> map) {
        Map<String, Object> rows = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> item : map.entrySet()) {
            rows.put(item.getKey(), item.getValue().toMap());
        }
        try {
            Files.createDirectories(mFile.getParent());
            Files.write(mFile, Json.stringify(rows).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("生字本写入失败", e);
        }
    }

    /** 该字是否已在生字本 */
    public boolean has(char ch) {
        return read().containsKey(String.valueOf(ch));
    }

    /**
     * 收录一个字：已在册时刷新拼音并累加来源书名，不覆盖用户手改的释义。
     *
     * @return 是否新增（false 表示原本已在册）
     */
    public boolean add(char ch, String pinyin, String source) {
        Map<String, Entry> map = read();
        String key = String.valueOf(ch);
        Entry entry = map.get(key);
        boolean isNew = entry == null;
        if (isNew) {
            entry = new Entry();
            entry.mChar = key;
            DictData.Entry def = mDict == null ? null : mDict.lookup(ch);
            entry.mPinyin = pinyin == null ? "" : pinyin;
            if (entry.mPinyin.isEmpty() && def != null) {
                entry.mPinyin = def.mPinyin;
            }
            if (def != null) {
                entry.mDef = def.mDef;
                entry.mRadical = def.mRadical;
                entry.mWords = new ArrayList<>(def.mWords);
            }
            entry.mAddedAt = System.currentTimeMillis();
            map.put(key, entry);
        } else {
            if (pinyin != null && !pinyin.isEmpty() && !pinyin.equals(entry.mPinyin)) {
                entry.mPinyin = pinyin;
            }
        }
        if (source != null && !source.isEmpty() && !entry.mSources.contains(source)) {
            entry.mSources.add(source);
        }
        write(map);
        return isNew;
    }

    /** 更新拼音或释义，改释义时标记为用户手改 */
    public void update(char ch, String pinyin, String def) {
        Map<String, Entry> map = read();
        Entry entry = map.get(String.valueOf(ch));
        if (entry == null) {
            return;
        }
        if (pinyin != null) {
            entry.mPinyin = pinyin.trim();
        }
        if (def != null) {
            entry.mDef = def.trim();
            entry.mIsCustomDef = true;
        }
        write(map);
    }

    /** 标记学会或取消学会 */
    public void setLearned(char ch, boolean isLearned) {
        Map<String, Entry> map = read();
        Entry entry = map.get(String.valueOf(ch));
        if (entry == null) {
            return;
        }
        entry.mIsLearned = isLearned;
        entry.mLearnedAt = isLearned ? System.currentTimeMillis() : 0;
        write(map);
    }

    /** 记一次复习 */
    public void review(char ch) {
        Map<String, Entry> map = read();
        Entry entry = map.get(String.valueOf(ch));
        if (entry == null) {
            return;
        }
        entry.mReviewCount++;
        entry.mLastReviewAt = System.currentTimeMillis();
        write(map);
    }

    /** 删除一个字 */
    public boolean remove(char ch) {
        Map<String, Entry> map = read();
        if (map.remove(String.valueOf(ch)) == null) {
            return false;
        }
        write(map);
        return true;
    }

    /** 清空已学会的字，返回删除条数 */
    public int clearLearned() {
        Map<String, Entry> map = read();
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, Entry> item : map.entrySet()) {
            if (item.getValue().mIsLearned) {
                keys.add(item.getKey());
            }
        }
        for (String key : keys) {
            map.remove(key);
        }
        if (!keys.isEmpty()) {
            write(map);
        }
        return keys.size();
    }

    /** 全部生字：待复习在前，组内最近收录的在前 */
    public List<Entry> list() {
        List<Entry> out = new ArrayList<>(read().values());
        out.sort((a, b) -> {
            if (a.mIsLearned != b.mIsLearned) {
                return a.mIsLearned ? 1 : -1;
            }
            return Long.compare(b.mAddedAt, a.mAddedAt);
        });
        return out;
    }

    /** 复习队列：未学会的字 */
    public List<Entry> reviewQueue() {
        List<Entry> out = new ArrayList<>();
        for (Entry entry : list()) {
            if (!entry.mIsLearned) {
                out.add(entry);
            }
        }
        return out;
    }

    /** 统计：总数、待复习、已学会、无释义 */
    public int[] stats() {
        List<Entry> all = list();
        int learned = 0;
        int noDef = 0;
        for (Entry entry : all) {
            if (entry.mIsLearned) {
                learned++;
            }
            if (entry.mDef.isEmpty()) {
                noDef++;
            }
        }
        return new int[]{all.size(), all.size() - learned, learned, noDef};
    }

    /** 用字典给「无释义且用户没改过」的字补释义，返回补全字数 */
    public int fillMissingDefs() {
        if (mDict == null) {
            return 0;
        }
        Map<String, Entry> map = read();
        int count = 0;
        for (Entry entry : map.values()) {
            if (entry.mIsCustomDef || !entry.mDef.isEmpty() || entry.mChar.isEmpty()) {
                continue;
            }
            DictData.Entry def = mDict.lookup(entry.mChar.charAt(0));
            if (def == null || def.mDef.isEmpty()) {
                continue;
            }
            entry.mDef = def.mDef;
            if (entry.mPinyin.isEmpty()) {
                entry.mPinyin = def.mPinyin;
            }
            if (entry.mRadical.isEmpty()) {
                entry.mRadical = def.mRadical;
            }
            count++;
        }
        if (count > 0) {
            write(map);
        }
        return count;
    }
}

package com.dudu.reader.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

/**
 * 生字注音引擎：四档注音（1 全注 / 2 高频 / 3 中频 / 4 低频 / 0 关闭）、
 * 多音字按词组优先与上下文规则定音、同字一页只注一次、连续无拼音字合并成一段。
 */
public class PinyinEngine {

    /** 渲染片段：注音字单独成段，未注音的连续字合并成一段 */
    public static class Segment {
        public final String mText;
        public final String mPinyin;
        public final int mPos;
        public final boolean mIsRuby;
        public final boolean mIsMulti;

        public Segment(String text, String pinyin, int pos, boolean isRuby, boolean isMulti) {
            mText = text;
            mPinyin = pinyin;
            mPos = pos;
            mIsRuby = isRuby;
            mIsMulti = isMulti;
        }

        @Override
        public String toString() {
            return "{" + mText + (mIsRuby ? "," + mPinyin : "") + "@" + mPos + "}";
        }
    }

    public static class Options {
        public static final String MANUAL_OFF = "\u0000";
        public int mLevel = 3;
        public Map<Integer, String> mManual = new HashMap<>();
        public int mOffsetBase = 0;
        public boolean mIsPrecise = false;
        public boolean mIsOnce = false;
    }

    private final PinyinData mData;

    public PinyinEngine(PinyinData data) {
        mData = data;
    }

    private static boolean isCjk(char ch) {
        return (ch >= 0x3400 && ch <= 0x4DBF) || (ch >= 0x4E00 && ch <= 0x9FFF)
                || (ch >= 0xF900 && ch <= 0xFAFF);
    }

    /** 多音字定音：返回段内索引到拼音的映射 */
    private Map<Integer, String> resolvePolyphones(String text) {
        Map<Integer, String> fixed = new HashMap<>();
        if (text == null || text.isEmpty()) {
            return fixed;
        }
        boolean[] used = new boolean[text.length()];

        // 词组按首字索引、长词优先，命中后整词占位
        for (int i = 0; i < text.length(); i++) {
            List<PinyinData.WordEntry> list = mData.wordsStartingWith(text.charAt(i));
            for (PinyinData.WordEntry entry : list) {
                int len = entry.mWord.length();
                if (i + len > text.length()) {
                    continue;
                }
                if (!text.regionMatches(i, entry.mWord, 0, len)) {
                    continue;
                }
                boolean isFree = true;
                for (int k = 0; k < len; k++) {
                    if (used[i + k]) {
                        isFree = false;
                        break;
                    }
                }
                if (!isFree) {
                    continue;
                }
                for (int k = 0; k < len; k++) {
                    used[i + k] = true;
                    String py = entry.mPinyins[k];
                    if (py != null && !py.isEmpty()) {
                        fixed.put(i + k, py);
                    }
                }
                i += len - 1;
                break;
            }
        }
        for (PinyinData.ContextRule rule : mData.contextRules()) {
            Matcher m = rule.mRe.matcher(text);
            while (m.find()) {
                int pos = m.start() + rule.mAt;
                if (pos < 0 || pos >= text.length() || used[pos]) {
                    continue;
                }
                char ch = text.charAt(pos);
                if (!mData.allPinyin(ch).contains(rule.mPinyin)) {
                    continue;
                }
                used[pos] = true;
                fixed.put(pos, rule.mPinyin);
            }
        }
        return fixed;
    }

    private boolean shouldAnnotate(char ch, int level, String fixedPy) {
        if (!isCjk(ch)) {
            return false;
        }
        if (level < 1 || level > 4) {
            return false;
        }
        String py = (fixedPy != null && !fixedPy.isEmpty()) ? fixedPy : mData.lookup(ch);
        if (py.isEmpty()) {
            return false;
        }
        if (level == 1) {
            return true;
        }
        return mData.rareLevel(ch) >= level - 1;
    }

    /** 生成渲染片段 */
    public List<Segment> annotate(String text, Options opts) {
        Options options = opts != null ? opts : new Options();
        List<Segment> segments = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return segments;
        }

        int level = options.mLevel == 0 ? 99 : options.mLevel;
        boolean isOnceOn = options.mIsOnce && level >= 1 && level <= 4;
        Set<Character> seen = new HashSet<>();
        Map<Integer, String> fixed = resolvePolyphones(text);

        StringBuilder buf = new StringBuilder();
        int bufPos = options.mOffsetBase;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            int pos = options.mOffsetBase + i;
            String py = "";
            String manualVal = options.mManual.get(pos);
            if (Options.MANUAL_OFF.equals(manualVal)) {
                py = "";
            } else if (manualVal != null && !manualVal.isEmpty()) {
                py = manualVal;
            } else {
                String fp = fixed.get(i);
                if (shouldAnnotate(ch, level, fp)) {
                    boolean isSkip = isOnceOn && seen.contains(ch);
                    if (!isSkip) {
                        py = (fp != null && !fp.isEmpty()) ? fp : mData.lookup(ch);
                        if (isOnceOn) {
                            seen.add(ch);
                        }
                    }
                }
            }

            if (options.mIsPrecise) {
                flush(segments, buf, bufPos);
                segments.add(new Segment(String.valueOf(ch), py, pos, !py.isEmpty(), isMulti(ch)));
                continue;
            }
            if (!py.isEmpty()) {
                flush(segments, buf, bufPos);
                segments.add(new Segment(String.valueOf(ch), py, pos, true, isMulti(ch)));
            } else {
                if (buf.length() == 0) {
                    bufPos = pos;
                }
                buf.append(ch);
            }
        }
        flush(segments, buf, bufPos);
        return segments;
    }

    private boolean isMulti(char ch) {
        return mData.allPinyin(ch).size() > 1;
    }

    /** 该字的候选读音，供点字换音菜单使用 */
    public List<String> candidatesOf(char ch) {
        return mData.allPinyin(ch);
    }

    /** 该字的主读音，未收录返回空串 */
    public String lookupPinyin(char ch) {
        return mData.lookup(ch);
    }

    private static void flush(List<Segment> out, StringBuilder buf, int pos) {
        if (buf.length() == 0) {
            return;
        }
        out.add(new Segment(buf.toString(), "", pos, false, false));
        buf.setLength(0);
    }
}

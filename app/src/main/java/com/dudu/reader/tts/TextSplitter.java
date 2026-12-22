package com.dudu.reader.tts;

import java.util.ArrayList;
import java.util.List;

/**
 * 朗读文本切句：按中文句末标点切成适合单次合成的句子，再按长度上限二次切分。
 * ZipVoice 每句独立做一次 flow-matching，句子过长会显著拖慢首字延迟，过短又丢语气，
 * 所以上限取 {@link #MAX_CHARS}、下限取 {@link #MIN_CHARS} 后与相邻句合并，
 * 中间只有空白时跨段也合并。句末标点后的右引号、右括号并回本句，避免出现「”」这种单字句。
 * 每句都带原文起始偏移，供读音覆盖按句换算。
 *
 * @author AI-Generated
 */
public final class TextSplitter {

    /** 单句最大字数，超过就按逗号再切 */
    private static final int MAX_CHARS = 80;
    /** 单句最小字数，不足就与相邻句合并 */
    private static final int MIN_CHARS = 8;
    /** 短句合并后的单句上限 */
    private static final int MERGE_MAX_CHARS = MAX_CHARS + MIN_CHARS;
    /** 句末标点，命中即断句 */
    static final String END_PUNCT = "。！？!?…";
    /** 次级标点，超长句在此处再切；分号只算停顿，单独断句会把一句话切碎 */
    private static final String SOFT_PUNCT = "，,、：:—；;";
    /** 句末标点后紧跟的收尾符号，并回前一句 */
    static final String CLOSERS = "”’」』）)》】\"'";

    /** 一个待合成片段：原文 + 在原文中的起始下标 + 是否段落收尾 */
    public static final class Sentence {
        public final String mText;
        public final int mStart;
        /** true 表示这句是段落最后一句，播放时停得久一点 */
        public final boolean mIsParagraphEnd;

        Sentence(String text, int start) {
            this(text, start, false);
        }

        Sentence(String text, int start, boolean isParagraphEnd) {
            mText = text;
            mStart = start;
            mIsParagraphEnd = isParagraphEnd;
        }

        @Override
        public String toString() {
            return "@" + mStart + " " + mText;
        }
    }

    private TextSplitter() {
    }

    /** 只要文本，不要偏移 */
    public static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        for (Sentence sentence : splitWithOffset(text)) {
            out.add(sentence.mText);
        }
        return out;
    }

    /**
     * 把整段文本切成句子，每句带原文起始下标。空串与纯空白不会出现。
     */
    public static List<Sentence> splitWithOffset(String text) {
        List<Sentence> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        List<Sentence> raw = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        int bufStart = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\r') {
                continue;
            }
            if (ch == '\n') {
                addPiece(raw, buf, bufStart);
                buf.setLength(0);
                bufStart = i + 1;
                continue;
            }
            if (buf.length() == 0) {
                bufStart = i;
            }
            buf.append(ch);
            if (END_PUNCT.indexOf(ch) >= 0) {
                i = appendTail(text, buf, i);
                addPiece(raw, buf, bufStart);
                buf.setLength(0);
                bufStart = i + 1;
            }
        }
        addPiece(raw, buf, bufStart);

        // 每段最后一句打上段落收尾标记，供播放时拉长停顿
        List<Sentence> marked = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            Sentence piece = raw.get(i);
            boolean isLast = i == raw.size() - 1
                    || piece.mStart + piece.mText.length() < raw.get(i + 1).mStart;
            marked.add(new Sentence(piece.mText, piece.mStart, isLast));
        }
        return mergeShort(text, splitAll(marked));
    }

    /** 连续句末标点与收尾引号、括号跟着本句走，返回吃到的最后下标 */
    private static int appendTail(String text, StringBuilder buf, int i) {
        int pos = i;
        while (pos + 1 < text.length() && END_PUNCT.indexOf(text.charAt(pos + 1)) >= 0) {
            buf.append(text.charAt(++pos));
        }
        while (pos + 1 < text.length() && CLOSERS.indexOf(text.charAt(pos + 1)) >= 0) {
            buf.append(text.charAt(++pos));
        }
        return pos;
    }

    /** 逐段展开超长句，展开后仍保持原文顺序 */
    private static List<Sentence> splitAll(List<Sentence> marked) {
        List<Sentence> out = new ArrayList<>();
        for (Sentence piece : marked) {
            out.addAll(splitLong(piece));
        }
        return out;
    }

    /** 相邻且有一句过短的合并成一句；中间只有空白时跨段也合并，合并文本保留空白原文 */
    private static List<Sentence> mergeShort(String text, List<Sentence> pieces) {
        List<Sentence> out = new ArrayList<>();
        for (Sentence segment : pieces) {
            if (!out.isEmpty()) {
                Sentence last = out.get(out.size() - 1);
                int lastEnd = last.mStart + last.mText.length();
                boolean isGapBlank = segment.mStart >= lastEnd
                        && isBlank(text, lastEnd, segment.mStart);
                boolean isShort = last.mText.length() < MIN_CHARS
                        || segment.mText.length() < MIN_CHARS;
                int mergedLen = segment.mStart + segment.mText.length() - last.mStart;
                if (isGapBlank && isShort && mergedLen <= MERGE_MAX_CHARS) {
                    String gap = text.substring(lastEnd, segment.mStart);
                    out.set(out.size() - 1, new Sentence(last.mText + gap + segment.mText,
                            last.mStart, segment.mIsParagraphEnd));
                    continue;
                }
            }
            out.add(segment);
        }
        return out;
    }

    /** 区间内是否全是空白 */
    private static boolean isBlank(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** 超过 {@link #MAX_CHARS} 的句子按次级标点切成若干段 */
    private static List<Sentence> splitLong(Sentence sentence) {
        List<Sentence> out = new ArrayList<>();
        String rest = sentence.mText;
        int base = sentence.mStart;
        while (rest.length() > MAX_CHARS) {
            int cut = findCut(rest);
            // 切出来的前半段不是段尾
            out.add(new Sentence(rest.substring(0, cut), base, false));
            rest = rest.substring(cut);
            base += cut;
        }
        if (!rest.isEmpty()) {
            out.add(new Sentence(rest, base, sentence.mIsParagraphEnd));
        }
        return out;
    }

    /** 从上限处往前找次级标点，切完剩下的一截不能短于下限，否则会留下碎句 */
    private static int findCut(String text) {
        for (int i = MAX_CHARS - 1; i >= MIN_CHARS; i--) {
            if (SOFT_PUNCT.indexOf(text.charAt(i)) >= 0
                    && text.length() - i - 1 >= MIN_CHARS) {
                return i + 1;
            }
        }
        // 找不到合适标点就硬切，同样保证剩下的一截不短于下限
        int keep = text.length() - MIN_CHARS;
        return keep > MAX_CHARS ? MAX_CHARS : keep;
    }

    private static void addPiece(List<Sentence> out, StringBuilder buf, int start) {
        int from = 0;
        int to = buf.length();
        while (from < to && Character.isWhitespace(buf.charAt(from))) {
            from++;
        }
        while (to > from && Character.isWhitespace(buf.charAt(to - 1))) {
            to--;
        }
        if (to > from) {
            out.add(new Sentence(buf.substring(from, to), start + from));
        }
    }
}

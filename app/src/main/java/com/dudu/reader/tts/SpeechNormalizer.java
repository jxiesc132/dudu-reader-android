package com.dudu.reader.tts;

/**
 * 朗读前的文字规范化：把阿拉伯数字、百分数、小数、年份、英文字母转成汉字读法。
 * ZipVoice 的词表只有单字符 0~9 与拉丁字母，模型并不认识「809」「16」「T90」这类写法，
 * 直接送进去会被读成零散的字母音或干脆漏掉，转成汉字后再注音才能读对。
 * 同时给出一张「原文字符下标 → 规范文本下标」的映射，供读音覆盖按原下标换算。
 *
 * @author AI-Generated
 */
public final class SpeechNormalizer {

    /** 数字到汉字的读法 */
    private static final String[] DIGITS = {"零", "一", "二", "三", "四", "五", "六", "七", "八", "九"};
    /** 数位，下标即位数 */
    private static final String[] UNITS = {"", "十", "百", "千"};
    /** 大写位权，下标即每四位的段号 */
    private static final String[] GROUPS = {"", "万", "亿"};
    /** 英文字母按字母名读 */
    private static final String[] LETTERS = {
            "诶", "比", "西", "迪", "伊", "艾弗", "吉", "艾尺", "艾", "杰", "凯", "艾勒", "艾姆",
            "恩", "欧", "批", "丘", "阿尔", "艾斯", "提", "优", "维", "达不溜", "艾克斯", "歪", "贼"
    };
    /** 百分号读法，放在数字前面 */
    private static final String PERCENT = "百分之";
    /** 年份判定用：四位数字后面跟这个字时逐位读 */
    private static final char YEAR = '年';

    /** 规范化结果：规范文本 + 原文字符下标到规范文本下标的映射 */
    public static final class Result {
        public final String mText;
        /** 下标是原文字符下标，值是规范文本里的起始下标 */
        public final int[] mMap;

        Result(String text, int[] map) {
            mText = text;
            mMap = map;
        }
    }

    private SpeechNormalizer() {
    }

    /**
     * 把文本里的数字、字母换成汉字读法，其余字符原样保留。
     */
    public static Result normalize(String text) {
        if (text == null || text.isEmpty()) {
            return new Result("", new int[0]);
        }
        StringBuilder buf = new StringBuilder(text.length() * 2);
        int[] map = new int[text.length()];
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (isDigit(ch)) {
                i = appendNumber(text, i, buf, map);
                continue;
            }
            if (isLetter(ch)) {
                map[i] = buf.length();
                buf.append(letterOf(ch));
                i++;
                continue;
            }
            map[i] = buf.length();
            buf.append(ch);
            i++;
        }
        return new Result(buf.toString(), map);
    }

    /** 读一段数字（含小数、百分数、年份），返回读到的下标 */
    private static int appendNumber(String text, int from, StringBuilder buf, int[] map) {
        int end = from;
        while (end < text.length() && isDigit(text.charAt(end))) {
            end++;
        }
        int numberStart = buf.length();
        for (int k = from; k < end; k++) {
            map[k] = numberStart;
        }
        String integer = text.substring(from, end);
        // 小数：1.5 读作 一点五
        if (end + 1 < text.length() && text.charAt(end) == '.'
                && isDigit(text.charAt(end + 1))) {
            int fracEnd = end + 1;
            while (fracEnd < text.length() && isDigit(text.charAt(fracEnd))) {
                fracEnd++;
            }
            buf.append(readInteger(integer, false)).append('点');
            for (int k = end + 1; k < fracEnd; k++) {
                buf.append(DIGITS[text.charAt(k) - '0']);
            }
            return fracEnd;
        }
        // 百分数：60% 读作 百分之六十
        if (end < text.length() && text.charAt(end) == '%') {
            int percentStart = buf.length();
            buf.setLength(numberStart);
            buf.append(PERCENT).append(readInteger(integer, false));
            for (int k = from; k < end; k++) {
                map[k] = percentStart;
            }
            map[end] = percentStart;
            return end + 1;
        }
        boolean isYear = end < text.length() && text.charAt(end) == YEAR
                && integer.length() == 4;
        buf.append(readInteger(integer, isYear));
        return end;
    }

    /**
     * 整数转汉字读法。四位数以内按位权读，更长按万、亿分段；
     * 年份这类逐位读的场合由 {@code isYear} 指定。
     */
    private static String readInteger(String digits, boolean isYear) {
        int start = 0;
        while (start < digits.length() - 1 && digits.charAt(start) == '0') {
            start++;
        }
        String value = digits.substring(start);
        if (value.equals("0")) {
            return DIGITS[0];
        }
        if (isYear || value.length() > 12) {
            return readDigitByDigit(value);
        }
        StringBuilder buf = new StringBuilder();
        int len = value.length();
        int groupCount = (len + 3) / 4;
        boolean isZeroPending = false;
        for (int g = groupCount - 1; g >= 0; g--) {
            int begin = Math.max(0, len - (g + 1) * 4);
            int finish = len - g * 4;
            int n = Integer.parseInt(value.substring(begin, finish));
            if (n == 0) {
                // 整段为零：先记下，等后面还有非零段时再补一个零
                isZeroPending = buf.length() > 0;
                continue;
            }
            // 段内不足四位（如 100500 的 0500）或中间空过一段，都要补零
            if (buf.length() > 0 && (isZeroPending || n < 1000)) {
                buf.append(DIGITS[0]);
            }
            isZeroPending = false;
            buf.append(readGroup(n, g == groupCount - 1)).append(GROUPS[g]);
        }
        return buf.toString();
    }

    /** 四位数以内按位权读，1001 读作 一千零一；最高段 10~19 省掉开头的「一」 */
    private static String readGroup(int n, boolean isHighest) {
        StringBuilder buf = new StringBuilder();
        boolean isZeroSeen = false;
        for (int pos = 3; pos >= 0; pos--) {
            int d = (n / pow10(pos)) % 10;
            if (d == 0) {
                if (buf.length() > 0) {
                    isZeroSeen = true;
                }
                continue;
            }
            if (isZeroSeen) {
                buf.append(DIGITS[0]);
                isZeroSeen = false;
            }
            buf.append(DIGITS[d]).append(UNITS[pos]);
        }
        String out = buf.toString();
        if (isHighest && n >= 10 && n < 20 && out.startsWith("一十")) {
            // 16 读十六，不读一十六
            out = out.substring(1);
        }
        return out;
    }

    /** 年份逐位读，0 也照读 */
    private static String readDigitByDigit(String digits) {
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            buf.append(DIGITS[digits.charAt(i) - '0']);
        }
        return buf.toString();
    }

    private static int pow10(int exp) {
        int v = 1;
        for (int i = 0; i < exp; i++) {
            v *= 10;
        }
        return v;
    }

    /** 字母读它的字母名，大小写读法相同 */
    private static String letterOf(char ch) {
        int index = Character.toUpperCase(ch) - 'A';
        if (index < 0 || index >= LETTERS.length) {
            return String.valueOf(ch);
        }
        return LETTERS[index];
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    private static boolean isLetter(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
    }
}

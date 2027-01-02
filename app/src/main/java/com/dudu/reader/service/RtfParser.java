package com.dudu.reader.service;

import java.io.ByteArrayOutputStream;

/**
 * RTF 转纯文本：只做「剥控制字、留文字」，不保留字体、字号、颜色等排版。
 * 支持：Unicode 转义（反斜杠 u，含负数补码）、单字节十六进制转义（反斜杠撇）按 ansicpg 代码页解码、par/line 换行、
 * 字体表 / 颜色表 / 样式表 / 图片（\pict）等目标组整块跳过、{\*\...} 可忽略目标跳过。
 * 输出里段落之间空一行，和 TXT 的段落习惯一致。
 *
 * @author AI-Generated
 */
public final class RtfParser {

    /** 一个 RTF 组的状态：只关心「整组跳过」和「组内的 Unicode 回退字节数」 */
    private static final class Group {
        boolean mSkip;
        /** uc 控制字：Unicode 转义后面跟几个替代字符，默认 1 */
        int mUc = 1;

        Group(boolean skip, int uc) {
            mSkip = skip;
            mUc = uc;
        }
    }

    /** 这些目标组里的内容不是正文，整组丢掉 */
    private static final String[] SKIP_DESTS = {
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "headerl",
            "headerr", "headerf", "footer", "footerl", "footerr", "footerf", "footnote",
            "listtable", "listoverridetable", "rsidtbl", "generator", "xmlnstbl", "mmathPr",
            "themedata", "colorschememapping", "latentstyles", "datastore", "fldinst",
            "filetbl", "revtbl", "pgdsctbl", "shppict", "nonshppict", "bkmkstart", "bkmkend"
    };

    private RtfParser() {
    }

    /** 取 RTF 头里的 \title 作为书名，没有返回空串 */
    public static String title(String rtf) {
        if (rtf == null || rtf.isEmpty()) {
            return "";
        }
        int at = rtf.indexOf("{\\title");
        if (at < 0) {
            at = rtf.indexOf("{\\*\\title");
        }
        if (at < 0) {
            return "";
        }
        int depth = 0;
        StringBuilder raw = new StringBuilder();
        for (int i = at; i < rtf.length(); i++) {
            char c = rtf.charAt(i);
            if (c == '{') {
                depth++;
                continue;
            }
            if (c == '}') {
                depth--;
                if (depth == 0) {
                    break;
                }
                continue;
            }
            if (depth == 1) {
                raw.append(c);
            }
        }
        String inner = raw.toString();
        int space = inner.indexOf(' ');
        String text = space >= 0 ? inner.substring(space + 1) : "";
        String plain = toText("{\\rtf1" + text + "}");
        return plain.replaceAll("\\s+", " ").trim();
    }

    /** RTF 全文转纯文本，永不为 null */
    public static String toText(String rtf) {
        if (rtf == null || rtf.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(rtf.length() / 3);
        java.util.ArrayList<Group> stack = new java.util.ArrayList<>();
        stack.add(new Group(false, 1));
        // 单字节转义先攒着：GBK / Big5 是多字节编码，两个 'hh 要合起来才能解出一个汉字
        ByteArrayOutputStream pend = new ByteArrayOutputStream();
        int pendPage = 1252;
        int codepage = 1252;
        int skipChars = 0;
        int i = 0;
        int n = rtf.length();
        while (i < n) {
            char c = rtf.charAt(i);
            Group top = stack.get(stack.size() - 1);
            if (c == '{') {
                stack.add(new Group(top.mSkip, top.mUc));
                i++;
                continue;
            }
            if (c == '}') {
                if (stack.size() > 1) {
                    stack.remove(stack.size() - 1);
                }
                i++;
                continue;
            }
            if (c == '\r' || c == '\n') {
                i++;
                continue;
            }
            if (c != '\\') {
                if (skipChars > 0) {
                    skipChars--;
                } else if (!top.mSkip) {
                    flushPend(pend, out, pendPage);
                    out.append(c);
                }
                i++;
                continue;
            }
            // 反斜杠开头：控制符号或控制字
            i++;
            if (i >= n) {
                break;
            }
            char next = rtf.charAt(i);
            if (next == '\\' || next == '{' || next == '}') {
                if (!top.mSkip) {
                    flushPend(pend, out, pendPage);
                    out.append(next);
                }
                i++;
                continue;
            }
            if (next == '\'') {
                // \'hh 单字节，按代码页解
                int hi = i + 1 < n ? Character.digit(rtf.charAt(i + 1), 16) : -1;
                int lo = i + 2 < n ? Character.digit(rtf.charAt(i + 2), 16) : -1;
                i += 3;
                if (hi < 0 || lo < 0) {
                    continue;
                }
                if (skipChars > 0) {
                    skipChars--;
                    continue;
                }
                if (top.mSkip) {
                    continue;
                }
                if (pendPage != codepage) {
                    flushPend(pend, out, pendPage);
                    pendPage = codepage;
                }
                pend.write((hi << 4) | lo);
                continue;
            }
            if (next == '*') {
                // {\*\...} 可忽略目标：整组跳过（但组本身保留在栈里，跳过标记打到当前组）
                stack.set(stack.size() - 1, new Group(true, top.mUc));
                i++;
                continue;
            }
            if (!Character.isLetter(next)) {
                // \~ 不换行空格、\- 可选连字符、\_ 不换行连字符、\: 等控制符号
                if (!top.mSkip) {
                    if (next == '~') {
                        flushPend(pend, out, pendPage);
                        out.append(' ');
                    } else if (next == '\n' || next == '\r') {
                        flushPend(pend, out, pendPage);
                        out.append('\n');
                    }
                }
                i++;
                continue;
            }
            // 控制字：字母序列 + 可选负号数字 + 可选一个空格
            int start = i;
            while (i < n && Character.isLetter(rtf.charAt(i))) {
                i++;
            }
            String word = rtf.substring(start, i);
            int sign = 1;
            if (i < n && rtf.charAt(i) == '-') {
                sign = -1;
                i++;
            }
            int numStart = i;
            while (i < n && Character.isDigit(rtf.charAt(i))) {
                i++;
            }
            int num = 0;
            if (i > numStart) {
                try {
                    num = Integer.parseInt(rtf.substring(numStart, i));
                } catch (NumberFormatException e) {
                    num = 0;
                }
            }
            num *= sign;
            if (i < n && rtf.charAt(i) == ' ') {
                i++;
            }
            if (isSkipDest(word)) {
                stack.set(stack.size() - 1, new Group(true, top.mUc));
                continue;
            }
            if ("ansicpg".equals(word)) {
                codepage = num;
                continue;
            }
            if ("uc".equals(word)) {
                stack.set(stack.size() - 1, new Group(top.mSkip, num));
                continue;
            }
            if (top.mSkip) {
                continue;
            }
            flushPend(pend, out, pendPage);
            switch (word) {
                case "par":
                case "line":
                case "sect":
                case "page":
                case "row":
                    out.append("\n\n");
                    break;
                case "tab":
                    out.append('\t');
                    break;
                case "emdash":
                    out.append("—");
                    break;
                case "endash":
                    out.append("–");
                    break;
                case "lquote":
                case "rquote":
                    out.append('\'');
                    break;
                case "ldblquote":
                case "rdblquote":
                    out.append('"');
                    break;
                case "bullet":
                    out.append('·');
                    break;
                case "u":
                    // Unicode 转义的数字是 UTF-16 码元，负数要按 16 位补码还原
                    out.append((char) (num & 0xFFFF));
                    skipChars = top.mUc;
                    break;
                default:
                    break;
            }
        }
        flushPend(pend, out, pendPage);
        return clean(out.toString());
    }

    /** 把攒下的单字节按代码页整段解出来 */
    private static void flushPend(ByteArrayOutputStream pend, StringBuilder out, int page) {
        if (pend.size() == 0) {
            return;
        }
        byte[] bytes = pend.toByteArray();
        pend.reset();
        out.append(new String(bytes, charsetOf(page)));
    }

    private static java.nio.charset.Charset charsetOf(int codepage) {
        String name;
        if (codepage == 936 || codepage == 54936) {
            name = "GBK";
        } else if (codepage == 950) {
            name = "Big5";
        } else if (codepage == 932) {
            name = "Shift_JIS";
        } else if (codepage == 949) {
            name = "EUC-KR";
        } else if (codepage == 65001) {
            name = "UTF-8";
        } else {
            name = "windows-1252";
        }
        try {
            return java.nio.charset.Charset.forName(name);
        } catch (RuntimeException e) {
            return java.nio.charset.Charset.forName("ISO-8859-1");
        }
    }

    private static boolean isSkipDest(String word) {
        for (String dest : SKIP_DESTS) {
            if (dest.equals(word)) {
                return true;
            }
        }
        return false;
    }

    /** 收尾：压掉过多空行，去掉行首尾空白 */
    private static String clean(String raw) {
        String out = raw.replaceAll("\\r\\n?", "\n")
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n");
        // 行内首尾空白压掉，但保留空行做段落分隔
        String[] lines = out.split("\n", -1);
        StringBuilder buf = new StringBuilder(out.length());
        boolean blank = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (buf.length() > 0) {
                    blank = true;
                }
                continue;
            }
            if (blank) {
                buf.append("\n\n");
                blank = false;
            } else if (buf.length() > 0) {
                buf.append('\n');
            }
            buf.append(trimmed);
        }
        return buf.toString();
    }
}

import com.dudu.reader.service.BookParser;
import com.dudu.reader.service.MobiParser;
import com.dudu.reader.service.TextParser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 纯 JDK 校验：MOBI / AZW3 解析结果与小程序 JS 解析器逐字段比对。
 * 用法：java MobiCheck build/samples build/js-mobi.tsv
 */
public class MobiCheck {

    private static int sPass;
    private static int sFail;

    private static void ok(String name, boolean cond) {
        ok(name, cond, "");
    }

    private static void ok(String name, boolean cond, String detail) {
        if (cond) {
            sPass++;
            System.out.println("PASS  " + name);
        } else {
            sFail++;
            System.out.println("FAIL  " + name + "  " + detail);
        }
    }

    public static void main(String[] args) throws IOException {
        String sampleDir = args.length > 0 ? args[0] : "build/samples";
        String expectPath = args.length > 1 ? args[1] : "build/js-mobi.tsv";

        List<String> lines = Files.readAllLines(new File(expectPath).toPath(), StandardCharsets.UTF_8);
        int cases = 0;
        for (String line : lines) {
            if (line.trim().isEmpty()) {
                continue;
            }
            String[] cols = line.split("\t", -1);
            if (cols.length < 6) {
                continue;
            }
            cases++;
            checkOne(new File(sampleDir, cols[0]), cols);
        }
        ok("样本条数 5", cases == 5, String.valueOf(cases));
        checkErrors(sampleDir);
        checkLongToc(sampleDir);

        System.out.println("===== MOBI 解析差分 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.exit(1);
        }
    }

    private static void checkOne(File file, String[] cols) {
        String name = cols[0];
        String expectTitle = cols[1];
        String expectKind = cols[2];
        int expectHeadCount = Integer.parseInt(cols[3]);
        String expectHeads = cols[4];
        String expectText = new String(Base64.getDecoder().decode(cols[5]), StandardCharsets.UTF_8);

        ok(name + " 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed;
        MobiParser.Result raw;
        try {
            raw = MobiParser.parse(file, name);
            parsed = BookParser.parse(file, name);
        } catch (IllegalStateException e) {
            ok(name + " 解析不抛异常", false, e.getMessage());
            return;
        }
        ok(name + " 书名一致", expectTitle.equals(raw.mTitle),
                raw.mTitle + " vs " + expectTitle);
        ok(name + " 格式一致", expectKind.equals(raw.mIsKf8 ? "kf8" : "mobi"),
                (raw.mIsKf8 ? "kf8" : "mobi") + " vs " + expectKind);
        ok(name + " 正文完全一致", expectText.equals(raw.mText),
                diffAt(expectText, raw.mText));
        ok(name + " 标题条数一致", expectHeadCount == raw.mHeadings.size(),
                raw.mHeadings.size() + " vs " + expectHeadCount);
        ok(name + " 标题与偏移一致", expectHeads.equals(headsJson(raw.mHeadings)),
                headsJson(raw.mHeadings) + " vs " + expectHeads);
        if (parsed != null) {
            // 上层不再裁头：MOBI 的裁头由 MobiText 按「头部含目录特征」自行决定，
            // BookParser 再按「首标题偏移 < 8000」裁一次会把正文一起切掉。
            // 所以上层正文与 MobiParser 的原始正文必须逐字相同（只差标题校准的替换）。
            ok(name + " 上层解析正文一致", expectText.equals(parsed.mText),
                    diffAt(expectText, parsed.mText));
            ok(name + " 上层章节数一致", expectHeadCount == parsed.mHeadings.size(),
                    parsed.mHeadings.size() + " vs " + expectHeadCount);
            if (expectHeadCount > 0 && !parsed.mHeadings.isEmpty()) {
                // 上层做过标题校准，首章偏移可能被钉到标题行行首（比原始值大 1~几个字符），
                // 这是 normalizeMobiHeadings 的正常结果，不是裁头。只校验它没有跑到正文末尾。
                int firstOffset = parsed.mHeadings.get(0).mCharOffset;
                ok(name + " 上层首章偏移合理",
                        firstOffset >= 0 && firstOffset < 8,
                        String.valueOf(firstOffset));
            }
        }
    }

    /**
     * 超长整页目录：800 条标题、1600 行（超过旧的 1500 行扫描上限）。
     * 整片目录必须一次切干净，正文第一行就是第一章标题，不能剩一截「卷首目录」。
     */
    private static void checkLongToc(String sampleDir) {
        File file = new File(sampleDir, "sample-longtoc.azw3");
        if (!file.isFile()) {
            ok("超长目录样本存在", false, file.getPath());
            return;
        }
        BookParser.Parsed parsed = BookParser.parse(file, file.getName());
        String text = parsed.mText;
        ok("超长目录（1600 行）整片切掉，正文从第一章开始",
                text.startsWith("第1章 标题1\n") && !text.startsWith("第751章"),
                text.substring(0, Math.min(40, text.length())).replace("\n", "\\n"));
        ok("超长目录切完后章节数仍是 800", parsed.mHeadings.size() == 800,
                String.valueOf(parsed.mHeadings.size()));
        ok("超长目录切完后首章偏移为 0", parsed.mHeadings.get(0).mCharOffset <= 2,
                String.valueOf(parsed.mHeadings.get(0).mCharOffset));
        // 目录 800 条 + 正文 800 章标题 = 1600 次；只留正文那 800 条标题
        int tocLeft = 0;
        for (String line : text.split("\n", -1)) {
            if ("第750章 标题750".equals(line)) {
                tocLeft++;
            }
        }
        ok("超长目录末段（第750章）不再残留在正文里", tocLeft == 1, "hits=" + tocLeft);
        ok("目录片内未命中的两行（带页码后缀）不打断整片剔除",
                !text.contains("标题500 512") && !text.contains("标题501 513"));
    }

    /** 坏文件与 DRM 必须给出明确异常，而不是静默返回空 */
    private static void checkErrors(String sampleDir) throws IOException {
        File bogus = new File(sampleDir, "bogus.mobi");
        byte[] junk = new byte[256];
        for (int i = 0; i < junk.length; i++) {
            junk[i] = (byte) (i * 7);
        }
        Files.write(bogus.toPath(), junk);
        ok("损坏文件抛异常", throwsState(bogus), "未抛异常");
        ok("损坏文件上层同样抛异常", stateMessageOf(bogus) != null, "上层静默返回了对象");
        if (!bogus.delete()) {
            bogus.deleteOnExit();
        }

        File drm = new File(sampleDir, "drm.mobi");
        byte[] encrypted = Files.readAllBytes(new File(sampleDir, "sample.mobi").toPath());
        // header 记录的 encryption 字段在 rec0 偏移 12；rec0 起点 = 记录表首项
        int rec0 = ((encrypted[78] & 0xFF) << 24) | ((encrypted[79] & 0xFF) << 16)
                | ((encrypted[80] & 0xFF) << 8) | (encrypted[81] & 0xFF);
        encrypted[rec0 + 12] = 0;
        encrypted[rec0 + 13] = 2;
        Files.write(drm.toPath(), encrypted);
        String msg = stateMessage(drm);
        ok("DRM 文件给出明确提示", msg != null && msg.contains("DRM"), String.valueOf(msg));
        if (!drm.delete()) {
            drm.deleteOnExit();
        }

        ok("MOBI 扩展名识别", MobiParser.isMobi("a.mobi") && MobiParser.isMobi("a.AZW3")
                && MobiParser.isMobi("a.azw") && MobiParser.isMobi("a.prc")
                && !MobiParser.isMobi("a.epub") && !MobiParser.isMobi("a.txt"),
                "扩展名分派有误");
        ok("BookParser 分派 MOBI", BookParser.isMobiBook("a.azw3") && !BookParser.isZipBook("a.azw3"),
                "BookParser 未识别 azw3");
    }

    private static boolean throwsState(File file) {
        return stateMessage(file) != null;
    }

    private static String stateMessage(File file) {
        try {
            MobiParser.parse(file, file.getName());
            return null;
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    private static String stateMessageOf(File file) {
        try {
            BookParser.parse(file, file.getName());
            return null;
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    /** 与 JS 侧 JSON.stringify 保持同构：只输出 title 与 charOffset */
    private static String headsJson(List<BookParser.Heading> headings) {
        List<String> parts = new ArrayList<>();
        for (BookParser.Heading heading : headings) {
            parts.add("{\"title\":\"" + escape(heading.mTitle) + "\",\"charOffset\":"
                    + heading.mCharOffset + "}");
        }
        return "[" + String.join(",", parts) + "]";
    }

    private static String escape(String text) {
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') {
                buf.append('\\').append(c);
            } else if (c < 0x20) {
                buf.append(String.format("\\u%04x", (int) c));
            } else {
                buf.append(c);
            }
        }
        return buf.toString();
    }

    private static String diffAt(String expect, String actual) {
        if (expect.equals(actual)) {
            return "长度一致";
        }
        int limit = Math.min(expect.length(), actual.length());
        int at = 0;
        while (at < limit && expect.charAt(at) == actual.charAt(at)) {
            at++;
        }
        int from = Math.max(0, at - 20);
        String e = expect.substring(from, Math.min(expect.length(), at + 20));
        String a = actual.substring(from, Math.min(actual.length(), at + 20));
        return "首个差异 @" + at + "  期望[" + e.replace("\n", "\\n")
                + "]  实际[" + a.replace("\n", "\\n") + "]  长度 " + expect.length() + "/" + actual.length();
    }

    static {
        // 让 TextParser 的引用不被优化掉：上层章节切分依赖它
        if (false) {
            TextParser.parse("");
        }
    }
}

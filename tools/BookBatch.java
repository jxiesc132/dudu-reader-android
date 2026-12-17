import com.dudu.reader.service.BookParser;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.ChapterBuilder;
import com.dudu.reader.service.MobiParser;
import com.dudu.reader.service.TextDecoder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 真实书籍批量验证：解析目录下所有 mobi / azw3 / epub / docx / txt，
 * 打印正文长度、章节数、目录质量指标与耗时，并标记可疑结果。
 *
 * 用法：java -Xmx2g BookBatch <书籍目录> [输出TSV]
 */
public class BookBatch {

    /** 章节平均字节数低于此值视为碎章（脚注回链、目录页误判的典型症状） */
    private static final int FRAGMENT_CHARS = 200;
    /** 目录条目占正文行数比例超过此值视为目录页混入 */
    private static final int MAX_TOC_LINES = 3000;

    private static int sOk;
    private static int sWarn;
    private static int sFail;
    private static final List<String> sWarnings = new ArrayList<>();
    private static final List<String> sFailures = new ArrayList<>();

    public static void main(String[] args) throws IOException {
        String dir = args.length > 0 ? args[0] : "D:/workbuddy/小程序/测试书";
        String outPath = args.length > 1 ? args[1] : null;

        File root = new File(dir);
        File[] files = root.listFiles();
        if (files == null) {
            System.out.println("目录不可读：" + dir);
            System.exit(1);
        }
        Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));

        List<String> rows = new ArrayList<>();
        rows.add("文件\t格式\t大小MB\t耗时ms\t正文MB\t章节\t平均字/章\t目录\t首章\t状态\t说明");
        for (File file : files) {
            String name = file.getName();
            String ext = BookParser.extOf(name);
            if (!isSupported(ext)) {
                continue;
            }
            rows.add(checkOne(file, name, ext));
        }
        System.out.println();
        System.out.println("===== 合计 正常 " + sOk + " / 警告 " + sWarn + " / 失败 " + sFail + " =====");
        if (!sWarnings.isEmpty()) {
            System.out.println("-- 警告 --");
            for (String w : sWarnings) {
                System.out.println("  " + w);
            }
        }
        if (!sFailures.isEmpty()) {
            System.out.println("-- 失败 --");
            for (String f : sFailures) {
                System.out.println("  " + f);
            }
        }
        if (outPath != null) {
            Files.write(new File(outPath).toPath(), rows, StandardCharsets.UTF_8);
            System.out.println("报告 -> " + outPath);
        }
        if (sFail > 0) {
            System.exit(1);
        }
    }

    private static boolean isSupported(String ext) {
        return "mobi".equals(ext) || "azw".equals(ext) || "azw3".equals(ext) || "prc".equals(ext)
                || "epub".equals(ext) || "docx".equals(ext) || "txt".equals(ext);
    }

    private static String checkOne(File file, String name, String ext) {
        long sizeMb = file.length() / (1024 * 1024);
        long begin = System.currentTimeMillis();
        String text;
        List<BookParser.Heading> headings = new ArrayList<>();
        List<Chapter> chapters;
        String kind = ext;
        String note = "";

        try {
            if (BookParser.isZipBook(name) || BookParser.isMobiBook(name)) {
                BookParser.Parsed parsed = BookParser.parse(file, name);
                if (parsed == null) {
                    return row(name, ext, sizeMb, 0, 0, 0, 0, 0, 0, "失败", "解析器返回 null");
                }
                text = parsed.mText;
                headings = parsed.mHeadings;
                chapters = ChapterBuilder.buildForReader(text, headings);
                if (parsed.mTitle != null && !parsed.mTitle.isEmpty()) {
                    note = "书名=" + parsed.mTitle;
                }
                if (BookParser.isMobiBook(name)) {
                    kind = ext + "(mobi)";
                }
            } else {
                byte[] bytes = Files.readAllBytes(file.toPath());
                text = decode(bytes);
                chapters = ChapterBuilder.buildForReader(text, null);
                headings = new ArrayList<>();
            }
        } catch (IllegalStateException e) {
            sFail++;
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            sFailures.add(name + "  " + msg);
            return row(name, ext, sizeMb, System.currentTimeMillis() - begin, 0, 0, 0, 0, 0,
                    "失败", msg);
        } catch (IOException e) {
            sFail++;
            sFailures.add(name + "  读取失败：" + e.getMessage());
            return row(name, ext, sizeMb, System.currentTimeMillis() - begin, 0, 0, 0, 0, 0,
                    "失败", "读取失败");
        } catch (OutOfMemoryError e) {
            sFail++;
            sFailures.add(name + "  内存不足（文件 " + sizeMb + "MB），需要调大 -Xmx");
            return row(name, ext, sizeMb, System.currentTimeMillis() - begin, 0, 0, 0, 0, 0,
                    "失败", "内存不足");
        }
        long cost = System.currentTimeMillis() - begin;

        double textMb = text.length() / 1024.0 / 1024.0;
        int chapterCount = chapters.size();
        int avg = chapterCount > 0 ? text.length() / chapterCount : 0;
        int firstStart = chapters.isEmpty() ? -1 : chapters.get(0).mCharStart;
        int headingCount = headings.size();

        String status = "正常";
        List<String> issues = new ArrayList<>();
        if (text.trim().isEmpty()) {
            status = "失败";
            issues.add("正文为空");
            sFail++;
            sFailures.add(name + "  正文为空");
        } else if (chapterCount <= 1 && text.length() > 20000) {
            status = "警告";
            issues.add("整本一章（目录未识别）");
        } else if (avg < FRAGMENT_CHARS && chapterCount > 20) {
            status = "警告";
            issues.add("碎章 平均 " + avg + " 字");
        }
        if (text.length() > 0 && chapterCount > MAX_TOC_LINES) {
            status = "警告";
            issues.add("章节数异常 " + chapterCount);
        }
        if (firstStart != 0 && chapterCount > 0) {
            issues.add("首章起于 " + firstStart);
        }
        if (text.contains("<") && text.contains(">")) {
            long tags = countTags(text);
            if (tags > text.length() / 500) {
                status = "警告";
                issues.add("残留标签 " + tags + " 处");
            }
        }
        if (text.indexOf('\uFFFD') >= 0) {
            int bad = countChar(text, '\uFFFD');
            if (bad > 20) {
                status = "警告";
                issues.add("替换符 " + bad);
            }
        }
        if ("警告".equals(status)) {
            sWarn++;
            sWarnings.add(name + "  " + String.join("；", issues));
        } else if ("正常".equals(status)) {
            sOk++;
        }
        if (!note.isEmpty()) {
            issues.add(0, note);
        }
        System.out.println(pad(name, 56) + " " + pad(kind, 10) + " " + pad(sizeMb + "MB", 7)
                + " " + pad(cost + "ms", 8) + " 正文 " + pad(String.format("%.1fMB", textMb), 8)
                + " 章 " + pad(String.valueOf(chapterCount), 5)
                + " 均 " + pad(String.valueOf(avg), 6)
                + " 目录 " + pad(String.valueOf(headingCount), 5)
                + " " + status + (issues.isEmpty() ? "" : "  " + String.join("；", issues)));

        return row(name, kind, sizeMb, cost, Math.round(textMb * 10) / 10.0, chapterCount,
                avg, headingCount, firstStart, status, String.join("；", issues));
    }

    private static String row(String name, String kind, long sizeMb, long cost, double textMb,
                              int chapters, int avg, int headings, int firstStart,
                              String status, String note) {
        return name + "\t" + kind + "\t" + sizeMb + "\t" + cost + "\t" + textMb + "\t"
                + chapters + "\t" + avg + "\t" + headings + "\t" + firstStart + "\t"
                + status + "\t" + note.replace("\t", " ");
    }

    private static long countTags(String text) {
        long count = 0;
        for (int i = 0; i < text.length() - 1; i++) {
            if (text.charAt(i) == '<' && text.charAt(i + 1) == '/') {
                count++;
            }
        }
        return count;
    }

    private static int countChar(String text, char target) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == target) {
                count++;
            }
        }
        return count;
    }

    private static String pad(String text, int width) {
        StringBuilder buf = new StringBuilder(text);
        int visual = visualWidth(text);
        while (visual < width) {
            buf.append(' ');
            visual++;
        }
        return buf.toString();
    }

    private static int visualWidth(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); i++) {
            width += text.charAt(i) > 0x2E80 ? 2 : 1;
        }
        return width;
    }

    /** 编码探测交给正式实现，避免验证工具与 App 走两套逻辑 */
    private static String decode(byte[] bytes) {
        return TextDecoder.decode(bytes);
    }
}

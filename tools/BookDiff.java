import com.dudu.reader.service.BookParser;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.ChapterBuilder;
import com.dudu.reader.service.TextDecoder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 真实书籍差分：Java 解析结果与小程序 JS 解析器逐本比对正文长度、章节数、标题表。
 *
 * 用法：java -Xmx3g BookDiff <书籍目录> [期望TSV]
 */
public class BookDiff {

    private static int sPass;
    private static int sFail;
    private static final List<String> sDetail = new ArrayList<>();

    private static void ok(String name, boolean cond, String detail) {
        if (cond) {
            sPass++;
        } else {
            sFail++;
            sDetail.add("FAIL  " + name + "  " + detail);
        }
    }

    public static void main(String[] args) throws IOException {
        String dir = args.length > 0 ? args[0] : "D:/workbuddy/小程序/测试书";
        String expectPath = args.length > 1 ? args[1] : "build/js-books.tsv";

        List<String> lines = Files.readAllLines(new File(expectPath).toPath(), StandardCharsets.UTF_8);
        for (String line : lines) {
            if (line.trim().isEmpty()) {
                continue;
            }
            String[] cols = line.split("\t", -1);
            if (cols.length < 4) {
                continue;
            }
            checkOne(new File(dir, cols[0]), cols);
        }
        System.out.println();
        if (!sDetail.isEmpty()) {
            for (String detail : sDetail) {
                System.out.println(detail);
            }
        }
        System.out.println("===== 真实书籍差分 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.exit(1);
        }
    }

    private static void checkOne(File file, String[] cols) {
        String name = cols[0];
        int expectLen = Integer.parseInt(cols[1]);
        int expectChapters = Integer.parseInt(cols[2]);
        String expectHeads = cols[3];

        if (!file.isFile()) {
            ok(name + " 存在", false, file.getPath());
            return;
        }
        String text;
        List<BookParser.Heading> headings = new ArrayList<>();
        try {
            if (BookParser.isZipBook(name) || BookParser.isMobiBook(name)) {
                BookParser.Parsed parsed = BookParser.parse(file, name);
                text = parsed.mText;
                headings = parsed.mHeadings;
            } else {
                text = TextDecoder.decode(Files.readAllBytes(file.toPath()));
            }
        } catch (IllegalStateException e) {
            ok(name + " 解析不抛异常", false, String.valueOf(e.getMessage()));
            return;
        } catch (IOException e) {
            ok(name + " 读取成功", false, String.valueOf(e.getMessage()));
            return;
        } catch (OutOfMemoryError e) {
            ok(name + " 内存足够", false, "需要更大的 -Xmx");
            return;
        }

        ok(name + " 正文长度", text.length() == expectLen,
                text.length() + " vs " + expectLen);
        List<Chapter> chapters = ChapterBuilder.build(text, headings);
        ok(name + " 章节数", chapters.size() == expectChapters,
                chapters.size() + " vs " + expectChapters);
        ok(name + " 章节标题与偏移", expectHeads.equals(headsJson(chapters)), headsDiff(expectHeads, chapters));
    }

    private static String headsDiff(String expect, List<Chapter> chapters) {
        String actual = headsJson(chapters);
        if (expect.equals(actual)) {
            return "";
        }
        int at = 0;
        int limit = Math.min(expect.length(), actual.length());
        while (at < limit && expect.charAt(at) == actual.charAt(at)) {
            at++;
        }
        int from = Math.max(0, at - 60);
        return "首个差异 @" + at + "  期望[" + expect.substring(from, Math.min(expect.length(), at + 60))
                + "]  实际[" + actual.substring(from, Math.min(actual.length(), at + 60)) + "]";
    }

    private static String headsJson(List<Chapter> chapters) {
        List<String> parts = new ArrayList<>(chapters.size());
        for (Chapter chapter : chapters) {
            parts.add("{\"title\":\"" + escape(chapter.mTitle) + "\",\"charStart\":"
                    + chapter.mCharStart + "}");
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
}

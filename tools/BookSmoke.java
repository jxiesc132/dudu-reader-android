import com.dudu.reader.service.BookParser;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.ChapterBuilder;
import com.dudu.reader.service.TextDecoder;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 真机书籍导入冒烟：按 App 里 ShelfActivity.parseFile 的同一条路走一遍，
 * 验证每个文件都能解析出正文、章节表正常。
 *
 * 用法：java -cp build/classes BookSmoke <书籍目录> [只测某个文件名关键字]
 */
public class BookSmoke {
    private static int sOk;
    private static int sFail;
    private static final List<String> sFailures = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        String dir = args.length > 0 ? args[0] : "build/samples";
        String only = args.length > 1 ? args[1] : null;
        File root = new File(dir);
        File[] files = root.listFiles();
        if (files == null) {
            System.out.println("目录不可读：" + dir);
            System.exit(1);
        }
        Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile() || !isSupported(name)) {
                continue;
            }
            if (only != null && !name.contains(only)) {
                continue;
            }
            checkOne(file, name);
        }
        System.out.println();
        System.out.println("===== 导入冒烟 通过 " + sOk + " / 失败 " + sFail + " =====");
        for (String f : sFailures) {
            System.out.println("  FAIL " + f);
        }
        if (sFail > 0) {
            System.exit(1);
        }
    }

    private static boolean isSupported(String name) {
        String ext = BookParser.extOf(name);
        return "txt".equals(ext) || "epub".equals(ext) || "docx".equals(ext)
                || "mobi".equals(ext) || "azw3".equals(ext) || "azw".equals(ext)
                || "prc".equals(ext);
    }

    private static void checkOne(File file, String name) {
        long t0 = System.currentTimeMillis();
        try {
            String text;
            List<Chapter> chapters;
            if (BookParser.isZipBook(name) || BookParser.isMobiBook(name)) {
                BookParser.Parsed parsed = BookParser.parse(file, name);
                if (parsed == null || parsed.isEmpty()) {
                    throw new IllegalStateException("解析为空");
                }
                text = parsed.mText;
                chapters = ChapterBuilder.buildForReader(text, parsed.mHeadings);
            } else {
                text = TextDecoder.decode(readAll(file));
                if (text.trim().isEmpty()) {
                    throw new IllegalStateException("正文为空");
                }
                chapters = ChapterBuilder.buildForReader(text, null);
            }
            long cost = System.currentTimeMillis() - t0;
            sOk++;
            System.out.println("PASS  " + pad(name, 60) + "  " + pad(String.valueOf(text.length()), 9)
                    + " 字  " + pad(String.valueOf(chapters.size()), 6) + " 章  " + cost + "ms");
        } catch (Throwable e) {
            sFail++;
            String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            sFailures.add(name + "  " + msg);
            System.out.println("FAIL  " + pad(name, 60) + "  " + msg);
        }
    }

    private static byte[] readAll(File file) throws Exception {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static String pad(String s, int w) {
        StringBuilder b = new StringBuilder(s);
        int vis = 0;
        for (int i = 0; i < s.length(); i++) {
            vis += s.charAt(i) > 0x2E80 ? 2 : 1;
        }
        while (vis < w) {
            b.append(' ');
            vis++;
        }
        return b.toString();
    }
}

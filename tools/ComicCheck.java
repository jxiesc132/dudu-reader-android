import com.dudu.reader.service.BookService;
import com.dudu.reader.service.ComicDoc;

import java.io.File;
import java.util.Arrays;

/**
 * CBZ / CBR 漫画解析自检：用 build/samples/sample.cbz、sample.cbr（RAR4）、sample-rar5.cbr（RAR5）
 * （由 tools/make-samples.js 生成，内含乱序文件名 + __MACOSX/隐藏文件/非图片条目干扰）
 * 验证页数、自然排序、过滤与逐页解压字节。
 * 用法：java -cp "build/classes;app/libs/junrar-android-8.1.2.jar;app/libs/slf4j-api-1.7.30.jar" ComicCheck build/samples
 */
public class ComicCheck {
    static int pass = 0;
    static int fail = 0;

    static void ok(String name, boolean cond) {
        ok(name, cond, "");
    }

    static void ok(String name, boolean cond, String detail) {
        if (cond) {
            pass++;
            System.out.println("PASS  " + name);
        } else {
            fail++;
            System.out.println("FAIL  " + name + "  " + detail);
        }
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "build/samples");
        File cbz = new File(dir, "sample.cbz");
        File cbr = new File(dir, "sample.cbr");
        File cbr5 = new File(dir, "sample-rar5.cbr");
        File broken = new File(dir, "broken.cbz");
        ok("CBZ 样本存在", cbz.isFile(), cbz.getAbsolutePath());
        ok("CBR 样本存在", cbr.isFile(), cbr.getAbsolutePath());
        ok("RAR5 样本存在", cbr5.isFile(), cbr5.getAbsolutePath());
        ok("坏样本存在", broken.isFile(), broken.getAbsolutePath());

        // ---- CBZ ----
        try (ComicDoc doc = ComicDoc.open(cbz)) {
            ok("CBZ 页数=3（过滤 __MACOSX/隐藏文件/txt）", doc.pageCount() == 3,
                    "pageCount=" + doc.pageCount());
            ok("CBZ 自然排序 p1,p2,p10", "comic/p1.png".equals(doc.pageName(0))
                    && "comic/p2.png".equals(doc.pageName(1))
                    && "comic/p10.png".equals(doc.pageName(2)),
                    doc.pageName(0) + "," + doc.pageName(1) + "," + doc.pageName(2));
            byte[] p0 = doc.pageBytes(0);
            byte[] p1 = doc.pageBytes(1);
            byte[] p2 = doc.pageBytes(2);
            ok("CBZ 第 0 页是 PNG（魔数 89 50 4E 47）", p0.length > 8 && p0[0] == (byte) 0x89
                    && p0[1] == 'P' && p0[2] == 'N' && p0[3] == 'G', "len=" + p0.length);
            ok("CBZ 三页内容互不相同", !Arrays.equals(p0, p1) && !Arrays.equals(p1, p2));
            ok("CBZ 第 0 页是 p1（底色 30,40,50 → PLTE 第 3~5 字节）",
                    hasPalette(p0, 30, 40, 50), "palette mismatch");
            ok("CBZ 第 2 页是 p10（底色 10,20,30）", hasPalette(p2, 10, 20, 30), "palette mismatch");
            ok("CBZ 未加密", !doc.isEncrypted());
        }

        // ---- CBR（RAR4）----
        try (ComicDoc doc = ComicDoc.open(cbr)) {
            ok("CBR 页数=3（过滤 __MACOSX/隐藏文件/txt）", doc.pageCount() == 3,
                    "pageCount=" + doc.pageCount());
            ok("CBR 自然排序 01,02,10", "pages/01.png".equals(doc.pageName(0))
                    && "pages/02.png".equals(doc.pageName(1))
                    && "pages/10.png".equals(doc.pageName(2)),
                    doc.pageName(0) + "," + doc.pageName(1) + "," + doc.pageName(2));
            byte[] p0 = doc.pageBytes(0);
            byte[] p1 = doc.pageBytes(1);
            byte[] p2 = doc.pageBytes(2);
            ok("CBR 第 0 页是 PNG（魔数）", p0.length > 8 && p0[0] == (byte) 0x89
                    && p0[1] == 'P' && p0[2] == 'N' && p0[3] == 'G', "len=" + p0.length);
            ok("CBR 三页内容互不相同", !Arrays.equals(p0, p1) && !Arrays.equals(p1, p2));
            ok("CBR 第 0 页是 01（底色 10,60,10）", hasPalette(p0, 10, 60, 10), "palette mismatch");
            ok("CBR 第 1 页是 02（底色 60,10,10）", hasPalette(p1, 60, 10, 10), "palette mismatch");
            ok("CBR 第 2 页是 10（底色 10,10,60）", hasPalette(p2, 10, 10, 60), "palette mismatch");
            ok("CBR 未加密", !doc.isEncrypted());
            boolean oob = false;
            try {
                doc.pageBytes(3);
            } catch (ComicDoc.ComicException e) {
                oob = true;
            }
            ok("CBR 越界页码抛 ComicException", oob);
        }

        // ---- CBR（RAR5）----
        try (ComicDoc doc = ComicDoc.open(cbr5)) {
            ok("RAR5 页数=3（过滤 __MACOSX/隐藏文件/txt）", doc.pageCount() == 3,
                    "pageCount=" + doc.pageCount());
            ok("RAR5 自然排序 1,2,10", "pics/1.png".equals(doc.pageName(0))
                    && "pics/2.png".equals(doc.pageName(1))
                    && "pics/10.png".equals(doc.pageName(2)),
                    doc.pageName(0) + "," + doc.pageName(1) + "," + doc.pageName(2));
            byte[] p0 = doc.pageBytes(0);
            byte[] p1 = doc.pageBytes(1);
            byte[] p2 = doc.pageBytes(2);
            ok("RAR5 第 0 页是 PNG（魔数）", p0.length > 8 && p0[0] == (byte) 0x89
                    && p0[1] == 'P' && p0[2] == 'N' && p0[3] == 'G', "len=" + p0.length);
            ok("RAR5 三页内容互不相同", !Arrays.equals(p0, p1) && !Arrays.equals(p1, p2));
            ok("RAR5 第 0 页是 1（底色 20,20,90）", hasPalette(p0, 20, 20, 90), "palette mismatch");
            ok("RAR5 第 2 页是 10（底色 90,20,20）", hasPalette(p2, 90, 20, 20), "palette mismatch");
            ok("RAR5 未加密", !doc.isEncrypted());
        }

        // ---- 坏文件 ----
        boolean bad = false;
        try (ComicDoc doc = ComicDoc.open(broken)) {
            bad = doc.pageCount() >= 0;
        } catch (ComicDoc.ComicException e) {
            bad = true;
        }
        ok("坏 cbz 抛 ComicException", bad);
        boolean missing = false;
        try (ComicDoc doc = ComicDoc.open(new File(dir, "no-such.cbz"))) {
            missing = false;
        } catch (ComicDoc.ComicException e) {
            missing = true;
        }
        ok("不存在的文件抛 ComicException", missing);

        // ---- 书架元数据 ----
        BookService.Book b = new BookService.Book();
        b.mFileName = "海贼王.cbz";
        b.mPageCount = 120;
        b.mProgressText = "12.5%";
        ok("isComicBook 认 cbz", BookService.isComicBook(b));
        b.mFileName = "海贼王.cbr";
        ok("isComicBook 认 cbr", BookService.isComicBook(b));
        b.mFileName = "书.pdf";
        ok("isComicBook 不认 pdf", !BookService.isComicBook(b));
        ok("isPageBook 认 pdf/cbz/cbr", BookService.isPageBook(b)
                && BookService.isPageBook(book("a.cbz", 3)) && BookService.isPageBook(book("a.cbr", 3)));
        BookService.Book metaBook = book("海贼王.cbr", 120);
        metaBook.mProgressText = "12.5%";
        ok("shelfMeta 漫画显示页数", "120 页 · 12.5% · CBR".equals(BookService.shelfMeta(metaBook)),
                BookService.shelfMeta(metaBook));
        ok("shelfMeta 漫画未读", "3 页 · 未读 · CBZ".equals(BookService.shelfMeta(book("a.cbz", 3))),
                BookService.shelfMeta(book("a.cbz", 3)));
        ok("shelfMeta 漫画页数未知显示格式", "CBZ · 未读 · CBZ".equals(BookService.shelfMeta(book("a.cbz", 0))),
                BookService.shelfMeta(book("a.cbz", 0)));

        System.out.println("ComicCheck: pass=" + pass + " fail=" + fail);
        if (fail > 0) {
            System.exit(1);
        }
    }

    private static BookService.Book book(String name, int pages) {
        BookService.Book b = new BookService.Book();
        b.mFileName = name;
        b.mPageCount = pages;
        return b;
    }

    /** 8-bit 调色板 PNG：PLTE 块（标签 "PLTE"）之后的前 3 个字节就是第 0 号颜色 */
    private static boolean hasPalette(byte[] png, int r, int g, int b) {
        for (int i = 8; i + 8 <= png.length; i++) {
            if (png[i] == 'P' && png[i + 1] == 'L' && png[i + 2] == 'T' && png[i + 3] == 'E') {
                return (png[i + 4] & 0xff) == r && (png[i + 5] & 0xff) == g
                        && (png[i + 6] & 0xff) == b;
            }
        }
        return false;
    }
}

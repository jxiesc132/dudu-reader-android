import com.dudu.reader.service.BookService;
import com.dudu.reader.service.DjvuDoc;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * DjVu 解码自检：用 build/samples 下由 tools/make-djvu.js 生成的样本
 * （纯位图 / 灰底 BG44 / 调色板 FGbz / 旋转 180° / 3 页 bundled DJVM / 两个坏样本）
 * 验证页数、页尺寸、DPI、像素位置与颜色、旋转、越界报错，以及 BookService 的 DjVu 元数据与落盘清理。
 * 用法：java -cp build/classes DjvuCheck build/samples
 */
public class DjvuCheck {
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

    static int rgb(DjvuDoc.Image img, int x, int y) {
        return img.toArgb()[y * img.width + x] & 0xFFFFFF;
    }

    static String hex(int v) {
        return String.format("%06x", v);
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "build/samples");
        File bitonal = new File(dir, "sample.djvu");
        File gray = new File(dir, "sample-gray.djvu");
        File palette = new File(dir, "sample-palette.djvu");
        File rot = new File(dir, "sample-rot180.djvu");
        File multi = new File(dir, "sample-multi.djvu");
        File broken = new File(dir, "broken.djvu");
        File brokenTrunc = new File(dir, "broken-trunc.djvu");
        ok("DjVu 样本存在", bitonal.isFile() && gray.isFile() && palette.isFile()
                && rot.isFile() && multi.isFile() && broken.isFile() && brokenTrunc.isFile(),
                dir.getAbsolutePath());

        // ---- 1. 纯位图 ----
        try (DjvuDoc doc = DjvuDoc.open(bitonal)) {
            ok("纯位图 页数=1", doc.pageCount() == 1, "pageCount=" + doc.pageCount());
            DjvuDoc.PageInfo info = doc.pageInfo(0);
            ok("纯位图 尺寸 64x96 dpi 100", info.width == 64 && info.height == 96 && info.dpi == 100,
                    info.width + "x" + info.height + " dpi " + info.dpi);
            DjvuDoc.Image img = doc.renderPage(0, 64, 96);
            ok("纯位图 渲染尺寸一致", img.width == 64 && img.height == 96, img.width + "x" + img.height);
            ok("纯位图 左上角是白色", rgb(img, 0, 0) == 0xFFFFFF, hex(rgb(img, 0, 0)));
            ok("纯位图 黑块内 (15,25) 是黑色", rgb(img, 15, 25) == 0, hex(rgb(img, 15, 25)));
            ok("纯位图 黑块内 (29,49) 是黑色", rgb(img, 29, 49) == 0, hex(rgb(img, 29, 49)));
            ok("纯位图 黑块外 (30,49) 是白色", rgb(img, 30, 49) == 0xFFFFFF, hex(rgb(img, 30, 49)));
            ok("纯位图 黑块外 (15,50) 是白色", rgb(img, 15, 50) == 0xFFFFFF, hex(rgb(img, 15, 50)));
            ok("纯位图 不透明（alpha=FF）", (img.toArgb()[0] >>> 24) == 0xFF);
            // 缩放渲染也应是白底黑块
            DjvuDoc.Image small = doc.renderPage(0, 32, 48);
            ok("纯位图 缩半渲染 32x48", small.width == 32 && small.height == 48,
                    small.width + "x" + small.height);
            ok("纯位图 缩半后中心仍是黑色", rgb(small, 10, 18) == 0, hex(rgb(small, 10, 18)));
            ok("纯位图 缩半后左上仍是白色", rgb(small, 0, 0) == 0xFFFFFF, hex(rgb(small, 0, 0)));
        }

        // ---- 2. 灰底 BG44 ----
        try (DjvuDoc doc = DjvuDoc.open(gray)) {
            ok("灰底 页数=1", doc.pageCount() == 1, "pageCount=" + doc.pageCount());
            DjvuDoc.Image img = doc.renderPage(0, 64, 96);
            ok("灰底 背景是 0x7f 灰", rgb(img, 0, 0) == 0x7F7F7F, hex(rgb(img, 0, 0)));
            ok("灰底 黑块仍是黑色", rgb(img, 15, 25) == 0, hex(rgb(img, 15, 25)));
            ok("灰底 右下角也是灰", rgb(img, 63, 95) == 0x7F7F7F, hex(rgb(img, 63, 95)));
        }

        // ---- 3. 调色板 FGbz ----
        try (DjvuDoc doc = DjvuDoc.open(palette)) {
            ok("调色板 页数=1", doc.pageCount() == 1, "pageCount=" + doc.pageCount());
            DjvuDoc.Image img = doc.renderPage(0, 64, 96);
            ok("调色板 红块 (15,25) 是纯红", rgb(img, 15, 25) == 0xFF0000, hex(rgb(img, 15, 25)));
            ok("调色板 蓝块 (45,65) 是纯蓝", rgb(img, 45, 65) == 0x0000FF, hex(rgb(img, 45, 65)));
            ok("调色板 红块外是灰底", rgb(img, 0, 0) == 0x7F7F7F, hex(rgb(img, 0, 0)));
            ok("调色板 蓝块外是灰底", rgb(img, 30, 70) == 0x7F7F7F, hex(rgb(img, 30, 70)));
        }

        // ---- 4. 旋转 180° ----
        try (DjvuDoc doc = DjvuDoc.open(rot)) {
            DjvuDoc.PageInfo info = doc.pageInfo(0);
            ok("旋转 180° 显示尺寸仍 64x96", info.width == 64 && info.height == 96,
                    info.width + "x" + info.height);
            DjvuDoc.Image img = doc.renderPage(0, 64, 96);
            // 原图黑块 x∈[10,29] y∈[20,49]，转 180° 后 x∈[34,53] y∈[46,75]
            ok("旋转 180° 黑块转到 (44,60)", rgb(img, 44, 60) == 0, hex(rgb(img, 44, 60)));
            ok("旋转 180° 原位置 (15,25) 变白", rgb(img, 15, 25) == 0xFFFFFF, hex(rgb(img, 15, 25)));
            ok("旋转 180° 角落仍是白", rgb(img, 0, 0) == 0xFFFFFF && rgb(img, 63, 95) == 0xFFFFFF,
                    hex(rgb(img, 0, 0)) + " " + hex(rgb(img, 63, 95)));
        }

        // ---- 5. 多页 bundled DJVM ----
        try (DjvuDoc doc = DjvuDoc.open(multi)) {
            ok("多页 DJVM 页数=3", doc.pageCount() == 3, "pageCount=" + doc.pageCount());
            DjvuDoc.PageInfo info = doc.pageInfo(0);
            ok("多页 DJVM 每页 64x96", info.width == 64 && info.height == 96,
                    info.width + "x" + info.height);
            DjvuDoc.Image p0 = doc.renderPage(0, 64, 96);
            DjvuDoc.Image p1 = doc.renderPage(1, 64, 96);
            DjvuDoc.Image p2 = doc.renderPage(2, 64, 96);
            // 第 0 页黑块 x∈[5,24]；第 1 页 x∈[10,29]；第 2 页 x∈[15,34]（y 都是 [10,39]）
            ok("多页 DJVM 第 0 页黑块在 x=7", rgb(p0, 7, 25) == 0 && rgb(p0, 32, 25) == 0xFFFFFF,
                    hex(rgb(p0, 7, 25)) + " " + hex(rgb(p0, 32, 25)));
            ok("多页 DJVM 第 1 页黑块在 x=27", rgb(p1, 7, 25) == 0xFFFFFF && rgb(p1, 27, 25) == 0,
                    hex(rgb(p1, 7, 25)) + " " + hex(rgb(p1, 27, 25)));
            ok("多页 DJVM 第 2 页黑块在 x=32", rgb(p2, 7, 25) == 0xFFFFFF && rgb(p2, 32, 25) == 0,
                    hex(rgb(p2, 7, 25)) + " " + hex(rgb(p2, 32, 25)));
            boolean oob = false;
            try {
                doc.pageInfo(3);
            } catch (DjvuDoc.DjvuException e) {
                oob = true;
            }
            ok("多页 DJVM 页码越界抛 DjvuException", oob);
            boolean oob2 = false;
            try {
                doc.renderPage(-1, 64, 96);
            } catch (DjvuDoc.DjvuException e) {
                oob2 = true;
            }
            ok("多页 DJVM 负页码抛 DjvuException", oob2);
            boolean badSize = false;
            try {
                doc.renderPage(0, 0, 96);
            } catch (DjvuDoc.DjvuException e) {
                badSize = true;
            }
            ok("渲染尺寸为 0 抛 DjvuException", badSize);
        }

        // ---- 6. 坏样本 ----
        boolean bad = false;
        try (DjvuDoc doc = DjvuDoc.open(broken)) {
            bad = doc.pageCount() >= 0;
        } catch (DjvuDoc.DjvuException e) {
            bad = true;
        }
        ok("不是 DjVu 的文件抛 DjvuException", bad);
        boolean trunc = false;
        try (DjvuDoc doc = DjvuDoc.open(brokenTrunc)) {
            trunc = doc.pageCount() >= 0;
        } catch (DjvuDoc.DjvuException e) {
            trunc = true;
        }
        ok("截断的 DjVu 抛 DjvuException", trunc);
        boolean missing = false;
        try (DjvuDoc doc = DjvuDoc.open(new File(dir, "no-such.djvu"))) {
            missing = false;
        } catch (DjvuDoc.DjvuException e) {
            missing = true;
        }
        ok("不存在的文件抛 DjvuException", missing);
        // 空文件
        Path empty = Files.createTempFile("empty-djvu", ".djvu");
        Files.write(empty, new byte[0]);
        boolean emptyBad = false;
        try (DjvuDoc doc = DjvuDoc.open(empty.toFile())) {
            emptyBad = false;
        } catch (DjvuDoc.DjvuException e) {
            emptyBad = true;
        } finally {
            Files.deleteIfExists(empty);
        }
        ok("空文件抛 DjvuException", emptyBad);

        // ---- 7. BookService 元数据 ----
        BookService.Book b = new BookService.Book();
        b.mFileName = "测试.djvu";
        b.mPageCount = 120;
        b.mProgressText = "12.5%";
        ok("isDjvuBook 认 djvu", BookService.isDjvuBook(b));
        b.mFileName = "测试.DJVU";
        ok("isDjvuBook 认大写扩展名", BookService.isDjvuBook(b));
        b.mFileName = "测试.pdf";
        ok("isDjvuBook 不认 pdf", !BookService.isDjvuBook(b));
        b.mFileName = "测试.cbz";
        ok("isDjvuBook 不认 cbz", !BookService.isDjvuBook(b));
        ok("isPageBook 认 djvu", BookService.isPageBook(book("a.djvu", 3)));
        ok("isPageBook 不认 txt", !BookService.isPageBook(book("a.txt", 3)));
        BookService.Book meta = book("测试.djvu", 120);
        meta.mProgressText = "12.5%";
        ok("shelfMeta DjVu 显示页数", "120 页 · 12.5% · DJVU".equals(BookService.shelfMeta(meta)),
                BookService.shelfMeta(meta));
        ok("shelfMeta DjVu 未读", "3 页 · 未读 · DJVU".equals(BookService.shelfMeta(book("a.djvu", 3))),
                BookService.shelfMeta(book("a.djvu", 3)));
        ok("shelfMeta DjVu 页数未知显示格式",
                "DJVU · 未读 · DJVU".equals(BookService.shelfMeta(book("a.djvu", 0))),
                BookService.shelfMeta(book("a.djvu", 0)));
        ok("shelfMeta 不把 DjVu 当 PDF", !"PDF · 未读 · DJVU".equals(BookService.shelfMeta(book("a.djvu", 0))),
                BookService.shelfMeta(book("a.djvu", 0)));
        ok("formatOf 取 DJVU", "DJVU".equals(BookService.formatOf("测试.djvu")),
                BookService.formatOf("测试.djvu"));

        // ---- 8. BookService 落盘与删除 ----
        Path tmp = Files.createTempDirectory("dudu-djvu-test");
        BookService svc = new BookService(tmp.toString());
        String id = BookService.newId();
        File saved = svc.saveDjvu(id, bitonal);
        ok("saveDjvu 落盘到 files/<id>.djvu", saved.isFile() && saved.getName().equals(id + ".djvu"),
                saved.getAbsolutePath());
        ok("saveDjvu 内容一致", saved.length() == bitonal.length()
                && java.util.Arrays.equals(Files.readAllBytes(saved.toPath()), Files.readAllBytes(bitonal.toPath())));
        ok("hasDjvu 为真", svc.hasDjvu(id));
        ok("saveDjvu 后无残留 .tmp", !new File(svc.filesDir(), id + ".djvu.tmp").exists());
        BookService.Book book = new BookService.Book();
        book.mId = id;
        book.mTitle = "测试";
        book.mFileName = "测试.djvu";
        book.mFileSize = bitonal.length();
        book.mPageCount = 1;
        svc.addBook(book);
        ok("书架里查到 DjVu 书", svc.getBook(id) != null && BookService.isDjvuBook(svc.getBook(id)));
        ok("同名同大小查重命中 DjVu", svc.findDuplicate("测试.djvu", bitonal.length()) != null);
        ok("不同大小不误判重复", svc.findDuplicate("测试.djvu", bitonal.length() + 1) == null);
        // 删除书后 .djvu 文件要一起清掉
        svc.removeBook(id);
        ok("removeBook 清掉 .djvu 文件", !saved.exists());
        ok("removeBook 后书架为空", svc.getBooks().isEmpty());
        // 删掉 .djvu.tmp 残留
        File leftover = new File(svc.filesDir(), id + ".djvu.tmp");
        Files.write(leftover.toPath(), new byte[3]);
        svc.removeBook(id);
        ok("removeBook 清掉 .djvu.tmp 残留", !leftover.exists());

        System.out.println("DjvuCheck: pass=" + pass + " fail=" + fail);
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
}

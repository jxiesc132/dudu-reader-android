import com.dudu.reader.service.CcittFax;
import com.dudu.reader.service.PdfDoc;

import java.io.File;
import java.util.List;

/**
 * PDF 解析自检：用 build/samples/sample-scan.pdf（3 页 200x280 的 G4 扫描图，
 * 由 tools/make-pdf.js 生成）验证页树、图像参数、G4 解码像素与页间差异。
 * 用法：java -cp build/classes PdfCheck build/samples
 */
public class PdfCheck {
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
        File pdf = new File(dir, "sample-scan.pdf");
        ok("样本存在", pdf.isFile(), pdf.getAbsolutePath());

        PdfDoc doc = PdfDoc.open(pdf);
        ok("页数=3", doc.pageCount() == 3, "pageCount=" + doc.pageCount());
        List<Integer> pages = doc.pageObjectNumbers();
        ok("页对象 3 个", pages.size() == 3, "size=" + pages.size());

        // 第 0 页：200x280，CCITT G4，K=-1
        List<PdfDoc.ImageInfo> imgs = doc.imagesOfPage(0);
        ok("第 0 页有 1 张图", imgs.size() == 1, "imgs=" + imgs.size());
        PdfDoc.ImageInfo img = imgs.get(0);
        ok("图像 200x280", img.mWidth == 200 && img.mHeight == 280,
                img.mWidth + "x" + img.mHeight);
        ok("滤镜 CCITTFaxDecode", "CCITTFaxDecode".equals(img.mFilter), img.mFilter);
        ok("K=-1 (G4)", img.mK == -1, "k=" + img.mK);
        ok("Columns=200 Rows=280", img.mColumns == 200 && img.mRows == 280,
                img.mColumns + "x" + img.mRows);
        ok("ImageMask", img.mImageMask);

        // 解码第 0 页：按 make-pdf.js 的画法，第 0 页（pageNo=1）应满足
        //  - 行 0..3 全黑（上下粗边）
        //  - 行 40..42 是 [20,180) 的横杠
        //  - 行 61..77 是 [30,120) 的黑块（pageNo=1 时 60+18=78 上界）
        byte[] bits = img.decode();
        int rb = (200 + 7) / 8;
        ok("解码字节数 7000", bits.length == 7000, "len=" + bits.length);
        ok("第 0 行全黑", rowAll(bits, rb, 0, 0, 200), "row0 not all black");
        ok("第 3 行全黑", rowAll(bits, rb, 3, 0, 200), "row3 not all black");
        ok("第 4 行全白", rowNone(bits, rb, 4, 0, 200), "row4 not blank");
        ok("第 40 行横杠 [20,180)", rowSpan(bits, rb, 40, 20, 180), "row40 mismatch");
        ok("第 39 行无横杠", rowNone(bits, rb, 39, 0, 200), "row39 not blank");
        ok("第 61 行黑块 [30,120)", rowSpan(bits, rb, 61, 30, 120), "row61 mismatch");
        ok("第 78 行黑块结束", rowNone(bits, rb, 78, 0, 200), "row78 not blank");

        // 三页内容互不相同（每页黑块长度不同）
        byte[] b1 = doc.imagesOfPage(1).get(0).decode();
        byte[] b2 = doc.imagesOfPage(2).get(0).decode();
        ok("三页位图互不相同", !java.util.Arrays.equals(bits, b1)
                && !java.util.Arrays.equals(b1, b2), "pages identical");

        // 页尺寸一致
        ok("第 1 页 200x280", doc.imagesOfPage(1).get(0).mWidth == 200);
        ok("第 2 页 200x280", doc.imagesOfPage(2).get(0).mWidth == 200);

        // 页面 /MediaBox
        float[] box = doc.mediaBox(doc.pageDict(0));
        ok("MediaBox 200x280", box[2] == 200f && box[3] == 280f,
                box[0] + "," + box[1] + "," + box[2] + "," + box[3]);

        // G3 一维：CcittFax 的 G3 分支至少不能崩（用 G4 流喂 G3 会早退，不应异常）
        byte[] g3 = CcittFax.decode(bits, 200, 280, false);
        ok("G3 解码不崩且长度正确", g3 != null && g3.length == 7000, "len=" + (g3 == null ? -1 : g3.length));

        // 非 PDF 文件应被 isPdf 识别为否
        ok("isPdf 对自身为真", PdfDoc.isPdf(pdf));
        ok("isPdf 对空文件为假", !PdfDoc.isPdf(new File(dir, "sample.epub")));

        doc.close();
        System.out.println("PdfCheck: pass=" + pass + " fail=" + fail);
        if (fail > 0) {
            System.exit(1);
        }
    }

    /** 该行 [from,to) 全黑 */
    static boolean rowAll(byte[] bits, int rb, int row, int from, int to) {
        for (int x = from; x < to; x++) {
            if ((bits[row * rb + (x >> 3)] & (0x80 >> (x & 7))) == 0) {
                return false;
            }
        }
        return true;
    }

    /** 该行 [from,to) 全白 */
    static boolean rowNone(byte[] bits, int rb, int row, int from, int to) {
        for (int x = from; x < to; x++) {
            if ((bits[row * rb + (x >> 3)] & (0x80 >> (x & 7))) != 0) {
                return false;
            }
        }
        return true;
    }

    /** 该行恰好 [s,e) 黑，其余白 */
    static boolean rowSpan(byte[] bits, int rb, int row, int s, int e) {
        for (int x = 0; x < 200; x++) {
            boolean ink = (bits[row * rb + (x >> 3)] & (0x80 >> (x & 7))) != 0;
            boolean want = x >= s && x < e;
            if (ink != want) {
                return false;
            }
        }
        return true;
    }
}

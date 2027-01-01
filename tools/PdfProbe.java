import com.dudu.reader.service.CcittFax;
import com.dudu.reader.service.PdfDoc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** 离线自检：打开 PDF、列出页数、解第 N 页的图像并写成 PGM 供肉眼/像素比对 */
public class PdfProbe {

    public static void main(String[] args) throws Exception {
        File f = new File(args[0]);
        PdfDoc doc = PdfDoc.open(f);
        System.out.println("pageCount=" + doc.pageCount());
        List<Integer> pages = doc.pageObjectNumbers();
        System.out.println("pages.size=" + pages.size());
        int want = args.length > 1 ? Integer.parseInt(args[1]) : 0;
        int count = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        for (int i = 0; i < count; i++) {
            int idx = want + i;
            if (idx >= pages.size()) {
                break;
            }
            long t0 = System.currentTimeMillis();
            List<PdfDoc.ImageInfo> imgs = doc.imagesOfPage(idx);
            if (imgs.isEmpty()) {
                System.out.println("page " + idx + " obj=" + pages.get(idx) + " NO IMAGE");
                continue;
            }
            PdfDoc.ImageInfo img = imgs.get(0);
            byte[] bitmap = img.decode();
            long t1 = System.currentTimeMillis();
            System.out.println("page " + idx + " obj=" + pages.get(idx) + " " + img.mWidth + "x" + img.mHeight
                    + " filter=" + img.mFilter + " bpc=" + img.mBitsPerComponent
                    + " mask=" + img.mImageMask + " invert=" + img.mDecodeInvert
                    + " k=" + img.mK + " cols=" + img.mColumns + " rows=" + img.mRows
                    + " bytes=" + bitmap.length + " in " + (t1 - t0) + "ms");
            if (args.length > 3) {
                String out = args[3] + "_p" + idx + ".pgm";
                writePgm(out, bitmap, img.mWidth, img.mHeight);
                System.out.println("wrote " + out);
            }
        }
        doc.close();
    }

    static void writePgm(String path, byte[] bits, int w, int h) throws IOException {
        int rowBytes = (w + 7) / 8;
        try (FileOutputStream out = new FileOutputStream(path)) {
            out.write(("P5\n" + w + " " + h + "\n255\n").getBytes("US-ASCII"));
            for (int y = 0; y < h; y++) {
                byte[] row = new byte[w];
                for (int x = 0; x < w; x++) {
                    boolean black = (bits[y * rowBytes + (x >> 3)] & (0x80 >> (x & 7))) != 0;
                    row[x] = (byte) (black ? 0 : 255);
                }
                out.write(row);
            }
        }
    }
}

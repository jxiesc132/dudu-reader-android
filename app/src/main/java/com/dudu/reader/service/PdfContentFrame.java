package com.dudu.reader.service;

import java.util.ArrayList;
import java.util.List;

/**
 * PDF 页面「有字区域」（内容框）的探测。
 *
 * <p>扫描书每页四周都有一圈留白（书脊边、页眉页脚空白），整页适配到屏幕上字就偏小。
 * 这里把一页位图按行 / 列统计墨量，去掉孤立的扫描噪点块，得到墨迹包围盒（归一化 0~1）；
 * 一本书等距抽若干页取并集再加安全边，得到全书统一的「内容框」，阅读时按它适配屏幕
 * （等于自动裁掉四周留白，换页时字的大小不跳）。</p>
 *
 * <p>为什么是「全书统一」而不是「每页各自」：每页正文的墨迹框都会差几个百分点，
 * 逐页贴合会让字号每翻一页就变一点，读起来晃眼。</p>
 *
 * <p>纯 Java，不依赖 Android，可放进 tools/check.sh 做自检。</p>
 *
 * @author AI-Generated
 */
public final class PdfContentFrame {

    /** 抽样页数（首页到末页等距取点） */
    public static final int SAMPLE_PAGES = 17;
    /** 有效样本少于此数就不做内容框 */
    public static final int MIN_SAMPLES = 3;
    /** 内容框的宽、高都至少占页面这么大才算「正文页」（章首页、标题页、空白页不算） */
    public static final float MIN_FILL = 0.40f;
    /** 单页内容框四周留的余量（归一化） */
    public static final float BOX_PAD = 0.005f;
    /** 全书统一框再放宽的安全边（归一化），保证换到任何一页都不裁字 */
    public static final float MARGIN = 0.02f;
    /** 按内容框适配比整页适配至少能放大这么多倍才值得做，否则整页适配就行 */
    public static final float MIN_GAIN = 1.04f;
    /** 灰度 / ARGB 里亮度低于它算墨 */
    public static final int INK_LUMA = 128;

    private PdfContentFrame() {
    }

    /** 归一化内容框：l/t/r/b ∈ [0,1]，相对页面宽高 */
    public static final class Box {
        public final float l;
        public final float t;
        public final float r;
        public final float b;

        public Box(float l, float t, float r, float b) {
            this.l = l;
            this.t = t;
            this.r = r;
            this.b = b;
        }

        public float width() {
            return r - l;
        }

        public float height() {
            return b - t;
        }

        public float centerU() {
            return (l + r) / 2f;
        }

        public float centerV() {
            return (t + b) / 2f;
        }

        @Override
        public String toString() {
            return String.format(java.util.Locale.ROOT, "Box(%.4f,%.4f,%.4f,%.4f)", l, t, r, b);
        }
    }

    // ---------------------------------------------------------------- 单页内容框

    /**
     * 一页 1bpp 打包位图（每字节 8 像素、高位在前、1 = 墨）的内容框；空白 / 只有噪点 → null。
     */
    public static Box boxOfBits(byte[] bits, int w, int h) {
        if (bits == null || w <= 0 || h <= 0) {
            return null;
        }
        int rowBytes = (w + 7) / 8;
        if ((long) rowBytes * h > bits.length) {
            return null;
        }
        int[] rowInk = new int[h];
        int[] colInk = new int[w];
        for (int y = 0; y < h; y++) {
            int base = y * rowBytes;
            int count = 0;
            for (int bx = 0; bx < rowBytes; bx++) {
                int v = bits[base + bx] & 0xFF;
                if (v == 0) {
                    continue;
                }
                int x0 = bx * 8;
                for (int k = 0; k < 8; k++) {
                    if ((v & (0x80 >> k)) != 0) {
                        int x = x0 + k;
                        if (x < w) {
                            colInk[x]++;
                            count++;
                        }
                    }
                }
            }
            rowInk[y] = count;
        }
        return boxOf(rowInk, colInk, w, h);
    }

    /** 一页 ARGB 像素（亮度 &lt; {@link #INK_LUMA} 算墨）的内容框 */
    public static Box boxOfArgb(int[] argb, int w, int h) {
        if (argb == null || w <= 0 || h <= 0 || argb.length < w * h) {
            return null;
        }
        int[] rowInk = new int[h];
        int[] colInk = new int[w];
        for (int y = 0; y < h; y++) {
            int base = y * w;
            int count = 0;
            for (int x = 0; x < w; x++) {
                int c = argb[base + x];
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                // 整数近似亮度，不用浮点
                if ((r * 77 + g * 150 + b * 29) >> 8 < INK_LUMA) {
                    colInk[x]++;
                    count++;
                }
            }
            rowInk[y] = count;
        }
        return boxOf(rowInk, colInk, w, h);
    }

    /** 行 / 列墨量投影 → 内容框（带 {@link #BOX_PAD} 余量） */
    private static Box boxOf(int[] rowInk, int[] colInk, int w, int h) {
        // 行：一行里墨点多于页宽 1% 才算「这行有字」；块内允许 1.2% 页高的空隙（字间空隙）；
        // 块长不足 2% 页高的当噪点丢掉（扫描件边角的孤点）。
        int[] rows = span(rowInk, Math.max(2, Math.round(w * 0.01f)),
                Math.max(2, Math.round(h * 0.012f)), Math.max(3, Math.round(h * 0.02f)));
        int[] cols = span(colInk, Math.max(2, Math.round(h * 0.01f)),
                Math.max(2, Math.round(w * 0.02f)), Math.max(3, Math.round(w * 0.02f)));
        if (rows == null || cols == null) {
            return null;
        }
        return new Box(
                clamp01(cols[0] / (float) w - BOX_PAD),
                clamp01(rows[0] / (float) h - BOX_PAD),
                clamp01((cols[1] + 1) / (float) w + BOX_PAD),
                clamp01((rows[1] + 1) / (float) h + BOX_PAD));
    }

    /**
     * 一维墨量投影 → 有效块的首尾（含端点）；没有有效块返回 null。
     * 墨量 ≥ thr 的连续段（中间允许 gap 的空隙）算一个块，块长（首尾距离）≥ minLen 才要。
     */
    private static int[] span(int[] ink, int thr, int gap, int minLen) {
        int n = ink.length;
        int first = -1;
        int last = -1;
        int start = -1;
        int end = -1;
        for (int i = 0; i < n; i++) {
            if (ink[i] >= thr) {
                if (start < 0) {
                    start = i;
                }
                end = i;
            } else if (start >= 0 && i - end > gap) {
                if (end - start + 1 >= minLen) {
                    if (first < 0) {
                        first = start;
                    }
                    last = end;
                }
                start = -1;
            }
        }
        if (start >= 0 && end - start + 1 >= minLen) {
            if (first < 0) {
                first = start;
            }
            last = end;
        }
        return first < 0 ? null : new int[]{first, last};
    }

    // ---------------------------------------------------------------- 全书统一框

    /** 这一页的内容框算不算「正文页」：宽高都够大（章首页 / 空白页 / 只有一行标题的页不要） */
    public static boolean usable(Box box) {
        return box != null && box.width() >= MIN_FILL && box.height() >= MIN_FILL;
    }

    /** 若干页内容框的并集（最小外接框） */
    public static Box union(List<Box> boxes) {
        if (boxes == null || boxes.isEmpty()) {
            return null;
        }
        float l = 1f;
        float t = 1f;
        float r = 0f;
        float b = 0f;
        for (Box x : boxes) {
            l = Math.min(l, x.l);
            t = Math.min(t, x.t);
            r = Math.max(r, x.r);
            b = Math.max(b, x.b);
        }
        return new Box(l, t, r, b);
    }

    /** 四周放宽 margin */
    public static Box pad(Box box, float margin) {
        return new Box(clamp01(box.l - margin), clamp01(box.t - margin),
                clamp01(box.r + margin), clamp01(box.b + margin));
    }

    /** 按内容框适配相对整页适配能放大的倍数 */
    public static float gain(Box frame, float viewW, float viewH, float pageW, float pageH) {
        float pageFit = Math.min(viewW / pageW, viewH / pageH);
        float contentFit = Math.min(viewW / (frame.width() * pageW), viewH / (frame.height() * pageH));
        return pageFit > 0f ? contentFit / pageFit : 1f;
    }

    /**
     * 全书统一内容框：等距抽 {@link #SAMPLE_PAGES} 页，取各正文页墨迹框的并集再加 {@link #MARGIN}。
     * 不是整页扫描书、样本不够、或放大收益不到 {@link #MIN_GAIN} → null（调用方按整页适配）。
     *
     * @param doc       打开的 PDF（自带解析器）
     * @param pageCount 总页数
     * @param viewW     视图宽（px），用于判断放大收益
     * @param viewH     视图高（px）
     */
    public static Box probe(PdfDoc doc, int pageCount, float viewW, float viewH) {
        if (doc == null || pageCount <= 0 || viewW <= 0f || viewH <= 0f) {
            return null;
        }
        // 先看首页和中间页：都不是「整页一张 CCITT 图」→ 不是扫描书，直接不做
        // （系统渲染的纯文字 / 图文混排页边距本来就小，做了也不划算）
        if (scanImageOfPage(doc, 0) == null && scanImageOfPage(doc, pageCount / 2) == null) {
            return null;
        }
        int k = Math.min(SAMPLE_PAGES, pageCount);
        List<Box> boxes = new ArrayList<>();
        int lastW = 0;
        int lastH = 0;
        for (int s = 0; s < k; s++) {
            int index = k == 1 ? 0 : Math.round(s * (pageCount - 1f) / (k - 1));
            PdfDoc.ImageInfo img = scanImageOfPage(doc, index);
            if (img == null) {
                continue;
            }
            Box box = boxOfScanImage(img);
            if (usable(box)) {
                boxes.add(box);
                lastW = img.mWidth;
                lastH = img.mHeight;
            }
        }
        if (boxes.size() < Math.min(MIN_SAMPLES, k) || lastW <= 0 || lastH <= 0) {
            return null;
        }
        Box frame = pad(union(boxes), MARGIN);
        if (gain(frame, viewW, viewH, lastW, lastH) < MIN_GAIN) {
            return null;
        }
        return frame;
    }

    /**
     * 这一页是不是「整页就一张扫描图」：单张图、CCITT 传真或 JPEG、尺寸占页面一半以上。
     * 只有这种页才走自带解码；图文混排页（多张 logo / 印章小图）必须整页渲染，不能只挑一张。
     */
    public static boolean isScanPage(PdfDoc doc, int index, List<PdfDoc.ImageInfo> images) {
        if (doc == null || images == null || images.size() != 1) {
            return false;
        }
        PdfDoc.ImageInfo img = images.get(0);
        String f = img.mFilter == null ? "" : img.mFilter;
        boolean fax = f.startsWith("CCITT") || f.startsWith("CCF");
        boolean jpeg = "DCTDecode".equals(f) || "DCT".equals(f);
        if (!fax && !jpeg) {
            return false;
        }
        float[] box = doc.mediaBox(doc.pageDict(index));
        float pw = Math.abs(box[2] - box[0]);
        float ph = Math.abs(box[3] - box[1]);
        int rot = doc.pageRotate(doc.pageDict(index));
        if (rot == 90 || rot == 270) {
            float t = pw;
            pw = ph;
            ph = t;
        }
        return img.mWidth >= pw * 0.5f && img.mHeight >= ph * 0.5f;
    }

    /** 这一页的整页扫描图（不是扫描页返回 null） */
    private static PdfDoc.ImageInfo scanImageOfPage(PdfDoc doc, int index) {
        try {
            List<PdfDoc.ImageInfo> images = doc.imagesOfPage(index);
            if (!isScanPage(doc, index, images)) {
                return null;
            }
            PdfDoc.ImageInfo img = images.get(0);
            String f = img.mFilter == null ? "" : img.mFilter;
            // 只有 CCITT 传真图能便宜地解码（自带解码，1bpp 直接数墨点）；JPEG 要解成位图，抽样不做
            return (f.startsWith("CCITT") || f.startsWith("CCF")) ? img : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static Box boxOfScanImage(PdfDoc.ImageInfo img) {
        try {
            int w = img.mColumns > 0 ? img.mColumns : img.mWidth;
            int h = img.mRows > 0 ? img.mRows : img.mHeight;
            return boxOfBits(img.decode(), w, h);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    private static float clamp01(float v) {
        if (!(v > 0f)) {
            return 0f;
        }
        return v > 1f ? 1f : v;
    }
}

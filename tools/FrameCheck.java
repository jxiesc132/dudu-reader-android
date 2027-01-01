import com.dudu.reader.service.PdfContentFrame;
import com.dudu.reader.ui.FlowBarMath;
import com.dudu.reader.ui.PdfViewGeometry;

/**
 * 自检：PDF 内容框探测（PdfContentFrame）+ 翻页保持缩放/位置的几何（PdfViewGeometry）。
 * 全用合成数据，不依赖真实书。
 *
 * 用法：java -cp build/classes FrameCheck
 */
public class FrameCheck {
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

    static void near(String name, float actual, float want, float eps) {
        ok(name, Math.abs(actual - want) <= eps, "actual=" + actual + " want=" + want);
    }

    public static void main(String[] args) {
        boxOfBits();
        boxOfArgb();
        frameMath();
        geometry();
        topBarLayout();
        System.out.println("FrameCheck: pass=" + pass + " fail=" + fail);
        if (fail > 0) {
            System.exit(1);
        }
    }

    // ---------------------------------------------------------------- 位图内容框

    /** 200×280 的 1bpp 位图：墨块 [20,180)×[40,240)，四角各加孤点噪点 */
    static byte[] synthBits(int w, int h) {
        int rb = (w + 7) / 8;
        byte[] bits = new byte[rb * h];
        for (int y = 40; y < 240; y++) {
            for (int x = 20; x < 180; x++) {
                bits[y * rb + (x >> 3)] |= (byte) (0x80 >> (x & 7));
            }
        }
        // 噪点：四角各 1 个像素
        bits[0] |= (byte) 0x80;
        bits[(h - 1) * rb + ((w - 1) >> 3)] |= (byte) (0x80 >> ((w - 1) & 7));
        return bits;
    }

    static void boxOfBits() {
        int w = 200, h = 280;
        byte[] bits = synthBits(w, h);
        PdfContentFrame.Box b = PdfContentFrame.boxOfBits(bits, w, h);
        ok("boxOfBits 非空", b != null);
        if (b == null) {
            return;
        }
        // pad = 0.005
        near("box l = 20/200 - 0.005", b.l, 20f / 200f - 0.005f, 1e-4f);
        near("box t = 40/280 - 0.005", b.t, 40f / 280f - 0.005f, 1e-4f);
        near("box r = 180/200 + 0.005", b.r, 180f / 200f + 0.005f, 1e-4f);
        near("box b = 240/280 + 0.005", b.b, 240f / 280f + 0.005f, 1e-4f);

        // 全白 → null
        ok("全白 → null", PdfContentFrame.boxOfBits(new byte[bits.length], w, h) == null);

        // 只有孤点噪点 → null（块长不够门槛）
        byte[] noise = new byte[bits.length];
        for (int y = 0; y < h; y += 7) {
            noise[y * ((w + 7) / 8)] |= (byte) 0x80;
        }
        ok("稀疏噪点 → null", PdfContentFrame.boxOfBits(noise, w, h) == null);

        // 正文页判定：合成框 0.76×0.66 → usable
        ok("usable 正文框", PdfContentFrame.usable(b));
        // 只有一行标题的页：宽够、高不够 → 不算
        PdfContentFrame.Box line = new PdfContentFrame.Box(0.3f, 0.4f, 0.7f, 0.43f);
        ok("usable 单行标题不算", !PdfContentFrame.usable(line));
        ok("usable null 不算", !PdfContentFrame.usable(null));
    }

    /** ARGB：白底黑框 [10,90)×[20,120)（100×200） */
    static void boxOfArgb() {
        int w = 100, h = 200;
        int[] argb = new int[w * h];
        java.util.Arrays.fill(argb, 0xFFFFFFFF);
        for (int y = 20; y < 120; y++) {
            for (int x = 10; x < 90; x++) {
                argb[y * w + x] = 0xFF000000;
            }
        }
        PdfContentFrame.Box b = PdfContentFrame.boxOfArgb(argb, w, h);
        ok("boxOfArgb 非空", b != null);
        if (b == null) {
            return;
        }
        near("argb l", b.l, 0.1f - 0.005f, 1e-3f);
        near("argb t", b.t, 0.1f - 0.005f, 1e-3f);
        near("argb r", b.r, 0.9f + 0.005f, 1e-3f);
        near("argb b", b.b, 0.6f + 0.005f, 1e-3f);
    }

    // ---------------------------------------------------------------- 并集 / 放宽 / 放大收益

    static void frameMath() {
        java.util.List<PdfContentFrame.Box> boxes = new java.util.ArrayList<>();
        boxes.add(new PdfContentFrame.Box(0.10f, 0.11f, 0.88f, 0.87f));
        boxes.add(new PdfContentFrame.Box(0.08f, 0.10f, 0.90f, 0.89f));
        boxes.add(new PdfContentFrame.Box(0.12f, 0.09f, 0.86f, 0.88f));
        PdfContentFrame.Box u = PdfContentFrame.union(boxes);
        near("union l", u.l, 0.08f, 1e-6f);
        near("union t", u.t, 0.09f, 1e-6f);
        near("union r", u.r, 0.90f, 1e-6f);
        near("union b", u.b, 0.89f, 1e-6f);
        ok("union null", PdfContentFrame.union(new java.util.ArrayList<>()) == null);

        PdfContentFrame.Box p = PdfContentFrame.pad(u, 0.02f);
        near("pad l", p.l, 0.06f, 1e-6f);
        near("pad b", p.b, 0.91f, 1e-6f);
        PdfContentFrame.Box edge = PdfContentFrame.pad(new PdfContentFrame.Box(0f, 0f, 1f, 1f), 0.05f);
        near("pad 不越界 l", edge.l, 0f, 1e-6f);
        near("pad 不越界 r", edge.r, 1f, 1e-6f);

        // 整页适配 vs 内容框适配的收益：内容框 0.8×0.8，视图/页面比例按《印度对华战争》Leaf3 屏幕
        PdfContentFrame.Box f = new PdfContentFrame.Box(0.1f, 0.1f, 0.9f, 0.9f);
        float g = PdfContentFrame.gain(f, 1264f, 1680f, 736f, 1142f);
        // 页面 fit = min(1264/736=1.717, 1680/1142=1.471) = 1.471
        // 内容 fit = min(1264/588.8=2.147, 1680/913.6=1.839) = 1.839
        // gain = 1.839/1.471 = 1.25
        near("gain 0.8×0.8 → 1.25", g, 1.25f, 1e-3f);
        // 整页框收益 = 1
        near("gain 整页 = 1", PdfContentFrame.gain(new PdfContentFrame.Box(0, 0, 1, 1), 1264f, 1680f, 736f, 1142f), 1f, 1e-6f);
    }

    // ---------------------------------------------------------------- 视图几何：翻页保持缩放与位置

    static void geometry() {
        final int vw = 1264, vh = 1680;
        final int bw = 736, bh = 1142;       // 正文页位图
        final int bw0 = 832, bh0 = 1192;     // 第 0/1 页位图（尺寸不同）

        PdfViewGeometry g = new PdfViewGeometry();
        g.setFrame(0.1f, 0.1f, 0.9f, 0.9f);

        // 1) 未放大：内容框正好放进视图（按高度撑满）
        near("zoom 初始 1", g.zoom(), 1f, 1e-6f);
        near("中心 U = 0.5", g.centerU(), 0.5f, 1e-6f);
        near("中心 V = 0.5", g.centerV(), 0.5f, 1e-6f);
        float base = g.baseScale(vw, vh, bw, bh);
        near("baseScale = 1680/(1142*0.8)", base, 1680f / (1142f * 0.8f), 1e-4f);
        float[] sz = g.displaySize(vw, vh, bw, bh);
        near("内容框高正好 = 视图高", 0.8f * sz[1], 1680f, 0.5f);
        ok("内容框不超出视图高", 0.8f * sz[1] <= 1680.5f);

        // 2) 以屏幕中心为焦点放大 2 倍
        g.setZoomAt(2f, vw / 2f, vh / 2f, vw, vh, bw, bh);
        near("zoom 2", g.zoom(), 2f, 1e-6f);
        near("焦点在中心 → 中心不动 U", g.centerU(), 0.5f, 1e-6f);
        near("焦点在中心 → 中心不动 V", g.centerV(), 0.5f, 1e-6f);
        ok("isZoomed", g.isZoomed());

        // 3) 拖动 (-100, -50) 像素：视图中心在页面里往右/下挪
        float[] before = g.displaySize(vw, vh, bw, bh);
        g.panBy(-100f, -50f, vw, vh, bw, bh);
        near("pan 后 centerU = 0.5 + 100/dw", g.centerU(), 0.5f + 100f / before[0], 1e-5f);
        near("pan 后 centerV = 0.5 + 50/dh", g.centerV(), 0.5f + 50f / before[1], 1e-5f);

        // 4) 换页（位图尺寸变了）：zoom 与归一化中心不变 → 中心不动、同 zoom 下整页显示高度不变
        float u0 = g.centerU(), v0 = g.centerV();
        float[] s0 = g.displaySize(vw, vh, bw, bh);
        g.onBitmapChanged();
        near("换页后 zoom 保持", g.zoom(), 2f, 1e-6f);
        near("换页后 centerU 保持", g.centerU(), u0, 1e-6f);
        near("换页后 centerV 保持", g.centerV(), v0, 1e-6f);
        float[] s1 = g.displaySize(vw, vh, bw0, bh0);
        // 两页内容框都是 0.8×0.8、都按高度撑满 → zoom=2 时整页显示高度都 = 1680*2/0.8 = 4200
        near("换页后整页显示高度不变（同 zoom 同比例）", s1[1], s0[1], 1f);
        near("整页显示高度 = 视图高×zoom/框高", s1[1], vh * 2f / 0.8f, 1f);
        // 纵向可见的归一化高度：同 zoom 下两页一致（字一样大）
        near("换页后纵向可见归一化高度不变", vh / s1[1], vh / s0[1], 1e-6f);

        // 5) 夹紧：放大后拖过头，中心点被限制在 [half, 1-half]
        //    panBy(-99999)：手指往左拖 → 视图中心在页面里往右挪 → 顶到 1-half
        g.panBy(-99999f, -99999f, vw, vh, bw0, bh0);
        float halfU = vw / (2f * s1[0]);
        float halfV = vh / (2f * s1[1]);
        near("夹紧 centerU 顶到 1-half", g.centerU(), 1f - halfU, 1e-5f);
        near("夹紧 centerV 顶到 1-half", g.centerV(), 1f - halfV, 1e-5f);
        g.panBy(99999f, 99999f, vw, vh, bw0, bh0);
        near("夹紧 centerU 顶到 half", g.centerU(), Math.min(0.5f, halfU), 1e-5f);
        near("夹紧 centerV 顶到 half", g.centerV(), Math.min(0.5f, halfV), 1e-5f);

        // 6) 缩小到 1 以下：能缩到 0.4 倍（整页模式就是缩小页面），画面比视图小则居中
        g.setZoomAt(0.5f, vw / 2f, vh / 2f, vw, vh, bw0, bh0);
        near("zoom 能缩到 0.5", g.zoom(), 0.5f, 1e-6f);
        ok("0.5 算偏离适配（可拖动 / 翻页保持）", g.isZoomed());
        g.settle(vw, vh, bw0, bh0);
        near("缩小松手不回弹", g.zoom(), 0.5f, 1e-6f);
        near("画面比视图小 → 居中 U", g.centerU(), 0.5f, 1e-6f);
        near("画面比视图小 → 居中 V", g.centerV(), 0.5f, 1e-6f);
        // 继续缩：夹到 MIN_ZOOM = 0.4
        g.setZoomAt(0.1f, vw / 2f, vh / 2f, vw, vh, bw0, bh0);
        near("zoom 下限 0.4", g.zoom(), PdfViewGeometry.MIN_ZOOM, 1e-6f);
        // 缩小时拖动：画面比视图小 → 中心强制 0.5（拖不动）
        g.panBy(-300f, -200f, vw, vh, bw0, bh0);
        near("缩小时拖不动 U", g.centerU(), 0.5f, 1e-6f);
        near("缩小时拖不动 V", g.centerV(), 0.5f, 1e-6f);

        // 6b) 接近 1（|zoom-1| ≤ 0.02）：松手吸附回 1 并回到框中心
        PdfViewGeometry ga = new PdfViewGeometry();
        ga.setFrame(0.1f, 0.1f, 0.9f, 0.9f);
        ga.setZoomAt(1.01f, 200f, 300f, vw, vh, bw, bh);
        ok("1.01 不算偏离适配", !ga.isZoomed());
        ga.panBy(-80f, -60f, vw, vh, bw, bh);
        ga.settle(vw, vh, bw, bh);
        near("1.01 松手吸附回 1", ga.zoom(), 1f, 1e-6f);
        near("吸附后回框中心 U", ga.centerU(), 0.5f, 1e-6f);
        near("吸附后回框中心 V", ga.centerV(), 0.5f, 1e-6f);
        ga.setZoomAt(0.99f, 200f, 300f, vw, vh, bw, bh);
        ok("0.99 不算偏离适配", !ga.isZoomed());
        ga.settle(vw, vh, bw, bh);
        near("0.99 松手吸附回 1", ga.zoom(), 1f, 1e-6f);

        // 6c) 缩小状态（0.9 倍）翻页：zoom 与位置保持，和放大时同一套逻辑
        PdfViewGeometry gb = new PdfViewGeometry();
        gb.setFrame(0.1f, 0.1f, 0.9f, 0.9f);
        gb.setZoomAt(0.9f, vw / 2f, vh / 2f, vw, vh, bw, bh);
        ok("0.9 算偏离适配", gb.isZoomed());
        gb.panBy(0f, -60f, vw, vh, bw, bh);
        float ub = gb.centerU(), vb = gb.centerV();
        gb.onBitmapChanged();
        near("缩小换页 zoom 保持 0.9", gb.zoom(), 0.9f, 1e-6f);
        near("缩小换页 centerU 保持", gb.centerU(), ub, 1e-6f);
        near("缩小换页 centerV 保持", gb.centerV(), vb, 1e-6f);

        // 7) 非对称内容框：未放大时中心 = 内容框中心；放大后焦点缩放不跑偏
        PdfViewGeometry g2 = new PdfViewGeometry();
        g2.setFrame(0.06f, 0.08f, 0.93f, 0.92f);
        near("非对称框 centerU", g2.centerU(), (0.06f + 0.93f) / 2f, 1e-6f);
        near("非对称框 centerV", g2.centerV(), (0.08f + 0.92f) / 2f, 1e-6f);
        // 焦点 (fx,fy) 处的归一化点缩放前后不变
        float fx = 300f, fy = 400f;
        float[] s = g2.displaySize(vw, vh, bw, bh);
        float uBefore = g2.centerU() + (fx - vw / 2f) / s[0];
        float vBefore = g2.centerV() + (fy - vh / 2f) / s[1];
        g2.setZoomAt(1.5f, fx, fy, vw, vh, bw, bh);
        float[] s2 = g2.displaySize(vw, vh, bw, bh);
        near("焦点下归一化点不动 U", g2.centerU() + (fx - vw / 2f) / s2[0], uBefore, 1e-4f);
        near("焦点下归一化点不动 V", g2.centerV() + (fy - vh / 2f) / s2[1], vBefore, 1e-4f);
        // 放大到 4 倍封顶
        g2.setZoomAt(99f, fx, fy, vw, vh, bw, bh);
        near("zoom 上限 4", g2.zoom(), 4f, 1e-6f);

        // 8) 无效内容框退回整页
        PdfViewGeometry g3 = new PdfViewGeometry();
        g3.setFrame(0.2f, 0.2f, 0.21f, 0.9f);
        near("无效框 l → 0", g3.frameL(), 0f, 1e-6f);
        near("无效框 r → 1", g3.frameR(), 1f, 1e-6f);

        // 9) 换页在「未放大」时回到内容框居中（不会停在上一页拖过的位置）
        PdfViewGeometry g4 = new PdfViewGeometry();
        g4.setFrame(0.06f, 0.08f, 0.93f, 0.92f);
        g4.setZoomAt(1.05f, 100f, 100f, vw, vh, bw, bh);   // 只放大一点点
        g4.panBy(-40f, -30f, vw, vh, bw, bh);
        g4.onBitmapChanged();
        // 1.05 > 1.02：算放大，保留
        ok("1.05 算放大 → 保留", g4.isZoomed());
        PdfViewGeometry g5 = new PdfViewGeometry();
        g5.setFrame(0.06f, 0.08f, 0.93f, 0.92f);
        g5.onBitmapChanged();
        near("未放大换页 → 内容框中心 U", g5.centerU(), (0.06f + 0.93f) / 2f, 1e-6f);
        near("未放大换页 → 内容框中心 V", g5.centerV(), (0.08f + 0.92f) / 2f, 1e-6f);

        // 10) 切版式（去留白 ↔ 整页）：换框并复位，回到新框的适配大小
        PdfViewGeometry g6 = new PdfViewGeometry();
        g6.setFrame(0.06f, 0.08f, 0.93f, 0.92f);
        float cropBase = g6.baseScale(vw, vh, bw, bh);
        g6.setZoomAt(2.5f, 200f, 300f, vw, vh, bw, bh);
        g6.panBy(-120f, -80f, vw, vh, bw, bh);
        ok("切版式前已放大", g6.isZoomed());
        g6.setFrameAndReset(0f, 0f, 1f, 1f);          // 切到整页
        near("切整页 zoom 回 1", g6.zoom(), 1f, 1e-6f);
        near("切整页 中心 U 0.5", g6.centerU(), 0.5f, 1e-6f);
        near("切整页 中心 V 0.5", g6.centerV(), 0.5f, 1e-6f);
        near("切整页 框 l=0", g6.frameL(), 0f, 1e-6f);
        near("切整页 框 r=1", g6.frameR(), 1f, 1e-6f);
        ok("切整页 不算放大", !g6.isZoomed());
        // 整页适配基准 = 整页放进视图；与内容框适配基准之比 = gain
        float fullBase = g6.baseScale(vw, vh, bw, bh);
        near("整页 baseScale = min(vw/bw, vh/bh)", fullBase,
                Math.min((float) vw / bw, (float) vh / bh), 1e-6f);
        ok("内容框适配比整页放大", cropBase > fullBase);
        float[] fullSz = g6.displaySize(vw, vh, bw, bh);
        ok("整页显示不超出视图宽", fullSz[0] <= vw + 0.5f);
        ok("整页显示不超出视图高", fullSz[1] <= vh + 0.5f);
        // 整页模式下双指缩小 / 放大：0.4 ~ 4 都能到，缩小后整页比视图小、居中
        g6.setZoomAt(0.4f, vw / 2f, vh / 2f, vw, vh, bw, bh);
        near("整页缩到 0.4", g6.zoom(), 0.4f, 1e-6f);
        ok("整页 0.4 算偏离适配", g6.isZoomed());
        g6.settle(vw, vh, bw, bh);
        near("整页缩小松手不回弹", g6.zoom(), 0.4f, 1e-6f);
        near("整页缩小后居中 U", g6.centerU(), 0.5f, 1e-6f);
        near("整页缩小后居中 V", g6.centerV(), 0.5f, 1e-6f);
        g6.setZoomAt(9f, vw / 2f, vh / 2f, vw, vh, bw, bh);
        near("整页能放大到 4", g6.zoom(), 4f, 1e-6f);
        g6.reset();
        near("双击复位回 1", g6.zoom(), 1f, 1e-6f);
        ok("复位后不算偏离适配", !g6.isZoomed());
        // 再切回去留白：回到内容框、复位
        g6.setFrameAndReset(0.06f, 0.08f, 0.93f, 0.92f);
        near("切回去留白 zoom 回 1", g6.zoom(), 1f, 1e-6f);
        near("切回去留白 中心 = 框中心 U", g6.centerU(), (0.06f + 0.93f) / 2f, 1e-6f);
        near("切回去留白 中心 = 框中心 V", g6.centerV(), (0.08f + 0.92f) / 2f, 1e-6f);
        near("切回去留白 baseScale 还原", g6.baseScale(vw, vh, bw, bh), cropBase, 1e-6f);
    }

    // ---------------------------------------------------------------- PDF 顶栏单行 / 折行

    static void topBarLayout() {
        // Leaf3：1264px 宽、density 300/160=1.875 → 约 674dp；4 个胶囊按钮（12sp 字 + 10dp 左右内边距 + 6dp 间距）
        int leafAvail = 674 - 8 - 16;
        // 4 个按钮自然宽约 4×46 + 3×6 = 202dp，剩 448dp 给标题 → 单行
        int rowW = 4 * 46 + 3 * 6;
        ok("Leaf3 顶栏单行", FlowBarMath.singleRow(leafAvail, rowW, FlowBarMath.MIN_TITLE_DP));
        ok("Leaf3 标题块宽 = 可用 - 按钮排", FlowBarMath.singleTitleWidth(leafAvail, rowW) == leafAvail - rowW);
        // 360dp 宽手机：可用 336dp，剩 134dp 给标题 → 还能单行
        ok("360dp 手机单行", FlowBarMath.singleRow(336, rowW, FlowBarMath.MIN_TITLE_DP));
        // 320dp 小手机：可用 296dp，剩 94dp < 96 → 折行
        ok("320dp 小手机折行", !FlowBarMath.singleRow(296, rowW, FlowBarMath.MIN_TITLE_DP));
        // 刚好等于最小标题宽：算单行
        ok("刚好 96dp 标题宽算单行", FlowBarMath.singleRow(96 + rowW, rowW, FlowBarMath.MIN_TITLE_DP));
        ok("差 1dp 折行", !FlowBarMath.singleRow(95 + rowW, rowW, FlowBarMath.MIN_TITLE_DP));
        ok("标题宽不会为负", FlowBarMath.singleTitleWidth(100, 500) == 0);
        // 按钮排变宽到 250dp（大字号 / 文案变长）时：320dp、360dp 都折行，400dp 手机才单行
        ok("大按钮 320dp 折行", !FlowBarMath.singleRow(296, 250, FlowBarMath.MIN_TITLE_DP));
        ok("大按钮 360dp 折行", !FlowBarMath.singleRow(336, 250, FlowBarMath.MIN_TITLE_DP));
        ok("大按钮 400dp 单行", FlowBarMath.singleRow(376, 250, FlowBarMath.MIN_TITLE_DP));
    }
}

package com.dudu.reader.service;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * DjVu 解码器（纯 Java，无 Android 依赖）：IFF85 容器、Z´-coder、BZZ、JB2（位图掩码）、
 * IW44（小波背景 / 前景层）、FGbz 调色板、渲染（放大 / 缩小 / gamma / 旋转）、
 * DIRM 多页（bundled DJVM）与 INCL 共享字典。
 *
 * <p>移植自 obulat/go-djvu（MIT，从 DjVu v3 规范 clean-room 写成，与 DjVuLibre 逐像素一致），
 * 逐函数对照翻译，未改算法。支持单页 DJVU 与 bundled 多页 DJVM；不支持间接多文件文档、
 * BGjp/FGjp/BG2k/FG2k/Smmr 层与 JB2 图像精化（遇到会明确报错）。</p>
 *
 * <p>对外只暴露 {@link #open(File)}、{@link #pageCount()}、{@link #pageInfo(int)}、
 * {@link #renderPage(int, int, int)}；像素是 4 字节 RGBA，{@link Image#toArgb()} 转
 * Android Bitmap 用的 ARGB 数组。</p>
 *
 * @author AI-Generated
 */
public final class DjvuDoc implements Closeable {

    /** 解码失败：文件不是 DjVu、损坏、或不支持的特性 */
    public static class DjvuException extends Exception {
        public DjvuException(String message) {
            super(message);
        }
    }

    /** 一页的显示尺寸（已按旋转后的方向）与分辨率 */
    public static final class PageInfo {
        public final int width;
        public final int height;
        public final int dpi;

        PageInfo(int width, int height, int dpi) {
            this.width = width;
            this.height = height;
            this.dpi = dpi;
        }
    }

    /** 渲染结果：4 字节 RGBA 像素（R,G,B,A 顺序），行优先 */
    public static final class Image {
        public final int width;
        public final int height;
        final byte[] rgba;

        Image(int width, int height) {
            this.width = width;
            this.height = height;
            this.rgba = new byte[width * height * 4];
        }

        /** 转成 Android Bitmap.Config.ARGB_8888 用的 int[]（0xFFRRGGBB） */
        public int[] toArgb() {
            int[] out = new int[width * height];
            for (int i = 0; i < out.length; i++) {
                int o = 4 * i;
                out[i] = 0xFF000000 | ((rgba[o] & 0xFF) << 16) | ((rgba[o + 1] & 0xFF) << 8)
                        | (rgba[o + 2] & 0xFF);
            }
            return out;
        }
    }

    // ------------------------------------------------------------------
    // 对外接口
    // ------------------------------------------------------------------

    private final byte[] mData;
    private final String mDir;
    private final Chunk mRoot;
    private final List<Component> mComponents = new ArrayList<>();
    private final List<Component> mPages = new ArrayList<>();
    private final Map<Chunk, List<Bitmap>> mDicts = new HashMap<>();

    private DjvuDoc(byte[] data, String dir, Chunk root) {
        mData = data;
        mDir = dir;
        mRoot = root;
    }

    /** 打开一个 DjVu 文件（整读进内存：DjVu 的 chunk 都在一个文件里） */
    public static DjvuDoc open(File file) throws DjvuException {
        if (file == null || !file.isFile()) {
            throw new DjvuException("文件不存在");
        }
        byte[] data;
        try {
            long len = file.length();
            if (len <= 0 || len > Integer.MAX_VALUE - 16) {
                throw new DjvuException("文件大小异常：" + len);
            }
            data = new byte[(int) len];
            try (FileInputStream in = new FileInputStream(file)) {
                int off = 0;
                while (off < data.length) {
                    int n = in.read(data, off, data.length - off);
                    if (n < 0) {
                        break;
                    }
                    off += n;
                }
                if (off < data.length) {
                    byte[] shorter = new byte[off];
                    System.arraycopy(data, 0, shorter, 0, off);
                    data = shorter;
                }
            }
        } catch (IOException e) {
            throw new DjvuException("读取失败：" + e.getMessage());
        }
        try {
            return parse(data, file.getParent());
        } catch (RuntimeException e) {
            throw new DjvuException("文件已损坏或格式不支持：" + e);
        }
    }

    private static DjvuDoc parse(byte[] data, String dir) throws DjvuException {
        Chunk root = parseFile(data);
        DjvuDoc d = new DjvuDoc(data, dir, root);
        if ("DJVU".equals(root.form)) {
            Component c = new Component("", Component.TYPE_PAGE);
            c.form = root;
            d.mComponents.add(c);
            d.mPages.add(c);
            return d;
        }
        if ("DJVM".equals(root.form)) {
            d.parseDirectory(root, data);
            return d;
        }
        throw new DjvuException("未知的文档类型：" + root.form);
    }

    /** 页数 */
    public int pageCount() {
        return mPages.size();
    }

    /** 第 index 页（从 0 起）的显示尺寸与 DPI */
    public PageInfo pageInfo(int index) throws DjvuException {
        try {
            Page p = page(index);
            return new PageInfo(p.info.dispWidth(), p.info.dispHeight(), p.info.dpi);
        } catch (RuntimeException e) {
            throw new DjvuException("文件已损坏或格式不支持：" + e);
        }
    }

    /**
     * 把第 index 页渲染成 w×h 像素（按页面比例，已按 INFO 旋转）。比原页小则直接按目标尺寸采样，
     * 不会先做整页大图；比原页大或相等则整页渲染后缩放。
     */
    public Image renderPage(int index, int w, int h) throws DjvuException {
        try {
            Rgba r = renderRgba(index, w, h);
            Image img = new Image(r.w, r.h);
            System.arraycopy(r.pix, 0, img.rgba, 0, r.pix.length);
            return img;
        } catch (RuntimeException e) {
            throw new DjvuException("文件已损坏或格式不支持：" + e);
        }
    }

    @Override
    public void close() {
        mDicts.clear();
    }

    // ------------------------------------------------------------------
    // IFF85 容器（iff.go）
    // ------------------------------------------------------------------

    private static final class Chunk {
        String id;
        String form;
        byte[] data;
        final List<Chunk> children = new ArrayList<>();
        int offset;
        int end;

        Chunk child(String id) {
            for (Chunk c : children) {
                if (c.id.equals(id)) {
                    return c;
                }
            }
            return null;
        }
    }

    private static final String MAGIC = "AT&T";

    private static Chunk parseFile(byte[] data) throws DjvuException {
        if (data.length < 4 || !MAGIC.equals(new String(data, 0, 4, StandardCharsets.ISO_8859_1))) {
            throw new DjvuException("不是 DjVu 文件");
        }
        Chunk c = parseChunk(data, 4);
        if (!"FORM".equals(c.id)) {
            throw new DjvuException("文件开头不是 FORM");
        }
        return c;
    }

    private static Chunk parseChunk(byte[] data, int off) throws DjvuException {
        if (off + 8 > data.length) {
            throw new DjvuException("chunk 被截断");
        }
        String id = new String(data, off, 4, StandardCharsets.ISO_8859_1);
        long sizeL = ((long) (data[off + 4] & 0xFF) << 24) | ((data[off + 5] & 0xFF) << 16)
                | ((data[off + 6] & 0xFF) << 8) | (data[off + 7] & 0xFF);
        if (sizeL < 0 || sizeL > Integer.MAX_VALUE) {
            throw new DjvuException("chunk 长度异常");
        }
        int size = (int) sizeL;
        int start = off + 8;
        int end = start + size;
        if (end > data.length || end < start) {
            throw new DjvuException("chunk " + id + " 超出文件末尾");
        }
        Chunk c = new Chunk();
        c.id = id;
        c.offset = off;
        c.end = end;
        if (!"FORM".equals(id)) {
            c.data = slice(data, start, end);
            return c;
        }
        if (size < 4) {
            throw new DjvuException("FORM 太短");
        }
        c.form = new String(data, start, 4, StandardCharsets.ISO_8859_1);
        int pos = start + 4;
        while (pos < end) {
            // 子 chunk 从偶数偏移开始
            if (pos % 2 == 1) {
                pos++;
                if (pos >= end) {
                    break;
                }
            }
            Chunk child = parseChunk(data, pos);
            c.children.add(child);
            pos = child.end;
        }
        return c;
    }

    private static byte[] slice(byte[] data, int start, int end) {
        byte[] out = new byte[end - start];
        System.arraycopy(data, start, out, 0, out.length);
        return out;
    }

    // ------------------------------------------------------------------
    // 文档结构（document.go）
    // ------------------------------------------------------------------

    private static final class Info {
        int width;
        int height;
        int dpi = 300;
        double gamma = 2.2;
        int version;
        int rotation; // 0, 90, 180, 270

        int dispWidth() {
            return (rotation == 90 || rotation == 270) ? height : width;
        }

        int dispHeight() {
            return (rotation == 90 || rotation == 270) ? width : height;
        }
    }

    private static final class Component {
        static final int TYPE_SHARED = 0;
        static final int TYPE_PAGE = 1;
        static final int TYPE_THUMBNAILS = 2;
        static final int TYPE_SHARED_ANNOTATIONS = 3;

        String id;
        String name;
        String title;
        int type;
        Chunk form;

        Component(String id, int type) {
            this.id = id;
            this.name = id;
            this.title = id;
            this.type = type;
        }
    }

    private static final class Page {
        Info info;
        final List<Chunk> chunks = new ArrayList<>();

        Chunk chunk(String id) {
            for (Chunk c : chunks) {
                if (c.id.equals(id)) {
                    return c;
                }
            }
            return null;
        }
    }

    private static Info parseInfo(byte[] data) throws DjvuException {
        if (data.length < 5) {
            throw new DjvuException("INFO 块太短");
        }
        Info info = new Info();
        info.width = ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
        info.height = ((data[2] & 0xFF) << 8) | (data[3] & 0xFF);
        info.version = data[4] & 0xFF;
        if (data.length >= 8) {
            // 分辨率是小端
            int dpi = (data[6] & 0xFF) | ((data[7] & 0xFF) << 8);
            if (dpi > 0) {
                info.dpi = dpi;
            }
        }
        if (data.length >= 9 && (data[8] & 0xFF) > 0) {
            info.gamma = (data[8] & 0xFF) / 10.0;
        }
        if (data.length >= 10) {
            switch (data[9] & 7) {
                case 6:
                    info.rotation = 270; // 逆时针 90°
                    break;
                case 2:
                    info.rotation = 180;
                    break;
                case 5:
                    info.rotation = 90;
                    break;
                default:
                    info.rotation = 0;
                    break;
            }
        }
        if (info.width == 0 || info.height == 0) {
            throw new DjvuException("页面尺寸为 0");
        }
        return info;
    }

    private void parseDirectory(Chunk root, byte[] data) throws DjvuException {
        Chunk dirm = root.child("DIRM");
        if (dirm == null) {
            throw new DjvuException("多页文档缺少 DIRM");
        }
        byte[] raw = dirm.data;
        if (raw.length < 3) {
            throw new DjvuException("DIRM 被截断");
        }
        boolean bundled = (raw[0] & 0x80) != 0;
        int n = ((raw[1] & 0xFF) << 8) | (raw[2] & 0xFF);
        int off = 3;
        int[] offsets = new int[n];
        if (bundled) {
            if (raw.length - off < 4 * n) {
                throw new DjvuException("DIRM 偏移表被截断");
            }
            for (int i = 0; i < n; i++) {
                long v = ((long) (raw[off + 4 * i] & 0xFF) << 24) | ((raw[off + 4 * i + 1] & 0xFF) << 16)
                        | ((raw[off + 4 * i + 2] & 0xFF) << 8) | (raw[off + 4 * i + 3] & 0xFF);
                offsets[i] = (int) v;
            }
            off += 4 * n;
        }
        byte[] dir = DecodeBZZ(slice(raw, off, raw.length));
        if (dir.length < 4 * n) {
            throw new DjvuException("DIRM 目录被截断");
        }
        int strPos = 4 * n;
        for (int i = 0; i < n; i++) {
            int flags = dir[3 * n + i] & 0xFF;
            Component c = new Component("", flags & 0x3F);
            // 字符串：以 0 结尾
            String[] next = nextCString(dir, strPos);
            c.id = next[0];
            strPos = Integer.parseInt(next[1]);
            c.name = c.id;
            c.title = c.id;
            if ((flags & 0x80) != 0) {
                next = nextCString(dir, strPos);
                c.name = next[0];
                strPos = Integer.parseInt(next[1]);
            }
            if ((flags & 0x40) != 0) {
                next = nextCString(dir, strPos);
                c.title = next[0];
                strPos = Integer.parseInt(next[1]);
            }
            if (bundled) {
                Chunk form = parseChunk(data, offsets[i]);
                if (!"FORM".equals(form.id)) {
                    throw new DjvuException("组件 " + c.id + " 不是 FORM");
                }
                c.form = form;
            }
            mComponents.add(c);
            if (c.type == Component.TYPE_PAGE) {
                mPages.add(c);
            }
        }
    }

    /** 从 pos 读一个 0 结尾的字符串，返回 {字符串, 新位置} */
    private static String[] nextCString(byte[] dir, int pos) throws DjvuException {
        int i = pos;
        while (i < dir.length && dir[i] != 0) {
            i++;
        }
        if (i >= dir.length) {
            throw new DjvuException("DIRM 字符串没有结尾");
        }
        String s = new String(dir, pos, i - pos, StandardCharsets.ISO_8859_1);
        return new String[]{s, String.valueOf(i + 1)};
    }

    private Component component(String id) {
        for (Component c : mComponents) {
            if (c.id.equals(id)) {
                return c;
            }
        }
        return null;
    }

    private Chunk load(Component c) throws DjvuException {
        if (c.form != null) {
            return c.form;
        }
        if (mDir == null || mDir.isEmpty()) {
            throw new DjvuException("组件 " + c.id + " 在另一个文件里（不支持分散式 DjVu）");
        }
        File f = new File(mDir, new File(c.name).getName());
        byte[] data;
        try {
            long len = f.length();
            if (len <= 0 || len > Integer.MAX_VALUE - 16) {
                throw new DjvuException("组件文件大小异常");
            }
            data = new byte[(int) len];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0;
                while (off < data.length) {
                    int r = in.read(data, off, data.length - off);
                    if (r < 0) {
                        break;
                    }
                    off += r;
                }
            }
        } catch (IOException e) {
            throw new DjvuException("组件 " + c.id + " 读不出来：" + e.getMessage());
        }
        Chunk form = parseFile(data);
        c.form = form;
        return form;
    }

    private Page page(int i) throws DjvuException {
        if (i < 0 || i >= mPages.size()) {
            throw new DjvuException("页码 " + i + " 超出范围");
        }
        Chunk form = load(mPages.get(i));
        if (!"DJVU".equals(form.form)) {
            throw new DjvuException("第 " + (i + 1) + " 页不是 DJVU");
        }
        Page p = new Page();
        collect(p, form, new HashSet<String>());
        Chunk info = p.chunk("INFO");
        if (info == null) {
            throw new DjvuException("第 " + (i + 1) + " 页没有 INFO 块");
        }
        p.info = parseInfo(info.data);
        return p;
    }

    private void collect(Page p, Chunk form, Set<String> seen) throws DjvuException {
        for (Chunk c : form.children) {
            if (!"INCL".equals(c.id)) {
                p.chunks.add(c);
                continue;
            }
            String id = trimRight(c.data);
            if (seen.contains(id)) {
                continue;
            }
            seen.add(id);
            Component inc = component(id);
            if (inc == null) {
                throw new DjvuException("INCL 引用的文件 " + id + " 不在目录里");
            }
            Chunk incForm = load(inc);
            collect(p, incForm, seen);
        }
    }

    /** 等价于 Go 的 bytes.TrimRight(data, "\x00\n ") */
    private static String trimRight(byte[] data) {
        int end = data.length;
        while (end > 0) {
            byte b = data[end - 1];
            if (b == 0 || b == '\n' || b == ' ') {
                end--;
            } else {
                break;
            }
        }
        return new String(data, 0, end, StandardCharsets.ISO_8859_1);
    }

    // ------------------------------------------------------------------
    // Z´-coder（zp.go）
    // ------------------------------------------------------------------

    private static final int[] ZP_DELTA = {
        0x8000, 0x8000, 0x8000, 0x6BBD, 0x6BBD, 0x5D45, 0x5D45, 0x51B9,
        0x51B9, 0x4813, 0x4813, 0x3FD5, 0x3FD5, 0x38B1, 0x38B1, 0x3275,
        0x3275, 0x2CFD, 0x2CFD, 0x2825, 0x2825, 0x23AB, 0x23AB, 0x1F87,
        0x1F87, 0x1BBB, 0x1BBB, 0x1845, 0x1845, 0x1523, 0x1523, 0x1253,
        0x1253, 0x0FCF, 0x0FCF, 0x0D95, 0x0D95, 0x0B9D, 0x0B9D, 0x09E3,
        0x09E3, 0x0861, 0x0861, 0x0711, 0x0711, 0x05F1, 0x05F1, 0x04F9,
        0x04F9, 0x0425, 0x0425, 0x0371, 0x0371, 0x02D9, 0x02D9, 0x0259,
        0x0259, 0x01ED, 0x01ED, 0x0193, 0x0193, 0x0149, 0x0149, 0x010B,
        0x010B, 0x00D5, 0x00D5, 0x00A5, 0x00A5, 0x007B, 0x007B, 0x0057,
        0x0057, 0x003B, 0x003B, 0x0023, 0x0023, 0x0013, 0x0013, 0x0007,
        0x0007, 0x0001, 0x0001, 0x5695, 0x24EE, 0x8000, 0x0D30, 0x481A,
        0x0481, 0x3579, 0x017A, 0x24EF, 0x007B, 0x1978, 0x0028, 0x10CA,
        0x000D, 0x0B5D, 0x0034, 0x078A, 0x00A0, 0x050F, 0x0117, 0x0358,
        0x01EA, 0x0234, 0x0144, 0x0173, 0x0234, 0x00F5, 0x0353, 0x00A1,
        0x05C5, 0x011A, 0x03CF, 0x01AA, 0x0285, 0x0286, 0x01AB, 0x03D3,
        0x011A, 0x05C5, 0x00BA, 0x08AD, 0x007A, 0x0CCC, 0x01EB, 0x1302,
        0x02E6, 0x1B81, 0x045E, 0x24EF, 0x0690, 0x2865, 0x09DE, 0x3987,
        0x0DC8, 0x2C99, 0x10CA, 0x3B5F, 0x0B5D, 0x5695, 0x078A, 0x8000,
        0x050F, 0x24EE, 0x0358, 0x0D30, 0x0234, 0x0481, 0x0173, 0x017A,
        0x00F5, 0x007B, 0x00A1, 0x0028, 0x011A, 0x000D, 0x01AA, 0x0034,
        0x0286, 0x00A0, 0x03D3, 0x0117, 0x05C5, 0x01EA, 0x08AD, 0x0144,
        0x0CCC, 0x0234, 0x1302, 0x0353, 0x1B81, 0x05C5, 0x24EF, 0x03CF,
        0x2B74, 0x0285, 0x201D, 0x01AB, 0x1715, 0x011A, 0x0FB7, 0x00BA,
        0x0A67, 0x01EB, 0x06E7, 0x02E6, 0x0496, 0x045E, 0x030D, 0x0690,
        0x0206, 0x09DE, 0x0155, 0x0DC8, 0x00E1, 0x2B74, 0x0094, 0x201D,
        0x0188, 0x1715, 0x0252, 0x0FB7, 0x0383, 0x0A67, 0x0547, 0x06E7,
        0x07E2, 0x0496, 0x0BC0, 0x030D, 0x1178, 0x0206, 0x19DA, 0x0155,
        0x24EF, 0x00E1, 0x320E, 0x0094, 0x432A, 0x0188, 0x447D, 0x0252,
        0x5ECE, 0x0383, 0x8000, 0x0547, 0x481A, 0x07E2, 0x3579, 0x0BC0,
        0x24EF, 0x1178, 0x1978, 0x19DA, 0x2865, 0x24EF, 0x3987, 0x320E,
        0x2C99, 0x432A, 0x3B5F, 0x447D, 0x5695, 0x5ECE, 0x8000, 0x8000,
        0x5695, 0x481A, 0x481A, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
    };

    private static final int[] ZP_THETA = {
        0x0000, 0x0000, 0x0000, 0x10A5, 0x10A5, 0x1F28, 0x1F28, 0x2BD3,
        0x2BD3, 0x36E3, 0x36E3, 0x408C, 0x408C, 0x48FD, 0x48FD, 0x505D,
        0x505D, 0x56D0, 0x56D0, 0x5C71, 0x5C71, 0x615B, 0x615B, 0x65A5,
        0x65A5, 0x6962, 0x6962, 0x6CA2, 0x6CA2, 0x6F74, 0x6F74, 0x71E6,
        0x71E6, 0x7404, 0x7404, 0x75D6, 0x75D6, 0x7768, 0x7768, 0x78C2,
        0x78C2, 0x79EA, 0x79EA, 0x7AE7, 0x7AE7, 0x7BBE, 0x7BBE, 0x7C75,
        0x7C75, 0x7D0F, 0x7D0F, 0x7D91, 0x7D91, 0x7DFE, 0x7DFE, 0x7E5A,
        0x7E5A, 0x7EA6, 0x7EA6, 0x7EE6, 0x7EE6, 0x7F1A, 0x7F1A, 0x7F45,
        0x7F45, 0x7F6B, 0x7F6B, 0x7F8D, 0x7F8D, 0x7FAA, 0x7FAA, 0x7FC3,
        0x7FC3, 0x7FD7, 0x7FD7, 0x7FE7, 0x7FE7, 0x7FF2, 0x7FF2, 0x7FFA,
        0x7FFA, 0x7FFF, 0x7FFF, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000, 0x0000,
    };

    private static final int[] ZP_MPS = {
        84, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17,
        18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33,
        34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49,
        50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63, 64, 65,
        66, 67, 68, 69, 70, 71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81,
        82, 81, 82, 9, 86, 5, 88, 89, 90, 91, 92, 93, 94, 95, 96, 97,
        82, 99, 76, 101, 70, 103, 66, 105, 106, 107, 66, 109, 60, 111, 56, 69,
        114, 65, 116, 61, 118, 57, 120, 53, 122, 49, 124, 43, 72, 39, 60, 33,
        56, 29, 52, 23, 48, 23, 42, 137, 38, 21, 140, 15, 142, 9, 144, 141,
        146, 147, 148, 149, 150, 151, 152, 153, 154, 155, 70, 157, 66, 81, 62, 75,
        58, 69, 54, 65, 50, 167, 44, 65, 40, 59, 34, 55, 30, 175, 24, 177,
        178, 179, 180, 181, 182, 183, 184, 69, 186, 59, 188, 55, 190, 51, 192, 47,
        194, 41, 196, 37, 198, 199, 72, 201, 62, 203, 58, 205, 54, 207, 50, 209,
        46, 211, 40, 213, 36, 215, 30, 217, 26, 219, 20, 71, 14, 61, 14, 57,
        8, 53, 228, 49, 230, 45, 232, 39, 234, 35, 138, 29, 24, 25, 240, 19,
        22, 13, 16, 13, 10, 7, 244, 249, 10, 89, 230, 0, 0, 0, 0, 0,
    };

    private static final int[] ZP_LPS = {
        145, 4, 3, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
        14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29,
        30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45,
        46, 47, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61,
        62, 63, 64, 65, 66, 67, 68, 69, 70, 71, 72, 73, 74, 75, 76, 77,
        78, 79, 80, 85, 226, 6, 176, 143, 138, 141, 112, 135, 104, 133, 100, 129,
        98, 127, 72, 125, 102, 123, 60, 121, 110, 119, 108, 117, 54, 115, 48, 113,
        134, 59, 132, 55, 130, 51, 128, 47, 126, 41, 62, 37, 66, 31, 54, 25,
        50, 131, 46, 17, 40, 15, 136, 7, 32, 139, 172, 9, 170, 85, 168, 248,
        166, 247, 164, 197, 162, 95, 160, 173, 158, 165, 156, 161, 60, 159, 56, 71,
        52, 163, 48, 59, 42, 171, 38, 169, 32, 53, 26, 47, 174, 193, 18, 191,
        222, 189, 218, 187, 216, 185, 214, 61, 212, 53, 210, 49, 208, 45, 206, 39,
        204, 195, 202, 31, 200, 243, 64, 239, 56, 237, 52, 235, 48, 233, 44, 231,
        38, 229, 34, 227, 28, 225, 22, 223, 16, 221, 220, 63, 8, 55, 224, 51,
        2, 47, 87, 43, 246, 37, 244, 33, 238, 27, 236, 21, 16, 15, 8, 241,
        242, 7, 10, 245, 2, 1, 83, 250, 2, 143, 246, 0, 0, 0, 0, 0,
    };

    private static final class ZpDecoder {
        int a;
        int c;
        final byte[] data;
        int pos;
        int byteVal;
        int bits;
        int past;

        ZpDecoder(byte[] data, int off) {
            this.data = data;
            this.pos = off;
            // C 一开始是头两个八位组
            for (int i = 0; i < 16; i++) {
                c = (c << 1) | bit();
            }
        }

        boolean exhausted() {
            return past > (1 << 16);
        }

        int bit() {
            if (bits == 0) {
                if (pos >= data.length) {
                    past++;
                    return 1;
                }
                byteVal = data[pos] & 0xFF;
                pos++;
                bits = 8;
            }
            bits--;
            return (byteVal >> bits) & 1;
        }

        int decode(int[] ctx) {
            return decode(ctx, 0);
        }

        int decode(int[] ctx, int idx) {
            int st = ctx[idx];
            int delta = ZP_DELTA[st];
            int theta = ZP_THETA[st];
            int zz = a + delta;
            int d = 0x6000 + ((zz + a) >> 2);
            if (zz > d) {
                zz = d;
            }
            int b;
            if (c >= zz) {
                b = st & 1;
                if (a >= theta && zz >= 0x8000) {
                    ctx[idx] = ZP_MPS[st] & 0xFF;
                }
                a = zz;
            } else {
                b = 1 - (st & 1);
                a += 0x10000 - zz;
                c += 0x10000 - zz;
                ctx[idx] = ZP_LPS[st] & 0xFF;
            }
            renormalize();
            return b;
        }

        int decodePass() {
            int zz = 0x8000 + (a >> 1);
            int b = 0;
            if (c >= zz) {
                a = zz;
            } else {
                b = 1;
                a += 0x10000 - zz;
                c += 0x10000 - zz;
            }
            renormalize();
            return b;
        }

        int decodePassIW() {
            int zz = 0x8000 + ((3 * a) >> 3);
            int b = 0;
            if (c >= zz) {
                a = zz;
            } else {
                b = 1;
                a += 0x10000 - zz;
                c += 0x10000 - zz;
            }
            renormalize();
            return b;
        }

        void renormalize() {
            while (a >= 0x8000) {
                a = a + a - 0x10000;
                c = c + c - 0x10000 + bit();
            }
        }
    }

    // ------------------------------------------------------------------
    // BZZ（bzz.go）
    // ------------------------------------------------------------------

    private static final int BZZ_CONTEXTS = 262;
    private static final int MAX_BZZ_BLOCK = 4 << 20;

    private static byte[] DecodeBZZ(byte[] data) throws DjvuException {
        BzzDecoder d = new BzzDecoder(new ZpDecoder(data, 0));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while (true) {
            byte[] block = d.block();
            if (block == null) {
                return out.toByteArray();
            }
            out.write(block, 0, block.length);
        }
    }

    private static final class BzzDecoder {
        final ZpDecoder zp;
        final int[] ctx = new int[BZZ_CONTEXTS];

        BzzDecoder(ZpDecoder zp) {
            this.zp = zp;
        }

        int raw(int b) {
            int n = 1;
            while (n < (1 << b)) {
                n = (n << 1) | zp.decodePass();
            }
            return n - (1 << b);
        }

        int bin(int offset, int b) {
            int n = 1;
            while (n < (1 << b)) {
                n = (n << 1) | zp.decode(ctx, offset + n - 1);
            }
            return n - (1 << b);
        }

        int mtfIndex(int prev) {
            int cx = prev < 2 ? prev : 2;
            if (zp.decode(ctx, cx) == 1) {
                return 0;
            }
            if (zp.decode(ctx, cx + 3) == 1) {
                return 1;
            }
            int bits = 1;
            int base = 6;
            while (bits <= 7) {
                if (zp.decode(ctx, base) == 1) {
                    return (1 << bits) + bin(base + 1, bits);
                }
                base += 1 << bits;
                bits++;
            }
            return 256;
        }

        byte[] block() throws DjvuException {
            int size = raw(24);
            if (size == 0) {
                return null;
            }
            if (size > MAX_BZZ_BLOCK) {
                throw new DjvuException("BZZ 块过大：" + size);
            }
            int fshift = 0;
            if (zp.decodePass() == 1) {
                fshift = 1 + zp.decodePass();
            }
            byte[] mtf = new byte[256];
            for (int i = 0; i < 256; i++) {
                mtf[i] = (byte) i;
            }
            int[] freq = new int[4];
            int fadd = 4;
            byte[] data = new byte[size];
            int marker = -1;
            int idx = 3;
            for (int i = 0; i < size; i++) {
                idx = mtfIndex(idx);
                if (idx == 256) {
                    if (marker >= 0) {
                        throw new DjvuException("BZZ 块里有两个结束标记");
                    }
                    marker = i;
                    continue;
                }
                data[i] = mtf[idx];
                fadd += fadd >> fshift;
                if (fadd > 0x10000000) {
                    fadd >>= 24;
                    for (int j = 0; j < 4; j++) {
                        freq[j] >>= 24;
                    }
                }
                int fc = fadd;
                if (idx < 4) {
                    fc += freq[idx];
                }
                int k = idx;
                while (k > 3) {
                    mtf[k] = mtf[k - 1];
                    k--;
                }
                while (k > 0 && fc >= freq[k - 1]) {
                    mtf[k] = mtf[k - 1];
                    freq[k] = freq[k - 1];
                    k--;
                }
                mtf[k] = data[i];
                freq[k] = fc;
            }
            if (marker <= 0 || marker >= size) {
                throw new DjvuException("BZZ 块缺少结束标记");
            }
            // 逆 BWT
            int[] posn = new int[size];
            int[] count = new int[256];
            for (int i = 0; i < size; i++) {
                if (i != marker) {
                    int b = data[i] & 0xFF;
                    posn[i] = count[b];
                    count[b]++;
                }
            }
            int last = 1;
            for (int i = 0; i < 256; i++) {
                int c = count[i];
                count[i] = last;
                last += c;
            }
            if (last != size) {
                throw new DjvuException("BZZ 块损坏");
            }
            byte[] out = new byte[size - 1];
            int k = 0;
            for (int i = size - 2; i >= 0; i--) {
                byte b = data[k];
                out[i] = b;
                k = count[b & 0xFF] + posn[k];
                if (k >= size) {
                    throw new DjvuException("BZZ 块损坏");
                }
            }
            if (k != marker) {
                throw new DjvuException("BZZ 块损坏");
            }
            return out;
        }
    }

    // ------------------------------------------------------------------
    // JB2（jb2.go）
    // ------------------------------------------------------------------

    private static final int JB2_START = 0;
    private static final int JB2_NEW_IMAGE_LIBRARY = 1;
    private static final int JB2_NEW_LIBRARY = 2;
    private static final int JB2_NEW_IMAGE = 3;
    private static final int JB2_REFINE_IMAGE_LIBRARY = 4;
    private static final int JB2_REFINE_LIBRARY = 5;
    private static final int JB2_REFINE_IMAGE = 6;
    private static final int JB2_COPY_IMAGE = 7;
    private static final int JB2_NON_SYMBOL = 8;
    private static final int JB2_DICT_OR_RESET = 9;
    private static final int JB2_COMMENT = 10;
    private static final int JB2_END = 11;

    private static final int MAX_JB2 = 262142;
    private static final int MAX_SYMBOL_PIXELS = 1 << 26;

    private static final int NUM_RECORD_TYPE = 0;
    private static final int NUM_IMAGE_SIZE = 1;
    private static final int NUM_MATCH_INDEX = 2;
    private static final int NUM_SYMBOL_WIDTH = 3;
    private static final int NUM_SYMBOL_HEIGHT = 4;
    private static final int NUM_WIDTH_DIFF = 5;
    private static final int NUM_HEIGHT_DIFF = 6;
    private static final int NUM_COLUMN = 7;
    private static final int NUM_ROW = 8;
    private static final int NUM_SAME_LINE_COLUMN = 9;
    private static final int NUM_SAME_LINE_ROW = 10;
    private static final int NUM_NEW_LINE_COLUMN = 11;
    private static final int NUM_NEW_LINE_ROW = 12;
    private static final int NUM_COMMENT_LENGTH = 13;
    private static final int NUM_COMMENT_OCTET = 14;
    private static final int NUM_DICT_SIZE = 15;
    private static final int NUM_CONTEXTS = 16;

    private static final class Bitmap {
        final int w;
        final int h;
        final byte[] pix;

        Bitmap(int w, int h) {
            this.w = w;
            this.h = h;
            this.pix = new byte[w * h];
        }

        int at(int x, int y) {
            if (x < 0 || y < 0 || x >= w || y >= h) {
                return 0;
            }
            return pix[y * w + x] & 0xFF;
        }

        Bitmap trim() {
            int x0 = w;
            int y0 = h;
            int x1 = -1;
            int y1 = -1;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (pix[y * w + x] != 0) {
                        if (x < x0) x0 = x;
                        if (x > x1) x1 = x;
                        if (y < y0) y0 = y;
                        if (y > y1) y1 = y;
                    }
                }
            }
            if (x1 < 0) {
                return new Bitmap(0, 0);
            }
            Bitmap t = new Bitmap(x1 - x0 + 1, y1 - y0 + 1);
            for (int y = 0; y < t.h; y++) {
                System.arraycopy(pix, (y0 + y) * w + x0, t.pix, y * t.w, t.w);
            }
            return t;
        }
    }

    private static final class Blit {
        final Bitmap shape;
        final int x;
        final int y;

        Blit(Bitmap shape, int x, int y) {
            this.shape = shape;
            this.x = x;
            this.y = y;
        }
    }

    private static void checkSize(int w, int h) throws DjvuException {
        if (w < 0 || h < 0 || (long) w * h > MAX_SYMBOL_PIXELS) {
            throw new DjvuException("JB2 位图尺寸异常：" + w + "x" + h);
        }
    }

    private static final class NumNode {
        final int[] ctx = new int[1];
        NumNode[] kids;

        NumNode kid(int b) {
            if (kids == null) {
                kids = new NumNode[2];
            }
            if (kids[b] == null) {
                kids[b] = new NumNode();
            }
            return kids[b];
        }
    }

    private static final class Jb2Decoder {
        final ZpDecoder zp;
        final NumNode[] nums = new NumNode[NUM_CONTEXTS];
        final int[] refine = new int[1];
        final int[] offset = new int[1];
        final int[] direct = new int[1024];
        final int[] refined = new int[2048];

        final List<Bitmap> library = new ArrayList<>();
        Bitmap image;
        final List<Blit> blits = new ArrayList<>();

        int lineLeft;
        int lineBottom;
        int prevRight;
        final int[] bottoms = new int[4];
        int nBottoms;

        Jb2Decoder(ZpDecoder zp) {
            this.zp = zp;
            for (int i = 0; i < NUM_CONTEXTS; i++) {
                nums[i] = new NumNode();
            }
        }

        int num(int c, int low, int high) throws DjvuException {
            if (low > high) {
                throw new DjvuException("JB2 数值范围异常 [" + low + ", " + high + "]");
            }
            if (low == high) {
                return low;
            }
            NumNode node = nums[c];
            // 第一阶段：符号，0 表示负
            boolean neg = high < 0;
            if (low < 0 && high >= 0) {
                neg = zp.decode(node.ctx) == 0;
            }
            node = node.kid(neg ? 0 : 1);
            int vmin = Math.max(low, 0);
            int vmax = high;
            if (neg) {
                vmin = -Math.min(high, -1) - 1;
                vmax = -low - 1;
            }
            // 第二阶段：落在哪个区间 0, 1–2, 3–6, 7–14, …
            for (int k = 0; k <= 18; k++) {
                int lo = (1 << k) - 1;
                int hi = (1 << (k + 1)) - 2;
                int in;
                if (hi < vmin) {
                    in = 0;
                } else if (hi >= vmax) {
                    in = 1;
                } else {
                    in = 1 - zp.decode(node.ctx);
                }
                node = node.kid(in);
                if (in == 0) {
                    continue;
                }
                // 第三阶段：区间内的二进制位
                while (lo < hi) {
                    int mid = (lo + hi) / 2;
                    int bit;
                    if (mid < vmin) {
                        bit = 1;
                    } else if (mid + 1 > vmax) {
                        bit = 0;
                    } else {
                        bit = zp.decode(node.ctx);
                    }
                    node = node.kid(bit);
                    if (bit == 1) {
                        lo = mid + 1;
                    } else {
                        hi = mid;
                    }
                }
                if (neg) {
                    return -lo - 1;
                }
                return lo;
            }
            throw new DjvuException("JB2 数值超出范围");
        }

        Bitmap directBitmap(int w, int h) {
            Bitmap b = new Bitmap(w, h);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int cx = b.at(x - 1, y - 2) << 9 | b.at(x, y - 2) << 8 | b.at(x + 1, y - 2) << 7
                            | b.at(x - 2, y - 1) << 6 | b.at(x - 1, y - 1) << 5 | b.at(x, y - 1) << 4
                            | b.at(x + 1, y - 1) << 3 | b.at(x + 2, y - 1) << 2
                            | b.at(x - 2, y) << 1 | b.at(x - 1, y);
                    b.pix[y * w + x] = (byte) zp.decode(direct, cx);
                }
            }
            return b;
        }

        Bitmap refinedBitmap(int w, int h, Bitmap ref) {
            Bitmap b = new Bitmap(w, h);
            int dx = (ref.w - 1) / 2 - (w - 1) / 2;
            int dy = ref.h / 2 - h / 2;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int rx = x + dx;
                    int ry = y + dy;
                    int cx = b.at(x - 1, y - 1) << 10 | b.at(x, y - 1) << 9 | b.at(x + 1, y - 1) << 8
                            | b.at(x - 1, y) << 7
                            | ref.at(rx, ry - 1) << 6
                            | ref.at(rx - 1, ry) << 5 | ref.at(rx, ry) << 4 | ref.at(rx + 1, ry) << 3
                            | ref.at(rx - 1, ry + 1) << 2 | ref.at(rx, ry + 1) << 1 | ref.at(rx + 1, ry + 1);
                    b.pix[y * w + x] = (byte) zp.decode(refined, cx);
                }
            }
            return b;
        }

        void place(Bitmap b, int col, int top) {
            Bitmap img = image;
            int x0 = col - 1;
            int y0 = img.h - top;
            blits.add(new Blit(b, x0, y0));
            for (int y = 0; y < b.h; y++) {
                int iy = y0 + y;
                if (iy < 0 || iy >= img.h) {
                    continue;
                }
                for (int x = 0; x < b.w; x++) {
                    int ix = x0 + x;
                    if (ix >= 0 && ix < img.w && b.pix[y * b.w + x] != 0) {
                        img.pix[iy * img.w + ix] = 1;
                    }
                }
            }
        }

        int[] relativeLocation(int w, int h) throws DjvuException {
            int col;
            int top;
            if (zp.decode(offset) == 1) {
                int dx = num(NUM_NEW_LINE_COLUMN, -MAX_JB2, MAX_JB2);
                int dy = num(NUM_NEW_LINE_ROW, -MAX_JB2, MAX_JB2);
                col = lineLeft + dx;
                top = lineBottom + dy;
                int bottom = top - h + 1;
                lineLeft = col;
                lineBottom = bottom;
                nBottoms = 0;
                bottoms[nBottoms++] = bottom;
            } else {
                int dx = num(NUM_SAME_LINE_COLUMN, -MAX_JB2, MAX_JB2);
                int dy = num(NUM_SAME_LINE_ROW, -MAX_JB2, MAX_JB2);
                int baseline = lineBottom;
                if (nBottoms >= 3) {
                    baseline = median3(bottoms[nBottoms - 3], bottoms[nBottoms - 2], bottoms[nBottoms - 1]);
                    bottoms[0] = bottoms[nBottoms - 3];
                    bottoms[1] = bottoms[nBottoms - 2];
                    bottoms[2] = bottoms[nBottoms - 1];
                    nBottoms = 3;
                }
                col = prevRight + dx;
                int bottom = baseline + dy;
                top = bottom + h - 1;
                bottoms[nBottoms++] = bottom;
            }
            prevRight = col + w - 1;
            return new int[]{col, top};
        }

        void run(List<Bitmap> dict, boolean isDict) throws DjvuException {
            boolean started = false;
            while (true) {
                if (zp.exhausted()) {
                    throw new DjvuException("JB2 数据没有结束记录");
                }
                int t = num(NUM_RECORD_TYPE, JB2_START, JB2_END);
                if (!started && t != JB2_START && t != JB2_DICT_OR_RESET && t != JB2_COMMENT) {
                    throw new DjvuException("JB2 在开始前出现记录 " + t);
                }
                switch (t) {
                    case JB2_START: {
                        if (started) {
                            throw new DjvuException("JB2 图像开始了两次");
                        }
                        int w = num(NUM_IMAGE_SIZE, 0, MAX_JB2);
                        int h = num(NUM_IMAGE_SIZE, 0, MAX_JB2);
                        if (zp.decode(refine) != 0) {
                            throw new DjvuException("不支持 JB2 图像精化");
                        }
                        if (isDict) {
                            w = 0;
                            h = 0;
                        }
                        checkSize(w, h);
                        image = new Bitmap(w, h);
                        lineLeft = 0;
                        lineBottom = h;
                        started = true;
                        break;
                    }
                    case JB2_DICT_OR_RESET: {
                        if (started) {
                            for (int i = 0; i < NUM_CONTEXTS; i++) {
                                nums[i] = new NumNode();
                            }
                            continue;
                        }
                        int n = num(NUM_DICT_SIZE, 0, MAX_JB2);
                        if (n > dict.size()) {
                            throw new DjvuException("JB2 需要 " + n + " 个共享符号，只有 " + dict.size() + " 个");
                        }
                        library.clear();
                        for (int i = 0; i < n; i++) {
                            library.add(dict.get(i));
                        }
                        break;
                    }
                    case JB2_COMMENT: {
                        int n = num(NUM_COMMENT_LENGTH, 0, MAX_JB2);
                        for (int i = 0; i < n; i++) {
                            num(NUM_COMMENT_OCTET, 0, 255);
                        }
                        break;
                    }
                    case JB2_END:
                        return;
                    default:
                        symbol(t);
                        break;
                }
            }
        }

        void symbol(int t) throws DjvuException {
            Bitmap b;
            if (t == JB2_NEW_IMAGE_LIBRARY || t == JB2_NEW_LIBRARY || t == JB2_NEW_IMAGE || t == JB2_NON_SYMBOL) {
                int w = num(NUM_SYMBOL_WIDTH, 0, MAX_JB2);
                int h = num(NUM_SYMBOL_HEIGHT, 0, MAX_JB2);
                checkSize(w, h);
                b = directBitmap(w, h);
            } else {
                if (library.isEmpty()) {
                    throw new DjvuException("JB2 在空字典上引用符号");
                }
                int i = num(NUM_MATCH_INDEX, 0, library.size() - 1);
                Bitmap ref = library.get(i);
                if (t == JB2_COPY_IMAGE) {
                    b = ref;
                } else {
                    int dw = num(NUM_WIDTH_DIFF, -MAX_JB2 - 1, MAX_JB2);
                    int dh = num(NUM_HEIGHT_DIFF, -MAX_JB2 - 1, MAX_JB2);
                    int w = ref.w + dw;
                    int h = ref.h + dh;
                    checkSize(w, h);
                    b = refinedBitmap(w, h, ref);
                }
            }
            switch (t) {
                case JB2_NEW_IMAGE_LIBRARY:
                case JB2_NEW_IMAGE:
                case JB2_REFINE_IMAGE_LIBRARY:
                case JB2_REFINE_IMAGE:
                case JB2_COPY_IMAGE: {
                    int[] loc = relativeLocation(b.w, b.h);
                    place(b, loc[0], loc[1]);
                    break;
                }
                case JB2_NON_SYMBOL: {
                    int col = num(NUM_COLUMN, 1, Math.max(1, image.w));
                    int top = num(NUM_ROW, 1, Math.max(1, image.h));
                    place(b, col, top);
                    break;
                }
                default:
                    break;
            }
            switch (t) {
                case JB2_NEW_IMAGE_LIBRARY:
                case JB2_NEW_LIBRARY:
                case JB2_REFINE_IMAGE_LIBRARY:
                case JB2_REFINE_LIBRARY:
                    library.add(b.trim());
                    break;
                default:
                    break;
            }
        }
    }

    private static int median3(int a, int b, int c) {
        return Math.max(Math.min(a, b), Math.min(Math.max(a, b), c));
    }

    /** 解码 JB2 图像（Sjbz），返回 {位图, blits} */
    private static Object[] decodeJB2Blits(byte[] data, List<Bitmap> dict) throws DjvuException {
        Jb2Decoder d = new Jb2Decoder(new ZpDecoder(data, 0));
        d.run(dict, false);
        return new Object[]{d.image, d.blits};
    }

    /** 解码 JB2 共享字典（Djbz） */
    private static List<Bitmap> decodeJB2Dict(byte[] data, List<Bitmap> dict) throws DjvuException {
        Jb2Decoder d = new Jb2Decoder(new ZpDecoder(data, 0));
        d.run(dict, true);
        return d.library;
    }

    // ------------------------------------------------------------------
    // IW44（iw44.go）
    // ------------------------------------------------------------------

    private static final int[] INITIAL_STEPS = {
            0x04000, 0x08000, 0x08000, 0x10000, 0x10000, 0x10000, 0x20000, 0x20000,
            0x20000, 0x40000, 0x40000, 0x40000, 0x80000, 0x40000, 0x40000, 0x80000,
    };

    private static final int[][] BAND_BUCKETS = {
            {0, 1}, {1, 1}, {2, 1}, {3, 1}, {4, 4}, {8, 4}, {12, 4}, {16, 16}, {32, 16}, {48, 16},
    };

    private static final int FLAG_ACTIVE = 1;
    private static final int FLAG_POTENTIAL = 2;

    private static int stepIndex(int i) {
        if (i < 4) {
            return i;
        }
        if (i < 16) {
            return 4 + (i - 4) / 4;
        }
        if (i < 64) {
            return 7 + (i - 16) / 16;
        }
        if (i < 256) {
            return 10 + (i - 64) / 64;
        }
        return 13 + (i - 256) / 256;
    }

    private static final class IwComponent {
        final int blocksWide;
        final int blocksHigh;
        final int[][] coef;
        final byte[][] active;
        final int[] step = INITIAL_STEPS.clone();
        int band;
        final int[] flags = new int[1024];

        final int[] bucketCtx = new int[1];
        final int[][][] coefCtx = new int[10][2][4];
        final int[][] activateCtx = new int[2][8];
        final int[] increaseCtx = new int[1];

        IwComponent(int w, int h) {
            blocksWide = (w + 31) / 32;
            blocksHigh = (h + 31) / 32;
            coef = new int[blocksWide * blocksHigh][1024];
            active = new byte[blocksWide * blocksHigh][64];
        }

        void endSlice() {
            int lo = 0;
            int hi = 6;
            if (band > 0) {
                lo = 6 + band;
                hi = 6 + band;
            }
            for (int i = lo; i <= hi; i++) {
                step[i] >>= 1;
            }
            band = (band + 1) % 10;
        }

        void decodeBlockBand(ZpDecoder zp, int[] coef, byte[] counts) {
            int first = BAND_BUCKETS[band][0];
            int n = BAND_BUCKETS[band][1];
            int start = first * 16;
            int end = (first + n) * 16;
            int bandStep = 0;
            if (band > 0) {
                bandStep = step[6 + band];
                if (bandStep <= 0 || bandStep >= 0x8000) {
                    return;
                }
            }
            int[] flags = this.flags;
            int[] bucketFlags = new int[64];
            int bandFlags = 0;
            for (int i = start; i < end; i++) {
                int f = 0;
                int s = bandStep != 0 ? bandStep : step[stepIndex(i)];
                if (s > 0 && s < 0x8000) {
                    f = FLAG_POTENTIAL;
                    if (coef[i] != 0) {
                        f = FLAG_ACTIVE;
                    }
                }
                flags[i] = f;
                bucketFlags[i / 16] |= f;
                bandFlags |= f;
            }
            int bandActive = (bandFlags & FLAG_ACTIVE) != 0 ? 1 : 0;
            boolean decodeBuckets = true;
            if (n == 16 && bandActive == 0) {
                decodeBuckets = (bandFlags & FLAG_POTENTIAL) != 0 && zp.decode(bucketCtx) == 1;
            }
            if (decodeBuckets) {
                boolean[] decodeCoefs = new boolean[64];
                for (int j = first; j < first + n; j++) {
                    if ((bucketFlags[j] & FLAG_POTENTIAL) == 0) {
                        continue;
                    }
                    int n0 = 0;
                    if (band > 0) {
                        for (int q = 4 * j; q < 4 * j + 4; q++) {
                            if (coef[q] != 0) {
                                n0++;
                            }
                        }
                        n0 = Math.min(n0, 3);
                    }
                    decodeCoefs[j] = zp.decode(coefCtx[band][bandActive], n0) == 1;
                }
                for (int j = first; j < first + n; j++) {
                    if (!decodeCoefs[j]) {
                        continue;
                    }
                    int active = (bucketFlags[j] & FLAG_ACTIVE) != 0 ? 1 : 0;
                    int np = 0;
                    for (int i = 16 * j; i < 16 * j + 16; i++) {
                        if (flags[i] == FLAG_POTENTIAL) {
                            np++;
                        }
                    }
                    for (int i = 16 * j; i < 16 * j + 16; i++) {
                        if (flags[i] != FLAG_POTENTIAL) {
                            continue;
                        }
                        if (zp.decode(activateCtx[active], Math.min(7, np)) == 1) {
                            int s = bandStep != 0 ? bandStep : step[stepIndex(i)];
                            int v = 11 * s / 8;
                            if (zp.decodePassIW() == 1) {
                                v = -v;
                            }
                            coef[i] = v;
                            counts[i / 16] = (byte) (counts[i / 16] + 1);
                            np = 0;
                        }
                        if (np > 0) {
                            np--;
                        }
                    }
                }
            }
            // 之前已激活的系数：各再读一位
            for (int i = start; i < end; i++) {
                if (flags[i] != FLAG_ACTIVE) {
                    continue;
                }
                int s = bandStep != 0 ? bandStep : step[stepIndex(i)];
                int a = coef[i];
                boolean neg = a < 0;
                if (neg) {
                    a = -a;
                }
                int yes = (a <= 3 * s) ? zp.decode(increaseCtx) : zp.decodePassIW();
                int l = a / (2 * s) * (2 * s);
                if (yes == 1) {
                    a = l + s + s / 2;
                } else {
                    a = l + s / 2;
                }
                if (neg) {
                    a = -a;
                }
                coef[i] = a;
            }
        }

        void decodeBucketBand(ZpDecoder zp, int[] coef, byte[] active) {
            int first = BAND_BUCKETS[band][0];
            int n = BAND_BUCKETS[band][1];
            int s = step[6 + band];
            if (s <= 0 || s >= 0x8000) {
                return;
            }
            int[] before = new int[16];
            int bandActive = 0;
            for (int j = 0; j < n; j++) {
                before[j] = active[first + j] & 0xFF;
                if (before[j] > 0) {
                    bandActive = 1;
                }
            }
            boolean decodeBuckets = true;
            if (n == 16 && bandActive == 0) {
                decodeBuckets = zp.decode(bucketCtx) == 1;
            }
            int[] newly = new int[16];
            if (decodeBuckets) {
                boolean[] decodeCoefs = new boolean[16];
                for (int j = 0; j < n; j++) {
                    if (before[j] == 16) {
                        continue;
                    }
                    int b = first + j;
                    int n0 = 0;
                    for (int q = 4 * b; q < 4 * b + 4; q++) {
                        if (coef[q] != 0) {
                            n0++;
                        }
                    }
                    decodeCoefs[j] = zp.decode(coefCtx[band][bandActive], Math.min(n0, 3)) == 1;
                }
                for (int j = 0; j < n; j++) {
                    if (!decodeCoefs[j]) {
                        continue;
                    }
                    int b = first + j;
                    int act = before[j] > 0 ? 1 : 0;
                    int np = 16 - before[j];
                    for (int i = 16 * b; i < 16 * b + 16; i++) {
                        if (coef[i] != 0) {
                            continue;
                        }
                        if (zp.decode(activateCtx[act], Math.min(7, np)) == 1) {
                            int v = 11 * s / 8;
                            if (zp.decodePassIW() == 1) {
                                v = -v;
                            }
                            coef[i] = v;
                            active[b] = (byte) (active[b] + 1);
                            newly[j] |= 1 << (i - 16 * b);
                            np = 0;
                        }
                        if (np > 0) {
                            np--;
                        }
                    }
                }
            }
            if (bandActive == 0) {
                return;
            }
            for (int j = 0; j < n; j++) {
                if (before[j] == 0) {
                    continue;
                }
                int b = first + j;
                for (int k = 0; k < 16; k++) {
                    int i = 16 * b + k;
                    int a = coef[i];
                    if (a == 0 || (newly[j] & (1 << k)) != 0) {
                        continue;
                    }
                    boolean neg = a < 0;
                    if (neg) {
                        a = -a;
                    }
                    int yes = (a <= 3 * s) ? zp.decode(increaseCtx) : zp.decodePassIW();
                    int l = a / (2 * s) * (2 * s);
                    if (yes == 1) {
                        a = l + s + s / 2;
                    } else {
                        a = l + s / 2;
                    }
                    if (neg) {
                        a = -a;
                    }
                    coef[i] = a;
                }
            }
        }

        int[] plane(int w, int h) {
            int[] p = new int[w * h];
            for (int by = 0; by < blocksHigh; by++) {
                for (int bx = 0; bx < blocksWide; bx++) {
                    int[] coef = this.coef[by * blocksWide + bx];
                    for (int i = 0; i < 1024; i++) {
                        int v = coef[i];
                        if (v == 0) {
                            continue;
                        }
                        int row = ((i >> 1) & 1) << 4 | ((i >> 3) & 1) << 3 | ((i >> 5) & 1) << 2
                                | ((i >> 7) & 1) << 1 | ((i >> 9) & 1);
                        int col = (i & 1) << 4 | ((i >> 2) & 1) << 3 | ((i >> 4) & 1) << 2
                                | ((i >> 6) & 1) << 1 | ((i >> 8) & 1);
                        int x = bx * 32 + col;
                        int y = by * 32 + row;
                        if (x < w && y < h) {
                            p[y * w + x] = v;
                        }
                    }
                }
            }
            inverseWavelet(p, w, h);
            return p;
        }
    }

    private static int liftAt(int[] c, int kmax, int k) {
        if (k < 0 || k > kmax) {
            return 0;
        }
        return c[k];
    }

    /** 逆 (4,4) Deslauriers–Dubuc–Lemire 小波的一层：先提偶数，再预测奇数 */
    private static void lift(int[] c, int n) {
        int kmax = n - 1;
        for (int k = 0; k <= kmax; k += 2) {
            c[k] -= (9 * (liftAt(c, kmax, k - 1) + liftAt(c, kmax, k + 1))
                    - (liftAt(c, kmax, k - 3) + liftAt(c, kmax, k + 3)) + 16) >> 5;
        }
        for (int k = 1; k <= kmax; k += 2) {
            if (k - 3 >= 0 && k + 3 <= kmax) {
                c[k] += (9 * (c[k - 1] + c[k + 1]) - (c[k - 3] + c[k + 3]) + 8) >> 4;
            } else if (k + 1 <= kmax) {
                c[k] += (c[k - 1] + c[k + 1] + 1) >> 1;
            } else {
                c[k] += c[k - 1];
            }
        }
    }

    private static int liftRowAt(int[] c, int kmax, int lastOdd, int k) {
        if (k < 0) {
            return 0;
        }
        if (k <= kmax) {
            return c[k];
        }
        if (k <= 7) {
            return c[lastOdd];
        }
        return 0;
    }

    /** 行方向的 lift：4~7 个采样时把越界的奇数样本当成最后一个奇数样本（DjVuLibre 的做法） */
    private static void liftRow(int[] c, int n) {
        if (n < 4 || n > 7) {
            lift(c, n);
            return;
        }
        int kmax = n - 1;
        int lastOdd = kmax;
        if (kmax % 2 == 0) {
            lastOdd--;
        }
        for (int k = 0; k <= kmax; k += 2) {
            c[k] -= (9 * (liftRowAt(c, kmax, lastOdd, k - 1) + liftRowAt(c, kmax, lastOdd, k + 1))
                    - (liftRowAt(c, kmax, lastOdd, k - 3) + liftRowAt(c, kmax, lastOdd, k + 3)) + 16) >> 5;
        }
        for (int k = 1; k <= kmax; k += 2) {
            if (k - 3 >= 0 && k + 3 <= kmax) {
                c[k] += (9 * (c[k - 1] + c[k + 1]) - (c[k - 3] + c[k + 3]) + 8) >> 4;
            } else if (k + 1 <= kmax) {
                c[k] += (c[k - 1] + c[k + 1] + 1) >> 1;
            } else {
                c[k] += c[k - 1];
            }
        }
    }

    private static void inverseWavelet(int[] p, int w, int h) {
        int[] buf = new int[Math.max(w, h)];
        for (int s = 16; s >= 1; s /= 2) {
            for (int x = 0; x < w; x += s) {
                int n = 0;
                for (int y = 0; y < h; y += s) {
                    buf[n++] = p[y * w + x];
                }
                lift(buf, n);
                n = 0;
                for (int y = 0; y < h; y += s) {
                    p[y * w + x] = (short) buf[n++];
                }
            }
            for (int y = 0; y < h; y += s) {
                int n = 0;
                for (int x = 0; x < w; x += s) {
                    buf[n++] = p[y * w + x];
                }
                liftRow(buf, n);
                n = 0;
                for (int x = 0; x < w; x += s) {
                    p[y * w + x] = (short) buf[n++];
                }
            }
        }
    }

    private static int toByte(int v) {
        v = (v + 32) >> 6;
        return Math.max(-128, Math.min(127, v));
    }

    private static int clamp8(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static final class Iw44 {
        int width;
        int height;
        boolean gray;
        boolean started;
        int serial;
        int delay;
        final List<IwComponent> comps = new ArrayList<>();

        void decode(byte[] data) throws DjvuException {
            if (data.length < 2) {
                throw new DjvuException("IW44 块太短");
            }
            int serial = data[0] & 0xFF;
            int slices = data[1] & 0xFF;
            int off = 2;
            if (serial != this.serial) {
                throw new DjvuException("IW44 块序号不对：要 " + this.serial + " 来 " + serial);
            }
            if (serial == 0) {
                if (data.length - off < 7) {
                    throw new DjvuException("IW44 头太短");
                }
                gray = (data[off] & 0x80) != 0;
                width = ((data[off + 2] & 0xFF) << 8) | (data[off + 3] & 0xFF);
                height = ((data[off + 4] & 0xFF) << 8) | (data[off + 5] & 0xFF);
                delay = data[off + 6] & 0x7F;
                off += 7;
                if (width == 0 || height == 0 || (long) width * height > MAX_SYMBOL_PIXELS) {
                    throw new DjvuException("IW44 图像尺寸异常：" + width + "x" + height);
                }
                int n = gray ? 1 : 3;
                for (int i = 0; i < n; i++) {
                    comps.add(new IwComponent(width, height));
                }
                started = true;
            }
            if (!started) {
                throw new DjvuException("IW44 数据缺少第一块");
            }
            this.serial++;
            ZpDecoder zp = new ZpDecoder(data, off);
            for (int s = 0; s < slices; s++) {
                int nComp = (!gray && delay == 0) ? 3 : 1;
                for (int ci = 0; ci < nComp; ci++) {
                    IwComponent c = comps.get(ci);
                    for (int b = 0; b < c.coef.length; b++) {
                        if (c.band == 0) {
                            c.decodeBlockBand(zp, c.coef[b], c.active[b]);
                        } else {
                            c.decodeBucketBand(zp, c.coef[b], c.active[b]);
                        }
                    }
                }
                for (int ci = 0; ci < nComp; ci++) {
                    comps.get(ci).endSlice();
                }
                if (delay > 0) {
                    delay--;
                }
                if (zp.exhausted()) {
                    throw new DjvuException("IW44 块提前结束");
                }
            }
        }

        Rgba image() throws DjvuException {
            if (!started) {
                throw new DjvuException("IW44 层没有数据");
            }
            int w = width;
            int h = height;
            if (gray) {
                int[] y = comps.get(0).plane(w, h);
                Rgba g = new Rgba(w, h);
                for (int row = 0; row < h; row++) {
                    int src = (h - 1 - row) * w;
                    for (int x = 0; x < w; x++) {
                        int v = 127 - toByte(y[src + x]);
                        int o = 4 * (row * w + x);
                        g.pix[o] = (byte) v;
                        g.pix[o + 1] = (byte) v;
                        g.pix[o + 2] = (byte) v;
                        g.pix[o + 3] = (byte) 255;
                    }
                }
                return g;
            }
            int[] y = comps.get(0).plane(w, h);
            int[] cb = comps.get(1).plane(w, h);
            int[] cr = comps.get(2).plane(w, h);
            Rgba img = new Rgba(w, h);
            for (int row = 0; row < h; row++) {
                int o = (h - 1 - row) * w;
                for (int x = 0; x < w; x++) {
                    int yy = toByte(y[o + x]) + 128;
                    int b = toByte(cb[o + x]);
                    int r = toByte(cr[o + x]);
                    int d = 4 * (row * w + x);
                    img.pix[d] = (byte) clamp8(yy + r + (r >> 1));
                    img.pix[d + 1] = (byte) clamp8(yy - (b >> 2) - ((3 * r) >> 2));
                    img.pix[d + 2] = (byte) clamp8(yy + 2 * b - (b >> 2));
                    img.pix[d + 3] = (byte) 255;
                }
            }
            return img;
        }
    }

    // ------------------------------------------------------------------
    // FGbz 调色板（palette.go）
    // ------------------------------------------------------------------

    private static final class Palette {
        int[] colors; // 0xRRGGBB
        int[] index;  // 每个 blit 的颜色下标，可为 null
    }

    private static Palette decodePalette(byte[] data) throws DjvuException {
        if (data.length < 3) {
            throw new DjvuException("FGbz 块太短");
        }
        int version = data[0] & 0xFF;
        if ((version & 0x7F) != 0) {
            throw new DjvuException("FGbz 版本 " + (version & 0x7F) + " 不支持");
        }
        int n = ((data[1] & 0xFF) << 8) | (data[2] & 0xFF);
        int off = 3;
        if (data.length - off < 3 * n) {
            throw new DjvuException("FGbz 颜色表被截断");
        }
        Palette p = new Palette();
        p.colors = new int[n];
        for (int i = 0; i < n; i++) {
            int b = off + 3 * i;
            // 存储顺序是 BGR
            int r = data[b + 2] & 0xFF;
            int g = data[b + 1] & 0xFF;
            int bl = data[b] & 0xFF;
            p.colors[i] = (r << 16) | (g << 8) | bl;
        }
        off += 3 * n;
        if ((version & 0x80) == 0) {
            return p;
        }
        if (data.length - off < 3) {
            throw new DjvuException("FGbz 缺少 blit 计数");
        }
        int count = ((data[off] & 0xFF) << 16) | ((data[off + 1] & 0xFF) << 8) | (data[off + 2] & 0xFF);
        byte[] raw = DecodeBZZ(slice(data, off + 3, data.length));
        if (raw.length < 2 * count) {
            throw new DjvuException("FGbz 下标数量不够");
        }
        p.index = new int[count];
        for (int i = 0; i < count; i++) {
            int v = ((raw[2 * i] & 0xFF) << 8) | (raw[2 * i + 1] & 0xFF);
            if (v >= n) {
                throw new DjvuException("FGbz 下标 " + v + " 超出 " + n + " 色");
            }
            p.index[i] = v;
        }
        return p;
    }

    // ------------------------------------------------------------------
    // 渲染（render.go / rendersmall.go）
    // ------------------------------------------------------------------

    private static final class Rgba {
        final int w;
        final int h;
        final byte[] pix;

        Rgba(int w, int h) {
            this.w = w;
            this.h = h;
            this.pix = new byte[w * h * 4];
        }

        Rgba copy() {
            Rgba r = new Rgba(w, h);
            System.arraycopy(pix, 0, r.pix, 0, pix.length);
            return r;
        }
    }

    /** 把 IW44 层（RGBA）按页比例放大到 w×h，线性插值；行从下数 */
    private static Rgba upscale(Rgba src, int f, int w, int h) {
        int sw = src.w;
        int sh = src.h;
        if (f == 1 && sw == w && sh == h) {
            return src;
        }
        int[][] kx = positions(sw, w, f);
        int[][] ky = positions(sh, h, f);
        Rgba dst = new Rgba(w, h);
        final int fsw = sw;
        final int fsh = sh;
        parallelRows(h, (lo, hi) -> {
            int[] line = new int[3 * fsw];
            for (int y = lo; y < hi; y++) {
                int yb = h - 1 - y;
                int r0 = fsh - 1 - ky[0][yb];
                int r1 = Math.max(0, r0 - 1);
                int q = ky[1][yb];
                int base0 = 4 * r0 * fsw;
                int base1 = 4 * r1 * fsw;
                for (int x = 0; x < fsw; x++) {
                    for (int c = 0; c < 3; c++) {
                        line[3 * x + c] = ((src.pix[base0 + 4 * x + c] & 0xFF) * (16 - q)
                                + (src.pix[base1 + 4 * x + c] & 0xFF) * q + 8) >> 4;
                    }
                }
                int d = 4 * y * w;
                for (int x = 0; x < w; x++) {
                    int l = 3 * kx[0][x];
                    int r = 3 * Math.min(fsw - 1, kx[0][x] + 1);
                    int qx = kx[1][x];
                    for (int c = 0; c < 3; c++) {
                        dst.pix[d + 4 * x + c] = (byte) ((line[l + c] * (16 - qx) + line[r + c] * qx + 8) >> 4);
                    }
                    dst.pix[d + 4 * x + 3] = (byte) 255;
                }
            }
        });
        return dst;
    }

    /** 放大 f 倍时，每个输出采样从哪个源采样开始、对下一个的权重（十六分之一） */
    private static int[][] positions(int n, int m, int f) {
        int[] k = new int[m];
        int[] p = new int[m];
        int shift = (16 * (f - 1) + f) / (2 * f);
        for (int x = 0; x < m; x++) {
            int pos = Math.max(0, (32 * x + f) / (2 * f) - shift);
            k[x] = pos >> 4;
            p[x] = pos & 15;
            if (k[x] >= n - 1) {
                k[x] = n - 1;
                p[x] = 0;
            }
        }
        return new int[][]{k, p};
    }

    private static int subsampling(int size, int n) {
        for (int f = 1; f <= 12; f++) {
            if ((size + f - 1) / f == n) {
                return f;
            }
        }
        return Math.max(1, (size + n - 1) / Math.max(1, n));
    }

    private static final class Layers {
        Rgba bg;
        Rgba fg;
        Bitmap mask;
        List<Blit> blits;
        Palette pal;
        int[] lut;
    }

    private Layers decodeLayers(Page p) throws DjvuException {
        for (String id : new String[]{"BGjp", "FGjp", "BG2k", "FG2k", "Smmr"}) {
            if (p.chunk(id) != null) {
                throw new DjvuException("暂不支持 " + id + " 层");
            }
        }
        int w = p.info.width;
        int h = p.info.height;
        Chunk sjbz = p.chunk("Sjbz");
        Chunk fgbz = p.chunk("FGbz");
        boolean hasBG = p.chunk("BG44") != null;
        Layers l = new Layers();
        l.lut = gammaTable(p.info.gamma);
        if (sjbz != null) {
            List<Bitmap> dict = dictionary(p);
            Object[] r = decodeJB2Blits(sjbz.data, dict);
            l.mask = (Bitmap) r[0];
            @SuppressWarnings("unchecked")
            List<Blit> blits = (List<Blit>) r[1];
            l.blits = blits;
            if (hasBG && fgbz == null) {
                l.fg = decodeLayerImage(p, "FG44");
            }
        }
        l.bg = decodeLayerImage(p, "BG44");
        if (l.mask != null && (l.mask.w != w || l.mask.h != h)) {
            throw new DjvuException(l.mask.w + "x" + l.mask.h + " 的掩码对不上 " + w + "x" + h + " 的页面");
        }
        if (l.bg == null) {
            l.fg = null;
            return l;
        }
        applyLut(l.lut, l.fg);
        if (l.mask != null && fgbz != null) {
            l.pal = decodePalette(fgbz.data);
            if (l.lut != null && l.pal.colors != null) {
                for (int i = 0; i < l.pal.colors.length; i++) {
                    int c = l.pal.colors[i];
                    int r = l.lut[(c >> 16) & 0xFF];
                    int g = l.lut[(c >> 8) & 0xFF];
                    int b = l.lut[c & 0xFF];
                    l.pal.colors[i] = (r << 16) | (g << 8) | b;
                }
            }
        }
        return l;
    }

    private Rgba composite(Page p) throws DjvuException {
        Layers l = decodeLayers(p);
        int w = p.info.width;
        int h = p.info.height;
        Rgba dst;
        if (l.bg != null) {
            dst = upscale(l.bg, subsampling(w, l.bg.w), w, h);
            if (dst == l.bg) {
                dst = l.bg.copy();
            }
            applyLut(l.lut, dst);
        } else {
            dst = new Rgba(w, h);
            java.util.Arrays.fill(dst.pix, (byte) 255);
        }
        if (l.mask == null) {
            return dst;
        }
        if (l.mask.w != w || l.mask.h != h) {
            throw new DjvuException("掩码尺寸对不上页面");
        }
        if (l.pal != null) {
            paintBlits(dst, l.mask, l.blits, l.pal);
            return dst;
        }
        paintMask(dst, l.mask, l.fg);
        return dst;
    }

    private List<Bitmap> dictionary(Page p) throws DjvuException {
        Chunk djbz = p.chunk("Djbz");
        if (djbz == null) {
            return null;
        }
        List<Bitmap> dict = mDicts.get(djbz);
        if (dict != null) {
            return dict;
        }
        dict = decodeJB2Dict(djbz.data, null);
        mDicts.put(djbz, dict);
        return dict;
    }

    private static final int MAX_RENDER_PIXELS = 1 << 28;

    private Rgba image(int i) throws DjvuException {
        Page p = page(i);
        if ((long) p.info.width * p.info.height > MAX_RENDER_PIXELS) {
            throw new DjvuException("第 " + (i + 1) + " 页太大，不能整页渲染");
        }
        Rgba img = composite(p);
        return rotate(img, p.info.rotation);
    }

    private static final double DISPLAY_GAMMA = 2.2;

    private static int[] gammaTable(double gamma) {
        gamma = Math.max(0.3, Math.min(gamma, 5));
        if (gamma <= 0 || Math.abs(gamma - DISPLAY_GAMMA) < 1e-9) {
            return null;
        }
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) {
            lut[v] = (int) Math.round(255 * Math.pow(v / 255.0, gamma / DISPLAY_GAMMA));
        }
        return lut;
    }

    private static void applyLut(int[] lut, Rgba img) {
        if (lut == null || img == null) {
            return;
        }
        byte[] pix = img.pix;
        for (int i = 0; i < pix.length; i += 4) {
            pix[i] = (byte) lut[pix[i] & 0xFF];
            pix[i + 1] = (byte) lut[pix[i + 1] & 0xFF];
            pix[i + 2] = (byte) lut[pix[i + 2] & 0xFF];
        }
    }

    private Rgba renderRgba(int i, int w, int h) throws DjvuException {
        if (w <= 0 || h <= 0 || (long) w * h > MAX_RENDER_PIXELS) {
            throw new DjvuException("渲染尺寸不对：" + w + "x" + h);
        }
        Page p = page(i);
        int pw = p.info.dispWidth();
        int ph = p.info.dispHeight();
        if (w >= pw && h >= ph) {
            Rgba img = image(i);
            return resize(img, w, h);
        }
        int sw = w;
        int sh = h;
        if (p.info.rotation == 90 || p.info.rotation == 270) {
            sw = h;
            sh = w;
        }
        Rgba img = renderSmall(p, sw, sh);
        return rotate(img, p.info.rotation);
    }

    private static Rgba rotate(Rgba img, int r) {
        if (r == 0) {
            return img;
        }
        int w = img.w;
        int h = img.h;
        int dw = w;
        int dh = h;
        if (r != 180) {
            dw = h;
            dh = w;
        }
        Rgba dst = new Rgba(dw, dh);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int dx;
                int dy;
                if (r == 90) {
                    dx = h - 1 - y;
                    dy = x;
                } else if (r == 180) {
                    dx = w - 1 - x;
                    dy = h - 1 - y;
                } else {
                    dx = y;
                    dy = w - 1 - x;
                }
                int s = 4 * (y * w + x);
                int o = 4 * (dy * dw + dx);
                dst.pix[o] = img.pix[s];
                dst.pix[o + 1] = img.pix[s + 1];
                dst.pix[o + 2] = img.pix[s + 2];
                dst.pix[o + 3] = img.pix[s + 3];
            }
        }
        return dst;
    }

    private static final class Taps {
        int[] first;
        int[][] weight;
    }

    /** n 个源采样映到 m 个输出采样：每个输出取它覆盖的那段源的平均，权重和 = 1<<16 */
    private static Taps boxTaps(int n, int m) {
        Taps t = new Taps();
        t.first = new int[m];
        t.weight = new int[m][];
        for (int i = 0; i < m; i++) {
            int lo = i * n;
            int hi = (i + 1) * n;
            int first = lo / m;
            t.first[i] = first;
            long total = (long) hi - lo;
            long acc = 0;
            int[] tmp = new int[8];
            int cnt = 0;
            for (int k = first; k * m < hi; k++) {
                int a = Math.max(lo, k * m);
                int b = Math.min(hi, (k + 1) * m);
                acc += (long) (b - a);
                if (cnt == tmp.length) {
                    tmp = java.util.Arrays.copyOf(tmp, tmp.length * 2);
                }
                tmp[cnt++] = (int) ((acc << 16) / total);
            }
            int[] ws = java.util.Arrays.copyOf(tmp, cnt);
            for (int j = ws.length - 1; j > 0; j--) {
                ws[j] -= ws[j - 1];
            }
            t.weight[i] = ws;
        }
        return t;
    }

    /** 缩放到 w×h：每个输出像素取它覆盖的源像素的平均 */
    private static Rgba resize(Rgba img, int w, int h) {
        int sw = img.w;
        int sh = img.h;
        if (sw == w && sh == h) {
            return img;
        }
        Taps tx = boxTaps(sw, w);
        Taps ty = boxTaps(sh, h);
        // 先做行方向，保留 16 位小数
        int[] rows = new int[3 * w * sh];
        final int fw = w;
        parallelRows(sh, (lo, hi) -> {
            for (int y = lo; y < hi; y++) {
                int s = 4 * y * sw;
                int r = 3 * fw * y;
                for (int x = 0; x < fw; x++) {
                    long c0 = 0;
                    long c1 = 0;
                    long c2 = 0;
                    int[] wt = tx.weight[x];
                    int first = tx.first[x];
                    for (int j = 0; j < wt.length; j++) {
                        int o = s + 4 * (first + j);
                        long wj = wt[j];
                        c0 += (img.pix[o] & 0xFF) * wj;
                        c1 += (img.pix[o + 1] & 0xFF) * wj;
                        c2 += (img.pix[o + 2] & 0xFF) * wj;
                    }
                    rows[r + 3 * x] = (int) (c0 >> 8);
                    rows[r + 3 * x + 1] = (int) (c1 >> 8);
                    rows[r + 3 * x + 2] = (int) (c2 >> 8);
                }
            }
        });
        Rgba dst = new Rgba(w, h);
        parallelRows(h, (lo, hi) -> {
            for (int y = lo; y < hi; y++) {
                int d = 4 * y * w;
                int[] wt = ty.weight[y];
                int first = ty.first[y];
                for (int x = 0; x < w; x++) {
                    long c0 = 0;
                    long c1 = 0;
                    long c2 = 0;
                    for (int j = 0; j < wt.length; j++) {
                        int o = 3 * ((first + j) * w + x);
                        long wj = wt[j];
                        c0 += (long) rows[o] * wj;
                        c1 += (long) rows[o + 1] * wj;
                        c2 += (long) rows[o + 2] * wj;
                    }
                    dst.pix[d + 4 * x] = (byte) Math.min(255, (c0 + (1 << 23)) >> 24);
                    dst.pix[d + 4 * x + 1] = (byte) Math.min(255, (c1 + (1 << 23)) >> 24);
                    dst.pix[d + 4 * x + 2] = (byte) Math.min(255, (c2 + (1 << 23)) >> 24);
                    dst.pix[d + 4 * x + 3] = (byte) 255;
                }
            }
        });
        return dst;
    }

    /** 用前景色涂掩码：每个前景采样覆盖 f×f 的块（从左下数）；没有前景就涂黑 */
    private static void paintMask(Rgba dst, Bitmap mask, Rgba fg) {
        int w = mask.w;
        int h = mask.h;
        int f = 1;
        int fw = 0;
        int fh = 0;
        if (fg != null) {
            fw = fg.w;
            fh = fg.h;
            f = subsampling(w, fw);
        }
        final int ff = f;
        final int ffw = fw;
        final int ffh = fh;
        parallelRows(h, (lo, hi) -> {
            for (int y = lo; y < hi; y++) {
                int rowBase = -1;
                if (fg != null) {
                    int r = Math.max(0, ffh - 1 - (h - 1 - y) / ff);
                    rowBase = 4 * r * ffw;
                }
                for (int x = 0; x < w; x++) {
                    if (mask.pix[y * w + x] == 0) {
                        continue;
                    }
                    int o = 4 * (y * w + x);
                    if (rowBase >= 0) {
                        int s = rowBase + 4 * Math.min(x / ff, ffw - 1);
                        dst.pix[o] = fg.pix[s];
                        dst.pix[o + 1] = fg.pix[s + 1];
                        dst.pix[o + 2] = fg.pix[s + 2];
                    } else {
                        dst.pix[o] = 0;
                        dst.pix[o + 1] = 0;
                        dst.pix[o + 2] = 0;
                    }
                }
            }
        });
    }

    private static int blitColour(Palette pal, int i) {
        if (pal.index != null && i < pal.index.length) {
            return pal.index[i];
        }
        return 0;
    }

    /**
     * 把 blits 分成 DjVuLibre 一起涂的组：
     * 每种颜色有一个打开的组，同色 blit 加入；同色 blit 站在本组上一个 blit 左边时该组关闭；
     * 某个 blit 站在前一个左边时，前一个的组关闭，比它晚开的组也一起关。组按打开顺序编号。
     */
    private static int[] blitGroups(List<Blit> blits, Palette pal) {
        int n = blits.size();
        int[] groups = new int[n];
        Map<Integer, Integer> open = new HashMap<>();
        List<Integer> lastX = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Blit b = blits.get(i);
            int col = blitColour(pal, i);
            if (i > 0 && b.x < blits.get(i - 1).x) {
                int k = groups[i - 1];
                List<Integer> drop = new ArrayList<>();
                for (Map.Entry<Integer, Integer> e : open.entrySet()) {
                    if (e.getValue() <= k) {
                        drop.add(e.getKey());
                    }
                }
                for (Integer c : drop) {
                    open.remove(c);
                }
            }
            Integer g = open.get(col);
            if (g != null && b.x < lastX.get(g)) {
                open.remove(col);
                g = null;
            }
            if (g == null) {
                g = lastX.size();
                lastX.add(0);
                open.put(col, g);
            }
            groups[i] = g;
            lastX.set(g, b.x);
        }
        return groups;
    }

    /** 每个形状按调色板上色；重叠的形状颜色相加（饱和到白），同一组只涂一次 */
    private static void paintBlits(Rgba dst, Bitmap mask, List<Blit> blits, Palette pal) {
        int w = dst.w;
        int h = dst.h;
        byte[] sum = new byte[3 * w * h];
        int[] groups = blitGroups(blits, pal);
        int[] seen = new int[w * h];
        Map<Integer, List<Integer>> more = new HashMap<>();
        for (int i = 0; i < blits.size(); i++) {
            int g = groups[i];
            int cR = 0;
            int cG = 0;
            int cB = 0;
            int ci = blitColour(pal, i);
            if (ci >= 0 && ci < pal.colors.length) {
                int c = pal.colors[ci];
                cR = (c >> 16) & 0xFF;
                cG = (c >> 8) & 0xFF;
                cB = c & 0xFF;
            }
            Blit bl = blits.get(i);
            Bitmap s = bl.shape;
            for (int y = 0; y < s.h; y++) {
                int iy = bl.y + y;
                if (iy < 0 || iy >= h) {
                    continue;
                }
                for (int x = 0; x < s.w; x++) {
                    int ix = bl.x + x;
                    if (ix < 0 || ix >= w || s.pix[y * s.w + x] == 0) {
                        continue;
                    }
                    int o = iy * w + ix;
                    if (seen[o] == 0) {
                        seen[o] = g + 1;
                    } else if (seen[o] == g + 1) {
                        continue;
                    } else {
                        List<Integer> m = more.get(o);
                        if (m == null) {
                            m = new ArrayList<>();
                            more.put(o, m);
                        }
                        if (m.contains(g)) {
                            continue;
                        }
                        m.add(g);
                    }
                    int so = o * 3;
                    sum[so] = (byte) Math.min(255, (sum[so] & 0xFF) + cR);
                    sum[so + 1] = (byte) Math.min(255, (sum[so + 1] & 0xFF) + cG);
                    sum[so + 2] = (byte) Math.min(255, (sum[so + 2] & 0xFF) + cB);
                }
            }
        }
        int total = w * h;
        for (int i = 0; i < total; i++) {
            if (mask.pix[i] != 0) {
                int o = 4 * i;
                dst.pix[o] = sum[3 * i];
                dst.pix[o + 1] = sum[3 * i + 1];
                dst.pix[o + 2] = sum[3 * i + 2];
            }
        }
    }

    /** 解码一页的某种 IW44 层（BG44 / FG44），没有就返回 null */
    private Rgba decodeLayerImage(Page p, String id) throws DjvuException {
        Iw44 im = new Iw44();
        boolean found = false;
        for (Chunk c : p.chunks) {
            if (c.id.equals(id)) {
                found = true;
                im.decode(c.data);
            }
        }
        if (!found) {
            return null;
        }
        return im.image();
    }

    // ------------------------------------------------------------------
    // renderSmall（rendersmall.go）
    // ------------------------------------------------------------------

    /** 直接按 w×h（比原页小，旋转前）渲染：各层从自己的尺寸缩到目标，掩码变成覆盖率，前景变成墨色均值 */
    private Rgba renderSmall(Page p, int w, int h) throws DjvuException {
        Layers l = decodeLayers(p);
        int pw = p.info.width;
        int ph = p.info.height;
        Rgba dst = new Rgba(w, h);
        if (l.bg != null) {
            shrinkLayer(dst, l.bg, pw, ph);
            applyLut(l.lut, dst);
        } else {
            java.util.Arrays.fill(dst.pix, (byte) 255);
        }
        if (l.mask == null) {
            return dst;
        }
        int[] cols = new int[pw];
        for (int x = 0; x < pw; x++) {
            cols[x] = x * w / pw;
        }
        float[] alpha = coverage(l.mask, w, h);
        long[] ink = new long[3 * w * h];
        int[] inked = new int[w * h];
        if (l.pal != null) {
            for (int i = 0; i < l.blits.size(); i++) {
                long c0 = 0;
                long c1 = 0;
                long c2 = 0;
                if (l.pal.index != null && i < l.pal.index.length) {
                    int pc = l.pal.colors[l.pal.index[i]];
                    c0 = (pc >> 16) & 0xFF;
                    c1 = (pc >> 8) & 0xFF;
                    c2 = pc & 0xFF;
                } else if (l.pal.colors.length > 0) {
                    int pc = l.pal.colors[0];
                    c0 = (pc >> 16) & 0xFF;
                    c1 = (pc >> 8) & 0xFF;
                    c2 = pc & 0xFF;
                }
                Blit bl = l.blits.get(i);
                Bitmap s = bl.shape;
                for (int y = 0; y < s.h; y++) {
                    int py = bl.y + y;
                    if (py < 0 || py >= ph) {
                        continue;
                    }
                    int o = (py * h / ph) * w;
                    for (int x = 0; x < s.w; x++) {
                        int px = bl.x + x;
                        if (px < 0 || px >= pw || s.pix[y * s.w + x] == 0) {
                            continue;
                        }
                        int k = o + cols[px];
                        ink[3 * k] += c0;
                        ink[3 * k + 1] += c1;
                        ink[3 * k + 2] += c2;
                        inked[k]++;
                    }
                }
            }
        } else if (l.fg != null) {
            final Rgba fg = l.fg;
            final int fw = fg.w;
            final int fh = fg.h;
            final int f = subsampling(pw, fw);
            final Bitmap mask = l.mask;
            parallelRows(h, (lo, hi) -> {
                int yStart = (lo * ph + h - 1) / h;
                int yEnd = Math.min(ph, (hi * ph + h - 1) / h);
                for (int y = yStart; y < yEnd; y++) {
                    int mRow = y * pw;
                    int r = Math.max(0, fh - 1 - (ph - 1 - y) / f);
                    int srcRow = 4 * r * fw;
                    int o = (y * h / ph) * w;
                    for (int x = 0; x < pw; x++) {
                        if (mask.pix[mRow + x] == 0) {
                            continue;
                        }
                        int c = srcRow + 4 * Math.min(x / f, fw - 1);
                        int k = o + cols[x];
                        ink[3 * k] += fg.pix[c] & 0xFF;
                        ink[3 * k + 1] += fg.pix[c + 1] & 0xFF;
                        ink[3 * k + 2] += fg.pix[c + 2] & 0xFF;
                        inked[k]++;
                    }
                }
            });
        }
        final Rgba out = dst;
        parallelRows(h, (lo, hi) -> {
            for (int oy = lo; oy < hi; oy++) {
                for (int ox = 0; ox < w; ox++) {
                    int i = oy * w + ox;
                    double a = alpha[i];
                    if (a <= 0) {
                        continue;
                    }
                    double f0 = 0;
                    double f1 = 0;
                    double f2 = 0;
                    if (inked[i] > 0) {
                        f0 = (double) ink[3 * i] / inked[i];
                        f1 = (double) ink[3 * i + 1] / inked[i];
                        f2 = (double) ink[3 * i + 2] / inked[i];
                    }
                    int o = 4 * i;
                    out.pix[o] = (byte) Math.round((out.pix[o] & 0xFF) * (1 - a) + f0 * a);
                    out.pix[o + 1] = (byte) Math.round((out.pix[o + 1] & 0xFF) * (1 - a) + f1 * a);
                    out.pix[o + 2] = (byte) Math.round((out.pix[o + 2] & 0xFF) * (1 - a) + f2 * a);
                }
            }
        });
        return dst;
    }

    /** 把覆盖 pw×ph 页面的层按子采样倍数缩小画到 dst：每个输出像素是层线性插值的平均，行从下数 */
    private static void shrinkLayer(Rgba dst, Rgba layer, int pw, int ph) {
        int lw = layer.w;
        int lh = layer.h;
        double f = subsampling(pw, lw);
        double x1 = pw / f;
        double ytop = lh - ph / f;
        int w = dst.w;
        int h = dst.h;
        FTaps tx = tentTaps(lw, 0, x1, w);
        FTaps ty = tentTaps(lh, ytop, lh, h);
        float[] rows = new float[3 * w * lh];
        parallelRows(lh, (lo, hi) -> {
            for (int y = lo; y < hi; y++) {
                int s = 4 * y * lw;
                int r = 3 * w * y;
                for (int x = 0; x < w; x++) {
                    float c0 = 0;
                    float c1 = 0;
                    float c2 = 0;
                    float[] wt = tx.weight[x];
                    int first = tx.first[x];
                    for (int j = 0; j < wt.length; j++) {
                        int o = s + 4 * (first + j);
                        float wj = wt[j];
                        c0 += (layer.pix[o] & 0xFF) * wj;
                        c1 += (layer.pix[o + 1] & 0xFF) * wj;
                        c2 += (layer.pix[o + 2] & 0xFF) * wj;
                    }
                    rows[r + 3 * x] = c0;
                    rows[r + 3 * x + 1] = c1;
                    rows[r + 3 * x + 2] = c2;
                }
            }
        });
        parallelRows(h, (lo, hi) -> {
            for (int y = lo; y < hi; y++) {
                int d = 4 * y * w;
                float[] wt = ty.weight[y];
                int first = ty.first[y];
                for (int x = 0; x < w; x++) {
                    float c0 = 0;
                    float c1 = 0;
                    float c2 = 0;
                    for (int j = 0; j < wt.length; j++) {
                        int o = 3 * ((first + j) * w + x);
                        float wj = wt[j];
                        c0 += rows[o] * wj;
                        c1 += rows[o + 1] * wj;
                        c2 += rows[o + 2] * wj;
                    }
                    dst.pix[d + 4 * x] = (byte) Math.min(255, Math.max(0, (int) (c0 + 0.5f)));
                    dst.pix[d + 4 * x + 1] = (byte) Math.min(255, Math.max(0, (int) (c1 + 0.5f)));
                    dst.pix[d + 4 * x + 2] = (byte) Math.min(255, Math.max(0, (int) (c2 + 0.5f)));
                    dst.pix[d + 4 * x + 3] = (byte) 255;
                }
            }
        });
    }

    private static final class FTaps {
        int[] first;
        float[][] weight;
    }

    /** n 个采样的 [lo, hi) 段映到 m 个输出像素，每个输出像素取它覆盖的源像素的平均 */
    private static FTaps spanTaps(int n, double lo, double hi, int m) {
        FTaps t = new FTaps();
        t.first = new int[m];
        t.weight = new float[m][];
        double step = (hi - lo) / m;
        for (int i = 0; i < m; i++) {
            double a = lo + i * step;
            double b = lo + (i + 1) * step;
            int first = Math.max(0, Math.min(n - 1, (int) Math.floor(a)));
            float[] ws = new float[8];
            int cnt = 0;
            double total = 0;
            for (int k = first; k < n && k < b; k++) {
                double cov = Math.min(b, k + 1) - Math.max(a, k);
                if (cov <= 0) {
                    if (cnt == 0) {
                        first = k + 1;
                    }
                    continue;
                }
                if (cnt == ws.length) {
                    ws = java.util.Arrays.copyOf(ws, ws.length * 2);
                }
                ws[cnt++] = (float) cov;
                total += cov;
            }
            if (cnt == 0) {
                first = Math.min(first, n - 1);
                ws = new float[]{1f};
                cnt = 1;
                total = 1;
            }
            float[] out = java.util.Arrays.copyOf(ws, cnt);
            for (int j = 0; j < cnt; j++) {
                out[j] /= (float) total;
            }
            t.first[i] = first;
            t.weight[i] = out;
        }
        return t;
    }

    /** 掩码在 w×h 输出里每个像素被覆盖的比例（0~1），与层的盒式滤波一致 */
    private static float[] coverage(Bitmap mask, int w, int h) {
        int pw = mask.w;
        int ph = mask.h;
        FTaps tx = spanTaps(pw, 0, pw, w);
        FTaps ty = spanTaps(ph, 0, ph, h);
        float[] rows = new float[w * ph];
        parallelRows(ph, (lo, hi) -> {
            for (int y = lo; y < hi; y++) {
                int mRow = y * pw;
                int r = y * w;
                for (int x = 0; x < w; x++) {
                    float c = 0;
                    float[] wt = tx.weight[x];
                    int first = tx.first[x];
                    for (int j = 0; j < wt.length; j++) {
                        if (mask.pix[mRow + first + j] != 0) {
                            c += wt[j];
                        }
                    }
                    rows[r + x] = c;
                }
            }
        });
        float[] out = new float[w * h];
        parallelRows(h, (lo, hi) -> {
            for (int y = lo; y < hi; y++) {
                int o = y * w;
                float[] wt = ty.weight[y];
                int first = ty.first[y];
                for (int j = 0; j < wt.length; j++) {
                    int r = (first + j) * w;
                    float wj = wt[j];
                    for (int x = 0; x < w; x++) {
                        out[o + x] += rows[r + x] * wj;
                    }
                }
            }
        });
        return out;
    }

    /** n 个采样（第 k 个中心在 k+0.5）的 [lo, hi) 段映到 m 个输出像素：每个输出是线性插值在该段的平均 */
    private static FTaps tentTaps(int n, double lo, double hi, int m) {
        FTaps t = new FTaps();
        t.first = new int[m];
        t.weight = new float[m][];
        double step = (hi - lo) / m;
        for (int i = 0; i < m; i++) {
            double a = lo + i * step;
            double b = lo + (i + 1) * step;
            int k0 = Math.max(0, (int) Math.floor(a - 1.5));
            int k1 = Math.min(n - 1, (int) Math.ceil(b + 0.5));
            double[] ws = new double[k1 - k0 + 1];
            int kf = (int) Math.floor(a - 1.5);
            int kc = (int) Math.ceil(b + 0.5);
            for (int k = kf; k <= kc; k++) {
                double c = k + 0.5;
                double wt = tent(b - c) - tent(a - c);
                if (wt <= 0) {
                    continue;
                }
                int kk = Math.max(k0, Math.min(k1, k));
                ws[kk - k0] += wt;
            }
            double total = 0;
            for (double x : ws) {
                total += x;
            }
            float[] w32 = new float[ws.length];
            for (int j = 0; j < ws.length; j++) {
                w32[j] = (float) (ws[j] / total);
            }
            t.first[i] = k0;
            t.weight[i] = w32;
        }
        return t;
    }

    private static double tent(double t) {
        if (t <= -1) {
            return 0;
        }
        if (t <= 0) {
            return (t + 1) * (t + 1) / 2;
        }
        if (t <= 1) {
            return 1 - (1 - t) * (1 - t) / 2;
        }
        return 1;
    }

    // ------------------------------------------------------------------
    // 并行（parallelRows）
    // ------------------------------------------------------------------

    private interface RowTask {
        void run(int lo, int hi);
    }

    private static void parallelRows(int n, RowTask task) {
        int threads = Math.min(Runtime.getRuntime().availableProcessors(), Math.max(1, n / 64));
        if (threads <= 1) {
            task.run(0, n);
            return;
        }
        final Throwable[] err = new Throwable[1];
        Thread[] ts = new Thread[threads - 1];
        for (int i = 1; i < threads; i++) {
            final int lo = i * n / threads;
            final int hi = (i + 1) * n / threads;
            ts[i - 1] = new Thread(() -> {
                try {
                    task.run(lo, hi);
                } catch (Throwable t) {
                    synchronized (err) {
                        if (err[0] == null) {
                            err[0] = t;
                        }
                    }
                }
            }, "djvu-row");
            ts[i - 1].start();
        }
        try {
            task.run(0, n / threads);
        } catch (Throwable t) {
            synchronized (err) {
                if (err[0] == null) {
                    err[0] = t;
                }
            }
        }
        for (Thread t : ts) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (err[0] != null) {
            if (err[0] instanceof RuntimeException) {
                throw (RuntimeException) err[0];
            }
            if (err[0] instanceof Error) {
                throw (Error) err[0];
            }
            throw new RuntimeException(err[0]);
        }
    }
}

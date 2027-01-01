package com.dudu.reader.service;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Inflater;

/**
 * 轻量 PDF 容器解析：只做阅读扫描版/图片版 PDF 需要的那部分——
 * xref（含增量更新的 /Prev 链、xref 流）/ trailer / 对象读取 / 页面树 / 图像 XObject。
 * 不渲染文字、不做字体排版（文字版 PDF 由上层用 {@link #pageText} 抽取后走文本阅读）。
 *
 * 词法：只支持 PDF 常用子集（数字、名字、字符串、十六进制串、数组、字典、布尔、null、间接引用）。
 * 对象按需从文件偏移读，不整本进内存，几百 MB 的扫描书也不会 OOM。
 *
 * @author AI-Generated
 */
public class PdfDoc {

    /** 解析失败：不是 PDF / 结构损坏 */
    public static class PdfException extends Exception {
        public PdfException(String message) {
            super(message);
        }
    }

    /** PDF 名字对象（/Type 里的 Type） */
    public static class Name {
        public final String value;

        public Name(String value) {
            this.value = value;
        }
    }

    /** PDF 字符串对象（保留原始字节） */
    public static class Str {
        public final byte[] bytes;

        public Str(byte[] bytes) {
            this.bytes = bytes;
        }
    }

    /** PDF 间接引用（12 0 R） */
    public static class Ref {
        public final int num;
        public final int gen;

        public Ref(int num, int gen) {
            this.num = num;
            this.gen = gen;
        }
    }

    /** 流对象：字典 + 原始（未解码）字节的位置 */
    public static class Stream {
        public final Map<String, Object> dict;
        public final int dataOffset;
        public final int dataLength;

        Stream(Map<String, Object> dict, int dataOffset, int dataLength) {
            this.dict = dict;
            this.dataOffset = dataOffset;
            this.dataLength = dataLength;
        }
    }

    /**
     * 页面里的一张图（图像 XObject）：尺寸、滤镜、解码参数都从 PDF 字典里读出来，
     * 像素解码由 {@link #decode()} 按滤镜分派。
     */
    public static class ImageInfo {
        public int mWidth;
        public int mHeight;
        public String mFilter = "";
        public int mBitsPerComponent = 8;
        public boolean mImageMask;
        public int mColorSpace;      // 0=灰度 1=RGB 2=CMYK（仅无滤镜时用）
        public boolean mDecodeInvert; // /Decode [1 0 ...] 反色
        /** CCITT 参数 */
        public int mK;
        public int mColumns;
        public int mRows;
        public boolean mBlackIs1;
        public boolean mEndOfLine;
        public boolean mEndOfBlock;
        /** 原始（压缩）数据 */
        public byte[] mRaw;
        /** Flate 预测器参数（PNG predictor） */
        public int mPredictor;
        public int mColors = 1;
        public int mBitsPerPixel = 8;

        PdfDoc mDoc;
        PdfDoc.Stream mStream;

        /** 解码为位图字节：1bpp 走 CCITT 输出打包位图；灰度/RGB 走 8bpp 像素数组 */
        public byte[] decode() throws PdfException {
            return mDoc.decodeImage(this);
        }
    }

    private final File mFile;
    private RandomAccessFile mRaf;
    private long mLength;
    /** 对象号 → xref 记录（后读到的覆盖先读到的，即新版覆盖旧版） */
    private final Map<Integer, Entry> mXref = new HashMap<>();
    private Map<String, Object> mTrailer;
    private final Map<Integer, Object> mObjCache = new HashMap<>();
    /** 已加载的对象流：对象号 → 解压后的数据 */
    private final Map<Integer, byte[]> mObjStmCache = new HashMap<>();
    private int mPageCount = -1;

    private PdfDoc(File file) {
        mFile = file;
    }

    /** 打开一个 PDF 文件，解析失败抛 PdfException */
    public static PdfDoc open(File file) throws IOException, PdfException {
        PdfDoc doc = new PdfDoc(file);
        doc.mRaf = new RandomAccessFile(file, "r");
        doc.mLength = doc.mRaf.length();
        try {
            doc.loadXref();
        } catch (IOException | PdfException e) {
            doc.close();
            throw e;
        }
        return doc;
    }

    public void close() {
        if (mRaf != null) {
            try {
                mRaf.close();
            } catch (IOException ignored) {
                // 关不掉也无所谓
            }
            mRaf = null;
        }
    }

    public File file() {
        return mFile;
    }

    /** 是否为 PDF 文件（看前 1024 字节里的 %PDF- 魔数） */
    public static boolean isPdf(File file) {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            byte[] head = new byte[(int) Math.min(1024, raf.length())];
            raf.readFully(head);
            for (int i = 0; i + 5 <= head.length; i++) {
                if (head[i] == '%' && head[i + 1] == 'P' && head[i + 2] == 'D'
                        && head[i + 3] == 'F' && head[i + 4] == '-') {
                    return true;
                }
            }
        } catch (IOException ignored) {
            return false;
        }
        return false;
    }

    // ---------------------------------------------------------------- xref

    private Map<String, Object> mLastTrailer;

    /** 从文件尾找 startxref，沿 /Prev 链把所有 xref 段读进来 */
    private void loadXref() throws IOException, PdfException {
        long pos = findStartXref();
        int guard = 0;
        while (pos >= 0 && guard++ < 512) {
            long prev;
            if (isXrefTable(pos)) {
                prev = readXrefTable(pos);
            } else {
                prev = readXrefStream(pos);
            }
            if (mTrailer == null) {
                mTrailer = mLastTrailer;
            }
            pos = prev;
        }
        if (mTrailer == null) {
            throw new PdfException("找不到 PDF 的 trailer");
        }
    }

    private long findStartXref() throws IOException, PdfException {
        int tailLen = (int) Math.min(mLength, 4096);
        byte[] tail = new byte[tailLen];
        mRaf.seek(mLength - tailLen);
        mRaf.readFully(tail);
        String s = new String(tail, StandardCharsets.ISO_8859_1);
        int idx = s.lastIndexOf("startxref");
        if (idx < 0) {
            throw new PdfException("文件末尾没有 startxref，可能不是完整 PDF");
        }
        int i = idx + "startxref".length();
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        int j = i;
        while (j < s.length() && Character.isDigit(s.charAt(j))) {
            j++;
        }
        if (j == i) {
            throw new PdfException("startxref 后面没有偏移量");
        }
        return Long.parseLong(s.substring(i, j));
    }

    private boolean isXrefTable(long pos) throws IOException {
        byte[] buf = new byte[4];
        if (pos < 0 || pos + 4 > mLength) {
            return false;
        }
        mRaf.seek(pos);
        mRaf.readFully(buf);
        return new String(buf, StandardCharsets.ISO_8859_1).equals("xref");
    }

    /** 读传统 xref 表 + trailer，返回 /Prev 偏移（没有则 -1） */
    private long readXrefTable(long pos) throws IOException, PdfException {
        mRaf.seek(pos);
        readLine(); // 跳过 "xref"
        while (true) {
            long save = mRaf.getFilePointer();
            String line = readLine();
            if (line == null) {
                break;
            }
            line = line.trim();
            if (line.startsWith("trailer")) {
                // 跳过 "trailer" 这几个字，停在后面的字典起点
                mRaf.seek(save + 7);
                break;
            }
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 2) {
                mRaf.seek(save);
                break;
            }
            int first;
            int count;
            try {
                first = Integer.parseInt(parts[0]);
                count = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                mRaf.seek(save);
                break;
            }
            for (int i = 0; i < count; i++) {
                String rec = readLine();
                if (rec == null) {
                    break;
                }
                rec = rec.trim();
                if (rec.length() < 18) {
                    continue;
                }
                String[] f = rec.split("\\s+");
                if (f.length < 3) {
                    continue;
                }
                int num = first + i;
                if (mXref.containsKey(num)) {
                    continue; // 新段已定义过，旧段不覆盖
                }
                Entry e = new Entry();
                e.offset = (int) Long.parseLong(f[0]);
                e.gen = Integer.parseInt(f[1]);
                e.inUse = "n".equals(f[2]);
                mXref.put(num, e);
            }
        }
        int tpos = (int) mRaf.getFilePointer();
        Object tr = parseObjectAt(tpos, null);
        if (!(tr instanceof Map)) {
            throw new PdfException("trailer 解析失败 @" + tpos);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> trailer = (Map<String, Object>) tr;
        mLastTrailer = trailer;
        Object prev = trailer.get("Prev");
        if (prev instanceof Number) {
            return ((Number) prev).longValue();
        }
        Object xrefStm = trailer.get("XRefStm");
        if (xrefStm instanceof Number) {
            readXrefStream(((Number) xrefStm).longValue());
        }
        return -1;
    }

    /** 读 PDF 1.5+ 的 xref 流对象，返回 /Prev（没有则 -1） */
    private long readXrefStream(long pos) throws IOException, PdfException {
        // 偏移处可能是 "N G obj" 开头（绝大多数情况），跳过它再解析正文
        int objPos = (int) pos;
        Parser head = new Parser(null, pos, this);
        String t1 = head.readToken();
        String t2 = head.readToken();
        String t3 = head.readToken();
        if ("obj".equals(t3) && !t1.isEmpty() && !t2.isEmpty()) {
            objPos = (int) head.mPos;
        }
        Object obj = parseObjectAt(objPos, null);
        if (!(obj instanceof Stream)) {
            throw new PdfException("xref 流解析失败 @" + pos);
        }
        Stream st = (Stream) obj;
        Map<String, Object> dict = st.dict;
        byte[] data = decodeStream(st);
        // xref 流常带 PNG 预测器（/DecodeParms <</Columns N /Predictor 12>>）
        Map<String, Object> xdp = mapOf(resolve(dict.get("DecodeParms")));
        int predictor = xdp != null ? intOf(resolve(xdp.get("Predictor")), 1) : 1;
        if (predictor >= 10) {
            int cols = xdp != null ? intOf(resolve(xdp.get("Columns")), 0) : 0;
            if (cols <= 0) {
                throw new PdfException("xref 流预测器缺少 /Columns");
            }
            data = undoPngPredictor(data, cols, 1);
        }
        Object wObj = dict.get("W");
        if (!(wObj instanceof List)) {
            throw new PdfException("xref 流缺少 /W");
        }
        @SuppressWarnings("unchecked")
        List<Object> w = (List<Object>) wObj;
        int w0 = ((Number) w.get(0)).intValue();
        int w1 = ((Number) w.get(1)).intValue();
        int w2 = ((Number) w.get(2)).intValue();
        int size = dict.get("Size") instanceof Number
                ? ((Number) dict.get("Size")).intValue() : 0;
        List<Object> index = new ArrayList<>();
        if (dict.get("Index") instanceof List) {
            @SuppressWarnings("unchecked")
            List<Object> idx = (List<Object>) dict.get("Index");
            index = idx;
        } else {
            index.add((double) 0);
            index.add((double) size);
        }
        int p = 0;
        for (int k = 0; k + 1 < index.size(); k += 2) {
            int first = ((Number) index.get(k)).intValue();
            int count = ((Number) index.get(k + 1)).intValue();
            for (int i = 0; i < count; i++) {
                long type = w0 == 0 ? 1 : readBigEndian(data, p, w0);
                long f1 = readBigEndian(data, p + w0, w1);
                long f2 = readBigEndian(data, p + w0 + w1, w2);
                p += w0 + w1 + w2;
                int num = first + i;
                if (mXref.containsKey(num)) {
                    continue;
                }
                Entry e = new Entry();
                if (type == 1) {
                    e.offset = (int) f1;
                    e.gen = (int) f2;
                    e.inUse = true;
                } else if (type == 2) {
                    e.streamObj = (int) f1;
                    e.streamIndex = (int) f2;
                    e.inUse = true;
                } else {
                    e.inUse = false;
                }
                mXref.put(num, e);
            }
        }
        if (mLastTrailer == null) {
            mLastTrailer = dict;
        }
        Object prev = dict.get("Prev");
        return prev instanceof Number ? ((Number) prev).longValue() : -1;
    }

    private static long readBigEndian(byte[] data, int off, int len) {
        long v = 0;
        for (int i = 0; i < len; i++) {
            v = (v << 8) | (data[off + i] & 0xFF);
        }
        return v;
    }

    // ---------------------------------------------------------------- 对象读取

    /** 按对象号取对象（不自动解引用），不存在返回 null */
    public Object getObject(int num) {
        Object cached = mObjCache.get(num);
        if (cached != null) {
            return cached == NULL ? null : cached;
        }
        Entry e = mXref.get(num);
        if (e == null || !e.inUse) {
            return null;
        }
        try {
            Object obj;
            if (e.streamObj > 0) {
                obj = readFromObjectStream(e.streamObj, e.streamIndex, num);
            } else {
                // 偏移处是 "N G obj ..."：跳过 obj 关键字再解析正文
                Parser head = new Parser(null, e.offset, this);
                String t1 = head.readToken();
                String t2 = head.readToken();
                String t3 = head.readToken();
                if ("obj".equals(t3)) {
                    obj = parseObjectAt((int) head.mPos, null);
                } else {
                    obj = parseObjectAt(e.offset, null);
                }
            }
            mObjCache.put(num, obj == null ? NULL : obj);
            return obj;
        } catch (IOException | PdfException ex) {
            return null;
        }
    }

    private static final Object NULL = new Object();

    /** 把可能是 Ref 的对象解引用；解不出返回 null */
    public Object resolve(Object obj) {
        Object cur = obj;
        int guard = 0;
        while (cur instanceof Ref && guard++ < 16) {
            cur = getObject(((Ref) cur).num);
        }
        return cur;
    }

    private Object readFromObjectStream(int streamNum, int index, int num)
            throws IOException, PdfException {
        Object stObj = getObject(streamNum);
        if (!(stObj instanceof Stream)) {
            return null;
        }
        Stream st = (Stream) stObj;
        byte[] data = mObjStmCache.get(streamNum);
        if (data == null) {
            data = decodeStream(st);
            mObjStmCache.put(streamNum, data);
        }
        int n = st.dict.get("N") instanceof Number ? ((Number) st.dict.get("N")).intValue() : 0;
        int first = st.dict.get("First") instanceof Number
                ? ((Number) st.dict.get("First")).intValue() : 0;
        int p = 0;
        int targetOff = -1;
        for (int i = 0; i < n; i++) {
            // 对象流头部是成对的 "对象号 相对偏移"（空白分隔）：
            // 先读对象号，跳过空白，再读偏移；两个数字各自读到非数字为止
            p = skipSpaces(data, p);
            int numStart = p;
            while (p < data.length && data[p] >= '0' && data[p] <= '9') {
                p++;
            }
            int objNum = parseInt(data, numStart, p);
            p = skipSpaces(data, p);
            int offStart = p;
            while (p < data.length && data[p] >= '0' && data[p] <= '9') {
                p++;
            }
            int off = parseInt(data, offStart, p);
            if (objNum == num) {
                targetOff = off;
                break;
            }
        }
        if (targetOff < 0) {
            return null;
        }
        return parseObjectAt(first + targetOff, data);
    }

    private static int readInt(byte[] data, int p) {
        p = skipSpaces(data, p);
        int v = 0;
        while (p < data.length && data[p] >= '0' && data[p] <= '9') {
            v = v * 10 + (data[p] - '0');
            p++;
        }
        return v;
    }

    private static int skipSpaces(byte[] data, int p) {
        while (p < data.length && (data[p] == ' ' || data[p] == '\n'
                || data[p] == '\r' || data[p] == '\t')) {
            p++;
        }
        return p;
    }

    /** data[from,to) 是十进制数字串，转成 int（空串或非数字返回 0） */
    private static int parseInt(byte[] data, int from, int to) {
        if (to <= from) {
            return 0;
        }
        int v = 0;
        for (int i = from; i < to; i++) {
            byte b = data[i];
            if (b < '0' || b > '9') {
                return 0;
            }
            v = v * 10 + (b - '0');
        }
        return v;
    }

    /** 解析从 pos 开始的 PDF 对象（不处理 stream 关键字，遇到就停） */
    private Object parseObjectAt(int pos, byte[] src) throws IOException, PdfException {
        Parser p = new Parser(src, pos, this);
        Object obj = p.parseObject();
        if (obj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> dict = (Map<String, Object>) obj;
            if (p.peekStream()) {
                long streamStart = p.mPos;
                int dataOffset = (int) streamStart;
                int dataLength = -1;
                Object lenObj = dict.get("Length");
                if (lenObj instanceof Number) {
                    dataLength = ((Number) lenObj).intValue();
                } else if (lenObj instanceof Ref) {
                    Object resolved = getObject(((Ref) lenObj).num);
                    if (resolved instanceof Number) {
                        dataLength = ((Number) resolved).intValue();
                    }
                }
                if (dataLength < 0) {
                    dataLength = findEndstream(dataOffset);
                }
                return new Stream(dict, dataOffset, dataLength);
            }
        }
        return obj;
    }

    private int findEndstream(int from) throws IOException {
        mRaf.seek(from);
        byte[] buf = new byte[8192];
        long p = from;
        StringBuilder sb = new StringBuilder();
        while (p < mLength) {
            int n = mRaf.read(buf);
            if (n <= 0) {
                break;
            }
            sb.append(new String(buf, 0, n, StandardCharsets.ISO_8859_1));
            int idx = sb.indexOf("endstream");
            if (idx >= 0) {
                return (int) (p + idx - from);
            }
            p += n;
        }
        return (int) (mLength - from);
    }

    private String readLine() throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = mRaf.read()) >= 0) {
            if (b == '\r') {
                int n = mRaf.read();
                if (n != '\n' && n >= 0) {
                    mRaf.seek(mRaf.getFilePointer() - 1);
                }
                break;
            }
            if (b == '\n') {
                break;
            }
            sb.append((char) b);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    // ---------------------------------------------------------------- 流解码

    /** 解码流（FlateDecode 支持；其它滤镜原样返回，由上层处理） */
    public byte[] decodeStream(Stream st) throws IOException, PdfException {
        byte[] raw = readStreamRaw(st);
        List<String> filters = filtersOf(st.dict);
        byte[] data = raw;
        for (String filter : filters) {
            if ("FlateDecode".equals(filter) || "Fl".equals(filter)) {
                data = inflate(data);
            } else {
                break;
            }
        }
        return data;
    }

    /** 流字典里的滤镜列表（单个 /Filter 或数组 /Filter） */
    private static List<String> filtersOf(Map<String, Object> dict) {
        List<String> filters = new ArrayList<>();
        Object filterObj = dict.get("Filter");
        if (filterObj instanceof Name) {
            filters.add(((Name) filterObj).value);
        } else if (filterObj instanceof List) {
            for (Object f : (List<?>) filterObj) {
                if (f instanceof Name) {
                    filters.add(((Name) f).value);
                }
            }
        }
        return filters;
    }

    /** 读取流的原始字节（不解码） */
    public byte[] readStreamRaw(Stream st) throws IOException {
        int len = Math.max(0, Math.min(st.dataLength, (int) (mLength - st.dataOffset)));
        byte[] buf = new byte[len];
        synchronized (this) {
            mRaf.seek(st.dataOffset);
            mRaf.readFully(buf);
        }
        return buf;
    }

    private static byte[] inflate(byte[] data) throws PdfException {
        Inflater inf = new Inflater();
        try {
            inf.setInput(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, data.length * 4));
            byte[] buf = new byte[16384];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) {
                        break;
                    }
                } else {
                    out.write(buf, 0, n);
                }
            }
            return out.toByteArray();
        } catch (Exception e) {
            throw new PdfException("Flate 解压失败：" + e.getMessage());
        } finally {
            inf.end();
        }
    }

    // ---------------------------------------------------------------- 页面树

    public int pageCount() {
        if (mPageCount >= 0) {
            return mPageCount;
        }
        mPageCount = pageObjectNumbers().size();
        return mPageCount;
    }

    /** 按阅读顺序列出全部页面对象的对象号（沿 /Kids 深度优先展开） */
    public List<Integer> pageObjectNumbers() {
        List<Integer> out = new ArrayList<>();
        Object root = mTrailer == null ? null : resolve(mTrailer.get("Root"));
        if (!(root instanceof Map)) {
            return out;
        }
        Object pages = ((Map<?, ?>) root).get("Pages");
        collectPages(pages, out, 0);
        return out;
    }

    private void collectPages(Object node, List<Integer> out, int depth) {
        if (depth > 64) {
            return;
        }
        int num = -1;
        Object resolved;
        if (node instanceof Ref) {
            num = ((Ref) node).num;
            resolved = getObject(num);
        } else {
            resolved = node;
        }
        if (!(resolved instanceof Map)) {
            return;
        }
        Map<?, ?> map = (Map<?, ?>) resolved;
        String typeName = nameOf(map.get("Type"));
        Object kids = map.get("Kids");
        if ("Pages".equals(typeName) || (kids instanceof List && !"Page".equals(typeName))) {
            if (kids instanceof List) {
                for (Object kid : (List<?>) kids) {
                    collectPages(kid, out, depth + 1);
                }
            }
            return;
        }
        if (num >= 0) {
            out.add(num);
        }
    }

    /** 页面对象号 → 页面字典（含继承的 /Resources、/MediaBox） */
    public Map<String, Object> pageDict(int pageIndex) {
        List<Integer> pages = pageObjectNumbers();
        if (pageIndex < 0 || pageIndex >= pages.size()) {
            return null;
        }
        Object page = getObject(pages.get(pageIndex));
        if (!(page instanceof Map)) {
            return null;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> dict = new LinkedHashMap<>((Map<String, Object>) page);
        // 继承属性：/Resources、/MediaBox、/CropBox、/Rotate
        Map<String, Object> cur = dict;
        int guard = 0;
        while (guard++ < 32) {
            Object parentRef = cur.get("Parent");
            Object parent = resolve(parentRef);
            if (!(parent instanceof Map)) {
                break;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> pm = (Map<String, Object>) parent;
            for (String key : new String[]{"Resources", "MediaBox", "CropBox", "Rotate"}) {
                if (!dict.containsKey(key) && pm.containsKey(key)) {
                    dict.put(key, pm.get(key));
                }
            }
            cur = pm;
        }
        return dict;
    }

    /** 页面的 /MediaBox（左, 下, 右, 上），取不到给 A4 默认值 */
    public float[] mediaBox(Map<String, Object> pageDict) {
        Object box = pageDict == null ? null : resolve(pageDict.get("MediaBox"));
        if (box instanceof List) {
            List<?> l = (List<?>) box;
            if (l.size() >= 4) {
                float[] out = new float[4];
                for (int i = 0; i < 4; i++) {
                    out[i] = (float) doubleOf(resolve(l.get(i)), 0);
                }
                if (out[2] > out[0] && out[3] > out[1]) {
                    return out;
                }
            }
        }
        return new float[]{0, 0, 595, 842};
    }

    /** 页面旋转角度（/Rotate，0/90/180/270） */
    public int pageRotate(Map<String, Object> pageDict) {
        if (pageDict == null) {
            return 0;
        }
        int r = intOf(resolve(pageDict.get("Rotate")), 0);
        r %= 360;
        if (r < 0) {
            r += 360;
        }
        return r;
    }

    // ---------------------------------------------------------------- 图像 XObject

    /**
     * 取一页里所有可显示的图像 XObject（按内容流里的绘制顺序；拿不到顺序就按 /Resources 顺序）。
     * 扫描书一般一页一张图；有的书一页多张（分块扫描），全返回。
     */
    public List<ImageInfo> imagesOfPage(int pageIndex) {
        List<ImageInfo> out = new ArrayList<>();
        Map<String, Object> page = pageDict(pageIndex);
        if (page == null) {
            return out;
        }
        Map<String, Object> resources = mapOf(resolve(page.get("Resources")));
        if (resources == null) {
            return out;
        }
        Map<String, Object> xobjects = mapOf(resolve(resources.get("XObject")));
        if (xobjects == null || xobjects.isEmpty()) {
            return out;
        }
        // 内容流里 /Name Do 的调用顺序
        List<String> drawn = new ArrayList<>();
        try {
            String content = pageContent(page);
            drawn = xobjectDrawOrder(content);
        } catch (Exception ignored) {
            // 内容流读不出来就退回资源字典顺序
        }
        List<String> order = new ArrayList<>();
        for (String name : drawn) {
            if (xobjects.containsKey(name) && !order.contains(name)) {
                order.add(name);
            }
        }
        for (String name : xobjects.keySet()) {
            if (!order.contains(name)) {
                order.add(name);
            }
        }
        for (String name : order) {
            Object ref = xobjects.get(name);
            Object obj = resolve(ref);
            if (!(obj instanceof Stream)) {
                continue;
            }
            Stream st = (Stream) obj;
            if (!"Image".equals(nameOf(st.dict.get("Subtype")))) {
                continue;
            }
            ImageInfo info = imageInfoOf(st);
            if (info != null) {
                out.add(info);
            }
        }
        return out;
    }

    private ImageInfo imageInfoOf(Stream st) {
        Map<String, Object> d = st.dict;
        ImageInfo info = new ImageInfo();
        info.mDoc = this;
        info.mStream = st;
        info.mWidth = intOf(resolve(d.get("Width")), 0);
        info.mHeight = intOf(resolve(d.get("Height")), 0);
        if (info.mWidth <= 0 || info.mHeight <= 0) {
            return null;
        }
        List<String> filters = filtersOf(d);
        info.mFilter = filters.isEmpty() ? "" : filters.get(0);
        info.mBitsPerComponent = intOf(resolve(d.get("BitsPerComponent")), 8);
        info.mImageMask = boolOf(resolve(d.get("ImageMask")), false);
        info.mColorSpace = colorSpaceKind(resolve(d.get("ColorSpace")));
        // /Decode：图像掩码默认 [0 1]（0=黑），显式 [1 0] 表示反色
        Object dec = resolve(d.get("Decode"));
        if (dec instanceof List) {
            List<?> l = (List<?>) dec;
            if (!l.isEmpty()) {
                double first = doubleOf(resolve(l.get(0)), 0);
                info.mDecodeInvert = first >= 0.5;
            }
        }
        // CCITT 参数
        Object parms = resolve(d.get("DecodeParms"));
        if (parms == null && filters.size() > 1) {
            Object parmsList = resolve(d.get("DecodeParms"));
            if (parmsList instanceof List) {
                List<?> pl = (List<?>) parmsList;
                parms = pl.isEmpty() ? null : resolve(pl.get(0));
            }
        }
        Map<String, Object> pd = mapOf(parms);
        info.mK = pd != null ? intOf(resolve(pd.get("K")), 0) : 0;
        info.mColumns = pd != null ? intOf(resolve(pd.get("Columns")), info.mWidth) : info.mWidth;
        info.mRows = pd != null ? intOf(resolve(pd.get("Rows")), info.mHeight) : info.mHeight;
        info.mBlackIs1 = pd != null && boolOf(resolve(pd.get("BlackIs1")), false);
        info.mEndOfLine = pd != null && boolOf(resolve(pd.get("EndOfLine")), false);
        info.mEndOfBlock = pd == null || boolOf(resolve(pd.get("EndOfBlock")), true);
        if (info.mColumns <= 0) {
            info.mColumns = info.mWidth;
        }
        if (info.mRows <= 0) {
            info.mRows = info.mHeight;
        }
        // Flate 预测器参数
        if (pd != null) {
            info.mPredictor = intOf(resolve(pd.get("Predictor")), 1);
            info.mColors = intOf(resolve(pd.get("Colors")), 1);
            info.mBitsPerPixel = intOf(resolve(pd.get("BitsPerComponent")), info.mBitsPerComponent);
        }
        info.mRaw = null;
        return info;
    }

    private static int colorSpaceKind(Object cs) {
        if (cs instanceof Name) {
            String n = ((Name) cs).value;
            if ("DeviceRGB".equals(n) || "RGB".equals(n)) {
                return 1;
            }
            if ("DeviceCMYK".equals(n) || "CMYK".equals(n)) {
                return 2;
            }
            return 0;
        }
        if (cs instanceof List) {
            List<?> l = (List<?>) cs;
            if (!l.isEmpty()) {
                String n = nameOf(l.get(0));
                if ("DeviceRGB".equals(n)) {
                    return 1;
                }
                if ("DeviceCMYK".equals(n)) {
                    return 2;
                }
                if ("Indexed".equals(n)) {
                    return 3;
                }
                if ("ICCBased".equals(n) && l.size() > 1) {
                    return 4;
                }
            }
        }
        return 0;
    }

    /** 把一张图解码成像素：1bpp 返回打包位图（CCITT）或原始位；8bpp 返回灰度/RGB 像素 */
    private byte[] decodeImage(ImageInfo info) throws PdfException {
        try {
            byte[] raw = readStreamRaw(info.mStream);
            List<String> filters = filtersOf(info.mStream.dict);
            if ("CCITTFaxDecode".equals(info.mFilter) || "CCF".equals(info.mFilter)) {
                byte[] data = raw;
                // 多数情况只有一个 CCITT 滤镜；若前面还有 Flate（少见）先解 Flate
                if (filters.size() > 1 && ("FlateDecode".equals(filters.get(0))
                        || "Fl".equals(filters.get(0)))) {
                    data = inflate(data);
                }
                boolean group4 = info.mK < 0;
                byte[] bits = CcittFax.decode(data, info.mColumns, info.mRows, group4);
                if (info.mRows != info.mHeight || info.mColumns != info.mWidth) {
                    // Rows/Columns 与图像尺寸不一致时按实际解码尺寸返回
                    return bits;
                }
                return bits;
            }
            if ("FlateDecode".equals(info.mFilter) || "Fl".equals(info.mFilter) || info.mFilter.isEmpty()) {
                byte[] data = filters.isEmpty() ? raw : decodeStream(info.mStream);
                if (info.mPredictor > 1) {
                    data = undoPredictor(data, info);
                }
                if (info.mBitsPerComponent == 1) {
                    return data; // 原始 1bpp 打包位
                }
                return data;
            }
            if ("DCTDecode".equals(info.mFilter) || "DCT".equals(info.mFilter)) {
                return raw; // JPEG 原始字节，交给 BitmapFactory
            }
            if ("RunLengthDecode".equals(info.mFilter)) {
                return runLengthDecode(raw);
            }
            throw new PdfException("不支持的图像滤镜：" + info.mFilter);
        } catch (IOException e) {
            throw new PdfException("图像数据读取失败：" + e.getMessage());
        }
    }

    /** PNG 预测器（predictor 10~15）还原：xref 流用（每行 1 字节滤镜类型 + cols 字节数据） */
    private static byte[] undoPngPredictor(byte[] data, int cols, int colors) {
        int bpp = Math.max(1, colors);
        int stride = cols + 1;
        int rows = data.length / stride;
        byte[] out = new byte[rows * cols];
        byte[] prev = new byte[cols];
        for (int r = 0; r < rows; r++) {
            int ft = data[r * stride] & 0xFF;
            int src = r * stride + 1;
            int dst = r * cols;
            for (int i = 0; i < cols; i++) {
                int x = data[src + i] & 0xFF;
                int a = i >= bpp ? (out[dst + i - bpp] & 0xFF) : 0;
                int b = prev[i] & 0xFF;
                int c = i >= bpp ? (prev[i - bpp] & 0xFF) : 0;
                int v;
                switch (ft) {
                    case 1: v = x + a; break;
                    case 2: v = x + b; break;
                    case 3: v = x + ((a + b) >> 1); break;
                    case 4: {
                        int p = a + b - c;
                        int pa = Math.abs(p - a);
                        int pb = Math.abs(p - b);
                        int pc = Math.abs(p - c);
                        int pr = (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
                        v = x + pr;
                        break;
                    }
                    default: v = x; break;
                }
                out[dst + i] = (byte) v;
            }
            System.arraycopy(out, dst, prev, 0, cols);
        }
        return out;
    }

    /** PNG 预测器（predictor 10~15）还原 */
    private static byte[] undoPredictor(byte[] data, ImageInfo info) {
        int colors = Math.max(1, info.mColors);
        int bpc = Math.max(1, info.mBitsPerPixel);
        int bpp = Math.max(1, (colors * bpc + 7) / 8); // 每像素字节数
        int rowLen = (info.mWidth * colors * bpc + 7) / 8;
        int stride = rowLen + 1;
        if (data.length < stride) {
            return data;
        }
        int rows = data.length / stride;
        byte[] out = new byte[rows * rowLen];
        byte[] prev = new byte[rowLen];
        for (int r = 0; r < rows; r++) {
            int ft = data[r * stride] & 0xFF;
            int src = r * stride + 1;
            int dst = r * rowLen;
            for (int i = 0; i < rowLen; i++) {
                int x = data[src + i] & 0xFF;
                int a = i >= bpp ? (out[dst + i - bpp] & 0xFF) : 0;
                int b = prev[i] & 0xFF;
                int c = i >= bpp ? (prev[i - bpp] & 0xFF) : 0;
                int v;
                switch (ft) {
                    case 1: v = x + a; break;
                    case 2: v = x + b; break;
                    case 3: v = x + ((a + b) >> 1); break;
                    case 4: {
                        int p = a + b - c;
                        int pa = Math.abs(p - a);
                        int pb = Math.abs(p - b);
                        int pc = Math.abs(p - c);
                        int pr = (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
                        v = x + pr;
                        break;
                    }
                    default: v = x; break;
                }
                out[dst + i] = (byte) v;
            }
            System.arraycopy(out, dst, prev, 0, rowLen);
        }
        return out;
    }

    /** RunLengthDecode 解码 */
    private static byte[] runLengthDecode(byte[] raw) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length * 2);
        int i = 0;
        while (i < raw.length) {
            int len = raw[i++] & 0xFF;
            if (len == 128) {
                break;
            }
            if (len < 128) {
                int n = Math.min(len + 1, raw.length - i);
                out.write(raw, i, n);
                i += n;
            } else {
                if (i >= raw.length) {
                    break;
                }
                int b = raw[i++] & 0xFF;
                for (int k = 0; k < 257 - len; k++) {
                    out.write(b);
                }
            }
        }
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- 内容流

    /** 页面的内容流（单个流或数组拼起来），已 Flate 解压 */
    public String pageContent(Map<String, Object> pageDict) throws IOException, PdfException {
        if (pageDict == null) {
            return "";
        }
        Object contents = pageDict.get("Contents");
        if (contents == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (contents instanceof List) {
            for (Object item : (List<?>) contents) {
                appendContent(out, resolve(item));
            }
        } else {
            appendContent(out, resolve(contents));
        }
        return new String(out.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private void appendContent(ByteArrayOutputStream out, Object obj) throws IOException, PdfException {
        if (obj instanceof Stream) {
            byte[] data = decodeStream((Stream) obj);
            out.write(data);
            out.write('\n');
        }
    }

    /** 内容流里 /Name Do 的调用顺序（Name 去掉开头的 /） */
    private static List<String> xobjectDrawOrder(String content) {
        List<String> out = new ArrayList<>();
        if (content == null || content.isEmpty()) {
            return out;
        }
        // 简易词法：找 "/Name" 后面跟 "Do"
        int n = content.length();
        int i = 0;
        String lastName = null;
        while (i < n) {
            char c = content.charAt(i);
            if (c == '%') {
                while (i < n && content.charAt(i) != '\n' && content.charAt(i) != '\r') {
                    i++;
                }
                continue;
            }
            if (c == '/') {
                int j = i + 1;
                StringBuilder sb = new StringBuilder();
                while (j < n) {
                    char d = content.charAt(j);
                    if (Character.isWhitespace(d) || d == '/' || d == '[' || d == ']'
                            || d == '<' || d == '>' || d == '(' || d == ')') {
                        break;
                    }
                    sb.append(d);
                    j++;
                }
                lastName = sb.toString();
                i = j;
                continue;
            }
            if (c == 'D' && i + 1 < n && content.charAt(i + 1) == 'o'
                    && (i + 2 >= n || Character.isWhitespace(content.charAt(i + 2))
                    || content.charAt(i + 2) == '/' || content.charAt(i + 2) == '[')) {
                if (lastName != null) {
                    out.add(lastName);
                    lastName = null;
                }
                i += 2;
                continue;
            }
            if (!Character.isWhitespace(c)) {
                // 其它 token 清掉 lastName，避免误配
                int j = i;
                while (j < n && !Character.isWhitespace(content.charAt(j))
                        && content.charAt(j) != '/') {
                    j++;
                }
                if (j == i) {
                    j++;
                }
                if (!(c == 'D' && i + 1 < n && content.charAt(i + 1) == 'o')) {
                    lastName = null;
                }
                i = j;
                continue;
            }
            i++;
        }
        return out;
    }

    // ---------------------------------------------------------------- 词典辅助

    public static String nameOf(Object obj) {
        return obj instanceof Name ? ((Name) obj).value : "";
    }

    public static int intOf(Object obj, int def) {
        if (obj instanceof Number) {
            return ((Number) obj).intValue();
        }
        return def;
    }

    public static double doubleOf(Object obj, double def) {
        if (obj instanceof Number) {
            return ((Number) obj).doubleValue();
        }
        return def;
    }

    public static boolean boolOf(Object obj, boolean def) {
        if (obj instanceof Boolean) {
            return (Boolean) obj;
        }
        return def;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> mapOf(Object obj) {
        return obj instanceof Map ? (Map<String, Object>) obj : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> listOf(Object obj) {
        return obj instanceof List ? (List<Object>) obj : null;
    }

    // ---------------------------------------------------------------- 词法

    /** xref 里的一条记录 */
    private static class Entry {
        int offset;
        int gen;
        boolean inUse;
        int streamObj; // 压缩对象所在的对象流号，0 表示普通对象
        int streamIndex;
    }

    /** PDF 词法/语法解析器：在内存 byte[]（对象流）或 RAF 上按偏移读 */
    private static class Parser {
        private final byte[] mSrc;
        private long mPos;
        private final PdfDoc mDoc;

        Parser(byte[] src, long pos, PdfDoc doc) {
            mSrc = src;
            mPos = pos;
            mDoc = doc;
        }

        private int read() throws IOException {
            if (mSrc != null) {
                if (mPos >= mSrc.length) {
                    return -1;
                }
                return mSrc[(int) mPos++] & 0xFF;
            }
            mDoc.mRaf.seek(mPos);
            int b = mDoc.mRaf.read();
            if (b >= 0) {
                mPos++;
            }
            return b;
        }

        private void unread() {
            if (mPos > 0) {
                mPos--;
            }
        }

        private int peek() throws IOException {
            int b = read();
            if (b >= 0) {
                unread();
            }
            return b;
        }

        private static boolean isWs(int b) {
            return b == 0 || b == 9 || b == 10 || b == 12 || b == 13 || b == 32;
        }

        private static boolean isDelim(int b) {
            return b == '(' || b == ')' || b == '<' || b == '>' || b == '['
                    || b == ']' || b == '{' || b == '}' || b == '/' || b == '%';
        }

        private void skipWs() throws IOException {
            while (true) {
                int b = read();
                if (b < 0) {
                    return;
                }
                if (isWs(b)) {
                    continue;
                }
                if (b == '%') {
                    while (true) {
                        int c = read();
                        if (c < 0 || c == '\n' || c == '\r') {
                            break;
                        }
                    }
                    continue;
                }
                unread();
                return;
            }
        }

        private String readToken() throws IOException {
            skipWs();
            int b = read();
            if (b < 0) {
                return "";
            }
            if (isDelim(b)) {
                return String.valueOf((char) b);
            }
            StringBuilder sb = new StringBuilder();
            sb.append((char) b);
            while (true) {
                int c = read();
                if (c < 0 || isWs(c) || isDelim(c)) {
                    if (c >= 0) {
                        unread();
                    }
                    break;
                }
                sb.append((char) c);
            }
            return sb.toString();
        }

        Object parseObject() throws IOException {
            skipWs();
            int b = read();
            if (b < 0) {
                return null;
            }
            if (b == '/') {
                return new Name(readName());
            }
            if (b == '(') {
                return new Str(readLiteralString());
            }
            if (b == '[') {
                List<Object> list = new ArrayList<>();
                while (true) {
                    skipWs();
                    int c = peek();
                    if (c < 0) {
                        break;
                    }
                    if (c == ']') {
                        read();
                        break;
                    }
                    Object item = parseObject();
                    if (item == null) {
                        break;
                    }
                    list.add(item);
                }
                return list;
            }
            if (b == '<') {
                int c = peek();
                if (c == '<') {
                    read();
                    return parseDict();
                }
                return new Str(readHexString());
            }
            if (b == '>' || b == ']' || b == ')' || b == '}') {
                return null;
            }
            unread();
            String tok = readToken();
            if (tok.isEmpty()) {
                return null;
            }
            if ("true".equals(tok)) {
                return Boolean.TRUE;
            }
            if ("false".equals(tok)) {
                return Boolean.FALSE;
            }
            if ("null".equals(tok)) {
                return null;
            }
            if (isNumber(tok)) {
                // 可能是 "12 0 R"
                if (tok.indexOf('.') < 0 && tok.indexOf('e') < 0 && tok.indexOf('E') < 0) {
                    long save = mPos;
                    String t2 = readToken();
                    if (isInt(t2)) {
                        String t3 = readToken();
                        if ("R".equals(t3)) {
                            return new Ref(Integer.parseInt(tok), Integer.parseInt(t2));
                        }
                    }
                    mPos = save;
                }
                if (tok.indexOf('.') >= 0 || tok.indexOf('e') >= 0 || tok.indexOf('E') >= 0) {
                    return Double.parseDouble(tok);
                }
                try {
                    return Long.parseLong(tok);
                } catch (NumberFormatException e) {
                    return Double.parseDouble(tok);
                }
            }
            return new Name(tok);
        }

        private static boolean isNumber(String s) {
            if (s.isEmpty()) {
                return false;
            }
            int i = 0;
            if (s.charAt(0) == '-' || s.charAt(0) == '+') {
                i = 1;
            }
            boolean digit = false;
            for (; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c >= '0' && c <= '9') {
                    digit = true;
                } else if (c != '.' && c != 'e' && c != 'E' && c != '-' && c != '+') {
                    return false;
                }
            }
            return digit;
        }

        private static boolean isInt(String s) {
            if (s.isEmpty()) {
                return false;
            }
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                    return false;
                }
            }
            return true;
        }

        private String readName() throws IOException {
            StringBuilder sb = new StringBuilder();
            while (true) {
                int c = read();
                if (c < 0 || isWs(c) || isDelim(c)) {
                    if (c >= 0) {
                        unread();
                    }
                    break;
                }
                if (c == '#') {
                    int h1 = read();
                    int h2 = read();
                    sb.append((char) (hexVal(h1) * 16 + hexVal(h2)));
                } else {
                    sb.append((char) c);
                }
            }
            return sb.toString();
        }

        private static int hexVal(int c) {
            if (c >= '0' && c <= '9') {
                return c - '0';
            }
            if (c >= 'a' && c <= 'f') {
                return c - 'a' + 10;
            }
            if (c >= 'A' && c <= 'F') {
                return c - 'A' + 10;
            }
            return 0;
        }

        private byte[] readLiteralString() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int depth = 1;
            while (true) {
                int c = read();
                if (c < 0) {
                    break;
                }
                if (c == '\\') {
                    int n = read();
                    if (n < 0) {
                        break;
                    }
                    switch (n) {
                        case 'n': out.write('\n'); break;
                        case 'r': out.write('\r'); break;
                        case 't': out.write('\t'); break;
                        case 'b': out.write('\b'); break;
                        case 'f': out.write('\f'); break;
                        case '(': out.write('('); break;
                        case ')': out.write(')'); break;
                        case '\\': out.write('\\'); break;
                        case '\r':
                            if (peek() == '\n') {
                                read();
                            }
                            break;
                        case '\n':
                            break;
                        default:
                            if (n >= '0' && n <= '7') {
                                int v = n - '0';
                                for (int i = 0; i < 2; i++) {
                                    int d = peek();
                                    if (d >= '0' && d <= '7') {
                                        read();
                                        v = v * 8 + (d - '0');
                                    } else {
                                        break;
                                    }
                                }
                                out.write(v & 0xFF);
                            } else {
                                out.write(n);
                            }
                    }
                    continue;
                }
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                }
                out.write(c);
            }
            return out.toByteArray();
        }

        private byte[] readHexString() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int hi = -1;
            while (true) {
                int c = read();
                if (c < 0 || c == '>') {
                    break;
                }
                if (isWs(c)) {
                    continue;
                }
                int v = hexVal(c);
                if (hi < 0) {
                    hi = v;
                } else {
                    out.write((hi << 4) | v);
                    hi = -1;
                }
            }
            if (hi >= 0) {
                out.write(hi << 4);
            }
            return out.toByteArray();
        }

        private Map<String, Object> parseDict() throws IOException {
            Map<String, Object> dict = new HashMap<>();
            while (true) {
                skipWs();
                int c = read();
                if (c < 0) {
                    break;
                }
                if (c == '>') {
                    int c2 = read();
                    if (c2 == '>') {
                        break;
                    }
                    continue;
                }
                if (c != '/') {
                    continue;
                }
                String key = readName();
                Object val = parseObject();
                if (val != null) {
                    dict.put(key, val);
                }
            }
            return dict;
        }

        /** 字典后面是不是 stream 关键字；是的话把位置停在 stream 之后的数据起点 */
        boolean peekStream() throws IOException {
            long save = mPos;
            skipWs();
            int c = read();
            if (c != 's') {
                mPos = save;
                return false;
            }
            unread();
            String tok = readToken();
            if ("stream".equals(tok)) {
                // stream 后面必须跟 CRLF 或 LF
                int n = read();
                if (n == '\r') {
                    int n2 = read();
                    if (n2 != '\n') {
                        unread();
                    }
                } else if (n != '\n') {
                    unread();
                }
                return true;
            }
            mPos = save;
            return false;
        }
    }
}

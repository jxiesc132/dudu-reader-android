package com.dudu.reader.service;

import com.github.junrar.Archive;
import com.github.junrar.ArchiveOptions;
import com.github.junrar.rarfile.FileHeader;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * CBZ（zip 漫画）/ CBR（rar 漫画）解析：把压缩包里的图片按文件名排序当成「页」。
 *
 * <p>CBZ 用 JDK 自带 {@link ZipFile}；CBR 用 junrar（RAR4 / RAR5 都能读）。
 * 只列条目、不预先解压——页数随时可问，真正取图时才解出这一页的字节，
 * 内存占用只跟当前页有关。</p>
 *
 * <p>过滤规则：跳过目录、{@code __MACOSX/} 与隐藏文件（{@code .} 开头）、
 * 扩展名不在 {@code .jpg/.jpeg/.png/.webp/.gif/.bmp} 里的条目；
 * 排序按「自然顺序」（数字段按数值比：第2页 排在 第10页 前面）。</p>
 *
 * @author AI-Generated
 */
public final class ComicDoc implements Closeable {

    /** 支持的图片扩展名（小写，不含点） */
    private static final String[] IMAGE_EXTS = {"jpg", "jpeg", "png", "webp", "gif", "bmp"};

    /** 加密 / 损坏等打不开的原因 */
    public static class ComicException extends Exception {
        public ComicException(String message) {
            super(message);
        }
    }

    /** 一页：压缩包里的条目名（给 RAR 用）或 ZipEntry（给 ZIP 用） */
    private static final class Page {
        final String name;
        final ZipEntry zipEntry;
        final FileHeader rarHeader;

        Page(String name, ZipEntry zipEntry, FileHeader rarHeader) {
            this.name = name;
            this.zipEntry = zipEntry;
            this.rarHeader = rarHeader;
        }
    }

    private final File mFile;
    private final boolean mIsRar;
    private ZipFile mZip;
    private Archive mRar;
    private final List<Page> mPages = new ArrayList<>();
    private boolean mEncrypted;

    private ComicDoc(File file, boolean isRar) {
        mFile = file;
        mIsRar = isRar;
    }

    /**
     * 打开一个 CBZ/CBR。扩展名优先，扩展名认不出时看文件头魔数（PK / Rar!）。
     *
     * @throws ComicException 文件损坏、不是压缩包、没有图片页
     */
    public static ComicDoc open(File file) throws ComicException {
        if (file == null || !file.isFile()) {
            throw new ComicException("文件不存在");
        }
        boolean rar = isRarFile(file);
        ComicDoc doc = new ComicDoc(file, rar);
        try {
            if (rar) {
                doc.openRar();
            } else {
                doc.openZip();
            }
        } catch (ComicException e) {
            doc.closeQuietly();
            throw e;
        } catch (Exception | OutOfMemoryError e) {
            doc.closeQuietly();
            throw new ComicException(describe(e));
        }
        if (doc.mPages.isEmpty()) {
            doc.closeQuietly();
            throw new ComicException("压缩包里没有找到图片页");
        }
        return doc;
    }

    /** 页数 */
    public int pageCount() {
        return mPages.size();
    }

    /** 第 index 页在压缩包里的名字（调试 / 自检用） */
    public String pageName(int index) {
        return mPages.get(index).name;
    }

    /** 是否加密（密码保护的压缩包打不开，导入时给个明确提示） */
    public boolean isEncrypted() {
        return mEncrypted;
    }

    /**
     * 解出第 index 页的原始图片字节（jpg/png/...）。每页最多几 MB，直接整页读进内存。
     *
     * @throws ComicException 条目读不出来（损坏、加密）
     */
    public byte[] pageBytes(int index) throws ComicException {
        if (index < 0 || index >= mPages.size()) {
            throw new ComicException("页码越界：" + index);
        }
        Page page = mPages.get(index);
        try {
            if (mIsRar) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(
                        (int) Math.min(Integer.MAX_VALUE, Math.max(1024, page.rarHeader.getFullUnpackSize())));
                mRar.extractFile(page.rarHeader, out);
                return out.toByteArray();
            }
            ZipEntry entry = page.zipEntry;
            try (InputStream in = mZip.getInputStream(entry)) {
                return readAll(in, entry.getSize());
            }
        } catch (Exception | OutOfMemoryError e) {
            throw new ComicException(describe(e));
        }
    }

    @Override
    public void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        if (mZip != null) {
            try {
                mZip.close();
            } catch (IOException ignored) {
                // 关不上不影响
            }
            mZip = null;
        }
        if (mRar != null) {
            try {
                mRar.close();
            } catch (IOException ignored) {
                // 关不上不影响
            }
            mRar = null;
        }
    }

    // ---------- ZIP (CBZ) ----------

    private void openZip() throws IOException {
        mZip = new ZipFile(mFile);
        List<Page> pages = new ArrayList<>();
        Enumeration<? extends ZipEntry> entries = mZip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            if (!isImageEntry(name)) {
                continue;
            }
            pages.add(new Page(name, entry, null));
        }
        sortPages(pages);
        mPages.addAll(pages);
    }

    // ---------- RAR (CBR) ----------

    private void openRar() throws Exception {
        // 字典大小给个上限：手机内存有限，4 GiB 默认值太危险；正常漫画包字典远小于 256 MB
        ArchiveOptions options = ArchiveOptions.builder()
                .maxDictionarySize(256L * 1024 * 1024)
                .build();
        mRar = new Archive(mFile, options);
        mEncrypted = mRar.isEncrypted();
        List<FileHeader> headers = mRar.getFileHeaders();
        List<Page> pages = new ArrayList<>();
        for (FileHeader header : headers) {
            if (header.isDirectory()) {
                continue;
            }
            String name = header.getFileName();
            if (name == null) {
                continue;
            }
            // RAR 里路径分隔符可能是反斜杠，统一成正斜杠再判断
            name = name.replace('\\', '/');
            if (!isImageEntry(name)) {
                continue;
            }
            if (header.isEncrypted()) {
                mEncrypted = true;
            }
            pages.add(new Page(name, null, header));
        }
        sortPages(pages);
        mPages.addAll(pages);
    }

    // ---------- 公共 ----------

    /** 条目名是否是「要算作一页的图片」：跳过 __MACOSX、隐藏文件、非图片扩展名 */
    static boolean isImageEntry(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        String norm = name.replace('\\', '/');
        if (norm.startsWith("__MACOSX/") || norm.contains("/__MACOSX/")) {
            return false;
        }
        // 隐藏文件（.DS_Store、._xxx.jpg 这类 AppleDouble 资源文件）
        int slash = norm.lastIndexOf('/');
        String base = slash >= 0 ? norm.substring(slash + 1) : norm;
        if (base.isEmpty() || base.charAt(0) == '.') {
            return false;
        }
        String ext = extOf(base);
        for (String allowed : IMAGE_EXTS) {
            if (allowed.equals(ext)) {
                return true;
            }
        }
        return false;
    }

    /** 小写扩展名（不含点）；没有扩展名返回空串 */
    static String extOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 判断是不是 RAR：扩展名 .cbr 或文件头是 Rar! 魔数 */
    static boolean isRarFile(File file) {
        String ext = extOf(file.getName());
        if ("cbr".equals(ext) || "rar".equals(ext)) {
            return true;
        }
        if ("cbz".equals(ext) || "zip".equals(ext)) {
            return false;
        }
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] head = new byte[7];
            int n = 0;
            while (n < head.length) {
                int r = in.read(head, n, head.length - n);
                if (r < 0) {
                    break;
                }
                n += r;
            }
            return n >= 7 && head[0] == 'R' && head[1] == 'a' && head[2] == 'r'
                    && head[3] == '!' && head[4] == 0x1A && head[5] == 0x07;
        } catch (IOException e) {
            return false;
        }
    }

    /** 自然排序：路径段里数字按数值比（2 < 10），其余按不区分大小写的字典序 */
    static void sortPages(List<Page> pages) {
        Collections.sort(pages, (a, b) -> compareNatural(a.name, b.name));
    }

    /**
     * 自然序比较：把字符串切成「数字段 / 非数字段」交替比。
     * 数字段去掉前导零后先比位数再比字面，非数字段按不区分大小写的字典序，最后用原串兜底保证稳定。
     */
    static int compareNatural(String a, String b) {
        int i = 0;
        int j = 0;
        int na = a.length();
        int nb = b.length();
        while (i < na && j < nb) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (isDigit(ca) && isDigit(cb)) {
                int si = i;
                int sj = j;
                while (i < na && isDigit(a.charAt(i))) {
                    i++;
                }
                while (j < nb && isDigit(b.charAt(j))) {
                    j++;
                }
                String da = trimZeros(a.substring(si, i));
                String db = trimZeros(b.substring(sj, j));
                if (da.length() != db.length()) {
                    return da.length() < db.length() ? -1 : 1;
                }
                int cmp = da.compareTo(db);
                if (cmp != 0) {
                    return cmp;
                }
            } else {
                if (ca != cb) {
                    char la = Character.toLowerCase(ca);
                    char lb = Character.toLowerCase(cb);
                    if (la != lb) {
                        return la < lb ? -1 : 1;
                    }
                }
                i++;
                j++;
            }
        }
        if (i < na) {
            return 1;
        }
        if (j < nb) {
            return -1;
        }
        return a.compareTo(b);
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static String trimZeros(String digits) {
        int k = 0;
        while (k < digits.length() - 1 && digits.charAt(k) == '0') {
            k++;
        }
        return digits.substring(k);
    }

    private static byte[] readAll(InputStream in, long hint) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(
                (int) Math.min(Integer.MAX_VALUE, Math.max(1024, hint)));
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String describe(Throwable e) {
        String msg = e.getMessage();
        if (msg != null && !msg.isEmpty()) {
            return msg;
        }
        return e.getClass().getSimpleName();
    }
}

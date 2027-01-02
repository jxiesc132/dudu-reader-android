package com.dudu.reader.service;

import com.dudu.reader.util.FileIo;
import com.dudu.reader.util.Json;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 书架服务：书籍元数据、阅读进度、正文文件、手动注音覆盖。
 * 元数据存 books.json，进度存 progress_&lt;id&gt;.json，正文存 files/&lt;id&gt;.txt，
 * 手动注音存 manual_&lt;id&gt;.json。定位用「章节 index + 章内字符偏移」，换字号不丢位置。
 */
public class BookService {

    /** 一本书的元数据 */
    public static class Book {
        public String mId;
        public String mTitle;
        public String mFileName;
        public String mTextPath;
        public String mEncoding = "utf-8";
        public long mFileSize;
        public long mAddedAt;
        public long mLastReadAt;
        public boolean mIsPinned;
        public long mPinnedAt;
        public long mTotalChars;
        public String mProgressText = "未读";
        public int mChapterCount;
        /** 用户给书分的类，空串表示未分类 */
        public String mCategory = "";
        /** PDF 页数（0 表示不是 PDF 或还没解析） */
        public int mPageCount;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", mId);
            map.put("title", mTitle);
            map.put("fileName", mFileName);
            map.put("textPath", mTextPath);
            map.put("encoding", mEncoding);
            map.put("fileSize", mFileSize);
            map.put("addedAt", mAddedAt);
            map.put("lastReadAt", mLastReadAt);
            map.put("pinned", mIsPinned);
            map.put("pinnedAt", mPinnedAt);
            map.put("totalChars", mTotalChars);
            map.put("progressText", mProgressText);
            map.put("chapterCount", mChapterCount);
            map.put("category", mCategory == null ? "" : mCategory);
            map.put("pageCount", mPageCount);
            return map;
        }

        public static Book fromMap(Map<String, Object> map) {
            Book book = new Book();
            book.mId = Json.str(map.get("id"));
            book.mTitle = Json.str(map.get("title"));
            book.mFileName = Json.str(map.get("fileName"));
            book.mTextPath = Json.str(map.get("textPath"));
            String enc = Json.str(map.get("encoding"));
            if (!enc.isEmpty()) {
                book.mEncoding = enc;
            }
            book.mFileSize = Json.num(map.get("fileSize"));
            book.mAddedAt = Json.num(map.get("addedAt"));
            book.mLastReadAt = Json.num(map.get("lastReadAt"));
            book.mIsPinned = Json.bool(map.get("pinned"));
            book.mPinnedAt = Json.num(map.get("pinnedAt"));
            book.mTotalChars = Json.num(map.get("totalChars"));
            String progressText = Json.str(map.get("progressText"));
            if (!progressText.isEmpty()) {
                book.mProgressText = progressText;
            }
            book.mChapterCount = (int) Json.num(map.get("chapterCount"));
            book.mCategory = Json.str(map.get("category"));
            book.mPageCount = (int) Json.num(map.get("pageCount"));
            return book;
        }
    }

    /** 阅读进度：章节下标 + 章内字符偏移 */
    public static class Progress {
        public int mChapterIndex;
        public int mCharOffset;
        public double mPercent;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("chapterIndex", mChapterIndex);
            map.put("charOffset", mCharOffset);
            map.put("percent", mPercent);
            return map;
        }

        public static Progress fromMap(Map<String, Object> map) {
            Progress progress = new Progress();
            progress.mChapterIndex = (int) Json.num(map.get("chapterIndex"));
            progress.mCharOffset = (int) Json.num(map.get("charOffset"));
            progress.mPercent = Json.dbl(map.get("percent"));
            return progress;
        }
    }

    /** 合法时间戳下限：小于它的只可能是旧版 Json 把大数写成科学计数法后截断的坏值 */
    private static final long MIN_VALID_TIME = 1000000000000L;
    /** 合法时间戳上限：超过它的只可能是旧版解析把指数重复拼出来的天文数字 */
    private static final long MAX_VALID_TIME = 4000000000000L;
    /** 旧版 Json 截断大数时残留的键名：时间戳的 E12 与文件体积的 E7 */
    private static final String KEY_BAD_E12 = "E12,";
    private static final String KEY_BAD_E7 = "E7,";
    /** totalChars 被吃掉后残留的键名（原键名被截成 lChars） */
    private static final String KEY_BAD_LCHARS = "lChars";
    /** 合法的进度百分比上限，超过说明是坏值 */
    private static final double MAX_PERCENT = 100.0;

    private final File mRoot;
    private final File mBooksFile;
    /** 书目缓存：书多时每次翻页都重读重解析 books.json 太慢（1000 本 26ms/次），
     *  缓存后内存里直接取；外部改了文件（别的实例、测试）时按 mtime+size 自动失效 */
    private List<Map<String, Object>> mCachedBooks;
    private long mCachedMtime;
    private long mCachedSize = -1;
    /** 上次 saveProgress 写 books.json 的时间，用于节流：翻页时不每次都整表重写 */
    private long mLastBooksWriteAt;
    /** 内存里有没落盘的改动（saveProgress 节流期间） */
    private boolean mBooksDirty;
    /** saveProgress 里 books.json 的节流间隔：翻页再快也不必每页重写整张表 */
    private static final long PROGRESS_WRITE_INTERVAL_MS = 1000L;

    public BookService(String rootDir) {
        mRoot = new File(rootDir);
        mBooksFile = new File(mRoot, "books.json");
    }

    public File filesDir() {
        return new File(mRoot, "files");
    }

    /** 书籍数据根目录 */
    public File rootDir() {
        return mRoot;
    }

    private List<Map<String, Object>> readBooks() {
        if (mCachedBooks != null) {
            long mtime = mBooksFile.isFile() ? mBooksFile.lastModified() : 0;
            long size = mBooksFile.isFile() ? mBooksFile.length() : -1;
            if (mtime == mCachedMtime && size == mCachedSize) {
                return mCachedBooks;
            }
            // 磁盘被别的实例改过：以磁盘为准，未落盘的内存改动作废
            mBooksDirty = false;
        }
        List<Map<String, Object>> books = readBooksRaw();
        if (healBooks(books)) {
            writeBooks(books);
            return books;
        }
        mCachedBooks = books;
        mCachedMtime = mBooksFile.isFile() ? mBooksFile.lastModified() : 0;
        mCachedSize = mBooksFile.isFile() ? mBooksFile.length() : -1;
        return books;
    }

    private List<Map<String, Object>> readBooksRaw() {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            if (!mBooksFile.isFile()) {
                return out;
            }
            Object parsed = Json.parse(FileIo.readText(mBooksFile));
            for (Object item : Json.asList(parsed)) {
                out.add(Json.asMap(item));
            }
        } catch (IOException ignored) {
            // 元数据损坏时按空书架处理，正文文件仍保留
        }
        return out;
    }

    /** 逐条修复书目，返回是否有改动 */
    private boolean healBooks(List<Map<String, Object>> books) {
        boolean changed = false;
        for (Map<String, Object> map : books) {
            changed |= healBook(map);
        }
        return changed;
    }

    /**
     * 修一条书目：旧版 Json 把大数写成科学计数法（1.797486718458E12），
     * 再读回来时在 E 处截断，books.json 里留下 E12, / E7, / lChars 这些残键，
     * totalChars 被吃掉后进度百分比就会一直是 0 或乱跳。
     * 能还原的按尾数乘回去，还原不了的从正文长度与文件时间补。
     */
    private boolean healBook(Map<String, Object> map) {
        boolean hadE12 = map.containsKey(KEY_BAD_E12);
        boolean hadE7 = map.containsKey(KEY_BAD_E7);
        boolean hadLChars = map.containsKey(KEY_BAD_LCHARS);
        long lChars = Json.num(map.get(KEY_BAD_LCHARS));
        boolean changed = hadE12 || hadE7 || hadLChars;
        map.remove(KEY_BAD_E12);
        map.remove(KEY_BAD_E7);
        map.remove(KEY_BAD_LCHARS);
        String id = Json.str(map.get("id"));
        long total = Json.num(map.get("totalChars"));
        if (changed || total <= 0) {
            long textLen = textLengthOf(id);
            long fixed = textLen > 0 ? textLen : lChars;
            if (fixed > 0 && fixed != total) {
                map.put("totalChars", fixed);
                changed = true;
            }
        }
        double added = Json.dbl(map.get("addedAt"));
        if (added < MIN_VALID_TIME || added > MAX_VALID_TIME) {
            long restored = timeFromId(id);
            if (restored <= 0) {
                restored = restoreTime(added);
            }
            map.put("addedAt", restored > 0 ? restored : fileTimeOf(id));
            changed = true;
        }
        double lastRead = Json.dbl(map.get("lastReadAt"));
        if (lastRead > 0 && (lastRead < MIN_VALID_TIME || lastRead > MAX_VALID_TIME)) {
            long restored = restoreTime(lastRead);
            if (restored <= 0) {
                restored = progressTimeOf(id);
            }
            map.put("lastReadAt", restored);
            changed = true;
        }
        if (hadE7) {
            double size = Json.dbl(map.get("fileSize"));
            if (size > 0 && size < 1000000) {
                map.put("fileSize", Math.round(size * 1e7));
                changed = true;
            }
        }
        if (changed) {
            String text = recalcProgressText(id);
            if (text != null) {
                map.put("progressText", text);
            }
        }
        return changed;
    }

    /** 从科学计数法被截断的尾数乘回 1e12 还原成毫秒时间戳，还原不了返回 0 */
    private static long restoreTime(double value) {
        if (value > 0 && value < MIN_VALID_TIME) {
            return Math.round(value * 1e12);
        }
        return 0;
    }

    /** 从书籍 id（bk_<毫秒>_<随机>）里取导入时间，id 里带的毫秒数最接近真实值 */
    private static long timeFromId(String id) {
        if (id == null || !id.startsWith("bk_")) {
            return 0;
        }
        int end = id.indexOf('_', 3);
        if (end < 0) {
            return 0;
        }
        try {
            long value = Long.parseLong(id.substring(3, end));
            return value >= MIN_VALID_TIME ? value : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /** 进度文件的修改时间，用来兜底被写坏的 lastReadAt */
    private long progressTimeOf(String bookId) {
        File file = new File(mRoot, "progress_" + bookId + ".json");
        if (file.exists()) {
            return file.lastModified();
        }
        // 取不到时间就按 0 处理
        return 0;
    }

    /** 正文的字符数，读不到返回 0 */
    private long textLengthOf(String bookId) {
        File file = new File(filesDir(), bookId + ".txt");
        try {
            if (!file.isFile()) {
                return 0;
            }
            return FileIo.readText(file).length();
        } catch (IOException ignored) {
            return 0;
        }
    }

    /** 正文文件的修改时间，兜底当导入时间；拿不到返回当前时间 */
    private long fileTimeOf(String bookId) {
        File file = new File(filesDir(), bookId + ".txt");
        if (file.exists()) {
            return file.lastModified();
        }
        // 取不到时间就按当前时间算
        return System.currentTimeMillis();
    }

    /**
     * 按正文与进度位置重算进度文案，顺手把进度文件里的 percent 改对。
     * 进度还在最开头或没有进度文件（没读过）时返回 null，保留原来的「未读」。
     * percent 本身还有效（大于 0）时直接用，不必解析全文，省得书架刷新变慢。
     */
    private String recalcProgressText(String bookId) {
        File progressFile = new File(mRoot, "progress_" + bookId + ".json");
        if (!progressFile.exists()) {
            return null;
        }
        Progress progress = getProgress(bookId);
        if (progress.mChapterIndex <= 0 && progress.mCharOffset <= 0) {
            return null;
        }
        if (progress.mPercent > 0 && progress.mPercent <= MAX_PERCENT) {
            return String.format(Locale.ROOT, "%.1f%%", progress.mPercent);
        }
        String text = readBookText(bookId);
        if (text.isEmpty()) {
            return null;
        }
        List<Chapter> chapters = readChapters(bookId);
        if (chapters.isEmpty()) {
            chapters = TextParser.parse(text);
        }
        if (chapters.isEmpty()) {
            return null;
        }
        int index = Math.min(Math.max(0, progress.mChapterIndex), chapters.size() - 1);
        Chapter chapter = chapters.get(index);
        int offset = Math.min(Math.max(0, progress.mCharOffset), chapter.mCharEnd - chapter.mCharStart);
        double percent = (double) (chapter.mCharStart + offset) / text.length() * 100;
        progress.mPercent = percent;
        try {
            FileIo.writeText(progressFile, Json.stringify(progress.toMap()));
        } catch (IOException ignored) {
            // 进度文件写不进去不影响书架，下次翻页会再写
        }
        return String.format(Locale.ROOT, "%.1f%%", percent);
    }

    private void writeBooks(List<Map<String, Object>> books) {
        try {
            FileIo.ensureDir(mRoot);
            FileIo.writeText(mBooksFile, Json.stringify(books));
            mCachedBooks = books;
            mCachedMtime = mBooksFile.lastModified();
            mCachedSize = mBooksFile.length();
            mBooksDirty = false;
            mLastBooksWriteAt = System.currentTimeMillis();
        } catch (IOException e) {
            throw new IllegalStateException("书架写入失败", e);
        }
    }

    public synchronized List<Book> getBooks() {
        List<Book> out = new ArrayList<>();
        for (Map<String, Object> map : readBooks()) {
            out.add(Book.fromMap(map));
        }
        return out;
    }

    /**
     * 置顶的排最前（新置顶的更靠前），其余按「最近活动时间」排：取读过时间与导入时间里更晚的那个，
     * 这样刚导入还没读的书（lastReadAt 为 0）也能排到最前；相同时再按导入时间倒序。
     */
    public synchronized List<Book> sortByRecent() {
        List<Book> books = getBooks();
        books.sort((a, b) -> {
            if (a.mIsPinned != b.mIsPinned) {
                return a.mIsPinned ? -1 : 1;
            }
            if (a.mIsPinned) {
                if (a.mPinnedAt != b.mPinnedAt) {
                    return Long.compare(b.mPinnedAt, a.mPinnedAt);
                }
                return Long.compare(b.mAddedAt, a.mAddedAt);
            }
            long activeA = Math.max(a.mLastReadAt, a.mAddedAt);
            long activeB = Math.max(b.mLastReadAt, b.mAddedAt);
            if (activeA != activeB) {
                return Long.compare(activeB, activeA);
            }
            return Long.compare(b.mAddedAt, a.mAddedAt);
        });
        return books;
    }

    /** 置顶 / 取消置顶；置顶时记下置顶时间，新置顶的排在前面 */
    public void setPinned(String bookId, boolean isPinned) {
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("pinned", isPinned);
        patch.put("pinnedAt", isPinned ? System.currentTimeMillis() : 0L);
        updateBook(bookId, patch);
    }

    public synchronized Book getBook(String id) {
        for (Book book : getBooks()) {
            if (book.mId.equals(id)) {
                return book;
            }
        }
        return null;
    }

    public synchronized Book addBook(Book book) {
        if (book.mId == null || book.mId.isEmpty()) {
            book.mId = newId();
        }
        if (book.mAddedAt == 0) {
            book.mAddedAt = System.currentTimeMillis();
        }
        List<Map<String, Object>> books = readBooks();
        books.add(0, book.toMap());
        writeBooks(books);
        return book;
    }

    /**
     * 生成书籍 id。
     * 正文文件按 id 命名，导入时必须先取 id 再落盘，不能等 addBook 里才补，
     * 否则文件会写成 null.txt，之后按 id 读不到正文。
     */
    public static String newId() {
        return "bk_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
    }

    public synchronized void updateBook(String id, Map<String, Object> patch) {
        List<Map<String, Object>> books = readBooks();
        for (Map<String, Object> map : books) {
            if (id.equals(Json.str(map.get("id")))) {
                map.putAll(patch);
                break;
            }
        }
        writeBooks(books);
    }

    public synchronized void removeBook(String id) {
        List<Map<String, Object>> books = readBooks();
        List<Map<String, Object>> next = new ArrayList<>();
        for (Map<String, Object> map : books) {
            if (!id.equals(Json.str(map.get("id")))) {
                next.add(map);
            }
        }
        writeBooks(next);
        deleteQuietly(new File(mRoot, "progress_" + id + ".json"));
        deleteQuietly(new File(mRoot, "manual_" + id + ".json"));
        deleteQuietly(new File(mRoot, "typo_" + id + ".json"));
        deleteQuietly(new File(mRoot, "bookmark_" + id + ".json"));
        deleteQuietly(new File(mRoot, "chapters_" + id + ".json"));
        deleteQuietly(new File(filesDir(), id + ".txt"));
        deleteQuietly(new File(filesDir(), id + ".pdf"));
        deleteQuietly(new File(filesDir(), id + ".pdf.tmp"));
        deleteQuietly(new File(filesDir(), id + ".comic"));
        deleteQuietly(new File(filesDir(), id + ".comic.tmp"));
        deleteQuietly(new File(filesDir(), id + ".djvu"));
        deleteQuietly(new File(filesDir(), id + ".djvu.tmp"));
    }

    private static void deleteQuietly(File file) {
        if (file.exists() && !file.delete()) {
            // 删除失败不影响书架列表，残留文件由下次清理处理
        }
    }

    /** 按名字（去扩展名、空白、书名号、小写）加体积查重 */
    public Book findDuplicate(String fileName, long size) {
        String name = baseName(fileName);
        if (name.isEmpty()) {
            return null;
        }
        for (Book book : getBooks()) {
            String existName = baseName(book.mFileName.isEmpty() ? book.mTitle : book.mFileName);
            if (!existName.equals(name)) {
                continue;
            }
            if (size > 0 && book.mFileSize != size) {
                continue;
            }
            return book;
        }
        return null;
    }

    public static String baseName(String name) {
        if (name == null) {
            return "";
        }
        return name.replaceAll("\\.[a-zA-Z0-9]+$", "")
                .replaceAll("[《》〈〉\\s\\u3000]+", "")
                .toLowerCase(Locale.ROOT);
    }

    public Progress getProgress(String bookId) {
        File file = new File(mRoot, "progress_" + bookId + ".json");
        try {
            if (!file.isFile()) {
                return new Progress();
            }
            return Progress.fromMap(Json.asMap(Json.parse(FileIo.readText(file))));
        } catch (IOException ignored) {
            return new Progress();
        }
    }

    public synchronized void saveProgress(String bookId, Progress progress) {
        try {
            FileIo.ensureDir(mRoot);
            FileIo.writeText(new File(mRoot, "progress_" + bookId + ".json"),
                    Json.stringify(progress.toMap()));
        } catch (IOException e) {
            throw new IllegalStateException("进度写入失败", e);
        }
        long now = System.currentTimeMillis();
        String text = String.format(Locale.ROOT, "%.1f%%", progress.mPercent);
        List<Map<String, Object>> books = readBooks();
        boolean found = false;
        for (Map<String, Object> map : books) {
            if (bookId.equals(Json.str(map.get("id")))) {
                map.put("lastReadAt", now);
                map.put("progressText", text);
                found = true;
                break;
            }
        }
        if (!found) {
            return;
        }
        mBooksDirty = true;
        // 翻页很快，不必每页都整表重写 books.json：1 秒内只落一次盘，
        // 内存里的 lastReadAt / progressText 已经是最新的，书架排序和文案照常生效
        if (now - mLastBooksWriteAt >= PROGRESS_WRITE_INTERVAL_MS) {
            writeBooks(books);
        }
    }

    /** 把节流期间攒下的书目改动落盘；阅读页 onPause 等离开时机调用 */
    public synchronized void flushBooks() {
        if (!mBooksDirty || mCachedBooks == null) {
            return;
        }
        writeBooks(mCachedBooks);
    }

    /** 分类名最长字数 */
    public static final int MAX_CATEGORY_LEN = 20;

    /** 分类名归一化：全角空格转半角、去首尾空白、截到最长字数 */
    public static String normalizeCategory(String category) {
        if (category == null) {
            return "";
        }
        String value = category.replace('\u3000', ' ').trim();
        if (value.length() > MAX_CATEGORY_LEN) {
            value = value.substring(0, MAX_CATEGORY_LEN).trim();
        }
        return value;
    }

    /** 给书设置分类；空串表示清掉分类（回到未分类） */
    public synchronized void setCategory(String bookId, String category) {
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("category", normalizeCategory(category));
        updateBook(bookId, patch);
    }

    /** 书架上出现过的全部分类（不含未分类），按名字排序 */
    public synchronized List<String> getCategories() {
        return categoriesOf(getBooks());
    }

    /** 从书目列表里取出全部分类名（去重、排序），不碰磁盘 */
    public static List<String> categoriesOf(List<Book> books) {
        List<String> out = new ArrayList<>();
        if (books == null) {
            return out;
        }
        for (Book book : books) {
            String category = normalizeCategory(book.mCategory);
            if (!category.isEmpty() && !out.contains(category)) {
                out.add(category);
            }
        }
        final Collator collator = Collator.getInstance(Locale.CHINA);
        out.sort(collator::compare);
        return out;
    }

    /**
     * 按分类 + 关键词筛选书架（纯内存过滤，不碰磁盘）。
     * category 为 null 表示全部分类，空串表示只看未分类，其余按分类名精确匹配；
     * keyword 按书名不区分大小写包含匹配，空串不过滤。
     */
    public static List<Book> filterBooks(List<Book> books, String category, String keyword) {
        String key = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<Book> out = new ArrayList<>();
        if (books == null) {
            return out;
        }
        for (Book book : books) {
            if (category != null) {
                String bookCategory = normalizeCategory(book.mCategory);
                if (!bookCategory.equals(category)) {
                    continue;
                }
            }
            if (!key.isEmpty()) {
                String title = book.mTitle == null ? "" : book.mTitle.toLowerCase(Locale.ROOT);
                if (!title.contains(key)) {
                    continue;
                }
            }
            out.add(book);
        }
        return out;
    }

    /** 保存正文到 app 私有目录，返回路径 */
    public String saveBookFile(String bookId, byte[] bytes) {
        try {
            FileIo.ensureDir(filesDir());
            File file = new File(filesDir(), bookId + ".txt");
            FileIo.writeBytes(file, bytes);
            return file.getAbsolutePath();
        } catch (IOException e) {
            throw new IllegalStateException("正文写入失败", e);
        }
    }

    /** PDF 原文件在私有目录里的路径：files/&lt;id&gt;.pdf（按 id 存，扩展名固定 .pdf） */
    public File pdfFileOf(String bookId) {
        return new File(filesDir(), bookId + ".pdf");
    }

    /** 把导入的 PDF 原文件拷进私有目录（流式，不整本进内存），返回落盘后的文件；失败抛 IOException */
    public File savePdf(String bookId, File source) throws IOException {
        FileIo.ensureDir(filesDir());
        File dst = pdfFileOf(bookId);
        File tmp = new File(filesDir(), bookId + ".pdf.tmp");
        try (java.io.InputStream in = new java.io.FileInputStream(source);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        if (dst.exists() && !dst.delete()) {
            // 旧文件删不掉时直接覆盖写也行，下面 renameTo 失败再兜底
        }
        if (!tmp.renameTo(dst)) {
            // 个别文件系统 rename 不能覆盖：先删目标再试
            if (dst.exists()) {
                dst.delete();
            }
            if (!tmp.renameTo(dst)) {
                throw new IOException("PDF 落盘失败");
            }
        }
        return dst;
    }

    /** 是否已保存过该书的 PDF 原文件 */
    public boolean hasPdf(String bookId) {
        return pdfFileOf(bookId).isFile();
    }

    /** 漫画（CBZ/CBR）原文件在私有目录里的路径：files/&lt;id&gt;.comic（按 id 存，扩展名固定 .comic） */
    public File comicFileOf(String bookId) {
        return new File(filesDir(), bookId + ".comic");
    }

    /** 把导入的漫画压缩包拷进私有目录（流式，不整本进内存），返回落盘后的文件；失败抛 IOException */
    public File saveComic(String bookId, File source) throws IOException {
        FileIo.ensureDir(filesDir());
        File dst = comicFileOf(bookId);
        File tmp = new File(filesDir(), bookId + ".comic.tmp");
        try (java.io.InputStream in = new java.io.FileInputStream(source);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        if (dst.exists() && !dst.delete()) {
            // 旧文件删不掉时直接覆盖写也行，下面 renameTo 失败再兜底
        }
        if (!tmp.renameTo(dst)) {
            // 个别文件系统 rename 不能覆盖：先删目标再试
            if (dst.exists()) {
                dst.delete();
            }
            if (!tmp.renameTo(dst)) {
                throw new IOException("漫画文件落盘失败");
            }
        }
        return dst;
    }

    /** 是否已保存过该书的漫画原文件 */
    public boolean hasComic(String bookId) {
        return comicFileOf(bookId).isFile();
    }

    /** DjVu 原文件在私有目录里的路径：files/&lt;id&gt;.djvu（按 id 存，扩展名固定 .djvu） */
    public File djvuFileOf(String bookId) {
        return new File(filesDir(), bookId + ".djvu");
    }

    /** 把导入的 DjVu 文件拷进私有目录（流式，不整本进内存），返回落盘后的文件；失败抛 IOException */
    public File saveDjvu(String bookId, File source) throws IOException {
        FileIo.ensureDir(filesDir());
        File dst = djvuFileOf(bookId);
        File tmp = new File(filesDir(), bookId + ".djvu.tmp");
        try (java.io.InputStream in = new java.io.FileInputStream(source);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        if (dst.exists() && !dst.delete()) {
            // 旧文件删不掉时直接覆盖写也行，下面 renameTo 失败再兜底
        }
        if (!tmp.renameTo(dst)) {
            // 个别文件系统 rename 不能覆盖：先删目标再试
            if (dst.exists()) {
                dst.delete();
            }
            if (!tmp.renameTo(dst)) {
                throw new IOException("DjVu 文件落盘失败");
            }
        }
        return dst;
    }

    /** 是否已保存过该书的 DjVu 原文件 */
    public boolean hasDjvu(String bookId) {
        return djvuFileOf(bookId).isFile();
    }

    /** 按 UTF-8 流式保存正文到 app 私有目录，返回路径 */
    public String saveBookText(String bookId, String text) {
        try {
            FileIo.ensureDir(filesDir());
            File file = new File(filesDir(), bookId + ".txt");
            try (Writer out = new OutputStreamWriter(new FileOutputStream(file),
                    StandardCharsets.UTF_8)) {
                out.write(text);
            }
            return file.getAbsolutePath();
        } catch (IOException e) {
            throw new IllegalStateException("正文写入失败", e);
        }
    }

    public String readBookText(String bookId) {
        try {
            File file = new File(filesDir(), bookId + ".txt");
            if (!file.exists()) {
                // 旧版本导入时 id 还没生成，正文被写成 null.txt；这里兜底迁移一次
                File legacy = new File(filesDir(), "null.txt");
                if (!legacy.exists() || !legacy.renameTo(file)) {
                    return "";
                }
            }
            String text = FileIo.readText(file);
            String repaired = TextDecoder.repair(text);
            if (!repaired.equals(text)) {
                FileIo.writeText(file, repaired);
                return repaired;
            }
            return text;
        } catch (IOException ignored) {
            return "";
        }
    }

    /** 保存导入时解析出的章节表，阅读页按同一口径切章 */
    public void saveChapters(String bookId, List<Chapter> chapters) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (chapters != null) {
            for (Chapter chapter : chapters) {
                if (chapter == null) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("t", chapter.mTitle);
                row.put("s", chapter.mCharStart);
                row.put("e", chapter.mCharEnd);
                rows.add(row);
            }
        }
        try {
            FileIo.ensureDir(mRoot);
            FileIo.writeText(new File(mRoot, "chapters_" + bookId + ".json"),
                    Json.stringify(rows));
        } catch (IOException e) {
            throw new IllegalStateException("章节表写入失败", e);
        }
    }

    /** 读导入时保存的章节表，没有或损坏返回空表 */
    public List<Chapter> readChapters(String bookId) {
        List<Chapter> out = new ArrayList<>();
        File file = new File(mRoot, "chapters_" + bookId + ".json");
        try {
            if (!file.isFile()) {
                return out;
            }
            Object parsed = Json.parse(FileIo.readText(file));
            for (Object item : Json.asList(parsed)) {
                Map<String, Object> row = Json.asMap(item);
                String title = Json.str(row.get("t"));
                int start = (int) Json.num(row.get("s"));
                int end = (int) Json.num(row.get("e"));
                if (title.isEmpty() || start < 0 || end <= start) {
                    continue;
                }
                out.add(new Chapter(title, start, end));
            }
        } catch (IOException ignored) {
            // 章节表损坏时按没有处理，阅读页会退回重新解析
        }
        return out;
    }

    /** 按章节迁移器换算进度、手动注音与错别字修订里的章节下标 */
    public void remapPositions(String bookId, ChapterRemap remap) {
        if (remap == null) {
            return;
        }
        File progressFile = new File(mRoot, "progress_" + bookId + ".json");
        try {
            if (progressFile.exists()) {
                Progress progress = getProgress(bookId);
                int[] pos = remap.map(progress.mChapterIndex, progress.mCharOffset);
                if (pos != null) {
                    progress.mChapterIndex = pos[0];
                    progress.mCharOffset = pos[1];
                    FileIo.writeText(progressFile, Json.stringify(progress.toMap()));
                }
            }
        } catch (IOException ignored) {
            // 进度迁移失败不影响阅读，下次翻页会按新章表重写
        }
        remapKeyedFile(new File(mRoot, "manual_" + bookId + ".json"), remap);
        remapKeyedFile(new File(mRoot, "typo_" + bookId + ".json"), remap);
    }

    /** 把「章节下标:偏移」键的文件按迁移器换算，键重复时保留先到的一条 */
    private static void remapKeyedFile(File file, ChapterRemap remap) {
        try {
            if (!file.exists()) {
                return;
            }
            Map<String, Object> old = Json.asMap(Json.parse(FileIo.readText(file)));
            Map<String, Object> next = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : old.entrySet()) {
                String key = remap.mapKey(entry.getKey());
                if (key != null && !next.containsKey(key)) {
                    next.put(key, entry.getValue());
                }
            }
            FileIo.writeText(file, Json.stringify(next));
        } catch (IOException ignored) {
            // 迁移失败时保留原文件，下次打开书会再试
        }
    }

    /** 书籍格式：取文件名扩展名的大写形式（TXT / EPUB / DOCX / MOBI / AZW3），取不到返回空串 */
    public static String formatOf(String fileName) {
        String ext = BookParser.extOf(fileName);
        return ext.isEmpty() ? "" : ext.toUpperCase(Locale.ROOT);
    }

    /** 书架卡片副标题：章数 · 进度 · 格式 · 分类（没分类时不带分类）；PDF、漫画与 DjVu 用「N 页」代替章数 */
    public static String shelfMeta(Book book) {
        String head = isPageBook(book)
                ? (book.mPageCount > 0 ? book.mPageCount + " 页"
                        : (isPdfBook(book) ? "PDF" : formatOf(book.mFileName)))
                : book.mChapterCount + " 章";
        String meta = head + " · " + book.mProgressText;
        String format = formatOf(book.mFileName);
        if (!format.isEmpty()) {
            meta = meta + " · " + format;
        }
        String category = normalizeCategory(book.mCategory);
        return category.isEmpty() ? meta : meta + " · " + category;
    }

    /** 是否 PDF 书（按文件名扩展名判断） */
    public static boolean isPdfBook(Book book) {
        return book != null && "pdf".equals(BookParser.extOf(book.mFileName));
    }

    /** 是否漫画书（CBZ / CBR，按文件名扩展名判断） */
    public static boolean isComicBook(Book book) {
        if (book == null) {
            return false;
        }
        String ext = BookParser.extOf(book.mFileName);
        return "cbz".equals(ext) || "cbr".equals(ext);
    }

    /** 是否 DjVu 书（按文件名扩展名判断） */
    public static boolean isDjvuBook(Book book) {
        return book != null && "djvu".equals(BookParser.extOf(book.mFileName));
    }

    /** 是否「按页翻」的书：PDF、CBZ/CBR 漫画与 DjVu */
    public static boolean isPageBook(Book book) {
        return isPdfBook(book) || isComicBook(book) || isDjvuBook(book);
    }

    /**
     * 写入手动注音覆盖。键为「章节下标:章内字符偏移」，值为拼音，空串表示关闭该字注音。
     */
    public void setManualPinyin(String bookId, int chapterIndex, int charOffset, String pinyin) {
        Map<String, Object> manual = readManualPinyin(bookId);
        String key = chapterIndex + ":" + charOffset;
        if (pinyin == null || pinyin.isEmpty()) {
            manual.remove(key);
        } else {
            manual.put(key, pinyin);
        }
        try {
            FileIo.ensureDir(mRoot);
            FileIo.writeText(new File(mRoot, "manual_" + bookId + ".json"),
                    Json.stringify(manual));
        } catch (IOException e) {
            throw new IllegalStateException("注音覆盖写入失败", e);
        }
    }

    /** 读手动注音覆盖，返回「章节下标:章内字符偏移」到拼音的映射 */
    public Map<String, Object> readManualPinyin(String bookId) {
        File file = new File(mRoot, "manual_" + bookId + ".json");
        try {
            if (!file.isFile()) {
                return new LinkedHashMap<>();
            }
            return new LinkedHashMap<>(Json.asMap(Json.parse(FileIo.readText(file))));
        } catch (IOException ignored) {
            return new LinkedHashMap<>();
        }
    }

    /** 把某章的手动注音转成注音引擎用的偏移映射 */
    public Map<Integer, String> manualPinyinOf(String bookId, int chapterIndex) {
        Map<Integer, String> out = new LinkedHashMap<>();
        String prefix = chapterIndex + ":";
        for (Map.Entry<String, Object> entry : readManualPinyin(bookId).entrySet()) {
            if (!entry.getKey().startsWith(prefix)) {
                continue;
            }
            String offset = entry.getKey().substring(prefix.length());
            try {
                out.put(Integer.parseInt(offset), Json.str(entry.getValue()));
            } catch (NumberFormatException ignored) {
                // 单条键损坏时跳过
            }
        }
        return out;
    }

    /**
     * 写入错别字修订：键为「章节下标:章内字符偏移」，值为替换后的单字，空串删除该条。
     * 仅接受单字，保证等长替换，目录与进度偏移不变。
     */
    public void setTypoFix(String bookId, int chapterIndex, int charOffset, String to) {
        Map<String, Object> fixes = readTypoFixes(bookId);
        String key = chapterIndex + ":" + charOffset;
        if (to == null || to.isEmpty()) {
            fixes.remove(key);
        } else {
            if (to.length() != 1) {
                throw new IllegalArgumentException("仅支持一字换一字：" + to);
            }
            fixes.put(key, to);
        }
        try {
            FileIo.ensureDir(mRoot);
            FileIo.writeText(new File(mRoot, "typo_" + bookId + ".json"),
                    Json.stringify(fixes));
        } catch (IOException e) {
            throw new IllegalStateException("错别字修订写入失败", e);
        }
    }

    /** 读错别字修订，返回「章节下标:章内字符偏移」到替换字的映射 */
    public Map<String, Object> readTypoFixes(String bookId) {
        File file = new File(mRoot, "typo_" + bookId + ".json");
        try {
            if (!file.isFile()) {
                return new LinkedHashMap<>();
            }
            return new LinkedHashMap<>(Json.asMap(Json.parse(FileIo.readText(file))));
        } catch (IOException ignored) {
            return new LinkedHashMap<>();
        }
    }

    /** 取某章的错别字修订，返回章内字符偏移到替换字的映射 */
    public Map<Integer, String> typoFixesOf(String bookId, int chapterIndex) {
        Map<Integer, String> out = new LinkedHashMap<>();
        String prefix = chapterIndex + ":";
        for (Map.Entry<String, Object> entry : readTypoFixes(bookId).entrySet()) {
            if (!entry.getKey().startsWith(prefix)) {
                continue;
            }
            String offset = entry.getKey().substring(prefix.length());
            try {
                out.put(Integer.parseInt(offset), Json.str(entry.getValue()));
            } catch (NumberFormatException ignored) {
                // 单条键损坏时跳过
            }
        }
        return out;
    }

    /** 按章内偏移把修订字套到正文上，越界或空值跳过 */
    public static String applyTypoFixes(String text, Map<Integer, String> fixes) {
        if (text == null || text.isEmpty() || fixes == null || fixes.isEmpty()) {
            return text == null ? "" : text;
        }
        StringBuilder buf = new StringBuilder(text);
        for (Map.Entry<Integer, String> item : fixes.entrySet()) {
            int offset = item.getKey();
            String to = item.getValue();
            if (offset < 0 || offset >= buf.length() || to == null || to.length() != 1) {
                continue;
            }
            buf.setCharAt(offset, to.charAt(0));
        }
        return buf.toString();
    }
}

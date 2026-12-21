package com.dudu.reader.service;

import com.dudu.reader.util.Json;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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

    private final Path mRoot;
    private final Path mBooksFile;

    public BookService(String rootDir) {
        mRoot = Paths.get(rootDir);
        mBooksFile = mRoot.resolve("books.json");
    }

    public Path filesDir() {
        return mRoot.resolve("files");
    }

    /** 书籍数据根目录 */
    public Path rootDir() {
        return mRoot;
    }

    private List<Map<String, Object>> readBooks() {
        List<Map<String, Object>> books = readBooksRaw();
        if (healBooks(books)) {
            writeBooks(books);
        }
        return books;
    }

    private List<Map<String, Object>> readBooksRaw() {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            if (!Files.exists(mBooksFile)) {
                return out;
            }
            Object parsed = Json.parse(new String(Files.readAllBytes(mBooksFile), StandardCharsets.UTF_8));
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
        try {
            Path path = mRoot.resolve("progress_" + bookId + ".json");
            if (Files.exists(path)) {
                return Files.getLastModifiedTime(path).toMillis();
            }
        } catch (IOException ignored) {
            // 取不到时间就按 0 处理
        }
        return 0;
    }

    /** 正文的字符数，读不到返回 0 */
    private long textLengthOf(String bookId) {
        Path path = filesDir().resolve(bookId + ".txt");
        try {
            if (!Files.exists(path)) {
                return 0;
            }
            return new String(Files.readAllBytes(path), StandardCharsets.UTF_8).length();
        } catch (IOException ignored) {
            return 0;
        }
    }

    /** 正文文件的修改时间，兜底当导入时间；拿不到返回当前时间 */
    private long fileTimeOf(String bookId) {
        try {
            Path path = filesDir().resolve(bookId + ".txt");
            if (Files.exists(path)) {
                return Files.getLastModifiedTime(path).toMillis();
            }
        } catch (IOException ignored) {
            // 取不到时间就按当前时间算
        }
        return System.currentTimeMillis();
    }

    /**
     * 按正文与进度位置重算进度文案，顺手把进度文件里的 percent 改对。
     * 进度还在最开头或没有进度文件（没读过）时返回 null，保留原来的「未读」。
     * percent 本身还有效（大于 0）时直接用，不必解析全文，省得书架刷新变慢。
     */
    private String recalcProgressText(String bookId) {
        Path progressFile = mRoot.resolve("progress_" + bookId + ".json");
        if (!Files.exists(progressFile)) {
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
            Files.write(progressFile, Json.stringify(progress.toMap()).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // 进度文件写不进去不影响书架，下次翻页会再写
        }
        return String.format(Locale.ROOT, "%.1f%%", percent);
    }

    private void writeBooks(List<Map<String, Object>> books) {
        try {
            Files.createDirectories(mRoot);
            Files.write(mBooksFile, Json.stringify(books).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("书架写入失败", e);
        }
    }

    public List<Book> getBooks() {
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
    public List<Book> sortByRecent() {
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

    public Book getBook(String id) {
        for (Book book : getBooks()) {
            if (book.mId.equals(id)) {
                return book;
            }
        }
        return null;
    }

    public Book addBook(Book book) {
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

    public void updateBook(String id, Map<String, Object> patch) {
        List<Map<String, Object>> books = readBooks();
        for (Map<String, Object> map : books) {
            if (id.equals(Json.str(map.get("id")))) {
                map.putAll(patch);
                break;
            }
        }
        writeBooks(books);
    }

    public void removeBook(String id) {
        List<Map<String, Object>> books = readBooks();
        List<Map<String, Object>> next = new ArrayList<>();
        for (Map<String, Object> map : books) {
            if (!id.equals(Json.str(map.get("id")))) {
                next.add(map);
            }
        }
        writeBooks(next);
        deleteQuietly(mRoot.resolve("progress_" + id + ".json"));
        deleteQuietly(mRoot.resolve("manual_" + id + ".json"));
        deleteQuietly(mRoot.resolve("typo_" + id + ".json"));
        deleteQuietly(mRoot.resolve("bookmark_" + id + ".json"));
        deleteQuietly(mRoot.resolve("chapters_" + id + ".json"));
        deleteQuietly(filesDir().resolve(id + ".txt"));
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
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
        Path path = mRoot.resolve("progress_" + bookId + ".json");
        try {
            if (!Files.exists(path)) {
                return new Progress();
            }
            return Progress.fromMap(Json.asMap(Json.parse(
                    new String(Files.readAllBytes(path), StandardCharsets.UTF_8))));
        } catch (IOException ignored) {
            return new Progress();
        }
    }

    public void saveProgress(String bookId, Progress progress) {
        try {
            Files.createDirectories(mRoot);
            Files.write(mRoot.resolve("progress_" + bookId + ".json"),
                    Json.stringify(progress.toMap()).getBytes(StandardCharsets.UTF_8));
            Map<String, Object> patch = new LinkedHashMap<>();
            patch.put("lastReadAt", System.currentTimeMillis());
            patch.put("progressText", String.format(Locale.ROOT, "%.1f%%", progress.mPercent));
            updateBook(bookId, patch);
        } catch (IOException e) {
            throw new IllegalStateException("进度写入失败", e);
        }
    }

    /** 保存正文到 app 私有目录，返回路径 */
    public String saveBookFile(String bookId, byte[] bytes) {
        try {
            Files.createDirectories(filesDir());
            Path path = filesDir().resolve(bookId + ".txt");
            Files.write(path, bytes);
            return path.toString();
        } catch (IOException e) {
            throw new IllegalStateException("正文写入失败", e);
        }
    }

    /** 按 UTF-8 流式保存正文到 app 私有目录，返回路径 */
    public String saveBookText(String bookId, String text) {
        try {
            Files.createDirectories(filesDir());
            Path path = filesDir().resolve(bookId + ".txt");
            try (Writer out = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                out.write(text);
            }
            return path.toString();
        } catch (IOException e) {
            throw new IllegalStateException("正文写入失败", e);
        }
    }

    public String readBookText(String bookId) {
        try {
            Path path = filesDir().resolve(bookId + ".txt");
            if (!Files.exists(path)) {
                // 旧版本导入时 id 还没生成，正文被写成 null.txt；这里兜底迁移一次
                Path legacy = filesDir().resolve("null.txt");
                if (Files.exists(legacy)) {
                    Files.move(legacy, path);
                } else {
                    return "";
                }
            }
            String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            String repaired = TextDecoder.repair(text);
            if (!repaired.equals(text)) {
                Files.write(path, repaired.getBytes(StandardCharsets.UTF_8));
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
            Files.createDirectories(mRoot);
            Files.write(mRoot.resolve("chapters_" + bookId + ".json"),
                    Json.stringify(rows).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("章节表写入失败", e);
        }
    }

    /** 读导入时保存的章节表，没有或损坏返回空表 */
    public List<Chapter> readChapters(String bookId) {
        List<Chapter> out = new ArrayList<>();
        Path path = mRoot.resolve("chapters_" + bookId + ".json");
        try {
            if (!Files.exists(path)) {
                return out;
            }
            Object parsed = Json.parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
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
        Path progressFile = mRoot.resolve("progress_" + bookId + ".json");
        try {
            if (Files.exists(progressFile)) {
                Progress progress = getProgress(bookId);
                int[] pos = remap.map(progress.mChapterIndex, progress.mCharOffset);
                if (pos != null) {
                    progress.mChapterIndex = pos[0];
                    progress.mCharOffset = pos[1];
                    Files.write(progressFile, Json.stringify(progress.toMap())
                            .getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (IOException ignored) {
            // 进度迁移失败不影响阅读，下次翻页会按新章表重写
        }
        remapKeyedFile(mRoot.resolve("manual_" + bookId + ".json"), remap);
        remapKeyedFile(mRoot.resolve("typo_" + bookId + ".json"), remap);
    }

    /** 把「章节下标:偏移」键的文件按迁移器换算，键重复时保留先到的一条 */
    private static void remapKeyedFile(Path path, ChapterRemap remap) {
        try {
            if (!Files.exists(path)) {
                return;
            }
            Map<String, Object> old = Json.asMap(Json.parse(
                    new String(Files.readAllBytes(path), StandardCharsets.UTF_8)));
            Map<String, Object> next = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : old.entrySet()) {
                String key = remap.mapKey(entry.getKey());
                if (key != null && !next.containsKey(key)) {
                    next.put(key, entry.getValue());
                }
            }
            Files.write(path, Json.stringify(next).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // 迁移失败时保留原文件，下次打开书会再试
        }
    }

    /** 书籍格式：取文件名扩展名的大写形式（TXT / EPUB / DOCX / MOBI / AZW3），取不到返回空串 */
    public static String formatOf(String fileName) {
        String ext = BookParser.extOf(fileName);
        return ext.isEmpty() ? "" : ext.toUpperCase(Locale.ROOT);
    }

    /** 书架卡片副标题：章数 · 进度 · 格式 */
    public static String shelfMeta(Book book) {
        String meta = book.mChapterCount + " 章 · " + book.mProgressText;
        String format = formatOf(book.mFileName);
        return format.isEmpty() ? meta : meta + " · " + format;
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
            Files.createDirectories(mRoot);
            Files.write(mRoot.resolve("manual_" + bookId + ".json"),
                    Json.stringify(manual).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("注音覆盖写入失败", e);
        }
    }

    /** 读手动注音覆盖，返回「章节下标:章内字符偏移」到拼音的映射 */
    public Map<String, Object> readManualPinyin(String bookId) {
        Path path = mRoot.resolve("manual_" + bookId + ".json");
        try {
            if (!Files.exists(path)) {
                return new LinkedHashMap<>();
            }
            return new LinkedHashMap<>(Json.asMap(Json.parse(
                    new String(Files.readAllBytes(path), StandardCharsets.UTF_8))));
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
            Files.createDirectories(mRoot);
            Files.write(mRoot.resolve("typo_" + bookId + ".json"),
                    Json.stringify(fixes).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("错别字修订写入失败", e);
        }
    }

    /** 读错别字修订，返回「章节下标:章内字符偏移」到替换字的映射 */
    public Map<String, Object> readTypoFixes(String bookId) {
        Path path = mRoot.resolve("typo_" + bookId + ".json");
        try {
            if (!Files.exists(path)) {
                return new LinkedHashMap<>();
            }
            return new LinkedHashMap<>(Json.asMap(Json.parse(
                    new String(Files.readAllBytes(path), StandardCharsets.UTF_8))));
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

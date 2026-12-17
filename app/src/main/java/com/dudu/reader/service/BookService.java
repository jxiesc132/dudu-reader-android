package com.dudu.reader.service;

import com.dudu.reader.util.Json;

import java.io.IOException;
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

    private final Path mRoot;
    private final Path mBooksFile;

    public BookService(String rootDir) {
        mRoot = Paths.get(rootDir);
        mBooksFile = mRoot.resolve("books.json");
    }

    public Path filesDir() {
        return mRoot.resolve("files");
    }

    private List<Map<String, Object>> readBooks() {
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

    /** 最近读过的最上面，其余按导入时间倒序 */
    public List<Book> sortByRecent() {
        List<Book> books = getBooks();
        books.sort((a, b) -> {
            if (a.mLastReadAt != b.mLastReadAt) {
                return Long.compare(b.mLastReadAt, a.mLastReadAt);
            }
            return Long.compare(b.mAddedAt, a.mAddedAt);
        });
        return books;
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
        deleteQuietly(mRoot.resolve("bookmark_" + id + ".json"));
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
            return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "";
        }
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
}

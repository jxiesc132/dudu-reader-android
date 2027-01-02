package com.dudu.reader.ui;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.dudu.reader.R;
import com.dudu.reader.data.ReaderSettings;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.BookParser;
import com.dudu.reader.service.BookService;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.ChapterBuilder;
import com.dudu.reader.service.ChapterResolver;
import com.dudu.reader.service.ComicDoc;
import com.dudu.reader.service.PdfDoc;
import com.dudu.reader.service.PdfPageRenderer;
import com.dudu.reader.service.TextDecoder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 书架页：导入书籍、列出书籍、搜索书名、按分类筛选、长按菜单（置顶 / 分类 / 删除）、点书进阅读页。
 * 配色、圆角卡片与胶囊按钮跟阅读页同一套（走 ReaderSettings 当前主题）。
 *
 * @author AI-Generated
 */
public class ShelfActivity extends AppCompatActivity {

    private static final String DEFAULT_BOOK_NAME = "未知书籍.txt";
    private static final String MSG_OUT_OF_MEMORY = "文件太大，手机内存不够，没能导入";
    private static final String MSG_SYSTEM_UNSUPPORTED = "这台设备的系统版本跑不动这个文件的解析";
    private static final String TAG = "ShelfActivity";
    /** 顶栏「导入书籍」上下内边距（dp）：比「关于」稍大一点，仍低于标题四个字的字高 */
    private static final int IMPORT_BTN_PAD_V_DP = 3;
    private static final int BUF_SIZE = 8192;
    /** 关于页里的第三方组件说明 */
    private static final String ABOUT_LICENSES = "第三方组件：\n"
            + "· sherpa-onnx（Apache-2.0）\n"
            + "· ONNX Runtime（MIT）\n"
            + "· Apache Commons Compress（Apache-2.0）\n"
            + "· junrar（UnRar License）\n"
            + "· SLF4J（MIT）\n"
            + "· AndroidX / Material Components（Apache-2.0）";

    private BookService mBookService;
    private BookAdapter mAdapter;
    private TextView mEmptyHint;
    private View mRoot;
    private View mTopBar;
    private TextView mTitleLabel;
    private Button mImportBtn;
    private Button mAboutBtn;
    private EditText mSearchInput;
    private Button mSearchClear;
    private HorizontalScrollView mCategoryScroll;
    private LinearLayout mCategoryRow;
    private Theme.Palette mPalette;
    /** 应用内更新提示 */
    private UpdatePrompt mUpdatePrompt;
    /** 是否正在导入，导入期间禁用导入按钮 */
    private boolean mIsImporting = false;
    /** 上次从外部 intent 处理过的 uri，避免重复导入 */
    private String mLastOpenUri = "";
    /** 书架读写锁：导入线程与主线程刷新互斥 */
    private final Object mBookLock = new Object();
    /** 最近一次从 BookService 取回的全部书目（已按最近活动排序），筛选只在这个列表上过滤 */
    private List<BookService.Book> mAllBooks = new ArrayList<>();
    /** 当前分类筛选：null = 全部，"" = 未分类，其余为分类名 */
    private String mFilterCategory = null;
    /** 当前搜索关键词（已去空白、小写） */
    private String mKeyword = "";

    private final ActivityResultLauncher<String[]> mOpenFile =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    importBook(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 沉浸式：顶栏底色铺到状态栏下面，占位由 insets 回调补
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_shelf);
        mRoot = findViewById(R.id.shelfRoot);
        mTopBar = findViewById(R.id.topBar);
        mTitleLabel = findViewById(R.id.titleLabel);
        mEmptyHint = findViewById(R.id.emptyHint);
        mImportBtn = findViewById(R.id.importBtn);
        mAboutBtn = findViewById(R.id.aboutBtn);
        mSearchInput = findViewById(R.id.searchInput);
        mSearchClear = findViewById(R.id.searchClear);
        mCategoryScroll = findViewById(R.id.categoryScroll);
        mCategoryRow = findViewById(R.id.categoryRow);
        mBookService = new BookService(getFilesDir().getAbsolutePath());
        RecyclerView list = findViewById(R.id.bookList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setHasFixedSize(true);
        mAdapter = new BookAdapter();
        list.setAdapter(mAdapter);
        mImportBtn.setOnClickListener(v -> mOpenFile.launch(new String[]{
                "text/plain", "application/epub+zip", "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/x-mobipocket-ebook", "application/vnd.amazon.ebook",
                "application/x-fictionbook+xml", "text/html", "application/rtf", "text/rtf",
                "application/vnd.oasis.opendocument.text", "text/markdown",
                // CBZ / CBR 漫画压缩包：各家文件管理器给的 MIME 不统一，常见几种都列上
                "application/vnd.comicbook+zip", "application/vnd.comicbook-rar",
                "application/x-cbz", "application/x-cbr", "application/x-comicbook",
                // FB2 系统没注册 MIME，扫描结果是 application/octet-stream，不加这条在选择器里看不到
                "application/octet-stream", "*/*"}));
        mAboutBtn.setOnClickListener(v -> showAboutDialog());
        mSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String key = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                if (key.equals(mKeyword)) {
                    return;
                }
                mKeyword = key;
                applyFilter();
            }
        });
        mSearchClear.setOnClickListener(v -> mSearchInput.setText(""));
        mUpdatePrompt = new UpdatePrompt(this);
        refresh();
        mUpdatePrompt.checkOnStart();
        handleOpenIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpenIntent(intent);
    }

    /**
     * 从文件管理器或其他 App「用其他应用打开」进来的文件：直接走导入。
     * 系统文件选择器只认已注册的 MIME，像 .fb2 这类被识别成 application/octet-stream 的
     * 文件在选择器里根本看不到，只能靠这条入口。
     */
    private void handleOpenIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        if (!Intent.ACTION_VIEW.equals(intent.getAction())) {
            return;
        }
        Uri uri = intent.getData();
        if (uri == null) {
            return;
        }
        // 同一个 uri 只处理一次，避免 onResume 反复触发
        String last = mLastOpenUri;
        mLastOpenUri = uri.toString();
        if (mLastOpenUri.equals(last)) {
            return;
        }
        importBook(uri);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 主题可能在阅读页里换过，回到书架要跟着变
        applyTheme();
        refresh();
        mUpdatePrompt.onResume();
    }

    @Override
    protected void onDestroy() {
        mUpdatePrompt.onDestroy();
        super.onDestroy();
    }

    /** 打开一本书的阅读页：PDF 走 PDF 阅读页，CBZ/CBR 漫画走漫画阅读页，其余走文本阅读页 */
    private void openBook(BookService.Book book) {
        if (BookService.isPdfBook(book)) {
            Intent intent = new Intent(ShelfActivity.this, PdfReaderActivity.class);
            intent.putExtra("bookId", book.mId);
            startActivity(intent);
            return;
        }
        if (BookService.isComicBook(book)) {
            Intent intent = new Intent(ShelfActivity.this, ComicReaderActivity.class);
            intent.putExtra("bookId", book.mId);
            startActivity(intent);
            return;
        }
        Intent intent = new Intent(ShelfActivity.this, ReaderActivity.class);
        intent.putExtra("bookId", book.mId);
        startActivity(intent);
    }

    /** 长按书籍卡片：置顶 / 分类 / 删除 */
    private void showBookMenu(BookService.Book book) {
        boolean isPin = !book.mIsPinned;
        String[] items = {isPin ? "置顶" : "取消置顶", getString(R.string.category_menu), "删除本书"};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(book.mTitle)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        synchronized (mBookLock) {
                            mBookService.setPinned(book.mId, isPin);
                        }
                        Toast.makeText(this, isPin ? "已置顶" : "已取消置顶", Toast.LENGTH_SHORT).show();
                        refresh();
                    } else if (which == 1) {
                        showCategoryDialog(book);
                    } else {
                        confirmRemove(book);
                    }
                })
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /** 给一本书设置分类：输入新分类名，或点一下已有分类直接填入 */
    private void showCategoryDialog(BookService.Book book) {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_book_category, null);
        final EditText input = content.findViewById(R.id.categoryInput);
        final LinearLayout choices = content.findViewById(R.id.categoryChoices);
        final HorizontalScrollView choiceScroll = content.findViewById(R.id.categoryChoiceScroll);
        input.setText(book.mCategory == null ? "" : book.mCategory);
        input.setSelection(input.getText().length());
        List<String> categories = BookService.categoriesOf(mAllBooks);
        if (categories.isEmpty()) {
            choiceScroll.setVisibility(View.GONE);
        } else {
            float density = getResources().getDisplayMetrics().density;
            int gap = Math.round(8 * density);
            for (final String category : categories) {
                Button chip = new Button(this);
                chip.setText(category);
                chip.setAllCaps(false);
                PillButton.styleCompact(chip, palette(), false, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(gap);
                chip.setLayoutParams(lp);
                chip.setOnClickListener(v -> {
                    input.setText(category);
                    input.setSelection(input.getText().length());
                });
                choices.addView(chip);
            }
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("分类：" + book.mTitle)
                .setView(content)
                .setPositiveButton(R.string.category_save, (d, w) -> applyCategory(book, input.getText().toString()))
                .setNegativeButton("取消", null)
                .setNeutralButton(R.string.category_clear, (d, w) -> applyCategory(book, ""))
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /** 写入分类并刷新书架；若当前正筛在别的分类下，那本书会从列表里消失 */
    private void applyCategory(BookService.Book book, String category) {
        String next = BookService.normalizeCategory(category);
        synchronized (mBookLock) {
            mBookService.setCategory(book.mId, next);
        }
        Toast.makeText(this, next.isEmpty() ? "已清除分类" : "已分类：" + next, Toast.LENGTH_SHORT).show();
        refresh();
    }

    /** 删除书籍前二次确认 */
    private void confirmRemove(BookService.Book book) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删除《" + book.mTitle + "》？")
                .setMessage("这本书的正文、阅读进度、书签和手动注音都会一起删掉，不能恢复")
                .setPositiveButton("删除", (d, w) -> {
                    synchronized (mBookLock) {
                        mBookService.removeBook(book.mId);
                    }
                    Toast.makeText(this, "已删除：" + book.mTitle, Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /** 关于页：版本号与第三方组件 */
    private void showAboutDialog() {
        String version = "1.6.1";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // 取不到版本号时用默认值
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.about) + " · " + getString(R.string.app_name))
                .setMessage("版本 " + version + "\n\n" + ABOUT_LICENSES)
                .setPositiveButton("知道了", null)
                .setNeutralButton(R.string.update_check, (d, w) -> mUpdatePrompt.checkForUpdate(true))
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /** 当前主题配色 */
    private Theme.Palette palette() {
        return mPalette != null ? mPalette : Theme.paletteOf("paper");
    }

    /** 按当前主题刷书架：底色、顶栏、标题、卡片、导入按钮、搜索框、分类条 */
    private void applyTheme() {
        mPalette = new ReaderSettings(this).palette();
        mRoot.setBackgroundColor(mPalette.mBg);
        mTopBar.setBackgroundColor(mPalette.mBorder);
        mTitleLabel.setTextColor(mPalette.mFg);
        mEmptyHint.setTextColor(mPalette.mSub);
        // 顶栏两个小胶囊：导入书籍放「关于」前面，用紧凑样式压到标题字高以内
        PillButton.styleCompact(mImportBtn, mPalette, true, !mIsImporting, IMPORT_BTN_PAD_V_DP);
        PillButton.styleCompact(mAboutBtn, mPalette, false, true);
        mSearchInput.setTextColor(mPalette.mFg);
        mSearchInput.setHintTextColor(mPalette.mSub);
        mSearchInput.setBackgroundTintList(ColorStateList.valueOf(mPalette.mRuby));
        PillButton.styleCompact(mSearchClear, mPalette, false, true);
        UiStyle.edgeToEdge(this, mPalette);
        UiStyle.applyInsets(mRoot, mTopBar);
        renderCategoryRow();
        mAdapter.notifyDataSetChanged();
    }

    /** 从 BookService 取回全部书目（走内存缓存），再套当前筛选条件 */
    private void refresh() {
        synchronized (mBookLock) {
            mAllBooks = mBookService.sortByRecent();
        }
        // 当前筛选的分类已经不存在了（书被删 / 改了分类）就回到「全部」
        if (mFilterCategory != null && !mFilterCategory.isEmpty()
                && !BookService.categoriesOf(mAllBooks).contains(mFilterCategory)) {
            mFilterCategory = null;
        }
        renderCategoryRow();
        applyFilter();
    }

    /** 只按内存里的 mAllBooks 过滤，不读盘；书多时也只是一次线性扫描 */
    private void applyFilter() {
        List<BookService.Book> shown = BookService.filterBooks(mAllBooks, mFilterCategory, mKeyword);
        mAdapter.setBooks(shown);
        boolean isFiltering = mFilterCategory != null || !mKeyword.isEmpty();
        if (mAllBooks.isEmpty()) {
            mEmptyHint.setText(R.string.empty_shelf);
            mEmptyHint.setVisibility(View.VISIBLE);
        } else if (shown.isEmpty()) {
            mEmptyHint.setText(mFilterCategory != null && mKeyword.isEmpty()
                    ? R.string.shelf_filter_empty : R.string.shelf_search_empty);
            mEmptyHint.setVisibility(View.VISIBLE);
        } else {
            mEmptyHint.setVisibility(View.GONE);
        }
        mSearchClear.setVisibility(mKeyword.isEmpty() ? View.GONE : View.VISIBLE);
        // 筛选时把列表拉回顶部，免得停在第 50 项看不到过滤结果
        RecyclerView list = findViewById(R.id.bookList);
        if (isFiltering && list != null) {
            list.scrollToPosition(0);
        }
    }

    /** 重画分类筛选条：全部 / 未分类 / 各分类，当前选中的用强调描边胶囊（浅底深字） */
    private void renderCategoryRow() {
        if (mCategoryRow == null || mPalette == null) {
            return;
        }
        mCategoryRow.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        int gap = Math.round(8 * density);
        addCategoryChip(getString(R.string.category_all), null, gap);
        addCategoryChip(getString(R.string.category_none), "", gap);
        for (String category : BookService.categoriesOf(mAllBooks)) {
            addCategoryChip(category, category, gap);
        }
        boolean show = !mAllBooks.isEmpty();
        mCategoryScroll.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** 加一个分类筛选胶囊；category 为 null 表示「全部」 */
    private void addCategoryChip(String label, final String category, int gap) {
        Button chip = new Button(this);
        chip.setText(label);
        chip.setAllCaps(false);
        boolean selected = category == null ? mFilterCategory == null : category.equals(mFilterCategory);
        PillButton.styleCompact(chip, mPalette, selected, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(gap);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> {
            mFilterCategory = category;
            renderCategoryRow();
            applyFilter();
        });
        mCategoryRow.addView(chip);
    }

    /** 后台导入：读文件、解析、落盘都在导入线程，完成后回主线程打开 */
    private void importBook(Uri uri) {
        if (mIsImporting) {
            return;
        }
        mIsImporting = true;
        mImportBtn.setEnabled(false);
        mImportBtn.setText(R.string.importing);
        new Thread(() -> runImport(uri), "shelf-import").start();
    }

    /** 导入线程主体：把所选文件拷到缓存目录再解析，成功或失败都回主线程收尾 */
    private void runImport(Uri uri) {
        File temp = null;
        try {
            String name = getDisplayName(uri);
            temp = copyToTemp(uri);
            String title = stripExtension(name);
            String ext = BookParser.extOf(name);
            if ("pdf".equals(ext)) {
                // PDF 不进文本解析：只探一次页数，原文件按 id 存进私有目录，阅读页按页解码
                BookService.Book book = importPdf(name, title, temp);
                runOnUiThread(() -> onImported(book));
                return;
            }
            if ("cbz".equals(ext) || "cbr".equals(ext)) {
                // 漫画压缩包同理：探一次图片页数，原包存进私有目录，阅读页按页解出图片
                BookService.Book book = importComic(name, title, temp);
                runOnUiThread(() -> onImported(book));
                return;
            }
            Imported imported = parseFile(name, temp);
            BookService.Book book = saveImported(name, title, temp.length(), imported);
            runOnUiThread(() -> onImported(book));
        } catch (IOException e) {
            String message = e.getMessage();
            runOnUiThread(() -> onImportFailed(message));
        } catch (RuntimeException e) {
            // 解析库抛出的各种运行时异常都兜住，否则线程静默退出、按钮一直停在「正在导入…」
            String message = e.getMessage();
            runOnUiThread(() -> onImportFailed(message));
        } catch (OutOfMemoryError e) {
            // 文件太大时解析会顶穿堆上限，兜住并提示，避免整个进程崩掉
            runOnUiThread(() -> onImportFailed(MSG_OUT_OF_MEMORY));
        } catch (LinkageError e) {
            // 旧系统上少了某个新 API（NoSuchMethodError / NoClassDefFoundError）也兜住：
            // 这是 Error 不是 RuntimeException，不接住的话整个进程直接闪退（v1.8.6 的教训）
            Log.e(TAG, "import linkage error", e);
            runOnUiThread(() -> onImportFailed(MSG_SYSTEM_UNSUPPORTED));
        } finally {
            if (temp != null && !temp.delete()) {
                temp.deleteOnExit();
            }
        }
    }

    /**
     * 导入 PDF：探一次页数，原文件按 id 存到私有目录。
     * 页数先问系统 PdfRenderer（PDFium，和阅读页画图的是同一方），失败再退回自带 PdfDoc。
     * 老的「假导入」条目（以前 PDF 被当文本解成乱码）按同名+同体积查到后原地覆盖：
     * 清掉旧的正文字符数、章节表，改成 PDF 的字段。
     */
    private BookService.Book importPdf(String name, String title, File temp) throws IOException {
        int pageCount = 0;
        PdfPageRenderer renderer = null;
        try {
            renderer = new PdfPageRenderer(temp);
            pageCount = renderer.pageCount();
        } catch (IOException | RuntimeException e) {
            pageCount = 0;
        } finally {
            if (renderer != null) {
                renderer.close();
            }
        }
        if (pageCount <= 0) {
            PdfDoc doc = null;
            try {
                doc = PdfDoc.open(temp);
                pageCount = doc.pageCount();
            } catch (PdfDoc.PdfException e) {
                throw new IllegalStateException("PDF 解析失败：" + e.getMessage());
            } finally {
                if (doc != null) {
                    doc.close();
                }
            }
        }
        if (pageCount <= 0) {
            throw new IllegalStateException("这本 PDF 里没找到页面，可能不是标准文件");
        }
        synchronized (mBookLock) {
            long size = temp.length();
            BookService.Book dup = mBookService.findDuplicate(name, size);
            BookService.Book book = dup != null ? dup : new BookService.Book();
            if (book.mId == null || book.mId.isEmpty()) {
                book.mId = BookService.newId();
            }
            book.mTitle = title;
            book.mFileName = name;
            book.mFileSize = size;
            book.mTotalChars = 0;
            book.mChapterCount = 0;
            book.mPageCount = pageCount;
            book.mTextPath = "";
            mBookService.savePdf(book.mId, temp);
            // 旧乱码条目的正文与章节表清掉，免得残留占地方
            File oldText = new File(mBookService.filesDir(), book.mId + ".txt");
            if (oldText.exists() && !oldText.delete()) {
                oldText.deleteOnExit();
            }
            File oldChapters = new File(mBookService.rootDir(), "chapters_" + book.mId + ".json");
            if (oldChapters.exists() && !oldChapters.delete()) {
                oldChapters.deleteOnExit();
            }
            if (dup != null) {
                mBookService.updateBook(book.mId, book.toMap());
            } else {
                mBookService.addBook(book);
            }
            return book;
        }
    }

    /**
     * 导入 CBZ / CBR 漫画：探一次图片页数，原压缩包按 id 存到私有目录。
     * 页数由 {@link ComicDoc} 数（zip 列条目 / rar 列文件头，不解压），
     * 打不开或没有图片页就抛错让书架提示原因。
     */
    private BookService.Book importComic(String name, String title, File temp) throws IOException {
        ComicDoc doc = null;
        int pageCount;
        try {
            doc = ComicDoc.open(temp);
            pageCount = doc.pageCount();
        } catch (ComicDoc.ComicException e) {
            String reason = e.getMessage() == null ? "文件已损坏或格式不支持" : e.getMessage();
            throw new IllegalStateException("这本 " + BookParser.extOf(name).toUpperCase(Locale.ROOT)
                    + " 漫画打不开：" + reason);
        } finally {
            if (doc != null) {
                doc.close();
            }
        }
        if (pageCount <= 0) {
            throw new IllegalStateException("这本漫画里没找到图片页，可能不是标准文件");
        }
        synchronized (mBookLock) {
            long size = temp.length();
            BookService.Book dup = mBookService.findDuplicate(name, size);
            BookService.Book book = dup != null ? dup : new BookService.Book();
            if (book.mId == null || book.mId.isEmpty()) {
                book.mId = BookService.newId();
            }
            book.mTitle = title;
            book.mFileName = name;
            book.mFileSize = size;
            book.mTotalChars = 0;
            book.mChapterCount = 0;
            book.mPageCount = pageCount;
            book.mTextPath = "";
            mBookService.saveComic(book.mId, temp);
            // 旧条目的正文与章节表清掉，免得残留占地方
            File oldText = new File(mBookService.filesDir(), book.mId + ".txt");
            if (oldText.exists() && !oldText.delete()) {
                oldText.deleteOnExit();
            }
            File oldChapters = new File(mBookService.rootDir(), "chapters_" + book.mId + ".json");
            if (oldChapters.exists() && !oldChapters.delete()) {
                oldChapters.deleteOnExit();
            }
            if (dup != null) {
                mBookService.updateBook(book.mId, book.toMap());
            } else {
                mBookService.addBook(book);
            }
            return book;
        }
    }

    /** 查重、分配 id、写正文与书目，返回落库后的书 */
    private BookService.Book saveImported(String name, String title, long size, Imported imported) {
        synchronized (mBookLock) {
            BookService.Book dup = mBookService.findDuplicate(name, size);
            BookService.Book book = dup != null ? dup : new BookService.Book();
            if (book.mId == null || book.mId.isEmpty()) {
                // 正文文件按 id 命名，必须先把 id 定下来，否则会写成 null.txt
                book.mId = BookService.newId();
            }
            book.mTitle = title;
            book.mFileName = name;
            book.mFileSize = size;
            book.mTotalChars = imported.mText.length();
            book.mTextPath = mBookService.saveBookText(book.mId, imported.mText);
            List<Chapter> chapters = ChapterResolver.onImported(mBookService, book.mId,
                    imported.mText, imported.mChapterList);
            book.mChapterCount = chapters.size();
            if (dup != null) {
                mBookService.updateBook(book.mId, book.toMap());
            } else {
                mBookService.addBook(book);
            }
            return book;
        }
    }

    /** 导入成功：恢复按钮、刷新书架并打开这本书 */
    private void onImported(BookService.Book book) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        mIsImporting = false;
        mImportBtn.setEnabled(true);
        mImportBtn.setText(R.string.import_book);
        Toast.makeText(this, "已导入：" + book.mTitle, Toast.LENGTH_SHORT).show();
        refresh();
        // 导入完直接打开阅读，和书架点进去是同一条路
        openBook(book);
    }

    /** 导入失败：恢复按钮并提示原因 */
    private void onImportFailed(String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        mIsImporting = false;
        mImportBtn.setEnabled(true);
        mImportBtn.setText(R.string.import_book);
        String reason = message == null || message.isEmpty() ? "文件读不出来" : message;
        Toast.makeText(this, "导入失败：" + reason, Toast.LENGTH_LONG).show();
    }

    /** 解析结果：全文 + 章节列表 */
    private static class Imported {
        private final String mText;
        private final List<Chapter> mChapterList;

        Imported(String text, List<Chapter> chapters) {
            mText = text;
            mChapterList = chapters;
        }
    }

    /** 把所选文件流式拷到缓存目录，返回临时文件 */
    private File copyToTemp(Uri uri) throws IOException {
        File temp = File.createTempFile("import_", ".bin", getCacheDir());
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException("无法打开所选文件");
            }
            try (FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buf = new byte[BUF_SIZE];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
            }
        } catch (IOException e) {
            if (!temp.delete()) {
                temp.deleteOnExit();
            }
            throw e;
        }
        return temp;
    }

    /** 按扩展名分派：EPUB / DOCX / ODT / MOBI / FB2 / HTML / RTF / Markdown 走 BookParser，其余按纯文本解码 */
    private Imported parseFile(String name, File file) throws IOException {
        if (BookParser.isStructuredBook(name)) {
            BookParser.Parsed parsed = BookParser.parse(file, name);
            if (parsed == null || parsed.isEmpty()) {
                throw new IllegalStateException("这本 " + BookParser.extOf(name)
                        + " 没解析出正文，可能不是标准文件");
            }
            List<Chapter> chapters = ChapterBuilder.buildForReader(parsed.mText, parsed.mHeadings);
            return new Imported(parsed.mText, chapters);
        }
        String text = decode(readFileBytes(file));
        return new Imported(text, ChapterBuilder.buildForReader(text, null));
    }

    /** 按文件大小一次分配读完整个文件 */
    private static byte[] readFileBytes(File file) throws IOException {
        long size = file.length();
        if (size <= 0 || size > Integer.MAX_VALUE) {
            throw new IOException("文件大小异常：" + size);
        }
        byte[] bytes = new byte[(int) size];
        try (FileInputStream in = new FileInputStream(file)) {
            int off = 0;
            while (off < bytes.length) {
                int n = in.read(bytes, off, bytes.length - off);
                if (n < 0) {
                    break;
                }
                off += n;
            }
            if (off == bytes.length) {
                return bytes;
            }
            byte[] shorter = new byte[off];
            System.arraycopy(bytes, 0, shorter, 0, off);
            return shorter;
        }
    }

    /** UTF-8 优先，BOM 优先，其次替换符最少的编码 */
    private static String decode(byte[] bytes) {
        return TextDecoder.decode(bytes);
    }

    private String getDisplayName(Uri uri) {
        String[] proj = {OpenableColumns.DISPLAY_NAME};
        try (Cursor cursor = getContentResolver().query(uri, proj, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(proj[0]);
                if (idx >= 0) {
                    String name = cursor.getString(idx);
                    if (name != null && !name.isEmpty()) {
                        return name;
                    }
                }
            }
        }
        return DEFAULT_BOOK_NAME;
    }

    private static String stripExtension(String name) {
        return name.replaceAll("\\.[a-zA-Z0-9]+$", "");
    }

    /** 书架列表适配器 */
    private class BookAdapter extends RecyclerView.Adapter<BookAdapter.VH> {

        private List<BookService.Book> mBooks = new ArrayList<>();

        void setBooks(List<BookService.Book> books) {
            mBooks = books;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_book, parent, false);
            return new VH(view);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            BookService.Book book = mBooks.get(position);
            Theme.Palette palette = mPalette != null ? mPalette : Theme.paletteOf("paper");
            holder.itemView.setBackground(UiStyle.card(ShelfActivity.this, palette, true));
            holder.mIcon.setBackground(UiStyle.tile(ShelfActivity.this, palette));
            holder.mIcon.setImageTintList(ColorStateList.valueOf(palette.mFg));
            holder.mTitle.setText(book.mTitle);
            holder.mTitle.setTextColor(palette.mFg);
            holder.mMeta.setText(BookService.shelfMeta(book));
            holder.mMeta.setTextColor(palette.mSub);
            holder.mPin.setVisibility(book.mIsPinned ? View.VISIBLE : View.GONE);
            holder.mPin.setTextColor(palette.mRuby);
            holder.itemView.setOnClickListener(v -> openBook(book));
            holder.itemView.setOnLongClickListener(v -> {
                showBookMenu(book);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return mBooks.size();
        }

        /** 列表项视图 */
        class VH extends RecyclerView.ViewHolder {

            private final ImageView mIcon;
            private final TextView mTitle;
            private final TextView mPin;
            private final TextView mMeta;

            VH(View view) {
                super(view);
                mIcon = view.findViewById(R.id.bookIcon);
                mTitle = view.findViewById(R.id.bookTitle);
                mPin = view.findViewById(R.id.bookPin);
                mMeta = view.findViewById(R.id.bookMeta);
            }
        }
    }
}

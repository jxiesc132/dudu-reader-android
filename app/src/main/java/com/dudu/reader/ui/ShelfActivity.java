package com.dudu.reader.ui;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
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
import com.dudu.reader.service.TextDecoder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 书架页：导入书籍、列出书籍、长按菜单（置顶 / 删除）、点书进阅读页。
 * 配色、圆角卡片与胶囊按钮跟阅读页同一套（走 ReaderSettings 当前主题）。
 *
 * @author AI-Generated
 */
public class ShelfActivity extends AppCompatActivity {

    private static final String DEFAULT_BOOK_NAME = "未知书籍.txt";
    private static final String MSG_OUT_OF_MEMORY = "文件太大，手机内存不够，没能导入";
    private static final String MSG_SYSTEM_UNSUPPORTED = "这台设备的系统版本跑不动这个文件的解析";
    private static final String TAG = "ShelfActivity";
    /** 「导入书籍」主按钮最小高度（dp）：墨水屏上按钮太扁不好点，给足触摸高度 */
    private static final int IMPORT_BTN_MIN_HEIGHT_DP = 64;
    private static final int BUF_SIZE = 8192;
    /** 关于页里的第三方组件说明 */
    private static final String ABOUT_LICENSES = "第三方组件：\n"
            + "· sherpa-onnx（Apache-2.0）\n"
            + "· ONNX Runtime（MIT）\n"
            + "· Apache Commons Compress（Apache-2.0）\n"
            + "· AndroidX / Material Components（Apache-2.0）";

    private BookService mBookService;
    private BookAdapter mAdapter;
    private TextView mEmptyHint;
    private View mRoot;
    private View mTopBar;
    private TextView mTitleLabel;
    private Button mImportBtn;
    private Button mAboutBtn;
    private Theme.Palette mPalette;
    /** 应用内更新提示 */
    private UpdatePrompt mUpdatePrompt;
    /** 是否正在导入，导入期间禁用导入按钮 */
    private boolean mIsImporting = false;
    /** 书架读写锁：导入线程与主线程刷新互斥 */
    private final Object mBookLock = new Object();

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
        mBookService = new BookService(getFilesDir().getAbsolutePath());
        RecyclerView list = findViewById(R.id.bookList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setHasFixedSize(true);
        mAdapter = new BookAdapter();
        list.setAdapter(mAdapter);
        mImportBtn.setOnClickListener(v -> mOpenFile.launch(new String[]{
                "text/plain", "application/epub+zip",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/x-mobipocket-ebook", "application/vnd.amazon.ebook", "*/*"}));
        mAboutBtn.setOnClickListener(v -> showAboutDialog());
        mUpdatePrompt = new UpdatePrompt(this);
        refresh();
        mUpdatePrompt.checkOnStart();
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

    /** 打开一本书的阅读页 */
    private void openBook(BookService.Book book) {
        Intent intent = new Intent(ShelfActivity.this, ReaderActivity.class);
        intent.putExtra("bookId", book.mId);
        startActivity(intent);
    }

    /** 长按书籍卡片：置顶 / 删除 */
    private void showBookMenu(BookService.Book book) {
        boolean isPin = !book.mIsPinned;
        String[] items = {isPin ? "置顶" : "取消置顶", "删除本书"};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(book.mTitle)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        synchronized (mBookLock) {
                            mBookService.setPinned(book.mId, isPin);
                        }
                        Toast.makeText(this, isPin ? "已置顶" : "已取消置顶", Toast.LENGTH_SHORT).show();
                        refresh();
                    } else {
                        confirmRemove(book);
                    }
                })
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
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

    /** 按当前主题刷书架：底色、顶栏、标题、卡片、导入按钮 */
    private void applyTheme() {
        mPalette = new ReaderSettings(this).palette();
        mRoot.setBackgroundColor(mPalette.mBg);
        mTopBar.setBackgroundColor(mPalette.mBorder);
        mTitleLabel.setTextColor(mPalette.mFg);
        mEmptyHint.setTextColor(mPalette.mSub);
        PillButton.style(mImportBtn, mPalette, true, !mIsImporting, IMPORT_BTN_MIN_HEIGHT_DP);
        PillButton.style(mAboutBtn, mPalette, false, true);
        UiStyle.edgeToEdge(this, mPalette);
        UiStyle.applyInsets(mRoot, mTopBar);
        mAdapter.notifyDataSetChanged();
    }

    private void refresh() {
        List<BookService.Book> books;
        synchronized (mBookLock) {
            books = mBookService.sortByRecent();
        }
        mAdapter.setBooks(books);
        mEmptyHint.setVisibility(books.isEmpty() ? View.VISIBLE : View.GONE);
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

    /** 按扩展名分派：EPUB / DOCX / MOBI 走 BookParser，其余按纯文本解码 */
    private Imported parseFile(String name, File file) throws IOException {
        if (BookParser.isZipBook(name) || BookParser.isMobiBook(name)) {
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

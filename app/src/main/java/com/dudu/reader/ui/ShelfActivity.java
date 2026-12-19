package com.dudu.reader.ui;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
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
import com.dudu.reader.service.TextDecoder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 书架页：导入 TXT、列出书籍、点书进阅读页。
 * 配色、圆角卡片与胶囊按钮跟阅读页同一套（走 ReaderSettings 当前主题）。
 *
 * @author AI-Generated
 */
public class ShelfActivity extends AppCompatActivity {

    private static final String DEFAULT_BOOK_NAME = "未知书籍.txt";
    private static final int BUF_SIZE = 8192;

    private BookService mBookService;
    private BookAdapter mAdapter;
    private TextView mEmptyHint;
    private View mRoot;
    private View mTopBar;
    private TextView mTitleLabel;
    private Button mImportBtn;
    private Theme.Palette mPalette;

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
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 主题可能在阅读页里换过，回到书架要跟着变
        applyTheme();
        refresh();
    }

    /** 打开一本书的阅读页 */
    private void openBook(BookService.Book book) {
        Intent intent = new Intent(ShelfActivity.this, ReaderActivity.class);
        intent.putExtra("bookId", book.mId);
        startActivity(intent);
    }

    /** 长按书籍卡片：置顶 / 取消置顶 */
    private void showPinDialog(BookService.Book book) {
        boolean isPin = !book.mIsPinned;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(book.mTitle)
                .setMessage(isPin ? "把这本书置顶到书架最前？" : "取消置顶后，这本书按最近阅读排序")
                .setPositiveButton(isPin ? "置顶" : "取消置顶", (d, w) -> {
                    mBookService.setPinned(book.mId, isPin);
                    Toast.makeText(this, isPin ? "已置顶" : "已取消置顶", Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, mPalette != null ? mPalette : Theme.paletteOf("paper"));
    }

    /** 按当前主题刷书架：底色、顶栏、标题、卡片、导入按钮 */
    private void applyTheme() {
        mPalette = new ReaderSettings(this).palette();
        mRoot.setBackgroundColor(mPalette.mBg);
        mTopBar.setBackgroundColor(mPalette.mBorder);
        mTitleLabel.setTextColor(mPalette.mFg);
        mEmptyHint.setTextColor(mPalette.mSub);
        PillButton.style(mImportBtn, mPalette, true, true);
        UiStyle.edgeToEdge(this, mPalette);
        UiStyle.applyInsets(mRoot, mTopBar);
        mAdapter.notifyDataSetChanged();
    }

    private void refresh() {
        List<BookService.Book> books = mBookService.sortByRecent();
        mAdapter.setBooks(books);
        mEmptyHint.setVisibility(books.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void importBook(Uri uri) {
        try {
            String name = getDisplayName(uri);
            byte[] bytes = readAll(uri);
            BookService.Book dup = mBookService.findDuplicate(name, bytes.length);
            BookService.Book book = dup != null ? dup : new BookService.Book();
            if (book.mId == null || book.mId.isEmpty()) {
                // 正文文件按 id 命名，必须先把 id 定下来，否则会写成 null.txt
                book.mId = BookService.newId();
            }
            book.mTitle = stripExtension(name);
            book.mFileName = name;
            book.mFileSize = bytes.length;

            File temp = File.createTempFile("import_", ".bin", getCacheDir());
            try {
                writeTemp(temp, bytes);
                Imported imported = parseContent(temp, name, bytes);
                book.mTotalChars = imported.mText.length();
                book.mChapterCount = imported.mChapterList.size();
                book.mTextPath = mBookService.saveBookFile(book.mId,
                        imported.mText.getBytes(StandardCharsets.UTF_8));
            } finally {
                if (!temp.delete()) {
                    temp.deleteOnExit();
                }
            }

            if (dup != null) {
                mBookService.updateBook(book.mId, book.toMap());
            } else {
                mBookService.addBook(book);
            }
            Toast.makeText(this, "已导入：" + book.mTitle, Toast.LENGTH_SHORT).show();
            refresh();
            // 导入完直接打开阅读，和书架点进去是同一条路
            openBook(book);
        } catch (IOException e) {
            Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        } catch (IllegalStateException e) {
            Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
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

    /** 按扩展名分派：EPUB / DOCX / MOBI 走 BookParser，其余按纯文本解码 */
    private Imported parseContent(File temp, String name, byte[] bytes) {
        if (BookParser.isZipBook(name) || BookParser.isMobiBook(name)) {
            BookParser.Parsed parsed = BookParser.parse(temp, name);
            if (parsed == null || parsed.isEmpty()) {
                throw new IllegalStateException("这本 " + BookParser.extOf(name)
                        + " 没解析出正文，可能不是标准文件");
            }
            List<Chapter> chapters = ChapterBuilder.buildForReader(parsed.mText, parsed.mHeadings);
            return new Imported(parsed.mText, chapters);
        }
        String text = decode(bytes);
        return new Imported(text, ChapterBuilder.buildForReader(text, null));
    }

    private static void writeTemp(File temp, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(bytes);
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

    private byte[] readAll(Uri uri) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException("无法打开所选文件");
            }
            byte[] buf = new byte[BUF_SIZE];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        }
        return out.toByteArray();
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
                showPinDialog(book);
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

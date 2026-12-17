package com.dudu.reader.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.dudu.reader.R;
import com.dudu.reader.data.AssetsDataLoader;
import com.dudu.reader.data.DictData;
import com.dudu.reader.data.ReaderSettings;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.VocabService;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 生字本：列出收录的字与释义，可筛选待复习、标记学会、补写释义、删除。
 * 配色与胶囊按钮跟阅读页同一套（走 ReaderSettings 当前主题）。
 *
 * @author AI-Generated
 */
public class VocabActivity extends AppCompatActivity {

    private static final int FILTER_ALL = 0;
    private static final int FILTER_PENDING = 1;
    private static final int FILTER_LEARNED = 2;
    private static final String[] FILTER_NAMES = {"全部", "待复习", "已学会"};

    private VocabService mVocab;
    private VocabAdapter mAdapter;
    private View mRoot;
    private View mTopBar;
    private TextView mTitleLabel;
    private TextView mEmptyHint;
    private Button mBackBtn;
    private Button mFilterBtn;
    private Button mClearBtn;
    private Theme.Palette mPalette;
    private int mFilter = FILTER_ALL;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 沉浸式：顶栏底色铺到状态栏下面，占位由 insets 回调补
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_vocab);
        mRoot = findViewById(R.id.vocabRoot);
        mTopBar = findViewById(R.id.topBar);
        mTitleLabel = findViewById(R.id.titleLabel);
        mEmptyHint = findViewById(R.id.emptyHint);
        mBackBtn = findViewById(R.id.backBtn);
        mFilterBtn = findViewById(R.id.filterBtn);
        mClearBtn = findViewById(R.id.clearLearnedBtn);
        String rootDir = getFilesDir().getAbsolutePath();
        mVocab = new VocabService(rootDir, new DictData(new AssetsDataLoader(getAssets())));
        RecyclerView list = findViewById(R.id.vocabList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setHasFixedSize(true);
        mAdapter = new VocabAdapter();
        list.setAdapter(mAdapter);

        mBackBtn.setOnClickListener(v -> finish());
        mFilterBtn.setOnClickListener(v -> cycleFilter());
        mClearBtn.setOnClickListener(v -> confirmClearLearned());
        applyTheme();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyTheme();
        refresh();
    }

    /** 按当前主题刷生字本：底色、顶栏、标题、胶囊按钮 */
    private void applyTheme() {
        mPalette = new ReaderSettings(this).palette();
        mRoot.setBackgroundColor(mPalette.mBg);
        mTopBar.setBackgroundColor(mPalette.mBorder);
        mTitleLabel.setTextColor(mPalette.mFg);
        mEmptyHint.setTextColor(mPalette.mSub);
        PillButton.style(mBackBtn, mPalette, false, true);
        PillButton.style(mFilterBtn, mPalette, false, true);
        PillButton.style(mClearBtn, mPalette, false, true);
        UiStyle.edgeToEdge(this, mPalette);
        UiStyle.applyInsets(mRoot, mTopBar);
        mAdapter.notifyDataSetChanged();
    }

    private void cycleFilter() {
        mFilter = (mFilter + 1) % FILTER_NAMES.length;
        refresh();
    }

    private void refresh() {
        List<VocabService.Entry> all = mVocab.list();
        List<VocabService.Entry> shown = new ArrayList<>();
        for (VocabService.Entry entry : all) {
            if (mFilter == FILTER_PENDING && entry.mIsLearned) {
                continue;
            }
            if (mFilter == FILTER_LEARNED && !entry.mIsLearned) {
                continue;
            }
            shown.add(entry);
        }
        int[] stats = mVocab.stats();
        mTitleLabel.setText(String.format(Locale.ROOT, "生字本 · %d 字（待复习 %d）",
                stats[0], stats[1]));
        mFilterBtn.setText(FILTER_NAMES[mFilter]);
        mAdapter.setEntries(shown);
        mEmptyHint.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void confirmClearLearned() {
        int count = mVocab.stats()[2];
        if (count == 0) {
            Toast.makeText(this, "还没有标记学会的字", Toast.LENGTH_SHORT).show();
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("清空已学会")
                .setMessage("将删除 " + count + " 个已标记学会的字，确定吗？")
                .setPositiveButton("清空", (d, which) -> {
                    int removed = mVocab.clearLearned();
                    Toast.makeText(this, "已清空 " + removed + " 字", Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, mPalette);
    }

    /** 编辑释义与拼音 */
    private void showEditDialog(VocabService.Entry entry) {
        View panel = getLayoutInflater().inflate(R.layout.dialog_vocab_edit, null);
        EditText pyInput = panel.findViewById(R.id.pinyinInput);
        EditText defInput = panel.findViewById(R.id.defInput);
        pyInput.setText(entry.mPinyin);
        defInput.setText(entry.mDef);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(entry.mChar)
                .setView(panel)
                .setPositiveButton("保存", (d, which) -> {
                    mVocab.update(entry.mChar.charAt(0),
                            pyInput.getText().toString(), defInput.getText().toString());
                    refresh();
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("删除", (d, which) -> {
                    mVocab.remove(entry.mChar.charAt(0));
                    refresh();
                })
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, mPalette);
    }

    /** 生字列表适配器 */
    private class VocabAdapter extends RecyclerView.Adapter<VocabAdapter.VH> {

        private List<VocabService.Entry> mEntries = new ArrayList<>();

        void setEntries(List<VocabService.Entry> entries) {
            mEntries = entries;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_vocab, parent, false);
            return new VH(view);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            VocabService.Entry entry = mEntries.get(position);
            Theme.Palette palette = mPalette != null ? mPalette : Theme.paletteOf("paper");
            holder.itemView.setBackground(UiStyle.card(VocabActivity.this, palette, true));
            holder.mCharLabel.setText(entry.mChar);
            holder.mCharLabel.setTextColor(palette.mFg);
            holder.mPinyinLabel.setText(entry.mPinyin.isEmpty() ? "未注音" : entry.mPinyin);
            holder.mPinyinLabel.setTextColor(palette.mRuby);
            holder.mDefLabel.setText(entry.mDef.isEmpty() ? "暂无释义，点本条补充" : entry.mDef);
            holder.mDefLabel.setTextColor(palette.mFg);
            holder.mSourceLabel.setText(buildSourceText(entry));
            holder.mSourceLabel.setTextColor(palette.mSub);
            holder.mLearnedBtn.setText(entry.mIsLearned ? "已学会" : "学会");
            PillButton.style(holder.mLearnedBtn, palette, entry.mIsLearned, true);
            holder.mLearnedBtn.setOnClickListener(v -> {
                mVocab.setLearned(entry.mChar.charAt(0), !entry.mIsLearned);
                refresh();
            });
            holder.itemView.setOnClickListener(v -> showEditDialog(entry));
        }

        private String buildSourceText(VocabService.Entry entry) {
            StringBuilder buf = new StringBuilder();
            buf.append("复习 ").append(entry.mReviewCount).append(" 次");
            String source = entry.sourceText();
            if (!source.isEmpty()) {
                buf.append(" · 来自 ").append(source);
            }
            if (entry.mIsLearned) {
                buf.append(" · 已学会");
            }
            return buf.toString();
        }

        @Override
        public int getItemCount() {
            return mEntries.size();
        }

        /** 列表项视图 */
        class VH extends RecyclerView.ViewHolder {

            private final TextView mCharLabel;
            private final TextView mPinyinLabel;
            private final TextView mDefLabel;
            private final TextView mSourceLabel;
            private final Button mLearnedBtn;

            VH(View view) {
                super(view);
                mCharLabel = view.findViewById(R.id.charLabel);
                mPinyinLabel = view.findViewById(R.id.pinyinLabel);
                mDefLabel = view.findViewById(R.id.defLabel);
                mSourceLabel = view.findViewById(R.id.sourceLabel);
                mLearnedBtn = view.findViewById(R.id.learnedBtn);
            }
        }
    }
}

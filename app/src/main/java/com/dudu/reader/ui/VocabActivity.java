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
import com.dudu.reader.service.VocabReview;
import com.dudu.reader.service.VocabService;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 生字本：列出收录的字与释义，可筛选待复习、标记学会、补写释义、删除，也可进入抽卡复习模式。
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
    private Button mReviewBtn;
    private RecyclerView mList;
    private View mReviewPanel;
    private TextView mReviewProgress;
    private TextView mReviewCard;
    private TextView mReviewHint;
    private TextView mReviewPinyin;
    private TextView mReviewDef;
    private TextView mReviewWords;
    private Button mReviewFlipBtn;
    private Button mReviewAgainBtn;
    private Button mReviewLearnedBtn;
    private Button mReviewExitBtn;
    private Theme.Palette mPalette;
    private int mFilter = FILTER_ALL;
    private VocabReview mReview;
    private boolean mIsReviewFlipped = false;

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
        mReviewBtn = findViewById(R.id.reviewBtn);
        mList = findViewById(R.id.vocabList);
        mReviewPanel = findViewById(R.id.reviewPanel);
        mReviewProgress = findViewById(R.id.reviewProgress);
        mReviewCard = findViewById(R.id.reviewCard);
        mReviewHint = findViewById(R.id.reviewHint);
        mReviewPinyin = findViewById(R.id.reviewPinyin);
        mReviewDef = findViewById(R.id.reviewDef);
        mReviewWords = findViewById(R.id.reviewWords);
        mReviewFlipBtn = findViewById(R.id.reviewFlipBtn);
        mReviewAgainBtn = findViewById(R.id.reviewAgainBtn);
        mReviewLearnedBtn = findViewById(R.id.reviewLearnedBtn);
        mReviewExitBtn = findViewById(R.id.reviewExitBtn);
        String rootDir = getFilesDir().getAbsolutePath();
        mVocab = new VocabService(rootDir, new DictData(new AssetsDataLoader(getAssets())));
        mList.setLayoutManager(new LinearLayoutManager(this));
        mList.setHasFixedSize(true);
        mAdapter = new VocabAdapter();
        mList.setAdapter(mAdapter);

        mBackBtn.setOnClickListener(v -> finish());
        mFilterBtn.setOnClickListener(v -> cycleFilter());
        mClearBtn.setOnClickListener(v -> confirmClearLearned());
        mReviewBtn.setOnClickListener(v -> startReview());
        mReviewCard.setOnClickListener(v -> flipCard());
        mReviewFlipBtn.setOnClickListener(v -> flipCard());
        mReviewAgainBtn.setOnClickListener(v -> onReviewAgain());
        mReviewLearnedBtn.setOnClickListener(v -> onReviewLearned());
        mReviewExitBtn.setOnClickListener(v -> exitReview());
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
        mReviewProgress.setTextColor(mPalette.mSub);
        mReviewHint.setTextColor(mPalette.mSub);
        mReviewCard.setTextColor(mPalette.mFg);
        mReviewPinyin.setTextColor(mPalette.mRuby);
        mReviewDef.setTextColor(mPalette.mFg);
        mReviewWords.setTextColor(mPalette.mSub);
        PillButton.style(mBackBtn, mPalette, false, true);
        PillButton.style(mFilterBtn, mPalette, false, true);
        PillButton.style(mClearBtn, mPalette, false, true);
        PillButton.style(mReviewBtn, mPalette, true, true);
        PillButton.style(mReviewFlipBtn, mPalette, true, true);
        PillButton.style(mReviewAgainBtn, mPalette, false, true);
        PillButton.style(mReviewLearnedBtn, mPalette, true, true);
        PillButton.style(mReviewExitBtn, mPalette, false, true);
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
        mReviewBtn.setVisibility(mReview == null ? View.VISIBLE : View.GONE);
        mReviewBtn.setText(stats[1] > 0 ? "开始复习（" + stats[1] + " 字）" : "开始复习");
    }

    /** 进入抽卡复习；没有待复习的字时提示 */
    private void startReview() {
        int pending = mVocab.stats()[1];
        if (pending == 0) {
            Toast.makeText(this, "暂无待复习的生字", Toast.LENGTH_SHORT).show();
            return;
        }
        mReview = new VocabReview(mVocab);
        mIsReviewFlipped = false;
        mList.setVisibility(View.GONE);
        mFilterBtn.setVisibility(View.GONE);
        mClearBtn.setVisibility(View.GONE);
        mEmptyHint.setVisibility(View.GONE);
        mReviewPanel.setVisibility(View.VISIBLE);
        refresh();
        showReviewCard();
    }

    /** 退出复习，回到列表 */
    private void exitReview() {
        mReview = null;
        mIsReviewFlipped = false;
        mReviewPanel.setVisibility(View.GONE);
        mList.setVisibility(View.VISIBLE);
        mFilterBtn.setVisibility(View.VISIBLE);
        mClearBtn.setVisibility(View.VISIBLE);
        refresh();
    }

    /** 翻面：显示或收起答案 */
    private void flipCard() {
        if (mReview == null) {
            return;
        }
        mIsReviewFlipped = !mIsReviewFlipped;
        showReviewCard();
    }

    /** 认识了：标记学会并进入下一张 */
    private void onReviewLearned() {
        if (mReview == null) {
            return;
        }
        mReview.markLearned();
        mIsReviewFlipped = false;
        showReviewCard();
    }

    /** 再练一次：累计复习次数并进入下一张 */
    private void onReviewAgain() {
        if (mReview == null) {
            return;
        }
        mReview.practiceAgain();
        mIsReviewFlipped = false;
        showReviewCard();
    }

    /** 刷当前卡片；队列走完则结束本轮并回列表 */
    private void showReviewCard() {
        if (mReview == null) {
            return;
        }
        if (mReview.isDone()) {
            Toast.makeText(this, "本轮复习完成，认识了 " + mReview.learnedCount() + " 字",
                    Toast.LENGTH_SHORT).show();
            exitReview();
            return;
        }
        VocabService.Entry entry = mReview.current();
        mReviewProgress.setText(String.format(Locale.ROOT, "第 %d / %d 张 · 本轮已认识 %d 字",
                mReview.position() + 1, mReview.total(), mReview.learnedCount()));
        mReviewCard.setText(entry.mChar);
        mReviewHint.setVisibility(mIsReviewFlipped ? View.GONE : View.VISIBLE);
        int answerVis = mIsReviewFlipped ? View.VISIBLE : View.GONE;
        mReviewPinyin.setVisibility(answerVis);
        mReviewDef.setVisibility(answerVis);
        mReviewWords.setVisibility(entry.mWords.isEmpty() ? View.GONE : answerVis);
        if (mIsReviewFlipped) {
            mReviewPinyin.setText(entry.mPinyin.isEmpty() ? "未注音" : entry.mPinyin);
            mReviewDef.setText(entry.mDef.isEmpty() ? "（暂无释义）" : entry.mDef);
            // String.join 是 API 26 才有的，minSdk 24 上会缺方法，这里手写拼接
            StringBuilder words = new StringBuilder();
            for (int i = 0; i < entry.mWords.size(); i++) {
                if (i > 0) {
                    words.append(" · ");
                }
                words.append(entry.mWords.get(i));
            }
            mReviewWords.setText(words.toString());
        }
        mReviewFlipBtn.setVisibility(mIsReviewFlipped ? View.GONE : View.VISIBLE);
        mReviewAgainBtn.setVisibility(mIsReviewFlipped ? View.VISIBLE : View.GONE);
        mReviewLearnedBtn.setVisibility(mIsReviewFlipped ? View.VISIBLE : View.GONE);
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

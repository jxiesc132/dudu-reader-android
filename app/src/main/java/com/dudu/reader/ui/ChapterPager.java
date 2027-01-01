package com.dudu.reader.ui;

import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.dudu.reader.R;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.ChapterBuilder;
import com.dudu.reader.service.ChapterFilter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分页目录对话框：每页列出固定数量的章节，可按标题 / 章号检索，可翻页、按章号直达。
 *
 * @author AI-Generated
 */
public class ChapterPager {

    /** 选章回调 */
    public interface Host {
        void onPickChapter(int chapterIndex);
    }

    /** 每页列出的章节数 */
    private static final int PAGE_SIZE = 50;

    /** 标题开头的章号：第123章 / 第123回 */
    private static final Pattern TITLE_NO = Pattern.compile("^第\\s*(\\d+)\\s*[章回节卷]");

    private final ReaderActivity mActivity;
    private final List<Chapter> mChapters;
    private final Host mHost;
    private final int mCurrentIndex;
    /** 首章是否为卷首目录前置章，按章号直达时章号要跳过它 */
    private final int mFirstNo;
    private final Map<Integer, Integer> mTitleNumbers = new HashMap<>();
    private final List<Integer> mFiltered = new ArrayList<>();
    private AlertDialog mDialog;
    private TextView mPageInfo;
    private Button mPrevBtn;
    private Button mNextBtn;
    private Button mJumpBtn;
    private RecyclerView mList;
    private EditText mJumpInput;
    private EditText mSearchInput;
    private TextView mSearchClear;
    private ChapterAdapter mAdapter;
    private int mPage;

    public ChapterPager(ReaderActivity activity, List<Chapter> chapters, int currentIndex,
                        Host host) {
        mActivity = activity;
        mChapters = chapters;
        mCurrentIndex = currentIndex;
        mHost = host;
        mFirstNo = !chapters.isEmpty()
                && ChapterBuilder.FRONT_TOC_TITLE.equals(chapters.get(0).mTitle) ? 1 : 0;
        mPage = currentIndex / PAGE_SIZE;
        for (int i = 0; i < chapters.size(); i++) {
            Matcher matcher = TITLE_NO.matcher(chapters.get(i).mTitle);
            if (matcher.find()) {
                mTitleNumbers.putIfAbsent(Integer.parseInt(matcher.group(1)), i);
            }
        }
        resetFilter();
    }

    /** 弹出分页目录 */
    public void show() {
        View root = LayoutInflater.from(mActivity).inflate(R.layout.dialog_chapter_pager, null);
        mPageInfo = root.findViewById(R.id.pageInfo);
        mPrevBtn = root.findViewById(R.id.prevPageBtn);
        mNextBtn = root.findViewById(R.id.nextPageBtn);
        mList = root.findViewById(R.id.chapterList);
        mJumpInput = root.findViewById(R.id.jumpInput);
        mJumpBtn = root.findViewById(R.id.jumpBtn);
        mSearchInput = root.findViewById(R.id.searchInput);
        mSearchClear = root.findViewById(R.id.searchClear);
        mList.setLayoutManager(new LinearLayoutManager(mActivity));
        mList.setHasFixedSize(true);
        mAdapter = new ChapterAdapter();
        mList.setAdapter(mAdapter);
        mPrevBtn.setOnClickListener(v -> turnPage(-1));
        mNextBtn.setOnClickListener(v -> turnPage(1));
        mJumpBtn.setOnClickListener(v -> jumpToInput());
        mSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyFilter(s == null ? "" : s.toString());
            }
        });
        mSearchClear.setOnClickListener(v -> mSearchInput.setText(""));
        mDialog = new AlertDialog.Builder(mActivity)
                .setTitle("目录 · 共 " + mChapters.size() + " 章")
                .setView(root)
                .setNegativeButton("关闭", null)
                .create();
        mDialog.show();
        UiStyle.styleDialog(mDialog, mActivity.palette());
        styleContent(root);
        refreshPage();
    }

    /** 目录内容里不走 Button 的文字与分隔线按主题刷色 */
    private void styleContent(View root) {
        Theme.Palette palette = mActivity.palette();
        mPageInfo.setTextColor(palette.mSub);
        mJumpInput.setTextColor(palette.mFg);
        mJumpInput.setHintTextColor(palette.mSub);
        mJumpInput.setBackgroundTintList(ColorStateList.valueOf(palette.mRuby));
        mSearchInput.setTextColor(palette.mFg);
        mSearchInput.setHintTextColor(palette.mSub);
        mSearchInput.setBackgroundTintList(ColorStateList.valueOf(palette.mRuby));
        mSearchClear.setTextColor(palette.mRuby);
        View divider = root.findViewById(R.id.dividerLine);
        if (divider != null) {
            divider.setBackgroundColor(palette.mBorder);
        }
    }

    /** 按当前主题给三个按钮套胶囊样式：上一页 / 下一页普通描边，跳转强调描边（v1.9.6 起全部浅底深字） */
    private void styleButtons() {
        Theme.Palette palette = mActivity.palette();
        PillButton.style(mPrevBtn, palette, false, mPrevBtn.isEnabled());
        PillButton.style(mNextBtn, palette, false, mNextBtn.isEnabled());
        PillButton.style(mJumpBtn, palette, true, true);
    }

    private void turnPage(int delta) {
        mPage += delta;
        refreshPage();
    }

    /** 清空关键词，恢复全部章节 */
    private void resetFilter() {
        mFiltered.clear();
        for (int i = 0; i < mChapters.size(); i++) {
            mFiltered.add(i);
        }
    }

    /** 按关键词过滤章节，回到第一页并刷新列表 */
    private void applyFilter(String keyword) {
        mFiltered.clear();
        mFiltered.addAll(ChapterFilter.filter(mChapters, keyword));
        mPage = 0;
        refreshPage();
    }

    /** 按当前页码重填列表、页码信息与翻页按钮状态 */
    private void refreshPage() {
        int total = mFiltered.size();
        int pageCount = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        mPage = Math.min(Math.max(0, mPage), pageCount - 1);
        int from = mPage * PAGE_SIZE;
        int to = Math.min(total, from + PAGE_SIZE);
        mAdapter.setRange(from, to);
        String info = String.format(Locale.ROOT, "%d/%d 页 · %d–%d",
                mPage + 1, pageCount, total == 0 ? 0 : from + 1, to);
        if (total != mChapters.size()) {
            info = info + " · 找到 " + total + " 章";
        }
        mPageInfo.setText(info);
        mPrevBtn.setEnabled(mPage > 0);
        mNextBtn.setEnabled(mPage < pageCount - 1);
        styleButtons();
        // 当前章在本页内就把它顶到列表最上面，否则翻到的页从第一行看起
        int target = 0;
        for (int i = from; i < to; i++) {
            if (mFiltered.get(i) == mCurrentIndex) {
                target = i - from;
                break;
            }
        }
        final int scrollPos = target;
        mList.post(() -> {
            LinearLayoutManager lm = (LinearLayoutManager) mList.getLayoutManager();
            if (lm != null) {
                lm.scrollToPositionWithOffset(scrollPos, 0);
            }
        });
    }

    /** 按输入框里的章号跳转：优先找标题里的「第N章」，找不到再按序号算 */
    private void jumpToInput() {
        String text = mJumpInput.getText().toString().trim();
        int chapterNo;
        try {
            chapterNo = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            Toast.makeText(mActivity, "请输入章号", Toast.LENGTH_SHORT).show();
            return;
        }
        if (chapterNo < 1) {
            Toast.makeText(mActivity, "章号范围 1 ~ " + (mChapters.size() - mFirstNo),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Integer index = mTitleNumbers.get(chapterNo);
        if (index != null) {
            pick(index);
            return;
        }
        if (chapterNo > mChapters.size() - mFirstNo) {
            Toast.makeText(mActivity, "章号范围 1 ~ " + (mChapters.size() - mFirstNo),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        pick(chapterNo - 1 + mFirstNo);
    }

    private void pick(int chapterIndex) {
        if (chapterIndex < 0 || chapterIndex >= mChapters.size()) {
            return;
        }
        mDialog.dismiss();
        mHost.onPickChapter(chapterIndex);
    }

    /** 本页章节列表适配器 */
    private class ChapterAdapter extends RecyclerView.Adapter<ChapterAdapter.VH> {

        private int mFrom;
        private int mTo;

        void setRange(int from, int to) {
            mFrom = from;
            mTo = to;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_chapter, parent, false);
            return new VH(view);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            int index = mFiltered.get(mFrom + position);
            holder.mTitle.setText((index == mCurrentIndex ? "▸ " : "")
                    + mChapters.get(index).mTitle);
            Theme.Palette palette = mActivity.palette();
            holder.mTitle.setTextColor(index == mCurrentIndex ? palette.mRuby : palette.mFg);
            holder.itemView.setOnClickListener(v -> pick(index));
        }

        @Override
        public int getItemCount() {
            return Math.max(0, mTo - mFrom);
        }

        /** 列表项视图 */
        class VH extends RecyclerView.ViewHolder {

            private final TextView mTitle;

            VH(View view) {
                super(view);
                mTitle = view.findViewById(R.id.chapterTitle);
            }
        }
    }
}

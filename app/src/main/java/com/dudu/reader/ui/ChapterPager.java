package com.dudu.reader.ui;

import android.content.res.ColorStateList;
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

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分页目录对话框：每页列出固定数量的章节，可翻页、按章号直达。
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
    private final Map<Integer, Integer> mTitleNumbers = new HashMap<>();
    private AlertDialog mDialog;
    private TextView mPageInfo;
    private Button mPrevBtn;
    private Button mNextBtn;
    private Button mJumpBtn;
    private RecyclerView mList;
    private EditText mJumpInput;
    private ChapterAdapter mAdapter;
    private int mPage;

    public ChapterPager(ReaderActivity activity, List<Chapter> chapters, int currentIndex,
                        Host host) {
        mActivity = activity;
        mChapters = chapters;
        mCurrentIndex = currentIndex;
        mHost = host;
        mPage = currentIndex / PAGE_SIZE;
        for (int i = 0; i < chapters.size(); i++) {
            Matcher matcher = TITLE_NO.matcher(chapters.get(i).mTitle);
            if (matcher.find()) {
                mTitleNumbers.putIfAbsent(Integer.parseInt(matcher.group(1)), i);
            }
        }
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
        mList.setLayoutManager(new LinearLayoutManager(mActivity));
        mList.setHasFixedSize(true);
        mAdapter = new ChapterAdapter();
        mList.setAdapter(mAdapter);
        mPrevBtn.setOnClickListener(v -> turnPage(-1));
        mNextBtn.setOnClickListener(v -> turnPage(1));
        mJumpBtn.setOnClickListener(v -> jumpToInput());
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
        View divider = root.findViewById(R.id.dividerLine);
        if (divider != null) {
            divider.setBackgroundColor(palette.mBorder);
        }
    }

    /** 按当前主题给三个按钮套胶囊样式：上一页 / 下一页描边，跳转实心 */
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

    /** 按当前页码重填列表、页码信息与翻页按钮状态 */
    private void refreshPage() {
        int total = mChapters.size();
        int pageCount = (total + PAGE_SIZE - 1) / PAGE_SIZE;
        mPage = Math.min(Math.max(0, mPage), pageCount - 1);
        int from = mPage * PAGE_SIZE;
        int to = Math.min(total, from + PAGE_SIZE);
        mAdapter.setRange(from, to);
        mPageInfo.setText(String.format(Locale.ROOT, "%d/%d 页 · %d–%d",
                mPage + 1, pageCount, from + 1, to));
        mPrevBtn.setEnabled(mPage > 0);
        mNextBtn.setEnabled(mPage < pageCount - 1);
        styleButtons();
        // 当前章在本页内就把它顶到列表最上面，否则翻到的页从第一行看起
        int target = mCurrentIndex - from;
        if (target < 0 || target >= to - from) {
            target = 0;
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
            Toast.makeText(mActivity, "章号范围 1 ~ " + mChapters.size(), Toast.LENGTH_SHORT).show();
            return;
        }
        Integer index = mTitleNumbers.get(chapterNo);
        if (index != null) {
            pick(index);
            return;
        }
        if (chapterNo > mChapters.size()) {
            Toast.makeText(mActivity, "章号范围 1 ~ " + mChapters.size(), Toast.LENGTH_SHORT).show();
            return;
        }
        pick(chapterNo - 1);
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
            int index = mFrom + position;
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

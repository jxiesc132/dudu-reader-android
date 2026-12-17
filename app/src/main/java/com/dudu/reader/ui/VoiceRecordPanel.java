package com.dudu.reader.ui;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.dudu.reader.R;
import com.dudu.reader.tts.VoiceGuide;
import com.dudu.reader.tts.VoiceRecorder;
import com.dudu.reader.tts.VoiceStore;

import java.io.File;
import java.io.IOException;

/**
 * 录音色对话框：给一句引导语，录满两秒即可保存。
 * 引导语必须与录音内容逐字一致，ZipVoice 用它做参考文本，不一致会明显掉音质。
 *
 * @author AI-Generated
 */
public class VoiceRecordPanel {

    /** 引导语，录制时用户照着念 */
    public static final String GUIDE_TEXT = VoiceGuide.TEXT;
    private static final int REQUEST_MIC = 1001;
    /** 最短录音时长，与 LocalTts 的下限一致 */
    private static final float MIN_SECONDS = 2.0f;

    /** 保存成功回调 */
    public interface OnSaved {
        void onSaved(VoiceStore.Voice voice);
    }

    private final ReaderActivity mActivity;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final VoiceStore mStore;
    private final File mTempFile;
    private AlertDialog mDialog;
    private TextView mStatus;
    private Button mActionBtn;
    private VoiceRecorder mRecorder;
    private OnSaved mOnSaved;

    public VoiceRecordPanel(ReaderActivity activity) {
        mActivity = activity;
        mStore = new VoiceStore(VoiceStore.dirOf(activity));
        mTempFile = VoiceStore.tempOf(activity);
    }

    /** 弹出对话框 */
    public void show(OnSaved onSaved) {
        mOnSaved = onSaved;
        View root = mActivity.getLayoutInflater().inflate(R.layout.dialog_voice_record, null);
        TextView guide = root.findViewById(R.id.guideText);
        mStatus = root.findViewById(R.id.recordStatus);
        mActionBtn = root.findViewById(R.id.recordBtn);
        Button cancelBtn = root.findViewById(R.id.recordCancelBtn);
        guide.setText(GUIDE_TEXT);
        mStatus.setText(R.string.voice_record_hint);
        mActionBtn.setOnClickListener(v -> toggleRecord());
        cancelBtn.setOnClickListener(v -> {
            stopRecorder();
            mDialog.dismiss();
        });
        mDialog = new AlertDialog.Builder(mActivity)
                .setTitle(R.string.voice_record)
                .setView(root)
                .setCancelable(false)
                .create();
        mDialog.show();
        UiStyle.styleDialog(mDialog, mActivity.palette());
    }

    /** 关闭并释放录音器 */
    public void dismiss() {
        stopRecorder();
        if (mDialog != null) {
            mDialog.dismiss();
            mDialog = null;
        }
    }

    /** 权限回调转交，由 Activity 调用 */
    public void onRequestPermissionsResult(int requestCode, int[] grantResults) {
        if (requestCode != REQUEST_MIC) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startRecord();
        } else {
            Toast.makeText(mActivity, "没有录音权限，无法采集音色", Toast.LENGTH_LONG).show();
        }
    }

    private void toggleRecord() {
        if (mRecorder != null && mRecorder.isRecording()) {
            mRecorder.stop();
            mActionBtn.setEnabled(false);
            mStatus.setText("正在保存…");
            return;
        }
        if (ContextCompat.checkSelfPermission(mActivity, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(mActivity,
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
            return;
        }
        startRecord();
    }

    private void startRecord() {
        mRecorder = new VoiceRecorder();
        mActionBtn.setText(R.string.voice_stop);
        mStatus.setText(R.string.voice_recording);
        mRecorder.start(mTempFile, new VoiceRecorder.Listener() {
            @Override
            public void onDone(File file, float seconds) {
                mMain.post(() -> onRecordDone(seconds));
            }

            @Override
            public void onError(String message) {
                mMain.post(() -> {
                    mActionBtn.setEnabled(true);
                    mActionBtn.setText(R.string.voice_record);
                    mStatus.setText(message);
                });
            }

            @Override
            public void onProgress(float seconds, boolean isMax) {
                mMain.post(() -> {
                    if (mStatus == null) {
                        return;
                    }
                    mStatus.setText(mActivity.getString(R.string.voice_seconds, seconds));
                    if (isMax) {
                        mStatus.setText(R.string.voice_max_reached);
                    }
                });
            }
        });
    }

    private void onRecordDone(float seconds) {
        mActionBtn.setEnabled(true);
        mActionBtn.setText(R.string.voice_record);
        if (seconds < MIN_SECONDS) {
            mStatus.setText(R.string.voice_too_short);
            return;
        }
        save(seconds);
    }

    private void save(float seconds) {
        Activity activity = mActivity;
        if (activity == null || activity.isFinishing()) {
            return;
        }
        String[] tokens = mActivity.tokensOf(GUIDE_TEXT);
        try {
            VoiceStore.Voice voice = mStore.save("我的声音", GUIDE_TEXT, tokens, seconds, mTempFile);
            if (mOnSaved != null) {
                mOnSaved.onSaved(voice);
            }
            Toast.makeText(activity, R.string.voice_ready, Toast.LENGTH_SHORT).show();
            dismiss();
        } catch (IOException e) {
            mStatus.setText("保存失败：" + e.getMessage());
        }
    }

    private void stopRecorder() {
        if (mRecorder != null && mRecorder.isRecording()) {
            mRecorder.stop();
        }
    }
}

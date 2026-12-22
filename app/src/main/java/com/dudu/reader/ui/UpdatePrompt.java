package com.dudu.reader.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import com.dudu.reader.R;
import com.dudu.reader.data.FontFiles;
import com.dudu.reader.data.ReaderSettings;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.UpdateChecker;
import com.dudu.reader.service.UpdateDownloader;
import com.dudu.reader.tts.TtsLog;

import java.io.File;
import java.io.IOException;

/**
 * 应用内更新提示：检查 GitHub 最新版本、弹窗提示、下载安装包并交给系统安装器。
 *
 * @author AI-Generated
 */
public class UpdatePrompt {

    private static final String TAG = "Update";
    /** 自动检查间隔 24 小时 */
    private static final long CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;
    /** 更新说明最多显示的字数 */
    private static final int MAX_NOTES_CHARS = 600;
    /** 安装包缓存子目录 */
    private static final String APK_DIR = "update";

    private final Activity mActivity;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ReaderSettings mSettings;
    private AlertDialog mProgressDialog;
    private UpdateDownloader mDownloader;
    private File mPendingApk;
    private boolean mIsChecking;
    private boolean mIsDownloading;

    public UpdatePrompt(Activity activity) {
        mActivity = activity;
        mSettings = new ReaderSettings(activity);
        TtsLog.init(activity);
    }

    /** 启动时静默检查，距上次检查不足一天就跳过 */
    public void checkOnStart() {
        long last = mSettings.getUpdateCheckedAt();
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) {
            return;
        }
        checkForUpdate(false);
    }

    /**
     * 检查最新版本。
     *
     * @param isManual 是否用户手动点「检查更新」
     */
    public void checkForUpdate(boolean isManual) {
        if (mIsChecking) {
            return;
        }
        mIsChecking = true;
        if (isManual) {
            toast(mActivity.getString(R.string.update_checking));
        }
        new Thread(() -> {
            UpdateChecker.Release release = null;
            String error = null;
            try {
                release = UpdateDownloader.fetchLatest();
            } catch (IOException e) {
                error = e.getMessage();
            }
            final UpdateChecker.Release found = release;
            final String reason = error;
            mMain.post(() -> onCheckResult(found, reason, isManual));
        }, "update-check").start();
    }

    /** 检查结果回到主线程：新版本弹窗，否则按需提示 */
    private void onCheckResult(UpdateChecker.Release release, String error, boolean isManual) {
        mIsChecking = false;
        if (error != null) {
            TtsLog.w(TAG, "check failed: " + error);
            if (isManual) {
                toast(mActivity.getString(R.string.update_check_failed, error));
            }
            return;
        }
        mSettings.setUpdateCheckedAt(System.currentTimeMillis());
        String current = currentVersion();
        TtsLog.i(TAG, "check current=" + current + " latest=" + release.mVersion);
        if (!UpdateChecker.isNewer(current, release.mVersion)) {
            if (isManual) {
                toast(mActivity.getString(R.string.update_latest, current));
            }
            return;
        }
        if (!isManual && release.mVersion.equals(mSettings.getUpdateSkipVersion())) {
            return;
        }
        if (!release.isDownloadable()) {
            TtsLog.w(TAG, "no apk asset for " + release.mVersion);
            if (isManual) {
                toast(mActivity.getString(R.string.update_no_apk));
            }
            return;
        }
        showUpdateDialog(release, isManual);
    }

    /** 发现新版本弹窗：立即更新 / 以后再说 / 跳过此版本 */
    private void showUpdateDialog(UpdateChecker.Release release, boolean isManual) {
        if (isGone()) {
            return;
        }
        String body = mActivity.getString(R.string.update_found_body, currentVersion(),
                release.mVersion, FontFiles.sizeText(release.mSize));
        String notes = trimNotes(release.mNotes);
        if (!notes.isEmpty()) {
            body = body + "\n\n" + notes;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(mActivity)
                .setTitle(mActivity.getString(R.string.update_found_title, release.mVersion))
                .setMessage(body)
                .setPositiveButton(R.string.update_now, (d, w) -> startDownload(release))
                .setNegativeButton(R.string.update_later, null);
        if (!isManual) {
            builder.setNeutralButton(R.string.update_skip, (d, w) ->
                    mSettings.setUpdateSkipVersion(release.mVersion));
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /** 下载安装包并显示进度，完成后拉起系统安装器 */
    private void startDownload(UpdateChecker.Release release) {
        if (mIsDownloading) {
            return;
        }
        File dir = new File(mActivity.getCacheDir(), APK_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            toast(mActivity.getString(R.string.update_download_failed, "缓存目录建不了"));
            return;
        }
        mIsDownloading = true;
        final File target = new File(dir, UpdateChecker.ASSET_NAME);
        final UpdateDownloader downloader = new UpdateDownloader();
        mDownloader = downloader;
        mProgressDialog = new AlertDialog.Builder(mActivity)
                .setTitle(mActivity.getString(R.string.update_download_title, release.mVersion))
                .setMessage(mActivity.getString(R.string.update_downloading, 0))
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> downloader.cancel())
                .create();
        mProgressDialog.show();
        UiStyle.styleDialog(mProgressDialog, palette());
        new Thread(() -> {
            boolean isDone = false;
            String error = null;
            try {
                isDone = downloader.download(release, target, this::showDownloadPercent);
            } catch (IOException e) {
                error = e.getMessage();
            }
            final boolean done = isDone;
            final String reason = error;
            mMain.post(() -> onDownloadDone(release, target, done, reason));
        }, "update-download").start();
    }

    /** 下载进度刷新到对话框 */
    private void showDownloadPercent(int percent) {
        mMain.post(() -> {
            if (mProgressDialog != null) {
                mProgressDialog.setMessage(mActivity.getString(R.string.update_downloading, percent));
            }
        });
    }

    /** 下载收尾：关进度框，成功去安装，失败弹重试 */
    private void onDownloadDone(UpdateChecker.Release release, File file, boolean isDone,
                                String error) {
        mIsDownloading = false;
        if (mProgressDialog != null) {
            mProgressDialog.dismiss();
            mProgressDialog = null;
        }
        if (isGone()) {
            return;
        }
        if (error != null) {
            TtsLog.w(TAG, "download failed: " + error);
            showDownloadFailed(release, error);
            return;
        }
        if (!isDone) {
            TtsLog.i(TAG, "download cancelled");
            toast(mActivity.getString(R.string.update_cancelled));
            return;
        }
        TtsLog.i(TAG, "download done bytes=" + file.length());
        installApk(file);
    }

    /** 下载失败弹窗，可重试 */
    private void showDownloadFailed(UpdateChecker.Release release, String error) {
        if (isGone()) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(mActivity)
                .setTitle(R.string.update_download_failed_title)
                .setMessage(mActivity.getString(R.string.update_download_failed, error))
                .setPositiveButton(R.string.update_retry, (d, w) -> startDownload(release))
                .setNegativeButton("关闭", null)
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /** 拉起系统安装器；Android 8 起先要「安装未知应用」授权 */
    private void installApk(File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !mActivity.getPackageManager().canRequestPackageInstalls()) {
            mPendingApk = apk;
            showInstallPermissionDialog();
            return;
        }
        mPendingApk = null;
        Uri uri = FileProvider.getUriForFile(mActivity,
                mActivity.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            mActivity.startActivity(intent);
            TtsLog.i(TAG, "installer started");
        } catch (ActivityNotFoundException e) {
            TtsLog.w(TAG, "installer missing: " + e.getMessage());
            toast(mActivity.getString(R.string.update_no_installer));
        }
    }

    /** 提示去系统设置里允许安装未知应用 */
    private void showInstallPermissionDialog() {
        if (isGone()) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(mActivity)
                .setTitle(R.string.update_permission_title)
                .setMessage(R.string.update_permission_body)
                .setPositiveButton(R.string.update_go_settings, (d, w) -> openInstallSettings())
                .setNegativeButton(R.string.update_later, null)
                .create();
        dialog.show();
        UiStyle.styleDialog(dialog, palette());
    }

    /** 跳到本应用的「安装未知应用」设置页 */
    private void openInstallSettings() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + mActivity.getPackageName()));
        try {
            mActivity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            TtsLog.w(TAG, "unknown source settings missing: " + e.getMessage());
            toast(mActivity.getString(R.string.update_permission_body));
        }
    }

    /** 回到页面时，授权已给就继续安装刚才下载的包 */
    public void onResume() {
        if (mPendingApk == null || !mPendingApk.exists()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !mActivity.getPackageManager().canRequestPackageInstalls()) {
            return;
        }
        File apk = mPendingApk;
        mPendingApk = null;
        installApk(apk);
    }

    /** 页面销毁时中断下载并收掉进度框 */
    public void onDestroy() {
        if (mDownloader != null) {
            mDownloader.cancel();
        }
        if (mProgressDialog != null) {
            mProgressDialog.dismiss();
            mProgressDialog = null;
        }
        mMain.removeCallbacksAndMessages(null);
    }

    /** 当前安装包的版本名 */
    private String currentVersion() {
        try {
            PackageInfo info = mActivity.getPackageManager()
                    .getPackageInfo(mActivity.getPackageName(), 0);
            return info.versionName == null ? "0" : info.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "0";
        }
    }

    /** 更新说明截断到上限 */
    private static String trimNotes(String notes) {
        String text = notes == null ? "" : notes.trim();
        if (text.length() <= MAX_NOTES_CHARS) {
            return text;
        }
        return text.substring(0, MAX_NOTES_CHARS) + "…";
    }

    /** 页面是否已经销毁 */
    private boolean isGone() {
        return mActivity.isFinishing() || mActivity.isDestroyed();
    }

    /** 当前主题配色 */
    private Theme.Palette palette() {
        return new ReaderSettings(mActivity).palette();
    }

    private void toast(String message) {
        Toast.makeText(mActivity, message, Toast.LENGTH_LONG).show();
    }
}

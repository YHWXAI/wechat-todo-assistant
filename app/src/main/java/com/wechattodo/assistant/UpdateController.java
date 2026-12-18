package com.wechattodo.assistant;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.function.BooleanSupplier;

import org.json.JSONException;

final class UpdateController {
    private final Activity activity;
    private final UpdateDownloadView downloadView;
    private final Button check;
    private final Button install;
    private final BooleanSupplier settingsVisible;
    private boolean waitingForPermission;
    private boolean checkedOnStart;

    UpdateController(Activity activity, UpdateDownloadView downloadView, Button check, Button install,
                     BooleanSupplier settingsVisible) {
        this.activity = activity;
        this.downloadView = downloadView;
        this.check = check;
        this.install = install;
        this.settingsVisible = settingsVisible;
        check.setOnClickListener(view -> check(true));
        install.setOnClickListener(view -> launchInstaller());
    }

    void onResume() {
        install.setVisibility(UpdateApkProvider.updateFile(activity).isFile() ? View.VISIBLE : View.GONE);
        if (waitingForPermission) {
            waitingForPermission = false;
            if (settingsVisible.getAsBoolean() && activity.getPackageManager().canRequestPackageInstalls()
                    && install.getVisibility() == View.VISIBLE) {
                launchInstaller();
            }
        }
        if (!checkedOnStart) {
            checkedOnStart = true;
            if (install.getVisibility() != View.VISIBLE) {
                check(false);
            } else {
                downloadView.showMessage("新版已下载，可直接安装");
            }
        }
    }

    private void check(boolean download) {
        setBusy(true);
        downloadView.showMessage(activity.getString(R.string.checking_update));
        new Thread(() -> {
            try {
                AppUpdates.Release release = AppUpdates.latest();
                if (release == null) {
                    finish("暂无新版本", false);
                    return;
                }
                UpdateTransfer transfer = AppUpdates.transfer(activity.getApplicationContext(), release,
                        (delta, bytes, total) -> activity.runOnUiThread(() -> {
                            if (isActive()) {
                                downloadView.showDownloaded(release.version(), delta, bytes, total);
                            }
                        }));
                if (!download && !transfer.pending()) {
                    finish("发现新版本 " + release.version(), false);
                    return;
                }
                try {
                    AppUpdates.download(activity.getApplicationContext(), release, transfer);
                    finish("新版已下载，签名验证通过", download);
                } catch (UpdateTransfer.InsufficientSpace noSpace) {
                    finish("存储空间不足，请清理后继续下载", false);
                } catch (UpdateTransfer.InvalidAsset invalid) {
                    finish("安装包校验失败，请重新下载", false);
                } catch (AppUpdates.UpdateFailure invalid) {
                    finish(invalid.getMessage(), false);
                } catch (IOException interrupted) {
                    finish(transfer.pending() ? "下载中断，点击下方按钮继续下载" : "下载失败，请稍后重试", false);
                }
            } catch (AppUpdates.UpdateFailure failure) {
                finish(failure.getMessage(), false);
            } catch (IOException failure) {
                finish("连接失败，请检查网络后重试", false);
            } catch (JSONException | GeneralSecurityException | PackageManager.NameNotFoundException failure) {
                finish("更新信息校验失败，请稍后重试", false);
            }
        }, "app-update").start();
    }

    private void finish(String message, boolean downloaded) {
        activity.runOnUiThread(() -> {
            if (!isActive()) {
                return;
            }
            setBusy(false);
            downloadView.showMessage(message);
            if (UpdateApkProvider.updateFile(activity).isFile()) {
                install.setVisibility(View.VISIBLE);
            }
            if (downloaded && settingsVisible.getAsBoolean() && activity.hasWindowFocus()) {
                launchInstaller();
            }
        });
    }

    private void launchInstaller() {
        if (!UpdateApkProvider.updateFile(activity).isFile()) {
            install.setVisibility(View.GONE);
            downloadView.showMessage("安装包已清理，请重新下载");
            return;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            new ThemeUi.Builder(activity)
                    .setTitle("允许安装此来源的更新")
                    .setMessage("请允许刺猬待办安装应用，返回后再确认更新。")
                    .setNegativeButton("稍后", null)
                    .setPositiveButton("打开设置", (dialog, which) -> {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())));
                            waitingForPermission = true;
                        } catch (ActivityNotFoundException | SecurityException unavailable) {
                            toast("无法打开安装权限设置。");
                        }
                    }).show();
            return;
        }

        Intent request = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(UpdateApkProvider.updateUri(activity), UpdateApkProvider.MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ResolveInfo handler = activity.getPackageManager().resolveActivity(request,
                PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY);
        if (handler == null || handler.activityInfo == null) {
            toast("找不到安卓系统安装器。");
            return;
        }
        request.setClassName(handler.activityInfo.packageName, handler.activityInfo.name);
        try {
            activity.startActivity(request);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            toast("安卓系统未能打开安装器，请检查安装设置。");
        }
    }

    private void setBusy(boolean busy) {
        ThemeUi.button(check, !busy);
        check.setEnabled(!busy);
        install.setEnabled(!busy);
    }

    private boolean isActive() {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
    }
}

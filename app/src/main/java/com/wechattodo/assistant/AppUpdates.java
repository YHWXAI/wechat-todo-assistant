package com.wechattodo.assistant;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class AppUpdates {
    private static final URI CHANNEL = URI.create("https://todo-api.yhwxai1.com/updates/");
    private static final String ASSET = "WeChatTodo-debug.apk";
    private static final int MAX_MANIFEST_BYTES = 4096;
    private static final int MAX_APK_BYTES = 64 * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("v?(\\d{1,6})\\.(\\d{1,6})(?:\\.(\\d{1,6}))?");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");

    private AppUpdates() {}

    static final class UpdateFailure extends IOException {
        UpdateFailure(String message) {
            super(message);
        }
    }

    record Release(String version, long size, String digest, UpdateTransfer.Patch patch) {}

    static Release latest() throws IOException, JSONException {
        // The version manifest changes in place, while each version's APK has an immutable URL.
        URI manifest = CHANNEL.resolve("updates.json?check=" + System.currentTimeMillis());
        HttpsURLConnection connection = open(manifest);
        connection.setRequestProperty("Cache-Control", "no-cache, no-store, max-age=0");
        try {
            requireSuccess(connection.getResponseCode(), "读取版本信息");
            byte[] json;
            try (InputStream input = connection.getInputStream()) {
                json = input.readNBytes(MAX_MANIFEST_BYTES + 1);
            }
            if (json.length > MAX_MANIFEST_BYTES) {
                throw new UpdateFailure("版本信息超过大小限制。");
            }
            return parseRelease(new JSONObject(new String(json, StandardCharsets.UTF_8)), BuildConfig.VERSION_NAME);
        } finally {
            connection.disconnect();
        }
    }

    static Release parseRelease(JSONObject json, String installed) throws JSONException, IOException {
        String tag = json.getString("version");
        if (!tag.startsWith("v")) {
            throw new UpdateFailure("版本信息缺少版本标签。");
        }
        if (compareVersions(tag, installed) <= 0) {
            return null;
        }
        long size = json.getLong("size");
        String digest = json.getString("digest");
        if (size <= 0 || size > MAX_APK_BYTES || !DIGEST.matcher(digest).matches()) {
            throw new UpdateFailure("发布的 APK 缺少有效的大小或 SHA-256 校验值。");
        }
        return new Release(tag, size, digest, patchFor(json.optJSONArray("patches"), installed, size));
    }

    private static UpdateTransfer.Patch patchFor(JSONArray patches, String installed, long fullSize) {
        String from = installed.startsWith("v") ? installed : "v" + installed;
        for (int i = 0; patches != null && i < patches.length(); i++) {
            JSONObject item = patches.optJSONObject(i);
            if (item == null || !from.equals(item.optString("from"))) {
                continue;
            }
            String base = item.optString("base");
            String digest = item.optString("digest");
            long size = item.optLong("size", -1);
            if (size > 0 && size < fullSize && DIGEST.matcher(base).matches()
                    && DIGEST.matcher(digest).matches()) {
                return new UpdateTransfer.Patch(base,
                        new UpdateTransfer.Asset("from-" + from + ".hdp", size, digest));
            }
        }
        return null;
    }

    static UpdateTransfer transfer(Context context, Release release, UpdateTransfer.Progress progress) {
        return new UpdateTransfer(new File(context.getNoBackupFilesDir(), "updates"),
                new UpdateTransfer.Asset(ASSET, release.size(), release.digest()), release.patch(),
                name -> open(CHANNEL.resolve(release.version() + "/" + name)), progress);
    }

    // Activity recreation must not start a second writer to the same partial file.
    static synchronized void download(Context context, Release release, UpdateTransfer transfer)
            throws IOException, GeneralSecurityException, PackageManager.NameNotFoundException {
        File output = UpdateApkProvider.updateFile(context);
        if (output.isFile() && UpdateTransfer.matches(output, release.digest())
                && verifiedUpdate(context, output) != null) {
            return;
        }
        File candidate = transfer.prepare(new File(context.getApplicationInfo().sourceDir));
        try {
            PackageInfo apk = verifiedUpdate(context, candidate);
            if (apk == null || compareVersions(apk.versionName, release.version()) != 0) {
                transfer.clear();
                throw new UpdateFailure("安装包的应用名、签名或版本与发布信息不符。");
            }
            Files.move(candidate.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            transfer.clear();
        } finally {
            Files.deleteIfExists(candidate.toPath());
        }
    }

    static PackageInfo verifiedUpdate(Context context, File file) throws PackageManager.NameNotFoundException {
        if (!file.isFile()) {
            return null;
        }
        PackageManager manager = context.getPackageManager();
        PackageManager.PackageInfoFlags flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo installed = manager.getPackageInfo(context.getPackageName(), flags);
        PackageInfo apk = manager.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (apk == null || !installed.packageName.equals(apk.packageName)
                || apk.getLongVersionCode() <= installed.getLongVersionCode()
                || apk.signingInfo == null || installed.signingInfo == null) {
            return null;
        }
        Signature[] installedSigners = installed.signingInfo.getApkContentsSigners();
        Signature[] newSigners = apk.signingInfo.getApkContentsSigners();
        return installedSigners.length == 1 && Arrays.equals(installedSigners, newSigners) ? apk : null;
    }

    private static HttpsURLConnection open(URI uri) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(20_000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "WeChatTodo-Android");
        return connection;
    }

    private static void requireSuccess(int status, String step) throws IOException {
        if (status == 200) {
            return;
        }
        throw new UpdateFailure(step + "失败（HTTP " + status + "）。请稍后重试。");
    }

    private static int compareVersions(String first, String second) throws IOException {
        Matcher left = VERSION.matcher(first == null ? "" : first);
        Matcher right = VERSION.matcher(second == null ? "" : second);
        if (!left.matches() || !right.matches()) {
            throw new UpdateFailure("版本标签应为 v0.2 或 v0.2.1 这样的格式。");
        }
        for (int i = 1; i <= 3; i++) {
            int a = left.group(i) == null ? 0 : Integer.parseInt(left.group(i));
            int b = right.group(i) == null ? 0 : Integer.parseInt(right.group(i));
            if (a != b) {
                return Integer.compare(a, b);
            }
        }
        return 0;
    }
}

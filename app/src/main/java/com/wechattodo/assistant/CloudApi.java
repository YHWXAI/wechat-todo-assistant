package com.wechattodo.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class CloudApi {
    private static final String TOKEN_KEY = "hedge.cloud.session.v1";
    private static final int MAX_PHOTO = 4 << 20;
    private static final int MAX_JSON = 7 << 20;
    static final String PHONE = "phone";
    static final String ENABLED = "sync_enabled";
    static final String NOTES = "sync_notes";

    private CloudApi() {}

    static boolean configured(Context context) {
        return !BuildConfig.CLOUD_ORIGIN.isEmpty() && (!BuildConfig.ACCOUNT_PREVIEW
                || (BuildConfig.DEBUG && context.getPackageName().equals("com.wechattodo.assistant.accountqa")));
    }

    static SharedPreferences state(Context context) {
        return context.getSharedPreferences("cloud_account", Context.MODE_PRIVATE);
    }

    static String phone(Context context) {
        return state(context).getString(PHONE, "");
    }

    static String token(Context context) {
        String ciphertext = state(context).getString("token", "");
        if (ciphertext.isEmpty()) return null;
        try {
            return NoteCipher.open(TOKEN_KEY, false).read(0, "session",
                    Base64.decode(ciphertext, Base64.NO_WRAP));
        } catch (RuntimeException error) {
            return null;
        }
    }

    static void saveSession(Context context, String phone, String token) throws IOException {
        String old = phone(context);
        if (!old.isEmpty() && !old.equals(phone)) throw new IOException("请使用这台手机原来的登录号码");
        byte[] encrypted = NoteCipher.open(TOKEN_KEY, true).seal(0, "session", token);
        if (!state(context).edit().putString(PHONE, phone)
                .putString("token", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) {
            throw new IOException("登录状态保存失败");
        }
    }

    static JSONObject json(String method, String path, String token, JSONObject body) throws Exception {
        byte[] request = body == null ? null : body.toString().getBytes(StandardCharsets.UTF_8);
        return new JSONObject(new String(exchange(method, path, token, "application/json", request, MAX_JSON),
                StandardCharsets.UTF_8));
    }

    // One immutable generation for an entire transfer, including attachment retries.
    record Backup(String token, long epoch) {
        JSONObject records(long after) throws Exception {
            return json("GET", "/v1/records?epoch=" + epoch + "&after=" + after, token, null);
        }

        JSONObject put(String id, JSONObject data) throws Exception {
            return json("PUT", "/v1/records/" + id + "?epoch=" + epoch, token, data);
        }

        void uploadPhoto(String id, byte[] data) throws IOException {
            if (data.length > MAX_PHOTO) throw new IOException("图片太大，暂未同步");
            exchange("PUT", "/v1/photos/" + id + "?epoch=" + epoch, token, "image/webp", data, 1024);
        }

        byte[] downloadPhoto(String id) throws IOException {
            return exchange("GET", "/v1/photos/" + id + "?epoch=" + epoch, token, null, null, MAX_PHOTO);
        }
    }

    private static byte[] exchange(String method, String path, String token, String type, byte[] body, int limit)
            throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(BuildConfig.CLOUD_ORIGIN + path).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(15000);
        connection.setRequestMethod(method);
        if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (body != null) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                connection.setRequestProperty("Content-Type", type);
                try (var out = connection.getOutputStream()) { out.write(body); }
            }
            int status = connection.getResponseCode();
            if (status != 200) throw new HttpError(status);
            try (var stream = connection.getInputStream()) {
                var result = new ByteArrayOutputStream();
                var chunk = new byte[16384];
                for (int n; (n = stream.read(chunk)) >= 0;) {
                    if (result.size() + n > limit) throw new IOException("云端响应过大");
                    result.write(chunk, 0, n);
                }
                return result.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    static final class HttpError extends IOException {
        final int status;
        HttpError(int status) {
            super("HTTP " + status);
            this.status = status;
        }
    }
}

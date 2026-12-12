package com.wechattodo.assistant;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import static com.wechattodo.assistant.ThemeUi.dp;

/** Sign-in and sync settings for the configured cloud service. */
public final class AccountActivity extends Activity {
    private static final String DEMO_PHONE = "13800008000";
    private static final String CONTINUE_INTENT = "continue_intent";
    private static final String REVERIFY = "reverify";
    private static final String LOCAL_ONLY = "未开启时，所有内容仅保存在本机，无云端备份。";
    private boolean enteringCode;
    private String phone = "";

    static boolean requireLogin(Activity host, Intent original) {
        if (!CloudApi.configured(host) || CloudApi.token(host) != null) return false;
        host.startActivity(new Intent(host, AccountActivity.class)
                .putExtra(CONTINUE_INTENT, new Intent(original)));
        return true;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!CloudApi.configured(this)) {
            finish();
            return;
        }
        if (!getIntent().getBooleanExtra(REVERIFY, false) && CloudApi.token(this) != null) {
            continueToApp();
            return;
        }
        phone = state != null ? state.getString("phone", "") : CloudApi.phone(this);
        enteringCode = state != null && state.getBoolean("entering_code");
        showForm();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("entering_code", enteringCode);
        state.putString("phone", phone);
    }

    private void showForm() {
        ScrollView root = new ScrollView(this);
        root.setFillViewport(true);
        root.setBackgroundColor(SoftSurface.BG);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            var keyboard = insets.getInsets(WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });
        LinearLayout page = column(this);
        page.setPadding(dp(this, 20), dp(this, 12), dp(this, 20), dp(this, 24));
        root.addView(page);
        PageHeader header = new PageHeader(this);
        if (enteringCode) ThemeUi.addBack(header, "返回手机号", () -> {
            enteringCode = false;
            showForm();
        });
        header.title(text(this, enteringCode ? "输入验证码" : "登录刺猬待办", 23, true));
        add(page, header, 0);

        LinearLayout form = card(this);
        add(page, form, 22);
        add(form, text(this, enteringCode ? "短信验证码" : "手机号码", 15, false), 0);
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setTextSize(17);
        field.setTextColor(SoftSurface.INK);
        field.setPadding(dp(this, 14), 0, dp(this, 14), 0);
        field.setMinHeight(dp(this, 48));
        field.setBackground(new SoftSurface(field, 14, true));
        field.setContentDescription(enteringCode ? "短信验证码" : "手机号码");
        field.setInputType(enteringCode ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_PHONE);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(enteringCode ? 6 : 11)});
        if (enteringCode) field.setHint("输入 6 位验证码");
        else field.setText(phone.isEmpty() && BuildConfig.ACCOUNT_PREVIEW ? DEMO_PHONE : phone);
        if (!enteringCode && !CloudApi.phone(this).isEmpty()) field.setEnabled(false);
        add(form, field, 8);

        String sent = BuildConfig.ACCOUNT_PREVIEW ? "测试验证码为 123456。" : "验证码已发送至 " + masked(phone);
        TextView hint = text(this, enteringCode ? sent : "首次验证手机号后自动注册账号。", 13, false);
        hint.setTextColor(ThemeUi.MUTED_TEXT);
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(form, hint, 10);
        if (BuildConfig.ACCOUNT_PREVIEW) {
            TextView disclosure = text(this, "独立测试版 · 使用测试验证码", 13, false);
            disclosure.setTextColor(ThemeUi.MUTED_TEXT);
            disclosure.setGravity(Gravity.CENTER);
            add(page, disclosure, 14);
        }

        Button submit = new Button(this);
        submit.setText(enteringCode ? "验证并登录" : "获取短信验证码");
        ThemeUi.button(submit, true);
        add(form, submit, 18);
        submit.setOnClickListener(view -> {
            String value = field.getText().toString().strip();
            boolean verifying = enteringCode;
            if (verifying ? !value.matches("[0-9]{6}") : !value.matches("1[3-9][0-9]{9}")) {
                error(hint, verifying ? "请输入 6 位短信验证码" : "请输入正确的大陆手机号");
                return;
            }
            String number = verifying ? phone : value;
            submit.setEnabled(false);
            CloudSync.IO.execute(() -> {
                try {
                    var request = new JSONObject().put("phone", number);
                    if (verifying) request.put("code", value);
                    var result = CloudApi.json("POST", verifying ? "/v1/auth/verify" : "/v1/auth/sms",
                            null, request);
                    if (verifying) CloudApi.saveSession(this, number, result.getString("token"));
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || !submit.isAttachedToWindow()) return;
                        if (verifying) {
                            CloudApi.state(this).edit().remove(CloudSync.STATUS).apply();
                            continueToApp();
                        } else {
                            phone = number;
                            enteringCode = true;
                            showForm();
                        }
                    });
                } catch (Exception failure) {
                    String message = failure instanceof CloudApi.HttpError http ? switch (http.status) {
                        case 429 -> "请求频繁，请稍后重试";
                        case 400 -> verifying ? "验证码错误或已过期" : "请检查手机号码";
                        case 502 -> "短信暂时无法发送，请稍后重试";
                        default -> "暂时无法连接服务，请稍后重试";
                    } : "暂时无法连接服务，请稍后重试";
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || !submit.isAttachedToWindow()) return;
                        submit.setEnabled(true);
                        error(hint, message);
                    });
                }
            });
        });
        page.setFocusableInTouchMode(true);
        page.requestFocus();
        setContentView(root);
        var bars = getWindow().getInsetsController();
        if (bars != null) {
            int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            bars.setSystemBarsAppearance(lightBars, lightBars);
        }
    }

    private void continueToApp() {
        if (getIntent().getBooleanExtra(REVERIFY, false)) {
            CloudSync.schedule(this);
            finish();
            return;
        }
        Intent original = getIntent().getParcelableExtra(CONTINUE_INTENT, Intent.class);
        Intent next = original == null ? new Intent() : new Intent(original);
        next.setClass(this, MainActivity.class);
        next.setFlags(next.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
        startActivity(next);
        finish();
    }

    private static String masked(String phone) {
        return phone.length() == 11 ? phone.substring(0, 3) + " **** " + phone.substring(7) : phone;
    }

    private static void error(TextView hint, String value) {
        hint.setText(value);
        hint.setTextColor(ThemeUi.RED);
    }

    static void addSettings(Activity host, LinearLayout page, TextView entryState) {
        LinearLayout profile = card(host);
        add(page, profile, 6);
        add(profile, text(host, "手机号码", 16, true), 0);
        add(profile, text(host, masked(CloudApi.phone(host)), 15, false), 5);

        LinearLayout cloud = card(host);
        add(page, cloud, 16);
        Switch toggle = new Switch(host);
        toggle.setText("云端同步");
        toggle.setTextSize(16);
        toggle.setTextColor(SoftSurface.INK);
        toggle.setThumbTintList(ColorStateList.valueOf(0xfffafcf9));
        toggle.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ThemeUi.OLIVE, 0xffc7d0ca}));
        toggle.setMinHeight(dp(host, 48));
        add(cloud, toggle, 0);
        TextView hint = text(host, LOCAL_ONLY, 14, false);
        hint.setTextColor(ThemeUi.MUTED_TEXT);
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(cloud, hint, 4);
        Button syncNow = new Button(host);
        syncNow.setText("立即同步");
        ThemeUi.button(syncNow, false);
        add(cloud, syncNow, 12);

        Button restore = new Button(host);
        restore.setText("恢复云端内容");
        ThemeUi.button(restore, false);
        add(page, restore, 16);

        Button verify = new Button(host);
        verify.setText("重新验证手机号");
        ThemeUi.button(verify, false);
        add(page, verify, 12);
        verify.setOnClickListener(view -> host.startActivity(
                new Intent(host, AccountActivity.class).putExtra(REVERIFY, true)));

        SharedPreferences state = CloudApi.state(host);
        Runnable render = () -> {
            boolean enabled = state.getBoolean(CloudApi.ENABLED, false);
            toggle.setChecked(enabled);
            entryState.setText(enabled ? "已开启" : "未开启");
            syncNow.setVisibility(enabled ? View.VISIBLE : View.GONE);
            if (enabled) {
                String status = state.getString(CloudSync.STATUS, "待同步");
                hint.setText(host.getString(state.getBoolean(CloudApi.NOTES, false)
                        ? R.string.cloud_status_with_notes : R.string.cloud_status_local_notes, status));
            } else if (state.getBoolean("ever_backed_up", false)) {
                hint.setText("关闭后，新改动仅保存在本机。此前已同步的内容仍可恢复。");
            } else {
                hint.setText(LOCAL_ONLY);
            }
            verify.setVisibility(state.getString(CloudSync.STATUS, "").contains("登录已到期") ? View.VISIBLE : View.GONE);
        };
        SharedPreferences.OnSharedPreferenceChangeListener observer = (preferences, key) -> render.run();
        page.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                state.registerOnSharedPreferenceChangeListener(observer);
                render.run();
            }
            @Override public void onViewDetachedFromWindow(View view) {
                state.unregisterOnSharedPreferenceChangeListener(observer);
            }
        });
        toggle.setOnClickListener(view -> {
            if (!toggle.isChecked()) {
                state.edit().putBoolean(CloudApi.ENABLED, false).apply();
                CloudSync.cancel(host);
                render.run();
                return;
            }
            toggle.setChecked(false);
            var includeNotes = new android.widget.CheckBox(host);
            includeNotes.setText("同时同步笔记和笔记图片");
            includeNotes.setChecked(state.getBoolean(CloudApi.NOTES, false));
            var options = column(host);
            options.setPadding(dp(host, 24), 0, dp(host, 24), dp(host, 8));
            add(options, text(host, "待办、固定提醒和关联图片将同步到云端。", 14, false), 4);
            add(options, includeNotes, 8);
            new ThemeUi.Builder(host).setTitle("开启云端同步").setView(options)
                    .setNegativeButton("取消", null)
                    .setPositiveButton("开启", (dialog, button) -> {
                        state.edit().putBoolean(CloudApi.ENABLED, true)
                                .putBoolean(CloudApi.NOTES, includeNotes.isChecked()).putString(CloudSync.STATUS, "待同步").apply();
                        CloudSync.schedule(host);
                        render.run();
                    }).show();
        });
        syncNow.setOnClickListener(view -> runSync(host, syncNow, false, render));
        restore.setOnClickListener(view -> showRestore(host, restore, render));
        render.run();
    }

    private static void showRestore(Activity host, Button action, Runnable render) {
        action.setEnabled(false);
        var context = host.getApplicationContext();
        CloudSync.IO.execute(() -> {
            try {
                var summary = CloudApi.json("GET", "/v1/records/summary", CloudApi.token(context), null);
                int tasks = summary.getInt("task");
                int repeats = summary.getInt("repeat");
                int notes = summary.getInt("note");
                if (tasks + repeats + notes > 0) {
                    CloudApi.state(context).edit().putBoolean("ever_backed_up", true).apply();
                }
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed()) return;
                    action.setEnabled(true);
                    var dialog = new ThemeUi.Builder(host).setTitle("恢复云端内容");
                    if (tasks + repeats + notes == 0) {
                        dialog.setMessage("这个账号暂无可恢复的云端内容。").setPositiveButton("知道了", null);
                    } else {
                        dialog.setMessage(host.getString(R.string.cloud_restore_summary, tasks, repeats, notes))
                                .setNegativeButton("取消", null)
                                .setPositiveButton("恢复", (window, button) -> runSync(host, action, true, render));
                    }
                    dialog.show();
                });
            } catch (Exception failure) {
                boolean expired = failure instanceof CloudApi.HttpError http && http.status == 401;
                if (expired) CloudApi.state(context).edit().putString(CloudSync.STATUS, "登录已到期，请重新验证").apply();
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed()) return;
                    action.setEnabled(true);
                    android.widget.Toast.makeText(host, expired ? "登录已到期，请重新验证" : "暂时无法读取云端内容",
                            android.widget.Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private static void runSync(Activity host, Button action, boolean restore, Runnable render) {
        action.setEnabled(false);
        Context context = host.getApplicationContext();
        CloudSync.IO.execute(() -> {
            String message;
            try {
                var result = CloudSync.run(context, restore);
                if (result.conflict()) message = "存在同步冲突，本机内容已保留";
                else message = restore ? (result.changed() == 0 ? "没有新的云端内容可恢复"
                        : "已恢复 " + result.changed() + " 项，请检查提醒权限") : "已同步";
                if (!restore && CloudSync.enabled(context)) {
                    CloudApi.state(context).edit().putBoolean("ever_backed_up", true)
                            .putString(CloudSync.STATUS, message).apply();
                }
            } catch (Exception failure) {
                boolean unauthorized = failure instanceof CloudApi.HttpError http && http.status == 401;
                message = unauthorized ? "登录已到期，请重新验证" : (restore ? "恢复未完成，请检查网络后重试" : "同步未完成，请联网后重试");
                CloudApi.state(context).edit().putString(CloudSync.STATUS, message).apply();
            }
            String resultText = message;
            host.runOnUiThread(() -> {
                if (host.isFinishing() || host.isDestroyed()) return;
                action.setEnabled(true);
                render.run();
                android.widget.Toast.makeText(host, resultText, android.widget.Toast.LENGTH_LONG).show();
            });
        });
    }

    private static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setClipChildren(false);
        layout.setClipToPadding(false);
        return layout;
    }

    private static LinearLayout card(Context context) {
        LinearLayout card = column(context);
        card.setBackground(new SoftSurface(card, 22, false));
        int padding = dp(context, 16);
        card.setPadding(padding, padding, padding, padding);
        return card;
    }

    private static TextView text(Context context, String value, int size, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(SoftSurface.INK);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private static void add(LinearLayout parent, View view, int top) {
        var layout = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        layout.topMargin = dp(parent.getContext(), top);
        parent.addView(view, layout);
    }
}

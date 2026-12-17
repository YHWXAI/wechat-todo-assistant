package com.wechattodo.assistant;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;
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
    private static final String LOCAL_ONLY = "仅保存在本机，尚无云端备份。可点「立即同步」备份一次。";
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
        ThemeUi.field(field);
        field.setTextSize(17);
        field.setPadding(dp(this, 14), 0, dp(this, 14), 0);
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
                            if (getIntent().getBooleanExtra(REVERIFY, false)) continueToApp();
                            else {
                                field.setEnabled(false);
                                submit.setText("正在检查云端内容…");
                                showRestore(this, submit, this::continueToApp);
                            }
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
        toggle.setText("自动同步");
        toggle.setTextSize(16);
        toggle.setTextColor(SoftSurface.INK);
        ThemeUi.styleSwitch(toggle);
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

        Button clear = new Button(host);
        clear.setText("清空云端数据");
        ThemeUi.button(clear, false);
        clear.setTextColor(ThemeUi.buttonText(ThemeUi.RED));
        add(page, clear, 12);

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
            boolean synced = state.getLong(CloudSync.LAST_SYNC, 0) > 0 || state.getBoolean("ever_backed_up", false);
            entryState.setText(enabled ? "自动同步" : synced ? "手动同步" : "仅本机");
            if (enabled) {
                String status = state.getString(CloudSync.STATUS, "待同步");
                hint.setText(host.getString(state.getBoolean(CloudApi.NOTES, false)
                        ? R.string.cloud_status_with_notes : R.string.cloud_status_local_notes, status));
            } else if (state.getLong(CloudSync.LAST_SYNC, 0) > 0) {
                String time = android.text.format.DateFormat.format("MM月dd日 HH:mm",
                        state.getLong(CloudSync.LAST_SYNC, 0)).toString();
                hint.setText(host.getString(R.string.cloud_manual_last, time));
            } else if (state.getBoolean("ever_backed_up", false)) {
                hint.setText("云端已有备份。需要时点「立即同步」更新。");
            } else if (CloudSync.CLEARED.equals(state.getString(CloudSync.STATUS, ""))) {
                hint.setText(R.string.cloud_cleared_hint);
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
            showSyncOptions(host, toggle, true, (notes, epoch) -> {
                state.edit().putBoolean(CloudApi.ENABLED, true).putBoolean(CloudApi.NOTES, notes)
                        .putString(CloudSync.STATUS, "待同步").apply();
                CloudSync.changed(host);
            });
        });
        syncNow.setOnClickListener(view -> {
            if (CloudSync.enabled(host)) {
                runAction(host, syncNow, context -> CloudSync.sync(context, false).message(), render);
            } else {
                showSyncOptions(host, syncNow, false, (notes, epoch) -> {
                    toggle.setEnabled(false);
                    restore.setEnabled(false);
                    clear.setEnabled(false);
                    runAction(host, syncNow, context -> {
                        try {
                            var result = CloudSync.syncOnce(context, notes, epoch);
                            if (result.conflict()) return "存在同步冲突，本机内容已保留";
                            return notes ? "同步完成，已包含笔记" : "同步完成，未包含笔记";
                        } catch (Exception failure) {
                            return failureMessage(context, failure, "本次同步未完成，请手动重试");
                        }
                    }, () -> {
                        toggle.setEnabled(true);
                        restore.setEnabled(true);
                        clear.setEnabled(true);
                        render.run();
                    });
                });
            }
        });
        restore.setOnClickListener(view -> showRestore(host, restore, null));
        clear.setOnClickListener(view -> withSummary(host, clear, null, summary -> {
            if (summary.optLong("revision") == 0 && summary.optLong("photos") == 0) {
                toast(host, "云端暂无数据");
                return;
            }
            new ThemeUi.Builder(host).setTitle("清空云端数据？")
                    .setMessage(contents(summary) + "\n\n将永久删除此账号的全部云端数据和图片，无法恢复。各设备保留本机内容并停止同步。再次同步会重新上传本机内容。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认清空", (dialog, button) -> {
                        clear.setEnabled(false);
                        CloudSync.IO.execute(() -> {
                            String message;
                            try {
                                CloudSync.clearCloud(host.getApplicationContext(), summary);
                                message = CloudSync.CLEARED;
                            } catch (Exception failure) {
                                message = failureMessage(host, failure, "未能确认清空结果，请联网后重新查看");
                            }
                            String result = message;
                            host.runOnUiThread(() -> {
                                if (host.isFinishing() || host.isDestroyed()) return;
                                clear.setEnabled(true);
                                toast(host, result);
                            });
                        });
                    }).show();
        }));
        render.run();
    }

    private static void showSyncOptions(Activity host, View action, boolean automatic,
                                        java.util.function.BiConsumer<Boolean, Long> confirm) {
        withSummary(host, action, null, summary -> {
            var state = CloudApi.state(host);
            var includeNotes = new android.widget.CheckBox(host);
            includeNotes.setText("同时同步笔记、分类和图片");
            includeNotes.setChecked(automatic && state.getBoolean(CloudApi.NOTES, false));
            var options = column(host);
            options.setPadding(dp(host, 24), 0, dp(host, 24), dp(host, 8));
            String scope = "同步待办、固定提醒、快递、倒计时、关联图片和个性化设置（含群名和昵称）。删除操作也会同步。";
            if (CloudSync.CLEARED.equals(state.getString(CloudSync.STATUS, ""))) {
                scope = "云端已清空，继续会重新上传本机内容。\n" + scope;
            }
            add(options, text(host, scope, 14, false), 4);
            add(options, includeNotes, 8);
            new ThemeUi.Builder(host).setTitle(automatic ? "开启自动同步" : "仅同步这一次")
                    .setView(options).setNegativeButton("取消", null)
                    .setPositiveButton(automatic ? "开启" : "同步一次", (dialog, button) ->
                            confirm.accept(includeNotes.isChecked(), summary.optLong("epoch"))).show();
        });
    }

    private static String contents(JSONObject summary) {
        var parts = new java.util.ArrayList<String>();
        for (String key : new String[]{"task", "repeat", "parcel", "timer", "note", "category", "settings", "photos"}) {
            int count = summary.optInt(key);
            if (count == 0) continue;
            parts.add(switch (key) {
                case "task" -> "待办 " + count + " 项";
                case "repeat" -> "固定提醒 " + count + " 项";
                case "parcel" -> "快递待取 " + count + " 件";
                case "timer" -> "倒计时 " + count + " 个";
                case "note" -> "笔记 " + count + " 条";
                case "category" -> "笔记分类 " + count + " 个";
                case "settings" -> "个性化设置 " + count + " 项";
                default -> "图片 " + count + " 张";
            });
        }
        return String.join("、", parts);
    }

    private static void toast(Activity host, String message) {
        android.widget.Toast.makeText(host, message, android.widget.Toast.LENGTH_LONG).show();
    }

    private static String failureMessage(Context context, Exception failure, String fallback) {
        if (failure instanceof CloudApi.HttpError http) {
            if (http.status == 401) {
                String message = "登录已到期，请重新验证";
                CloudApi.state(context).edit().putString(CloudSync.STATUS, message).apply();
                return message;
            }
            if (http.status == 409 || http.status == 412) return "云端内容已变化，请重新查看";
        }
        return fallback;
    }

    private static boolean hasContent(JSONObject summary) {
        for (String key : new String[]{"task", "repeat", "note", "category", "parcel", "timer", "settings"}) {
            if (summary.optInt(key) > 0) return true;
        }
        return false;
    }

    private static void withSummary(Activity host, View action, Runnable onFailure,
                                    java.util.function.Consumer<JSONObject> callback) {
        action.setEnabled(false);
        var context = host.getApplicationContext();
        CloudSync.IO.execute(() -> {
            try {
                var summary = CloudSync.summary(context);
                CloudApi.state(context).edit().putBoolean("ever_backed_up", hasContent(summary)).apply();
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed()) return;
                    action.setEnabled(true);
                    callback.accept(summary);
                });
            } catch (Exception failure) {
                String message = failureMessage(context, failure, "暂时无法读取云端内容");
                host.runOnUiThread(() -> {
                    if (host.isFinishing() || host.isDestroyed()) return;
                    action.setEnabled(true);
                    toast(host, message);
                    if (onFailure != null) onFailure.run();
                });
            }
        });
    }

    private static void showRestore(Activity host, Button action, Runnable afterLogin) {
        boolean firstLogin = afterLogin != null;
        withSummary(host, action, afterLogin, summary -> {
            if (!hasContent(summary)) {
                if (firstLogin) afterLogin.run();
                else toast(host, "这个账号暂无可恢复的云端内容");
                return;
            }
            var dialog = new ThemeUi.Builder(host).setTitle(firstLogin ? "发现云端内容" : "恢复云端内容");
            dialog.setMessage(contents(summary) + "\n\n将与本机内容合并。已结束的倒计时不会重启。提醒权限需在本机开启。"
                    + (firstLogin ? "恢复后自动同步仍默认关闭。" : ""))
                    .setNegativeButton(firstLogin ? "暂不恢复" : "取消", (window, button) -> {
                        if (firstLogin) afterLogin.run();
                    })
                    .setPositiveButton("立即恢复", (window, button) -> {
                        if (firstLogin) action.setText("正在恢复…");
                        runAction(host, action, AccountActivity::restoreContent, firstLogin ? afterLogin : () -> {});
                    });
            if (firstLogin) dialog.setOnCancelListener(window -> afterLogin.run());
            dialog.show();
        });
    }

    private static String restoreContent(Context context) {
        try {
            var result = CloudSync.restore(context);
            if (result.conflict()) return "存在同步冲突，本机内容已保留";
            return result.changed() == 0 ? "没有新的云端内容可恢复"
                    : "已恢复 " + result.changed() + " 项，请检查提醒权限";
        } catch (Exception failure) {
            return failureMessage(context, failure, "恢复未完成，请检查网络后重试");
        }
    }

    private static void runAction(Activity host, Button action,
                                  java.util.function.Function<Context, String> operation, Runnable render) {
        action.setEnabled(false);
        CharSequence label = action.getText();
        if ("立即同步".contentEquals(label)) action.setText("正在同步…");
        Context context = host.getApplicationContext();
        CloudSync.IO.execute(() -> {
            String resultText = operation.apply(context);
            host.runOnUiThread(() -> {
                if (host.isFinishing() || host.isDestroyed()) return;
                action.setText(label);
                action.setEnabled(true);
                toast(host, resultText);
                render.run();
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

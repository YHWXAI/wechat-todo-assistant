package com.wechattodo.assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.wechattodo.assistant.MonitoringRules.App;
import com.wechattodo.assistant.MonitoringRules.Conversation;

import java.util.stream.Collectors;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class MonitoringActivity extends Activity {
    private static final int INK = SoftSurface.INK;
    private static final int SUBTLE = 0xFF475D55;
    private static final int GREEN = ThemeUi.GREEN;
    private MonitoringSettings settings;

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        settings = new MonitoringSettings(this);
        LinearLayout root = column();
        root.setBackgroundColor(SoftSurface.BG);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        PageHeader header = new PageHeader(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(12), dp(20), dp(8));
        ThemeUi.addBack(header, "返回设置", this::finish);
        TextView heading = label(getString(R.string.group_monitoring), 24, INK);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heading.setAccessibilityHeading(true);
        header.title(heading);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout page = column();
        page.setPadding(dp(20), 0, dp(20), dp(20));
        scroll.addView(page);
        add(page, label("微信群仅识别已添加群聊中明确 @ 你并交给你的任务，忽略 @所有人。",
                14, SUBTLE), 6);
        LinearLayout group=column();
        group.setBackground(new SoftSurface(group,23,false));
        group.setPadding(dp(16),dp(8),dp(16),dp(8));
        page.setClipToPadding(false);page.setClipChildren(false);
        add(page,group,18);
        for(App app:App.values())add(group,appCard(app),0);
        setContentView(root);
    }

    private LinearLayout appCard(App app) {
        LinearLayout card = column();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(label(app.label,16,INK),new LinearLayout.LayoutParams(0,-2,1));
        Button manage = button("", null);
        manage.setOnClickListener(view -> manage(app, manage));
        updateManage(app, manage);
        card.addView(manage);card.setOnClickListener(v->manage.performClick());
        return card;
    }

    private void updateManage(App app, Button manage) {
        int count = groups(app).size();
        manage.setText(count == 0 ? "添加群聊　›" : getString(R.string.managed_group_count,count));
        manage.setContentDescription(app.label + " · " + manage.getText());
    }

    private List<Conversation> groups(App app) {
        return settings.conversations(app).stream().filter(Conversation::group).collect(Collectors.toList());
    }

    private void manage(App app, Button button) {
        List<Conversation> entries = groups(app);
        if (entries.isEmpty()) {
            edit(app, button, null);
            return;
        }
        String[] labels = entries.stream().map(entry -> entry.title()
                + (entry.aliases().isEmpty() ? "" : "（" + String.join("、", entry.aliases()) + "）")).toArray(String[]::new);
        new ThemeUi.Builder(this).setTitle(app.label + "群聊")
                .setItems(labels, (view, which) -> edit(app, button, entries.get(which)))
                .setPositiveButton("添加群聊", (view, which) -> edit(app, button, null))
                .setNegativeButton("关闭", null).show();
    }

    private void edit(App app, Button button, Conversation previous) {
        LinearLayout fields = column();
        fields.setPadding(dp(22), dp(6), dp(22), dp(6));
        EditText title = new EditText(this);
        ThemeUi.field(title);title.setSingleLine(true);
        title.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        title.setHint("完整群名（与聊天标题一致）");
        title.setMinHeight(dp(48));
        title.setText(previous == null ? "" : previous.title());
        add(fields, title, 0);

        EditText aliases = new EditText(this);
        ThemeUi.field(aliases);aliases.setMaxLines(3);
        aliases.setFilters(new InputFilter[]{new InputFilter.LengthFilter(400)});
        aliases.setHint(app == App.WECHAT ? "我的群昵称（多个用逗号分隔）" : "我的群昵称（选填）");
        aliases.setMinHeight(dp(48));
        aliases.setText(previous == null ? "" : String.join("、", previous.aliases()));
        add(fields, aliases, 14);
        CheckBox shared = new CheckBox(this);
        shared.setText("群里有人和我同名，不只凭昵称判断");
        shared.setMinimumHeight(ThemeUi.dp(this,48));
        shared.setChecked(previous != null && previous.sharedAlias());
        add(fields, shared, 4);

        AlertDialog.Builder builder = new ThemeUi.Builder(this)
                .setTitle(previous == null ? "添加群聊" : "编辑群聊")
                .setView(fields).setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (previous != null) {
            builder.setNeutralButton("移除", (view, which) -> new ThemeUi.Builder(this)
                    .setTitle("移除这条群聊资料？").setMessage(previous.title())
                    .setNegativeButton("取消", null).setPositiveButton("移除", (confirm, action) -> {
                        settings.save(app, previous, null);
                        updateManage(app, button);
                        if (!groups(app).isEmpty()) manage(app, button);
                    }).show());
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(view -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            String name = MonitoringRules.normalize(title.getText().toString());
            if (name.isBlank() || name.contains("\n") || name.contains("\r")) {
                title.setError("请输入一行完整的群名称");
                return;
            }
            if (previous == null || !previous.title().equals(name)) {
                for (Conversation item : groups(app)) {
                    if (!item.title().equals(name)) continue;
                    title.setError("此群聊已添加，请返回列表编辑");
                    return;
                }
            }
            Set<String> names = new HashSet<>();
            for (String alias : aliases.getText().toString().split("[,，、;；\\r\\n]")) {
                String item = MonitoringRules.normalize(alias);
                if (app == App.WECHAT && item.startsWith("@")) item = item.substring(1).strip();
                if (!item.isBlank()) names.add(item);
            }
            if (app == App.WECHAT && (names.isEmpty() || names.contains("所有人") || names.contains("全体成员"))) {
                aliases.setError("请填写你在这个微信群里的个人昵称");
                return;
            }
            settings.save(app, previous, new Conversation(name, true, names, shared.isChecked()));
            updateManage(app, button);
            dialog.dismiss();
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        }));
        dialog.show();ThemeUi.style(dialog);
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button button(String text, View.OnClickListener click) {
        Button view = new Button(this, null, android.R.attr.borderlessButtonStyle);
        view.setText(text);
        view.setTextColor(GREEN);
        view.setMinHeight(dp(48));
        view.setOnClickListener(click);
        return view;
    }

    private void add(LinearLayout parent, View child, int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMargin);
        parent.addView(child, params);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

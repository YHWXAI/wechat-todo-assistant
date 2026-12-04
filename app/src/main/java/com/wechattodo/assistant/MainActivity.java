package com.wechattodo.assistant;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.AbsListView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.stream.Collectors;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import com.wechattodo.assistant.BottomNavigation.Tab;
import com.wechattodo.assistant.MonitoringRules.App;
import com.wechattodo.assistant.TaskCardView.Mode;

public final class MainActivity extends Activity {
    private static final int BACKGROUND = 0xFFF3F7F5;
    private static final int INK = 0xFF17332B;
    private static final int SUBTLE = 0xFF475D55;
    private static final int GREEN = 0xFF116654;
    private static final int WHITE = 0xFFFFFFFF;
    private static final String SELECTED_TAB = "selected_tab";
    private static final String EXPANDED_TASK = "expanded_task";
    private static final String SORT_BY_DEADLINE = "sort_by_deadline";
    private static final String LAST_CLIPBOARD_TIMESTAMP = "last_clipboard_timestamp";
    private static final long NO_EXPANDED_TASK = -1;

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            showTasks();
        }
    };
    private final OnBackInvokedCallback returnHome = () -> selectTab(Tab.HOME);
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable updateCountdowns = this::refreshCountdowns;
    private final List<TaskCardView> taskCards = new ArrayList<>();
    private final EnumMap<App, Drawable.ConstantState> sourceIcons = new EnumMap<>(App.class);
    private boolean resumed;
    private boolean clipboardCheckPending;
    private View taskPage;
    private View settingsPage;
    private BottomNavigation navigation;
    private Tab selectedTab = Tab.HOME;
    private Tab lastTaskTab = Tab.HOME;
    private long expandedTaskId = NO_EXPANDED_TASK;
    private boolean sortByDeadline;
    private LinearLayout taskHeader;
    private TextView taskTitle;
    private TaskListScrollView taskScroll;
    private TextView status;
    private Button listenerButton;
    private Button remindersButton;
    private Button exactReminderButton;
    private LinearLayout taskToolbar;
    private TextView count;
    private View taskSort;
    private LinearLayout taskList;
    private UpdateController updates;

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        LinearLayout root = column();
        root.setBackgroundColor(BACKGROUND);
        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        navigation = new BottomNavigation(this, BACKGROUND, this::selectTab, this::addManualTask);
        LinearLayout.LayoutParams navigationParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, navigation.heightWithInset(0));
        root.addView(navigation, navigationParams);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, 0);
                int height = navigation.heightWithInset(bars.bottom);
                if (navigationParams.height != height) {
                    navigationParams.height = height;
                    navigation.setLayoutParams(navigationParams);
                }
                return insets;
            });
        } else {
            getWindow().setNavigationBarColor(BottomNavigation.BAR_COLOR);
        }

        taskPage = createTaskPage();
        settingsPage = createSettingsPage();
        settingsPage.setVisibility(View.GONE);
        content.addView(taskPage);
        content.addView(settingsPage);
        setContentView(root);
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        if (savedState != null) {
            int index = savedState.getInt(SELECTED_TAB);
            Tab[] tabs = Tab.values();
            if (index >= 0 && index < tabs.length) selectTab(tabs[index]);
            expandedTaskId = savedState.getLong(EXPANDED_TASK, NO_EXPANDED_TASK);
        }
    }

    private View createTaskPage() {
        LinearLayout screen = column();
        screen.setAccessibilityPaneTitle(getText(R.string.app_name));
        taskHeader = header(screen);
        taskHeader.setVisibility(View.GONE);
        taskTitle = label("", 28, INK, true);
        taskHeader.addView(taskTitle);

        taskScroll = new TaskListScrollView(this, () -> {
            closeSwipedCardsExcept(null);
            collapseTaskCards();
        });
        LinearLayout page = scrollBody(screen, taskScroll);
        taskToolbar = column();
        taskToolbar.setGravity(Gravity.CENTER_VERTICAL);
        count = label("", 20, INK, true);
        taskSort = createTaskSortControl();
        taskToolbar.addView(count);
        taskToolbar.addView(taskSort);
        layoutTaskToolbar(true);
        add(page, taskToolbar, 12);
        taskList = column();
        add(page, taskList, 0);
        return screen;
    }

    private void layoutTaskToolbar(boolean home) {
        taskToolbar.setOrientation(home ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(
                home ? 0 : LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                home ? 1 : 0);
        countParams.setMarginEnd(home ? dp(8) : 0);
        count.setLayoutParams(countParams);

        LinearLayout.LayoutParams sortParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sortParams.topMargin = home ? 0 : dp(8);
        taskSort.setLayoutParams(sortParams);
    }

    private View createTaskSortControl() {
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        sortByDeadline = preferences.getBoolean(SORT_BY_DEADLINE, true);
        String[] options = {getString(R.string.task_sort_added), getString(R.string.task_sort_deadline)};
        int labelInset = dp(8);

        Button sort = button(options[sortByDeadline ? 1 : 0], null);
        sort.setMinWidth(0);
        sort.setMinimumWidth(0);
        sort.setPaddingRelative(labelInset, 0, 0, 0);
        sort.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        sort.setTextSize(14);
        sort.setLetterSpacing(0);
        sort.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        sort.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_sort_dropdown, 0);
        sort.setCompoundDrawableTintList(ColorStateList.valueOf(GREEN));
        sort.setCompoundDrawablePadding(dp(8));
        sort.setContentDescription(getText(R.string.task_sort_label));
        sort.setStateDescription(sort.getText());

        int rowHeight = Math.max(dp(40), sort.getLineHeight() + dp(8));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(WHITE);
        surface.setCornerRadius(dp(12));
        ListPopupWindow menu = new ListPopupWindow(this);
        menu.setBackgroundDrawable(surface);
        menu.setModal(true);
        menu.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        ArrayAdapter<String> choices = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView item = (TextView) super.getView(position, convertView, parent);
                item.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight));
                item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                item.setPaddingRelative(labelInset, 0, labelInset, 0);
                item.setTextSize(14);
                item.setLetterSpacing(0);
                item.setTextColor(position == 0 ? GREEN : INK);
                item.setTypeface(Typeface.DEFAULT, position == 0 ? Typeface.BOLD : Typeface.NORMAL);
                return item;
            }
        };
        menu.setAdapter(choices);
        menu.setAnchorView(sort);
        sort.setOnClickListener(view -> {
            closeSwipedCardsExcept(null);
            int current = sortByDeadline ? 1 : 0;
            choices.clear();
            choices.addAll(options[current], options[1 - current]);
            menu.setWidth(sort.getWidth());
            menu.setVerticalOffset(-(sort.getHeight() + rowHeight) / 2);
            menu.show();
        });
        menu.setOnItemClickListener((parent, view, position, id) -> {
            menu.dismiss();
            if (position == 0) return;

            sortByDeadline = !sortByDeadline;
            preferences.edit().putBoolean(SORT_BY_DEADLINE, sortByDeadline).apply();
            sort.setText(options[sortByDeadline ? 1 : 0]);
            sort.setStateDescription(sort.getText());
            expandedTaskId = NO_EXPANDED_TASK;
            taskScroll.scrollTo(0, 0);
            showTasks();
        });
        return sort;
    }

    private View createSettingsPage() {
        LinearLayout screen = column();
        screen.setAccessibilityPaneTitle(getText(R.string.settings_title));
        LinearLayout header = header(screen);
        TextView title = label(getString(R.string.settings_title), 24, INK, true);
        title.setAccessibilityHeading(true);
        header.addView(title);
        LinearLayout page = scrollBody(screen, new ScrollView(this));

        LinearLayout permissions = card();
        add(page, permissions, 8);
        add(permissions, label("权限状态", 17, INK, true), 0);
        status = label("", 14, SUBTLE, false);
        add(permissions, status, 6);
        listenerButton = button("开启消息通知读取", v -> openSettings(
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        add(permissions, listenerButton, 8);
        remindersButton = button(getString(R.string.enable_reminder), v -> requestReminderPermission());
        add(permissions, remindersButton, 4);
        exactReminderButton = button(getString(R.string.enable_exact_reminder), view -> openSettings(
                new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.fromParts("package", getPackageName(), null))));
        add(permissions, exactReminderButton, 4);

        LinearLayout suggestions = card();
        add(page,suggestions,12);
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setText("智能待办建议");
        toggle.setTextSize(17);
        toggle.setTextColor(INK);
        toggle.setMinimumHeight(dp(48));
        toggle.setChecked(Suggestions.enabled(this));
        toggle.setOnCheckedChangeListener((v,on)->Suggestions.enable(this,on));
        add(suggestions,toggle,0);
        add(suggestions,label("明确时间的待办自动添加。时间不确定时，先发静音通知，确认后才添加。关闭后将清除待确认建议。",14,SUBTLE,false),4);
        add(suggestions,button("建议提醒时间",v->showSuggestedTimes()),4);
        add(suggestions,button("建议通知与横幅设置",v->openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()))),4);

        LinearLayout monitoring = card();
        add(page, monitoring, 12);
        add(monitoring, label(getString(R.string.group_monitoring), 17, INK, true), 0);
        add(monitoring, label("微信私聊自动识别。微信群请先登记群名和本人群昵称，只有明确 @ 你的交办才会建卡。", 14, SUBTLE, false), 6);
        add(monitoring, button("管理群聊资料", view -> startActivity(
                new Intent(this, MonitoringActivity.class))), 4);

        LinearLayout clipboard = card();
        add(page, clipboard, 12);
        add(clipboard, label(getString(R.string.clipboard_title), 17, INK, true), 0);
        add(clipboard, label(getString(R.string.clipboard_help), 14, SUBTLE, false), 6);

        LinearLayout updater = card();
        add(page, updater, 12);
        add(updater, label("应用更新", 17, INK, true), 0);
        TextView updateStatus = label("", 14, SUBTLE, false);
        add(updater, updateStatus, 6);
        Button check = button("检查并下载更新", null);
        Button install = button("安装已下载的更新", null);
        add(updater, check, 4);
        add(updater, install, 0);
        updates = new UpdateController(this, updateStatus, check, install, () -> selectedTab == Tab.SETTINGS);
        add(updater, button("用浏览器下载", view -> updates.openDownloadPage()), 0);
        return screen;
    }

    private void showSuggestedTimes() {
        var slots=SuggestionPolicy.Slot.values();
        String[] rows=new String[slots.length];
        for(int i=0;i<slots.length;i++) rows[i]=slots[i].label+"     "+Suggestions.time(this,slots[i]);
        new AlertDialog.Builder(this).setTitle("建议时间 · 连续三次确认相同调整后自动记住")
            .setItems(rows,(dialog,index)->{
                var slot=slots[index];
                var time=Suggestions.time(this,slot);
                new android.app.TimePickerDialog(this,(picker,h,m)->{
                    Suggestions.setTime(this,slot,java.time.LocalTime.of(h,m));
                    showSuggestedTimes();
                },time.getHour(),time.getMinute(),true).show();
            }).setNegativeButton("关闭",null).show();
    }

    private void selectTab(Tab tab) {
        if (selectedTab == tab) return;
        if (selectedTab == Tab.HOME) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, returnHome);
        } else if (tab == Tab.HOME) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(returnHome);
        }
        selectedTab = tab;
        navigation.select(tab);
        boolean settings = tab == Tab.SETTINGS;
        taskPage.setVisibility(settings ? View.GONE : View.VISIBLE);
        settingsPage.setVisibility(settings ? View.VISIBLE : View.GONE);
        if (settings) {
            clock.removeCallbacks(updateCountdowns);
            showPermissions();
            return;
        }
        int title = tab == Tab.DAILY ? R.string.daily_tasks : tab == Tab.WORK ? R.string.work_tasks : R.string.app_name;
        taskTitle.setText(title);
        taskHeader.setVisibility(tab == Tab.HOME ? View.GONE : View.VISIBLE);
        layoutTaskToolbar(tab == Tab.HOME);
        taskPage.setAccessibilityPaneTitle(getText(title));
        if (tab != lastTaskTab) {
            expandedTaskId = NO_EXPANDED_TASK;
            taskScroll.scrollTo(0, 0);
        }
        showTasks();
        lastTaskTab = tab;
    }

    private void addManualTask() {
        TaskCategory preferred = selectedTab == Tab.DAILY ? TaskCategory.DAILY
                : selectedTab == Tab.WORK ? TaskCategory.WORK : null;
        new ManualTaskDialog(this).show(preferred, this::saveManualTask);
    }

    private void saveManualTask(ManualTaskDialog.Entry entry) {
        TaskStore.get(this).addManual(entry.body(), entry.due(), entry.category());
        Reminders.scheduleNext(this);
        TaskCategory category = entry.category() == null ? TaskCategory.classify(entry.body(), TaskStore.MANUAL_SOURCE)
                : entry.category();
        Tab taskTab = category == TaskCategory.WORK ? Tab.WORK : Tab.DAILY;
        if (selectedTab != Tab.HOME && selectedTab != taskTab) selectTab(taskTab);
        else showTasks();
        Toast.makeText(this, R.string.manual_saved, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(SELECTED_TAB, selectedTab.ordinal());
        state.putLong(EXPANDED_TASK, expandedTaskId);
    }

    @Override
    protected void onDestroy() {
        if (selectedTab != Tab.HOME) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(returnHome);
        }
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver(changes, new IntentFilter(TaskStore.CHANGED), Context.RECEIVER_NOT_EXPORTED);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        clipboardCheckPending = true;
        sourceIcons.clear();
        if (selectedTab == Tab.SETTINGS) {
            showPermissions();
        }
        showTasks();
        Reminders.scheduleNext(this);
        updates.onResume();
        checkClipboard();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) checkClipboard();
    }

    private void checkClipboard() {
        if (!resumed || !clipboardCheckPending || !hasWindowFocus() || isFinishing()) return;
        clipboardCheckPending = false;
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipDescription description = clipboard.getPrimaryClipDescription();
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        if (description == null || description.getTimestamp() <= 0
                || description.getTimestamp() == preferences.getLong(LAST_CLIPBOARD_TIMESTAMP, 0)
                || !(description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))
                || isSensitive(description)) return;

        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() != 1
                || clip.getDescription().getTimestamp() != description.getTimestamp()
                || isSensitive(clip.getDescription())) return;
        CharSequence text = clip.getItemAt(0).getText();
        if (text == null || text.length() > ManualTaskDialog.MAX_BODY_LENGTH) return;
        String body = text.toString().strip();
        RecipientRules.Decision decision = MonitoringRules.clipboard(body);
        if (decision.action() == RecipientRules.Action.AUTO) {
            long timestamp = description.getTimestamp();
            ZonedDateTime copiedAt = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault());
            String content = decision.text();
            TaskRules.Match task = TaskRules.notificationTask(content);
            Long due = TaskRules.clipboardDeadline(content, task, copiedAt, System.currentTimeMillis());
            if (TaskStore.get(this).add(TaskStore.CLIPBOARD_SOURCE, body, content, due, timestamp) != null) {
                Reminders.scheduleNext(this);
                TaskStore.signalChange(this);
            }
        }
        preferences.edit().putLong(LAST_CLIPBOARD_TIMESTAMP, description.getTimestamp()).apply();
    }

    private static boolean isSensitive(ClipDescription description) {
        var extras = description.getExtras();
        return extras != null && extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE);
    }

    @Override
    protected void onPause() {
        resumed = false;
        clock.removeCallbacks(updateCountdowns);
        super.onPause();
    }

    @Override
    protected void onStop() {
        unregisterReceiver(changes);
        super.onStop();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 1) {
            showPermissions();
            Reminders.scheduleNext(this);
        }
    }

    private void showPermissions() {
        boolean listener = hasListenerAccess();
        boolean reminders = Reminders.canNotify(this);
        status.setText(getString(R.string.permission_status,
                getString(listener ? R.string.enabled : R.string.disabled),
                getString(reminders ? R.string.enabled : R.string.disabled)));
        listenerButton.setVisibility(listener ? View.GONE : View.VISIBLE);
        remindersButton.setText(reminders ? R.string.reminder_sound_settings : R.string.enable_reminder);
        boolean exact = getSystemService(AlarmManager.class).canScheduleExactAlarms();
        exactReminderButton.setVisibility(reminders && !exact ? View.VISIBLE : View.GONE);
    }

    private boolean hasListenerAccess() {
        ComponentName component = new ComponentName(this, WeChatListener.class);
        return getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(component);
    }

    private void requestReminderPermission() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (!getPreferences(MODE_PRIVATE).getBoolean("notification_requested", false)
                    || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("notification_requested", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                return;
            }
        }
        boolean appEnabled = getSystemService(NotificationManager.class).areNotificationsEnabled();
        Intent settings = new Intent(appEnabled ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                : Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        if (appEnabled) {
            settings.putExtra(Settings.EXTRA_CHANNEL_ID, Reminders.CHANNEL);
        }
        openSettings(settings);
    }

    private void openSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, "请在系统设置中手动开启权限", Toast.LENGTH_LONG).show();
        }
    }

    private void showTasks() {
        if (selectedTab == Tab.SETTINGS) return;
        List<TaskStore.Task> visible = TaskStore.get(this).list(sortByDeadline);
        if (selectedTab != Tab.HOME) {
            TaskCategory category = selectedTab == Tab.WORK ? TaskCategory.WORK : TaskCategory.DAILY;
            visible = visible.stream().filter(task -> task.category() == category).collect(Collectors.toList());
        }
        TransitionManager.endTransitions(taskList);
        taskList.removeAllViews();
        taskCards.clear();
        if (visible.stream().noneMatch(task -> task.id() == expandedTaskId)) {
            expandedTaskId = NO_EXPANDED_TASK;
        }
        int open = showTaskList(visible);
        String countText = getString(R.string.task_count, open);
        if (selectedTab == Tab.HOME) {
            SpannableString emphasized = new SpannableString(countText);
            emphasized.setSpan(new RelativeSizeSpan(1.6f), 0, Integer.toString(open).length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            count.setText(emphasized);
        } else {
            count.setText(countText);
        }
        if (selectedTab != Tab.HOME) {
            add(taskList, label("识别和保存均在手机上进行。到期提醒可能受系统省电策略延迟。",
                    13, SUBTLE, false), 14);
        }
        refreshCountdowns();
    }

    private int showTaskList(List<TaskStore.Task> tasks) {
        if (tasks.isEmpty()) {
            add(taskList, label(getString(R.string.empty_tasks), 14, SUBTLE, false), 6);
        }
        int open = 0;
        for (TaskStore.Task task : tasks) {
            if (!task.done()) open++;
            Mode cardMode = task.id() == expandedTaskId ? Mode.EXPANDED : Mode.COLLAPSED;
            add(taskList, taskCard(task, cardMode), 10);
        }
        return open;
    }

    private TaskCardView taskCard(TaskStore.Task task, Mode mode) {
        TaskCardSource source = TaskCardSource.from(task);
        TaskCardView card = new TaskCardView(this, task, source, sourceIcon(source.app()), mode,
                () -> confirmDelete(task),
                () -> postponeTask(task), () -> completeTask(task), this::closeSwipedCardsExcept);
        taskCards.add(card);
        card.setOnClickListener(view -> {
            if (card.closeSwipe()) return;
            closeSwipedCardsExcept(card);
            if (expandedTaskId == task.id()) collapseTaskCards();
            else expandTaskCard(card, task.id());
        });
        card.setOnLongClickListener(view -> {
            if (card.closeSwipe()) return true;
            closeSwipedCardsExcept(card);
            new AlertDialog.Builder(this).setItems(new String[]{"编辑", "删除"}, (dialog, option) -> {
                if (option == 0) editTask(task);
                else confirmDelete(task);
            }).show();
            return true;
        });
        return card;
    }

    private void closeSwipedCardsExcept(TaskCardView active) {
        for (TaskCardView card : taskCards) {
            if (card != active) card.closeSwipe();
        }
    }

    private void expandTaskCard(TaskCardView card, long id) {
        // Read the final bounds before the transition starts drawing the old ones.
        taskScroll.revealAfterLayout(card);
        beginTaskCardTransition();
        expandedTaskId = id;
        for (TaskCardView item : taskCards) {
            item.setMode(item == card ? Mode.EXPANDED : Mode.COLLAPSED);
        }
        refreshCountdowns();
    }

    private void collapseTaskCards() {
        if (expandedTaskId == NO_EXPANDED_TASK) return;
        beginTaskCardTransition();
        expandedTaskId = NO_EXPANDED_TASK;
        for (TaskCardView card : taskCards) card.setMode(Mode.COLLAPSED);
        refreshCountdowns();
    }

    private void beginTaskCardTransition() {
        if (!ValueAnimator.areAnimatorsEnabled() || !taskList.isLaidOut()) return;
        TransitionManager.endTransitions(taskList);
        ChangeBounds transition = new ChangeBounds();
        transition.setDuration(240);
        transition.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        Rect visible = new Rect();
        for (TaskCardView card : taskCards) {
            if (card.getLocalVisibleRect(visible)) transition.addTarget(card);
        }
        if (!transition.getTargets().isEmpty()) {
            TransitionManager.beginDelayedTransition(taskList, transition);
        }
    }

    private void refreshCountdowns() {
        clock.removeCallbacks(updateCountdowns);
        if (!resumed || selectedTab == Tab.SETTINGS) return;
        long now = System.currentTimeMillis();
        long delay = Long.MAX_VALUE;
        for (TaskCardView card : taskCards) delay = Math.min(delay, card.refreshTime(now));
        if (delay != Long.MAX_VALUE) clock.postDelayed(updateCountdowns, delay);
    }

    private Drawable sourceIcon(App app) {
        if (app == null) return null;
        if (!sourceIcons.containsKey(app)) {
            try {
                sourceIcons.put(app, getPackageManager().getApplicationIcon(app.packageName).getConstantState());
            } catch (PackageManager.NameNotFoundException unavailable) {
                sourceIcons.put(app, null);
            }
        }
        Drawable.ConstantState icon = sourceIcons.get(app);
        return icon == null ? null : icon.newDrawable(getResources()).mutate();
    }

    private void completeTask(TaskStore.Task task) {
        TaskStore.get(this).complete(task.id());
        afterTaskChanged(task.id());
    }

    private void postponeTask(TaskStore.Task task) {
        new ManualTaskDialog(this).postpone(task.due(), due -> {
            if (TaskStore.get(this).postpone(task.id(), due)) {
                afterTaskChanged(task.id());
                Toast.makeText(this, R.string.postpone_saved, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void editTask(TaskStore.Task task) {
        new ManualTaskDialog(this).edit(task, entry -> {
            if (TaskStore.get(this).edit(task.id(), entry.body(), entry.due())) {
                afterTaskChanged(task.id());
                Toast.makeText(this, R.string.edit_task_saved, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void confirmDelete(TaskStore.Task task) {
        new AlertDialog.Builder(this)
                .setTitle("删除这项待办？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    TaskStore.get(this).delete(task.id());
                    afterTaskChanged(task.id());
                })
                .show();
    }

    private void afterTaskChanged(long id) {
        Reminders.dismiss(this, id);
        Reminders.scheduleNext(this);
        showTasks();
    }

    private LinearLayout header(LinearLayout screen) {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(12), dp(20), dp(8));
        add(screen, header, 0);
        return header;
    }

    private LinearLayout scrollBody(LinearLayout screen, ScrollView scroll) {
        scroll.setFillViewport(true);
        screen.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout page = column();
        page.setPadding(dp(20), 0, dp(20), dp(20));
        scroll.addView(page);
        return page;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        return card(16);
    }

    private LinearLayout card(int horizontalPadding) {
        LinearLayout layout = column();
        int side = dp(horizontalPadding);
        layout.setPadding(side, dp(13), side, dp(13));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(WHITE);
        surface.setCornerRadius(dp(14));
        layout.setBackground(surface);
        return layout;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return view;
    }

    private Button button(String text, View.OnClickListener click) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setText(text);
        button.setTextColor(GREEN);
        button.setMinHeight(dp(48));
        button.setOnClickListener(click);
        return button;
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(margin);
        parent.addView(child, params);
    }

    private int dp(int units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }
}

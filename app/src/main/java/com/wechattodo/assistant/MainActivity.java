package com.wechattodo.assistant;


import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.AlarmManager;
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
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.LinkedHashMap;

import com.wechattodo.assistant.BottomNavigation.Tab;
import com.wechattodo.assistant.MonitoringRules.App;
import com.wechattodo.assistant.TaskCardView.Mode;

public final class MainActivity extends Activity {
    private static final int BACKGROUND = SoftSurface.BG;
    private static final int INK = SoftSurface.INK;
    private static final int SUBTLE = 0xFF475D55;
    private static final int GREEN = ThemeUi.GREEN;
    private static final String SELECTED_TAB = "selected_tab";
    private static final String EXPANDED_TASK = "expanded_task";
    static SharedPreferences personalSettings(Context context) {
        return context.getSharedPreferences("MainActivity", MODE_PRIVATE);
    }

    static final String SORT_BY_DEADLINE = "sort_by_deadline";
    static final String CLIPBOARD_ENABLED = "clipboard_enabled";
    private static final String LAST_CLIPBOARD_TIMESTAMP = "last_clipboard_timestamp";
    private static final long NO_EXPANDED_TASK = -1;

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if(WeChatListener.STATUS_CHANGED.equals(intent.getAction())){
                if(resumed&&selectedTab==Tab.SETTINGS)showPermissions();
                return;
            }
            if (resumed) {
                refreshPortableSettings();
                Timers.alert(MainActivity.this);
            }
            refreshChangedTasks();
        }
    };
    private final OnBackInvokedCallback returnHome = this::goBack;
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
    private LocalDate selectedDay;
    private boolean viewingOverdue;
    private final Runnable refreshHome = this::refreshChangedTasks;
    private final java.util.concurrent.ExecutorService reads =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private long renderGeneration;

    private long expandedTaskId = NO_EXPANDED_TASK;
    private boolean sortByDeadline;
    private PageHeader taskHeader;
    private TextView taskTitle;
    private TaskListScrollView taskScroll;
    private FrameLayout homeViewport;
    private TextView listenerState, listenerHint, groupState, notificationState;
    private LinearLayout notificationDetails;
    private android.widget.ImageView notificationArrow;
    private TextView count;
    private View taskSort;
    private android.widget.Switch clipboardSwitch;

    private static final String OPEN_REPEAT="com.wechattodo.assistant.OPEN_REPEAT";

    static Intent reminderIntent(Context c){
        return new Intent(c,MainActivity.class).setAction(OPEN_REPEAT)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        receiveShare(intent);
        if(OPEN_REPEAT.equals(intent.getAction()))selectTab(Tab.REPEAT);
    }

    private boolean utilityPage(){return selectedTab==Tab.PARCEL || selectedTab==Tab.REPEAT;}

    private FrameLayout pageHost, sortOverlay;
    private LinearLayout taskList;
    private UpdateController updates;
    private PermissionGuide guide;

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        if (AccountActivity.requireLogin(this, getIntent())) {
            finish();
            return;
        }
        guide=new PermissionGuide(this,savedState);
        LinearLayout root = column();
        root.setBackgroundColor(BACKGROUND);
        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        navigation = new BottomNavigation(this, this::selectTab, this::createHere);
        navigation.longAdd(()->navigation.choose(this::create));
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
        pageHost = new FrameLayout(this);
        pageHost.addView(root);
        pageHost.addView(sortOverlay);
        setContentView(pageHost);
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            int lightBars=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            controller.setSystemBarsAppearance(lightBars,lightBars);
        }
        if (savedState != null) {
            int index = savedState.getInt(SELECTED_TAB);
            Tab[] tabs = Tab.values();
            if (index >= 0 && index < tabs.length) selectTab(tabs[index]);
            showSetting(savedState.getInt("settingsPage",0));
            String day=savedState.getString("day");
            if(day!=null || savedState.getBoolean("late")) openList(day==null?null:LocalDate.parse(day),NO_EXPANDED_TASK);
            completedVisible=savedState.getBoolean("completedVisible");
            expandedTaskId = savedState.getLong(EXPANDED_TASK, NO_EXPANDED_TASK);
        } else if(OPEN_REPEAT.equals(getIntent().getAction()))selectTab(Tab.REPEAT);
        if(savedState==null)receiveShare(getIntent());
    }

    private View createTaskPage() {
        LinearLayout screen = column();
        screen.setAccessibilityPaneTitle(getText(R.string.app_name));
        taskHeader = header(screen);
        taskHeader.setVisibility(View.GONE);
        taskTitle = label("", 28, INK, true);
        ThemeUi.addBack(taskHeader,"返回首页",()->selectTab(Tab.HOME));
        taskTitle.setTextSize(24);
        taskTitle.setSingleLine(true);
        taskTitle.setAutoSizeTextTypeUniformWithConfiguration(15,24,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        taskHeader.title(taskTitle);
        taskTitle.setGravity(Gravity.CENTER_VERTICAL);
        taskSort=createTaskSortControl();
        taskHeader.addView(taskSort);
        taskScroll = new TaskListScrollView(this, () -> {
            closeSwipedCardsExcept(null);
            collapseTaskCards();
        });
        homeViewport=new FrameLayout(this);
        homeViewport.setClipChildren(false);
        screen.addView(homeViewport,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout page = scrollBody(screen, taskScroll);
        count=label("",15,INK,true);
        add(page,count,4);
        taskList = column();
        page.setClipChildren(false);
        page.setClipToPadding(false);
        taskList.setClipChildren(false);
        page.addView(taskList, new LinearLayout.LayoutParams(-1, -2, 1));
        return screen;
    }

    private View createTaskSortControl() {
        SharedPreferences preferences = personalSettings(this);
        sortByDeadline = preferences.getBoolean(SORT_BY_DEADLINE, true);
        String[] options = {getString(R.string.task_sort_added), getString(R.string.task_sort_deadline)};
        Button sort = sortRow(true, R.drawable.ic_sort_dropdown);
        sort.setText(options[sortByDeadline ? 1 : 0]);
        sort.setContentDescription(getText(R.string.task_sort_label));
        sort.setStateDescription(sort.getText());

        // Keep the selected label anchored. Only the alternative moves on open.
        LinearLayout panel = column();
        Button current = sortRow(true, R.drawable.ic_sort_up);
        Button alternative = sortRow(false, 0);
        int height = Math.max(dp(48), sort.getLineHeight() + dp(8));
        panel.addView(current, -1, height);
        panel.addView(alternative, -1, height);
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(SoftSurface.BG);
        surface.setCornerRadius(dp(14));
        panel.setBackground(surface);
        panel.setElevation(dp(6));
        panel.setClipToOutline(true);
        sortOverlay = new FrameLayout(this);
        sortOverlay.setVisibility(View.GONE);
        sortOverlay.addView(panel);
        sortOverlay.setOnClickListener(v -> dismissSort());
        sort.setOnClickListener(view -> {
            closeSwipedCardsExcept(null);
            current.setText(sort.getText());
            current.setSelected(true);
            alternative.setText(options[sortByDeadline ? 0 : 1]);
            Rect bounds = new Rect();
            sort.getDrawingRect(bounds);
            pageHost.offsetDescendantRectToMyCoords(sort, bounds);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(bounds.width(), height * 2);
            lp.leftMargin = bounds.left;
            lp.topMargin = Math.max(0, Math.min(bounds.centerY() - height / 2,
                    pageHost.getHeight() - height * 2));
            panel.setLayoutParams(lp);
            alternative.animate().cancel();
            boolean animate = allowMotion();
            alternative.setAlpha(animate ? 0f : 1f);
            pageHost.getChildAt(0).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            sort.setVisibility(View.INVISIBLE);
            sortOverlay.setVisibility(View.VISIBLE);
            current.requestFocus();
            if (animate) alternative.animate().alpha(1f).setDuration(100).start();
        });
        current.setOnClickListener(v -> dismissSort());
        alternative.setOnClickListener(v -> {
            dismissSort();
            sortByDeadline = !sortByDeadline;
            preferences.edit().putBoolean(SORT_BY_DEADLINE, sortByDeadline).apply();
            CloudSync.changed(this);
            sort.setText(options[sortByDeadline ? 1 : 0]);
            sort.setStateDescription(sort.getText());
            expandedTaskId = NO_EXPANDED_TASK;
            taskScroll.scrollTo(0, 0);
            showTasks();
        });
        return sort;
    }

    // Background refreshes may finish after navigation, sorting or another edit.
    private void refreshChangedTasks() {
        if (!resumed || selectedTab == Tab.SETTINGS) return;
        if (utilityPage()) { showTasks(); return; }
        long generation = ++renderGeneration;
        boolean byDeadline = sortByDeadline;
        Tab tab = selectedTab;
        ZonedDateTime day = dashboard() ? ZonedDateTime.now() : null;
        reads.execute(() -> {
            List<TaskStore.Task> rows = readTasks(byDeadline, day);
            runOnUiThread(() -> {
                if (!resumed || isDestroyed() || generation != renderGeneration || selectedTab != tab) return;
                ZonedDateTime now = ZonedDateTime.now();
                if (day != null && (!day.getZone().equals(now.getZone())
                        || !day.toLocalDate().equals(now.toLocalDate()))) {
                    showTasks();
                    return;
                }
                renderTasks(rows, now);
            });
        });
    }

    private void dismissSort() {
        if (sortOverlay.getVisibility() != View.VISIBLE) return;
        sortOverlay.setVisibility(View.GONE);
        pageHost.getChildAt(0).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        taskSort.setVisibility(View.VISIBLE);
        taskSort.requestFocus();
    }

    private Button sortRow(boolean selected, int arrow) {
        Button row = button("", null);
        row.setBackground(null);
        row.setStateListAnimator(null);
        row.setMinHeight(dp(48));
        row.setMinimumHeight(dp(48));
        row.setMinWidth(0);
        row.setMinimumWidth(0);
        row.setPaddingRelative(dp(8), 0, 0, 0);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setSingleLine();
        row.setTextSize(14);
        row.setLetterSpacing(0);
        row.setTextColor(selected ? GREEN : INK);
        row.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, arrow, 0);
        row.setCompoundDrawableTintList(ColorStateList.valueOf(GREEN));
        row.setCompoundDrawablePadding(dp(8));
        return row;
    }

    private final List<View> settingsScreens = new ArrayList<>();
    private final EnumMap<SuggestionPolicy.Slot,TextView> timeLabels=new EnumMap<>(SuggestionPolicy.Slot.class);
    private void refreshTimes(){
        var prefs=Suggestions.prefs(this);
        timeLabels.forEach((slot,label)->{
            boolean set=Suggestions.confirmed(prefs,slot);
            label.setText(set ? Suggestions.time(prefs,slot).toString() : "未设置");
            label.setTextColor(set ? GREEN : SUBTLE);
        });
    }

    private void editTime(SuggestionPolicy.Slot slot) {
        var prefs=Suggestions.prefs(this);
        Runnable clear=()->{
            Suggestions.setTime(this,slot,null);
            refreshTimes();
        };
        new TimeWheelDialog(this).show(slot.label+"提醒时间",Suggestions.time(prefs,slot),null,chosen->{
            Suggestions.setTime(this,slot,chosen);
            refreshTimes();
        },Suggestions.confirmed(prefs,slot) ? clear : null);
    }

    private int settingsIndex;

    private boolean completedVisible;

    private void goBack() {
        if (sortOverlay.getVisibility() == View.VISIBLE) { dismissSort(); return; }
        if (selectedTab == Tab.SETTINGS && settingsIndex != 0) showSetting(0);
        else selectTab(Tab.HOME);
    }

    private void showSetting(int index) {
        if(index<0||index>=settingsScreens.size())index=0;
        settingsIndex=index;
        if(index==1)refreshTimes();
        if(index==0)showPermissions();
        for(int i=0;i<settingsScreens.size();i++)
            settingsScreens.get(i).setVisibility(i==index?View.VISIBLE:View.GONE);
    }

    private LinearLayout settingScreen(FrameLayout root,String title) {
        LinearLayout screen=column();
        PageHeader head=header(screen);
        if(!settingsScreens.isEmpty())ThemeUi.addBack(head,"返回设置",()->showSetting(0));
        TextView heading=label(title,23,INK,true);
        if(settingsScreens.isEmpty())PageHeader.icon(heading,R.drawable.ic_nav_settings);
        head.title(heading);
        settingsScreens.add(screen);
        root.addView(screen);
        LinearLayout page=scrollBody(screen,new ScrollView(this));
        page.setClipToPadding(false);
        page.setClipChildren(false);
        return page;
    }

    private LinearLayout settingCard(){
        LinearLayout group=card();
        group.setPadding(dp(16),dp(8),dp(16),dp(8));
        return group;
    }

    private LinearLayout settingLine(LinearLayout group,int icon){
        if(group.getChildCount()>0 || group==notificationDetails){
            View line=new View(this);line.setBackgroundColor(0x18000000);group.addView(line,-1,1);
        }
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(group==notificationDetails ? 48 : 52));
        if(icon!=0){
            android.widget.ImageView iv=new android.widget.ImageView(this);
            iv.setImageResource(icon);iv.setColorFilter(SUBTLE);
            row.addView(iv,dp(22),dp(22));
        }
        add(group,row,0);
        return row;
    }

    private TextView settingRow(LinearLayout group,String name,int icon,String detail,Runnable run){
        LinearLayout row=settingLine(group,icon);
        TextView title=label(name,group==notificationDetails?15:16,INK,false);
        title.setPadding(icon==0?0:dp(12),0,0,0);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView value=label(detail,14,GREEN,false);
        row.addView(value);
        android.widget.ImageView arrow=new android.widget.ImageView(this);
        arrow.setImageResource(R.drawable.ic_back);
        arrow.setColorFilter(SUBTLE);
        arrow.setRotation(180);
        var lp=new LinearLayout.LayoutParams(dp(16),dp(16));
        lp.leftMargin=dp(7);
        row.addView(arrow,lp);
        row.setOnClickListener(v->run.run());
        return value;
    }

    private void toggleNotifications() {
        boolean open=notificationDetails.getVisibility()!=View.VISIBLE;
        notificationDetails.setVisibility(open ? View.VISIBLE : View.GONE);
        notificationArrow.setRotation(open ? 90 : -90);
        ((View)notificationState.getParent()).setStateDescription(open ? "已展开" : "已收起");
        if(open) renderNotificationDetails();
    }

    private void renderNotificationDetails(){
        notificationDetails.removeAllViews();
        if(!Reminders.appEnabled(this)){
            settingRow(notificationDetails,"允许通知",0,"去开启",()->openNotificationSettings(null)).setTextColor(ThemeUi.RED);
            return;
        }
        if(!getSystemService(AlarmManager.class).canScheduleExactAlarms()){
            settingRow(notificationDetails,"准时提醒",0,"去开启",()->
                openSettings(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.fromParts("package",getPackageName(),null)))).setTextColor(ThemeUi.RED);
        }
        if(Reminders.background(this)==Reminders.Background.RESTRICTED){
            settingRow(notificationDetails,"后台运行",0,"去设置",()->{
                PhoneGuide phone=PhoneGuide.current();
                new ThemeUi.Builder(this).setTitle(phone.name()+"后台设置").setMessage(phone.steps())
                    .setNegativeButton("取消",null).setPositiveButton("去设置",(d,i)->openBackgroundSettings()).show();
            }).setTextColor(ThemeUi.RED);
        }
        boolean due=Reminders.allowed(this,Reminders.CHANNEL);
        boolean ask=Reminders.allowed(this,Suggestions.CHANNEL);
        settingRow(notificationDetails,"到期提醒",0,due?"已开启":"已关闭",()->openNotificationSettings(Reminders.CHANNEL))
                .setTextColor(due?GREEN:ThemeUi.RED);
        settingRow(notificationDetails,Suggestions.CHANNEL_NAME,0,ask?"已开启":"已关闭",()->openNotificationSettings(Suggestions.CHANNEL))
                .setTextColor(ask?GREEN:SUBTLE);
    }

    private void openBackgroundSettings() {
        openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)));
    }

    private void reminderSettings(LinearLayout page) {
        LinearLayout options=settingCard();
        add(page,options,19);
        listenerState=settingRow(options,"自动建立待办",R.drawable.ic_chat,"",()->
            new ThemeUi.Builder(this).setTitle("自动建立待办")
                .setMessage("允许读取通知后可识别待办和取件码。通知可能包含私人消息，关闭后仍可手动添加待办。")
                .setNegativeButton("取消",null).setPositiveButton("去设置",(d,i)->
                    openSettings(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))).show());
        listenerHint=label("已授权但未连接。若未恢复，请重新开启通知读取。",14,SUBTLE,false);
        listenerHint.setVisibility(View.GONE);
        add(options,listenerHint,0);
        groupState=settingRow(options,"群聊识别",R.drawable.ic_group,"",()->startActivity(new Intent(this,MonitoringActivity.class)));
        settingRow(options,"默认提醒时间",R.drawable.home_clock,"",()->showSetting(1));
        addClipboardSwitch(options);

        Suggestions.ensureChannel(this);
        LinearLayout sound=settingCard();
        add(page,sound,19);
        notificationState=settingRow(sound,"通知与提醒",R.drawable.ic_bell,"",this::toggleNotifications);
        LinearLayout row=(LinearLayout)notificationState.getParent();
        notificationArrow=(android.widget.ImageView)row.getChildAt(row.getChildCount()-1);
        notificationArrow.setRotation(-90);
        row.setStateDescription("已收起");
        notificationDetails=column();
        notificationDetails.setPadding(dp(34),0,0,0);
        notificationDetails.setVisibility(View.GONE);
        add(sound,notificationDetails,0);
    }

    private View createSettingsPage(){
        FrameLayout root=new FrameLayout(this);
        LinearLayout page=settingScreen(root,"设置");
        LinearLayout times=settingScreen(root,"默认提醒时间");
        LinearLayout update=settingScreen(root,"应用更新");
        if (CloudApi.configured(this)) {
            int accountPage = settingsScreens.size();
            LinearLayout account = settingScreen(root, "账号与同步");
            LinearLayout entry = settingCard();
            add(page, entry, 12);
            TextView accountState = settingRow(entry, "账号与同步", R.drawable.ic_shield,
                    "", () -> showSetting(accountPage));
            AccountActivity.addSettings(this, account, accountState);
        }
        reminderSettings(page);
        LinearLayout last=settingCard();add(page,last,19);
        settingRow(last,"应用更新",R.drawable.ic_update,"v"+BuildConfig.VERSION_NAME,()->showSetting(2)).setTextColor(SUBTLE);

        add(times,label("设好时段后，明确交给你的事会按对应时间自动添加。消息写了具体时间时，以消息为准。",14,SUBTLE,false),12);
        LinearLayout slots=settingCard();add(times,slots,18);
        for(var slot:SuggestionPolicy.Slot.COMMON){
            timeLabels.put(slot,settingRow(slots,slot.label,0,"",()->editTime(slot)));
        }
        android.widget.ImageView logo=new android.widget.ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(66),dp(66));
        lp.gravity=Gravity.CENTER;lp.topMargin=dp(32);update.addView(logo,lp);
        TextView brand=label(getString(R.string.app_name),21,INK,true);
        brand.setGravity(Gravity.CENTER);add(update,brand,12);
        TextView version=label("当前版本　v"+BuildConfig.VERSION_NAME,14,SUBTLE,false);
        version.setGravity(Gravity.CENTER);add(update,version,6);
        LinearLayout updater=card();add(update,updater,36);
        UpdateDownloadView downloadView=new UpdateDownloadView(this);add(updater,downloadView,10);
        Button check=button("检查并下载更新",null),install=button("安装更新",null);
        ThemeUi.button(check,true);ThemeUi.button(install,true);
        add(updater,check,18);add(updater,install,12);
        updates=new UpdateController(this,downloadView,check,install,()->selectedTab==Tab.SETTINGS && settingsIndex==2);
        showSetting(0);
        return root;
    }

    private boolean dashboard() {
        return selectedTab == Tab.HOME && selectedDay == null && !viewingOverdue;
    }

    private void openList(LocalDate day, long expanded) {
        navigate(Tab.HOME, day, day == null, expanded);
    }

    private void receiveShare(Intent intent){
        if(!Intent.ACTION_SEND.equals(intent.getAction()))return;
        CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if(text==null && intent.getClipData()!=null && intent.getClipData().getItemCount()>0)
            text=intent.getClipData().getItemAt(0).getText();
        setIntent(new Intent(this,MainActivity.class));
        if(text!=null&&!text.toString().isBlank())openImport(text.toString(),intent.getStringExtra(Intent.EXTRA_SUBJECT),"分享文字",System.currentTimeMillis());
    }

    private void openImport(String body,String subject,String source,long time){
        NotesActivity.open(this,body,subject,source,time,null);
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PermissionGuide.REQUEST){guide.returned();return;}
        if(request!=710||result!=RESULT_OK||data==null)return;
        taskCards.clear();
        String route=data.getStringExtra("route");
        if(route!=null&&route.startsWith("new:"))create(Tab.valueOf(route.substring(4)));
        else if("add".equals(route))createHere();
        else if(route!=null)selectTab(Tab.valueOf(route));
    }

    private void selectTab(Tab tab) {
        if (tab == Tab.NOTES) {
            startActivityForResult(new Intent(this, NotesActivity.class), 710);
            return;
        }
        if (tab == Tab.TIMER) {
            PlanActivity.open(this, "timer", null);
            return;
        }
        if (tab == selectedTab && (tab != Tab.HOME || dashboard())) return;
        navigate(tab, null, false, NO_EXPANDED_TASK);
    }

    private void navigate(Tab tab, LocalDate day, boolean overdue, long expanded) {
        dismissSort();
        boolean wasHome = dashboard();
        completedVisible=false;
        showSetting(0);
        selectedTab = tab;
        selectedDay = day;
        viewingOverdue = overdue;
        if (wasHome && !dashboard()) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, returnHome);
        } else if (!wasHome && dashboard()) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(returnHome);
        }
        navigation.select(tab);
        boolean settings = tab == Tab.SETTINGS;
        taskPage.setVisibility(settings ? View.GONE : View.VISIBLE);
        settingsPage.setVisibility(settings ? View.VISIBLE : View.GONE);
        clock.removeCallbacks(refreshHome);
        if (settings) {
            clock.removeCallbacks(updateCountdowns);
            showPermissions();
            return;
        }
        String title = overdue ? "已超时" : day != null ? day.format(java.time.format.DateTimeFormatter.ofPattern("yyyy年M月d日"))
                : utilityPage()?getString(tab.label):getString(tab == Tab.DAILY ? R.string.daily_tasks : tab == Tab.WORK ? R.string.work_tasks : R.string.app_name);
        taskTitle.setText(title);
        taskHeader.getChildAt(0).setVisibility(View.VISIBLE);
        PageHeader.icon(taskTitle,tab==Tab.HOME?0:utilityPage()?tab.icon:tab==Tab.WORK?R.drawable.home_work:R.drawable.home_daily);
        taskSort.setVisibility(utilityPage()?View.GONE:View.VISIBLE);
        taskPage.setAccessibilityPaneTitle(title);
        expandedTaskId = expanded;
        taskScroll.scrollTo(0,0);
        showTasks();
        if (expanded != NO_EXPANDED_TASK) {
            for (TaskCardView card : taskCards) {
                if (card.isSelected()) taskScroll.revealAfterLayout(card);
            }
        }
    }

    private void createHere(){
        if(selectedTab==Tab.DAILY||selectedTab==Tab.WORK||selectedTab==Tab.REPEAT)create(selectedTab);
        else navigation.choose(this::create);
    }
    private void create(Tab t){
        if(t==Tab.REPEAT||t==Tab.TIMER){PlanActivity.open(this,t==Tab.REPEAT?"repeat":"newTimer",null);return;}
        Intent intent=new Intent(this,NotesActivity.class).putExtra("create",t.name());
        if(selectedDay!=null)intent.putExtra("day",selectedDay.toString());
        startActivityForResult(intent,710);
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
        else if (selectedTab == Tab.HOME && !dashboard()) selectTab(Tab.HOME);
        else showTasks();
        Toast.makeText(this, R.string.manual_saved, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (guide == null) return;
        guide.save(state);
        if(selectedDay!=null) state.putString("day",selectedDay.toString());
        state.putBoolean("late",viewingOverdue);
        state.putInt("settingsPage",settingsIndex);
        state.putBoolean("completedVisible",completedVisible);
        state.putInt(SELECTED_TAB, selectedTab.ordinal());
        state.putLong(EXPANDED_TASK, expandedTaskId);
    }

    @Override
    protected void onDestroy() {
        if (!dashboard()) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(returnHome);
        }
        reads.shutdownNow();
        if (guide != null) guide.destroy();
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (guide == null) return;
        IntentFilter filter=new IntentFilter(TaskStore.CHANGED);
        filter.addAction(WeChatListener.STATUS_CHANGED);
        registerReceiver(changes,filter,Context.RECEIVER_NOT_EXPORTED);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (guide == null) return;
        CloudSync.schedule(this);
        resumed = true;
        refreshPortableSettings();
        clipboardCheckPending = true;
        sourceIcons.clear();
        if (selectedTab == Tab.SETTINGS) {
            showPermissions();
            if(settingsIndex==1)refreshTimes();
        }
        showTasks();
        Reminders.refreshOnResume(this);
        WeChatListener.reconnect(this);
        processingResume=true;
        try { guide.resume(); } finally { processingResume=false; }
        if(guide.showing())return;
        resumeExtras();
    }

    private boolean processingResume;
    void guideClosed(){
        if(resumed && !processingResume)resumeExtras();
    }

    private void resumeExtras(){
        updates.onResume();
        Timers.alert(this);
        checkClipboard();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) checkClipboard();
    }

    private void refreshPortableSettings() {
        var prefs = personalSettings(this);
        if (clipboardSwitch != null) clipboardSwitch.setChecked(prefs.getBoolean(CLIPBOARD_ENABLED, true));
        boolean deadline = prefs.getBoolean(SORT_BY_DEADLINE, true);
        if (deadline != sortByDeadline && taskSort instanceof Button sort) {
            dismissSort();
            sortByDeadline = deadline;
            sort.setText(deadline ? R.string.task_sort_deadline : R.string.task_sort_added);
            sort.setStateDescription(sort.getText());
        }
        if (selectedTab == Tab.SETTINGS && settingsIndex == 1) refreshTimes();
    }

    private void addClipboardSwitch(LinearLayout group) {
        SharedPreferences preferences = personalSettings(this);
        LinearLayout row=settingLine(group,R.drawable.ic_clip);
        android.widget.Switch toggle=new android.widget.Switch(this);
        clipboardSwitch = toggle;
        toggle.setText(R.string.clipboard_title);
        toggle.setTextSize(16);
        toggle.setPadding(dp(12),0,0,0);
        toggle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        toggle.setTooltipText(getString(R.string.clipboard_help));
        toggle.setTextColor(INK);
        ThemeUi.styleSwitch(toggle);
        toggle.setChecked(preferences.getBoolean(CLIPBOARD_ENABLED, true));
        toggle.setOnCheckedChangeListener((button, enabled) -> {
            if (preferences.getBoolean(CLIPBOARD_ENABLED, true) == enabled) return;
            preferences.edit().putBoolean(CLIPBOARD_ENABLED, enabled).apply();
            CloudSync.changed(this);
        });
        row.addView(toggle,new LinearLayout.LayoutParams(0,dp(52),1));
        row.setOnClickListener(v->toggle.performClick());
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private void checkClipboard() {
        if (!resumed || guide.showing() || !clipboardCheckPending || !hasWindowFocus() || isFinishing()) return;
        clipboardCheckPending = false;
        importClipboard(this);
    }

    private static byte[] lastClipDigest;
    private static long lastClipTime;
    static void importClipboard(android.app.Activity activity){
        SharedPreferences preferences=personalSettings(activity);
        if (!preferences.getBoolean(CLIPBOARD_ENABLED, true)) return;
        ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
        ClipDescription description = clipboard.getPrimaryClipDescription();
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
        if(text==null||text.toString().isBlank())return;
        if(activity.getPackageName().equals(description.getLabel()))return;
        long now=System.currentTimeMillis();
        if(!ReminderPolicy.offer(text.toString(),description.getTimestamp(),now))return;
        byte[] digest;
        try {
            digest=java.security.MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
        if(now>=lastClipTime && now-lastClipTime<120000 && java.util.Arrays.equals(lastClipDigest,digest))return;
        lastClipDigest=digest;
        lastClipTime=now;
        NotesActivity.open(activity,text.toString(),null,TaskStore.CLIPBOARD_SOURCE,description.getTimestamp(),null);
        preferences.edit().putLong(LAST_CLIPBOARD_TIMESTAMP, description.getTimestamp()).apply();
    }

    private static boolean isSensitive(ClipDescription description) {
        var extras = description.getExtras();
        return extras != null && extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE);
    }

    @Override
    protected void onPause() {
        if (guide != null) {
            dismissSort();
            resumed = false;
            clock.removeCallbacks(refreshHome);
            clock.removeCallbacks(updateCountdowns);
            guide.pause();
        }
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (guide != null) unregisterReceiver(changes);
        super.onStop();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == PermissionGuide.REQUEST) {
            guide.returned();
            if(resumed)Reminders.refreshOnResume(this);
        }
    }

    private void showPermissions() {
        boolean listener=hasListenerAccess();
        boolean connected=listener && WeChatListener.connected();
        listenerState.setText(connected?"已开启":listener?"需检查":"去开启");
        listenerState.setTextColor(connected?GREEN:listener?ThemeUi.RED:SUBTLE);
        listenerHint.setVisibility(listener&&!connected?View.VISIBLE:View.GONE);
        int groups=0;
        var monitoring=new MonitoringSettings(this);
        for(var app:MonitoringRules.App.values()){
            for(var chat:monitoring.conversations(app)) if(chat.group()) groups++;
        }
        groupState.setText(groups==0?"添加群聊":groups+" 个群聊");
        String issue=null;
        if(!Reminders.appEnabled(this)) issue="去开启";
        else if(!Reminders.allowed(this,Reminders.CHANNEL)) issue="到期提醒已关闭";
        else if(!getSystemService(AlarmManager.class).canScheduleExactAlarms()) issue="可能延迟";
        else if(Reminders.background(this)==Reminders.Background.RESTRICTED) issue="后台受限";
        notificationState.setText(issue==null?getString(R.string.enabled):issue);
        notificationState.setTextColor(issue==null?GREEN:ThemeUi.RED);
        if(notificationDetails.getVisibility()==View.VISIBLE) renderNotificationDetails();
    }

    private boolean hasListenerAccess() {
        return PermissionGuide.listenerGranted(this);
    }

    private void resolveReminderIssue() {
        Reminders.Issue issue = Reminders.issue(this);
        switch (issue.destination()) {
            case APP, CHANNEL -> openNotificationSettings(issue.channel());
            case EXACT -> openSettings(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.fromParts("package", getPackageName(), null)));
            case BACKGROUND -> openBackgroundSettings();
            case NONE -> { Reminders.scheduleNext(this); showPermissions(); showTasks(); }
        }
    }

    void openNotificationSettings(String channel) {
        boolean specific = channel != null && Reminders.appEnabled(this);
        Intent intent = new Intent(specific ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                : Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        if (specific) intent.putExtra(Settings.EXTRA_CHANNEL_ID, channel);
        openSettings(intent);
    }

    void openSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, "请在系统设置中手动开启权限", Toast.LENGTH_LONG).show();
        }
    }

    private void showTasks() {
        renderGeneration++;
        if (selectedTab == Tab.SETTINGS) return;
        ZonedDateTime now = ZonedDateTime.now();
        renderTasks(utilityPage() ? List.of() : readTasks(sortByDeadline, dashboard() ? now : null), now);
    }

    private List<TaskStore.Task> readTasks(boolean byDeadline, ZonedDateTime day) {
        TaskStore store = TaskStore.get(this);
        if (day == null) return store.list(byDeadline);
        LocalDate date = day.toLocalDate();
        ZoneId zone = day.getZone();
        return store.dashboardTasks(byDeadline, date.atStartOfDay(zone).toInstant().toEpochMilli(),
                date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
    }

    private void renderTasks(List<TaskStore.Task> visible, ZonedDateTime renderedAt) {
        Map<TaskStore.Task,TaskCardView> reusable = new HashMap<>();
        for (TaskCardView card : taskCards) reusable.put(card.task(), card);
        TransitionManager.endTransitions(taskList);
        taskList.removeAllViews();
        taskCards.clear();
        clock.removeCallbacks(refreshHome);
        clock.removeCallbacks(updateCountdowns);
        homeViewport.removeAllViews();
        homeViewport.setVisibility(dashboard()?View.VISIBLE:View.GONE);
        taskScroll.setVisibility(dashboard()?View.GONE:View.VISIBLE);
        taskHeader.setVisibility(dashboard()?View.GONE:View.VISIBLE);
        count.setVisibility(View.GONE);
        if(utilityPage()){
            boolean repeat=selectedTab==Tab.REPEAT;
            List<Utilities.Item> items=Utilities.list(this,repeat);
            boolean empty=items.isEmpty();
            taskList.setGravity(empty ? Gravity.CENTER_VERTICAL : Gravity.TOP);
            if (empty) add(taskList,ThemeUi.emptyMessage(this,repeat?"暂无固定提醒":"暂无待取快递"),0);
            int n=new UtilityList(this,repeat,taskList).render(items);
            if (!empty) showCount(n,n+(repeat?" 项已开启":" 件待取"));
            return;
        }
        long now=renderedAt.toInstant().toEpochMilli();
        if (resumed) {
            long next=renderedAt.toLocalDate().plusDays(1).atStartOfDay(renderedAt.getZone()).toInstant().toEpochMilli();
            for(TaskStore.Task t:visible) {
                if(!t.done() && t.due()!=null && t.due()>now) next=Math.min(next,t.due()+1);
            }
            clock.postDelayed(refreshHome,Math.max(50,next-System.currentTimeMillis()));
        }
        if (dashboard()) {
            Dashboard home=new Dashboard(this,renderedAt,this::showTasks,day->openList(day,NO_EXPANDED_TASK),
                    ()->openList(null,NO_EXPANDED_TASK));
            home.warningAction=this::resolveReminderIssue;
            homeViewport.addView(home.build(visible,now,()->selectTab(Tab.DAILY),()->selectTab(Tab.WORK),
                    ()->selectTab(Tab.PARCEL),()->selectTab(Tab.REPEAT),
                    task->openList(renderedAt.toLocalDate(),task.id()),this::completeTask),-1,-1);
            return;
        }
        // Apply the same partition before either sort order or date grouping.
        visible.removeIf(t->TaskGroups.overdue(t.done(),t.due(),now)!=viewingOverdue);
        if (selectedDay!=null) {
            ZoneId zone=ZoneId.systemDefault();
            long start=selectedDay.atStartOfDay(zone).toInstant().toEpochMilli();
            long end=selectedDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            visible.removeIf(t->t.due()==null || t.due()<start || t.due()>=end);
        } else if (!viewingOverdue) {
            TaskCategory category = selectedTab == Tab.WORK ? TaskCategory.WORK : TaskCategory.DAILY;
            visible.removeIf(task -> task.category()!=category);
        }
        if (visible.stream().noneMatch(task -> task.id() == expandedTaskId)) {
            expandedTaskId = NO_EXPANDED_TASK;
        }
        boolean empty=visible.isEmpty();
        taskList.setGravity(empty ? Gravity.CENTER_VERTICAL : Gravity.TOP);
        if (empty) {
            dismissSort();
            taskSort.setVisibility(View.GONE);
            String message = viewingOverdue ? "没有超时待办" : selectedDay!=null ? "当天暂无待办"
                    : selectedTab==Tab.WORK ? "暂无工作待办" : "暂无日常待办";
            add(taskList,ThemeUi.emptyMessage(this,message),0);
            return;
        }
        if (sortOverlay.getVisibility()!=View.VISIBLE) taskSort.setVisibility(View.VISIBLE);
        int open = showTaskList(visible,now,reusable);
        showCount(open,getString(R.string.task_count,open));
        refreshCountdowns();
    }

    private void showCount(int open,String countText){
        count.setVisibility(View.VISIBLE);
        SpannableString emphasized=new SpannableString(countText);
        emphasized.setSpan(new RelativeSizeSpan(1.52f),0,Integer.toString(open).length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        count.setTextSize(15);
        count.setText(emphasized);
    }

    private int showTaskList(List<TaskStore.Task> tasks,long now,Map<TaskStore.Task,TaskCardView> reusable) {
        Map<String,List<TaskStore.Task>> groups=new LinkedHashMap<>();
        List<TaskStore.Task> completed=new ArrayList<>();
        ZoneId zone=ZoneId.systemDefault();
        for(TaskStore.Task task:tasks){
            if(task.done()){completed.add(task);continue;}
            // A single list preserves global newest-first order when sorting by addition.
            String key=sortByDeadline?TaskGroups.group(task.due(),now,zone):"";
            groups.computeIfAbsent(key,ignored->new ArrayList<>()).add(task);
        }
        for(var entry:groups.entrySet()){
            String title=entry.getKey();
            if(!title.isEmpty()){
                TextView heading=label(TaskGroups.heading(title,entry.getValue().size()),16,
                        TaskGroups.LATE.equals(title)?ThemeUi.RED:INK,true);
                heading.setAccessibilityHeading(true);
                add(taskList,heading,20);
            }
            addTaskGroup(entry.getValue(),sortByDeadline,reusable);
        }
        if(!completed.isEmpty()){
            TextView toggle=label(TaskGroups.heading("已完成",completed.size())+(completedVisible?"  ⌃":"  ›"),15,SUBTLE,false);
            toggle.setGravity(Gravity.CENTER_VERTICAL);
            toggle.setMinimumHeight(dp(48));
            toggle.setOnClickListener(v->{completedVisible=!completedVisible;showTasks();});
            add(taskList,toggle,14);
            if(completedVisible)addTaskGroup(completed,false,reusable);
        }
        return tasks.size()-completed.size();
    }

    private void addTaskGroup(List<TaskStore.Task> tasks,boolean clockOnly,Map<TaskStore.Task,TaskCardView> reusable){
        LinearLayout shell=column();
        shell.setBackground(new SoftSurface(shell,21,false));
        LinearLayout rows=column();
        GradientDrawable mask=new GradientDrawable();
        mask.setColor(BACKGROUND);
        mask.setCornerRadius(dp(21));
        rows.setBackground(mask);
        rows.setClipToOutline(true);
        GradientDrawable divider=new GradientDrawable();
        divider.setColor(0xffd8dfda);
        divider.setSize(1,Math.max(1,dp(1)/2));
        rows.setDividerDrawable(divider);
        rows.setDividerPadding(dp(15));
        rows.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        shell.addView(rows);
        for(TaskStore.Task task:tasks){
            Mode mode=task.id()==expandedTaskId?Mode.EXPANDED:Mode.COLLAPSED;
            TaskCardView card=reusable.get(task);
            if(card==null)card=taskCard(task,mode);
            else{
                ((LinearLayout)card.getParent()).removeView(card);
                card.closeSwipe();
                card.setMode(mode);
            }
            card.setClockOnly(clockOnly);
            taskCards.add(card);
            rows.addView(card);
        }
        add(taskList,shell,12);
    }

    private TaskCardView taskCard(TaskStore.Task task, Mode mode) {
        TaskCardSource source = TaskCardSource.from(task);
        TaskCardView card = new TaskCardView(this, task, source, sourceIcon(source.app()), mode,
                () -> confirmDelete(task),
                () -> postponeTask(task), () -> completeTask(task), this::closeSwipedCardsExcept);
        card.setOnClickListener(view -> {
            if (card.closeSwipe()) return;
            closeSwipedCardsExcept(card);
            if (expandedTaskId == task.id()) collapseTaskCards();
            else expandTaskCard(card, task.id());
        });
        card.setOnLongClickListener(view -> {
            if (card.closeSwipe()) return true;
            closeSwipedCardsExcept(card);
            new ThemeUi.Builder(this).setItems(new String[]{"编辑", "删除"}, (dialog, option) -> {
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

    private boolean allowMotion() {
        return ValueAnimator.areAnimatorsEnabled()
                && !getSystemService(android.app.ActivityManager.class).isLowRamDevice()
                && !getSystemService(android.os.PowerManager.class).isPowerSaveMode();
    }

    private void beginTaskCardTransition() {
        if (!allowMotion() || !taskList.isLaidOut()) return;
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
        NotesActivity.open(this,task.body(),task.title(),task.source(),0,task);
    }

    private void confirmDelete(TaskStore.Task task) {
        new ThemeUi.Builder(this)
                .setTitle("删除这项待办？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    TaskStore.get(this).delete(task.id());
                    PhotoStore.clear(this,"t"+task.id());
                    afterTaskChanged(task.id());
                })
                .show();
    }

    private void afterTaskChanged(long id) {
        Reminders.dismiss(this, id);
        Reminders.scheduleNext(this);
        showTasks();
    }

    private PageHeader header(LinearLayout screen) {
        PageHeader header = new PageHeader(this);
        header.setClipChildren(false);
        header.setClipToPadding(false);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(12), dp(20), dp(8));
        add(screen, header, 0);
        return header;
    }

    private LinearLayout scrollBody(LinearLayout screen, ScrollView scroll) {
        // Keep raised card shadows inside the scroll viewport and below the fixed header.
        screen.setClipChildren(true);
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
        layout.setClipChildren(false);
        return layout;
    }

    private LinearLayout card() {
        return card(16);
    }

    private LinearLayout card(int horizontalPadding) {
        LinearLayout layout = column();
        int side = dp(horizontalPadding);
        layout.setPadding(side, dp(13), side, dp(13));
        layout.setBackground(new SoftSurface(layout,23,false));
        layout.setClipChildren(false);
        layout.setClipToPadding(false);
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

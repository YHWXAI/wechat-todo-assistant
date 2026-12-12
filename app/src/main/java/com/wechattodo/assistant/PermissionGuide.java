package com.wechattodo.assistant;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

import static com.wechattodo.assistant.ThemeUi.*;

/** Ask once on a normal launch. Each system grant remains an independent user choice. */
final class PermissionGuide {
    static final int REQUEST = 712;
    private static final String DONE = "permission_guide_done", ASKED = "notification_requested";
    private static final int BACKGROUND = 2, LISTENER = 3;
    private final PhoneGuide phone = PhoneGuide.current();
    private final String[] titles = {"发送通知", "准时提醒", phone.name() + "后台设置", "自动建立待办"};
    private final String[] details = {
        "接收待办、固定提醒和倒计时通知。",
        "允许设置精确闹钟，减少提醒延迟。",
        phone.steps()+" 厂商专属开关需在系统中查看。",
        "需允许读取通知，才能识别聊天待办和快递取件码。通知可能包含私人信息。"
    };
    private final MainActivity host;
    private final SharedPreferences prefs;
    private final TextView[] states = new TextView[titles.length];
    private final View[] rows = new View[titles.length];
    private AlertDialog dialog;
    private TextView hint, primary, skip;
    private boolean visible, waiting, reviewed, resumed;
    private boolean vendorTip(){
        return !prefs.getBoolean("vendor_tip_seen",false)
                && !phone.name().equals("系统")
                && (!phone.name().equals("三星") || !enabled(host,BACKGROUND));
    }
    // -1 means a single row was chosen. Advance before leaving so denial never loops.
    private int next = -1;

    PermissionGuide(MainActivity host, Bundle saved) {
        this.host = host;
        prefs = host.getPreferences(Context.MODE_PRIVATE);
        if (saved != null) {
            visible = saved.getBoolean("guide.visible");
            waiting = saved.getBoolean("guide.waiting");
            reviewed = saved.getBoolean("guide.reviewed");
            next = saved.getInt("guide.next", -1);
        }
        // Older versions already recorded their first notification request.
        if (!prefs.contains(DONE) && prefs.getBoolean(ASKED, false))
            prefs.edit().putBoolean(DONE, true).apply();
    }

    void save(Bundle out) {
        out.putBoolean("guide.visible", visible);
        out.putBoolean("guide.waiting", waiting);
        out.putBoolean("guide.reviewed", reviewed);
        out.putInt("guide.next", next);
    }

    static boolean listenerGranted(Context c){
        return enabled(c,LISTENER);
    }

    static boolean enabled(Context c, int index) {
        return switch (index) {
            case 0 -> Reminders.appEnabled(c);
            case 1 -> c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
            case BACKGROUND -> Reminders.background(c)==Reminders.Background.EXEMPT;
            case LISTENER -> c.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                    new ComponentName(c, WeChatListener.class));
            default -> throw new IllegalArgumentException();
        };
    }

    boolean showing() { return visible; }
    void pause() { resumed = false; }
    void destroy() { if (dialog != null) dialog.dismiss(); }

    void resume() {
        resumed = true;
        String action = host.getIntent().getAction();
        if (!visible && !prefs.getBoolean(DONE, false)
                && (action == null || Intent.ACTION_MAIN.equals(action))) {
            prefs.edit().putBoolean(DONE, false).apply();
            visible = true;
        }
        if (!visible) return;

        if (dialog == null) build();
        refresh();
        if (!waiting && next >= 0) advance();
    }


    private void finish() {
        prefs.edit().putBoolean(DONE, true).apply();
        visible = false;
        next = -1;
        if (dialog != null) dialog.dismiss();
        dialog = null;
        host.guideClosed();
    }

    private int d(int n) { return dp(host,n); }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(host);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void build() {
        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(d(22),d(4),d(22),d(20));
        body.setClipChildren(false);
        body.setClipToPadding(false);
        hint = text("",14,0xff59665f,false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0,0,0,d(6));
        body.addView(hint);
        for (int i=0;i<titles.length;i++) {
            int index = i;
            LinearLayout row = new LinearLayout(host);
            rows[i] = row;
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0,d(12),0,d(12));
            LinearLayout line = new LinearLayout(host);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(text(titles[i],16,INK,true),new LinearLayout.LayoutParams(0,-2,1));
            states[i] = text("",14,GREEN,true);
            line.addView(states[i]);
            row.addView(line);
            TextView detail = text(details[i],14,0xff59665f,false);
            detail.setPadding(0,d(5),0,0);
            row.addView(detail);
            row.setOnClickListener(v -> {
                if (!waiting && (index==BACKGROUND || !enabled(host,index))) {
                    next = -1;
                    if(index==BACKGROUND) prefs.edit().putBoolean("vendor_tip_seen",true).apply();
                    reviewed = false;
                    request(index);
                }
            });
            body.addView(row);

        }
        TextView later = text("稍后可在「设置」中调整",13,0xff59665f,false);
        later.setGravity(Gravity.CENTER);
        later.setPadding(0,d(6),0,d(20));
        body.addView(later);
        LinearLayout actions = new LinearLayout(host);
        actions.setClipChildren(false);
        skip = text("暂不开启",15,INK,false);
        primary = text("",15,INK,true);
        button(skip,false);
        button(primary,true);
        skip.setOnClickListener(v -> { if(reviewed) host.showReminderTest(); else finish(); });
        primary.setOnClickListener(v -> {
            if (waiting) return;
            if (reviewed || firstMissing()<0) finish();
            else { next=0; advance(); }
        });
        actions.addView(skip,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(new Space(host),d(15),1);
        actions.addView(primary,new LinearLayout.LayoutParams(0,-2,1));
        body.addView(actions);
        ScrollView scroll = new ScrollView(host);
        scroll.addView(body);
        dialog = new ThemeUi.Builder(host).setTitle("设置提醒").setView(scroll)
                .setOnCancelListener(d -> finish()).show();
        dialog.setCanceledOnTouchOutside(false);
    }

    private boolean missing(int index) {
        if (index == BACKGROUND)
            return Reminders.background(host) == Reminders.Background.RESTRICTED;
        return !enabled(host,index);
    }

    private int firstMissing() {
        for (int i=0; i<titles.length; i++) if (missing(i)) return i;
        return -1;
    }

    private void refresh() {
        for (int i=0; i<titles.length; i++) {
            boolean optional=i==BACKGROUND && !missing(i) && vendorTip();
            rows[i].setVisibility(missing(i)||optional ? View.VISIBLE : View.GONE);
            states[i].setText(optional?"建议设置  ›":"去开启  ›");
        }
        if(firstMissing()<0) reviewed=true;
        hint.setText(firstMissing()<0?(vendorTip()?"建议检查后台设置，减少锁屏提醒延迟":"可测试一次，确认能收到提醒"):reviewed ? "未开启的权限可稍后在设置中调整" : "按提示授权，后台设置可稍后调整");
        skip.setVisibility(reviewed && !Reminders.appEnabled(host) ? View.GONE : View.VISIBLE);
        skip.setText(reviewed ? "测试提醒" : "稍后设置");
        primary.setText(reviewed ? "完成" : "去开启");
    }

    void returned() {
        if(!visible || !waiting)return;
        waiting=false;
        if(resumed)resume();
    }

    private void advance() {
        // Reading other apps’ notifications is an explicit opt-in.
        while(next<=LISTENER){
            int index=next++;
            if(missing(index)){request(index);return;}
        }
        next=-1;
        reviewed=true;
        refresh();
    }

    private void request(int index) {
        waiting=true;
        if(index==0 && host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                !=PackageManager.PERMISSION_GRANTED && (!prefs.getBoolean(ASKED,false)
                || host.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))){
            prefs.edit().putBoolean(ASKED,true).apply();
            host.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},REQUEST);
            return;
        }
        String pkg=host.getPackageName();
        Uri app=Uri.fromParts("package",pkg,null);
        Intent[] paths=switch(index){
            case 0 -> new Intent[]{new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,pkg),new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,app)};
            case 1 -> new Intent[]{new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,app),
                    new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)};
            case BACKGROUND -> new Intent[]{new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,app),
                    new Intent(Settings.ACTION_SETTINGS)};
            default -> new Intent[]{new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            new ComponentName(host,WeChatListener.class).flattenToString()),
                    new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)};
        };
        for(Intent intent:paths)try{
            host.startActivityForResult(intent,REQUEST);
            return;
        }catch(ActivityNotFoundException|SecurityException unavailable){
            // Some manufacturers expose only the full list of apps.
        }
        Toast.makeText(host,"请在系统设置中开启"+titles[index],Toast.LENGTH_LONG).show();
        returned();
    }
}

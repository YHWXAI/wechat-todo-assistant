package com.wechattodo.assistant;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.provider.Settings;

public final class Reminders extends BroadcastReceiver {
    static final String CHANNEL = "task_due";
    private static final String FIRE = "com.wechattodo.assistant.REMIND";

    static final String REPEAT="fixed_due",TEST="com.wechattodo.assistant.TEST";
    static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("alarm_state",0);}
    static void channels(Context c){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        for(String id:new String[]{CHANNEL,REPEAT,Timers.CHANNEL}){
            if(n.getNotificationChannel(id)!=null)continue;
            boolean alarm=id.equals(Timers.CHANNEL);
            NotificationChannel ch=new NotificationChannel(id,alarm?"倒计时结束":id.equals(REPEAT)?"固定提醒":"待办到期提醒",NotificationManager.IMPORTANCE_HIGH);
            ch.enableVibration(true);
            ch.setSound(alarm?Settings.System.DEFAULT_ALARM_ALERT_URI:Settings.System.DEFAULT_NOTIFICATION_URI,
                new AudioAttributes.Builder().setUsage(alarm?AudioAttributes.USAGE_ALARM:AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            n.createNotificationChannel(ch);
        }
    }
    static boolean canNotify(Context c){channels(c);return allowed(c,CHANNEL);}
    static boolean allowed(Context c,String id){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        NotificationChannel ch=n.getNotificationChannel(id);
        return n.areNotificationsEnabled()&&ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static String sound(Context c,String id){
        if(!allowed(c,id))return "未开启";
        NotificationChannel ch=c.getSystemService(NotificationManager.class).getNotificationChannel(id);
        if(ch.getSound()==null||ch.getImportance()<NotificationManager.IMPORTANCE_DEFAULT)return "静音";
        return id.equals(Timers.CHANNEL)?"闹钟铃声":"提示音已设置";
    }
    enum Destination { APP, CHANNEL, EXACT, BACKGROUND, NONE }
    record Issue(String message, Destination destination, String channel) {}

    static boolean appEnabled(Context c) {
        return c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    static boolean backgroundRestricted(Context c) {
        return c.getSystemService(ActivityManager.class).isBackgroundRestricted();
    }

    static Issue issue(Context c) {
        if (!appEnabled(c)) return new Issue("通知未开启，点击允许通知", Destination.APP, null);
        channels(c);
        Issue muted = null;
        for (String id : new String[]{CHANNEL, REPEAT, Timers.CHANNEL}) {
            String name = id.equals(CHANNEL) ? "待办提醒" : id.equals(REPEAT) ? "固定提醒" : "倒计时结束";
            String state = sound(c, id);
            if (state.equals("未开启")) return new Issue(name + "通知未开启", Destination.CHANNEL, id);
            if (muted == null && state.equals("静音"))
                muted = new Issue(name + "已静音", Destination.CHANNEL, id);
        }
        if (!c.getSystemService(AlarmManager.class).canScheduleExactAlarms())
            return new Issue("未开启精确提醒，提醒可能延迟", Destination.EXACT, null);
        if (backgroundRestricted(c))
            return new Issue("后台运行受限，请在电池设置中允许后台运行", Destination.BACKGROUND, null);
        int missing = prefs(c).getInt("unregistered", 0);
        if (missing > 0) return new Issue(missing + " 个提醒时间暂未登记", Destination.NONE, null);
        return muted == null ? new Issue("", Destination.NONE, null) : muted;
    }
    static synchronized boolean post(Context c,String kind,long due,String channel,Runnable send){
        long now=System.currentTimeMillis();String result="通知未开启";
        boolean submitted = false;
        if (allowed(c, channel)) {
            try {
                send.run();
                submitted = true;
                result = "已提交通知";
            } catch (RuntimeException error) {
                result = "提交失败";
            }
        }
        String line=now+"|"+kind+"|"+due+"|"+result+"|"+sound(c,channel);
        StringBuilder out=new StringBuilder(line);int count=1;
        for(String old:history(c).split("\n"))if(!old.isEmpty()&&count++<200)out.append('\n').append(old);
        prefs(c).edit().putString("history",out.toString()).apply();
        return submitted;
    }
    static String history(Context c){
        long min=System.currentTimeMillis()-7L*86400000;
        return ReminderHistory.recent(prefs(c).getString("history",""),min);
    }
    static PendingIntent alarm(Context c,long time){
        Intent i=new Intent(c,Reminders.class).setAction(FIRE);
        if(time!=0)i.setData(android.net.Uri.parse("hedgehog://due/"+time));
        return PendingIntent.getBroadcast(c,0,i,PendingIntent.FLAG_IMMUTABLE);
    }
    static void register(Context c,long at,PendingIntent p){
        AlarmManager a=c.getSystemService(AlarmManager.class);
        if(a.canScheduleExactAlarms())try{a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,p);return;}catch(SecurityException ignored){}
        a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,p);
    }
    private static final long NEAR_DEADLINE_MS = 15 * 60_000L;

    private static boolean xiaomiIdle(Context c) {
        return PhoneGuide.current().name().equals("小米")
                && c.getSystemService(android.os.PowerManager.class).isDeviceIdleMode();
    }

    private static boolean registerDue(Context c, long due, PendingIntent operation, boolean useAlarmClock) {
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        if (useAlarmClock && alarms.canScheduleExactAlarms()) {
            // HyperOS can align ordinary exact alarms to an earlier or later wakeup while idle.
            Intent open = new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent show = PendingIntent.getActivity(c, 42, open, PendingIntent.FLAG_IMMUTABLE);
            try {
                alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(due, show), operation);
                return true;
            } catch (IllegalStateException | SecurityException unavailable) {
                // Permission or system capacity can change between the check and registration.
            }
        }
        register(c, due, operation);
        return false;
    }

    private static synchronized void rearmEarly(Context c, long due) {
        // A broadcast can already be in flight when its task is deleted or rescheduled.
        var state = prefs(c);
        String slot = Long.toString(due);
        if (!state.getStringSet("slots", java.util.Set.of()).contains(slot)) return;
        long remaining = due - System.currentTimeMillis();
        if (remaining <= 0) {
            scheduleNext(c);
            return;
        }

        try {
            var clockSlots = new java.util.HashSet<>(state.getStringSet("clockSlots", java.util.Set.of()));
            boolean useClock = clockSlots.contains(slot) || (remaining <= NEAR_DEADLINE_MS && xiaomiIdle(c));
            if (registerDue(c, due, alarm(c, due), useClock)) clockSlots.add(slot);
            else clockSlots.remove(slot);
            state.edit().putStringSet("clockSlots", clockSlots).apply();
        } catch (IllegalStateException | SecurityException unavailable) {
            reconcile(c, true);
        }
    }

    static void test(Context c){
        long at=System.currentTimeMillis()+10000;
        Intent i=new Intent(c,Reminders.class).setAction(TEST).putExtra("due",at);
        register(c,at,PendingIntent.getBroadcast(c,9,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
    }
    @Override public void onReceive(Context c,Intent i){
        String action=i.getAction();channels(c);
        if(Timers.ACTION.equals(action)){Timers.receive(c,i);return;}
        if(TEST.equals(action)){
            post(c,"测试提醒",i.getLongExtra("due",0),CHANNEL,()->c.getSystemService(NotificationManager.class).notify(787,
                new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_reminder).setContentTitle("刺猬待办 · 测试提醒")
                .setContentText("请检查是否听到提示音和振动").setAutoCancel(true).build()));
            TaskStore.signalChange(c);return;
        }
        if(Intent.ACTION_TIMEZONE_CHANGED.equals(action)||Intent.ACTION_TIME_CHANGED.equals(action))Utilities.resetTimes(c);
        if(Intent.ACTION_BOOT_COMPLETED.equals(action)||Intent.ACTION_MY_PACKAGE_REPLACED.equals(action))Suggestions.restore(c);
        // Re-arm only a slot delivered early. System changes still rebuild the schedule.
        if(FIRE.equals(action) && i.getData()!=null){
            try {
                long due=Long.parseLong(i.getData().getLastPathSegment());
                if (due <= System.currentTimeMillis()) scheduleNext(c);
                else rearmEarly(c, due);
                return;
            } catch(NumberFormatException ignored){ /* Legacy alarm, rebuild below. */ }
        }
        reconcile(c,true);
    }
    static void scheduleNext(Context c){reconcile(c,false);}
    static synchronized void reconcile(Context c,boolean force){
        channels(c);
        long now=System.currentTimeMillis();
        TaskStore store=TaskStore.get(c);
        java.util.Map<Utilities.Item,Utilities.Item> due=new java.util.LinkedHashMap<>();
        java.util.TreeSet<Long> times=new java.util.TreeSet<>();
        for(Utilities.Item i:Utilities.list(c,true)){
            if(!i.enabled())continue;
            Utilities.Item current=i;
            if (i.at() <= now) {
                current = i.advance(true, now);
                if (!Utilities.advanceIfCurrent(c, i, current)) continue;
                due.put(i, current);
            }
            long at=current.at();RepeatRule rule=current.rule();
            for(int j=0;j<(rule.kind()<2?3:2)&&at>0;j++){
                times.add(at);at=rule.next(at,java.time.ZoneId.systemDefault(),java.time.LocalTime.parse(i.detail()));
            }
        }
        var tasks=store.pendingReminders();
        for(var t:tasks)if(t.due()>now)times.add(t.due());
        AlarmManager a=c.getSystemService(AlarmManager.class);
        var state=prefs(c);var old=state.getStringSet("slots",java.util.Set.of());
        java.util.Set<String> next=new java.util.LinkedHashSet<>();
        // One wakeup per distinct timestamp. Bound the queue and refill on delivery.
        for(long at:times){if(next.size()==400)break;next.add(Long.toString(at));}
        if(force)a.cancel(alarm(c,0));
        for(String key:old)if(!next.contains(key))a.cancel(alarm(c,Long.parseLong(key)));
        boolean exact=a.canScheduleExactAlarms();
        // A system alarm clock can briefly take HyperOS out of Doze. Keep using it for
        // nearby deadlines until the current batch finishes, including messages arriving then.
        var clockSlots = new java.util.HashSet<>(state.getStringSet("clockSlots", java.util.Set.of()));
        clockSlots.retainAll(next);
        boolean nearAlarmClock = exact && (xiaomiIdle(c) || !clockSlots.isEmpty());
        for(var it=next.iterator();it.hasNext();){
            String key=it.next();
            if(!force&&old.contains(key)&&state.getBoolean("exact",false)==exact)continue;
            try {
                long at = Long.parseLong(key);
                boolean useClock = clockSlots.contains(key) || (nearAlarmClock && at - now <= NEAR_DEADLINE_MS);
                if (registerDue(c, at, alarm(c, at), useClock)) clockSlots.add(key);
                else clockSlots.remove(key);
            }
            catch(IllegalStateException | SecurityException e){it.remove();}
        }
        clockSlots.retainAll(next);
        state.edit().putInt("unregistered", times.size()-next.size()).putStringSet("slots", next)
                .putStringSet("clockSlots", clockSlots).putBoolean("exact", exact).putString("history", history(c)).apply();
        if(force)for(var t:Timers.list(c))Timers.schedule(c,t);

        due.forEach((item, nextItem) -> {
            synchronized (Utilities.class) {
                if (Utilities.current(c, nextItem))
                    post(c, "固定提醒", item.at(), REPEAT, () -> Utilities.notifyDue(c, item));
            }
        });
        boolean changed=!due.isEmpty();
        java.util.Set<String> blocked = new java.util.HashSet<>();
        var previousBlocked = state.getStringSet("blockedTasks", java.util.Set.of());
        boolean notificationsAllowed = allowed(c, CHANNEL);
        for(var t:tasks){
            if(t.due()>now)break;
            String key = t.id() + ":" + t.due();
            if (!notificationsAllowed) {
                blocked.add(key);
                if (previousBlocked.contains(key)) continue;
            }
            TaskStore.Task current = store.pendingAt(t.id(), t.due());
            if (current == null) continue;
            if (post(c, "待办提醒", current.due(), CHANNEL, () -> show(c, current))) {
                changed |= store.markReminded(current);
            }
        }
        if (!blocked.equals(previousBlocked)) state.edit().putStringSet("blockedTasks", blocked).apply();
        Maintenance.ensure(c,!times.isEmpty() || store.nextReminder()!=null);
        if(changed)TaskStore.signalChange(c);
    }
    static void dismiss(Context context, long id) {
        context.getSystemService(NotificationManager.class).cancel(Long.toString(id), 0);
    }

    private static void show(Context context, TaskStore.Task task) {
        PendingIntent openApp = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_reminder)
                .setContentTitle("待办到期")
                .setContentText(task.display())
                .setStyle(new Notification.BigTextStyle().bigText(task.body()))
                .setContentIntent(openApp)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .build();
        context.getSystemService(NotificationManager.class).notify(Long.toString(task.id()), 0, notification);
    }
}

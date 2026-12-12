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

    static final String TEST="com.wechattodo.assistant.TEST";
    static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("alarm_state",0);}
    static void channels(Context c){
        var settings = prefs(c);
        if (settings.contains("history")) settings.edit().remove("history").apply();
        NotificationManager n=c.getSystemService(NotificationManager.class);
        final String name = "到期提醒";
        NotificationChannel channel = n.getNotificationChannel(CHANNEL);
        if (channel == null || !name.contentEquals(channel.getName())) {
            NotificationChannel merged = new NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_HIGH);
            merged.setDescription("待办、固定提醒和倒计时结束时通知");
            merged.enableVibration(true);
            merged.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            n.createNotificationChannel(merged);
        }
        if (!settings.getBoolean("channelsMerged", false)) {
            for (String legacy : new String[]{"fixed_due", "timer_end"}) {
                if (n.getNotificationChannel(legacy) != null) n.deleteNotificationChannel(legacy);
            }
            settings.edit().putBoolean("channelsMerged", true).apply();
        }
    }
    static boolean canNotify(Context c){channels(c);return allowed(c,CHANNEL);}
    static boolean allowed(Context c,String id){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        NotificationChannel ch=n.getNotificationChannel(id);
        return n.areNotificationsEnabled()&&ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    enum Destination { APP, CHANNEL, EXACT, BACKGROUND, NONE }
    record Issue(String message, Destination destination, String channel) {}

    static boolean appEnabled(Context c) {
        return c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    enum Background {
        RESTRICTED("后台受限"), OPTIMIZED("系统优化中"), EXEMPT("已允许后台运行");
        final String label;
        Background(String label){this.label=label;}
    }

    static Background background(Context c){
        if(backgroundRestricted(c))return Background.RESTRICTED;
        return c.getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName())
                ?Background.EXEMPT:Background.OPTIMIZED;
    }

    static boolean backgroundRestricted(Context c) {
        return c.getSystemService(ActivityManager.class).isBackgroundRestricted();
    }

    static void warnIfUnavailable(Context c,String channel){
        channels(c);
        String message=!allowed(c,channel)?"通知未开启，请在设置中允许该提醒":
            !c.getSystemService(AlarmManager.class).canScheduleExactAlarms()?"未允许准时提醒，通知可能延迟":null;
        if(message!=null)android.widget.Toast.makeText(c,message,android.widget.Toast.LENGTH_LONG).show();
    }

    static Issue issue(Context c) {
        if (!appEnabled(c)) return new Issue("通知未开启，点击允许通知", Destination.APP, null);
        channels(c);

        if (!allowed(c, CHANNEL)) return new Issue("到期提醒未开启", Destination.CHANNEL, CHANNEL);
        if (!c.getSystemService(AlarmManager.class).canScheduleExactAlarms())
            return new Issue("未开启精确提醒，提醒可能延迟", Destination.EXACT, null);
        if (backgroundRestricted(c))
            return new Issue("后台运行受限，请在电池设置中允许后台运行", Destination.BACKGROUND, null);
        int missing = prefs(c).getInt("unregistered", 0);
        if (missing > 0) return new Issue(missing + " 个提醒时间暂未登记", Destination.NONE, null);
        return new Issue("", Destination.NONE, null);
    }
    static boolean post(Context c, String channel, Runnable send) {
        if (!allowed(c, channel)) return false;
        try {
            send.run();
            return true;
        } catch (RuntimeException error) {
            return false;
        }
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
        Intent i=new Intent(c,Reminders.class).setAction(TEST).setData(android.net.Uri.parse("hedgehog://test/"+CHANNEL));
        register(c,at,PendingIntent.getBroadcast(c,9,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
    }
    @Override public void onReceive(Context c,Intent i){
        String action=i.getAction();channels(c);
        if(Timers.ACTION.equals(action)){Timers.receive(c,i);return;}
        if(TEST.equals(action)){
            String id=CHANNEL;
            String name=c.getSystemService(NotificationManager.class).getNotificationChannel(id).getName().toString();
            // Exercise the real channel once without starting a looping timer or creating a task.
            post(c,id,()->c.getSystemService(NotificationManager.class).notify(id,787,
                new Notification.Builder(c,id).setSmallIcon(R.drawable.ic_reminder).setContentTitle(name+" · 测试")
                .setContentText("请核对声音、振动和通知显示").setAutoCancel(true).build()));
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
    private static final java.util.concurrent.atomic.AtomicBoolean cold = new java.util.concurrent.atomic.AtomicBoolean(true);
    private static final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.atomic.AtomicBoolean queued=new java.util.concurrent.atomic.AtomicBoolean();
    static void refreshOnResume(Context context){
        Context app=context.getApplicationContext();
        if(!queued.compareAndSet(false,true))return;
        worker.execute(()->{
            queued.set(false);
            scheduleNext(app);
        });
    }
    static void scheduleNext(Context c){reconcile(c,cold.getAndSet(false));}
    static synchronized void reconcile(Context c,boolean force){
        channels(c);
        long now=System.currentTimeMillis();
        TaskStore store=TaskStore.get(c);
        java.util.Map<Utilities.Item,Utilities.Item> due=new java.util.LinkedHashMap<>();
        java.util.TreeSet<Long> times=new java.util.TreeSet<>();
        for(Utilities.Item i:Utilities.list(c,true)){
            long pending=Utilities.prefs(c).getLong("pending:"+i.id(),0);
            if(pending>0 && now-pending>15*60_000L){
                synchronized(Utilities.class){
                    String key="pending:"+i.id();
                    if(Utilities.prefs(c).getLong(key,0)==pending)Utilities.prefs(c).edit().remove(key).apply();
                }
            }
            if(ReminderPolicy.retry(pending,now) && allowed(c,CHANNEL))
                due.put(new Utilities.Item(i.id(),i.title(),i.detail(),i.days(),true,pending,i.origin()),i);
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
                .putStringSet("clockSlots", clockSlots).putBoolean("exact", exact).apply();
        cold.set(false);
        if(force)for(var t:Timers.list(c))Timers.schedule(c,t);

        due.forEach((item, nextItem) -> {
            synchronized (Utilities.class) {
                String key="pending:"+item.id();
                if (Utilities.current(c,nextItem) && Utilities.prefs(c).getLong(key,0)==item.at()
                        && post(c,CHANNEL,()->Utilities.notifyDue(c,item)))
                    Utilities.prefs(c).edit().remove(key).apply();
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
            if (post(c, CHANNEL, () -> show(c, current))) {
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

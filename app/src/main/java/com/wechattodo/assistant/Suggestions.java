package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.UUID;
import static com.wechattodo.assistant.SuggestionPolicy.Slot;

public final class Suggestions extends BroadcastReceiver {
    static final String CHANNEL="task_suggestions";
    static final String CHANNEL_NAME="询问是否添加待办";
    private static final long DAY=86400000L;
    static SharedPreferences prefs(Context c){
        SharedPreferences p=c.getSharedPreferences(CHANNEL,0);
        if(p.contains("enabled"))p.edit().remove("enabled").apply();
        resetLegacyTimes(p);
        return p;
    }
    // Both the listener and settings can be the first caller after an upgrade.
    static synchronized void resetLegacyTimes(SharedPreferences p){
        String marker="commonTimesInitialized";
        if(p.getBoolean(marker,false))return;
        var edit=p.edit();
        for(Slot slot:Slot.values()){
            edit.remove(slot.name()).remove("last"+slot).remove("count"+slot);
        }
        edit.putBoolean(marker,true).apply();
    }
    static LocalTime time(SharedPreferences p, Slot slot){
        return LocalTime.parse(p.getString(slot.name(),slot.initial().toString()));
    }
    // Older versions use the same value for learned suggestions and manual settings.
    static boolean confirmed(SharedPreferences p, Slot slot){
        return Slot.COMMON.contains(slot) && p.contains(slot.name()) && p.getBoolean("confirmed:"+slot,false);
    }
    static void setTime(Context c,Slot slot,LocalTime value){
        choose(prefs(c),slot,value);
        CloudSync.changed(c);
    }
    static void choose(SharedPreferences p,Slot slot,LocalTime value){
        var edit=p.edit().remove("last"+slot).remove("count"+slot);
        if(value==null) edit.remove(slot.name()).remove("confirmed:"+slot);
        else edit.putString(slot.name(),value.toString()).putBoolean("confirmed:"+slot,true);
        edit.apply();
    }
    private static void saveTime(SharedPreferences p,Slot s,LocalTime t){
        p.edit().putString(s.name(),t.toString()).remove("last"+s).remove("count"+s).apply();
    }
    // Three consecutive confirmations of the same alternative, on the suggested day.
    static void learn(SharedPreferences p,String key,long proposed,long chosen){
        if(key.isEmpty() || p.getBoolean("confirmed:"+key,false))return;
        ZoneId zone=ZoneId.systemDefault();
        var before=Instant.ofEpochMilli(proposed).atZone(zone);
        var after=Instant.ofEpochMilli(chosen).atZone(zone);
        if(!before.toLocalDate().equals(after.toLocalDate()))return;
        String value=after.toLocalTime().toString();
        int count=value.equals(p.getString("last"+key,""))?p.getInt("count"+key,0)+1:1;
        if(count>=3)saveTime(p,Slot.valueOf(key),after.toLocalTime());
        else p.edit().putString("last"+key,value).putInt("count"+key,count).apply();
    }
    private static PendingIntent action(Context c,String id,String action){
        boolean edit=action.equals("edit") || action.equals("open");
        Intent i=new Intent(c,edit?SuggestionActivity.class:Suggestions.class)
            .setAction(action).setData(Uri.parse("todo-suggestion://local/"+id));
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        return edit?PendingIntent.getActivity(c,0,i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK),flags)
                   :PendingIntent.getBroadcast(c,0,i,flags);
    }
    static void prune(Context c){
        var p=prefs(c);long now=System.currentTimeMillis();
        for(String k:p.getAll().keySet()){
            if(k.startsWith("seen:") && p.getLong(k,0)<now)p.edit().remove(k).apply();
            if(k.startsWith("expires:") && p.getLong(k,0)<=now)finish(c,k.substring(8));
        }
    }
    static void ensureChannel(Context c){
        var manager=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
        if(channel==null){
            channel=new NotificationChannel(CHANNEL,CHANNEL_NAME,NotificationManager.IMPORTANCE_HIGH);
            channel.setSound(null,null);
            channel.enableVibration(false);
        }else if(CHANNEL_NAME.contentEquals(channel.getName())){
            return;
        }else{
            channel.setName(CHANNEL_NAME);
        }
        manager.createNotificationChannel(channel);
    }
    static void offer(Context c,String label,TaskStore.Origin origin,String original,String body,String message,
                      long received,long stamp,SuggestionPolicy.Plan plan){
        ensureChannel(c);
        if(!Reminders.allowed(c,CHANNEL))return;
        var manager=c.getSystemService(NotificationManager.class);
        var p=prefs(c);
        long now=System.currentTimeMillis(), due=plan.due();
        prune(c);
        String key=origin+"\n"+label+"\n"+original.replaceAll("[\\s，,。.!！]+","")+"\n"+
                Instant.ofEpochMilli(stamp>0?stamp:received).atZone(ZoneId.systemDefault()).toLocalDate();
        String id=UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
        if(p.contains("seen:"+id)||due<=now)return;
        long expires=Math.min(due,now+DAY);
        p.edit().putLong("seen:"+id,now+2*DAY).putLong("expires:"+id,expires)
            .putString("message:"+id,message).putString("body:"+id,body).putString("original:"+id,original).putString("label:"+id,label)
            .putString("pkg:"+id,origin.packageName()).putString("sender:"+id,origin.sender())
            .putLong("stamp:"+id,stamp).putLong("due:"+id,due).putString("slot:"+id,plan.slot()).apply();
        post(c,id);
    }
    static void restore(Context c){
        prune(c);
        for(String key:prefs(c).getAll().keySet())
            if(key.startsWith("body:"))post(c,key.substring(5));
    }
    private static void post(Context c,String id){
        var manager=c.getSystemService(NotificationManager.class);
        var p=prefs(c);
        long now=System.currentTimeMillis(),due=p.getLong("due:"+id,0),expires=p.getLong("expires:"+id,0);
        if(expires<=now || !manager.areNotificationsEnabled())return;
        String body=p.getString("body:"+id,"");
        String who=p.getString("sender:"+id,p.getString("label:"+id,""));
        String when=TaskTime.compact(due,now,ZoneId.systemDefault());
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_reminder)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true)
            .setSubText(who).setContentTitle("是否添加待办？  "+when).setContentText(body)
            .setStyle(new Notification.BigTextStyle().bigText(body+"\n建议提醒时间  "+when))
            .setTimeoutAfter(expires-now).setContentIntent(action(c,id,"open")).setDeleteIntent(action(c,id,"ignore"))
            .addAction(new Notification.Action.Builder(null,"忽略",action(c,id,"ignore")).build())
            .addAction(new Notification.Action.Builder(null,"调整",action(c,id,"edit")).setAuthenticationRequired(true).build())
            .addAction(new Notification.Action.Builder(null,"添加",action(c,id,"add")).setAuthenticationRequired(true).build()).build();
        manager.notify(id,1,n);
    }
    static void finish(Context c,String id){
        var e=prefs(c).edit();
        for(String k:new String[]{"message","body","original","label","pkg","sender","stamp","due","slot","expires"})e.remove(k+":"+id);
        e.apply();
        c.getSystemService(NotificationManager.class).cancel(id,1);
    }
    static boolean valid(Context c,String id){
        return prefs(c).getLong("expires:"+id,0)>System.currentTimeMillis();
    }
    static void accept(Context c,String id,String body,long due){
        var p=prefs(c);
        if(!valid(c,id)||due<=System.currentTimeMillis()){
            Toast.makeText(c,"建议已失效，未添加",Toast.LENGTH_SHORT).show();return;
        }
        var task=TaskStore.get(c).add(p.getString("label:"+id,""),p.getString("original:"+id,""),body,due,
            p.getLong("stamp:"+id,0),new TaskStore.Origin(p.getString("pkg:"+id,""),p.getString("sender:"+id,null)));
        if(task!=null){
            learn(p,p.getString("slot:"+id,""),p.getLong("due:"+id,0),due);
            Reminders.scheduleNext(c);
            TaskStore.signalChange(c);
        }
        finish(c,id);
        Toast.makeText(c,task==null?"已处理，无需重复添加":"已添加待办",Toast.LENGTH_SHORT).show();
    }
    @Override public void onReceive(Context c,Intent i){
        String id=i.getData().getLastPathSegment();
        if("add".equals(i.getAction()))accept(c,id,SuggestionPolicy.title(prefs(c).getString("body:"+id,"")),prefs(c).getLong("due:"+id,0));
        else finish(c,id);
    }
}

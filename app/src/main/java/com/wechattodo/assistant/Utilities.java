package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Telephony;
import android.service.notification.StatusBarNotification;
import java.time.*;
import java.util.*;
import org.json.*;

final class Utilities {
    record Item(String id,String title,String detail,int days,boolean enabled,long at,String origin){
        boolean repeat(){return days!=0;}
        RepeatRule rule(){return RepeatRule.read(days,origin);}
        Item advance(boolean active,long now){
            long next=active?rule().next(now,ZoneId.systemDefault(),LocalTime.parse(detail)):0;
            return new Item(id,title,detail,days,next>0,next,origin);
        }
    }
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("utility_lists",0);}
    static List<Item> list(Context c,boolean repeat){
        List<Item> result=new ArrayList<>();
        for(var e:prefs(c).getAll().entrySet()){
            if(e.getKey().startsWith("pending:"))continue;
            if(!e.getKey().startsWith(repeat?"r":"p"))continue;
            try{
                result.add(decode(e.getKey(), (String)e.getValue()));
            }catch(JSONException ignored){}
        }
        result.sort(repeat?Comparator.comparing(Item::enabled).reversed().thenComparingLong(Item::at):Comparator.comparingLong(Item::at).reversed());
        return result;
    }
    static int count(Context c,boolean repeat){return (int)list(c,repeat).stream().filter(Item::enabled).count();}
    private static Item decode(String id, String raw) throws JSONException {
        JSONArray a = new JSONArray(raw);
        return new Item(id, a.getString(0), a.getString(1), a.getInt(2), a.getBoolean(3),
                a.getLong(4), a.getString(5));
    }
    private static String encode(Item i) {
        return new JSONArray().put(i.title).put(i.detail).put(i.days).put(i.enabled).put(i.at).put(i.origin).toString();
    }
    static synchronized boolean current(Context c, Item item) {
        String raw = prefs(c).getString(item.id(), null);
        try { return raw != null && item.equals(decode(item.id(), raw)); }
        catch (JSONException invalid) { return false; }
    }
    static synchronized boolean advanceIfCurrent(Context c, Item old, Item next) {
        if (!current(c, old)) return false;
        prefs(c).edit().putString(next.id,encode(next)).putLong("pending:"+next.id,old.at).apply();
        return true;
    }
    static synchronized void put(Context c,Item i){
        prefs(c).edit().putString(i.id,encode(i)).remove("pending:"+i.id).apply();
        if(i.repeat()&&!i.enabled)c.getSystemService(NotificationManager.class).cancel(i.id,0);
    }
    static synchronized void remove(Context c,Item i){
        prefs(c).edit().remove(i.id).remove("pending:"+i.id).apply();
        PhotoStore.clear(c,"r"+i.id);
        c.getSystemService(NotificationManager.class).cancel(i.id,0);
    }
    static synchronized void resetTimes(Context c){
        for(Item i:list(c,true))if(i.enabled)put(c,i.advance(true,System.currentTimeMillis()));
    }
    static void notifyDue(Context c,Item i){
        Intent open=MainActivity.reminderIntent(c);
        Notification n=new Notification.Builder(c,Reminders.CHANNEL).setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(i.title).setContentText("固定提醒 · "+i.detail)
            .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(c,431,open,PendingIntent.FLAG_IMMUTABLE)).setAutoCancel(true).build();
        c.getSystemService(NotificationManager.class).notify(i.id,0,n);
    }
    static boolean capture(Context c,StatusBarNotification posted){
        String pkg=posted.getPackageName();
        if(!Set.of("com.android.mms","com.google.android.apps.messaging","com.samsung.android.messaging",
                "com.android.messaging","com.miui.mms","com.huawei.message").contains(pkg)
                && !pkg.equals(Telephony.Sms.getDefaultSmsPackage(c)))return false;
        Notification n=posted.getNotification();
        if(n.extras==null)return true;
        long postedAt=posted.getPostTime();
        var messages=Notification.MessagingStyle.Message.getMessagesFromBundleArray(n.extras.getParcelableArray(Notification.EXTRA_MESSAGES,Bundle.class));
        if(!messages.isEmpty()){
            for(var m:messages){
                if(m.getText()==null||m.getSenderPerson()==null)continue;
                long t=m.getTimestamp();
                if(t>0&&t<postedAt-86400000L)continue;
                ingest(c,m.getText().toString(),t>0?t:postedAt,t>0?"短信时间":"通知时间");
            }
        }else{
            CharSequence[] lines=n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if(lines!=null&&lines.length>0){
                for(CharSequence line:lines)if(line!=null)ingest(c,line.toString(),postedAt,"通知时间");
                return true;
            }
            if((n.flags&Notification.FLAG_GROUP_SUMMARY)!=0)return true;
            CharSequence body=n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if(body==null||body.length()==0)body=n.extras.getCharSequence(Notification.EXTRA_TEXT);
            if(body!=null)ingest(c,body.toString(),postedAt,"通知时间");
        }
        return true;
    }
    static void ingest(Context c,String body,long received,String origin){
        if(body.length()>4096)return;
        int split=body.indexOf('\n');
        if(split>0&&!UtilityRules.codes(body.substring(0,split)).isEmpty()&&!UtilityRules.codes(body.substring(split+1)).isEmpty()){
            ingest(c,body.substring(0,split),received,origin);
            ingest(c,body.substring(split+1),received,origin);
            return;
        }
        Set<String> codes=UtilityRules.codes(body);
        if(codes.isEmpty())return;
        String address=UtilityRules.address(body);
        Long arrival=UtilityRules.arrival(body,received,ZoneId.systemDefault());
        long now=System.currentTimeMillis();
        SharedPreferences p=prefs(c);
        for(var e:p.getAll().entrySet())if(e.getKey().startsWith("seen:")&&(Long)e.getValue()<now-3*86400000L)p.edit().remove(e.getKey()).apply();
        for(String code:codes){
            // Keep only a short-lived fingerprint to suppress re-posts after pickup.
            String key="seen:"+UUID.nameUUIDFromBytes((code+"\n"+address).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if(p.getLong(key,0)>received-86400000L)continue;
            p.edit().putLong(key,received).apply();
            if(list(c,false).stream().anyMatch(i->i.title.equals(code)&&i.detail.equals(address)))continue;
            put(c,new Item("p"+UUID.randomUUID(),code,address,0,true,arrival==null?received:arrival,arrival==null?origin:"到达时间"));
            TaskStore.signalChange(c);
        }
    }
}

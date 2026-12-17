package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.*;
import org.json.*;

final class Timers {
    static final String ACTION="com.wechattodo.assistant.TIMER";
    record Timer(String id,String name,long total,long wall,long elapsed,int boot,boolean fixed,long paused,boolean ringing,boolean suppressed){
        boolean shouldAlert(){return ringing && !suppressed;}
        long left(Context c){
            if(ringing)return 0;
            if(paused>0)return paused;
            return Math.max(0,!fixed&&boot==bootId(c)?elapsed-SystemClock.elapsedRealtime():wall-System.currentTimeMillis());
        }
        Timer pause(Context c){return paused>0?start(c,id,name,total,paused,false):new Timer(id,name,total,wall,elapsed,boot,false,Math.max(1,left(c)),false,false);}
    }
    static int bootId(Context c){return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
    static Timer start(Context c,String id,String name,long total,long left,boolean fixed){
        return new Timer(id,name,total,System.currentTimeMillis()+left,SystemClock.elapsedRealtime()+left,bootId(c),fixed,0,false,false);
    }
    static SharedPreferences db(Context c){return c.getSharedPreferences("timers",0);}
    static List<Timer> list(Context c){
        List<Timer> out=new ArrayList<>();
        for(var e:db(c).getAll().entrySet())try{
            out.add(decode(e.getKey(),(String)e.getValue()));
        }catch(JSONException ignored){}
        out.sort(Comparator.comparingLong(t->t.paused>0?Long.MAX_VALUE:t.wall));return out;
    }
    private static Timer decode(String id,String raw) throws JSONException {
        JSONArray a=new JSONArray(raw);
        return new Timer(id,a.getString(0),a.getLong(1),a.getLong(2),a.getLong(3),
                a.getInt(4),a.getBoolean(5),a.getLong(6),a.getBoolean(7),a.optBoolean(8,false));
    }
    static Timer get(Context c,String id){
        String raw=db(c).getString(id,null);
        if(raw==null)return null;
        try{return decode(id,raw);}catch(JSONException invalid){return null;}
    }
    static void remember(Context c,Timer t){
        SharedPreferences p=c.getSharedPreferences("recentTimers",0);
        String s=new JSONArray().put(t.name).put(t.total).toString();
        List<String> values=new ArrayList<>();values.add(s);
        for(int i=0;i<3;i++){String v=p.getString(""+i,null);if(v!=null&&!values.contains(v))values.add(v);}
        var edit=p.edit();for(int i=0;i<Math.min(3,values.size());i++)edit.putString(""+i,values.get(i));edit.apply();
    }
    static synchronized void put(Context c,Timer t){
        db(c).edit().putString(t.id,new JSONArray().put(t.name).put(t.total).put(t.wall).put(t.elapsed).put(t.boot).put(t.fixed).put(t.paused).put(t.ringing).put(t.suppressed).toString()).apply();
    }
    static PendingIntent action(Context c,String id,String op){
        Intent i=new Intent(c,Reminders.class).setAction(ACTION).setData(Uri.parse("hedgehog://timer/"+id+"/"+op));
        return PendingIntent.getBroadcast(c,0,i,PendingIntent.FLAG_IMMUTABLE);
    }
    static PendingIntent open(Context c,String id){
        Intent i=new Intent(c,PlanActivity.class).setAction(ACTION).setData(Uri.parse("hedgehog://view/"+id))
            .putExtra("mode","timer").putExtra("id",id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c,0,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    static synchronized void schedule(Context c,Timer t){
        if(!t.equals(get(c,t.id)))return;
        AlarmManager a=c.getSystemService(AlarmManager.class);PendingIntent p=action(c,t.id,"fire");
        if(t.paused>0||t.ringing){a.cancel(p);return;}
        if (t.left(c) == 0) {
            recoverExpired(c, t);
            return;
        }
        long at=System.currentTimeMillis()+t.left(c);
        if(!t.fixed&&Math.abs(at-t.wall)>1500)put(c,start(c,t.id,t.name,t.total,t.left(c),false));
        Reminders.register(a, at, p, open(c, t.id), a.canScheduleExactAlarms());
    }
    static synchronized String finish(Context c,String id,boolean again){
        Timer t=get(c,id);if(t==null)return null;
        String nextId=null;
        c.getSystemService(AlarmManager.class).cancel(action(c,id,"fire"));
        c.getSystemService(NotificationManager.class).cancel(id,1);
        db(c).edit().remove(id).apply();
        if(again){
            // A finished timer may already have a cloud deletion. Restart as a new run.
            nextId=UUID.randomUUID().toString();
            Timer n=start(c,nextId,t.name,t.total,t.total,false);
            PhotoStore.save(c,"c"+n.id,PhotoStore.ids(c,"c"+id));
            put(c,n);
            schedule(c,n);
        }
        PhotoStore.clear(c,"c"+id);
        TaskStore.signalChange(c);
        return nextId;
    }
    private static final WeakHashMap<Activity,Map<String,AlertDialog>> dialogs=new WeakHashMap<>();
    static void alert(Activity a){
        if(a.isFinishing()||a.isDestroyed())return;
        // A restricted device can drop the alarm broadcast. Reconcile on return.
        for (Timer t : list(a)) {
            if (!t.ringing && t.paused == 0 && t.left(a) == 0) {
                recoverExpired(a, t);
            }
        }
        Map<String,AlertDialog> shown=dialogs.computeIfAbsent(a,k->new HashMap<>());
        boolean enabled = Reminders.canNotify(a);
        for(String id:new ArrayList<>(shown.keySet())){
            Timer t=get(a,id);if(!enabled||t==null||!t.shouldAlert())shown.get(id).dismiss();
        }
        if (!enabled) return;
        for(Timer t:list(a))if(t.shouldAlert()&&!shown.containsKey(t.id)){
            AlertDialog d=new ThemeUi.Builder(a).setTitle(t.name+"时间到").setMessage("倒计时已结束").setCancelable(false)
                .setNegativeButton("再来一次",(x,i)->finish(a,t.id,true)).setPositiveButton("停止",(x,i)->finish(a,t.id,false)).show();
            shown.put(t.id,d);d.setOnDismissListener(x->shown.remove(t.id));
        }
    }
    static synchronized void receive(Context c,Intent i){
        var path=i.getData().getPathSegments();Timer t=get(c,path.get(0));if(t==null)return;
        String op=path.get(1);
        if(!op.equals("fire")){if(t.ringing)finish(c,t.id,op.equals("again"));return;}
        if(t.paused>0||t.ringing)return;
        if(t.left(c)>0){schedule(c,t);return;}
        expire(c, t, true);
    }

    // On return or rescheduling, keep older completions visible without a surprise repeating sound.
    private static void recoverExpired(Context c, Timer t) {
        long late = !t.fixed && t.boot == bootId(c)
                ? SystemClock.elapsedRealtime() - t.elapsed
                : System.currentTimeMillis() - t.wall;
        expire(c, t, late < java.util.concurrent.TimeUnit.MINUTES.toMillis(1));
    }

    // Persist first so a late broadcast is harmless.
    private static synchronized void expire(Context c, Timer t, boolean notify) {
        if(!t.equals(get(c,t.id)))return;
        // Retain finished timers and their photos without replaying an explicitly blocked alert.
        boolean suppressed = !Reminders.canNotify(c);
        put(c,new Timer(t.id,t.name,t.total,t.wall,t.elapsed,t.boot,t.fixed,0,true,suppressed));
        TaskStore.signalChange(c);
        if (!notify || suppressed) return;
        Notification n=new Notification.Builder(c,Reminders.CHANNEL).setSmallIcon(R.drawable.ic_reminder)
          .setContentTitle(t.name+"时间到").setContentText("倒计时已结束").setContentIntent(open(c,t.id))
          .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PRIVATE)
          .setDeleteIntent(action(c,t.id,"stop")).addAction(new Notification.Action.Builder(null,"再来一次",action(c,t.id,"again")).build())
          .addAction(new Notification.Action.Builder(null,"停止",action(c,t.id,"stop")).build()).build();
        n.flags|=Notification.FLAG_INSISTENT;
        Reminders.post(c,()->c.getSystemService(NotificationManager.class).notify(t.id,1,n));
    }
}

package com.wechattodo.assistant;
import android.app.job.*;
import android.content.*;

public final class Maintenance extends JobService {
    static void ensure(Context c,boolean needed){
        JobScheduler jobs=c.getSystemService(JobScheduler.class);
        if(!needed){jobs.cancel(917);return;}
        if(jobs.getPendingJob(917)==null)jobs.schedule(new JobInfo.Builder(917,new ComponentName(c,Maintenance.class))
            .setPeriodic(86400000L).setPersisted(true).build());
    }
    public boolean onStartJob(JobParameters p){
        new Thread(()->{try{Reminders.reconcile(this,true);}finally{jobFinished(p,false);}},"reminder-check").start();
        return true;
    }
    public boolean onStopJob(JobParameters p){return true;}
}

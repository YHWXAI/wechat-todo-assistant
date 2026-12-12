package com.wechattodo.assistant;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Future;

public final class CloudSyncJob extends JobService {
    private final Map<Integer, Future<?>> running = new HashMap<>();

    @Override public boolean onStartJob(JobParameters params) {
        if (!CloudSync.enabled(this)) return false;
        var main = new Handler(Looper.getMainLooper());
        running.put(params.getJobId(), CloudSync.IO.submit(() -> {
            boolean reschedule = CloudSync.sync(getApplicationContext(), false).retry();
            main.post(() -> {
                if (running.remove(params.getJobId()) != null) jobFinished(params, reschedule);
            });
        }));
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        Future<?> job = running.remove(params.getJobId());
        if (job != null) job.cancel(true);
        return CloudSync.enabled(this);
    }
}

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
            boolean retry = false;
            try {
                var result = CloudSync.run(getApplicationContext(), false);
                if (CloudSync.enabled(this)) CloudApi.state(this).edit().putBoolean("ever_backed_up", true)
                        .putString(CloudSync.STATUS,
                                result.conflict() ? "存在同步冲突，本机内容已保留" : "已同步").apply();
            } catch (Exception error) {
                retry = !(error instanceof CloudApi.HttpError failure && failure.status == 401);
                if (CloudSync.enabled(this)) CloudApi.state(this).edit().putString(CloudSync.STATUS,
                        retry ? "待同步，将在联网后重试" : "登录已到期，请重新验证").apply();
            }
            boolean reschedule = retry && CloudSync.enabled(this);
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

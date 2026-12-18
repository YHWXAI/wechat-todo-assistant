package com.wechattodo.assistant;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Base64;

import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;

final class CloudSync {
    static final ScheduledExecutorService IO = Executors.newSingleThreadScheduledExecutor();
    private static final int CHANGE_JOB = 617331;
    private static final int PERIODIC_JOB = 617332;
    // Suppress callbacks from applying a download, not edits on the UI thread.
    private static final ThreadLocal<Boolean> applying = new ThreadLocal<>();
    private static long generation;
    private static ScheduledFuture<?> pending;
    static final String STATUS = "sync_status";
    static final String LAST_SYNC = "last_successful_sync";

    private CloudSync() {}

    static boolean enabled(Context context) {
        return CloudApi.configured(context) && CloudApi.state(context).getBoolean(CloudApi.ENABLED, false);
    }

    static boolean notesEnabled(Context context) {
        return enabled(context) && CloudApi.state(context).getBoolean(CloudApi.NOTES, false);
    }

    static void noteChanged(Context context) {
        if (notesEnabled(context)) changed(context);
    }

    static synchronized void changed(Context context) {
        if (Boolean.TRUE.equals(applying.get()) || !enabled(context)) return;
        var app = context.getApplicationContext();
        var state = CloudApi.state(app);
        if (state.getString(STATUS, "").contains("登录已到期")) return;
        state.edit().putString(STATUS, "待同步").apply();
        schedule(app);
        // Coalesce edits while the process is alive. JobScheduler covers process exit.
        long ticket = ++generation;
        if (pending != null) pending.cancel(false);
        pending = IO.schedule(() -> {
            synchronized (CloudSync.class) {
                if (ticket != generation || !enabled(app)) return;
                pending = null;
            }
            sync(app, true);
        }, 3, TimeUnit.SECONDS);
    }

    static void schedule(Context context) {
        if (!enabled(context)) return;
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        var service = new ComponentName(context, CloudSyncJob.class);
        if (scheduler.getPendingJob(CHANGE_JOB) == null) {
            scheduler.schedule(new JobInfo.Builder(CHANGE_JOB, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(5000).setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
        }
        if (scheduler.getPendingJob(PERIODIC_JOB) == null) {
            scheduler.schedule(new JobInfo.Builder(PERIODIC_JOB, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(30 * 60_000L).build());
        }
    }

    private static void clearPending() {
        generation++;
        if (pending != null) pending.cancel(false);
        pending = null;
    }

    static synchronized void cancel(Context context) {
        clearPending();
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) {
            scheduler.cancel(CHANGE_JOB);
            scheduler.cancel(PERIODIC_JOB);
        }
    }

    record Outcome(String message, boolean retry) {}

    // All upload paths run on IO. Never acknowledge edits made after the snapshot.
    static Outcome sync(Context context, boolean localTimer) {
        long ticket;
        synchronized (CloudSync.class) {
            if (!enabled(context)) return new Outcome("自动同步已关闭", false);
            ticket = generation;
        }
        String message;
        boolean retry = false;
        boolean completed = false;
        boolean resultConflict = false;
        try {
            var result = run(context, Mode.AUTO, notesEnabled(context), epoch(context));
            completed = true;
            resultConflict = result.conflict();
            message = resultConflict ? "存在同步冲突，本机内容已保留" : "已同步";
        } catch (Exception error) {
            if (error instanceof CloudApi.HttpError stale && stale.status == 412) {
                return new Outcome(CLEARED, false);
            }
            retry = !(error instanceof CloudApi.HttpError failure && failure.status == 401);
            message = retry ? "待同步，将在联网后重试" : "登录已到期，请重新验证";
        }
        synchronized (CloudSync.class) {
            if (!enabled(context)) return new Outcome("自动同步已关闭", false);
            if (ticket != generation) return new Outcome("待同步", true);
            if (completed) {
                clearPending();
                if (localTimer) {
                    var scheduler = context.getSystemService(JobScheduler.class);
                    if (scheduler != null) scheduler.cancel(CHANGE_JOB);
                }
            }
            var edit = CloudApi.state(context).edit().putString(STATUS, message);
            if (completed) edit.putBoolean("ever_backed_up", true);
            if (completed && !resultConflict) edit.putLong(LAST_SYNC, System.currentTimeMillis());
            edit.apply();
            return new Outcome(message, retry);
        }
    }

    private static final String EPOCH = "sync_epoch";
    static final String CLEARED = "云端已清空，本机内容已保留";

    private static void pauseAfterClear(Context context) {
        CloudApi.state(context).edit().putBoolean(CloudApi.ENABLED, false).putBoolean(CloudApi.NOTES, false)
                .putBoolean("ever_backed_up", false).remove(LAST_SYNC).putString(STATUS, CLEARED).apply();
        cancel(context);
    }

    // Only called on IO. A new epoch can be adopted for reading, never for
    // automatic uploads. The owner must explicitly opt back in after a wipe.
    static JSONObject summary(Context context) throws Exception {
        var result = CloudApi.json("GET", "/v1/records/summary", CloudApi.token(context), null);
        adoptEpoch(context, result.getLong("epoch"));
        return result;
    }

    static void clearCloud(Context context, JSONObject summary) throws Exception {
        long epoch = summary.getLong("epoch");
        var result = CloudApi.json("POST", "/v1/records/clear?epoch=" + epoch, CloudApi.token(context),
                new JSONObject().put("revision", summary.getLong("revision")));
        adoptEpoch(context, result.getLong("epoch"));
    }

    private static void adoptEpoch(Context context, long epoch) {
        var state = CloudApi.state(context);
        if (!state.contains(EPOCH) && !enabled(context) && !state.contains(STATUS)
                && !state.getBoolean("ever_backed_up", false)) {
            // A first login has no previous cloud generation or local sync index.
            state.edit().putLong(EPOCH, epoch).apply();
            return;
        }
        if (state.getLong(EPOCH, 0) == epoch) return;
        pauseAfterClear(context);
        try (var index = new Index(context)) {
            var db = index.getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("record_sync", null, null);
                db.delete("photo_sync", null, null);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        state.edit().remove("cursor_tasks").remove("cursor_all").putLong(EPOCH, epoch).apply();
    }

    record Result(int changed, boolean conflict) {}
    private record Entry(String kind, long revision, String hash) {}

    private enum Mode { AUTO, ONCE, RESTORE }

    private static long epoch(Context context) {
        return CloudApi.state(context).getLong(EPOCH, 0);
    }

    static Result restore(Context context) throws Exception {
        return run(context, Mode.RESTORE, true, epoch(context));
    }

    // A single user-authorized pass. Never toggle automatic sync, persist the
    // notes selection, enqueue a retry or acknowledge edits made after the snapshot.
    static Result syncOnce(Context context, boolean notes, long confirmedEpoch) throws Exception {
        if (epoch(context) != confirmedEpoch) throw new CloudApi.HttpError(412);
        Result result = run(context, Mode.ONCE, notes, confirmedEpoch);
        var edit = CloudApi.state(context).edit().putBoolean("ever_backed_up", true);
        if (!enabled(context)) edit.remove(STATUS);
        if (!result.conflict()) edit.putLong(LAST_SYNC, System.currentTimeMillis());
        edit.apply();
        return result;
    }

    private static Result run(Context context, Mode mode, boolean notes, long epoch) throws Exception {
        if (!CloudApi.configured(context)) throw new IOException("云端服务未配置");
        String token = CloudApi.token(context);
        if (token == null) throw new CloudApi.HttpError(401);
        try {
            return transfer(context, mode, notes, new CloudApi.Backup(token, epoch));
        } catch (CloudApi.HttpError failure) {
            if (failure.status == 412) pauseAfterClear(context);
            throw failure;
        }
    }

    private static Result transfer(Context context, Mode mode, boolean notes, CloudApi.Backup backup) throws Exception {
        boolean restoreOnly = mode == Mode.RESTORE;
        boolean updateReminders = false;
        try (var index = new Index(context)) {
            SQLiteDatabase db = index.getWritableDatabase();
            var conflicts = new HashSet<String>();
            int changed = 0;
            var local = CloudData.snapshot(context, notes);
            var known = readIndex(db);
            if (!restoreOnly) {
                // Release cloud quota before sending newly added records or photos.
                for (var reference : known.entrySet()) {
                    if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    String id = reference.getKey();
                    Entry entry = reference.getValue();
                    if (entry.hash().isEmpty() || local.containsKey(id)
                            || (!notes && CloudData.isNote(entry.kind()))) continue;
                    try {
                        upload(db, backup, new CloudData.Item(id, entry.kind(), null), entry);
                    } catch (CloudApi.HttpError error) {
                        if (error.status != 409) throw error;
                        conflicts.add(id);
                    }
                }
                for (var item : local.values()) {
                    if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    Entry entry = known.get(item.id());
                    if (entry != null && entry.hash().isEmpty()) {
                        // This device already received a cloud deletion for this ID.
                        applying.set(true);
                        try {
                            updateReminders = true;
                            CloudData.apply(context, new CloudData.Item(item.id(), item.kind(), null));
                            changed++;
                        } finally {
                            applying.remove();
                        }
                        continue;
                    }
                    if (entry != null && sameContent(item, entry.hash())) continue;
                    var photos = CloudData.photoIds(item.data());
                    for (String image : photos) {
                        if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                        uploadIfNeeded(context, db, backup, image);
                    }
                    if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    try {
                        try {
                            upload(db, backup, item, entry);
                        } catch (CloudApi.HttpError error) {
                            if (error.status != 422 || photos.isEmpty()) throw error;
                            // A local upload marker can outlive an unreferenced cloud photo.
                            for (String image : photos) {
                                if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                                backup.uploadPhoto(image, PhotoStore.exportCloud(context, image));
                                savePhotoIndex(db, image);
                            }
                            if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                            upload(db, backup, item, entry);
                        }
                    } catch (CloudApi.HttpError error) {
                        if (error.status != 409) throw error;
                        conflicts.add(item.id());
                    }
                }
                known = readIndex(db);
            }
            // Read the latest state, including changes made on another phone since the last successful pull.
            String cursorKey = notes ? "cursor_all" : "cursor_tasks";
            long after = restoreOnly ? 0 : CloudApi.state(context).getLong(cursorKey, 0);
            boolean more;
            boolean refetched = false;
            pull:
            do {
                if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                var response = backup.records(after);
                var records = response.getJSONArray("records");
                if (records.length() > 0) local = CloudData.snapshot(context, notes);
                for (int i = 0; i < records.length(); i++) {
                    if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    var remote = records.getJSONObject(i);
                    String id = remote.getString("id");
                    String kind = remote.getString("kind");
                    if (!notes && CloudData.isNote(kind)) continue;
                    long revision = remote.getLong("revision");
                    Entry entry = known.get(id);
                    var existing = local.get(id);
                    boolean deleted = remote.getBoolean("deleted");
                    if (entry != null && revision <= entry.revision() && (!deleted || existing == null)) continue;
                    var incoming = new CloudData.Item(id, kind, deleted ? null : remote.getJSONObject("data"));
                    String incomingHash = hash(incoming);
                    if (existing != null && sameContent(existing, incomingHash)) {
                        remember(db, id, kind, revision, incomingHash);
                        continue;
                    }
                    if (!deleted && ((existing != null && (entry == null || !sameContent(existing, entry.hash())))
                            || (existing == null && entry != null && !entry.hash().isEmpty()))) {
                        conflicts.add(id);
                        continue;
                    }
                    boolean expired = CloudData.expiredTimer(incoming);
                    if (incoming.data() != null && !expired) {
                        for (String image : CloudData.photoIds(incoming.data())) {
                            if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                            if (!PhotoStore.hasCloudPhoto(context, image)) {
                                try {
                                    PhotoStore.importCloud(context, image, backup.downloadPhoto(image));
                                } catch (CloudApi.HttpError error) {
                                    if (error.status != 404 || refetched) throw error;
                                    // The record may have been deleted after we read this page.
                                    refetched = true;
                                    known = readIndex(db);
                                    more = true;
                                    continue pull;
                                }
                            }
                            savePhotoIndex(db, image);
                        }
                    }
                    if (mode == Mode.AUTO && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    applying.set(true);
                    try {
                        if (existing != null || (incoming.data() != null && !expired)) {
                            updateReminders = true;
                            CloudData.apply(context, incoming);
                            changed++;
                        }
                        remember(db, id, kind, revision, incomingHash);
                        if (deleted) conflicts.remove(id);
                    } finally {
                        applying.remove();
                    }
                }
                after = response.getLong("after");
                more = response.getBoolean("more");
                refetched = false;
                if (!restoreOnly && conflicts.isEmpty()) CloudApi.state(context).edit().putLong(cursorKey, after).apply();
            } while (more);
            return new Result(changed, !conflicts.isEmpty());
        } finally {
            // Refresh visible local data and schedule upcoming reminders after both completed and partial restores.
            if (updateReminders) {
                applying.set(true);
                try {
                    Reminders.scheduleNext(context);
                    TaskStore.signalChange(context);
                } finally {
                    applying.remove();
                }
            }
        }
    }

    private static void upload(SQLiteDatabase db, CloudApi.Backup backup, CloudData.Item item, Entry entry) throws Exception {
        var body = new JSONObject().put("kind", item.kind()).put("base", entry == null ? 0 : entry.revision())
                .put("deleted", item.data() == null);
        if (item.data() != null) body.put("data", item.data());
        var reply = backup.put(item.id(), body);
        remember(db, item.id(), item.kind(), reply.getLong("revision"), hash(item));
    }

    // A previous client included its inferred label in the saved digest. Never treat
    // removing that label as an edit, an upload or a conflict with another device.
    static boolean sameContent(CloudData.Item local, String digest) throws Exception {
        if (hash(local).equals(digest)) return true;
        if (!"task".equals(local.kind()) || local.data() == null || digest.isEmpty()) return false;
        JSONObject previous = new JSONObject(local.data().toString()).put("category", "WORK");
        return hash(new CloudData.Item(local.id(), local.kind(), previous)).equals(digest);
    }

    private static String hash(CloudData.Item item) throws Exception {
        if (item.data() == null) return "";
        return Base64.encodeToString(MessageDigest.getInstance("SHA-256")
                .digest(item.data().toString().getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
    }

    private static Map<String, Entry> readIndex(SQLiteDatabase db) {
        var known = new HashMap<String, Entry>();
        try (var rows = db.rawQuery("SELECT id,kind,revision,hash FROM record_sync", null)) {
            while (rows.moveToNext()) {
                known.put(rows.getString(0), new Entry(rows.getString(1), rows.getLong(2), rows.getString(3)));
            }
        }
        return known;
    }

    private static void remember(SQLiteDatabase db, String id, String kind, long revision, String hash) {
        var data = new ContentValues();
        data.put("id", id);
        data.put("kind", kind);
        data.put("revision", revision);
        data.put("hash", hash);
        if (db.insertWithOnConflict("record_sync", null, data, SQLiteDatabase.CONFLICT_REPLACE) < 0) {
            throw new IllegalStateException("同步版本保存失败");
        }
    }

    private static void uploadIfNeeded(Context context, SQLiteDatabase db, CloudApi.Backup backup, String id) throws IOException {
        try (var row = db.rawQuery("SELECT id FROM photo_sync WHERE id=?", new String[]{id})) {
            if (row.moveToFirst()) return;
        }
        backup.uploadPhoto(id, PhotoStore.exportCloud(context, id));
        savePhotoIndex(db, id);
    }

    private static void savePhotoIndex(SQLiteDatabase db, String id) {
        var photo = new ContentValues();
        photo.put("id", id);
        db.insertWithOnConflict("photo_sync", null, photo, SQLiteDatabase.CONFLICT_IGNORE);
    }

    private static final class Index extends SQLiteOpenHelper {
        Index(Context context) { super(context, "cloud_index.db", null, 1); }
        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE record_sync(id TEXT PRIMARY KEY,kind TEXT NOT NULL,revision INTEGER NOT NULL,hash TEXT NOT NULL)");
            db.execSQL("CREATE TABLE photo_sync(id TEXT PRIMARY KEY)");
        }
        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            throw new IllegalStateException("Unsupported sync index version");
        }
    }
}

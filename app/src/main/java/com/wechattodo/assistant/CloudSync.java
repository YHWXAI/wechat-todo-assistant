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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class CloudSync {
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final int CHANGE_JOB = 617331;
    private static final int PERIODIC_JOB = 617332;
    private static volatile boolean applying;
    static final String STATUS = "sync_status";

    private CloudSync() {}

    static boolean enabled(Context context) {
        return CloudApi.configured(context) && CloudApi.state(context).getBoolean(CloudApi.ENABLED, false);
    }

    static boolean notesEnabled(Context context) {
        return enabled(context) && CloudApi.state(context).getBoolean(CloudApi.NOTES, false);
    }

    static void schedule(Context context) {
        if (applying || !enabled(context)) return;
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

    static void cancel(Context context) {
        var scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) {
            scheduler.cancel(CHANGE_JOB);
            scheduler.cancel(PERIODIC_JOB);
        }
    }

    record Result(int changed, boolean conflict) {}
    private record Entry(String kind, long revision, String hash) {}

    static Result run(Context context, boolean restoreOnly) throws Exception {
        if (!CloudApi.configured(context) || (!restoreOnly && !enabled(context))) return new Result(0, false);
        String token = CloudApi.token(context);
        if (token == null) throw new CloudApi.HttpError(401);
        boolean notes = restoreOnly || CloudApi.state(context).getBoolean(CloudApi.NOTES, false);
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
                    if (!enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    String id = reference.getKey();
                    Entry entry = reference.getValue();
                    if (entry.hash().isEmpty() || local.containsKey(id)
                            || (!notes && CloudData.isNote(entry.kind()))) continue;
                    try {
                        upload(db, token, new CloudData.Item(id, entry.kind(), null), entry);
                    } catch (CloudApi.HttpError error) {
                        if (error.status != 409) throw error;
                        conflicts.add(id);
                    }
                }
                for (var item : local.values()) {
                    if (!enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    Entry entry = known.get(item.id());
                    if (entry != null && entry.hash().isEmpty()) {
                        // This device already received a cloud deletion for this ID.
                        applying = true;
                        try {
                            updateReminders = true;
                            CloudData.apply(context, new CloudData.Item(item.id(), item.kind(), null));
                            changed++;
                        } finally {
                            applying = false;
                        }
                        continue;
                    }
                    if (entry != null && hash(item).equals(entry.hash())) continue;
                    var photos = CloudData.photoIds(item.data());
                    for (String image : photos) {
                        if (!enabled(context)) return new Result(changed, !conflicts.isEmpty());
                        uploadIfNeeded(context, db, token, image);
                    }
                    if (!enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    try {
                        try {
                            upload(db, token, item, entry);
                        } catch (CloudApi.HttpError error) {
                            if (error.status != 422 || photos.isEmpty()) throw error;
                            // A local upload marker can outlive an unreferenced cloud photo.
                            for (String image : photos) {
                                if (!enabled(context)) return new Result(changed, !conflicts.isEmpty());
                                CloudApi.uploadPhoto(token, image, PhotoStore.exportCloud(context, image));
                                savePhotoIndex(db, image);
                            }
                            if (!enabled(context)) return new Result(changed, !conflicts.isEmpty());
                            upload(db, token, item, entry);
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
                if (!restoreOnly && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                var response = CloudApi.json("GET", "/v1/records?after=" + after, token, null);
                var records = response.getJSONArray("records");
                if (records.length() > 0) local = CloudData.snapshot(context, notes);
                for (int i = 0; i < records.length(); i++) {
                    if (!restoreOnly && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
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
                    if (existing != null && incomingHash.equals(hash(existing))) {
                        remember(db, id, kind, revision, incomingHash);
                        continue;
                    }
                    if (!deleted && ((existing != null && (entry == null || !hash(existing).equals(entry.hash())))
                            || (existing == null && entry != null && !entry.hash().isEmpty()))) {
                        conflicts.add(id);
                        continue;
                    }
                    if (incoming.data() != null) {
                        for (String image : CloudData.photoIds(incoming.data())) {
                            if (!restoreOnly && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                            if (!PhotoStore.hasCloudPhoto(context, image)) {
                                try {
                                    PhotoStore.importCloud(context, image, CloudApi.downloadPhoto(token, image));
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
                    if (!restoreOnly && !enabled(context)) return new Result(changed, !conflicts.isEmpty());
                    applying = true;
                    try {
                        if (existing != null || incoming.data() != null) {
                            updateReminders = true;
                            CloudData.apply(context, incoming);
                            changed++;
                        }
                        remember(db, id, kind, revision, incomingHash);
                        if (deleted) conflicts.remove(id);
                    } finally {
                        applying = false;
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
                applying = true;
                try {
                    Reminders.scheduleNext(context);
                    TaskStore.signalChange(context);
                } finally {
                    applying = false;
                }
            }
        }
    }

    private static void upload(SQLiteDatabase db, String token, CloudData.Item item, Entry entry) throws Exception {
        var body = new JSONObject().put("kind", item.kind()).put("base", entry == null ? 0 : entry.revision())
                .put("deleted", item.data() == null);
        if (item.data() != null) body.put("data", item.data());
        var reply = CloudApi.json("PUT", "/v1/records/" + item.id(), token, body);
        remember(db, item.id(), item.kind(), reply.getLong("revision"), hash(item));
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

    private static void uploadIfNeeded(Context context, SQLiteDatabase db, String token, String id) throws IOException {
        try (var row = db.rawQuery("SELECT id FROM photo_sync WHERE id=?", new String[]{id})) {
            if (row.moveToFirst()) return;
        }
        CloudApi.uploadPhoto(token, id, PhotoStore.exportCloud(context, id));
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

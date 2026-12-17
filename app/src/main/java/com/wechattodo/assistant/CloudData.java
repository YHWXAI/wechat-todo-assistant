package com.wechattodo.assistant;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class CloudData {
    record Item(String id, String kind, JSONObject data) {}

    private CloudData() {}

    static Map<String, Item> snapshot(Context context, boolean notes) throws Exception {
        var items = new LinkedHashMap<String, Item>();
        var tasks = TaskStore.get(context);
        var taskIds = identities(tasks.getWritableDatabase(), "tasks", "_id", "withdrawn=0");
        for (var task : tasks.list(false)) {
            String id = taskIds.get(task.id());
            if (id == null) continue;
            var data = new JSONObject().put("title", task.title() == null ? "" : task.title())
                    .put("body", task.body()).put("due", task.due() == null ? JSONObject.NULL : task.due())
                    .put("done", task.done()).put("category", task.category().name())
                    .put("source", task.source())
                    .put("photos", new JSONArray(PhotoStore.ids(context, "t" + task.id())));
            put(items, id, "task", data);
        }
        for (var item : Utilities.list(context, true)) {
            var data = new JSONObject().put("title", item.title()).put("time", item.detail())
                    .put("days", item.days()).put("enabled", item.enabled()).put("rule", item.origin() == null ? "" : item.origin())
                    .put("photos", new JSONArray(PhotoStore.ids(context, "r" + item.id())));
            put(items, utilityId(item), "repeat", data);
        }
        for (var parcel : Utilities.list(context, false)) {
            var data = new JSONObject().put("code", parcel.title()).put("address", parcel.detail())
                    .put("arrival", parcel.at()).put("origin", parcel.origin());
            put(items, utilityId(parcel), "parcel", data);
        }
        for (var timer : Timers.list(context)) {
            if (timer.ringing() || timer.left(context) <= 0) continue;
            var data = new JSONObject().put("name", timer.name()).put("total", timer.total())
                    .put("target", timer.wall()).put("fixed", timer.fixed()).put("paused", timer.paused())
                    .put("photos", new JSONArray(PhotoStore.ids(context, "c" + timer.id())));
            put(items, timer.id(), "timer", data);
        }
        CloudPreferences.snapshot(context, items);
        if (notes) {
            try (var store = new NoteStore(context)) {
                int position = 0;
                for (var entry : store.categories().entrySet()) {
                    if (entry.getKey().equals("未分类")) continue;
                    var data = new JSONObject().put("name", entry.getKey()).put("kind", entry.getValue())
                            .put("order", ++position);
                    put(items, categoryId(entry.getKey()), "category", data);
                }
                var noteIds = identities(store.getWritableDatabase(), "notes", "id", null);
                for (var note : store.list()) {
                    String id = noteIds.get(note.id());
                    if (id == null) continue;
                    var data = new JSONObject().put("title", note.title()).put("body", note.body())
                            .put("category", note.category()).put("pinned", note.pinned())
                            .put("created", note.created())
                            .put("photos", new JSONArray(PhotoStore.ids(context, "n" + note.id())));
                    put(items, id, "note", data);
                }
            }
        }
        return items;
    }

    private static void put(Map<String, Item> items, String id, String kind, JSONObject data) {
        items.put(id, new Item(id, kind, data));
    }

    private static String categoryId(String name) {
        return UUID.nameUUIDFromBytes(("hedge.note.category:" + name).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static String utilityId(Utilities.Item item) {
        String suffix = item.id().substring(1);
        try {
            return UUID.fromString(suffix).toString();
        } catch (IllegalArgumentException invalid) {
            return UUID.nameUUIDFromBytes(("hedge.repeat:" + item.id()).getBytes(StandardCharsets.UTF_8)).toString();
        }
    }

    private static Map<Long, String> identities(SQLiteDatabase db, String table, String rowKey, String where) {
        var ids = new LinkedHashMap<Long, String>();
        db.beginTransaction();
        try {
            try (var cursor = db.query(table, new String[]{rowKey, "cloud_id"}, where, null, null, null, null)) {
                while (cursor.moveToNext()) ids.put(cursor.getLong(0), cursor.getString(1));
            }
            for (var entry : ids.entrySet()) {
                if (entry.getValue() != null) continue;
                String id = UUID.randomUUID().toString();
                var values = new ContentValues();
                values.put("cloud_id", id);
                db.update(table, values, rowKey + "=?", new String[]{entry.getKey().toString()});
                entry.setValue(id);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return ids;
    }

    private static long find(SQLiteDatabase db, String table, String key, String cloudId) {
        try (var cursor = db.query(table, new String[]{key}, "cloud_id=?", new String[]{cloudId}, null, null, null)) {
            return cursor.moveToFirst() ? cursor.getLong(0) : 0;
        }
    }

    static boolean isNote(String kind) {
        return "note".equals(kind) || "category".equals(kind);
    }

    static List<String> photoIds(JSONObject data) throws Exception {
        JSONArray list = data.optJSONArray("photos");
        if (list == null) return List.of();
        var ids = new ArrayList<String>();
        for (int i = 0; i < list.length(); i++) {
            String id = list.getString(i);
            if (!UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException("Invalid attachment ID");
            ids.add(id);
        }
        return ids;
    }

    static void apply(Context context, Item item) throws Exception {
        switch (item.kind()) {
            case "task" -> applyTask(context, item);
            case "note" -> applyNote(context, item);
            case "repeat" -> applyRepeat(context, item);
            case "category" -> applyCategory(context, item);
            case "parcel" -> applyParcel(context, item);
            case "timer" -> applyTimer(context, item);
            case "settings" -> CloudPreferences.apply(context, item);
            default -> throw new IllegalArgumentException("Unknown record type");
        }
    }

    private static void applyParcel(Context context, Item item) throws Exception {
        var existing = Utilities.list(context, false).stream()
                .filter(entry -> utilityId(entry).equals(item.id())).findFirst().orElse(null);
        var data = item.data();
        if (data == null) {
            if (existing != null) Utilities.remove(context, existing);
            return;
        }
        Utilities.put(context, new Utilities.Item(existing == null ? "p" + item.id() : existing.id(),
                data.getString("code"), data.getString("address"), 0, true,
                data.getLong("arrival"), data.optString("origin")));
    }

    static boolean expiredTimer(Item item) throws Exception {
        return "timer".equals(item.kind()) && item.data() != null && item.data().getLong("paused") == 0
                && item.data().getLong("target") <= System.currentTimeMillis();
    }

    private static void applyTimer(Context context, Item item) throws Exception {
        String id = UUID.fromString(item.id()).toString();
        var data = item.data();
        if (data == null || expiredTimer(item)) {
            var current = Timers.get(context, id);
            if (current != null && current.left(context) > 0) Timers.finish(context, id, false);
            return;
        }
        long target = data.getLong("target");
        long total = data.getLong("total");
        long paused = data.getLong("paused");
        if (total <= 0 || paused < 0 || paused > total) throw new IllegalArgumentException("Invalid timer");
        long left = paused > 0 ? paused : target - System.currentTimeMillis();
        if (left <= 0) return;
        var timer = new Timers.Timer(id, data.getString("name"), total, target,
                Math.addExact(android.os.SystemClock.elapsedRealtime(), left), Timers.bootId(context),
                data.getBoolean("fixed"), paused, false, false);
        PhotoStore.save(context, "c" + id, photoIds(data));
        Timers.put(context, timer);
        Timers.schedule(context, timer);
    }

    private static void applyTask(Context context, Item item) throws Exception {
        var db = TaskStore.get(context).getWritableDatabase();
        long id = find(db, "tasks", "_id", item.id());
        if (item.data() == null) {
            if (id != 0) {
                db.delete("tasks", "_id=?", new String[]{Long.toString(id)});
                PhotoStore.clear(context, "t" + id);
            }
            return;
        }
        var data = item.data();
        var values = new ContentValues();
        values.put("title", data.getString("title"));
        values.put("body", data.getString("body"));
        values.put("source", data.getString("source"));
        values.put("manual_category", TaskCategory.valueOf(data.getString("category")).name());
        values.put("done", data.getBoolean("done") ? 1 : 0);
        if (data.isNull("due")) values.putNull("due"); else values.put("due", data.getLong("due"));
        if (id == 0) {
            values.put("cloud_id", item.id());
            id = db.insertOrThrow("tasks", null, values);
        } else {
            try (var existing = db.query("tasks", new String[]{"due"}, "_id=?",
                    new String[]{Long.toString(id)}, null, null, null)) {
                if (existing.moveToFirst() && (existing.isNull(0) != data.isNull("due")
                        || (!existing.isNull(0) && existing.getLong(0) != data.optLong("due")))) values.put("reminded", 0);
            }
            db.update("tasks", values, "_id=?", new String[]{Long.toString(id)});
        }
        PhotoStore.save(context, "t" + id, photoIds(data));
    }

    private static void applyNote(Context context, Item item) throws Exception {
        try (var store = new NoteStore(context)) {
            var db = store.getWritableDatabase();
            long id = find(db, "notes", "id", item.id());
            if (item.data() == null) {
                if (id != 0) {
                    store.delete(id);
                    PhotoStore.clear(context, "n" + id);
                }
                return;
            }
            var data = item.data();
            String category = data.getString("category");
            if (!category.equals("未分类") && !store.categories().containsKey(category)) {
                store.change(null, category);
            }
            long saved = store.save(new NoteStore.Note(id, data.getString("title"), data.getString("body"),
                    category, data.getBoolean("pinned"), data.getLong("created")), item.id());
            PhotoStore.save(context, "n" + saved, photoIds(data));
        }
    }

    private static void applyRepeat(Context context, Item item) throws Exception {
        var existing = Utilities.list(context, true).stream()
                .filter(entry -> utilityId(entry).equals(item.id())).findFirst().orElse(null);
        if (item.data() == null) {
            if (existing != null) Utilities.remove(context, existing);
            return;
        }
        var data = item.data();
        String id = existing == null ? "r" + item.id() : existing.id();
        String time = LocalTime.parse(data.getString("time")).toString();
        boolean enabled = data.getBoolean("enabled");
        var template = new Utilities.Item(id, data.getString("title"), time, data.getInt("days"), enabled,
                0, data.getString("rule"));
        Utilities.put(context, template.advance(enabled, System.currentTimeMillis()));
        PhotoStore.save(context, "r" + id, photoIds(data));
    }

    private static void applyCategory(Context context, Item item) throws Exception {
        try (var store = new NoteStore(context)) {
            if (item.data() == null) {
                for (String name : store.categories().keySet()) {
                    if (categoryId(name).equals(item.id()) && !name.equals("未分类")) {
                        store.change(name, null);
                        break;
                    }
                }
                return;
            }
            var data = item.data();
            String name = data.getString("name");
            if (name.isBlank() || name.equals("未分类") || !categoryId(name).equals(item.id())) {
                throw new IllegalArgumentException("Invalid note category");
            }
            var values = new ContentValues();
            values.put("name", name);
            values.put("kind", data.getString("kind"));
            values.put("position", data.getInt("order"));
            store.getWritableDatabase().insertWithOnConflict("categories", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }
}

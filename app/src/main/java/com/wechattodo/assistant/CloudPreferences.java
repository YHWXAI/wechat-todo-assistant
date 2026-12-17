package com.wechattodo.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Only portable, explicitly chosen values. Never copy whole preference files. */
final class CloudPreferences {
    private CloudPreferences() {}

    private enum Type { SWITCH, TIME, CONVERSATIONS }

    private record Field(SharedPreferences store, String key, Type type) {
        String id() {
            return UUID.nameUUIDFromBytes(("hedge.preference:" + key).getBytes(StandardCharsets.UTF_8)).toString();
        }
    }

    private static List<Field> fields(Context context) {
        var fields = new ArrayList<Field>();
        var main = MainActivity.personalSettings(context);
        fields.add(new Field(main, MainActivity.SORT_BY_DEADLINE, Type.SWITCH));
        fields.add(new Field(main, MainActivity.CLIPBOARD_ENABLED, Type.SWITCH));
        var times = Suggestions.prefs(context);
        for (var slot : SuggestionPolicy.Slot.values()) {
            fields.add(new Field(times, slot.name(), Type.TIME));
        }
        var monitoring = context.getSharedPreferences("message_monitoring", Context.MODE_PRIVATE);
        for (var app : MonitoringRules.App.values()) {
            fields.add(new Field(monitoring, MonitoringSettings.key(app), Type.CONVERSATIONS));
        }
        return fields;
    }

    static void snapshot(Context context, Map<String, CloudData.Item> items) throws Exception {
        for (var field : fields(context)) {
            var store = field.store();
            String key = field.key();
            if (!store.contains(key)) continue;
            Object value = switch (field.type()) {
                case SWITCH -> store.getBoolean(key, true);
                case TIME -> store.getString(key, "");
                case CONVERSATIONS -> new JSONArray(new TreeSet<>(store.getStringSet(key, Set.of())));
            };
            var data = new JSONObject().put("value", value);
            // Keep the time and its opt-in together across devices and conflict resolution.
            if (field.type() == Type.TIME && store.getBoolean("confirmed:" + key, false)) data.put("confirmed", true);
            items.put(field.id(), new CloudData.Item(field.id(), "settings", data));
        }
    }

    static void apply(Context context, CloudData.Item item) throws Exception {
        for (var field : fields(context)) {
            if (!field.id().equals(item.id())) continue;
            var editor = field.store().edit();
            String key = field.key();
            var data = item.data();
            if (field.type() == Type.TIME) editor.remove("confirmed:" + key).remove("last" + key).remove("count" + key);
            if (data == null) editor.remove(key);
            else switch (field.type()) {
                case SWITCH -> editor.putBoolean(key, data.getBoolean("value"));
                case TIME -> {
                    editor.putString(key, LocalTime.parse(data.getString("value")).toString());
                    if (data.optBoolean("confirmed",false)) editor.putBoolean("confirmed:" + key,true);
                }
                case CONVERSATIONS -> {
                    var values = new TreeSet<String>();
                    var array = data.getJSONArray("value");
                    for (int i = 0; i < array.length(); i++) values.add(array.getString(i));
                    editor.putStringSet(key, values);
                }
            }
            editor.apply();
            return;
        }
    }
}

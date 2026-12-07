package com.wechattodo.assistant;

import java.util.StringJoiner;

final class ReminderHistory {
    // Some Android XML writers append indentation after a trailing newline.
    static String recent(String raw, long minTime) {
        StringJoiner rows = new StringJoiner("\n");
        int count = 0;
        for (String line : raw.split("\n")) {
            String row = line.strip();
            String[] fields = row.split("[|]", -1);
            if (fields.length != 5) continue;
            try {
                if (Long.parseLong(fields[0]) < minTime) continue;
                Long.parseLong(fields[2]);
            } catch (NumberFormatException invalidRecord) {
                continue;
            }
            rows.add(row);
            if (++count == 200) break;
        }
        return rows.toString();
    }
}

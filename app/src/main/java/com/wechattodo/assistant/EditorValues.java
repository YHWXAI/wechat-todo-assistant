package com.wechattodo.assistant;

import java.time.LocalDate;
import java.util.List;

/** Compare values that would be saved. Hidden repeat options and a moving countdown do not count. */
final class EditorValues {
    private EditorValues() {}

    record Text(String title, String body, String category, boolean pinned, Long due, List<String> photos) {
        Text { photos = List.copyOf(photos); }
    }

    record Plan(String name, long seconds, long target, int hour, int minute, int kind,
                int mask, int month, int day, LocalDate start, LocalDate end, List<String> photos) {
        Plan {
            photos = List.copyOf(photos);
            if (target > 0) seconds = 0;
            if (kind != 1) mask = 0;
            if (kind != 3) month = 0;
            if (kind != 2 && kind != 3) day = 0;
        }
    }
}

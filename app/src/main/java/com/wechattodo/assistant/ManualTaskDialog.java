package com.wechattodo.assistant;

import android.app.Activity;
import android.widget.Toast;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.function.Consumer;

final class ManualTaskDialog {
    static final int MAX_BODY_LENGTH = 2000;
    private final Activity activity;

    ManualTaskDialog(Activity activity) {
        this.activity = activity;
    }

    void postpone(Long currentDeadline, Consumer<Long> onSave) {
        ZonedDateTime now = ZonedDateTime.now();
        long earliest = Math.max(now.toInstant().toEpochMilli(), currentDeadline == null ? 0 : currentDeadline);
        ZonedDateTime minimum = Instant.ofEpochMilli(earliest).atZone(now.getZone());
        ZonedDateTime initial = minimum.plusHours(1).withSecond(0).withNano(0);
        new DeadlinePickerDialog(activity, initial, minimum.toLocalDate()).show(chosen -> {
            if (chosen > Math.max(earliest, System.currentTimeMillis())) {
                onSave.accept(chosen);
            } else {
                Toast.makeText(activity, R.string.postpone_time_error, Toast.LENGTH_SHORT).show();
            }
        }, "延期");
    }

}

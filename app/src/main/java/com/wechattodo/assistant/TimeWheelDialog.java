package com.wechattodo.assistant;

import android.app.Activity;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalTime;
import java.util.function.Consumer;

final class TimeWheelDialog {
    private static final int INK = SoftSurface.INK;
    private static final int TIME_TEXT_SP = 44;
    private final Activity activity;

    TimeWheelDialog(Activity activity) {
        this.activity = activity;
    }

    void show(String title, LocalTime initial, View dateRow, Consumer<LocalTime> onChosen) {
        show(title, initial, dateRow, onChosen, null);
    }

    void show(String title, LocalTime initial, View dateRow, Consumer<LocalTime> onChosen, Runnable onClear) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(8), dp(16), dp(4));

        if (dateRow != null) {
            panel.addView(dateRow, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        NumberPicker hours = wheel(23, initial.getHour(), R.string.deadline_hours);
        NumberPicker minutes = wheel(59, initial.getMinute(), R.string.deadline_minutes);
        LinearLayout time = new LinearLayout(activity);
        time.setGravity(Gravity.CENTER);
        time.setBackground(SoftSurface.input(time,17));
        time.addView(hours, new LinearLayout.LayoutParams(dp(88), dp(156)));

        TextView separator = new TextView(activity);
        separator.setText(":");
        separator.setTextColor(INK);
        separator.setTextSize(TIME_TEXT_SP);
        separator.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        separator.setGravity(Gravity.CENTER);
        separator.setImportantForAccessibility(TextView.IMPORTANT_FOR_ACCESSIBILITY_NO);
        time.addView(separator, new LinearLayout.LayoutParams(dp(28), dp(156)));
        time.addView(minutes, new LinearLayout.LayoutParams(dp(88), dp(156)));
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeParams.topMargin = dp(8);
        panel.addView(time, timeParams);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(panel);
        var builder = new ThemeUi.Builder(activity).setTitle(title).setView(scroll);
        if (onClear != null) builder.setNeutralButton("清除", (dialog, which) -> onClear.run());
        builder
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        onChosen.accept(LocalTime.of(hours.getValue(), minutes.getValue())))
                .show();
    }

    private NumberPicker wheel(int maximum, int value, int description) {
        float size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TIME_TEXT_SP,
                activity.getResources().getDisplayMetrics());
        return ThemeUi.timeWheel(activity, maximum, value, activity.getString(description), size);

    }

    private int dp(int value) {
        return ThemeUi.dp(activity, value);
    }
}

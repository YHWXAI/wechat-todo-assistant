package com.wechattodo.assistant;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CalendarView;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

final class DeadlinePickerDialog {
    private static final int INK = SoftSurface.INK;
    private static final int ACCENT = ThemeUi.GREEN;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.SIMPLIFIED_CHINESE);
    private final Activity activity;
    private final ZonedDateTime initial;
    private final LocalDate minimum;
    private LocalDate date;

    DeadlinePickerDialog(Activity activity, ZonedDateTime initial, LocalDate minimum) {
        this.activity = activity;
        this.initial = initial;
        this.minimum = minimum;
        date = initial.toLocalDate();
    }

    void show(Consumer<Long> onChosen) { show(onChosen,"截止时间"); }

    void show(Consumer<Long> onChosen,String title) {
        int calendarSize = dp(48);
        int calendarMargin = dp(4);
        FrameLayout dateRow = new FrameLayout(activity);
        dateRow.setBackgroundColor(0x00000000);
        TextView dateLabel = new TextView(activity);
        dateLabel.setText(DATE.format(date));
        dateLabel.setTextColor(INK);
        dateLabel.setTextSize(16);
        dateLabel.setSingleLine(true);
        dateLabel.setEllipsize(TextUtils.TruncateAt.END);
        dateLabel.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams dateParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        int dateSideSpace = calendarSize + calendarMargin;
        dateParams.setMargins(dateSideSpace, 0, dateSideSpace, 0);
        dateRow.addView(dateLabel, dateParams);

        ImageButton calendarButton = new ImageButton(activity);
        TypedValue ripple = new TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        calendarButton.setBackgroundResource(ripple.resourceId);
        calendarButton.setImageResource(R.drawable.ic_nav_daily);
        calendarButton.setImageTintList(ColorStateList.valueOf(ACCENT));
        calendarButton.setContentDescription(activity.getString(R.string.deadline_calendar_open));
        calendarButton.setOnClickListener(view -> chooseDate(dateLabel));
        FrameLayout.LayoutParams calendarParams = new FrameLayout.LayoutParams(
                calendarSize, calendarSize, Gravity.END | Gravity.CENTER_VERTICAL);
        calendarParams.setMarginEnd(calendarMargin);
        dateRow.addView(calendarButton, calendarParams);
        new TimeWheelDialog(activity).show(title, initial.toLocalTime(), dateRow, time ->
                onChosen.accept(date.atTime(time).atZone(initial.getZone()).toInstant().toEpochMilli()));
    }

    private void chooseDate(TextView dateLabel) {
        CalendarView calendar = new CalendarView(activity);
        calendar.setFirstDayOfWeek(Calendar.SUNDAY);
        long selected = date.atStartOfDay(initial.getZone()).toInstant().toEpochMilli();
        if (selected > calendar.getMaxDate()) calendar.setMaxDate(selected);
        calendar.setMinDate(minimum.atStartOfDay(initial.getZone()).toInstant().toEpochMilli());
        calendar.setDate(selected, false, false);
        AtomicReference<LocalDate> pickedDate = new AtomicReference<>(date);
        calendar.setOnDateChangeListener((view, year, month, day) ->
                pickedDate.set(LocalDate.of(year, month + 1, day)));

        ScrollView scroll = new ScrollView(activity);
        scroll.setPadding(dp(8), dp(12), dp(8), 0);
        scroll.addView(calendar);
        new ThemeUi.Builder(activity).setTitle("选择日期").setView(scroll)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.deadline_calendar_done, (window, which) -> {
                    date = pickedDate.get();
                    dateLabel.setText(DATE.format(date));
                })
                .show();

    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}

package com.wechattodo.assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.RadioGroup;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.function.Consumer;

final class ManualTaskDialog {
    static final int MAX_BODY_LENGTH = 2000;
    record Entry(String body, Long due, TaskCategory category) {}

    private final Activity activity;
    private Long due;

    ManualTaskDialog(Activity activity) {
        this.activity = activity;
    }

    void show(TaskCategory preferred, Consumer<Entry> onSave) {
        showForm(null, null, preferred, false, R.string.manual_add, R.string.manual_save, onSave);
    }

    void edit(TaskStore.Task task, Consumer<Entry> onSave) {
        showForm(task.body(), task.due(), task.manualCategory(), true, R.string.edit_task, R.string.manual_save, onSave);
    }

    private boolean suggestion, postponing;

    void suggest(String body,long due,Consumer<Entry> save) {
        suggestion=true;
        showForm(body,due,null,true,R.string.suggestion_title,R.string.manual_save,save);
    }

    void postpone(Long currentDeadline, Consumer<Long> onSave) {
        ZonedDateTime now = ZonedDateTime.now();
        postponing=true;
        long earliest = Math.max(now.toInstant().toEpochMilli(), currentDeadline == null ? 0 : currentDeadline);
        ZonedDateTime minimum = Instant.ofEpochMilli(earliest).atZone(now.getZone());
        ZonedDateTime initial = minimum.plusHours(1).withSecond(0).withNano(0);
        pickDeadline(initial, minimum.toLocalDate(), chosen -> {
            if (chosen > Math.max(earliest, System.currentTimeMillis())) {
                onSave.accept(chosen);
            } else {
                Toast.makeText(activity, R.string.postpone_time_error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showForm(String body, Long deadlineAt, TaskCategory preferred, boolean editing, int title,
                          int saveLabel, Consumer<Entry> onSave) {
        due = deadlineAt;
        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(6), dp(20), dp(8));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(fields);

        EditText input = new EditText(activity);
        input.setHint(R.string.manual_body_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(2);
        input.setMaxLines(5);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_BODY_LENGTH)});
        ThemeUi.field(input);
        input.setText(body);
        add(fields, input, 0);

        RadioGroup categories = editing ? null : categoryPicker(fields, preferred);

        Button deadline = button(R.string.manual_deadline);
        Button clear = button(R.string.manual_deadline_clear);
        showDeadline(deadline, clear);
        deadline.setOnClickListener(view -> chooseDeadline(deadline, clear));
        clear.setOnClickListener(view -> {
            due = null;
            showDeadline(deadline, clear);
        });
        ThemeUi.field(deadline);
        deadline.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        deadline.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_nav_daily,0,R.drawable.ic_sort_dropdown,0);
        deadline.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(ThemeUi.INK));
        deadline.setCompoundDrawablePadding(dp(8));
        clear.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        add(fields, deadline, 16);
        add(fields, clear, 0);

        AlertDialog dialog = new ThemeUi.Builder(activity).setTitle(title)
                .setView(scroll).setNegativeButton(R.string.cancel, null).setPositiveButton(saveLabel, null).create();
        if (suggestion) {
            clear.setVisibility(View.GONE);
            dialog.setOnDismissListener(ignored -> activity.finish());
        }
        dialog.setOnShowListener(view -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            String editedBody = input.getText().toString().strip();
            if (editedBody.isBlank()) {
                input.setError(activity.getString(R.string.manual_empty_error));
                input.requestFocus();
                return;
            }
            if (suggestion && (due == null || due <= System.currentTimeMillis())) {
                Toast.makeText(activity,"请选择未来的提醒时间",Toast.LENGTH_SHORT).show();
                return;
            }
            TaskCategory category = categories == null ? preferred : switch (categories.indexOfChild(categories.findViewById(categories.getCheckedRadioButtonId()))) {
                case 1 -> TaskCategory.DAILY;
                case 2 -> TaskCategory.WORK;
                default -> null;
            };
            onSave.accept(new Entry(editedBody, due, category));
            dialog.dismiss();
        }));
        dialog.show();ThemeUi.style(dialog);
    }

    private RadioGroup categoryPicker(LinearLayout fields, TaskCategory preferred) {
        TextView label=new TextView(activity);
        label.setText(R.string.manual_category);
        add(fields,label,14);
        RadioGroup group=new RadioGroup(activity);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setBackground(new SoftSurface(group,16,true));
        group.setPadding(dp(5),dp(5),dp(5),dp(5));
        for(String name:new String[]{activity.getString(R.string.manual_category_auto),"日常","工作"}){
            RadioButton option=new RadioButton(activity);
            option.setId(View.generateViewId());
            option.setButtonDrawable((android.graphics.drawable.Drawable)null);
            option.setText(name);
            option.setTextSize(14);
            option.setOnCheckedChangeListener((b,on)->{
                if(on)ThemeUi.button(b,true,12,39);
                else {b.setBackground(null);b.setElevation(0);b.setTextColor(ThemeUi.INK);}
                b.setPadding(0,0,0,0);
            });
            option.setGravity(Gravity.CENTER);
            option.setPadding(0,0,0,0);
            group.addView(option,new RadioGroup.LayoutParams(0,dp(44),1));
        }
        group.check(group.getChildAt(preferred==TaskCategory.DAILY?1:preferred==TaskCategory.WORK?2:0).getId());
        add(fields,group,5);
        return group;
    }

    private void showDeadline(Button deadline, Button clear) {
        if (due == null) deadline.setText(R.string.manual_deadline);
        else deadline.setText(activity.getString(R.string.manual_deadline_value, TaskTime.full(due, ZonedDateTime.now().getZone())));
        clear.setVisibility(suggestion || due == null ? View.GONE : View.VISIBLE);
    }

    private void chooseDeadline(Button deadline, Button clear) {
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime existing = due == null ? now.plusHours(1).withSecond(0).withNano(0)
                : Instant.ofEpochMilli(due).atZone(now.getZone());
        ZonedDateTime initial = existing.toLocalDate().isBefore(now.toLocalDate()) ? now.plusHours(1) : existing;
        pickDeadline(initial, now.toLocalDate(), chosen -> {
            due = chosen;
            showDeadline(deadline, clear);
        });
    }

    private void pickDeadline(ZonedDateTime initial, LocalDate minimum, Consumer<Long> onChosen) {
        new DeadlinePickerDialog(activity, initial, minimum).show(onChosen, postponing ? "延期" : "截止时间");
    }

    private Button button(int text) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setText(text);
        button.setMinHeight(dp(48));
        return button;
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(margin);
        parent.addView(child, params);
    }

    private int dp(int units) {
        return Math.round(units * activity.getResources().getDisplayMetrics().density);
    }
}
